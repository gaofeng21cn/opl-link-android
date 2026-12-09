package cn.onepersonlab.opl.link.ui

import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.ProjectIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ApprovalPolicyTest {
    @Test
    fun responseMatchesTheSameHostHarnessThreadAndTypedPendingRequest() {
        val request = request(JsonValue.Number(9), "codex", "thread-a")
        val reply = reply(request, "host-a", "codex", "thread-a")

        assertTrue(reply.matches("host-a", thread("codex", false, "thread-a"), listOf(request)))
        assertFalse(reply.matches("host-b", thread("codex", false, "thread-a"), listOf(request)))
        assertFalse(reply.matches("host-a", thread("antigravity-cli", false, "thread-a"), listOf(request)))
        assertFalse(reply.matches("host-a", thread("codex", false, "thread-b"), listOf(request)))
        assertFalse(reply.matches("host-a", thread("codex", true, "thread-a"), listOf(request)))
        assertFalse(reply.matches("host-a", thread("codex", false, "thread-a"), listOf(request(JsonValue.StringValue("9"), "codex", "thread-a"))))
        assertFalse(reply.matches("host-a", thread("codex", false, "thread-a"), listOf(request(JsonValue.Number(10), "codex", "thread-a"))))
    }

    @Test
    fun offeredDecisionsFailClosedForMalformedListsAndAllowLegacyOmission() {
        assertTrue(decisionOffered(JsonValue.Object(emptyMap()), "accept"))
        assertFalse(decisionOffered(obj("availableDecisions" to JsonValue.Null), "decline"))
        assertTrue(decisionOffered(obj("availableDecisions" to strings("accept", "decline")), "accept"))
        assertFalse(decisionOffered(obj("availableDecisions" to strings("decline")), "accept"))
        assertFalse(decisionOffered(obj("availableDecisions" to JsonValue.Array(emptyList())), "decline"))
        assertFalse(decisionOffered(obj("availableDecisions" to JsonValue.StringValue("accept")), "accept"))
        assertFalse(decisionOffered(obj("availableDecisions" to JsonValue.Array(listOf(JsonValue.Number(1), text("accept")))), "accept"))
    }

    @Test
    fun responsePayloadPreservesNumericRequestIdAndTypedScope() {
        val request = request(JsonValue.Number(9), "codex", "thread-a")
        val result = obj("decision" to text("decline"))
        val payload = approvalPayload(request, "codex", result)

        assertTrue(payload["id"] is JsonValue.Number)
        assertTrue(payload["harnessId"]?.string == "codex")
        assertTrue(payload["response"]?.get("result") == result)

        val alternate = JsonValue.Object((request as JsonValue.Object).fields + ("harnessId" to text("antigravity-cli")))
        val scoped = approvalPayload(alternate, "antigravity-cli", result)
        assertTrue(scoped["harnessId"]?.string == "antigravity-cli")
        assertFalse(runCatching { approvalPayload(request, "antigravity-cli", result) }.isSuccess)

        val legacy = JsonValue.Object((request as JsonValue.Object).fields - "harnessId")
        assertTrue(approvalPayload(legacy, "codex", result)["harnessId"] == null)
    }

    @Test
    fun largeOrTruncatedFileChangeDiffShowsBannerAndStillPermitsApproval() {
        val largeDiff = "+".repeat(70_000)
        val largeThread = fileThread(
            threadId = "thread-a",
            turnId = "turn-1",
            itemId = "item-1",
            path = "src/Large.kt",
            diff = largeDiff,
        )
        val request = fileRequest(JsonValue.Number(11), "codex", "thread-a", "turn-1", "item-1")

        val largePresentation = evaluateApprovalPresentation(largeThread, request)
        assertFalse(largePresentation.canAccept)
        assertTrue(largePresentation.showLargeOrIncompleteBanner)
        assertFalse(largePresentation.showDesktopReviewOnlyNotice)
        assertEquals(listOf("src/Large.kt" to largeDiff), largePresentation.changes)

        val truncatedThread = fileThread(
            threadId = "thread-a",
            turnId = "turn-1",
            itemId = "item-1",
            path = "src/Small.kt",
            diff = "+line",
            itemTruncated = true,
        )
        val truncatedPresentation = evaluateApprovalPresentation(truncatedThread, request)
        assertFalse(truncatedPresentation.canAccept)
        assertTrue(truncatedPresentation.showLargeOrIncompleteBanner)
        assertEquals(listOf("src/Small.kt" to "+line"), truncatedPresentation.changes)

        val compactThread = fileThread(
            threadId = "thread-a",
            turnId = "turn-1",
            itemId = "item-1",
            path = "src/Compact.kt",
            diff = "+small",
        )
        val compactPresentation = evaluateApprovalPresentation(compactThread, request)
        assertTrue(compactPresentation.canAccept)
        assertFalse(compactPresentation.showLargeOrIncompleteBanner)
        assertEquals(listOf("src/Compact.kt" to "+small"), compactPresentation.changes)

        val escalatedRequest = JsonValue.Object(
            (request as JsonValue.Object).fields + (
                "params" to obj(
                    "threadId" to text("thread-a"),
                    "turnId" to text("turn-1"),
                    "itemId" to text("item-1"),
                    "grantRoot" to text("/"),
                )
            ),
        )
        val escalatedPresentation = evaluateApprovalPresentation(largeThread, escalatedRequest)
        assertFalse(escalatedPresentation.canAccept)
        assertTrue(escalatedPresentation.showDesktopReviewOnlyNotice)
        assertFalse(escalatedPresentation.showLargeOrIncompleteBanner)
    }

    private fun fileRequest(
        id: JsonValue,
        harnessId: String,
        threadId: String,
        turnId: String,
        itemId: String,
    ) = obj(
        "id" to id,
        "method" to text("item/fileChange/requestApproval"),
        "harnessId" to text(harnessId),
        "params" to obj(
            "threadId" to text(threadId),
            "turnId" to text(turnId),
            "itemId" to text(itemId),
        ),
    )

    private fun fileThread(
        threadId: String,
        turnId: String,
        itemId: String,
        path: String,
        diff: String,
        itemTruncated: Boolean = false,
    ): CanonicalThread {
        val item = obj(
            "id" to text(itemId),
            "type" to text("fileChange"),
            "truncated" to JsonValue.Bool(itemTruncated),
            "changes" to JsonValue.Array(
                listOf(
                    obj(
                        "path" to text(path),
                        "diff" to text(diff),
                    ),
                ),
            ),
        )
        val turn = obj("id" to text(turnId), "items" to JsonValue.Array(listOf(item)))
        return CanonicalThread(
            canonicalThreadId = threadId,
            title = "thread",
            project = ProjectIdentity.Temporary,
            projectLabel = "临时对话",
            updatedAtMillis = BigDecimal.ZERO,
            snapshot = obj(
                "harnessId" to text("codex"),
                "readOnly" to JsonValue.Bool(false),
                "turns" to JsonValue.Array(listOf(turn)),
            ),
        )
    }

    private fun request(id: JsonValue, harnessId: String, threadId: String) = obj(
        "id" to id,
        "method" to text("item/commandExecution/requestApproval"),
        "harnessId" to text(harnessId),
        "params" to obj("threadId" to text(threadId), "command" to text("git status")),
    )

    private fun reply(request: JsonValue, hostKey: String, harnessId: String, threadId: String) = ApprovalReply(
        hostKey,
        harnessId,
        threadId,
        request,
        obj("id" to request["id"]!!),
    )

    private fun thread(harnessId: String, readOnly: Boolean, threadId: String): CanonicalThread = CanonicalThread(
        canonicalThreadId = threadId,
        title = "thread",
        project = ProjectIdentity.Temporary,
        projectLabel = "临时对话",
        updatedAtMillis = BigDecimal.ZERO,
        snapshot = obj("harnessId" to text(harnessId), "readOnly" to JsonValue.Bool(readOnly)),
    )

    private fun obj(vararg values: Pair<String, JsonValue>) = JsonValue.Object(values.toMap())
    private fun text(value: String) = JsonValue.StringValue(value)
    private fun strings(vararg values: String) = JsonValue.Array(values.map(::text))
}
