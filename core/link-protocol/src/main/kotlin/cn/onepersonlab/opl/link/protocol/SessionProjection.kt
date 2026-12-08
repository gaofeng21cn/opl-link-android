package cn.onepersonlab.opl.link.protocol

import java.math.BigDecimal
import java.util.UUID

sealed interface ProjectIdentity {
    data class Canonical(val id: String) : ProjectIdentity
    data class Workspace(val path: String) : ProjectIdentity
    data object Temporary : ProjectIdentity
}

data class SanitizedUserMessage(
    val text: String,
    val hadCrossBackendHandoff: Boolean = false,
)

data class CanonicalThread(
    val canonicalThreadId: String,
    val title: String,
    val project: ProjectIdentity,
    val projectLabel: String,
    val updatedAtMillis: BigDecimal,
    val snapshot: JsonValue,
    val archived: Boolean = false,
) {
    val harnessId: String get() = snapshot["harnessId"]?.string ?: "codex"
    val readOnly: Boolean get() = snapshot["readOnly"]?.boolean == true || harnessId == "antigravity-desktop"
    internal val ownerKey get() = harnessId to canonicalThreadId

    companion object {
        private val scratch = listOf(
            "^(?:/private)?/tmp(?:/|$)",
            "/(?:\\.opl-scratch|scratch)(?:/|$)",
            "^/Users/[^/]+/Documents/Codex(?:/|$)",
            "^/home/[^/]+/Documents/Codex(?:/|$)",
            "^[a-z]:/Users/[^/]+/Documents/Codex(?:/|$)",
            "^/mnt/[a-z]/Users/[^/]+/Documents/Codex(?:/|$)",
            "/(?:Library/Application Support/One Person Lab/opl-data|\\.opl-app-data)/conversations(?:/[^/]+)*/codex-temp-[^/]+$",
            "antigravity-(?:probe|real-chain|chain-smoke|installed-recovery)-",
            "agy-route-check",
        ).map { Regex(it, RegexOption.IGNORE_CASE) }
        private val manySlashes = Regex("/{2,}")
        private val millisThreshold = BigDecimal("10000000000")
        private val userRequest = Regex("""(?i)<USER_REQUEST>[\s\p{Z}]*([\s\S]*?)[\s\p{Z}]*</USER_REQUEST>""")
        private val hiddenTags = listOf(
            "system-reminder", "available_skills", "skill_content", "ADDITIONAL_METADATA",
            "USER_SETTINGS_CHANGE", "CONTEXT_SUMMARY", "SYSTEM_MESSAGE", "proposed_plan", "task_notification",
            "opl_cross_backend_handoff", "opl_runtime_capabilities", "opl_standard_agent_selection",
            "opl_invoked_skills", "opl_local_attachments", "opl_developer_instructions",
        )
        private val hiddenBlocksAndTails = hiddenTags.flatMap { tag ->
            listOf(
                Regex("""(?i)<${tag}\b[^>]*>[\s\S]*?</${tag}>"""),
                Regex("""(?i)<${tag}\b[^>]*>[\s\S]*$"""),
            )
        }
        private val strayTag = Regex("""(?i)</?(?:USER_REQUEST|${hiddenTags.joinToString("|")})[^>]*>""")
        private val lineNoise = listOf(
            Regex("""(?im)^.*(?:The current local time is:|The user changed setting\b|Time sampled while preparing turn\b|Browser time zone for this request:|Elapsed since the preceding model-visible message:)[^\n]*$"""),
            Regex("""(?im)^\[Application time context:[^\]]*\][\s\p{Z}]*$"""),
            Regex("""(?im)^(?:(?:user|用户)[\s\p{Z}]*[:：][\s\p{Z}]*)?\[model changed:[^\]]*\][\s\p{Z}]*$"""),
            Regex("""(?im)^(?:以下是先前会话记录.*|The following information describes your current session:.*|Current working directory:.*|Current DSH .*|Current DeepSeek Harness .*|Approval prompts are disabled.*|You are the root agent.*|To message other agents.*|Use list_agents.*|Instructions from:.*|A skill is a reusable set of.*)$"""),
        )
        private val rolePrefix = Regex("""(?i)^(?:user|assistant|用户)[\s\p{Z}]*[:：][\s\p{Z}]*""")
        private val headingPrefix = Regex("""^#+[\s\p{Z}]*""")
        private val whitespace = Regex("""[\s\p{Z}]+""")
        private val boilerplateHeading = Regex(
            """(?i)^(?:#{1,6}\s*)?(?:user\s+prompt|user\s+request|会话上下文|context\s+summary|当前用户请求|current\s+user\s+request)\s*[:：]?$""",
        )
        private val punctuationOnly = Regex("""^["'“”‘’.,:;!?-]+$""")

        fun sanitizeDisplayText(raw: String): String {
            var text = raw.replace("\r\n", "\n").replace('\r', '\n')
            userRequest.find(text)?.let { text = it.groupValues[1] }
            for (pattern in hiddenBlocksAndTails) text = pattern.replace(text, "")
            text = strayTag.replace(text, "")
            for (pattern in lineNoise) text = pattern.replace(text, "")
            return text.lineSequence().map { rawLine ->
                val unprefixed = headingPrefix.replace(rolePrefix.replace(rawLine, ""), "")
                whitespace.replace(unprefixed, " ").trim()
            }.firstOrNull { line ->
                line.isNotEmpty() && !boilerplateHeading.matches(line) && !punctuationOnly.matches(line)
            }.orEmpty()
        }

        private val handoffBlock = Regex(
            """(?i)<opl_cross_backend_handoff\b[^>]*>[\s\S]*?(?:</opl_cross_backend_handoff>|$)""",
        )
        private val oplInjectedBlocks = Regex(
            """(?i)<(?:opl_cross_backend_handoff|opl_runtime_capabilities|opl_standard_agent_selection|opl_invoked_skills|opl_local_attachments|opl_developer_instructions)\b[^>]*>[\s\S]*?(?:</(?:opl_cross_backend_handoff|opl_runtime_capabilities|opl_standard_agent_selection|opl_invoked_skills|opl_local_attachments|opl_developer_instructions)>|$)""",
        )
        private val appTimeContext = Regex("""\[Application time context:[^\]]*\]""")
        private val excessBlankLines = Regex("""\n{3,}""")

        fun sanitizeUserMessageBody(raw: String): SanitizedUserMessage {
            if (!raw.contains("<opl_", ignoreCase = true) && !raw.contains("[Application time context:")) {
                return SanitizedUserMessage(raw, hadCrossBackendHandoff = false)
            }
            val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
            val hadHandoff = handoffBlock.containsMatchIn(normalized)
            var cleaned = oplInjectedBlocks.replace(normalized, "\n")
            cleaned = appTimeContext.replace(cleaned, "\n")
            cleaned = excessBlankLines.replace(cleaned, "\n\n").trim()
            return SanitizedUserMessage(
                text = cleaned.ifEmpty { normalized.trim() },
                hadCrossBackendHandoff = hadHandoff,
            )
        }

        fun decode(value: JsonValue): CanonicalThread {
            val id = sequenceOf("canonicalThreadId", "canonical_thread_id", "id", "threadId")
                .mapNotNull { value[it]?.string }.firstOrNull { it.isNotBlank() }
                ?: throw WireException("Missing canonical thread ID")
            val title = sequenceOf("name", "title", "summary", "preview")
                .mapNotNull { value[it]?.string }.map(::sanitizeDisplayText).firstOrNull { it.isNotEmpty() }
                ?: "新对话"
            val workspace = (value["workspace"]?.string ?: value["cwd"]?.string).orEmpty().trim()
            val extra = value["extra"]
            val projectId = sequenceOf(
                value["canonicalProjectId"], value["canonical_project_id"],
                extra?.get("canonicalProjectId"), extra?.get("canonical_project_id"), value["projectId"],
            ).mapNotNull { it?.string?.trim() }.firstOrNull { it.isNotEmpty() }
            val temporary = sequenceOf(
                value["isTemporaryWorkspace"], value["is_temporary_workspace"],
                extra?.get("isTemporaryWorkspace"), extra?.get("is_temporary_workspace"),
            ).any { it?.boolean == true }
            val normalizedScratchPath = workspace.replace('\\', '/').replace(manySlashes, "/")
            val project = when {
                projectId != null -> ProjectIdentity.Canonical(projectId)
                temporary || workspace.isEmpty() || scratch.any { it.containsMatchIn(normalizedScratchPath) } -> ProjectIdentity.Temporary
                else -> ProjectIdentity.Workspace(workspace)
            }
            val label = if (project == ProjectIdentity.Temporary) "临时对话"
            else value["projectLabel"]?.string ?: value["projectName"]?.string ?:
                (projectId ?: workspace).trimEnd('/', '\\').replace('\\', '/').substringAfterLast('/')
            val archived = value["archived"]?.boolean == true
            val timestamp = (value["updatedAt"] as? JsonValue.Number)?.value ?: BigDecimal.ZERO
            val millis = if (timestamp > millisThreshold) timestamp else timestamp.movePointRight(3)
            return CanonicalThread(id, title, project, label, millis, value, archived)
        }
    }
}

