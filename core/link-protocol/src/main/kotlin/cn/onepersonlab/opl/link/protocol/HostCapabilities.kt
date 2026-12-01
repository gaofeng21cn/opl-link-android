package cn.onepersonlab.opl.link.protocol

data class Harness(
    val id: String,
    val name: String,
    val online: Boolean,
    val writable: Boolean,
    val capabilities: Set<String>,
) {
    fun supports(method: LinkInvokeMethod, thread: CanonicalThread? = null): Boolean =
        online && method.name in capabilities && (thread == null || thread.harnessId == id) &&
            (!method.mutates || method == LinkInvokeMethod.setArchived || (writable && thread?.readOnly != true))
}

data class HostCapabilities(val name: String, val harnesses: List<Harness>, val legacyStudio: Boolean) {
    companion object {
        fun decode(value: JsonValue): HostCapabilities {
            wireCheck(value["schema"]?.string == LinkInvokeRequest.SCHEMA)
            val name = value["host"]?.get("name")?.string ?: "电脑"
            val features = strings(value["capabilities"])
            val descriptors = value["harnesses"] ?: return HostCapabilities(
                name, listOf(Harness("codex", "Codex", true, true, features)), true,
            )
            val rows = (descriptors as? JsonValue.Array)?.values ?: throw WireException("Invalid harness directory")
            val harnesses = rows.map { row ->
                val id = row["id"]?.string ?: throw WireException("Missing Harness ID")
                wireCheck(id.isNotBlank())
                val declared = strings(row["capabilities"])
                val methods = declared.intersect(features).toMutableSet()
                if ("download" in declared) methods.add("download")
                // The Host projects single items for every adapter implementing readThread.
                if ("readThread" in methods && "readThreadItem" in features) methods.add("readThreadItem")
                if ("handoffFromReadOnly" in declared && "startTurn" in methods)
                    methods.add("handoffFromReadOnly")
                Harness(id, row["name"]?.string ?: id, row["online"]?.boolean == true && row["enabled"]?.boolean != false,
                    id != "antigravity-desktop" && row["mode"]?.string == "readwrite", methods)
            }
            wireCheck(harnesses.distinctBy(Harness::id).size == harnesses.size)
            return HostCapabilities(name, harnesses, false)
        }

        private fun strings(value: JsonValue?): Set<String> =
            (value as? JsonValue.Array)?.values?.mapNotNull { it.string }?.toSet().orEmpty()
    }
}
