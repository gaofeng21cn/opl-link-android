package cn.onepersonlab.opl.link.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowWidthSizeClass
import cn.onepersonlab.opl.link.protocol.CanonicalDirectory
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.Harness
import cn.onepersonlab.opl.link.protocol.HostPlatformInfo
import cn.onepersonlab.opl.link.protocol.HostPlatformKind
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.protocol.ProjectIdentity
import cn.onepersonlab.opl.link.protocol.RemoteTransportEvidence
import cn.onepersonlab.opl.link.protocol.TransportPath
import cn.onepersonlab.opl.link.transport.AppInstallLaunchResult
import cn.onepersonlab.opl.link.transport.AppReleaseInfo
import cn.onepersonlab.opl.link.transport.AppUpdateCheckResult
import cn.onepersonlab.opl.link.transport.AppUpdater
import cn.onepersonlab.opl.link.transport.GatewayEcosystemOrigins
import cn.onepersonlab.opl.link.transport.GatewayProfile
import cn.onepersonlab.opl.link.transport.GatewayUsageSummary
import cn.onepersonlab.opl.link.transport.HostRef
import cn.onepersonlab.opl.link.transport.LinkRepository
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CanvasLight = androidx.compose.ui.graphics.Color(0xFFF6F7F9)
private val SurfaceVariantLight = androidx.compose.ui.graphics.Color(0xFFF0F0F0)
private val UserBubbleLight = androidx.compose.ui.graphics.Color(0xFFEAF5FC)
private val BorderLight = androidx.compose.ui.graphics.Color(0xFFD4D4D4)
private val BorderSubtleLight = androidx.compose.ui.graphics.Color(0xFFE5E5E5)
private val InkLight = androidx.compose.ui.graphics.Color(0xFF171717)
private val MutedInkLight = androidx.compose.ui.graphics.Color(0xFF575757)
private val AccentLight = androidx.compose.ui.graphics.Color(0xFF0369A1)
private val AccentTextLight = androidx.compose.ui.graphics.Color(0xFF075985)
private val AccentSoftLight = androidx.compose.ui.graphics.Color(0xFFF0F9FF)
private val AmberLight = androidx.compose.ui.graphics.Color(0xFFB45309)
private val AmberSoftLight = androidx.compose.ui.graphics.Color(0xFFFFFBEB)
private val DangerLight = androidx.compose.ui.graphics.Color(0xFFB91C1C)

private val CanvasDark = androidx.compose.ui.graphics.Color(0xFF0C0D10)
private val SurfaceDark = androidx.compose.ui.graphics.Color(0xFF161921)
private val SurfaceVariantDark = androidx.compose.ui.graphics.Color(0xFF1C202B)
private val UserBubbleDark = androidx.compose.ui.graphics.Color(0xFF142233)
private val BorderDark = androidx.compose.ui.graphics.Color(0xFF343B4A)
private val BorderSubtleDark = androidx.compose.ui.graphics.Color(0xFF262B36)
private val InkDark = androidx.compose.ui.graphics.Color(0xFFF3F4F6)
private val MutedInkDark = androidx.compose.ui.graphics.Color(0xFFB4BAC8)
private val AccentButtonDark = androidx.compose.ui.graphics.Color(0xFF0284C7)
private val AccentDark = androidx.compose.ui.graphics.Color(0xFF38BDF8)
private val AccentSoftDark = androidx.compose.ui.graphics.Color(0xFF112333)
private val AmberDark = androidx.compose.ui.graphics.Color(0xFFFBBF24)
private val AmberSoftDark = androidx.compose.ui.graphics.Color(0xFF2B2212)
private val DangerDark = androidx.compose.ui.graphics.Color(0xFFF87171)

internal fun formatQuotaAmount(amount: Double?, currency: String = "USD"): String {
    if (amount == null) return "--"
    val symbol = if (currency.equals("CNY", ignoreCase = true) || currency.equals("RMB", ignoreCase = true)) "¥" else "$"
    return String.format(Locale.US, "%s%,.2f", symbol, amount)
}

