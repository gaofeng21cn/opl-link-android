package cn.onepersonlab.opl.link.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.window.core.layout.WindowWidthSizeClass
import cn.onepersonlab.opl.link.protocol.CanonicalDirectory
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.Harness
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.protocol.ProjectIdentity
import cn.onepersonlab.opl.link.protocol.RemoteTransportEvidence
import cn.onepersonlab.opl.link.protocol.TransportPath
import cn.onepersonlab.opl.link.transport.AppInstallLaunchResult
import cn.onepersonlab.opl.link.transport.AppReleaseInfo
import cn.onepersonlab.opl.link.transport.AppUpdateCheckResult
import cn.onepersonlab.opl.link.transport.AppUpdater
import cn.onepersonlab.opl.link.transport.GatewayProfile
import cn.onepersonlab.opl.link.transport.GatewayUsageSummary
import cn.onepersonlab.opl.link.transport.HostRef
import cn.onepersonlab.opl.link.transport.LinkRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val CanvasLight = androidx.compose.ui.graphics.Color(0xFFF3F5FA)
private val CanvasDark = androidx.compose.ui.graphics.Color(0xFF1C2028)
private val SurfaceDark = androidx.compose.ui.graphics.Color(0xFF272C36)
private val AccentLight = androidx.compose.ui.graphics.Color(0xFF4C65AD)
private val AccentDark = androidx.compose.ui.graphics.Color(0xFFA2BAF2)
private val AmberLight = androidx.compose.ui.graphics.Color(0xFF946013)
private val AmberDark = androidx.compose.ui.graphics.Color(0xFFE7B768)

private val HostRef.isLocalHost: Boolean get() = key == LinkRepository.LOCAL_HOST_KEY
private val HostRef.displayTitle: String get() = if (isLocalHost) "本机" else name
private val HostRef.displaySubtitle: String get() = if (isLocalHost) "本机（平板节点 · $name）" else name

private fun humanRemoteStatus(status: String?, reasonCode: String?, enabled: Boolean): String = when {
    !enabled -> "仅本机可用"
    status == "account_required" || reasonCode == "account_required" -> "等待同步 OPL 账号"
    status in setOf("connected", "online", "ready") -> "远控在线 · 跨设备可达"
    status in setOf("connecting", "reconnecting") -> "正在连接中继…"
    else -> "远程已开启"
}