object CanonicalDirectory {
    private val threadComparator = compareByDescending<CanonicalThread>(CanonicalThread::updatedAtMillis)

    fun decode(value: JsonValue): List<CanonicalThread> {
        val rows = (value as? JsonValue.Array)?.values ?: (value["data"] as? JsonValue.Array)?.values.orEmpty()
        val unique = linkedMapOf<Pair<String, String>, CanonicalThread>()
        for (row in rows) {
            val thread = try {
                CanonicalThread.decode(row)
            } catch (_: WireException) {
                continue
            }
            val previous = unique[thread.ownerKey]
            if (previous == null || thread.updatedAtMillis > previous.updatedAtMillis) {
                unique[thread.ownerKey] = thread
            }
        }
        return unique.values.sortedWith(threadComparator)
    }

    fun group(threads: List<CanonicalThread>): Map<ProjectIdentity, List<CanonicalThread>> {
        val grouped = threads.groupBy(CanonicalThread::project)
            .mapValues { (_, list) -> list.sortedWith(threadComparator) }
        return grouped.entries.sortedWith { left, right ->
            val leftTemp = left.key == ProjectIdentity.Temporary
            val rightTemp = right.key == ProjectIdentity.Temporary
            if (leftTemp != rightTemp) return@sortedWith if (leftTemp) 1 else -1
            val leftMax = left.value.firstOrNull()?.updatedAtMillis ?: BigDecimal.ZERO
            val rightMax = right.value.firstOrNull()?.updatedAtMillis ?: BigDecimal.ZERO
            val timeCmp = rightMax.compareTo(leftMax)
            if (timeCmp != 0) return@sortedWith timeCmp
            projectSortKey(left.key).compareTo(projectSortKey(right.key))
        }.associateTo(linkedMapOf()) { it.key to it.value }
    }

