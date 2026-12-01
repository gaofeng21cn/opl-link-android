package cn.onepersonlab.opl.link

import android.content.Context
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.transport.LocalHostCredentials
import cn.onepersonlab.opl.link.runtime.AndroidLocalRuntimeManager
import cn.onepersonlab.opl.link.runtime.LocalRuntimeOwner
import cn.onepersonlab.opl.link.runtime.LocalStudioAuthorization
import cn.onepersonlab.opl.link.runtime.authorizeLocalHost
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeManager
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeSnapshot
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Bridges the localHost-only runtime module into the common UI without leaking it into base. */
class LocalRuntimeManagerAdapter(context: Context, private val repository: LinkRepository) : LocalHostRuntimeManager {
    private val appContext = context.applicationContext
    private val manager = LocalRuntimeOwner.manager(appContext)
    private val _state = MutableStateFlow(map(manager.snapshot()))

    override val state: StateFlow<LocalHostRuntimeSnapshot> = _state.asStateFlow()

    @androidx.compose.runtime.Composable
    override fun Workbench(onClose: () -> Unit, onboarding: Boolean) {
        if (onboarding) LocalStudioCodexSetup(manager, onClose)
        else LocalStudioWorkbench(manager, onClose)
    }

    override suspend fun refresh() = withContext(Dispatchers.IO) {
        val snapshot = manager.refresh()
        _state.value = if (snapshot.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING) {
            restoreLocalHost(snapshot)
        } else {
            repository.deactivateLocalHost()
            map(snapshot)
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
            } else {
                LocalRuntimeForegroundService.runtimeStartFailed(appContext)
            }
            _state.value = restored
            return@withContext
        }

        LocalRuntimeForegroundService.start(appContext)
        val snapshot = manager.start()
        _state.value = if (snapshot.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING) {
            registerLocalHost(snapshot).also { registered ->
                if (registered.status == LocalHostRuntimeStatus.RUNNING) {
                    LocalRuntimeForegroundService.runtimeStarted(appContext)
                } else {
                    LocalRuntimeForegroundService.runtimeStartFailed(appContext)
                }
            }
        } else {
            repository.deactivateLocalHost()
            LocalRuntimeForegroundService.runtimeStartFailed(appContext)
            map(snapshot)
        }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) {
        try {
            _state.value = map(manager.stop())
        } finally {
            repository.deactivateLocalHost()
            LocalRuntimeForegroundService.runtimeStopped(appContext)
        }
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

    private fun map(snapshot: cn.onepersonlab.opl.link.runtime.LocalRuntimeSnapshot) =
        LocalHostRuntimeSnapshot(
            status = when (snapshot.status) {
                cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.NOT_INSTALLED -> LocalHostRuntimeStatus.NOT_INSTALLED
                cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED -> LocalHostRuntimeStatus.VERIFIED
                cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING -> LocalHostRuntimeStatus.RUNNING
                cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.FAILED -> LocalHostRuntimeStatus.FAILED
            },
            detail = snapshot.detail,
            version = snapshot.version,
            canStart = snapshot.status == cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.VERIFIED,
        )
}
