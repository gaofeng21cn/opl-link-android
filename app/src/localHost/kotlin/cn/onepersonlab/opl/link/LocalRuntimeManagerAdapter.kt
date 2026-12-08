package cn.onepersonlab.opl.link

import android.content.Context
import cn.onepersonlab.opl.link.runtime.LocalRemoteAccessStatus
import cn.onepersonlab.opl.link.runtime.LocalRuntimeOwner
import cn.onepersonlab.opl.link.runtime.LocalStudioAuthorization
import cn.onepersonlab.opl.link.runtime.RuntimeOnlineCandidate
import cn.onepersonlab.opl.link.runtime.RuntimeOnlineUpdater
import cn.onepersonlab.opl.link.runtime.authorizeLocalHost
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.transport.LocalHostCredentials
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeManager
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeSnapshot
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Bridges the localHost-only runtime module into the common UI without leaking it into base. */
class LocalRuntimeManagerAdapter(context: Context, private val repository: LinkRepository) : LocalHostRuntimeManager {
    private val appContext = context.applicationContext
    private val manager = LocalRuntimeOwner.manager(appContext)
    private val _state = MutableStateFlow(mapSnapshot(manager.snapshot(), previous = null))
    @Volatile private var remoteAccess: LocalRemoteAccessStatus? = null
    @Volatile private var onlineCandidate: RuntimeOnlineCandidate? = null

    override val state: StateFlow<LocalHostRuntimeSnapshot> = _state.asStateFlow()

    @androidx.compose.runtime.Composable
    override fun Workbench(onClose: () -> Unit, onboarding: Boolean) {
        if (onboarding) LocalStudioCodexSetup(manager, onClose)
        else LocalStudioWorkbench(manager, onClose)
    }

    override suspend fun refresh() = withContext(Dispatchers.IO) {
        val snapshot = manager.refresh()
        if (snapshot.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING) {
            remoteAccess = runCatching { manager.remoteAccessStatus() }.getOrNull()
            _state.value = restoreLocalHost(snapshot)
        } else {
            remoteAccess = null
            repository.deactivateLocalHost()
            _state.value = map(snapshot)
        }
    }

    override suspend fun start() = withContext(Dispatchers.IO) {
        val before = manager.refresh()
        if (before.status != cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED &&
            before.status != cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING
        ) {
            repository.deactivateLocalHost()
            _state.value = map(before)
            return@withContext
        }
        if (before.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING) {
            LocalRuntimeForegroundService.start(appContext)
            val restored = registerLocalHost(before)
            if (restored.status == LocalHostRuntimeStatus.RUNNING) {
                LocalRuntimeForegroundService.runtimeStarted(appContext)
                remoteAccess = runCatching { manager.remoteAccessStatus() }.getOrNull()
            } else {
                LocalRuntimeForegroundService.runtimeStartFailed(appContext)
            }
            _state.value = mapWithExtras(restored)
            return@withContext
        }

        LocalRuntimeForegroundService.start(appContext)
        val snapshot = manager.start()
        _state.value = if (snapshot.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING) {
            registerLocalHost(snapshot).also { registered ->
                if (registered.status == LocalHostRuntimeStatus.RUNNING) {
                    LocalRuntimeForegroundService.runtimeStarted(appContext)
                    remoteAccess = runCatching { manager.remoteAccessStatus() }.getOrNull()
                } else {
                    LocalRuntimeForegroundService.runtimeStartFailed(appContext)
                }
            }.let(::mapWithExtras)
        } else {
            remoteAccess = null
            repository.deactivateLocalHost()
            LocalRuntimeForegroundService.runtimeStartFailed(appContext)
            map(snapshot)
        }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) {
        try {
            remoteAccess = null
            _state.value = map(manager.stop())
        } finally {
            repository.deactivateLocalHost()
            LocalRuntimeForegroundService.runtimeStopped(appContext)
        }
    }

