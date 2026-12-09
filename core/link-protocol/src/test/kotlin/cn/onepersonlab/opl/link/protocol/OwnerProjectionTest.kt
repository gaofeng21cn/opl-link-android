package cn.onepersonlab.opl.link.protocol

import org.junit.Assert.*
import org.junit.Test

class OwnerProjectionTest {
    @Test
    fun sseParsesSplitUtf8CrLfAndLfMultilineEventsAndIgnoresComments() {
        val sample = ": heartbeat\r\n\r\n" +
            "data: {\"method\":\"item/agentMessage/delta\",\r\n" +
            "data: \"params\":{\"threadId\":\"t1\",\"delta\":\"汉字😀\"}}\r\n\r\n" +
            "event: owner\nid: 7\ndata:{\"method\":\"turn/completed\",\"params\":null}\n\n"
        val parser = SseByteParser()
        val events = sample.encodeToByteArray().flatMap { parser.feed(byteArrayOf(it)) }
        assertEquals(2, events.size)
        assertEquals("汉字😀", events[0].params["delta"]?.string)
        assertTrue(events[0].cursorlessDelta)
        assertEquals("t1", events[0].threadId)
        assertEquals("turn/completed", events[1].method)
        assertEquals(JsonValue.Null, events[1].params)
    }

    @Test
    fun sseRejectsMalformedUtf8AndOversizedOrUnterminatedEvents() {
        val invalid = SseByteParser()
        assertThrows(WireException::class.java) { invalid.feed(byteArrayOf(0xc0.toByte(), 10)) }
        assertThrows(IllegalStateException::class.java) { invalid.feed(byteArrayOf()) }
        val tooLong = SseByteParser()
        assertThrows(WireException::class.java) { tooLong.feed(ByteArray(SseByteParser.MAX_EVENT_BYTES + 1)) }
        val eof = SseByteParser()
        assertTrue(eof.feed("data:{\"method\":\"turn/completed\"}\n".encodeToByteArray()).isEmpty())
        eof.finish()
        assertThrows(IllegalStateException::class.java) { eof.feed("\n".encodeToByteArray()) }
    }

    @Test
    fun sseEnforces64MiBRolloverAnd20SecondReadIdleWith15SecondHeartbeat() {
        var now = 0L
        val parser = SseByteParser { now }
        val block = ByteArray(1024 * 1024) { index ->
            when (index % 1024) {
                0 -> ':'.code.toByte()
                1023 -> 10
                else -> ' '.code.toByte()
            }
        }
        repeat(64) { assertTrue(parser.feed(block).isEmpty()) }
        assertEquals(64 * 1024 * 1024, parser.bytesRead)
        assertTrue(parser.rolloverRequired)
        assertThrows(WireException::class.java) { parser.feed(byteArrayOf(10)) }
        val idle = SseByteParser { now }
        now += SseByteParser.HEARTBEAT_MILLIS
        assertEquals(15_000L, now)
        assertTrue(idle.feed(": keepalive\n\n".encodeToByteArray()).isEmpty())
        now += 19_999
        idle.checkReadIdle()
        now++
        assertThrows(WireException::class.java) { idle.checkReadIdle() }
    }

    @Test
    fun canonicalDirectoryGroupsIdentityAndKeepsTheFreshestSnapshotForEachThread() {
        val data = json("""
            {"data":[
              {"id":"alternate-record","canonicalThreadId":"owner-thread","name":"Same","cwd":"/a","canonicalProjectId":"project-x","updatedAt":1790000000},
              {"id":"second","name":"Same","workspace":"/b","extra":{"canonical_project_id":"project-x"},"updatedAt":1790000000},
              {"id":"owner-thread","name":"Fresh","workspace":"/c","canonicalProjectId":"project-x","updatedAt":1790000001000},
              {"id":"explicit","is_temporary_workspace":true,"workspace":"/work"},
              {"id":"scratch","cwd":"C:\\Users\\demo\\Documents\\Codex\\today"},
              {"id":"managed","cwd":"/a/.opl-app-data/conversations/day/codex-temp-123"},
              {"id":"bound","isTemporaryWorkspace":true,"cwd":"/home/me/Documents/Codex","projectId":"authority"},
              {"id":"local","cwd":"/work"}
            ]}
        """.trimIndent())
        val threads = CanonicalDirectory.decode(data)
        assertEquals(7, threads.size)
        assertEquals("Fresh", threads.first().title)
        val groups = CanonicalDirectory.group(threads)
        assertEquals(listOf("owner-thread", "second"), groups[ProjectIdentity.Canonical("project-x")]?.map(CanonicalThread::canonicalThreadId))
        assertEquals(listOf("explicit", "scratch", "managed"), groups[ProjectIdentity.Temporary]?.map(CanonicalThread::canonicalThreadId))
        assertEquals("临时对话", groups[ProjectIdentity.Temporary]?.first()?.projectLabel)
        assertEquals("bound", groups[ProjectIdentity.Canonical("authority")]?.single()?.canonicalThreadId)
        assertEquals("local", groups[ProjectIdentity.Workspace("/work")]?.single()?.canonicalThreadId)
        val sameTitle = CanonicalDirectory.decode(json("""[{"id":"a","title":"Same"},{"id":"b","title":"Same"}]"""))
        assertEquals(2, sameTitle.size)
    }

