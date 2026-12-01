package cn.onepersonlab.opl.link

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test

class LocalWorkspaceEntryTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun localWorkspaceIsAvailableWithoutPairedHost() {
        compose.onAllNodesWithText("连接电脑")[0].performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.onNodeWithText("本机节点 / Linux 运行时").assertIsDisplayed()
        compose.onNodeWithText("未安装").assertIsDisplayed()

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(
            "cn.onepersonlab.opl.link.runtime.WorkspaceActivity",
            null,
            false,
        )
        try {
            compose.onNodeWithText("本机工作区").assertIsDisplayed().performClick()
            val workspace = instrumentation.waitForMonitorWithTimeout(monitor, 5_000)
            assertNotNull("WorkspaceActivity should open without a paired remote host", workspace)
            workspace.finish()
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }
}
