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
        get() = if (supportsModels) "支持指定模型与思考深度" else "沿用当前设备上的默认模型配置"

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
                "dsh" -> "协作工作台"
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

enum class HostPlatformKind(
    val displayLabel: String,
    val emptyDirectoryLabel: String,
    val statusSubject: String,
) {
    MAC("Mac", "Mac", "Mac"),
    WINDOWS("Windows", "Windows", "Windows"),
    LINUX("Linux", "Linux", "Linux"),
    ANDROID("Android 平板", "Android 平板", "Android 平板"),
    CLOUD("云端工作空间", "云端工作空间", "云端工作空间"),
    DEVICE("设备", "设备", "设备");
}

data class HostPlatformInfo(
    val kind: HostPlatformKind,
    val displayLabel: String,
) {
    companion object {
        private val MAC_WORD = Regex("""\bmac\b""")
        private val PAD_WORD = Regex("""\bpad\b""")
        private val WIN_WORD = Regex("""\bwin(32|64)?\b""")

        fun resolve(platform: String?, fallbackName: String? = null): HostPlatformInfo {
            val normalized = platform?.trim()?.lowercase().orEmpty()
            val kind = when {
                normalized in setOf("darwin", "macos", "mac", "osx") -> HostPlatformKind.MAC
                normalized in setOf("win32", "windows", "win") -> HostPlatformKind.WINDOWS
                normalized in setOf("linux", "ubuntu", "debian") -> HostPlatformKind.LINUX
                normalized == "android" -> HostPlatformKind.ANDROID
                normalized in setOf("cloud", "docker", "container", "sandbox", "remote-cloud") -> HostPlatformKind.CLOUD
                else -> {
                    val hint = fallbackName?.trim()?.lowercase().orEmpty()
                    when {
                        "macbook" in hint || "imac" in hint || "mac mini" in hint ||
                            "mac studio" in hint || "mac pro" in hint || MAC_WORD.containsMatchIn(hint) -> HostPlatformKind.MAC
                        "galaxy tab" in hint || "tablet" in hint || "android" in hint ||
                            "平板" in hint || PAD_WORD.containsMatchIn(hint) -> HostPlatformKind.ANDROID
                        "windows" in hint || WIN_WORD.containsMatchIn(hint) -> HostPlatformKind.WINDOWS
                        "linux" in hint || "ubuntu" in hint || "debian" in hint -> HostPlatformKind.LINUX
                        "cloud" in hint || "docker" in hint || "云端" in hint -> HostPlatformKind.CLOUD
                        else -> HostPlatformKind.DEVICE
                    }
                }
            }
            return HostPlatformInfo(kind = kind, displayLabel = kind.displayLabel)
        }
    }
}

data class HostCapabilities(
    val name: String,
    val harnesses: List<Harness>,
    val legacyStudio: Boolean,
    val platform: String? = null,
) {
    val platformInfo: HostPlatformInfo get() = HostPlatformInfo.resolve(platform, name)

    companion object {
        fun decode(value: JsonValue): HostCapabilities {
            wireCheck(value["schema"]?.string == LinkInvokeRequest.SCHEMA)
            val host = value["host"]
            val name = host?.get("name")?.string ?: "设备"
            val platform = host?.get("platform")?.string?.trim()?.takeIf { it.isNotEmpty() }
            val features = strings(value["capabilities"])
            val descriptors = value["harnesses"] ?: return HostCapabilities(
                name, listOf(Harness("codex", "Codex", true, true, features, kind = "codex")), true, platform,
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
            return HostCapabilities(name, harnesses, false, platform)
        }

        private fun strings(value: JsonValue?): Set<String> =
            (value as? JsonValue.Array)?.values?.mapNotNull { it.string }?.toSet().orEmpty()
    }
}
