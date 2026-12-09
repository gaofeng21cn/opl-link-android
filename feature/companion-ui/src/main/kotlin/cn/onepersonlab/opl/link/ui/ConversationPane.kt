package cn.onepersonlab.opl.link.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.Harness
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.transport.HostConnection

@Composable
internal fun ConversationPane(
    model: CompanionModel,
    share: Intent?,
    clearShare: () -> Unit,
    modifier: Modifier = Modifier,
    modelRefreshKey: Any? = null,
    isSignedIn: Boolean = false,
) {
    val target = model.target
    val connection = model.connection
    val harness = model.selectedHarness
    val thread = model.detail
    val owner = target?.let { "${it.host}/${it.harness}/${it.thread.orEmpty()}" } ?: "none"
    val attachments = remember(owner) { mutableStateListOf<PhoneAttachment>() }
    var approval by remember(owner) { mutableStateOf<JsonValue?>(null) }
    var rename by remember(owner, thread?.canonicalThreadId) { mutableStateOf(false) }
    var archive by remember(owner, thread?.canonicalThreadId) { mutableStateOf(false) }
    var renameValue by remember(owner, thread?.canonicalThreadId) { mutableStateOf(thread?.title.orEmpty()) }

    val hostTitle = connection?.capabilities?.name
    val shareTarget = listOfNotNull(
        hostTitle,
        harness?.name,
        thread?.title ?: if (target != null && target.thread == null) "新对话" else null,
    ).joinToString(" · ").ifBlank { null }
    PhoneAttachmentImport(
        intent = share,
        targetLabel = if (model.canWrite && target != null) shareTarget else null,
        selected = attachments,
        onImport = { text, files ->
            attachments.clear()
            attachments.addAll(files)
            if (text.isNotBlank()) {
                model.editDraft(listOf(model.draft.trim(), text).filter(String::isNotEmpty).joinToString("\n\n"))
            }
        },
        onDismiss = clearShare,
    )

    Column(modifier.fillMaxSize().imePadding()) {
        ConversationHeader(
            model = model,
            thread = thread,
            connection = connection,
            harness = harness,
            onRename = { rename = true },
            onArchive = { archive = true },
            onApproval = { approval = it },
        )
        when {
            model.unknown -> Column(Modifier.weight(1f).fillMaxWidth()) {
                UnknownResultBanner(model.canConfirm, model.loading, model::requestReadback, model::confirmReadback)
                if (thread != null) ThreadReader(
                    thread = thread,
                    older = model::older,
                    readItem = model::item,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) else LoadingConversation()
            }
            model.loading && thread == null -> LoadingConversation()
            thread != null -> key(owner, thread.harnessId, thread.canonicalThreadId) {
                ThreadReader(
                    thread = thread,
                    older = model::older,
                    readItem = model::item,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            target == null -> EmptySelection(hostTitle, isSignedIn, Modifier.weight(1f))
            else -> EmptyConversation(
                hostTitle = hostTitle,
                target = target,
                harness = harness,
                writable = model.canWrite,
                modifier = Modifier.weight(1f),
            )
        }

        val canCompose = target != null && harness != null && model.canWrite && harness.online &&
            harness.writable && "startTurn" in harness.capabilities && !model.unknown
        if (canCompose) {
            Composer(
                model = model,
                connection = connection,
                harness = harness,
                modelRefreshKey = modelRefreshKey,
                attachments = attachments,
                onAttachmentsChange = { next ->
                    attachments.clear()
                    attachments.addAll(next)
                },
                enabled = !model.busy && !model.unknown,
                onSend = { choice -> model.send(attachments.toList(), choice) { attachments.clear() } },
                onForkAndSend = { choice -> model.send(attachments.toList(), choice, forkLockedThread = true) { attachments.clear() } },
            )
        } else if (thread?.readOnly == true) {
            val canHandoffAvailable = model.harnesses.any {
                it.id == "antigravity-cli" && it.online && it.writable && "startTurn" in it.capabilities
            }
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        if (canHandoffAvailable) "此会话为只读监看。可一键接力到 Antigravity CLI 继续处理。"
                        else "此会话当前为只读监看。",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (canHandoffAvailable) {
                        FilledTonalButton(
                            onClick = model::handoff,
                            enabled = model.canHandoffToAgyCli,
                        ) { Text("接力继续") }
                    }
                }
            }
        }
    }

    approval?.let { request ->
        if (thread != null) {
            ApprovalPanel(
                hostKey = target?.host ?: return@let,
                request = request,
                thread = thread,
                enabled = model.canWrite && !model.busy && !model.unknown,
                submit = { reply -> model.answer(reply); approval = null },
                dismiss = { approval = null },
                onReloadItem = model::item,
            )
        }
    }

    if (rename && thread != null) {
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("重命名会话") },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { if (it.length <= 512) renameValue = it },
                    label = { Text("会话名称") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = model.canWrite && !model.busy && renameValue.isNotBlank() && renameValue.trim() != thread.title,
                    onClick = { model.rename(renameValue.trim()); rename = false },
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("取消") } },
        )
    }

    if (archive && thread != null) {
        val archived = thread.archived || thread.snapshot["archived"]?.boolean == true
        AlertDialog(
            onDismissRequest = { archive = false },
            title = { Text(if (archived) "恢复会话" else "归档会话") },
            text = { Text("此操作会直接同步更新原设备上的会话状态。") },
            confirmButton = {
                TextButton(
                    enabled = model.canArchiveActiveThread,
                    onClick = { model.archive(); archive = false },
                ) { Text(if (archived) "恢复" else "归档") }
            },
            dismissButton = { TextButton(onClick = { archive = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ConversationHeader(
    model: CompanionModel,
    thread: CanonicalThread?,
    connection: HostConnection?,
    harness: Harness?,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onApproval: (JsonValue) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().widthIn(max = 900.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        var menuExpanded by remember(thread?.canonicalThreadId) { mutableStateOf(false) }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val displayHarnessName = harness?.executionDisplayName
            Text(thread?.title ?: displayHarnessName ?: "选择对话", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (thread != null && connection != null) LinkFilesButton(connection, thread)
            if (model.loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            TextButton(onClick = model::refresh, enabled = !model.busy) { Text("刷新") }
            if (thread != null && connection != null && harness != null) {
                val canRename = harness.supports(LinkInvokeMethod.renameThread, thread)
                val canArchive = harness.supports(LinkInvokeMethod.setArchived, thread)
                val archived = thread.archived || thread.snapshot["archived"]?.boolean == true
                if (thread.readOnly && connection.capabilities.harnesses.any {
                        it.id == "antigravity-cli" && ("handoffFromReadOnly" in it.capabilities || "startTurn" in it.capabilities)
                    }) {
                    TextButton(onClick = model::handoff, enabled = model.canHandoffToAgyCli) { Text("接力继续") }
                }
                if (canRename || canArchive) {
                    Box {
                        TextButton(onClick = { menuExpanded = true }) { Text("更多") }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            if (canRename) {
                                DropdownMenuItem(
                                    text = { Text("重命名") },
                                    enabled = model.canWrite && !model.busy,
                                    onClick = { menuExpanded = false; onRename() },
                                )
                            }
                            if (canArchive) {
                                DropdownMenuItem(
                                    text = { Text(if (archived) "恢复" else "归档") },
                                    enabled = model.canArchiveActiveThread,
                                    onClick = { menuExpanded = false; onArchive() },
                                )
                            }
                        }
                    }
                }
            }
        }

        val run = thread?.snapshot?.get("status")?.get("type")?.string == "active" ||
            thread?.snapshot?.get("status")?.get("activeFlags")?.let { value ->
                (value as? JsonValue.Array)?.values?.any { it.string?.contains("running", true) == true } == true
            } == true
        if (thread != null && harness != null) {
            val displayHarnessName = harness.executionDisplayName
            val label = when {
                !harness.online -> "原设备暂时离线"
                thread.readOnly -> "只读监看 · $displayHarnessName"
                run -> "运行中 · $displayHarnessName"
                else -> "已连接 · $displayHarnessName"
            }
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
                Text(label, Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
        model.pending.forEach { request ->
            val label = when (request["method"]?.string) {
                "item/commandExecution/requestApproval" -> "需要审批 · 命令"
                "item/fileChange/requestApproval" -> "需要审批 · 文件变更"
                "item/tool/requestUserInput" -> "需要回答"
                else -> "待处理请求"
            }
            OutlinedButton(
                onClick = { onApproval(request) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !model.busy && !model.unknown && model.canWrite && thread?.readOnly == false &&
                    harness?.supports(LinkInvokeMethod.respondToServerRequest, thread) == true,
            ) { Text(label) }
            if (harness?.supports(LinkInvokeMethod.respondToServerRequest, thread) != true) {
                Text("请在原设备端处理此请求。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Composer(
    model: CompanionModel,
    connection: HostConnection?,
    harness: Harness,
    modelRefreshKey: Any?,
    attachments: List<PhoneAttachment>,
    onAttachmentsChange: (List<PhoneAttachment>) -> Unit,
    enabled: Boolean,
    onSend: (ComposerChoice) -> Unit,
    onForkAndSend: (ComposerChoice) -> Unit,
) {
    var choice by remember(model.target?.host, model.target?.harness) { mutableStateOf(ComposerChoice()) }
    val canSubmit = enabled && !model.busy && !model.unknown && (model.draft.isNotBlank() || attachments.isNotEmpty())
    Column(
        Modifier.fillMaxWidth().widthIn(max = 900.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (model.threadLockedConflict) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("该对话正在原设备或其他客户端打开", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "草稿与附件已安全保留。关闭另一端窗口后可重试发送，或分叉出新分支继续对话。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onSend(choice) }, enabled = canSubmit) {
                            Text("重试发送")
                        }
                        if (model.canForkLockedThread) {
                            Button(onClick = { onForkAndSend(choice) }, enabled = canSubmit) {
                                Text("分叉新分支并发送")
                            }
                        }
                    }
                }
            }
        }
        if (connection != null) {
            if (harness.supportsModels) {
                ModelPicker(connection, harness, connection.capabilities.legacyStudio, choice, modelRefreshKey) { choice = it }
            } else {
                Text(
                    "${harness.executionDisplayName} · ${harness.modelBehaviorDescription}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        PhoneAttachmentPicker(attachments, onAttachmentsChange, enabled = enabled)
        val active = model.detail?.snapshot?.get("status")?.get("type")?.string == "active"
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = model.draft,
                onValueChange = model::editDraft,
                modifier = Modifier.weight(1f),
                enabled = !model.unknown,
                label = { Text(if (model.target?.thread == null) "开始新任务" else "回复此设备的会话") },
                minLines = 1,
                maxLines = 5,
                supportingText = if (model.unknown) ({ Text("结果未确认，编辑内容会保留") }) else null,
            )
            if (active && harness.supports(LinkInvokeMethod.interruptTurn, model.detail)) {
                OutlinedButton(
                    onClick = model::stop,
                    enabled = model.canWrite && !model.busy && !model.unknown,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("停止") }
            }
            Button(
                onClick = { onSend(choice) },
                enabled = enabled && !model.busy && !model.unknown && (model.draft.isNotBlank() || attachments.isNotEmpty()),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(if (model.target?.thread == null) "开始" else if (active) "插话" else "发送") }
        }
    }
}

@Composable
private fun UnknownResultBanner(enabled: Boolean, loading: Boolean, onRead: () -> Unit, onConfirm: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.tertiaryContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("操作结果尚未确认", style = MaterialTheme.typography.titleMedium)
            Text("为避免重复发送，OPL Link 暂停写入。请连接后重新读取设备状态。")
            Button(onClick = onRead, enabled = !enabled && !loading, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (loading) "正在读取设备状态…" else "从设备刷新状态")
            }
            if (enabled) {
                OutlinedButton(onClick = onConfirm, modifier = Modifier.heightIn(min = 48.dp)) { Text("已核对，清除提示") }
            }
        }
    }
}

@Composable
private fun LoadingConversation() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Text("正在读取设备会话…")
    }
}

@Composable
private fun EmptySelection(hostTitle: String?, isSignedIn: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.widthIn(max = 460.dp),
        ) {
            Column(
                Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (hostTitle != null) "在「$hostTitle」选择或新建对话" else "选择一台设备开始协作",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    when {
                        hostTitle != null -> "可从左侧会话列表打开历史任务，或点击「新对话」直接选择 Codex 或 Antigravity 模型发起任务。"
                        isSignedIn -> "已登录 OPL Cloud。请在左侧设备栏选择你的桌面设备或 Android 平板，或点击右上角「账号」管理配对设备。"
                        else -> "点击右上角「登录 OPL Cloud」后，即可通过端到端加密通道连接你的桌面设备或 Android 平板上的 One Person Lab。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyConversation(hostTitle: String?, target: Target, harness: Harness?, writable: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.widthIn(max = 480.dp),
        ) {
            Column(
                Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val scopeLabel = listOfNotNull(hostTitle, harness?.executionDisplayName ?: target.harness).joinToString(" · ")
                Text(scopeLabel, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (writable) "在下方选择模型（如 Codex 或 Antigravity Gemini）并输入任务目标即可开始。"
                    else "此工具当前只提供只读监看能力。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
