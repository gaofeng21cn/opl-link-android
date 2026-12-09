package cn.onepersonlab.opl.link

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidSurfaceSmokeTest {
    @Test
    fun launchesAndAdaptsToBothWindowOrientations() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
                assertEquals("cn.onepersonlab.opl.link", activity.packageName)
                assertNotNull(activity.window.decorView.rootView)
            }

            val instrumentation = InstrumentationRegistry.getInstrumentation()
            scenario.onActivity { activity ->
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            waitForOrientation(scenario, Configuration.ORIENTATION_LANDSCAPE)
            assertEquals(
                Configuration.ORIENTATION_LANDSCAPE,
                scenario.onActivityResult { it.resources.configuration.orientation },
            )

            scenario.onActivity { activity ->
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            waitForOrientation(scenario, Configuration.ORIENTATION_PORTRAIT)
            scenario.onActivity { activity ->
                assertNotNull(activity.window.decorView.rootView)
            }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
            instrumentation.waitForIdleSync()
        }
    }

    @Test
    fun recreationKeepsTheLauncherActivityResumed() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.recreate()
            scenario.onActivity { activity ->
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
                val metrics = activity.resources.displayMetrics
                assert(metrics.widthPixels > 0)
                assert(metrics.heightPixels > 0)
                assertNotNull(activity.window.decorView.rootView)
            }
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }

    private fun <T> ActivityScenario<MainActivity>.onActivityResult(result: (MainActivity) -> T): T {
        var value: T? = null
        onActivity { activity -> value = result(activity) }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    private fun waitForOrientation(scenario: ActivityScenario<MainActivity>, expected: Int) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            val current = scenario.onActivityResult { it.resources.configuration.orientation }
            if (current == expected) return
            SystemClock.sleep(50)
        }
        val actual = scenario.onActivityResult { it.resources.configuration.orientation }
        assertEquals(expected, actual)
    }
}

@RunWith(AndroidJUnit4::class)
class ConnectionSheetTest {
    @org.junit.Rule
    @JvmField
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun connectionSheetExposesAccountAndPairingEntry() {
        compose.onNodeWithText("OPL Link").assertIsDisplayed()
        compose.onNodeWithText("OPL Cloud 账号与设备").assertIsDisplayed()
        compose.onNodeWithText("登录").assertIsDisplayed()
        compose.onNodeWithText("使用二维码或配对链接连接其他设备").performClick()
        compose.onNodeWithText("粘贴配对链接").assertIsDisplayed()
        compose.onNodeWithText("查看设备指纹").assertIsDisplayed()
    }

}
