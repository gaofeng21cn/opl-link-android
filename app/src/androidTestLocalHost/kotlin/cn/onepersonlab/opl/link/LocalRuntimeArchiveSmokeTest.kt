package cn.onepersonlab.opl.link

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.protocol.CanonicalDirectory
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.runtime.LocalRuntimeOwner
import cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus
import cn.onepersonlab.opl.link.transport.LinkRepository
import cn.onepersonlab.opl.link.transport.obj
import cn.onepersonlab.opl.link.transport.str
import cn.onepersonlab.opl.link.ui.OplLinkTheme
import cn.onepersonlab.opl.link.LocalRuntimeForegroundService
import cn.onepersonlab.opl.link.ui.LocalHostRuntimeStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class LocalRuntimeArchiveSmokeTest {
    @Test
    fun installsStartsHealthChecksAndStopsPushedRuntime() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val inputs = listOf("runtimeArchive", "runtimeManifest", "runtimeSignature").map { args.getString(it) }
        assumeTrue("Opt in with runtimeInstalled=true or supply all three signed runtime files",
            args.getString("runtimeInstalled") == "true" || inputs.any { it != null })
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = LocalRuntimeOwner.manager(context)
        if (inputs.any { it != null }) {
            require(inputs.all { it != null && File(it).isFile })
            val (archive, manifest, signature) = inputs.map { File(requireNotNull(it)) }
            val installed = manager.install(manifest.readBytes(), signature.readBytes(), archive)
            assertEquals(installed.detail, LocalRuntimeStatus.VERIFIED, installed.status)
        }

        var previousPasswordDigest: String? = null
        repeat(5) {
            val started = manager.start()
            try {
                assertEquals(started.detail, LocalRuntimeStatus.RUNNING, started.status)
                val password = File(context.filesDir, "local-host/data/.opl-studio/webui-password").readBytes()
                val digest = MessageDigest.getInstance("SHA-256").digest(password).joinToString("") { "%02x".format(it) }
                assertNotEquals("Each Studio instance must receive a fresh WebUI password", previousPasswordDigest, digest)
                previousPasswordDigest = digest
                val healthy = manager.health()
                assertEquals(healthy.detail, LocalRuntimeStatus.RUNNING, healthy.status)
            } finally {
                assertEquals(LocalRuntimeStatus.VERIFIED, manager.stop().status)
            }
            val open = runCatching {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", requireNotNull(started.port)), 1_000) }
            }.isSuccess
            assertFalse("Stopped Studio must release its listener", open)
            assertNoRuntimeProcesses(context)
        }

        val repository = LinkRepository(context, localHostEnabled = true)
        val adapter = LocalRuntimeManagerAdapter(context, repository)
        try {
            adapter.start()
            val state = adapter.state.value
            assertEquals(state.detail, LocalHostRuntimeStatus.RUNNING, state.status)
            verifyFirstRunWorkbench(manager)
            val host = repository.hosts().single { it.key == LinkRepository.LOCAL_HOST_KEY }
            val connection = repository.connect(host.key)
            try {
                val capabilities = connection.bootstrap()
                val codex = capabilities.harnesses.single { it.id == "codex" }
                assertTrue("A fresh local Studio should not expose Android package-private paths",
                    connection.cwd == null || !connection.cwd!!.startsWith("/data/user/"))

                val workbenchSession = manager.openWorkbenchSession()
                val firstRun = (URL("${workbenchSession.origin}/first-run")
                    .openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                    connectTimeout = 3_000
                    readTimeout = 10_000
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("accept", "text/html")
                    setRequestProperty("cookie", workbenchSession.cookie)
                }
                try {
                    val status = firstRun.responseCode
                    assertEquals("The authenticated Studio first-run route must serve directly", 200, status)
                    assertNull("The first-run route must not redirect", firstRun.getHeaderField("Location"))
                    assertTrue("The first-run route must return HTML",
                        firstRun.contentType?.startsWith("text/html", ignoreCase = true) == true)
                    val body = firstRun.inputStream.use { it.readBytes() }
                    assertTrue("The authenticated first-run entry must return a non-empty body", body.isNotEmpty())
                } finally {
                    firstRun.disconnect()
                }

                val before = if (codex.writable) {
                    CanonicalDirectory.decode(connection.invoke(LinkInvokeMethod.listThreads,
                        obj("harnessId" to str(codex.id), "limit" to num(100))))
                } else emptyList()
                if (args.getString("runtimeTurn") == "true") {
                    assertTrue("The Studio Codex first-run login is required for a live turn", codex.writable)
                    val turn = connection.invoke(LinkInvokeMethod.startTurn, obj(
                        "harnessId" to str(codex.id),
                        "prompt" to str("请仅回复 OK，用于本机启动验收。"),
                    ))
                    assertNotNull("Codex must return a turn receipt after sign-in", turn)
                    var after = emptyList<cn.onepersonlab.opl.link.protocol.CanonicalThread>()
                    repeat(30) {
                        after = CanonicalDirectory.decode(connection.invoke(LinkInvokeMethod.listThreads,
                            obj("harnessId" to str(codex.id), "limit" to num(100))))
                        if (after.size > before.size) return@repeat
                        Thread.sleep(1_000)
                    }
                    assertTrue("A new Codex thread must appear in the Host directory", after.size > before.size)
                }

                val runningPort = requireNotNull(manager.snapshot().port)
                LocalRuntimeForegroundService.stopActionPendingIntent(context).send()
                var stopped = false
                repeat(20) {
                    if (manager.snapshot().status == LocalRuntimeStatus.VERIFIED) {
                        stopped = true
                        return@repeat
                    }
                    Thread.sleep(500)
                }
                assertTrue("Notification Stop action must stop the signed Studio process", stopped)
                assertFalse("Notification Stop must release the random loopback port", canConnect(runningPort))
                assertNoRuntimeProcesses(context)
            } finally {
                connection.close()
            }
        } finally {
            adapter.stop()
        }
        repository.forget(LinkRepository.LOCAL_HOST_KEY)
        assertNull("Explicit removal must clear local Host credentials", repository.localHostAccess())
        assertFalse("Explicit removal must remove local Host from the device list",
            repository.hosts().any { it.key == LinkRepository.LOCAL_HOST_KEY })
    }

    private fun verifyFirstRunWorkbench(manager: cn.onepersonlab.opl.link.runtime.AndroidLocalRuntimeManager) {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val lastUrl = AtomicReference<String?>()
        val lastRenderState = AtomicReference<String?>()
        try {
            scenario.onActivity { activity ->
                activity.setContent {
                    OplLinkTheme { LocalStudioCodexSetup(manager) {} }
                }
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
            var rendered = false
            while (!rendered && System.nanoTime() < deadline) {
                val complete = CountDownLatch(1)
                scenario.onActivity { activity ->
                    val browser = findWebView(activity.window.decorView)
                    lastUrl.set(browser?.url)
                    if (browser == null) {
                        complete.countDown()
                    } else {
                        browser.evaluateJavascript(
                            "Boolean(location.pathname === '/first-run' && document.readyState === 'complete' && " +
                                "document.querySelector('#root')?.firstElementChild && " +
                                "performance.getEntriesByType('resource').some(entry => " +
                                "new URL(entry.name).origin === location.origin && new URL(entry.name).pathname.endsWith('/renderer.js'))).toString()",
                        ) { value ->
                            lastRenderState.set(value)
                            complete.countDown()
                        }
                    }
                }
                complete.await(5, TimeUnit.SECONDS)
                rendered = lastUrl.get()?.endsWith("/first-run") == true && lastRenderState.get() == "\"true\""
                if (!rendered) Thread.sleep(250)
            }
            assertTrue(
                "Authenticated Studio WebView did not render /first-run and its same-origin shell. " +
                    "url=${lastUrl.get()} renderState=${lastRenderState.get()}",
                rendered,
            )
        } finally {
            scenario.close()
        }
    }

    private fun findWebView(view: View): WebView? {
        if (view is WebView) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) findWebView(view.getChildAt(index))?.let { return it }
        }
        return null
    }
}