internal fun formatQuotaAmount(amount: Double?, currency: String = "USD"): String {
    if (amount == null) return "--"
    val symbol = if (currency.equals("CNY", ignoreCase = true) || currency.equals("RMB", ignoreCase = true)) "¥" else "$"
    return String.format(Locale.US, "%s%,.2f", symbol, amount)
}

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
    appUpdater: AppUpdater? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showConnections by remember { mutableStateOf(initialLink != null) }
    var firstLink by remember(initialLink) { mutableStateOf(initialLink) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showUpdater by remember { mutableStateOf(false) }
    var updateAvailable by remember(appUpdater) { mutableStateOf<AppReleaseInfo?>(null) }
    var updateCheckMessage by remember(appUpdater) { mutableStateOf<String?>(null) }
    var updateBusy by remember(appUpdater) { mutableStateOf(false) }
    var updateProgress by remember(appUpdater) { mutableStateOf<Float?>(null) }
    var pendingShare by remember { mutableStateOf<Intent?>(null) }
    var codexSetupDialogOpen by remember { mutableStateOf(false) }
    val widthClass = currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass
    val localState = localRuntimeManager?.state?.collectAsState()?.value
    var gatewayProfile by remember(repository) { mutableStateOf(repository.account.profile()) }
    var gatewayUsage by remember(repository) { mutableStateOf<GatewayUsageSummary?>(null) }
    val refreshAccountSummary: () -> Unit = {
        scope.launch {
            gatewayProfile = withContext(Dispatchers.IO) { runCatching { repository.account.profile() }.getOrNull() }
            val fetched = withContext(Dispatchers.IO) { runCatching { repository.account.refreshAccountSummary() }.getOrNull() }
            if (fetched != null) {
                gatewayProfile = fetched.first
                gatewayUsage = fetched.second
            } else if (gatewayProfile == null) {
                gatewayUsage = null
            }
        }
    }
    val canOpenWorkbench = widthClass == WindowWidthSizeClass.EXPANDED &&
        model.selectedHost?.key == LinkRepository.LOCAL_HOST_KEY &&
        localState?.status == LocalHostRuntimeStatus.RUNNING
    var workbenchOpen by remember(localRuntimeManager) { mutableStateOf(false) }
    var workbenchOnboarding by remember(localRuntimeManager) { mutableStateOf(false) }
    var requestedWorkbenchOnboarding by remember(localRuntimeManager) { mutableStateOf(false) }
    var localRuntimeWasRunning by remember(localRuntimeManager) {
        mutableStateOf(localState?.status == LocalHostRuntimeStatus.RUNNING)
    }
    val currentStatus by rememberUpdatedState(model.status)

    LaunchedEffect(repository) {
        refreshAccountSummary()
    }
    LaunchedEffect(model.pairedHosts, localState?.status) {
        if (model.selectedHost == null && model.pairedHosts.isNotEmpty()) {
            val targetHost = model.pairedHosts.firstOrNull { it.key == LinkRepository.LOCAL_HOST_KEY }
                ?: model.pairedHosts.first()
            model.selectHost(targetHost)
        }
    }

    LaunchedEffect(appUpdater) {
        val updater = appUpdater ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) { runCatching { updater.checkForUpdate() }.getOrNull() }
        if (result is AppUpdateCheckResult.UpdateAvailable) {
            updateAvailable = result.release
            updateCheckMessage = "发现新版 v${result.release.version}（当前 ${result.currentVersion}）"
        }
    }

    LaunchedEffect(initialLink) {
        if (initialLink != null) { firstLink = initialLink; showConnections = true }
    }
    LaunchedEffect(shareIntent) { if (shareIntent != null) pendingShare = shareIntent }
    LaunchedEffect(currentStatus, model.unknown) {
        val message = currentStatus
        if (message != null && !model.unknown) {
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
            model.dismissStatus()
        }
    }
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
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("OPL Link", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            model.selectedHost?.let { host ->
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Text(
                                        host.displaySubtitle,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (widthClass == WindowWidthSizeClass.COMPACT &&
                        (model.target?.thread != null || model.selectedHarness != null || model.selectedFilterId != null)
                    ) {
                        TextButton(onClick = model::back) { Text("返回") }
                    }
                },
                actions = {
                    if (canOpenWorkbench) {
                        FilledTonalButton(
                            onClick = { workbenchOpen = !workbenchOpen },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Text(if (workbenchOpen) "返回对话" else "完整工作台", maxLines = 1)
                        }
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
                    if (appUpdater != null) {
                        TextButton(onClick = {
                            showUpdater = true
                            if (!updateBusy) {
                                updateBusy = true
                                scope.launch {
                                    try {
                                        val res = withContext(Dispatchers.IO) { appUpdater.checkForUpdate() }
                                        when (res) {
                                            is AppUpdateCheckResult.UpdateAvailable -> {
                                                updateAvailable = res.release
                                                updateCheckMessage = "发现新版 v${res.release.version}（当前 ${res.currentVersion}）"
                                            }
                                            is AppUpdateCheckResult.UpToDate -> {
                                                updateAvailable = null
                                                updateCheckMessage = "当前已为最新版本 ${res.currentVersion}" +
                                                    (res.latestTag?.let { "（远端最新 $it）" } ?: "")
                                            }
                                        }
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (err: Exception) {
                                        updateCheckMessage = err.message ?: "检查更新失败"
                                    } finally {
                                        updateBusy = false
                                    }
                                }
                            }
                        }) {
                            Text(if (updateAvailable != null) "新版本" else "更新")
                        }
                    }
                    IconButton(onClick = model::refresh, enabled = !model.loading) { Text("↻", style = MaterialTheme.typography.titleLarge) }
                    AccountTopActionPill(
                        profile = gatewayProfile,
                        showBalance = widthClass == WindowWidthSizeClass.EXPANDED,
                        onClick = { showConnections = true },
                    )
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
                BackHandler(enabled = target?.thread != null || model.selectedHarness != null || model.selectedFilterId != null) {
                    model.back()
                }
                if (target?.thread != null && (model.detail != null || model.loading)) {
                    ConversationPane(
                        model = model,
                        share = pendingShare,
                        clearShare = {
                            pendingShare = null
                            clearIncoming(context)
                            onShareIntentConsumed()
                        },
                        modifier = Modifier.fillMaxSize(),
                        modelRefreshKey = Triple(localState?.remoteStatus, gatewayProfile?.id, model.harnesses.size),
                    )
                } else DirectoryPane(
                    model, model::newConversation, localRuntimeManager, openCodexSetup,
                    { showConnections = true }, Modifier.fillMaxSize(),
                )
            } else {
                val narrow = !expanded
                Row(Modifier.fillMaxSize()) {
                    HostRail(
                        hosts = model.pairedHosts,
                        selected = selected,
                        profile = gatewayProfile,
                        onSelect = model::selectHost,
                        onOpenAccount = { showConnections = true },
                        narrow = narrow,
                    )
                    if (canOpenWorkbench && workbenchOpen) {
                        localRuntimeManager?.Workbench({
                            workbenchOpen = false
                            workbenchOnboarding = false
                        }, onboarding = workbenchOnboarding)
                    } else if (expanded) {
                        DirectoryPane(
                            model,
                            model::newConversation,
                            localRuntimeManager,
                            openCodexSetup,
                            { showConnections = true },
                            Modifier.width(340.dp).fillMaxHeight(),
                        )
                        VerticalDivider(Modifier.fillMaxHeight().width(1.dp))
                        ConversationPane(
                            model = model,
                            share = pendingShare,
                            clearShare = {
                                pendingShare = null
                                clearIncoming(context)
                                onShareIntentConsumed()
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            modelRefreshKey = Triple(localState?.remoteStatus, gatewayProfile?.id, model.harnesses.size),
                        )
                    } else if (selected == null || target?.thread == null) {
                        DirectoryPane(
                            model, model::newConversation, localRuntimeManager, openCodexSetup,
                            { showConnections = true }, Modifier.fillMaxSize(),
                        )
                    } else {
                        ThreadListPane(model, Modifier.width(286.dp).fillMaxHeight())
                        VerticalDivider(Modifier.fillMaxHeight().width(1.dp))
                        ConversationPane(
                            model = model,
                            share = pendingShare,
                            clearShare = {
                                pendingShare = null
                                clearIncoming(context)
                                onShareIntentConsumed()
                            },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            modelRefreshKey = Triple(localState?.remoteStatus, gatewayProfile?.id, model.harnesses.size),
                        )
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
            repo = repository,
            account = repository.account,
            paired = model.pairedHosts,
            initialLink = firstLink,
            localState = localState,
            initialProfile = gatewayProfile,
            initialUsage = gatewayUsage,
            onConnected = {
                model.paired(it)
                showConnections = false
                firstLink = null
                onPairLinkConsumed()
            },
            onRemoved = { model.removeHost(it); model.refreshPairedHosts() },
            onSignOut = {
                gatewayProfile = null
                gatewayUsage = null
                model.signOut()
            },
            dismiss = {
                showConnections = false
                if (firstLink != null) { firstLink = null; onPairLinkConsumed() }
            },
            onSyncLocalGateway = if (localRuntimeManager != null && localState?.status == LocalHostRuntimeStatus.RUNNING) {
                { email, password ->
                    val res = localRuntimeManager.loginGatewayAccount(email, password)
                    if (res.isSuccess) model.refresh()
                    res
                }
            } else null,
            onAccountChanged = { updatedProfile, updatedUsage ->
                if (updatedProfile != null) {
                    gatewayProfile = updatedProfile
                    if (updatedUsage != null) gatewayUsage = updatedUsage else refreshAccountSummary()
                } else {
                    gatewayProfile = null
                    gatewayUsage = null
                }
            },
        )
    }

    if (model.unknown && model.status != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("操作结果待确认") },
            text = { Text(model.status.orEmpty()) },
            confirmButton = {
                TextButton(onClick = { model.refresh() }) {
                    Text("刷新状态")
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

    if (showUpdater && appUpdater != null) {
        AppUpdateDialog(
            busy = updateBusy,
            progress = updateProgress,
            message = updateCheckMessage,
            release = updateAvailable,
            onDownloadAndInstall = { release ->
                if (updateBusy) return@AppUpdateDialog
                updateBusy = true
                updateProgress = 0f
                updateCheckMessage = "正在下载 ${release.assetName}…"
                scope.launch {
                    try {
                        val apk = withContext(Dispatchers.IO) {
                            appUpdater.downloadAndVerify(release) { done, total ->
                                val ratio = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                                updateProgress = ratio
                            }
                        }
                        updateProgress = null
                        updateCheckMessage = "安装包验签通过，正在调起系统安装器…"
                        when (val launch = appUpdater.launchInstaller(apk)) {
                            AppInstallLaunchResult.LaunchedInstaller -> showUpdater = false
                            is AppInstallLaunchResult.NeedsInstallPermission -> {
                                updateCheckMessage = "请在系统设置中允许 OPL Link 安装应用更新后重试。"
                                runCatching { context.startActivity(launch.settingsIntent) }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (err: Exception) {
                        updateProgress = null
                        updateCheckMessage = err.message ?: "下载或校验安装包失败"
                    } finally {
                        updateBusy = false
                    }
                }
            },
            onDismiss = { if (!updateBusy) showUpdater = false },
        )
    }
}

@Composable
private fun AppUpdateDialog(
    busy: Boolean,
    progress: Float?,
    message: String?,
    release: AppReleaseInfo?,
    onDownloadAndInstall: (AppReleaseInfo) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("应用自动更新") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message ?: "正在检查 GitHub Releases 最新版本…", style = MaterialTheme.typography.bodyMedium)
                if (busy && progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (progress != null) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                }
                if (release != null) {
                    Text(
                        "包名资产：${release.assetName}（${release.sizeBytes / (1024 * 1024)} MB）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (release.notes.isNotBlank()) {
                        Text(
                            release.notes.take(400),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (release != null) {
                Button(enabled = !busy, onClick = { onDownloadAndInstall(release) }) {
                    Text(if (busy) "处理中…" else "下载并更新")
                }
            } else {
                TextButton(enabled = !busy, onClick = onDismiss) { Text("确定") }
            }
        },
        dismissButton = {
            if (release != null) {
                TextButton(enabled = !busy, onClick = onDismiss) { Text("稍后") }
            }
        },
    )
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
        title = { Text("连接诊断 · ${host.displayTitle}") },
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
private fun AccountTopActionPill(
    profile: GatewayProfile?,
    showBalance: Boolean,
    onClick: () -> Unit,
) {
    if (profile == null) {
        TextButton(onClick = onClick) { Text("登录 OPL") }
        return
    }
    val text = buildString {
        append(profile.label)
        if (showBalance && profile.balance != null) {
            append(" · ")
            append(formatQuotaAmount(profile.balance, profile.currency))
        }
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.padding(end = 8.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier.size(18.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    profile.label.take(1).uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
            Text(text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LocalTabletGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.10f, size.height * 0.16f),
            size = Size(size.width * 0.80f, size.height * 0.68f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = Stroke(width = stroke),
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.36f, size.height * 0.72f),
            end = Offset(size.width * 0.64f, size.height * 0.72f),
            strokeWidth = stroke,
        )
    }
}

@Composable
private fun DesktopMonitorGlyph(color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width * 0.10f, size.height * 0.16f),
            size = Size(size.width * 0.80f, size.height * 0.52f),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = stroke),
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.50f, size.height * 0.68f),
            end = Offset(size.width * 0.50f, size.height * 0.84f),
            strokeWidth = stroke,
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.32f, size.height * 0.84f),
            end = Offset(size.width * 0.68f, size.height * 0.84f),
            strokeWidth = stroke,
        )
    }
}

@Composable
private fun HostRail(
    hosts: List<HostRef>,
    selected: HostRef?,
    profile: GatewayProfile?,
    onSelect: (HostRef) -> Unit,
    onOpenAccount: () -> Unit,
    narrow: Boolean,
) {
    NavigationRail(
        modifier = Modifier.width(if (narrow) 76.dp else 220.dp).fillMaxHeight(),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxHeight().padding(vertical = 8.dp)) {
            if (!narrow) {
                Text(
                    "设备",
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = if (narrow) 0.dp else 6.dp)) {
                hosts.forEach { host ->
                    val isSelected = host.key == selected?.key
                    NavigationRailItem(
                        selected = isSelected,
                        onClick = { onSelect(host) },
                        icon = {
                            val tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            if (host.isLocalHost) LocalTabletGlyph(tint) else DesktopMonitorGlyph(tint)
                        },
                        label = {
                            Text(
                                host.displayTitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        alwaysShowLabel = true,
                        modifier = if (narrow) Modifier else Modifier.fillMaxWidth(),
                    )
                }
            }
            if (!narrow) {
                Surface(
                    onClick = onOpenAccount,
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            profile?.label ?: "未登录 OPL 账号",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (profile?.balance != null) "余额 ${formatQuotaAmount(profile.balance, profile.currency)}"
                            else if (profile != null) profile.email
                            else "点击登录或扫码配对",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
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
        HostAndHarnessSelector(model, onNew, localRuntimeManager, openCodexSetup, openConnections)
        if (model.selectedHost == null) EmptyState(
            "连接一台电脑", "这里会显示电脑或本机节点上的 Codex、Claude Code、Antigravity 和 DeepSeek Harness 会话。", "连接电脑", openConnections,
        ) else ThreadListPane(model, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun HostAndHarnessSelector(
    model: CompanionModel,
    onNew: (Harness) -> Unit,
    localRuntimeManager: LocalHostRuntimeManager?,
    openCodexSetup: () -> Unit,
    openConnections: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val host = model.selectedHost
    val title = model.selectedHost?.displayTitle ?: "设备与会话"
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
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
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                model.pairedHosts.forEach { ref ->
                    FilterChip(host?.key == ref.key, { model.selectHost(ref) }, label = { Text(ref.displayTitle) })
                }
            }
        }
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
        localRuntimeManager?.let { LocalRuntimeCard(it, scope, model, openCodexSetup, openConnections) }
        if (host == null) return@Column
        if (model.harnesses.isEmpty() && model.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        val entries = remember(model.harnesses) { unifiedHarnesses(model.harnesses) }
        if (entries.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = model.selectedFilterId == null,
                    onClick = { model.selectFilter(null) },
                    label = { Text("全部") },
                )
                entries.forEach { entry ->
                    FilterChip(
                        selected = model.selectedFilterId == entry.key,
                        onClick = { model.selectFilter(entry.key) },
                        label = { Text(entry.displayName) },
                    )
                }
            }
            val focusedEntry = entries.firstOrNull { it.key == model.selectedFilterId } ?: entries.firstOrNull()
            focusedEntry?.writableHarness?.let { target ->
                if (target.supports(LinkInvokeMethod.startTurn)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                !focusedEntry.online -> "${focusedEntry.displayName} · 离线"
                                !focusedEntry.writable -> "${focusedEntry.displayName} · 只读"
                                else -> "${focusedEntry.displayName} · 在线"
                            },
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { onNew(target) }) { Text("新对话") }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalRuntimeCard(
    manager: LocalHostRuntimeManager,
    scope: kotlinx.coroutines.CoroutineScope,
    model: CompanionModel,
    openCodexSetup: () -> Unit,
    openConnections: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snapshot by manager.state.collectAsState()
    var busy by remember(manager) { mutableStateOf(false) }
    var expanded by remember(manager) { mutableStateOf(snapshot.status != LocalHostRuntimeStatus.RUNNING) }
    var pairingInfo by remember(manager) { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(manager) { manager.refresh() }
    LaunchedEffect(snapshot.status) {
        if (snapshot.status != LocalHostRuntimeStatus.RUNNING) expanded = true
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LocalTabletGlyph(MaterialTheme.colorScheme.primary, Modifier.size(18.dp))
                Text("本机节点 · OPL App Core", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (snapshot.status == LocalHostRuntimeStatus.RUNNING) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        snapshot.status.label,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (snapshot.status == LocalHostRuntimeStatus.RUNNING) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            val summaryParts = buildList {
                snapshot.version?.let { add("v$it") }
                if (snapshot.seccompAccelerated == true) add("seccomp 加速")
                if (snapshot.status == LocalHostRuntimeStatus.RUNNING) {
                    add(humanRemoteStatus(snapshot.remoteStatus, snapshot.remoteReasonCode, snapshot.remoteEnabled))
                }
            }
            if (summaryParts.isNotEmpty()) {
                Text(summaryParts.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val needsLocalAccount = snapshot.status == LocalHostRuntimeStatus.RUNNING &&
                (snapshot.remoteStatus == "account_required" || snapshot.remoteReasonCode == "account_required")
            if (expanded) {
                Text(snapshot.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                snapshot.updateProgress?.let { progress ->
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
                snapshot.updateMessage?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (snapshot.status == LocalHostRuntimeStatus.NOT_INSTALLED || snapshot.status == LocalHostRuntimeStatus.FAILED) {
                        Button(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try { manager.installOnlineRuntime() } finally { busy = false }
                            }
                        }) { Text("在线安装运行时") }
                        OutlinedButton(enabled = !busy, onClick = {
                            context.startActivity(Intent().setClassName(context, "cn.onepersonlab.opl.link.runtime.RuntimeImportActivity"))
                        }) { Text("本地导入") }
                    }
                    if (snapshot.status == LocalHostRuntimeStatus.RUNNING) {
                        if (needsLocalAccount) {
                            Button(enabled = !busy, onClick = openConnections) { Text("同步 OPL 账号到本机") }
                        }
                        OutlinedButton(enabled = !busy, onClick = openCodexSetup) { Text("配置工作台") }
                        OutlinedButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try { manager.setRemoteAccess(!snapshot.remoteEnabled) } finally { busy = false }
                            }
                        }) { Text(if (snapshot.remoteEnabled) "关闭远程接入" else "开启远程接入") }
                        OutlinedButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    pairingInfo = manager.createRemotePairing()
                                } finally { busy = false }
                            }
                        }) { Text("生成远程配对码") }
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
                    if (snapshot.status != LocalHostRuntimeStatus.NOT_INSTALLED) {
                        OutlinedButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    if (snapshot.availableVersion != null) manager.installOnlineRuntime()
                                    else manager.checkRuntimeUpdate()
                                } finally { busy = false }
                            }
                        }) { Text(snapshot.availableVersion?.let { "升级 v$it" } ?: "检查内核更新") }
                    }
                    if (snapshot.previousVersion != null) {
                        TextButton(enabled = !busy, onClick = {
                            busy = true
                            scope.launch {
                                try { manager.rollbackRuntime() } finally { busy = false }
                            }
                        }) { Text("回滚 v${snapshot.previousVersion}") }
                    }
                    OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try { manager.refresh() } finally { busy = false }
                        }
                    }) { Text("重新检查") }
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }) { Text("后台白名单") }
                }
            }
        }
    }

    pairingInfo?.let { (link, fingerprint) ->
        AlertDialog(
            onDismissRequest = { pairingInfo = null },
            title = { Text("本机节点远程配对码（120 秒有效）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (fingerprint.isNotBlank()) {
                        Text("主机指纹：$fingerprint", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "在 Mac / iOS 版 OPL Link 或 remote.medopl.com 粘贴以下配对链接即可加密直连本平板上的 OPL App Core：",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(link, style = MaterialTheme.typography.labelSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            },
            confirmButton = {
                Button(onClick = {
                    clipboard.setText(AnnotatedString(link))
                    pairingInfo = null
                }) { Text("复制配对链接") }
            },
            dismissButton = {
                TextButton(onClick = { pairingInfo = null }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun ThreadListPane(model: CompanionModel, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        val groups = remember(model.threads) { CanonicalDirectory.group(model.threads) }
        val isAgyFilter = model.selectedFilterId == "antigravity"
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groups.forEach { (project, rows) ->
                item(key = "project:" + projectKey(project), contentType = "project") {
                    Text(projectLabel(project, rows), Modifier.padding(top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(
                    rows,
                    key = { thread -> "${thread.harnessId.length}:${thread.harnessId}:${thread.canonicalThreadId}" },
                    contentType = { "thread" },
                ) { thread ->
                    val selected = model.target?.harness == thread.harnessId && model.target?.thread == thread.canonicalThreadId
                    val sourceBadge = when {
                        thread.harnessId == "antigravity-cli" -> if (isAgyFilter) "CLI" else "Antigravity CLI"
                        thread.harnessId == "antigravity-desktop" -> if (isAgyFilter) "桌面" else "Antigravity 桌面版"
                        model.selectedFilterId == null -> Harness.canonicalDisplayName(thread.harnessId)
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
                    if (model.showArchived) "当前电脑下没有已归档的对话。" else "选择在线 Agent 开始对话，或刷新电脑状态。",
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

internal fun harnessGroupKey(harnessId: String): String = Harness.canonicalFilterId(harnessId)

internal fun harnessDisplayName(harnessId: String, fallback: String = harnessId): String =
    Harness.canonicalDisplayName(harnessId, fallback = fallback)

private fun unifiedHarnesses(harnesses: List<Harness>): List<UnifiedHarnessEntry> {
    val grouped = linkedMapOf<String, MutableList<Harness>>()
    for (harness in harnesses) {
        grouped.getOrPut(harness.filterId) { mutableListOf() }.add(harness)
    }
    return grouped.entries
        .sortedBy { Harness.filterSortRank(it.key) }
        .map { (key, items) ->
            val writableOnline = items.firstOrNull { it.online && it.writable }
            val onlineItem = writableOnline ?: items.firstOrNull { it.online }
            val primary = onlineItem ?: items.first()
            UnifiedHarnessEntry(
                key = key,
                displayName = Harness.canonicalDisplayName(key, primary.kind, primary.name),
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
