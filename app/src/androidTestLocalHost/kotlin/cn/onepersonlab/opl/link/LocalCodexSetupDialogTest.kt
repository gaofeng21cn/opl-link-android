package cn.onepersonlab.opl.link

import android.util.Base64
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.transport.LocalHostCredentials
import cn.onepersonlab.opl.link.ui.AppRoot
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeManager
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeSnapshot
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeStatus
import cn.onepersonlab.opl.link.ui.CompanionModel
import cn.onepersonlab.opl.link.ui.OplLinkTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalCodexSetupDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun compactLocalHostCardOpensFirstRunAndClosesWhenRuntimeStops() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val repository = repositoryWithLocalHost(appContext)
        val model = CompanionModel(repository)
        val manager = FakeLocalRuntimeManager()

        try {
            compose.setContent {
                OplLinkTheme {
                    AppRoot(
                        repository = repository,
                        model = model,
                        initialLink = null,
                        onPairLinkConsumed = {},
                        localRuntimeManager = manager,
                    )
                }
            }

            compose.onNodeWithText("配置 Codex").assertIsDisplayed().performClick()
            compose.onNodeWithText("本地首次配置工作台").assertIsDisplayed()

            compose.onNodeWithText("停止本机节点").assertIsDisplayed().performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("本地首次配置工作台").fetchSemanticsNodes().isEmpty()
            }
            assertTrue(manager.state.value.status == LocalHostRuntimeStatus.VERIFIED)
        } finally {
            runCatching { repository.forget(LinkRepository.LOCAL_HOST_KEY) }
            assertTrue(repository.localHostAccess() == null)
        }
    }

    @Test
    fun emptyStateConnectButtonOpensConnectionSheet() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        val repository = LinkRepository(appContext, localHostEnabled = true)
        runCatching { repository.forget(LinkRepository.LOCAL_HOST_KEY) }
        val model = CompanionModel(repository)
        val manager = FakeLocalRuntimeManager()

        try {
            compose.setContent {
                OplLinkTheme {
                    AppRoot(
                        repository = repository,
                        model = model,
                        initialLink = null,
                        onPairLinkConsumed = {},
                        localRuntimeManager = manager,
                    )
                }
            }

            compose.waitUntil(5_000) { model.pairedHostsLoaded && model.pairedHosts.isEmpty() }
            compose.onNodeWithText("配置 Codex").assertIsDisplayed()
            compose.onNodeWithText("连接电脑").assertIsDisplayed().performClick()
            compose.onNodeWithText("使用二维码或配对链接").assertIsDisplayed()
        } finally {
            runCatching { repository.forget(LinkRepository.LOCAL_HOST_KEY) }
        }
    }

    private fun repositoryWithLocalHost(context: android.content.Context): LinkRepository {
        val repository = LinkRepository(context, localHostEnabled = true)
        val token = Base64.encodeToString(
            ByteArray(32) { it.toByte() },
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        repository.activateLocalHost(
            LocalHostCredentials(
                hostId = "local-codex-setup-test",
                name = "本机测试 Host",
                token = token,
                deviceId = "9d6d3393-8a16-4c9b-a4f3-a7557b50d8c2",
            ),
            port = 43177,
        )
        return repository
    }

    private class FakeLocalRuntimeManager : LocalHostRuntimeManager {
        private val mutableState = MutableStateFlow(
            LocalHostRuntimeSnapshot(LocalHostRuntimeStatus.RUNNING, "本机节点已启动。", version = "test"),
        )
        override val state: StateFlow<LocalHostRuntimeSnapshot> = mutableState.asStateFlow()

        @Composable
        override fun Workbench(onClose: () -> Unit, onboarding: Boolean) {
            Text(if (onboarding) "本地首次配置工作台" else "本地完整工作台")
            TextButton(onClick = onClose) { Text("关闭工作台") }
        }

        override suspend fun refresh() = Unit

        override suspend fun start() {
            mutableState.value = LocalHostRuntimeSnapshot(LocalHostRuntimeStatus.RUNNING, "本机节点已启动。")
        }

        override suspend fun stop() {
            mutableState.value = LocalHostRuntimeSnapshot(LocalHostRuntimeStatus.VERIFIED, "运行时已停止。", version = "test")
        }
    }
}
