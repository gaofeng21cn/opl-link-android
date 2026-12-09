package cn.onepersonlab.opl.link.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.JsonValue

private const val commandApproval = "item/commandExecution/requestApproval"
private const val fileApproval = "item/fileChange/requestApproval"
private const val questionRequest = "item/tool/requestUserInput"

/** Carries the original owner scope so callers can revalidate it before dispatch. */
internal data class ApprovalReply(
    val hostKey: String,
    val harnessId: String,
    val threadId: String,
    val request: JsonValue,
    val payload: JsonValue.Object,
)

/** A response can only follow a fresh pending-list read for the same owner. */
internal fun ApprovalReply.matches(
    connectedHostKey: String,
    currentThread: CanonicalThread,
    pending: List<JsonValue>,
): Boolean {
    if (connectedHostKey != hostKey || currentThread.canonicalThreadId != threadId ||
        currentThread.harnessId != harnessId || currentThread.readOnly) return false

    val originalId = request["id"] ?: return false
    if (originalId !is JsonValue.StringValue && originalId !is JsonValue.Number) return false
    return pending.any { candidate ->
        candidate["id"] == originalId &&
            candidate["method"] == request["method"] &&
            (candidate["harnessId"]?.string ?: "codex") == harnessId &&
            candidate["params"] == request["params"] &&
            candidate["params"]?.get("threadId")?.string == threadId
    }
}

internal fun approvalPayload(request: JsonValue, harnessId: String, result: JsonValue.Object): JsonValue.Object {
    val id = request["id"] ?: throw IllegalArgumentException("缺少审批请求 ID")
    require(id is JsonValue.StringValue || id is JsonValue.Number) { "审批请求 ID 类型无效" }
    require(request["harnessId"]?.string == null || request["harnessId"]?.string == harnessId) {
        "请求所属工具已变化"
    }
    return JsonValue.Object(buildMap {
        put("id", id)
        if (harnessId != "codex" || request["harnessId"] != null) put("harnessId", JsonValue.StringValue(harnessId))
        put("response", JsonValue.Object(mapOf("result" to result)))
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ApprovalPanel(
    hostKey: String,
    request: JsonValue,
    thread: CanonicalThread,
    enabled: Boolean,
    submit: (ApprovalReply) -> Unit,
    dismiss: () -> Unit,
    onReloadItem: ((String, String, (JsonValue) -> Unit) -> Unit)? = null,
) {
    val params = request["params"] ?: JsonValue.Null
    val method = request["method"]?.string
    val belongsToThread = params["threadId"]?.string == thread.canonicalThreadId &&
        (request["harnessId"]?.string ?: "codex") == thread.harnessId
    var reloadedItem by remember(request["id"], params) { mutableStateOf<JsonValue?>(null) }
    var reloadBusy by remember(request["id"], params) { mutableStateOf(false) }
    val effectiveThread = remember(thread, reloadedItem, params) {
        val loaded = reloadedItem
        val turnId = params["turnId"]?.string
        if (loaded == null || turnId.isNullOrBlank()) thread
        else patchThreadWithReloadedItem(thread, turnId, loaded)
    }
    val writable = enabled && belongsToThread && !thread.readOnly && request["id"]?.let {
        it is JsonValue.StringValue || it is JsonValue.Number
    } == true
    fun respond(result: JsonValue.Object) {
        val harnessId = request["harnessId"]?.string ?: thread.harnessId
        val payload = approvalPayload(request, harnessId, result)
        submit(ApprovalReply(hostKey, harnessId, thread.canonicalThreadId, request, payload))
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.align(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth()
                .fillMaxHeight(0.92f).imePadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(thread.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (method == questionRequest && belongsToThread) {
                key(request["id"], params) { Questions(params["questions"].listValues(), writable, ::respond) }
            } else {
                val presentation = remember(request, params, effectiveThread.snapshot) {
                    evaluateApprovalPresentation(effectiveThread, request, params)
                }
                val reloadTurnId = params["turnId"]?.string
                val reloadItemId = params["itemId"]?.string
                fun triggerReload() {
                    val loader = onReloadItem ?: return
                    if (reloadBusy || reloadTurnId.isNullOrBlank() || reloadItemId.isNullOrBlank()) return
                    reloadBusy = true
                    loader(reloadTurnId, reloadItemId) { response ->
                        reloadBusy = false
                        val candidate = response["item"]
                        if (candidate != null && candidate["id"]?.string == reloadItemId) {
                            reloadedItem = candidate
                        }
                    }
                }
                LaunchedEffect(request["id"], params, presentation.showLargeOrIncompleteBanner) {
                    if (presentation.showLargeOrIncompleteBanner && reloadedItem == null && onReloadItem != null) {
                        triggerReload()
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (belongsToThread && presentation.isApproval) "操作审批" else "请在原设备上处理", style = MaterialTheme.typography.headlineSmall)
                    params["reason"]?.string?.let { Text(it) }
                    params["cwd"]?.string?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (!presentation.command.isNullOrEmpty()) ScopeText(presentation.command)
                    if (presentation.showLargeOrIncompleteBanner) {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "部分变更内容过长或尚未完整取回，为确保安全暂不支持移动端直接允许，请到原设备查看或拒绝本次操作。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                if (onReloadItem != null && !reloadTurnId.isNullOrBlank() && !reloadItemId.isNullOrBlank()) {
                                    TextButton(
                                        onClick = ::triggerReload,
                                        enabled = !reloadBusy,
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                                    ) {
                                        Text(if (reloadBusy) "正在重新拉取变更…" else "重新拉取变更")
                                    }
                                }
                            }
                        }
                    }
                    if (method == fileApproval && belongsToThread) presentation.changes.forEach { change ->
                        Text(change.first, style = MaterialTheme.typography.titleSmall)
                        if (change.second.isNotEmpty()) ScopeText(change.second)
                    }
                    if (presentation.showDesktopReviewOnlyNotice) Text("请到原设备查看这次操作的完整内容。")
                    if (belongsToThread && !writable) Text("当前连接或会话不支持从移动端处理，请到原设备查看。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (presentation.isApproval && belongsToThread) {
                    if (presentation.canAccept) {
                        Button(onClick = { respond(decision("accept")) }, enabled = writable, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("允许本次") }
                    }
                    if (decisionOffered(params, "decline")) {
                        OutlinedButton(onClick = { respond(decision("decline")) }, enabled = writable, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("拒绝") }
                    }
                }
            }
            TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.End)) { Text("稍后") }
        }
    }
}

