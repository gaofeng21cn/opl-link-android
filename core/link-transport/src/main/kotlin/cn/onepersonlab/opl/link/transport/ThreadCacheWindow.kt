package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.WireException

/** The Host returns an inclusive tail cursor and an exclusive older-page cursor. */
internal class ThreadCacheWindow(
    private val harnessId: String,
    private val threadId: String,
    private val legacyStudio: Boolean,
    private val windowed: Boolean,
) {
    init {
        require(harnessId.isNotBlank() && threadId.isNotBlank())
        require(!legacyStudio || harnessId == "codex")
    }

    fun refresh(
        previous: JsonValue.Object?, read: (JsonValue.Object) -> JsonValue,
        activeTail: Boolean = true,
    ): JsonValue.Object {
        previous?.let(::verifySnapshot)
        val anchor = previous?.turns()?.lastOrNull()?.id()?.takeIf { windowed && activeTail }
        val revision = previous?.get("revision")?.string?.takeIf { windowed && it.isNotBlank() }
        val response = unwrap(read(query(after = anchor, revision = revision)))
        if (response["unchanged"]?.boolean == true) {
            if (previous == null || revision == null || revision != response["revision"]?.string ||
                (response["id"] ?: response["threadId"])?.string != threadId) throw WireException("缓存版本与设备不符")
            return previous
        }
        verifySnapshot(response)
        if (anchor == null || previous == null) return response
        val tail = response.turns()
        val older = previous.turns().dropLast(1)
        val merged = older + tail
        // A deleted anchor falls back to the Host's latest window. Never bridge the gap.
        if (tail.firstOrNull()?.id() != anchor || !distinct(merged)) return freshOrWindow(response, read)
        val prevTotal = previous.total()
        val total = response.total()
        if (prevTotal == null || total == null || prevTotal + tail.size - 1L != total) {
            return freshOrWindow(response, read)
        }
        return merge(response, merged, previous["hasOlderTurns"]?.boolean == true)
    }

    fun older(previous: JsonValue.Object?, read: (JsonValue.Object) -> JsonValue): JsonValue.Object {
        if (previous == null) return refresh(null, read)
        verifySnapshot(previous)
        if (!windowed || previous["hasOlderTurns"]?.boolean != true) return previous
        val tail = previous.turns()
        val before = tail.firstOrNull()?.id() ?: throw WireException("缺少历史分页游标")
        val page = unwrap(read(query(before = before)))
        verifySnapshot(page)
        if (page["revision"]?.string == null || page["revision"]?.string != previous["revision"]?.string ||
            page.total() != previous.total()) {
            // The Host changed while older turns were loading. Resume from a consistent tail.
            return refresh(null, read)
        }
        val combined = page.turns() + tail
        if (!distinct(combined) || combined.size > (page.total() ?: Long.MAX_VALUE) ||
            page.turns().isEmpty() && page["hasOlderTurns"]?.boolean == true) throw WireException("设备返回的分页不连续")
        return merge(previous, combined, page["hasOlderTurns"]?.boolean == true)
    }

    private fun freshOrWindow(response: JsonValue.Object, read: (JsonValue.Object) -> JsonValue): JsonValue.Object {
        // An afterTurnId response can contain just the anchor. Fetch the usual first
        // screen when the previous prefix can no longer be joined to that anchor.
        return if (response["hasOlderTurns"]?.boolean == true && response.turns().size < 15) refresh(null, read) else response
    }

    private fun query(before: String? = null, after: String? = null, revision: String? = null) = obj(
        "threadId" to str(threadId), "includeTurns" to JsonValue.Bool(true),
        "harnessId" to if (legacyStudio) null else str(harnessId),
        "slim" to if (windowed) JsonValue.Bool(true) else null,
        "tailTurns" to if (windowed) num(15) else null,
        "beforeTurnId" to before?.let(::str), "afterTurnId" to after?.let(::str), "ifRevision" to revision?.let(::str),
    )

    private fun unwrap(value: JsonValue): JsonValue.Object =
        (value["thread"] ?: value) as? JsonValue.Object ?: throw WireException("无效的对话快照")

    private fun verifySnapshot(value: JsonValue.Object) {
        val thread = CanonicalThread.decode(value)
        if (thread.canonicalThreadId != threadId || thread.harnessId != harnessId || !distinct(value.turns())) {
            throw WireException("设备返回了不同的对话或重复轮次")
        }
        val turns = value.turns()
        val total = value.total()
        if (total != null && total < turns.size) throw WireException("无效的对话轮数")
        val cursor = value["oldestTurnId"]?.string
        if (cursor != null && cursor != turns.firstOrNull()?.id()) throw WireException("无效的历史分页游标")
    }

    private fun JsonValue.Object.turns(): List<JsonValue> =
        (this["turns"] as? JsonValue.Array)?.values ?: throw WireException("缺少对话轮次")

    private fun JsonValue.Object.total(): Long? =
        this["totalTurns"]?.let { cn.onepersonlab.opl.link.protocol.RemoteWire.integer(it) }

    private fun JsonValue.id(): String =
        this["id"]?.string?.takeIf(String::isNotBlank) ?: throw WireException("缺少轮次标识")

    private fun distinct(turns: List<JsonValue>): Boolean {
        val ids = HashSet<String>()
        return turns.all { ids.add(it.id()) }
    }

    private fun merge(snapshot: JsonValue.Object, turns: List<JsonValue>, hasOlder: Boolean): JsonValue.Object =
        JsonValue.Object(snapshot.fields + mapOf(
            "turns" to JsonValue.Array(turns), "oldestTurnId" to (turns.firstOrNull()?.id()?.let(::str) ?: JsonValue.Null),
            "hasOlderTurns" to JsonValue.Bool(hasOlder),
        ))
}