    override suspend fun checkRuntimeUpdate() = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(updateMessage = "正在检查运行环境更新…")
        val found = runCatching { RuntimeOnlineUpdater.checkLatest(manager.activeManifest()) }.getOrNull()
        onlineCandidate = found
        _state.value = _state.value.copy(
            availableVersion = found?.takeIf { !it.alreadyInstalled }?.manifest?.studioVersion,
            updateMessage = when {
                found == null -> "暂未获取到已签名 Linux ARM64 运行时。"
                found.alreadyInstalled -> "当前运行时（v${found.manifest.studioVersion}）已是最新已签名版本。"
                else -> "发现新版运行时 v${found.manifest.studioVersion}（${found.manifest.artifactBytes / (1024 * 1024)} MB）。"
            },
        )
    }

    override suspend fun installOnlineRuntime() = withContext(Dispatchers.IO) {
        val candidate = onlineCandidate ?: RuntimeOnlineUpdater.checkLatest(manager.activeManifest()).also {
            onlineCandidate = it
        }
        if (candidate == null) {
            _state.value = _state.value.copy(updateMessage = "未找到可用的已签名运行时发布。")
            return@withContext
        }
        if (candidate.alreadyInstalled && manager.refresh().status != cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.NOT_INSTALLED) {
            _state.value = _state.value.copy(updateMessage = "当前运行时已安装且校验一致。")
            return@withContext
        }
        val wasRunning = manager.snapshot().status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING
        if (wasRunning) {
            repository.deactivateLocalHost()
            manager.stop()
            LocalRuntimeForegroundService.runtimeStopped(appContext)
        }
        _state.value = _state.value.copy(updateProgress = 0f, updateMessage = "准备下载 v${candidate.manifest.studioVersion}…")
        try {
            val result = RuntimeOnlineUpdater.downloadAndInstall(manager, appContext.cacheDir, candidate) { stage, done, total ->
                val ratio = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                val text = if (stage == "verifying") {
                    "正在单遍流式验签与解包…"
                } else {
                    "正在下载运行时：${done / (1024 * 1024)} / ${total / (1024 * 1024)} MB"
                }
                _state.value = _state.value.copy(updateProgress = ratio, updateMessage = text)
            }
            onlineCandidate = null
            _state.value = map(result).copy(
                updateProgress = null,
                updateMessage = if (result.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED) {
                    "运行时 v${result.version} 安装并验签完成。"
                } else result.detail,
            )
            if (wasRunning && result.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED) {
                start()
            }
        } catch (error: Throwable) {
            _state.value = map(manager.refresh()).copy(
                updateProgress = null,
                updateMessage = "在线安装失败：${error.message ?: error::class.java.simpleName}",
            )
        }
    }

    override suspend fun rollbackRuntime() = withContext(Dispatchers.IO) {
        val wasRunning = manager.snapshot().status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING
        if (wasRunning) {
            repository.deactivateLocalHost()
            manager.stop()
            LocalRuntimeForegroundService.runtimeStopped(appContext)
        }
        val rolled = manager.rollback()
        _state.value = map(rolled).copy(updateMessage = rolled.detail)
        if (wasRunning && rolled.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED) {
            start()
        }
    }

    override suspend fun refreshRemoteAccess() = withContext(Dispatchers.IO) {
        remoteAccess = runCatching { manager.remoteAccessStatus() }.getOrNull()
        _state.value = mapWithExtras(_state.value)
    }

    override suspend fun setRemoteAccess(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            runCatching {
                remoteAccess = manager.setRemoteAccess(enabled)
                _state.value = mapWithExtras(_state.value).copy(
                    updateMessage = if (enabled) "已尝试开启本机远程访问。" else "已关闭本机远程访问。",
                )
            }.onFailure { err ->
                _state.value = _state.value.copy(
                    updateMessage = err.message ?: "切换本机远程访问失败，请先在「首次配置 / 工作台」登录 OPL 账号。",
                )
            }
        }
    }

    override suspend fun createRemotePairing(): Pair<String, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val pairing = manager.createRemotePairing()
            pairing.link to pairing.fingerprint
        }.onFailure { err ->
            _state.value = _state.value.copy(
                updateMessage = err.message ?: "生成远程配对链接失败，请先开启本机远程访问。",
            )
        }.getOrNull()
    }

    override suspend fun loginGatewayAccount(email: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        val result = runCatching {
            remoteAccess = manager.loginGatewayAccount(email, password)
            _state.value = mapWithExtras(_state.value).copy(
                updateMessage = "本机节点已登录 OPL 账号，正在刷新模型与远程状态。",
            )
        }
        if (result.isSuccess) {
            refresh()
        } else {
            val err = result.exceptionOrNull()
            android.util.Log.w("OplLink", "loginGatewayAccount failed: ${err?.message ?: err?.javaClass?.simpleName}")
            _state.value = _state.value.copy(
                updateMessage = err?.message ?: "本机节点登录 OPL 账号失败。",
            )
        }
        result
    }

    private fun restoreLocalHost(snapshot: cn.onepersonlab.opl.link.runtime.LocalRuntimeSnapshot): LocalHostRuntimeSnapshot {
        val credentials = repository.localHostAccess()
        if (credentials == null) {
            repository.deactivateLocalHost()
            return map(snapshot).copy(detail = "Studio 正在运行，本机 Link 授权尚未完成。")
        }
        repository.activateLocalHost(credentials, snapshot.port
            ?: throw IllegalStateException("本机 OPL App 未报告回环端口。"))
        return map(snapshot).copy(detail = "Linux OPL App 已恢复为本机 Host，可在设备列表中选中。")
    }

    private fun registerLocalHost(snapshot: cn.onepersonlab.opl.link.runtime.LocalRuntimeSnapshot): LocalHostRuntimeSnapshot {
        return try {
            val previous = repository.localHostAccess()?.let {
                LocalStudioAuthorization(it.hostId, it.deviceId, it.name, it.token)
            }
            val authorization = manager.authorizeLocalHost(appContext.filesDir, previous)
            val port = snapshot.port ?: throw IllegalStateException("本机 OPL App 未报告回环端口。")
            repository.activateLocalHost(
                LocalHostCredentials(
                    hostId = authorization.hostId,
                    name = authorization.name,
                    token = authorization.token,
                    deviceId = authorization.deviceId,
                ),
                port,
            )
            map(snapshot).copy(detail = "Linux OPL App 已作为本机 Host 连接，可在设备列表中选中。")
        } catch (error: Exception) {
            runCatching { manager.stop() }
            repository.deactivateLocalHost()
            val available = manager.refresh().status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED
            map(manager.snapshot()).copy(
                status = LocalHostRuntimeStatus.FAILED,
                detail = "本机 OPL App 已启动，但 Link 授权未完成：${error.message ?: error::class.java.simpleName}",
                canStart = available,
            )
        }
    }

    private fun map(snapshot: cn.onepersonlab.opl.link.runtime.LocalRuntimeSnapshot): LocalHostRuntimeSnapshot =
        mapSnapshot(snapshot, _state.value)

    private fun mapSnapshot(
        snapshot: cn.onepersonlab.opl.link.runtime.LocalRuntimeSnapshot,
        previous: LocalHostRuntimeSnapshot?,
    ): LocalHostRuntimeSnapshot = LocalHostRuntimeSnapshot(
        status = when (snapshot.status) {
            cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.NOT_INSTALLED -> LocalHostRuntimeStatus.NOT_INSTALLED
            cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED -> LocalHostRuntimeStatus.VERIFIED
            cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING -> LocalHostRuntimeStatus.RUNNING
            cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.FAILED -> LocalHostRuntimeStatus.FAILED
        },
        detail = snapshot.detail,
        version = snapshot.version,
        canStart = snapshot.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED,
        previousVersion = snapshot.previousVersion,
        seccompAccelerated = snapshot.seccompAccelerated,
        remoteStatus = remoteAccess?.status,
        remoteEnabled = remoteAccess?.enabled == true,
        remoteReasonCode = remoteAccess?.reasonCode,
        remoteDeviceCount = remoteAccess?.deviceCount ?: 0,
        updateProgress = previous?.updateProgress,
        updateMessage = previous?.updateMessage,
        availableVersion = previous?.availableVersion,
    )

    private fun mapWithExtras(snapshot: LocalHostRuntimeSnapshot): LocalHostRuntimeSnapshot = snapshot.copy(
        remoteStatus = remoteAccess?.status,
        remoteEnabled = remoteAccess?.enabled == true,
        remoteReasonCode = remoteAccess?.reasonCode,
        remoteDeviceCount = remoteAccess?.deviceCount ?: 0,
    )
}
