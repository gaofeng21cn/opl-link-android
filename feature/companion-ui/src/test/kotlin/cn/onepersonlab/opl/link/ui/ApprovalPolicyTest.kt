package cn.onepersonlab.opl.link.ui

import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.ProjectIdentity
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