private fun patchThreadWithReloadedItem(thread: CanonicalThread, turnId: String, item: JsonValue): CanonicalThread {
    val root = thread.snapshot as? JsonValue.Object ?: return thread
    val itemId = item["id"]?.string ?: return thread
    val turns = (root["turns"] as? JsonValue.Array)?.values ?: return thread
    val nextTurns = turns.map { turn ->
        if (turn["id"]?.string != turnId || turn !is JsonValue.Object) turn
        else {
            val items = (turn["items"] as? JsonValue.Array)?.values.orEmpty()
            val idx = items.indexOfFirst { it["id"]?.string == itemId }
            val nextItems = if (idx >= 0) items.toMutableList().apply { set(idx, item) } else items + item
            JsonValue.Object(turn.fields + ("items" to JsonValue.Array(nextItems)))
        }
    }
    return thread.copy(snapshot = JsonValue.Object(root.fields + ("turns" to JsonValue.Array(nextTurns))))
}

private fun decision(value: String) = JsonValue.Object(mapOf("decision" to JsonValue.StringValue(value)))

internal data class FileApprovalPreview(
    val changes: List<Pair<String, String>>,
    val complete: Boolean,
)

internal data class ApprovalPresentation(
    val isApproval: Boolean,
    val command: String?,
    val changes: List<Pair<String, String>>,
    val canAccept: Boolean,
    val showLargeOrIncompleteBanner: Boolean,
    val showDesktopReviewOnlyNotice: Boolean,
)

internal fun evaluateApprovalPresentation(
    thread: CanonicalThread,
    request: JsonValue,
    params: JsonValue = request["params"] ?: JsonValue.Null,
): ApprovalPresentation {
    val method = request["method"]?.string
    val isApproval = method == commandApproval || method == fileApproval
    val belongsToThread = params["threadId"]?.string == thread.canonicalThreadId &&
        (request["harnessId"]?.string ?: "codex") == thread.harnessId
    val command = params["command"]?.string
    val extraPermissions = listOf("additionalPermissions", "networkApprovalContext", "grantRoot").any { field ->
        val value = params[field]
        value != null && value != JsonValue.Null
    }
    val filePreview = if (method == fileApproval && belongsToThread) {
        matchingChanges(thread, params)
    } else {
        FileApprovalPreview(emptyList(), complete = true)
    }
    val acceptOffered = decisionOffered(params, "accept")
    val canAccept = belongsToThread && !extraPermissions && acceptOffered && when (method) {
        commandApproval -> !command.isNullOrBlank()
        fileApproval -> filePreview.complete
        else -> false
    }
    val showLargeOrIncompleteBanner = belongsToThread && !extraPermissions && method == fileApproval && !filePreview.complete
    val showDesktopReviewOnlyNotice = isApproval && belongsToThread && (
        extraPermissions ||
            (method == commandApproval && command.isNullOrBlank())
        )
    return ApprovalPresentation(
        isApproval = isApproval,
        command = command,
        changes = filePreview.changes,
        canAccept = canAccept,
        showLargeOrIncompleteBanner = showLargeOrIncompleteBanner,
        showDesktopReviewOnlyNotice = showDesktopReviewOnlyNotice,
    )
}

internal fun decisionOffered(params: JsonValue, decision: String): Boolean {
    if (params !is JsonValue.Object || !params.fields.containsKey("availableDecisions")) return true
    val offered = params["availableDecisions"]
    val decisions = (offered as? JsonValue.Array)?.values ?: return false
    if (decisions.any { it !is JsonValue.StringValue }) return false
    return decisions.any { it.string == decision }
}

