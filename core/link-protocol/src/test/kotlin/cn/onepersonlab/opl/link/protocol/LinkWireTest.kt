package cn.onepersonlab.opl.link.protocol

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class LinkWireTest {
    @get:Rule val temporary = TemporaryFolder()
    private val now = Instant.parse("2026-11-29T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val uploadId = "e5096188-b607-4f90-9c19-f4855240876c"
    private val account = RemoteWire.base64Url(ByteArray(32) { 2 })
    private val hostKey = RemoteWire.base64Url(ByteArray(32) { 3 })
    private val expiry = now.plusSeconds(120).toEpochMilli()
    private val pairingQuery = "serverUrl=https%3A%2F%2Flink.medopl.com&accountScope=$account&hostDeviceId=host-1" +
        "&hostIdentityKey=$hostKey&enrollmentToken=temporary-token%2Bgood&code=abcdefghijklmnopqrstuvwxyz&expiresAt=$expiry"

    @Test
    fun pairingRequiresExactFieldsCanonicalKeysAndBoundedExpiry() {
        fun parse(query: String) = PairingLink.parse("opllink://pair?$query", clock)
        val link = parse(pairingQuery)
        assertEquals("https://link.medopl.com|$account|host-1", link.credentialKey)
        assertEquals("temporary-token+good", link.enrollmentToken)
        assertEquals(now.plusSeconds(120), link.expiresAt)
        assertEquals(link.expiresAt, parse(pairingQuery.replace("$expiry", "2026-11-29T00:02:00.000Z")).expiresAt)
        assertFalse(link.toString().contains(link.enrollmentToken))
        for (bad in listOf(
            "$pairingQuery&unknown=x", "$pairingQuery&endpoint=x", "$pairingQuery&%63ode=duplicate",
            "$pairingQuery&", "$pairingQuery#fragment", pairingQuery.substringBeforeLast('&'),
            pairingQuery.replace(hostKey, "$hostKey%3D"), pairingQuery.replace(hostKey, "AA"),
            pairingQuery.replace("host-1", "host%7Cone"), pairingQuery.replace("host-1", "%C0%AF"),
            pairingQuery.replace("https%3A", "http%3A"), pairingQuery.replace("link.medopl.com", "gateway.medopl.com"),
            pairingQuery.replace("$expiry", now.toEpochMilli().toString()),
            pairingQuery.replace("$expiry", (expiry + 1).toString()),
        )) {
            assertThrows(WireException::class.java) { parse(bad) }
        }
        assertThrows(WireException::class.java) { PairingLink.parse("opllink://pair:82?$pairingQuery", clock) }
        assertThrows(WireException::class.java) { PairingLink.parse("opllink://pair/extra?$pairingQuery", clock) }
    }

    @Test
    fun originsRedirectsLoopbackTargetsAndCredentialScopesAreIsolated() {
        val release = OriginPolicy()
        val debug = OriginPolicy(debugBuild = true, enableLoopbackHttp = true)
        assertEquals(URI("https://link.medopl.com"), release.origin("https://LINK.medopl.com:443/"))
        assertEquals(URI("https://gateway.medopl.com"), release.origin("https://gateway.medopl.com"))
        assertEquals(URI("http://127.0.0.1:43177"), debug.origin("http://127.0.0.1:43177"))
        for (bad in listOf(
            "https://link.medopl.com:444", "https://link.medopl.com@other.test", "https://link.medopl.com.evil.test",
            "https://link.medopl.com/?q=x", "http://link.medopl.com", "http://127.0.0.1:43177", "http://192.168.1.1:443",
        )) {
            assertThrows(WireException::class.java) { release.origin(bad) }
        }
        for (bad in listOf("http://localhost:43177", "http://127.0.0.1", "http://127.0.0.1:0", "http://192.168.1.1:443")) {
            assertThrows(WireException::class.java) { debug.origin(bad) }
        }
        for (policy in listOf(OriginPolicy(enableLoopbackHttp = true), OriginPolicy(debugBuild = true))) {
            assertThrows(WireException::class.java) { policy.origin("http://127.0.0.1:43177") }
        }
        for (status in listOf(301, 302, 303, 307, 308)) {
            assertThrows(WireException::class.java) { release.validateResponseStatus(status) }
        }
        release.validateResponseStatus(200)
        val target = "http://127.0.0.1:43177"
        val url = "$target/api/link/download?relativePath=some%2Ffile"
        assertEquals(URI(url), LoopbackTarget.validate(url))
        val badTargets = listOf(
            "$target/api/link", "$target/api/linkage/invoke", "$target/api/link/../other",
            "$target/api/link/%2e%2e/other", "$target/api/link//invoke", "$target/api/link/invoke#part",
            "$target/api/link/pair", "$target/api/link/devices/id", "http://127.0.0.1:43178/api/link/invoke",
            "http://user@127.0.0.1:43177/api/link/invoke", "http://localhost:43177/api/link/invoke",
        )
        badTargets.forEach { assertThrows(WireException::class.java) { LoopbackTarget.validate(it) } }
        val a = release.origin("https://link.medopl.com")
        val b = release.origin("https://gateway.medopl.com")
        assertNotEquals(credentialScopeKey(a, account, "host-1"), credentialScopeKey(b, account, "host-1"))
        assertNotEquals(credentialScopeKey(a, account, "host-1"), credentialScopeKey(a, account, "host-2"))
        assertNotEquals(credentialScopeKey(a, account, "host-1"), credentialScopeKey(a, "other-account", "host-1"))
        assertThrows(WireException::class.java) { credentialScopeKey(a, "a|b", "c") }
    }

    @Test
    fun invokeDecodingUsesOnlyContractMethodsAndTurnAcceptsOnlyUploadReferences() {
        val allowed = listOf(
            "listThreads", "readThread", "readThreadItem", "releaseThread", "startTurn", "steerTurn", "interruptTurn", "listPendingServerRequests",
            "respondToServerRequest", "readCodexModels", "listThreadWorkspace", "readThreadWorkspaceFile",
            "readThreadWorkspaceGit", "renameThread", "setArchived",
        )
        assertEquals(allowed, LinkInvokeMethod.entries.map { it.name })
        allowed.forEach { assertEquals(it, LinkInvokeMethod.decode(it).name) }
        listOf("ReadThread", "exec", "listThreads ", "").forEach {
            assertThrows(WireException::class.java) { LinkInvokeMethod.decode(it) }
        }
        val payload = JsonValue.Object(mapOf("attachments" to JsonValue.Array(listOf(UploadPlanner.reference(uploadId)))))
        val request = LinkInvokeRequest(LinkInvokeMethod.startTurn, payload, "turn-request")
        assertEquals(request, LinkInvokeRequest.decode(json(RemoteWire.encode(request.toJson()).decodeToString())))
        for (bad in listOf(
            """{"attachments":[{"base64":"AA==","name":"file"}]}""",
            """{"attachments":[{"uploadId":"$uploadId","base64":"AA=="}]}""",
            """{"attachments":[{"uploadId":"bad"}]}""",
            """{"attachments":{}}""",
        )) {
            assertThrows(WireException::class.java) { request.copy(payload = json(bad)) }
        }
        val tooMany = JsonValue.Object(mapOf("attachments" to JsonValue.Array(List(6) { UploadPlanner.reference(uploadId) })))
        assertThrows(WireException::class.java) { request.copy(payload = tooMany) }
    }

    @Test
    fun managedUploadPartsFitNestedBase64BudgetAndDirectPartsUseServerChunkSize() {
        val source = ByteArray(1024 * 1024 + 117) { -1 }
        val restored = ByteArrayOutputStream()
        val secure = SecureMessageCodec()
        val rtc = RtcChunkCodec()
        var count = 0
        var offset = 0
        while (offset < source.size) {
            val part = UploadPlanner.part(source, offset, managed = true)
            val body = part.jsonBody.decodeToString()
            assertFalse(body.contains("\\/"))
            val rpc = RemoteWire.envelope(
                "rpc.request", json("""
                    {"method":"loopback.call","params":{"op":"http.open","id":"upload-request",
                     "port":43177,"method":"PUT","path":"/api/link/uploads/$uploadId",
                     "headers":{"Authorization":"Bearer """ + "x".repeat(1024) + "\"},\"body\":\"" +
                        RemoteWire.base64(part.jsonBody) + "\"}}"),
                "wire-request", now.toEpochMilli(),
            )
            val request = RemoteWire.encodeEnvelope(rpc)
            val framedBytes = secure.encode(request).sumOf { rtc.encode(ByteArray(it.size + 16)).sumOf(ByteArray::size) }
            assertTrue(framedBytes <= UploadPlanner.MANAGED_ENCODED_REQUEST_BYTES)
            val fields = json(body)
            assertEquals(offset.toLong(), RemoteWire.integer(fields["offset"]))
            val bytes = RemoteWire.decodeBase64(fields["base64"]!!.string!!)
            assertEquals(minOf(128 * 1024, source.size - offset), bytes.size)
            restored.write(bytes)
            offset = part.nextOffset
            count++
        }
        assertEquals(9, count)
        assertArrayEquals(source, restored.toByteArray())
        val direct = UploadPlanner.part(source, 0, managed = false)
        assertEquals(512 * 1024, direct.nextOffset)
        assertEquals(512 * 1024, RemoteWire.decodeBase64(json(direct.jsonBody.decodeToString())["base64"]!!.string!!).size)
        UploadPlanner.validateSizes(List(5) { 10 * 1024 * 1024 })
        listOf(List(6) { 1 }, listOf(0), listOf(-1), listOf(10 * 1024 * 1024 + 1)).forEach {
            assertThrows(WireException::class.java) { UploadPlanner.validateSizes(it) }
        }
        assertThrows(WireException::class.java) { UploadPlanner.part(source, source.size, true) }
    }

    @Test
    fun uploadCreateAndReceiptValidateOwnerScopeOffsetAndExpiry() {
        val create = UploadPlanner.createRequest(uploadId, "thread", null, "file.txt", "text/plain", 1, "a".repeat(64))
        assertEquals("thread", create["threadId"]?.string)
        assertNull(create["cwd"])
        val workspaceCreate = UploadPlanner.createRequest(uploadId, null, "/workspace", "file.txt", "text/plain", 1, "a".repeat(64))
        assertEquals("/workspace", workspaceCreate["cwd"]?.string)
        assertNull(workspaceCreate["threadId"])
        assertThrows(WireException::class.java) {
            UploadPlanner.createRequest(uploadId, "thread", "/workspace", "file", "text/plain", 1, "a".repeat(64))
        }
        assertThrows(WireException::class.java) {
            UploadPlanner.createRequest(uploadId, "thread", null, "../file", "text/plain", 1, "a".repeat(64))
        }
        val uploading = """{"id":"$uploadId","size":1,"receivedBytes":0,"status":"uploading","expiresAt":"2026-11-29T00:10:00.000Z"}"""
        assertEquals(uploadId, UploadPlanner.validateReceipt(json(uploading), 1, 0, now, uploadId))
        val reply = """{"id":"$uploadId","size":1,"receivedBytes":1,"status":"complete","expiresAt":"2026-11-29T00:10:00.000Z"}"""
        assertEquals(uploadId, UploadPlanner.validateReceipt(json(reply), 1, 1, now, uploadId))
        assertEquals(uploadId, UploadPlanner.validateReceipt(json(reply.replace("complete", "ready")), 1, 1, now, uploadId))
        for (bad in listOf(reply.replace("complete", "uploading"), reply.replace("00:10", "00:11"),
            reply.replace("00:10", "00:00"), reply.replace("\"receivedBytes\":1", "\"receivedBytes\":0"))) {
            assertThrows(WireException::class.java) { UploadPlanner.validateReceipt(json(bad), 1, 1, now) }
        }
        assertThrows(WireException::class.java) { UploadPlanner.validateReceipt(json(uploading.replace("uploading", "complete")), 1, 0, now) }
        assertThrows(WireException::class.java) { UploadPlanner.validateReceipt(json(uploading.replace("uploading", "ready")), 1, 0, now) }
    }

    @Test
    fun rangedDownloadUsesEtagAndCleansAnAbortedPartialFile() {
        val dir = temporary.newFolder().toPath()
        val chunk = ByteArray(RangedDownloadTracker.CHUNK_BYTES) { 5 }
        val total = chunk.size + 3
        fun first() = DownloadRangeResponse.decode(200, mapOf(
            "ETag" to "\"file-v1\"", "X-OPL-File-Offset" to "0",
            "X-OPL-File-Size" to "$total", "X-OPL-File-EOF" to "false",
        ), chunk)
        RangedDownloadTracker(dir).use {
            assertEquals(DownloadRange(0, 512 * 1024, null), it.nextRange())
            assertNull(it.accept(first()))
            assertEquals(DownloadRange(chunk.size, chunk.size, "\"file-v1\""), it.nextRange())
            assertEquals(1L, Files.list(dir).use { files -> files.count() })
            assertThrows(DownloadChangedException::class.java) {
                it.accept(DownloadRangeResponse(412, null, null, null, null, byteArrayOf()))
            }
            assertEquals(0L, Files.list(dir).use { files -> files.count() })
            assertThrows(IllegalStateException::class.java) { it.nextRange() }
        }
        val tail = byteArrayOf(6, 7, 8)
        val file = RangedDownloadTracker(dir).use {
            it.accept(first())
            it.accept(DownloadRangeResponse(200, "\"file-v1\"", total, chunk.size, true, tail))!!
        }
        assertArrayEquals(chunk + tail, Files.readAllBytes(file))
        Files.delete(file)
        for (bad in listOf(first().copy(size = RangedDownloadTracker.MAX_BYTES + 1),
            first().copy(offset = 1), first().copy(bytes = ByteArray(chunk.size + 1)),
            first().copy(eof = true), first().copy(etag = null))) {
            RangedDownloadTracker(dir).use { download ->
                assertThrows(WireException::class.java) { download.accept(bad) }
            }
        }
        assertEquals(0L, Files.list(dir).use { files -> files.count() })
    }

    @Test
    fun disconnectPreservesUnknownWritesAcrossReconnectAndNeverReplaysThem() {
        val methods = listOf(LinkInvokeMethod.startTurn, LinkInvokeMethod.steerTurn,
            LinkInvokeMethod.interruptTurn, LinkInvokeMethod.respondToServerRequest,
            LinkInvokeMethod.renameThread, LinkInvokeMethod.setArchived)
        val tracker = MutationTracker()
        assertThrows(WireException::class.java) { tracker.begin(methods.first()) }
        tracker.ownerSynchronized()
        assertThrows(WireException::class.java) { tracker.begin(LinkInvokeMethod.readThread) }
        val tickets = methods.map(tracker::begin)
        assertEquals(tickets.size, tickets.map { it.requestId }.toSet().size)
        assertTrue(tracker.outcomeUnknown(tickets.first()))
        tracker.disconnected()
        assertEquals(tickets.toSet(), tracker.uncertain.toSet())
        assertFalse(tracker.acknowledge(tickets.last()))
        assertFalse(tracker.clearAfterOwnerReadback(tickets.first()))
        assertThrows(WireException::class.java) { tracker.begin(methods.first()) }

        val reconnected = MutationTracker(tracker.uncertain)
        reconnected.ownerSynchronized()
        val next = reconnected.begin(LinkInvokeMethod.startTurn)
        assertFalse(next.requestId in tickets.map { it.requestId })
        assertTrue(reconnected.acknowledge(next))
        assertEquals(tickets.toSet(), reconnected.uncertain.toSet())
        assertTrue(reconnected.clearAfterOwnerReadback(tickets.first()))
        assertEquals(tickets.drop(1).toSet(), reconnected.uncertain.toSet())
    }

    @Test
    fun unifiedEmbeddedHostDecodesDualHarnessesAndCapabilities() {
        val payload = json("""
            {
              "schema": "${LinkInvokeRequest.SCHEMA}",
              "host": {
                "name": "Galaxy Tab S10",
                "platform": "android"
              },
              "capabilities": [
                "listThreads",
                "readThread",
                "readThreadItem",
                "startTurn",
                "steerTurn",
                "interruptTurn",
                "readCodexModels",
                "forkThread",
                "streamingDrafts",
                "resumableEvents",
                "e2eePush",
                "multiHarness"
              ],
              "harnesses": [
                {
                  "id": "codex",
                  "kind": "codex",
                  "name": "Codex",
                  "mode": "readwrite",
                  "online": true,
                  "enabled": true,
                  "capabilities": ["listThreads", "readThread", "startTurn", "steerTurn", "interruptTurn", "readCodexModels", "forkThread"]
                },
                {
                  "id": "antigravity-cli",
                  "kind": "antigravity",
                  "name": "Antigravity",
                  "mode": "readwrite",
                  "online": true,
                  "enabled": true,
                  "capabilities": ["listThreads", "readThread", "startTurn", "steerTurn", "interruptTurn"]
                }
              ]
            }
        """.trimIndent())

        val decoded = HostCapabilities.decode(payload)

        assertFalse(decoded.legacyStudio)
        assertEquals("Galaxy Tab S10", decoded.name)
        assertEquals("android", decoded.platform)
        assertEquals(HostPlatformKind.ANDROID, decoded.platformInfo.kind)
        assertEquals("Android 平板", decoded.platformInfo.displayLabel)
        assertEquals(2, decoded.harnesses.size)

        val codex = decoded.harnesses.single { it.id == "codex" }
        assertTrue(codex.online)
        assertTrue(codex.writable)
        assertTrue(codex.supportsModels)
        assertTrue("forkThread" in codex.capabilities)
        assertTrue(codex.supports(LinkInvokeMethod.readCodexModels))
        assertTrue(codex.supports(LinkInvokeMethod.startTurn))

        val antigravity = decoded.harnesses.single { it.id == "antigravity-cli" }
        assertEquals("antigravity", antigravity.filterId)
        assertEquals("Antigravity", antigravity.displayName)
        assertTrue(antigravity.online)
        assertTrue(antigravity.writable)
        assertFalse(antigravity.supportsModels)
        assertTrue(antigravity.supports(LinkInvokeMethod.startTurn))
        assertTrue(antigravity.supports(LinkInvokeMethod.listThreads))
        assertTrue(antigravity.supports(LinkInvokeMethod.readThreadItem))
    }
}
