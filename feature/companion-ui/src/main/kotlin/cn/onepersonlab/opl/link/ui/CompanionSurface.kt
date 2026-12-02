package cn.onepersonlab.opl.link.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.window.core.layout.WindowWidthSizeClass
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import cn.onepersonlab.opl.link.protocol.CanonicalDirectory
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.Harness
import cn.onepersonlab.opl.link.protocol.ProjectIdentity
import cn.onepersonlab.opl.link.protocol.RemoteTransportEvidence
import cn.onepersonlab.opl.link.protocol.TransportPath
import cn.onepersonlab.opl.link.transport.HostRef
import cn.onepersonlab.opl.link.transport.LinkRepository
import java.util.Locale

private val CanvasLight = androidx.compose.ui.graphics.Color(0xFFF3F5FA)
private val CanvasDark = androidx.compose.ui.graphics.Color(0xFF1C2028)
private val SurfaceDark = androidx.compose.ui.graphics.Color(0xFF272C36)
private val AccentLight = androidx.compose.ui.graphics.Color(0xFF4C65AD)
private val AccentDark = androidx.compose.ui.graphics.Color(0xFFA2BAF2)
private val AmberLight = androidx.compose.ui.graphics.Color(0xFF946013)
private val AmberDark = androidx.compose.ui.graphics.Color(0xFFE7B768)