    @Test
    fun canonicalTitleUsesFirstCleanFieldAndExtractsUserRequest() {
        val threads = CanonicalDirectory.decode(json("""
            [
              {"id":"request","name":"<SYSTEM_MESSAGE>hidden</SYSTEM_MESSAGE>","title":"preview<user_request>\r\n用户： ## 修复\t连接\r补充信息</USER_REQUEST>trailer","summary":"Other title"},
              {"id":"preview","name":"","title":"user request","summary":"!?!","preview":"assistant: 正常标题"},
              {"id":"empty","preview":"Current DSH session: test"}
            ]
        """.trimIndent()))

        assertEquals(listOf("修复 连接", "正常标题", "新对话"), threads.map(CanonicalThread::title))
    }

    @Test
    fun canonicalTitleDropsNestedHiddenBlocksAndDanglingTags() {
        val raw = """
            <system-reminder source="owner"><available_skills>
            <skill_content>Hidden details</skill_content>
            </available_skills></system-reminder>
            </task_notification>
            <USER_REQUEST source="owner">Keep this<ADDITIONAL_METADATA>Hide the dangling tail
        """.trimIndent()

        assertEquals("Keep this", CanonicalThread.sanitizeDisplayText(raw))
        assertEquals("修复 连接", CanonicalThread.sanitizeDisplayText("用户：\u3000##\u00A0修复\u3000连接"))
    }

    @Test
    fun canonicalTitleDropsSessionAndDshPreamblesAndMetadata() {
        val raw = """
            以下是先前会话记录。
            The following information describes your current session:
            Current working directory: /tmp
            Current DSH harness: test
            Current DeepSeek Harness session: test
            Approval prompts are disabled.
            You are the root agent.
            To message other agents, use the tool.
            Use list_agents to inspect agents.
            Instructions from: /tmp/AGENTS.md
            A skill is a reusable set of instructions.
            Metadata: The current local time is: 12:00
            The user changed setting verbosity
            Time sampled while preparing turn
            Browser time zone for this request: UTC
            Elapsed since the preceding model-visible message: 2s
            用户：[MODEL CHANGED: demo]
            ### Current user request:
            "?!"
            assistant: ## Open the host
            Follow-up detail
        """.trimIndent()

        assertEquals("Open the host", CanonicalThread.sanitizeDisplayText(raw))
    }

    @Test
    fun cursorlessDeltasCoalesceIntoRereadsAndCannotMutateRecoveredSnapshots() {
        var now = 0L
        val session = SessionProjection(clockMillis = { now })
        val snapshot = json("""{"thread":{"id":"thread-a","turns":[{"text":"owner text"}],"updatedAt":1}}""")
        assertTrue(session.replaceThread(snapshot, session.epoch))
        val delta = OwnerEvent("item/agentMessage/delta", json("""{"threadId":"thread-a","delta":" owner text"}"""))
        session.observe(OwnerEvent("item/agentMessage/delta", json("""{"threadId":"thread-b","delta":"different thread"}""")))
        now = 350
        assertNull(session.takeThreadReread())

        session.observe(delta)
        now = 699
        session.observe(delta)
        assertNull(session.takeThreadReread())
        now = 700
        assertEquals("thread-a", session.takeThreadReread())
        assertNull(session.takeThreadReread())
        assertEquals(snapshot["thread"], session.selected?.snapshot)
        session.observe(delta)
        assertTrue(session.replaceThread(snapshot, session.epoch))
        now = 1050
        assertEquals("thread-a", session.takeThreadReread())
        assertEquals(snapshot["thread"], session.selected?.snapshot)

        val recovered = SessionProjection(session) { now }
        assertFalse(recovered.replaceThread(json("""{"id":"stale"}"""), session.epoch))
        assertFalse(recovered.replaceDirectory(json("[]"), session.epoch))
        assertEquals("thread-a", recovered.selected?.canonicalThreadId)
        assertNull(recovered.takeThreadReread())
    }

    @Test
    fun canonicalThreadPreservesArchivedFlagAgyScratchPathsAndReadOnlySetArchivedCapability() {
        val decoded = CanonicalDirectory.decode(json("""
            {"data":[
              {"id":"active-1","name":"Active AGY","archived":false,"cwd":"/tmp/antigravity-chain-smoke-1","harnessId":"antigravity-cli"},
              {"id":"arch-1","name":"Archived Desk","archived":true,"cwd":"/Users/me/agy-route-check-4","harnessId":"antigravity-desktop"}
            ]}
        """.trimIndent()))
        assertEquals(listOf(false, true), decoded.map(CanonicalThread::archived))
        assertTrue(decoded.all { it.project == ProjectIdentity.Temporary })

        val readOnlyDesktop = Harness(
            id = "antigravity-desktop",
            name = "Antigravity 桌面",
            online = true,
            writable = false,
            capabilities = setOf("listThreads", "readThread", "setArchived"),
        )
        assertTrue(readOnlyDesktop.supports(LinkInvokeMethod.setArchived, decoded[1]))
        assertFalse(readOnlyDesktop.supports(LinkInvokeMethod.startTurn, decoded[1]))
        assertFalse(readOnlyDesktop.supports(LinkInvokeMethod.renameThread, decoded[1]))
    }