private fun canConnect(port: Int): Boolean = runCatching {
    Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 1_000) }
}.isSuccess

internal fun assertNoRuntimeProcesses(context: android.content.Context) {
    val uid = requireNotNull(ProcessBuilder("/system/bin/id", "-un").start().let { process ->
        val value = process.inputStream.bufferedReader().use { it.readText().trim() }
        if (process.waitFor() == 0) value else null
    })
    repeat(20) {
        val process = ProcessBuilder("/system/bin/ps", "-A").start()
        val lines = process.inputStream.bufferedReader().use { it.readLines() }
        assertEquals("Unable to inspect the app-owned process tree", 0, process.waitFor())
        val leftovers = lines.filter { line ->
            line.startsWith("$uid ") && RUNTIME_PROCESS_PATTERN.containsMatchIn(line)
        }
        if (leftovers.isEmpty()) return
        Thread.sleep(500)
    }
    val process = ProcessBuilder("/system/bin/ps", "-A").start()
    val leftovers = process.inputStream.bufferedReader().use { it.readLines() }
        .filter { it.startsWith("$uid ") && RUNTIME_PROCESS_PATTERN.containsMatchIn(it) }
    process.waitFor()
    assertTrue("Studio stop left app-owned PRoot/Node/Codex processes: $leftovers", leftovers.isEmpty())
}

private val RUNTIME_PROCESS_PATTERN = Regex("(?:proot|libproot|node|codex)(?:\\b|$)", RegexOption.IGNORE_CASE)

private fun num(value: Long) = cn.onepersonlab.opl.link.protocol.JsonValue.Number(java.math.BigDecimal.valueOf(value))
