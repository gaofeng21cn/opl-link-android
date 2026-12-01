package cn.onepersonlab.opl.link

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.runtime.LocalRuntimeOwner
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalRuntimeForegroundServiceTest {
    @Test
    fun notificationStopActionStopsForegroundServiceAndReadsRuntimeState() {
        ActivityScenario.launch(MainActivity::class.java).use {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val manager = LocalRuntimeOwner.manager(context)
            manager.stop()
            waitUntil { !serviceIsForeground(context) }

            try {
                LocalRuntimeForegroundService.start(context)
                waitUntil { serviceIsForeground(context) }

                val notification = context.getSystemService(NotificationManager::class.java)
                    .activeNotifications
                    .firstOrNull { it.id == NOTIFICATION_ID }
                assertNotNull("The foreground notification should expose its stop action", notification)
                val stop = notification!!.notification.actions.singleOrNull { it.title == "停止" }
                assertNotNull("The foreground notification should contain one explicit stop action", stop)

                stop!!.actionIntent.send()
                waitUntil { !serviceIsForeground(context) }
                assertTrue(
                    "Notification stop should not restart an uninstalled runtime",
                    manager.refresh().status != cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus.RUNNING,
                )
            } finally {
                LocalRuntimeForegroundService.runtimeStopped(context)
            }
        }
    }

    private fun serviceIsForeground(context: Context): Boolean =
        context.getSystemService(ActivityManager::class.java)
            .getRunningServices(Int.MAX_VALUE)
            .any { it.service.className == LocalRuntimeForegroundService::class.java.name && it.foreground }

    private fun waitUntil(predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        assertTrue("Timed out waiting for local runtime service state", predicate())
    }

    private companion object {
        const val NOTIFICATION_ID = 4102
        const val TIMEOUT_MS = 5_000L
        const val POLL_INTERVAL_MS = 50L
    }
}
