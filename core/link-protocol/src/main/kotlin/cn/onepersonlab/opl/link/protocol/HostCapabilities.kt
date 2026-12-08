package cn.onepersonlab.opl.link.protocol

data class Harness(
    val id: String,
    val name: String,
    val online: Boolean,
    val writable: Boolean,
    val capabilities: Set<String>,
    val kind: String = id,
    val statusDetail: String? = null,
) {
    val filterId: String get() = canonicalFilterId(id, kind)
    val displayName: String get() = canonicalDisplayName(id, kind, name)
    val executionDisplayName: String get() = executionDisplayName(id, kind, name)
    val supportsModels: Boolean get() = "readCodexModels" in capabilities
    val modelBehaviorDescription: String
        get() = if (supportsModels) "支持指定模型与思考深度" else "沿用当前电脑上的默认模型配置"

    fun supports(method: LinkInvokeMethod, thread: CanonicalThread? = null): Boolean =
        online && method.name in capabilities && (thread == null || thread.harnessId == id) &&
            (!method.mutates || method == LinkInvokeMethod.setArchived || (writable && thread?.readOnly != true))

    companion object {
        private val CANONICAL_FILTER_ORDER = listOf(
            "codex", "claude", "antigravity", "dsh",
            "gemini", "cursor", "opencode", "copilot", "kimi", "qwen",
        )

        fun canonicalFilterId(id: String?, kind: String? = null): String {
            val rawId = id.orEmpty().trim().lowercase()
            if (rawId in setOf("antigravity-cli", "antigravity-desktop", "antigravity")) return "antigravity"
            if (rawId.isNotEmpty()) return rawId
            val rawKind = kind.orEmpty().trim().lowercase()
            if (rawKind == "antigravity") return "antigravity"
            if (rawKind.isNotEmpty()) return rawKind
            return "codex"
        }

        fun canonicalDisplayName(id: String?, kind: String? = null, fallback: String? = null): String {
            return when (val key = canonicalFilterId(id, kind)) {
                "codex" -> "Codex"
                "claude" -> "Claude Code"
                "antigravity" -> "Antigravity"
                "dsh" -> "DeepSeek Harness"
                "opencode" -> "OpenCode"
                "cursor" -> "Cursor"
                "copilot" -> "Copilot CLI"
                "kimi" -> "Kimi"
                "qwen" -> "Qwen Code"
                "gemini" -> "Gemini CLI"
                else -> {
                    val trimmed = fallback.orEmpty().trim()
                    if (trimmed.isNotEmpty() && !trimmed.equals("AGY", ignoreCase = true) &&
                        !trimmed.equals("DSH", ignoreCase = true)
                    ) trimmed else key.ifEmpty { "Codex" }
                }
            }
        }

        fun executionDisplayName(id: String?, kind: String? = null, fallback: String? = null): String =
            when (id.orEmpty().trim().lowercase()) {
                "antigravity-cli" -> "Antigravity CLI"
                "antigravity-desktop" -> "Antigravity 桌面版"
                else -> canonicalDisplayName(id, kind, fallback)
            }

        fun filterSortRank(filterId: String): Int =
            CANONICAL_FILTER_ORDER.indexOf(filterId).let { if (it >= 0) it else 99 }
    }
}

data class HostCapabilities(val name: String, val harnesses: List<Harness>, val legacyStudio: Boolean) {
    companion object {
        fun decode(value: JsonValue): HostCapabilities {
            wireCheck(value["schema"]?.string == LinkInvokeRequest.SCHEMA)
            val name = value["host"]?.get("name")?.string ?: "电脑"
            val features = strings(value["capabilities"])
            val descriptors = value["harnesses"] ?: return HostCapabilities(
                name, listOf(Harness("codex", "Codex", true, true, features, kind = "codex")), true,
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
                Harness(
                    id = id,
                    name = row["name"]?.string ?: id,
                    online = row["online"]?.boolean == true && row["enabled"]?.boolean != false,
                    writable = id != "antigravity-desktop" && row["mode"]?.string == "readwrite",
                    capabilities = methods,
                    kind = row["kind"]?.string ?: id,
                    statusDetail = row["statusDetail"]?.string,
                )
            }
            wireCheck(harnesses.distinctBy(Harness::id).size == harnesses.size)
            return HostCapabilities(name, harnesses, false)
        }

        private fun strings(value: JsonValue?): Set<String> =
            (value as? JsonValue.Array)?.values?.mapNotNull { it.string }?.toSet().orEmpty()
    }
}