@Composable
fun OplLinkTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val dark = darkTheme
    val colors = if (dark) darkColorScheme(
        primary = AccentButtonDark,
        onPrimary = androidx.compose.ui.graphics.Color.White,
        primaryContainer = AccentSoftDark,
        onPrimaryContainer = AccentDark,
        secondary = AccentDark,
        onSecondary = InkDark,
        secondaryContainer = UserBubbleDark,
        onSecondaryContainer = InkDark,
        tertiary = AmberDark,
        tertiaryContainer = AmberSoftDark,
        onTertiaryContainer = AmberDark,
        background = CanvasDark,
        onBackground = InkDark,
        surface = SurfaceDark,
        onSurface = InkDark,
        surfaceVariant = SurfaceVariantDark,
        onSurfaceVariant = MutedInkDark,
        outline = BorderDark,
        outlineVariant = BorderSubtleDark,
        error = DangerDark,
    ) else lightColorScheme(
        primary = AccentLight,
        onPrimary = androidx.compose.ui.graphics.Color.White,
        primaryContainer = AccentSoftLight,
        onPrimaryContainer = AccentTextLight,
        secondary = AccentLight,
        onSecondary = InkLight,
        secondaryContainer = UserBubbleLight,
        onSecondaryContainer = InkLight,
        tertiary = AmberLight,
        tertiaryContainer = AmberSoftLight,
        onTertiaryContainer = AmberLight,
        background = CanvasLight,
        onBackground = InkLight,
        surface = androidx.compose.ui.graphics.Color.White,
        onSurface = InkLight,
        surfaceVariant = SurfaceVariantLight,
        onSurfaceVariant = MutedInkLight,
        outline = BorderLight,
        outlineVariant = BorderSubtleLight,
        error = DangerLight,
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
    oidcCallbackUri: String? = null,
    onOidcCallbackConsumed: () -> Unit = {},
    shareIntent: Intent? = null,
    onShareIntentConsumed: () -> Unit = {},
    appUpdater: AppUpdater? = null,
    appearanceMode: String = "system",
    onAppearanceChange: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var showConnections by remember { mutableStateOf(initialLink != null) }
    var firstLink by remember(initialLink) { mutableStateOf(initialLink) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showUpdater by remember { mutableStateOf(false) }
    var oidcBusy by remember { mutableStateOf(false) }
    var updateAvailable by remember(appUpdater) { mutableStateOf<AppReleaseInfo?>(null) }
    var updateCheckMessage by remember(appUpdater) { mutableStateOf<String?>(null) }
    var updateBusy by remember(appUpdater) { mutableStateOf(false) }
    var updateProgress by remember(appUpdater) { mutableStateOf<Float?>(null) }
    var pendingShare by remember { mutableStateOf<Intent?>(null) }
    val widthClass = currentWindowAdaptiveInfo().windowSizeClass.windowWidthSizeClass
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
    val runUpdateCheck: (Boolean) -> Unit = { openDialog ->
        val updater = appUpdater
        if (updater != null && !updateBusy) {
            if (openDialog) showUpdater = true
            updateBusy = true
            scope.launch {
                try {
                    val res = withContext(Dispatchers.IO) { updater.checkForUpdate() }
                    when (res) {
                        is AppUpdateCheckResult.UpdateAvailable -> {
                            updateAvailable = res.release
                            updateCheckMessage = "发现新版 v${res.release.version}（当前 ${res.currentVersion}）"
                            showUpdater = true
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
    }
    val currentStatus by rememberUpdatedState(model.status)

    LaunchedEffect(repository) {
        refreshAccountSummary()
    }
    LaunchedEffect(model.accountProfile, model.accountUsage) {
        if (model.accountProfile != null) {
            gatewayProfile = model.accountProfile
            if (model.accountUsage != null) gatewayUsage = model.accountUsage
        }
    }
    LaunchedEffect(model.pairedHosts) {
        if (model.selectedHost == null && model.pairedHosts.isNotEmpty()) {
            model.selectHost(model.pairedHosts.first())
        }
    }

    LaunchedEffect(oidcCallbackUri) {
        val raw = oidcCallbackUri ?: return@LaunchedEffect
        val req = model.pendingOidcRequest
        if (req == null) {
            onOidcCallbackConsumed()
            return@LaunchedEffect
        }
        oidcBusy = true
        try {
            val completedProfile = withContext(Dispatchers.IO) { repository.account.completeOidc(raw, req) }
            model.clearPendingOidc()
            val summary = withContext(Dispatchers.IO) { runCatching { repository.account.refreshAccountSummary() }.getOrNull() }
            gatewayProfile = summary?.first ?: completedProfile
            gatewayUsage = summary?.second
            model.refreshAccountState(discoverHosts = true, autoSync = true)
            snackbarHostState.showSnackbar("已登录 OPL Cloud", duration = SnackbarDuration.Short)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: Exception) {
            model.clearPendingOidc()
            snackbarHostState.showSnackbar(err.message ?: "OPL Cloud 登录失败，请重试。", duration = SnackbarDuration.Short)
        } finally {
            oidcBusy = false
            onOidcCallbackConsumed()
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

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OplBrandMark(
                            inkColor = MaterialTheme.colorScheme.onSurface,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text("OPL / Link", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        model.selectedHost?.let { host ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    HostDeviceGlyph(
                                        platform = host.platform,
                                        hostName = host.name,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        host.name,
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
                        (model.target?.thread != null || model.composingNew || model.selectedHarness != null || model.selectedFilterId != null)
                    ) {
                        TextButton(onClick = model::back) { Text("返回") }
                    }
                },
                actions = {
                    model.selectedHost?.let {
                        ConnectionStatusCapsule(
                            connected = model.connection != null,
                            loading = model.loading,
                            evidence = model.transportEvidence,
                            onClick = { showDiagnostics = true },
                        )
                    }
                    IconButton(
                        onClick = model::refresh,
                        enabled = !model.loading,
                        modifier = Modifier.semantics { contentDescription = "刷新" },
                    ) {
                        RefreshGlyph(color = MaterialTheme.colorScheme.onSurface)
                    }
                    IconButton(
                        onClick = { showSettings = true },
                        modifier = Modifier.semantics { contentDescription = "偏好与诊断" },
                    ) {
                        SettingsGlyph(color = MaterialTheme.colorScheme.onSurface)
                    }
                    AccountTopActionPill(
                        profile = gatewayProfile,
                        showBalance = widthClass == WindowWidthSizeClass.EXPANDED,
                        onClick = { showConnections = true },
                    )
                },
            )
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            if (model.globalPending.isNotEmpty()) {
                GlobalPendingApprovalBanner(
                    entries = model.globalPending,
                    onJump = model::openPendingApproval,
                )
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = widthClass == WindowWidthSizeClass.COMPACT
            val expanded = widthClass == WindowWidthSizeClass.EXPANDED
            val target = model.target
            val selected = model.selectedHost
            if (model.pairedHostsLoaded && model.pairedHosts.isEmpty()) {
                WelcomeView(
                    origins = gatewayUsage?.origins ?: GatewayEcosystemOrigins.PRODUCTION,
                    oidcBusy = oidcBusy,
                    onOidcLogin = {
                        runCatching {
                            val req = model.beginOidcSignIn()
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(req.authorizeUrl)))
                        }.onFailure {
                            showConnections = true
                        }
                    },
                    onOpenConnections = { showConnections = true },
                    onOpenUrl = { url ->
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                )
            } else if (compact) {
                BackHandler(
                    enabled = target?.thread != null || model.composingNew || model.selectedHarness != null || model.selectedFilterId != null,
                ) {
                    model.back()
                }
                if ((target?.thread != null && (model.detail != null || model.loading)) || (target != null && model.composingNew)) {
                    ConversationPane(
                        model = model,
                        share = pendingShare,
                        clearShare = {
                            pendingShare = null
                            clearIncoming(context)
                            onShareIntentConsumed()
                        },
                        modifier = Modifier.fillMaxSize(),
                        modelRefreshKey = Pair(gatewayProfile?.id, model.harnesses.size),
                        isSignedIn = gatewayProfile != null,
                    )
                } else DirectoryPane(
                    model,
                    model::newConversation,
                    { showConnections = true },
                    gatewayProfile,
                    gatewayUsage,
                    { showConnections = true },
                    showAccountCard = true,
                    Modifier.fillMaxSize(),
                )
            } else {
                val narrow = !expanded
                Row(Modifier.fillMaxSize()) {
                    HostRail(
                        hosts = model.pairedHosts,
                        selected = selected,
                        profile = gatewayProfile,
                        usage = gatewayUsage,
                        onSelect = model::selectHost,
                        onOpenAccount = { showConnections = true },
                        narrow = narrow,
                    )
                    if (expanded) {
                        DirectoryPane(
                            model,
                            model::newConversation,
                            { showConnections = true },
                            gatewayProfile,
                            gatewayUsage,
                            { showConnections = true },
                            showAccountCard = false,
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
                            modelRefreshKey = Pair(gatewayProfile?.id, model.harnesses.size),
                            isSignedIn = gatewayProfile != null,
                        )
                    } else if (selected == null || (target?.thread == null && !model.composingNew)) {
                        DirectoryPane(
                            model,
                            model::newConversation,
                            { showConnections = true },
                            gatewayProfile,
                            gatewayUsage,
                            { showConnections = true },
                            showAccountCard = true,
                            Modifier.fillMaxSize(),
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
                            modelRefreshKey = Pair(gatewayProfile?.id, model.harnesses.size),
                            isSignedIn = gatewayProfile != null,
                        )
                    }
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
            onAccountChanged = { updatedProfile, updatedUsage ->
                if (updatedProfile != null) {
                    gatewayProfile = updatedProfile
                    if (updatedUsage != null) gatewayUsage = updatedUsage else refreshAccountSummary()
                } else {
                    gatewayProfile = null
                    gatewayUsage = null
                }
            },
            onBeginOidcSignIn = model::beginOidcSignIn,
            oidcBusy = oidcBusy,
            onDiscoveredHosts = { hosts -> model.syncGatewayHosts(hosts, repository.account) },
        )
    }

    if (showSettings) {
        SettingsAndDiagnosticsDialog(
            appearanceMode = appearanceMode,
            onAppearanceChange = onAppearanceChange,
            origins = gatewayUsage?.origins ?: GatewayEcosystemOrigins.PRODUCTION,
            selectedHost = model.selectedHost,
            connected = model.connection != null,
            loading = model.loading,
            evidence = model.transportEvidence,
            hasUpdater = appUpdater != null,
            updateBusy = updateBusy,
            updateMessage = updateCheckMessage,
            onCheckUpdates = { runUpdateCheck(true) },
            onOpenHostDiagnostics = {
                showSettings = false
                showDiagnostics = true
            },
            onOpenUrl = { url ->
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            },
            onDismiss = { showSettings = false },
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
                    val sizeLabel = if (release.sizeBytes > 0L) "（${release.sizeBytes / (1024 * 1024)} MB）" else ""
                    Text(
                        "包名资产：${release.assetName}$sizeLabel",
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
    connected: Boolean,
    loading: Boolean,
    evidence: RemoteTransportEvidence?,
    onClick: () -> Unit,
) {
    val label = transportBadgeLabel(connected, loading, evidence)
    val containerColor = when {
        !connected -> MaterialTheme.colorScheme.surfaceVariant
        evidence?.selectedTransport in setOf(TransportPath.lan, TransportPath.p2p) ->
            MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        !connected -> MaterialTheme.colorScheme.onSurfaceVariant
        evidence?.selectedTransport in setOf(TransportPath.lan, TransportPath.p2p) ->
            MaterialTheme.colorScheme.onPrimaryContainer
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
    val pathText = transportBadgeLabel(connected, loading, evidence)
    val platformLabel = HostPlatformInfo.resolve(host.platform, host.name).displayLabel
    var showTechnical by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("连接状态 · ${host.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("设备类型：$platformLabel", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("当前路径：$pathText", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(
                    "安全保护：端到端加密已启用（云端仅转发密文，不读取正文）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!connected) {
                    Text(
                        "当前未连接设备。可点击「重新连接」或确认原设备上的 OPL Link 服务状态。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { showTechnical = !showTechnical },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                ) {
                    Text(if (showTechnical) "收起技术诊断详情" else "展开技术诊断详情")
                }
                if (showTechnical) {
                    HorizontalDivider()
                    Text(
                        "协议套件：Noise_IK_25519_ChaChaPoly_SHA256",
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
                                "ICE 候选类型：本地 ${local.name} / 设备 ${remote.name}",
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
                    } else Unit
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
    connected: Boolean,
    loading: Boolean,
    evidence: RemoteTransportEvidence?,
): String {
    if (!connected) return if (loading) "连接中" else "未连接"
    return when (evidence?.selectedTransport) {
        TransportPath.lan -> "局域网直连"
        TransportPath.p2p -> "点对点直连"
        TransportPath.turn -> "云端安全中转"
        TransportPath.relay -> "云端安全中转"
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
        TextButton(onClick = onClick) { Text("登录 OPL Cloud") }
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
private fun OplBrandMark(
    inkColor: androidx.compose.ui.graphics.Color,
    accentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier.size(20.dp),
) {
    Canvas(modifier.semantics { contentDescription = "OPL Link" }) {
        val stroke = (size.minDimension * 0.145f).coerceAtLeast(1.8f)
        val pillWidth = size.minDimension * 0.54f
        val pillHeight = size.minDimension * 0.34f
        val corner = CornerRadius(pillHeight * 0.5f, pillHeight * 0.5f)
        val shift = size.minDimension * 0.12f
        rotate(degrees = -42f, pivot = center) {
            drawRoundRect(
                color = inkColor,
                topLeft = Offset(center.x - pillWidth * 0.5f - shift, center.y - pillHeight * 0.5f - shift * 0.35f),
                size = Size(pillWidth, pillHeight),
                cornerRadius = corner,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(center.x - pillWidth * 0.5f + shift, center.y - pillHeight * 0.5f + shift * 0.35f),
                size = Size(pillWidth, pillHeight),
                cornerRadius = corner,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun RefreshGlyph(
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier.size(20.dp),
) {
    Canvas(modifier) {
        val stroke = 1.9.dp.toPx()
        val inset = size.minDimension * 0.18f
        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
        drawArc(
            color = color,
            startAngle = -50f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        val tip = Offset(size.width - inset, center.y - size.height * 0.10f)
        drawLine(color = color, start = tip, end = Offset(tip.x - size.width * 0.18f, tip.y - size.height * 0.04f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color = color, start = tip, end = Offset(tip.x + size.width * 0.04f, tip.y - size.height * 0.20f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun SettingsGlyph(
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier.size(20.dp),
) {
    Canvas(modifier) {
        val stroke = 1.8.dp.toPx()
        val outerR = size.minDimension * 0.30f
        val innerR = size.minDimension * 0.12f
        val tickLen = size.minDimension * 0.10f
        drawCircle(color = color, radius = outerR, center = center, style = Stroke(width = stroke))
        drawCircle(color = color, radius = innerR, center = center, style = Stroke(width = stroke))
        for (i in 0 until 8) {
            val angle = Math.toRadians(i * 45.0)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = color,
                start = Offset(center.x + cosA * outerR, center.y + sinA * outerR),
                end = Offset(center.x + cosA * (outerR + tickLen), center.y + sinA * (outerR + tickLen)),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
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
internal fun HostDeviceGlyph(
    platform: String? = null,
    hostName: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier.size(20.dp),
) {
    val resolved = HostPlatformInfo.resolve(platform, hostName)
    when (resolved.kind) {
        HostPlatformKind.ANDROID -> {
            Canvas(modifier.semantics { contentDescription = resolved.displayLabel }) {
                val stroke = 2.dp.toPx()
                drawRoundRect(
                    color = color,
                    topLeft = Offset(size.width * 0.14f, size.height * 0.14f),
                    size = Size(size.width * 0.72f, size.height * 0.72f),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                    style = Stroke(width = stroke),
                )
                drawLine(
                    color = color,
                    start = Offset(size.width * 0.40f, size.height * 0.74f),
                    end = Offset(size.width * 0.60f, size.height * 0.74f),
                    strokeWidth = stroke,
                )
            }
        }
        HostPlatformKind.CLOUD -> {
            Canvas(modifier.semantics { contentDescription = resolved.displayLabel }) {
                val stroke = 2.dp.toPx()
                drawRoundRect(
                    color = color,
                    topLeft = Offset(size.width * 0.12f, size.height * 0.30f),
                    size = Size(size.width * 0.76f, size.height * 0.46f),
                    cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                    style = Stroke(width = stroke),
                )
                drawCircle(
                    color = color,
                    radius = size.minDimension * 0.15f,
                    center = Offset(size.width * 0.44f, size.height * 0.32f),
                    style = Stroke(width = stroke),
                )
            }
        }
        else -> {
            DesktopMonitorGlyph(
                color = color,
                modifier = modifier.semantics { contentDescription = resolved.displayLabel },
            )
        }
    }
}

@Composable
private fun AccountStatPill(
    label: String,
    value: String,
    secondary: String? = null,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
        },
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!secondary.isNullOrBlank()) {
                Text(
                    secondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal fun formatCompactTokens(tokens: Long): String = when {
    tokens >= 1_000_000L -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format(Locale.US, "%.0fK", tokens / 1_000.0)
    else -> tokens.toString()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GatewayAccountCard(
    profile: GatewayProfile?,
    usage: GatewayUsageSummary?,
    onOpenAccount: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onOpenAccount,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = if (compact) 14.dp else 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(if (compact) 30.dp else 26.dp)
                        .background(
                            if (profile != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (profile?.label?.take(1) ?: "O").uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (profile != null) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    profile?.label ?: "登录 OPL Cloud",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (profile != null) "账号 ›" else "登录 ›",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                when {
                    profile != null && profile.email.isNotBlank() && profile.email != profile.label -> profile.email
                    profile != null -> "点击管理账号与配额"
                    else -> "登录后同步远程设备与额度用量"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (profile != null) {
                val currency = usage?.currency ?: profile.currency
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val todayTokens = usage?.todayTokens
                    AccountStatPill(
                        label = "余额",
                        value = formatQuotaAmount(profile.balance, currency),
                        secondary = if (todayTokens != null) "OPL Cloud" else null,
                        highlighted = true,
                        modifier = Modifier.weight(1f),
                    )
                    AccountStatPill(
                        label = "今日用量",
                        value = formatQuotaAmount(usage?.todayCost, currency),
                        secondary = todayTokens?.let { "${formatCompactTokens(it)} tok" },
                        highlighted = false,
                        modifier = Modifier.weight(1f),
                    )
                }
                val groups = usage?.activeGroups.orEmpty()
                if (groups.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        groups.forEach { group ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                            ) {
                                Text(
                                    group,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HostRail(
    hosts: List<HostRef>,
    selected: HostRef?,
    profile: GatewayProfile?,
    usage: GatewayUsageSummary?,
    onSelect: (HostRef) -> Unit,
    onOpenAccount: () -> Unit,
    narrow: Boolean,
) {
    NavigationRail(
        modifier = Modifier.width(if (narrow) 76.dp else 244.dp).fillMaxHeight(),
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
            val cloudHosts = remember(hosts) { hosts.filter { it.platformInfo.kind == HostPlatformKind.CLOUD } }
            val localHosts = remember(hosts) { hosts.filter { it.platformInfo.kind != HostPlatformKind.CLOUD } }
            val sections = buildList {
                if (cloudHosts.isNotEmpty() && localHosts.isNotEmpty()) {
                    add((if (narrow) "云端" else "OPL Cloud 云端工作空间") to cloudHosts)
                    add((if (narrow) "本地" else "我的本地设备") to localHosts)
                } else {
                    add(null to hosts)
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = if (narrow) 0.dp else 6.dp)) {
                sections.forEach { (sectionLabel, sectionHosts) ->
                    if (sectionLabel != null) {
                        Text(
                            sectionLabel,
                            Modifier.padding(horizontal = if (narrow) 8.dp else 14.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    sectionHosts.forEach { host ->
                        val isSelected = host.key == selected?.key
                        NavigationRailItem(
                            selected = isSelected,
                            onClick = { onSelect(host) },
                            icon = {
                                val tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                HostDeviceGlyph(host.platform, host.name, tint)
                            },
                            label = {
                                Text(
                                    host.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            alwaysShowLabel = true,
                            modifier = if (narrow) Modifier else Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (!narrow) {
                GatewayAccountCard(
                    profile = profile,
                    usage = usage,
                    onOpenAccount = onOpenAccount,
                    compact = false,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun DirectoryPane(
    model: CompanionModel,
    onNew: (Harness) -> Unit,
    openConnections: () -> Unit,
    profile: GatewayProfile?,
    usage: GatewayUsageSummary?,
    onOpenAccount: () -> Unit,
    showAccountCard: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = 16.dp)) {
        if (showAccountCard) {
            GatewayAccountCard(
                profile = profile,
                usage = usage,
                onOpenAccount = onOpenAccount,
                compact = true,
                modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
            )
        }
        HostAndHarnessSelector(model, onNew)
        if (model.selectedHost != null && !model.showArchived) {
            WorkbenchOverviewStrip(model)
        }
        if (model.selectedHost == null) EmptyState(
            "连接一台设备",
            "这里会显示远端 Mac、Linux、Windows 或 Android 平板上的 Codex、Claude Code、Antigravity 与协作工作台会话。",
            "连接设备",
            openConnections,
        ) else ThreadListPane(model, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
private fun HostAndHarnessSelector(
    model: CompanionModel,
    onNew: (Harness) -> Unit,
) {
    val host = model.selectedHost
    val title = host?.name ?: "设备与会话"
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
                    FilterChip(host?.key == ref.key, { model.selectHost(ref) }, label = { Text(ref.name) })
                }
            }
        }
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
private fun ThreadListPane(model: CompanionModel, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var searchQuery by remember(model.selectedHost?.key) { mutableStateOf("") }
        if (model.threads.isNotEmpty() || searchQuery.isNotEmpty()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it.take(120) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("筛选标题或目录…") },
                trailingIcon = if (searchQuery.isNotEmpty()) ({
                    TextButton(onClick = { searchQuery = "" }) { Text("清除") }
                }) else null,
            )
        }
        val query = searchQuery.trim()
        val filteredThreads = remember(model.threads, query) {
            if (query.isEmpty()) model.threads
            else model.threads.filter { thread ->
                thread.title.contains(query, ignoreCase = true) ||
                    thread.projectLabel.contains(query, ignoreCase = true) ||
                    thread.harnessId.contains(query, ignoreCase = true) ||
                    thread.previewText.contains(query, ignoreCase = true)
            }
        }
        val groups = remember(filteredThreads) { CanonicalDirectory.group(filteredThreads) }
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
                    val hostKey = model.selectedHost?.key.orEmpty()
                    val isUnread = hostKey.isNotEmpty() && model.isThreadUnread(hostKey, thread)
                    val statusBadge = when {
                        thread.snapshot["status"]?.get("type")?.string == "active" -> "运行中"
                        isUnread -> "新完成"
                        thread.archived -> "已归档"
                        thread.readOnly -> "只读"
                        else -> null
                    }
                    val updatedLabel = formatThreadTimestamp(thread.updatedAtMillis.toLong())
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth().clickable { model.openThread(thread) },
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (isUnread) {
                                    Box(
                                        Modifier.size(7.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                                    )
                                }
                                Text(
                                    thread.title,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (thread.previewText.isNotEmpty() && thread.previewText != thread.title) {
                                Text(
                                    thread.previewText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val meta = listOfNotNull(sourceBadge, statusBadge, updatedLabel)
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
            if (!model.loading && filteredThreads.isEmpty()) item {
                val emptyTitle = when {
                    query.isNotEmpty() -> "没有匹配的会话"
                    model.showArchived -> "暂无归档会话"
                    else -> "暂无会话"
                }
                val emptyDetail = when {
                    query.isNotEmpty() -> "请尝试更换筛选关键词或清除搜索。"
                    model.showArchived -> "当前设备下没有已归档的对话。"
                    else -> "选择在线工具开始对话，或刷新设备状态。"
                }
                EmptyState(emptyTitle, emptyDetail, null, {})
            }
        }
    }
}

private fun formatThreadTimestamp(rawEpoch: Long, nowMs: Long = System.currentTimeMillis()): String? {
    if (rawEpoch <= 0L) return null
    val epochMs = if (rawEpoch in 1L..999_999_999_999L) rawEpoch * 1000L else rawEpoch
    if (epochMs < 1_577_836_800_000L) return null
    val ageMs = nowMs - epochMs
    val pattern = if (ageMs >= 7L * 24L * 60L * 60L * 1000L) "M月d日" else "MM-dd HH:mm"
    val formatter = SimpleDateFormat(pattern, Locale.getDefault())
    return formatter.format(Date(epochMs))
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
private fun WelcomeView(
    origins: GatewayEcosystemOrigins,
    oidcBusy: Boolean,
    onOidcLogin: () -> Unit,
    onOpenConnections: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                OplBrandMark(
                    inkColor = MaterialTheme.colorScheme.onSurface,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
                Text("工作从原设备接续", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "OPL Cloud 与 OPL Gateway 共用同一账号。登录后可自动同步 Mac、Linux、Windows、云端工作空间与 Android 平板，端到端加密接续研发对话与审批。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    enabled = !oidcBusy,
                    onClick = onOidcLogin,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(if (oidcBusy) "正在完成登录…" else "使用 OPL Cloud 登录")
                }
                OutlinedButton(
                    enabled = !oidcBusy,
                    onClick = onOpenConnections,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("扫码连接设备")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(onClick = { onOpenUrl(origins.cloud) }) { Text("OPL Cloud") }
                    TextButton(onClick = { onOpenUrl(origins.gateway) }) { Text("OPL Gateway") }
                    TextButton(onClick = { onOpenUrl(origins.status) }) { Text("服务状态") }
                }
            }
        }
    }
}

@Composable
private fun GlobalPendingApprovalBanner(
    entries: List<PendingApprovalEntry>,
    onJump: (PendingApprovalEntry) -> Unit,
) {
    val first = entries.firstOrNull() ?: return
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "有 ${entries.size} 项操作等待确认",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${first.hostName} · ${first.request["method"]?.string ?: "审批请求"}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledTonalButton(onClick = { onJump(first) }) {
                Text("前往处理")
            }
        }
    }
}

@Composable
private fun WorkbenchOverviewStrip(model: CompanionModel) {
    val hostKey = model.selectedHost?.key.orEmpty()
    val runningThreads = remember(model.threads) {
        model.threads.filter {
            val type = it.snapshot["status"]?.get("type")?.string
            val flags = (it.snapshot["status"]?.get("activeFlags") as? cn.onepersonlab.opl.link.protocol.JsonValue.Array)?.values.orEmpty()
            type == "active" || flags.any { f -> f.string?.contains("running", ignoreCase = true) == true }
        }
    }
    val unreadThreads = remember(model.threads, model.unreadCompletedKeys, hostKey) {
        model.threads.filter { hostKey.isNotEmpty() && model.isThreadUnread(hostKey, it) }
    }
    val pendingEntries = model.hostPending
    if (runningThreads.isEmpty() && unreadThreads.isEmpty() && pendingEntries.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("工作台总览", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "${model.threads.size} 个会话",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OverviewMetricChip(
                    label = "运行中",
                    count = runningThreads.size,
                    highlighted = runningThreads.isNotEmpty(),
                    onClick = { runningThreads.firstOrNull()?.let(model::openThread) },
                )
                OverviewMetricChip(
                    label = "待审批",
                    count = pendingEntries.size,
                    highlighted = pendingEntries.isNotEmpty(),
                    onClick = { pendingEntries.firstOrNull()?.let(model::openPendingApproval) },
                )
                OverviewMetricChip(
                    label = "新完成",
                    count = unreadThreads.size,
                    highlighted = unreadThreads.isNotEmpty(),
                    onClick = { unreadThreads.firstOrNull()?.let(model::openThread) },
                )
            }
        }
    }
}

@Composable
private fun OverviewMetricChip(
    label: String,
    count: Int,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = count > 0,
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SettingsAndDiagnosticsDialog(
    appearanceMode: String,
    onAppearanceChange: (String) -> Unit,
    origins: GatewayEcosystemOrigins,
    selectedHost: HostRef?,
    connected: Boolean,
    loading: Boolean,
    evidence: RemoteTransportEvidence?,
    hasUpdater: Boolean,
    updateBusy: Boolean,
    updateMessage: String?,
    onCheckUpdates: () -> Unit,
    onOpenHostDiagnostics: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("偏好与诊断") },
        text = {
            Column(Modifier.fillMaxWidth().rememberScrollStateIfLong(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("外观主题", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (mode, title) ->
                        FilterChip(
                            selected = appearanceMode == mode,
                            onClick = { onAppearanceChange(mode) },
                            label = { Text(title) },
                        )
                    }
                }
                HorizontalDivider()
                Text("传输与安全中转诊断", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                val relayRatioLabel = when {
                    !connected -> "当前未连接设备"
                    evidence?.selectedTransport in setOf(TransportPath.lan, TransportPath.p2p) -> "直连优先（安全中转占比 0%）"
                    evidence?.selectedTransport in setOf(TransportPath.turn, TransportPath.relay) -> "云端安全中转（安全中转占比 100%）"
                    else -> "正在评估链路状态…"
                }
                Text(
                    "链路策略：${transportBadgeLabel(connected, loading, evidence)} · $relayRatioLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (selectedHost != null) {
                    TextButton(onClick = onOpenHostDiagnostics, contentPadding = PaddingValues(0.dp)) {
                        Text("查看 ${selectedHost.name} 连接详情")
                    }
                }
                HorizontalDivider()
                Text("OPL 生态直达", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "OPL Cloud" to origins.cloud,
                        "OPL Gateway" to origins.gateway,
                        "OPL Link Web" to origins.link,
                        "服务状态" to origins.status,
                    ).forEach { (label, url) ->
                        OutlinedButton(onClick = { onOpenUrl(url) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (hasUpdater) {
                    HorizontalDivider()
                    Text("应用版本", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (!updateMessage.isNullOrBlank()) {
                        Text(updateMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = onCheckUpdates, enabled = !updateBusy) {
                        Text(if (updateBusy) "正在检查更新…" else "检查应用更新")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

@Composable
private fun Modifier.rememberScrollStateIfLong(): Modifier = verticalScroll(rememberScrollState())

@Composable
private fun EmptyState(title: String, detail: String, action: String?, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action?.let { OutlinedButton(onClick = onAction) { Text(it) } }
    }
}