    private fun projectSortKey(project: ProjectIdentity): String = when (project) {
        is ProjectIdentity.Canonical -> "0:${project.id}"
        is ProjectIdentity.Workspace -> "1:${project.path}"
        ProjectIdentity.Temporary -> "2:temporary"
    }
}

/** New epochs keep reading state and invalidate delayed responses from the old connection. */
class SessionProjection(
    previous: SessionProjection? = null,
    private val clockMillis: () -> Long = ::monotonicMillis,
) {
    val epoch: UUID = UUID.randomUUID()
    var conversations: List<CanonicalThread> = previous?.conversations.orEmpty()
        private set
    var selected: CanonicalThread? = previous?.selected
        private set

    private var refreshDue: Long? = null

    fun replaceDirectory(value: JsonValue, responseEpoch: UUID): Boolean {
        if (responseEpoch != epoch) return false
        conversations = CanonicalDirectory.decode(value)
        return true
    }

    fun replaceThread(value: JsonValue, responseEpoch: UUID): Boolean {
        if (responseEpoch != epoch) return false
        val thread = CanonicalThread.decode(value["thread"] ?: value)
        if (selected?.ownerKey != thread.ownerKey) refreshDue = null
        selected = thread
        conversations = conversations.map {
            if (it.ownerKey == thread.ownerKey && it.updatedAtMillis <= thread.updatedAtMillis) thread
            else it
        }
        return true
    }

    /**
     * Owner SSE has no snapshot cursor. Text and lifecycle events schedule a read
     * of the selected thread without merging event text into the snapshot.
     */
    fun observe(event: OwnerEvent) {
        val thread = selected ?: return
        if (event.params["harnessId"]?.string?.let { it != thread.harnessId } == true) return
        if (event.threadId != null && event.threadId != thread.canonicalThreadId) return
        if (event.cursorlessDelta || event.method.startsWith("item/") || event.method.startsWith("turn/")) {
            if (refreshDue == null) refreshDue = clockMillis() + DELTA_COALESCE_MILLIS
        }
    }

    /** The caller sends readThread for this ID. Deltas arriving during that read schedule another. */
    fun takeThreadReread(): String? {
        val due = refreshDue ?: return null
        if (clockMillis() < due) return null
        refreshDue = null
        return selected?.canonicalThreadId
    }

    companion object {
        const val DELTA_COALESCE_MILLIS = 350L
    }
}
