package cn.onepersonlab.opl.link.ui

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Lifecycle boundary for the optional local Linux/ARM64 node. */
interface LocalHostRuntimeManager {
    val state: StateFlow<LocalHostRuntimeSnapshot>

    suspend fun refresh()

    suspend fun start()

    suspend fun stop()

    suspend fun checkRuntimeUpdate() {}

    suspend fun installOnlineRuntime() {}

    suspend fun rollbackRuntime() {}

    suspend fun refreshRemoteAccess() {}

    suspend fun setRemoteAccess(enabled: Boolean) {}

    suspend fun createRemotePairing(): Pair<String, String>? = null

    suspend fun loginGatewayAccount(email: String, password: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("本机运行时未就绪"))

    @Composable
    fun Workbench(onClose: () -> Unit, onboarding: Boolean)
}

enum class LocalHostRuntimeStatus(val label: String) {
    NOT_INSTALLED("未安装"),
    VERIFIED("已验证"),
    RUNNING("运行中"),
    FAILED("失败"),
}

data class LocalHostRuntimeSnapshot(
    val status: LocalHostRuntimeStatus,
    val detail: String,
    val version: String? = null,
    val canStart: Boolean = false,
    val previousVersion: String? = null,
    val seccompAccelerated: Boolean? = null,
    val remoteStatus: String? = null,
    val remoteEnabled: Boolean = false,
    val remoteReasonCode: String? = null,
    val remoteDeviceCount: Int = 0,
    val updateProgress: Float? = null,
    val updateMessage: String? = null,
    val availableVersion: String? = null,
)

/** Fail-closed adapter if a localHost runtime binding cannot be loaded. */
class UnavailableLocalHostRuntimeManager : LocalHostRuntimeManager {
    private val _state = MutableStateFlow(
        LocalHostRuntimeSnapshot(
            status = LocalHostRuntimeStatus.NOT_INSTALLED,
            detail = "尚未接入已验签 Linux ARM64 运行时的安装与生命周期管理器。",
        ),
    )

    override val state: StateFlow<LocalHostRuntimeSnapshot> = _state.asStateFlow()

    @Composable
    override fun Workbench(onClose: () -> Unit, onboarding: Boolean) {
        androidx.compose.runtime.LaunchedEffect(Unit) { onClose() }
    }

    override suspend fun refresh() {
        // There is no runtime admission source yet. Keep the truthful state.
    }

    override suspend fun start() {
        _state.value = LocalHostRuntimeSnapshot(
            status = LocalHostRuntimeStatus.FAILED,
            detail = "运行时管理器尚未接入，本机节点未启动。",
        )
    }

    override suspend fun stop() {
        _state.value = LocalHostRuntimeSnapshot(
            status = LocalHostRuntimeStatus.NOT_INSTALLED,
            detail = "尚未接入已验签 Linux ARM64 运行时的安装与生命周期管理器。",
        )
    }
}
