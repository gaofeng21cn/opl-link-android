package cn.onepersonlab.opl.link

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.runtime.LocalRuntimeOwner
import cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Verifies an installed local Studio runtime across an explicit 15-minute forced-Doze interval. */
@RunWith(AndroidJUnit4::class)
class LocalRuntimeDozeSmokeTest {
    @Test
    fun restoresStudioAndCodexAfterFifteenMinutesOfDoze() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue("Opt in with runtimeInstalled=true after installing a signed runtime",
            arguments.getString("runtimeInstalled") == "true")

        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val uiAutomation = instrumentation.uiAutomation
        val manager = LocalRuntimeOwner.manager(context)
        val repository = LinkRepository(context, localHostEnabled = true)
        val adapter = LocalRuntimeManagerAdapter(context, repository)
        try {
            val installed = manager.refresh()
            assertTrue(installed.detail,
                installed.status == LocalRuntimeStatus.VERIFIED || installed.status == LocalRuntimeStatus.RUNNING)
            adapter.start()
            assertEquals(adapter.state.value.detail, LocalHostRuntimeStatus.RUNNING, adapter.state.value.status)
            val started = manager.health()
            assertEquals(started.detail, LocalRuntimeStatus.RUNNING, started.status)

            val initialHost = repository.hosts().single { it.key == LinkRepository.LOCAL_HOST_KEY }
            repository.connect(initialHost.key).use { connection ->
                val bootstrap = connection.bootstrap()
                assertTrue("/api/link/bootstrap omitted Codex", bootstrap.harnesses.any { it.id == "codex" })
            }

                val targetHosts = (context.applicationContext as LinkApplication).repository.hosts()
                Log.i(TAG, "preForeground hosts=${targetHosts.map { host ->
                    "prefix=${host.key.take(5)} length=${host.key.length} source=${if (host.key == LinkRepository.LOCAL_HOST_KEY) "localHostAccess" else "remoteVault"}"
                }}")

            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForForeground(uiAutomation)
            shell(uiAutomation, "input keyevent KEYCODE_HOME")
            waitForBackground(uiAutomation)

            shell(uiAutomation, "dumpsys deviceidle force-idle")
            val idleState = shell(uiAutomation, "dumpsys deviceidle get deep").trim()
            assertTrue("AVD did not enter deep idle: $idleState", idleState.contains("IDLE", ignoreCase = true))
            val dozeStartedAt = SystemClock.elapsedRealtime()
            Log.i(TAG, "doze-started uid=${android.os.Process.myUid()} deepState=$idleState")
            SystemClock.sleep(DOZE_DURATION_MS)
            val dozeDuration = SystemClock.elapsedRealtime() - dozeStartedAt
            assertTrue("Forced-Doze interval was shorter than 15 minutes", dozeDuration >= DOZE_DURATION_MS)

            shell(uiAutomation, "dumpsys deviceidle unforce")
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForForeground(uiAutomation)

            val recovered = manager.health()
            assertEquals(recovered.detail, LocalRuntimeStatus.RUNNING, recovered.status)
            val host = repository.hosts().single { it.key == LinkRepository.LOCAL_HOST_KEY }
            repository.connect(host.key).use { connection ->
                val bootstrap = connection.bootstrap()
                val codex = bootstrap.harnesses.single { it.id == "codex" }
                assertEquals("codex", codex.id)
            }

            val runtimeDirectory = File(context.filesDir, "local-runtime")
            val activeDirectoryName = File(runtimeDirectory, "active").readText(Charsets.US_ASCII).trim()
            val rootfs = File(File(runtimeDirectory, activeDirectoryName), "rootfs")
            assertTrue("Signed Studio runtime rootfs is missing after Doze", rootfs.isDirectory)
            val codexHome = File(context.filesDir, "local-host/data/phase0-doze-codex-home")
            codexHome.deleteRecursively()
            assertTrue(codexHome.mkdirs())
            android.system.Os.chmod(codexHome.absolutePath, 448)
            val appServer = LocalFrameworkCodexSmokeTest().runAppServer(
                rootfs,
                File(context.applicationInfo.nativeLibraryDir),
                "/data/phase0-doze-codex-home",
            )
            val account = requireNotNull(appServer.accountRead)
            assertTrue("Codex app-server failed to initialize after Doze: ${appServer.initialize}",
                appServer.initialize.has("result") && !appServer.initialize.has("error"))
            assertTrue("Codex account/read did not return a result after Doze: $account",
                account.optBoolean("hasResult") && account.optInt("responseId", -1) == 2)
            assertTrue("A no-credential Codex home must request OpenAI authentication: $account",
                account.optBoolean("requiresOpenaiAuth") && !account.optBoolean("accountPresent")
                    && !account.optBoolean("hasError"))
            assertEquals("Codex app-server child did not exit cleanly after Doze", 0, appServer.exitCode)
            Log.i(TAG, "doze-recovered uid=${android.os.Process.myUid()} durationMs=$dozeDuration health=pass bootstrap=pass accountRead=pass")
            Unit
        } finally {
            runCatching { shell(uiAutomation, "dumpsys deviceidle unforce") }
            adapter.stop()
            repository.forget(LinkRepository.LOCAL_HOST_KEY)
            assertNoRuntimeProcesses(context)
        }
    }

    private fun waitForForeground(uiAutomation: android.app.UiAutomation) {
        waitForActivity(uiAutomation, shouldBeForeground = true)
    }

    private fun waitForBackground(uiAutomation: android.app.UiAutomation) {
        waitForActivity(uiAutomation, shouldBeForeground = false)
    }

    private fun waitForActivity(uiAutomation: android.app.UiAutomation, shouldBeForeground: Boolean) {
        val deadline = SystemClock.elapsedRealtime() + ACTIVITY_TIMEOUT_MS
        var resumed = ""
        while (SystemClock.elapsedRealtime() < deadline) {
            resumed = shell(uiAutomation, "dumpsys activity activities")
                .lineSequence()
                .firstOrNull { "mResumedActivity" in it || "topResumedActivity" in it }
                .orEmpty()
            if (resumed.contains(PACKAGE_NAME) == shouldBeForeground) return
            SystemClock.sleep(500)
        }
        throw AssertionError("Target app did not reach the requested foreground state: $resumed")
    }

    private fun shell(uiAutomation: android.app.UiAutomation, command: String): String {
        val descriptor = uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { it.readText() }
    }

    private companion object {
        const val TAG = "LocalRuntimeDoze"
        const val PACKAGE_NAME = "cn.onepersonlab.opl.link"
        const val DOZE_DURATION_MS = 15 * 60 * 1000L
        const val ACTIVITY_TIMEOUT_MS = 20_000L
    }
}
