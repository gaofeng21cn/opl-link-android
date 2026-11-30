package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import cn.onepersonlab.opl.link.protocol.WireException
import org.junit.Assert.*
import org.junit.Test

class ThreadCacheWindowTest {
    @Test fun mobileReadsUseOwnerRevisionAndPreserveWindowWhilePaging() {
        val original = thread("h", "t", 26, 40, 15, 25, "rev-a")
        val active = windowed("h", "t")
        var query = obj()
        val merged = active.refresh(original, { input ->
            query = input
            thread("h", "t", 40, 41, 2, 39, "rev-b")
        })
        assertEquals("h", query["harnessId"]?.string)
        assertEquals("rev-a", query["ifRevision"]?.string)
        assertEquals("turn-40", query["afterTurnId"]?.string)
        assertEquals((26..41).map(::turnId), merged.turns().map { it["id"]?.string })
        assertEquals(JsonValue.Bool(true), merged["hasOlderTurns"])
        assertEquals(JsonValue.StringValue("turn-26"), merged["oldestTurnId"])

        val previousSize = merged.turns().size
        val first = merged.turns().first()["id"]?.string
        val expanded = active.older(merged, { input ->
            query = input
            val end = 11..25
            thread("h", "t", 11, 41, 15, 10, "rev-b", end)
        })
        assertEquals(first, query["beforeTurnId"]?.string)
        assertEquals(previousSize + 15, expanded.turns().size)
        assertEquals("turn-11", expanded["oldestTurnId"]?.string)
        assertTrue(expanded["hasOlderTurns"]?.boolean == true)
    }

    @Test fun unchangedRevisionKeepsCachedSnapshotOnlyWhenRevisionAndIdentityMatch() {
        val cached = thread("h", "t", 19, 21, 3, 18, "rev")
        var input = obj()
        val result = windowed("h", "t").refresh(cached, { request ->
            input = request
            obj("id" to str("t"), "threadId" to str("t"), "revision" to str("rev"),
                "unchanged" to JsonValue.Bool(true), "totalTurns" to num(21))
        })
        assertEquals(cached, result)
        assertEquals("rev", input["ifRevision"]?.string)
        assertEquals("turn-21", input["afterTurnId"]?.string)

        assertThrows(WireException::class.java) {
            windowed("h", "t").refresh(cached, read = {
                obj("id" to str("wrong"), "revision" to str("rev"), "unchanged" to JsonValue.Bool(true))
            })
        }
    }

    @Test fun overlappingPagesAreRejectedAndLegacyStudioDoesNotReceiveWindowFields() {
        assertThrows(WireException::class.java) {
            windowed("h", "t").older(thread("h", "t", 26, 40, 15, 25, "rev"), read = {
                thread("h", "t", 26, 40, 15, 25, "rev", 26..40)
            })
        }

        var query = obj()
        val result = ThreadCacheWindow("codex", "t", legacyStudio = true, windowed = false).refresh(null, read = { input ->
            query = input
            thread("codex", "t", 1, 1, 1, 0, "rev")
        })
        assertNull(query["harnessId"])
        assertNull(query["tailTurns"])
        assertNull(query["slim"])
        assertEquals(1, result.turns().size)
    }

    @Test fun recoveredCachedPagesNeverMixHarnessIds() {
        val cache = windowed("dsh", "same-id")
        assertThrows(WireException::class.java) {
            cache.refresh(null, read = { thread("codex", "same-id", 1, 1, 1, 0, "rev") })
        }
    }

    private fun windowed(harness: String, thread: String) =
        ThreadCacheWindow(harness, thread, legacyStudio = false, windowed = true)

    private fun thread(
        harness: String, id: String, start: Int, total: Int, count: Int, oldCount: Int,
        revision: String, ids: IntRange = start until start + count,
    ) = obj(
        "id" to str(id), "canonicalThreadId" to str(id), "harnessId" to str(harness),
        "name" to str("Conversation"), "updatedAt" to num(total.toLong()),
        "revision" to str(revision), "totalTurns" to num(total.toLong()),
        "hasOlderTurns" to JsonValue.Bool(start > 1 || oldCount > 0),
        "oldestTurnId" to ids.firstOrNull()?.let { str(turnId(it)) },
        "turns" to JsonValue.Array(ids.map { obj("id" to str(turnId(it)), "status" to str("completed"),
            "items" to JsonValue.Array(emptyList())) }),
    )

    private fun turnId(number: Int) = "turn-$number"
    private fun JsonValue.Object.turns() = (this["turns"] as JsonValue.Array).values
}