internal fun matchingChanges(thread: CanonicalThread, params: JsonValue): FileApprovalPreview {
    if (params["threadId"]?.string != thread.canonicalThreadId) return FileApprovalPreview(emptyList(), complete = false)
    val turnId = params["turnId"]?.string ?: return FileApprovalPreview(emptyList(), complete = false)
    val itemId = params["itemId"]?.string ?: return FileApprovalPreview(emptyList(), complete = false)
    val turn = thread.snapshot["turns"].listValues().singleOrNull { it["id"]?.string == turnId }
        ?: return FileApprovalPreview(emptyList(), complete = false)
    val item = turn["items"].listValues().singleOrNull { it["id"]?.string == itemId }
        ?: return FileApprovalPreview(emptyList(), complete = false)
    if (item["type"]?.string != "fileChange") return FileApprovalPreview(emptyList(), complete = false)
    val itemTruncated = item["truncated"]?.boolean == true
    val rawChanges = item["changes"].listValues()
    val changes = rawChanges.mapNotNull { change ->
        val path = change["path"]?.string?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        path to change["diff"]?.string.orEmpty()
    }
    val allComplete = !itemTruncated && rawChanges.isNotEmpty() && rawChanges.all { change ->
        val path = change["path"]?.string
        val diff = change["diff"]?.string
        !path.isNullOrBlank() &&
            !diff.isNullOrBlank() &&
            change["truncated"]?.boolean != true &&
            diff.toByteArray().size <= 65_536
    }
    return FileApprovalPreview(changes = changes, complete = allComplete)
}

@Composable
private fun ScopeText(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        SelectionContainer {
            Text(text, Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(12.dp),
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = false)
        }
    }
}

private fun JsonValue?.listValues(): List<JsonValue> = (this as? JsonValue.Array)?.values.orEmpty()

@Composable
private fun ColumnScope.Questions(questions: List<JsonValue>, enabled: Boolean, submit: (JsonValue.Object) -> Unit) {
    val ids = questions.map { it["id"]?.string }
    if (ids.isEmpty() || ids.any { it.isNullOrBlank() } || ids.toSet().size != ids.size) {
        Text("问题内容尚未同步，请在原设备上查看。", Modifier.weight(1f))
        return
    }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val currentPage = page.coerceIn(0, questions.lastIndex)
    val current = questions[currentPage]
    val id = ids[currentPage]!!
    // Answers may contain secrets. Keep text out of saved instance state.
    val selected = remember { mutableStateMapOf<String, List<String>>() }
    val custom = remember { mutableStateMapOf<String, String>() }
    fun answers(key: String): List<String> {
        val typed = custom[key]?.trim().orEmpty()
        return if (typed.isNotEmpty()) listOf(typed) else selected[key].orEmpty()
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (questions.size > 1) Text("问题 ${currentPage + 1} / ${questions.size}", style = MaterialTheme.typography.labelMedium)
        Text(current["question"]?.string ?: current["header"]?.string ?: "需要你的意见", style = MaterialTheme.typography.headlineSmall)
        val multiSelect = current["isMultiSelect"]?.boolean == true
        current["options"].listValues().forEach { option ->
            val label = option["label"]?.string ?: return@forEach
            val values = selected[id].orEmpty()
            val checked = label in values
            Row(Modifier.fillMaxWidth().selectable(
                selected = checked,
                enabled = enabled,
                role = if (multiSelect) Role.Checkbox else Role.RadioButton,
                onClick = {
                    if (multiSelect) {
                        selected[id] = if (checked) values - label else values + label
                    } else {
                        selected[id] = listOf(label)
                    }
                    custom.remove(id)
                },
            ).heightIn(min = 48.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (multiSelect) Checkbox(checked, onCheckedChange = null) else RadioButton(checked, onClick = null)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(label, style = MaterialTheme.typography.titleSmall)
                    option["description"]?.string?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        OutlinedTextField(
            value = custom[id].orEmpty(), onValueChange = { if (it.length <= 20_000) { custom[id] = it; selected.remove(id) } },
            enabled = enabled, label = { Text("输入你的回答") }, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (current["isSecret"]?.boolean == true) PasswordVisualTransformation() else VisualTransformation.None,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (currentPage > 0) OutlinedButton(onClick = { page = currentPage - 1 }) { Text("上一题") }
        if (currentPage < questions.lastIndex) {
            Button(onClick = { page = currentPage + 1 }, enabled = enabled && answers(id).isNotEmpty()) { Text("下一题") }
        } else {
            Button(enabled = enabled && ids.all { answers(it!!).isNotEmpty() }, onClick = {
                val records = ids.filterNotNull().associateWith { key ->
                    JsonValue.Object(mapOf("answers" to JsonValue.Array(answers(key).map(JsonValue::StringValue))))
                }
                submit(JsonValue.Object(mapOf("answers" to JsonValue.Object(records))))
            }) { Text("提交回答") }
        }
    }
}