    @Test
    fun canonicalDirectorySortsThreadsStablyAndResolvesCanonicalHarnessNames() {
        val decoded = CanonicalDirectory.decode(json("""
            {"data":[
              {"id":"t-b","name":"Older","cwd":"/p1","updatedAt":100},
              {"id":"t-a","name":"Tie B","cwd":"/p1","updatedAt":200},
              {"id":"t-c","name":"Tie A","cwd":"/p1","updatedAt":200},
              {"id":"t-temp","name":"Temp","updatedAt":999}
            ]}
        """.trimIndent()))
        assertEquals(listOf("t-temp", "t-a", "t-c", "t-b"), decoded.map(CanonicalThread::canonicalThreadId))
        val groupedKeys = CanonicalDirectory.group(decoded).keys.toList()
        assertEquals(listOf(ProjectIdentity.Workspace("/p1"), ProjectIdentity.Temporary), groupedKeys)

        assertEquals("Claude Code", Harness.canonicalDisplayName("claude"))
        assertEquals("协作工作台", Harness.canonicalDisplayName("dsh"))
        assertEquals("Antigravity", Harness.canonicalDisplayName("antigravity-cli"))
        assertEquals("Antigravity CLI", Harness.executionDisplayName("antigravity-cli"))
        assertEquals("Antigravity 桌面版", Harness.executionDisplayName("antigravity-desktop"))
        assertTrue(Harness.filterSortRank("codex") < Harness.filterSortRank("claude"))
        assertTrue(Harness.filterSortRank("claude") < Harness.filterSortRank("antigravity"))
    }

    @Test
    fun sanitizeUserMessageBodyStripsHandoffAndTimeContextWhilePreservingUserLines() {
        val raw = """
            [Application time context: 2026-12-09T00:00:00Z]

            <opl_cross_backend_handoff>
            Previous Gemini conversation summary
            </opl_cross_backend_handoff>

            <opl_runtime_capabilities>
            {"tools":true}
            </opl_runtime_capabilities>

            测试
            第二行内容
        """.trimIndent()

        val sanitized = CanonicalThread.sanitizeUserMessageBody(raw)
        assertEquals("测试\n第二行内容", sanitized.text)
        assertTrue(sanitized.hadCrossBackendHandoff)
        assertEquals("测试", CanonicalThread.sanitizeDisplayText(raw))

        val plain = CanonicalThread.sanitizeUserMessageBody("普通消息\n不触发修改")
        assertEquals("普通消息\n不触发修改", plain.text)
        assertFalse(plain.hadCrossBackendHandoff)
    }

    @Test
    fun applyStreamingDraftUpdatesAndClearsDraftItemsAndArtifactsDeduplicates() {
        val thread = CanonicalThread(
            canonicalThreadId = "t-stream",
            title = "Stream",
            project = ProjectIdentity.Temporary,
            projectLabel = "temp",
            updatedAtMillis = java.math.BigDecimal.ZERO,
            snapshot = json(
                """
                {
                  "id":"t-stream",
                  "artifactsSummary":[{"relativePath":"./src/App.kt","kind":"referenced"}],
                  "turns":[
                    {
                      "id":"turn-1",
                      "items":[
                        {"type":"userMessage","text":"hi"},
                        {"type":"fileChange","changes":[{"path":"src/App.kt"},{"path":"src/../escape.kt"},{"path":"docs/Guide.md"}]},
                        {"type":"agentMessage","artifacts":[{"path":"docs/Plan.md","kind":"referenced"}]}
                      ]
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )
        val drafted = thread.applyStreamingDraft(turnId = "turn-1", itemId = "item-x", text = "Partial reply", reasoning = "Thinking...")
        val turnItems = (drafted.snapshot["turns"] as JsonValue.Array).values.first()["items"] as JsonValue.Array
        assertEquals("Thinking...", turnItems.values.first { it["type"]?.string == "reasoning" }["text"]?.string)
        assertEquals("Partial reply", turnItems.values.first { it["type"]?.string == "agentMessage" && it["id"]?.string == "item-x" }["text"]?.string)

        val cleared = drafted.applyStreamingDraft(turnId = "turn-1", itemId = "item-x", clear = true)
        val afterClear = (cleared.snapshot["turns"] as JsonValue.Array).values.first()["items"] as JsonValue.Array
        assertFalse(afterClear.values.any { it["id"]?.string?.startsWith("item-x") == true })

        val arts = thread.artifacts()
        assertEquals(
            listOf(
                ThreadArtifactRef("src/App.kt", "changed"),
                ThreadArtifactRef("docs/Guide.md", "changed"),
                ThreadArtifactRef("docs/Plan.md", "referenced"),
            ),
            arts,
        )
    }
}