@Composable
fun OplLinkTheme(content: @Composable () -> Unit) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(
        primary = AccentDark, background = CanvasDark, surface = SurfaceDark, secondary = AmberDark,
        error = androidx.compose.ui.graphics.Color(0xFFFFB4AB),
    ) else lightColorScheme(
        primary = AccentLight, background = CanvasLight, surface = androidx.compose.ui.graphics.Color.White,
        secondary = AmberLight, error = androidx.compose.ui.graphics.Color(0xFFB3261E),
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(
    repository: LinkRepository,
    model: CompanionModel,
    initialLink: String?,
    onPairLinkConsumed: () -> Unit,
    shareIntent: Intent? = null,
    onShareIntentConsumed: () -> Unit = {},
    localRuntimeManager: LocalHostRuntimeManager? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showConnections by remember { mutableStateOf(initialLink != null) }
    var firstLink by remember(initialLink) { mutableStateOf(initialLink) }
    var showStatus by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var pendingShare by remember { mutableStateOf<Intent?>(null) }
    var codexSetupDialogOpen by remember { mutableStateOf(false) }
    val widthClass = currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass
    val localState = localRuntimeManager?.state?.collectAsState()?.value
    val canOpenWorkbench = widthClass == WindowWidthSizeClass.EXPANDED && model.selectedHost?.key == LinkRepository.LOCAL_HOST_KEY &&
        localState?.status == LocalHostRuntimeStatus.RUNNING
    var workbenchOpen by remember(localRuntimeManager) { mutableStateOf(false) }
    var workbenchOnboarding by remember(localRuntimeManager) { mutableStateOf(false) }
    var requestedWorkbenchOnboarding by remember(localRuntimeManager) { mutableStateOf(false) }
    var localRuntimeWasRunning by remember(localRuntimeManager) {
        mutableStateOf(localState?.status == LocalHostRuntimeStatus.RUNNING)
    }
    val currentStatus by rememberUpdatedState(model.status)

    LaunchedEffect(initialLink) {
        if (initialLink != null) { firstLink = initialLink; showConnections = true }
    }
    LaunchedEffect(shareIntent) { if (shareIntent != null) pendingShare = shareIntent }
    LaunchedEffect(currentStatus) { if (currentStatus != null) showStatus = true }
    LaunchedEffect(canOpenWorkbench, requestedWorkbenchOnboarding) {
        if (canOpenWorkbench && requestedWorkbenchOnboarding) {
            workbenchOnboarding = true
            workbenchOpen = true
            requestedWorkbenchOnboarding = false
        } else if (!canOpenWorkbench) {
            workbenchOpen = false
            workbenchOnboarding = false
        }
    }
    LaunchedEffect(localState?.status) {
        if (localState?.status != LocalHostRuntimeStatus.RUNNING) codexSetupDialogOpen = false
        val running = localState?.status == LocalHostRuntimeStatus.RUNNING
        if (localRuntimeWasRunning && !running && model.selectedHost?.key == LinkRepository.LOCAL_HOST_KEY) {
            model.localHostStopped()
            model.refreshPairedHosts()
        }
        localRuntimeWasRunning = running
    }

    val openCodexSetup: () -> Unit = {
        if (widthClass == WindowWidthSizeClass.EXPANDED) {
            requestedWorkbenchOnboarding = true
            model.pairedHosts.firstOrNull { it.key == LinkRepository.LOCAL_HOST_KEY }?.let(model::selectHost)
        } else {
            codexSetupDialogOpen = true
        }
        Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("OPL Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        model.selectedHost?.let {
                            Text(
                                it.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (model.target?.thread != null || model.selectedHarness != null) {
                        TextButton(onClick = model::back) { Text("返回") }
                    }
                },
                actions = {
                    if (canOpenWorkbench) {
                        TextButton(onClick = { workbenchOpen = !workbenchOpen }) {
                            Text(if (workbenchOpen) "退出工作台" else "打开完整工作台")
                        }
                        if (!workbenchOpen) TextButton(onClick = {
                            workbenchOnboarding = true
                            workbenchOpen = true
                        }) { Text("首次配置") }
                    }
                    model.selectedHost?.let { host ->
                        ConnectionStatusCapsule(
                            host = host,
                            connected = model.connection != null,
                            loading = model.loading,
                            evidence = model.transportEvidence,
                            onClick = { showDiagnostics = true },
                        )
                    }
                    IconButton(onClick = model::refresh, enabled = !model.loading) { Text("↻", style = MaterialTheme.typography.titleLarge) }
                    TextButton(onClick = { showConnections = true }) { Text("连接") }
                },
            )
        },
    ) { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets)) {
            val compact = widthClass == WindowWidthSizeClass.COMPACT
            val expanded = widthClass == WindowWidthSizeClass.EXPANDED
            val target = model.target
            val selected = model.selectedHost
            if (compact) {
                BackHandler(enabled = target?.thread != null || model.selectedHarness != null) {
                    model.back()
                }
                if (target?.thread != null && model.detail != null) {
                    ConversationPane(model, pendingShare, {
                        pendingShare = null
                        clearIncoming(context)
                        onShareIntentConsumed()
                    }, Modifier.fillMaxSize())
                } else DirectoryPane(
                    model, model::newConversation, localRuntimeManager, openCodexSetup,
                    { showConnections = true }, Modifier.fillMaxSize(),
                )
            } else {
                val narrow = !expanded
                Row(Modifier.fillMaxSize()) {
                    HostRail(model.pairedHosts, selected, model::selectHost, narrow)
                    if (canOpenWorkbench && workbenchOpen) {
                        localRuntimeManager?.Workbench({
                            workbenchOpen = false
                            workbenchOnboarding = false
                        }, onboarding = workbenchOnboarding)
                    }
                    else if (selected == null || target?.thread == null) DirectoryPane(
                        model, model::newConversation, localRuntimeManager, openCodexSetup,
                        { showConnections = true }, Modifier.fillMaxSize(),
                    )
                    else {
                        ThreadListPane(model, Modifier.width(if (narrow) 286.dp else 310.dp).fillMaxHeight())
                        HorizontalDivider(Modifier.fillMaxHeight().width(1.dp))
                        ConversationPane(model, pendingShare, {
                            pendingShare = null
                            clearIncoming(context)
                        onShareIntentConsumed()
                        }, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
    if (codexSetupDialogOpen && localRuntimeManager != null) {
        var stoppingRuntime by remember(localRuntimeManager) { mutableStateOf(false) }
        Dialog(
            onDismissRequest = { codexSetupDialogOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Codex 首次配置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (localState?.status == LocalHostRuntimeStatus.RUNNING) {
                            TextButton(enabled = !stoppingRuntime, onClick = {
                                stoppingRuntime = true
                                scope.launch {
                                    try {
                                        model.localHostStopped()
                                        localRuntimeManager.stop()
                                        model.refreshPairedHosts()
                                    } finally {
                                        stoppingRuntime = false
                                    }
                                }
                            }) { Text(if (stoppingRuntime) "正在停止" else "停止本机节点") }
                        }
                        TextButton(onClick = { codexSetupDialogOpen = false }) { Text("关闭") }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        localRuntimeManager.Workbench(
                            onClose = { codexSetupDialogOpen = false },
                            onboarding = true,
                        )
                    }
                }
            }
        }
    }
    if (showConnections) {
        ConnectionSheet(
            repo = repository, account = repository.account, paired = model.pairedHosts, initialLink = firstLink,
            onConnected = {
                model.paired(it)
                showConnections = false
                firstLink = null
                onPairLinkConsumed()
            },
            onRemoved = { model.removeHost(it); model.refreshPairedHosts() },
            onSignOut = model::signOut,
            dismiss = {
                showConnections = false
                if (firstLink != null) { firstLink = null; onPairLinkConsumed() }
            },
        )
    }
    if (showStatus && model.status != null) {
        AlertDialog(
            onDismissRequest = { showStatus = false },
            title = { Text(if (model.unknown) "操作结果待确认" else "连接状态") },
            text = { Text(model.status.orEmpty()) },
            confirmButton = {
                TextButton(onClick = { showStatus = false; if (model.unknown) model.refresh() }) {
                    Text(if (model.unknown) "刷新状态" else "知道了")
                }
            },
        )
    }
    if (showDiagnostics && model.selectedHost != null) {
        ConnectionDiagnosticsDialog(
            host = model.selectedHost!!,
            connected = model.connection != null,
            loading = model.loading,
            evidence = model.transportEvidence,
            onReconnect = {
                showDiagnostics = false
                model.reconnect()
            },
            onDismiss = { showDiagnostics = false },
        )
    }
}

@Composable
private fun ConnectionStatusCapsule(
    host: HostRef,
    connected: Boolean,
    loading: Boolean,
    evidence: RemoteTransportEvidence?,
    onClick: () -> Unit,
) {
    val label = transportBadgeLabel(host, connected, loading, evidence)
    val containerColor = when {
        !connected -> MaterialTheme.colorScheme.surfaceVariant
        evidence?.selectedTransport in setOf(TransportPath.lan, TransportPath.p2p) ||
            host.key == LinkRepository.LOCAL_HOST_KEY -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        !connected -> MaterialTheme.colorScheme.onSurfaceVariant
        evidence?.selectedTransport in setOf(TransportPath.lan, TransportPath.p2p) ||
            host.key == LinkRepository.LOCAL_HOST_KEY -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.padding(end = 4.dp).clickable(onClick = onClick),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
        )
    }
}

@Composable
private fun ConnectionDiagnosticsDialog(
    host: HostRef,
    connected: Boolean,
    loading: Boolean,
    evidence: RemoteTransportEvidence?,
    onReconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val isLocal = host.key == LinkRepository.LOCAL_HOST_KEY
    val pathText = transportBadgeLabel(host, connected, loading, evidence)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("连接诊断 · ${host.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前路径：$pathText", style = MaterialTheme.typography.bodyMedium)
                if (isLocal) {
                    Text(
                        "通过本机回环（127.0.0.1）直连已验签的 OPL Studio 运行时，仅在设备本地通信。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "端到端加密：Noise_IK_25519_ChaChaPoly_SHA256（中继仅转发密文）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    evidence?.let {
                        Text(
                            "本次会话流量：发送 ${formatByteCount(it.bytesSent)} · 接收 ${formatByteCount(it.bytesReceived)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        val local = it.localCandidateType
                        val remote = it.remoteCandidateType
                        if (local != null && remote != null) {
                            Text(
                                "ICE 候选类型：本地 ${local.name} / 电脑 ${remote.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } ?: if (connected) {
                        Text(
                            "正在采样实时传输路径与加密流量…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "当前未连接电脑。可点击「重新连接」或确认电脑端的 OPL Link 状态。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onReconnect) { Text("重新连接") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

private fun transportBadgeLabel(
    host: HostRef,
    connected: Boolean,
    loading: Boolean,
    evidence: RemoteTransportEvidence?,
): String {
    if (host.key == LinkRepository.LOCAL_HOST_KEY) return if (connected) "本机回环" else if (loading) "启动中" else "未启动"
    if (!connected) return if (loading) "连接中" else "未连接"
    return when (evidence?.selectedTransport) {
        TransportPath.lan -> "局域网直连"
        TransportPath.p2p -> "互联网直连"
        TransportPath.turn -> "TURN 中继"
        TransportPath.relay -> "加密中转"
        null -> "已连接"
    }
}

private fun formatByteCount(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0))
}

private fun clearIncoming(context: android.content.Context) {
    val activity = context as? android.app.Activity ?: return
    activity.setIntent(Intent(activity.intent.action).setClass(activity, activity.javaClass))
}

@Composable
private fun HostRail(hosts: List<HostRef>, selected: HostRef?, onSelect: (HostRef) -> Unit, narrow: Boolean) {
    NavigationRail(Modifier.width(if (narrow) 72.dp else 236.dp), containerColor = MaterialTheme.colorScheme.surface) {
        if (!narrow) Text("电脑", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
        hosts.forEach { host ->
            NavigationRailItem(
                selected = host.key == selected?.key, onClick = { onSelect(host) },
                icon = { Text(if (narrow) host.name.take(1).uppercase(Locale.ROOT) else "⌘") },
                label = { Text(host.name, maxLines = 1) }, alwaysShowLabel = !narrow,
                modifier = if (narrow) Modifier else Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun DirectoryPane(
    model: CompanionModel,
    onNew: (Harness) -> Unit,
    localRuntimeManager: LocalHostRuntimeManager?,
    openCodexSetup: () -> Unit,
    openConnections: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = 16.dp)) {
        HostAndHarnessSelector(model, onNew, localRuntimeManager, openCodexSetup)
        if (model.selectedHost == null) EmptyState(
            "连接一台电脑", "这里会显示电脑上的 Codex、AGY 和 DSH 会话。", "连接电脑", openConnections,
        ) else ThreadListPane(model, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun HostAndHarnessSelector(
    model: CompanionModel,
    onNew: (Harness) -> Unit,
    localRuntimeManager: LocalHostRuntimeManager?,
    openCodexSetup: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val host = model.selectedHost
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("电脑与 Harness", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (host != null) {
                FilterChip(
                    selected = model.showArchived,
                    onClick = model::toggleShowArchived,
                    label = { Text(if (model.showArchived) "已归档" else "查看归档") },
                )
                TextButton(onClick = model::refresh, enabled = !model.loading) { Text("刷新") }
            }
        }
        if (model.pairedHosts.size > 1 || (host == null && model.pairedHosts.isNotEmpty())) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                model.pairedHosts.forEach { ref ->
                    FilterChip(host?.key == ref.key, { model.selectHost(ref) }, label = { Text(ref.name) })
                }
            }
        }
        // WorkspaceActivity is declared only by the localHost app manifest, so its
        // presence is the variant capability gate and keeps base free of this entry.
        val localWorkspace = remember(context) {
            runCatching {
                context.packageManager.resolveActivity(
                    Intent().setClassName(context, "cn.onepersonlab.opl.link.runtime.WorkspaceActivity"),
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
                ) != null
            }.getOrDefault(false)
        }
        if (localWorkspace) OutlinedButton(onClick = {
            context.startActivity(Intent().setClassName(context, "cn.onepersonlab.opl.link.runtime.WorkspaceActivity"))
        }) { Text("本机工作区") }
        localRuntimeManager?.let { LocalRuntimeCard(it, scope, model, openCodexSetup) }
        if (host == null) return@Column
        if (model.harnesses.isEmpty() && model.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        unifiedHarnesses(model.harnesses).forEach { entry ->
            Row(Modifier.fillMaxWidth().clickable { model.selectHarness(entry.primary) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.displayName, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            !entry.online -> "离线"
                            !entry.writable -> "只读监看"
                            else -> "在线 · 可写"
                        },
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                entry.writableHarness?.let { target ->
                    if (target.supports(cn.onepersonlab.opl.link.protocol.LinkInvokeMethod.startTurn)) {
                        TextButton(onClick = { onNew(target) }) { Text("新对话") }
                    }
                }
            }
        }
        model.status?.let {
            if (!model.unknown) Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LocalRuntimeCard(
    manager: LocalHostRuntimeManager,
    scope: kotlinx.coroutines.CoroutineScope,
    model: CompanionModel,
    openCodexSetup: () -> Unit,
) {
    val context = LocalContext.current
    val snapshot by manager.state.collectAsState()
    var busy by remember(manager) { mutableStateOf(false) }

    LaunchedEffect(manager) { manager.refresh() }
    Card(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("本机节点 / Linux 运行时", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(snapshot.status.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            snapshot.version?.let { Text("版本 $it", style = MaterialTheme.typography.labelSmall) }
            Text(snapshot.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (snapshot.status == LocalHostRuntimeStatus.NOT_INSTALLED || snapshot.status == LocalHostRuntimeStatus.FAILED) {
                    OutlinedButton(enabled = !busy, onClick = {
                        context.startActivity(Intent().setClassName(context, "cn.onepersonlab.opl.link.runtime.RuntimeImportActivity"))
                    }) { Text("导入运行时") }
                }
                if (snapshot.status == LocalHostRuntimeStatus.RUNNING) {
                    OutlinedButton(enabled = !busy, onClick = openCodexSetup) { Text("配置 Codex") }
                    OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                model.localHostStopped()
                                manager.stop()
                                model.refreshPairedHosts()
                            } finally { busy = false }
                        }
                    }) { Text("停止") }
                } else if (snapshot.canStart) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                manager.start()
                                model.refreshPairedHosts()
                            } finally { busy = false }
                        }
                    }) { Text("启动本机节点") }
                }
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try { manager.refresh() } finally { busy = false }
                    }
                }) { Text("重新检查") }
            }
        }
    }
}

@Composable
private fun ThreadListPane(model: CompanionModel, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        val groups = remember(model.threads) { CanonicalDirectory.group(model.threads) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { (project, rows) ->
                item(key = "project:" + projectKey(project)) {
                    Text(projectLabel(project, rows), Modifier.padding(top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(rows, key = { thread -> "${thread.harnessId.length}:${thread.harnessId}:${thread.canonicalThreadId}" }) { thread ->
                    val selected = model.target?.harness == thread.harnessId && model.target?.thread == thread.canonicalThreadId
                    val isAgyFilter = model.selectedHarness?.let { harnessGroupKey(it.id) == "antigravity" } == true
                    val sourceBadge = when {
                        thread.harnessId == "antigravity-cli" -> if (isAgyFilter) "CLI" else "AGY CLI"
                        thread.harnessId == "antigravity-desktop" -> null
                        model.selectedHarness == null -> harnessDisplayName(thread.harnessId)
                        else -> null
                    }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().clickable { model.openThread(thread) },
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(thread.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val meta = listOfNotNull(sourceBadge, if (thread.readOnly) "只读" else null)
                            if (meta.isNotEmpty()) {
                                Text(
                                    meta.joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (model.loading && model.threads.isEmpty()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (!model.loading && model.threads.isEmpty()) item {
                EmptyState(
                    if (model.showArchived) "暂无归档会话" else "暂无会话",
                    if (model.showArchived) "当前电脑下没有已归档的对话。" else "选择在线 Harness 开始对话，或刷新电脑状态。",
                    null,
                    {},
                )
            }
        }
    }
}

private data class UnifiedHarnessEntry(
    val key: String,
    val displayName: String,
    val primary: Harness,
    val writableHarness: Harness?,
    val online: Boolean,
    val writable: Boolean,
)

internal fun harnessGroupKey(harnessId: String): String = when (harnessId) {
    "antigravity-cli", "antigravity-desktop", "antigravity" -> "antigravity"
    else -> harnessId
}

internal fun harnessDisplayName(harnessId: String, fallback: String = harnessId): String = when (harnessId) {
    "codex" -> "Codex"
    "antigravity-cli", "antigravity-desktop", "antigravity" -> "AGY"
    "dsh" -> "DSH"
    else -> fallback
}

private fun unifiedHarnesses(harnesses: List<Harness>): List<UnifiedHarnessEntry> {
    val grouped = linkedMapOf<String, MutableList<Harness>>()
    for (harness in harnesses) {
        grouped.getOrPut(harnessGroupKey(harness.id)) { mutableListOf() }.add(harness)
    }
    return grouped.map { (key, items) ->
        val writableOnline = items.firstOrNull { it.online && it.writable }
        val onlineItem = writableOnline ?: items.firstOrNull { it.online }
        val primary = onlineItem ?: items.first()
        UnifiedHarnessEntry(
            key = key,
            displayName = harnessDisplayName(key, primary.name),
            primary = primary,
            writableHarness = writableOnline ?: items.firstOrNull { it.writable },
            online = items.any { it.online },
            writable = writableOnline != null,
        )
    }
}

private fun projectKey(value: ProjectIdentity) = when (value) {
    is ProjectIdentity.Canonical -> "id:" + value.id
    is ProjectIdentity.Workspace -> "path:" + value.path
    ProjectIdentity.Temporary -> "temporary"
}
private fun projectLabel(project: ProjectIdentity, rows: List<CanonicalThread>) = when (project) {
    ProjectIdentity.Temporary -> "临时对话"
    is ProjectIdentity.Canonical -> rows.firstOrNull()?.projectLabel ?: project.id
    is ProjectIdentity.Workspace -> rows.firstOrNull()?.projectLabel ?: project.path
}

@Composable
private fun EmptyState(title: String, detail: String, action: String?, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.let { OutlinedButton(onClick = onAction) { Text(it) } }
    }
}
