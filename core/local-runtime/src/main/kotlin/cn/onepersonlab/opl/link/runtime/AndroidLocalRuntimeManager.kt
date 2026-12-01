package cn.onepersonlab.opl.link.runtime

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.SecureRandom
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

enum class LocalRuntimeStatus {
    NOT_INSTALLED,
    VERIFIED,
    RUNNING,
    FAILED,
}

data class LocalRuntimeSnapshot(
    val status: LocalRuntimeStatus,
    val detail: String,
    val version: String? = null,
    val port: Int? = null,
)

/** Android lifecycle owner for the optional signed Studio/PRoot runtime. */
class AndroidLocalRuntimeManager(context: Context) {
    private val applicationContext = context.applicationContext
    private val installStore = RuntimeInstallStore(File(applicationContext.filesDir, "local-runtime"))
    private var process: Process? = null
    private var port: Int? = null
    private var instanceGeneration = 0L
    private var current = LocalRuntimeSnapshot(LocalRuntimeStatus.NOT_INSTALLED, "尚未安装已验签的 Linux ARM64 运行时。")

    @Synchronized
    fun snapshot(): LocalRuntimeSnapshot = current

    @Synchronized
    fun instanceGeneration(): Long = instanceGeneration

    @Synchronized
    fun openWorkbenchSession(): StudioWebSession {
        val expectedPort = checkNotNull(port)
        check(process?.isAlive == true && current.status == LocalRuntimeStatus.RUNNING)
        val password = File(applicationContext.filesDir, "local-host/data/.opl-studio/webui-password")
            .readText(Charsets.US_ASCII).trim()
        return LocalStudioLinkAuthorization.loginWebSession(expectedPort, password, instanceGeneration)
    }

    @Synchronized
    fun isWorkbenchActive(session: StudioWebSession): Boolean = process?.isAlive == true &&
        current.status == LocalRuntimeStatus.RUNNING && session.origin == "http://127.0.0.1:$port" &&
        session.instanceGeneration == instanceGeneration

    @Synchronized
    fun install(manifest: ByteArray, signature: ByteArray, archive: File): LocalRuntimeSnapshot {
        require(process?.isAlive != true) { "停止本机节点后才能升级运行时" }
        return try {
            val installed = installStore.install(manifest, signature, archive)
            current = LocalRuntimeSnapshot(
                LocalRuntimeStatus.VERIFIED,
                "运行时已验签并安装到应用私有目录。",
                installed.verified.manifest.studioVersion,
            )
            current
        } catch (error: Throwable) {
            current = LocalRuntimeSnapshot(LocalRuntimeStatus.FAILED, "运行时安装失败：${error.message ?: error::class.java.simpleName}")
            current
        }
    }

    @Synchronized
    fun refresh(): LocalRuntimeSnapshot {
        val running = process
        if (running?.isAlive == true) {
            current = LocalRuntimeSnapshot(LocalRuntimeStatus.RUNNING, "本机 Studio 正在运行。", current.version, port)
            return current
        }
        process = null
        port = null
        current = try {
            val installed = installStore.active()
            if (installed == null) {
                LocalRuntimeSnapshot(LocalRuntimeStatus.NOT_INSTALLED, "尚未安装已验签的 Linux ARM64 运行时。")
            } else {
                LocalRuntimeSnapshot(LocalRuntimeStatus.VERIFIED, "运行时已验签，等待启动。", installed.verified.manifest.studioVersion)
            }
        } catch (error: Throwable) {
            LocalRuntimeSnapshot(LocalRuntimeStatus.FAILED, "运行时校验失败：${error.message ?: error::class.java.simpleName}")
        }
        return current
    }

    @Synchronized
    fun start(): LocalRuntimeSnapshot {
        if (process?.isAlive == true) return refresh()
        instanceGeneration++
        val installed = try {
            installStore.active()
        } catch (error: Throwable) {
            current = LocalRuntimeSnapshot(LocalRuntimeStatus.FAILED, "运行时校验失败：${error.message ?: error::class.java.simpleName}")
            return current
        } ?: run {
            current = LocalRuntimeSnapshot(LocalRuntimeStatus.NOT_INSTALLED, "尚未安装已验签的 Linux ARM64 运行时。")
            return current
        }
        val native = try {
            LocalNativeRuntimeFiles.ensure(applicationContext)
        } catch (error: Throwable) {
            current = LocalRuntimeSnapshot(LocalRuntimeStatus.FAILED, "无法准备本机 PRoot 依赖：${error.message ?: error::class.java.simpleName}", installed.verified.manifest.studioVersion)
            return current
        }
        val proot = File(native, "libproot.so")
        val loader = File(native, "libloader.so")
        if (!proot.isFile || !loader.isFile) {
            current = LocalRuntimeSnapshot(
                LocalRuntimeStatus.FAILED,
                "运行时已验签，但 localHost APK 未提供 PRoot 启动器（libproot.so/libloader.so）。",
                installed.verified.manifest.studioVersion,
            )
            return current
        }
        var startedProcess: Process? = null
        return try {
            val data = File(applicationContext.filesDir, "local-host/data").also { require(it.mkdirs() || it.isDirectory) }
            val projects = workspaceForStudio()
            val temporary = File(applicationContext.cacheDir, "local-host/tmp").also { require(it.mkdirs() || it.isDirectory) }
            prepareGuestMounts(installed.rootfs)
            rotateSecret(data, "webui-password")
            rotateSecret(data, "webui-session-secret")
            val command = listOf(
                proot.absolutePath,
                "--kill-on-exit",
                "-r", installed.rootfs.absolutePath,
                "-b", "${data.absolutePath}:/data",
                "-b", "${projects.absolutePath}:/projects",
                "-b", "/dev:/dev",
                "-b", "/proc:/proc",
                "-b", "${temporary.absolutePath}:/tmp",
                "-w", "/",
                "/usr/bin/dash", "-c", STUDIO_SUPERVISOR, "opl-supervisor",
                installed.verified.manifest.entrypoint,
            )
            val environment = mapOf(
                "PROOT_TMP_DIR" to temporary.absolutePath,
                "PROOT_LOADER" to loader.absolutePath,
                "LD_LIBRARY_PATH" to native.absolutePath,
                "HOME" to "/data",
                "TMPDIR" to "/tmp",
                "PATH" to "/usr/local/bin:/usr/bin:/bin",
                "OPL_HEADLESS_HOST" to "127.0.0.1",
                "OPL_HEADLESS_PORT" to "0",
                "OPL_LINK_ALLOW_LOOPBACK_HTTP" to "1",
                "OPL_LINK_HOST_NAME" to "OPL Link Android 本机",
                "OPL_WEBUI_PASSWORD_FILE" to "/data/.opl-studio/webui-password",
                "OPL_WEBUI_SESSION_SECRET_FILE" to "/data/.opl-studio/webui-session-secret",
                "SSL_CERT_FILE" to "/etc/ssl/certs/ca-certificates.crt",
            )
            val started = ProcessBuilder(command).apply {
                directory(applicationContext.filesDir)
                redirectErrorStream(true)
                environment().clear()
                environment().putAll(environment)
            }.start()
            startedProcess = started
            process = started
            val detectedPort = awaitReportedPort(started)
            port = detectedPort
            current = LocalRuntimeSnapshot(LocalRuntimeStatus.RUNNING, "本机 Studio 已在回环地址启动。", installed.verified.manifest.studioVersion, detectedPort)
            current
        } catch (error: Throwable) {
            startedProcess?.let { started ->
                stopProcess(started)
            }
            process = null
            port = null
            current = LocalRuntimeSnapshot(LocalRuntimeStatus.FAILED, "本机 Studio 启动失败：${error.message ?: error::class.java.simpleName}", installed.verified.manifest.studioVersion)
            current
        }
    }

    @Synchronized
    fun health(): LocalRuntimeSnapshot {
        val running = process
        val currentPort = port
        if (running?.isAlive != true || currentPort == null) return refresh()
        return try {
            val connection = (URL("http://127.0.0.1:$currentPort/healthz").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2_000
                readTimeout = 2_000
                instanceFollowRedirects = false
                requestMethod = "GET"
            }
            val code = connection.responseCode
            connection.disconnect()
            require(code in 200..299) { "Studio health check returned HTTP $code" }
            current = current.copy(detail = "本机 Studio 健康检查通过。")
            current
        } catch (error: Throwable) {
            current = current.copy(status = LocalRuntimeStatus.FAILED, detail = "本机 Studio 健康检查失败：${error.message ?: error::class.java.simpleName}")
            current
        }
    }

    @Synchronized
    fun stop(): LocalRuntimeSnapshot {
        val running = process
        if (running != null) instanceGeneration++
        running?.let(::stopProcess)
        process = null
        port = null
        return refresh()
    }

    @Synchronized
    fun uninstall(): LocalRuntimeSnapshot {
        stop()
        installStore.uninstall()
        return refresh()
    }

    private fun prepareGuestMounts(rootfs: File) {
        listOf("data", "projects", "dev", "proc", "tmp").forEach {
            val directory = File(rootfs, it)
            require(directory.mkdirs() || directory.isDirectory) { "Cannot create guest mount $it" }
        }
    }

    private fun workspaceForStudio(): File {
        val workspace = LocalWorkspace.root(applicationContext)
        val previous = File(applicationContext.filesDir, "local-host/projects")
        if (previous.exists()) {
            require(!Files.isSymbolicLink(previous.toPath()) && previous.isDirectory)
            val entries = requireNotNull(previous.list()) { "无法读取旧版工作区" }
            if (entries.isNotEmpty()) {
                // Rename the complete directory atomically to preserve old paths and avoid overwriting SAF files.
                var name = "从旧版本恢复的项目"
                var counter = 1
                while (Files.exists(File(workspace, name).toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    name = "从旧版本恢复的项目-${counter++}"
                }
                Files.move(previous.toPath(), File(workspace, name).toPath())
            }
        }
        return workspace
    }

    private fun rotateSecret(data: File, name: String) {
        val directory = File(data, ".opl-studio").also { require(it.mkdirs() || it.isDirectory) }
        require(!Files.isSymbolicLink(directory.toPath()))
        val temporary = File.createTempFile(".new-secret-", null, directory)
        try {
            val bytes = ByteArray(48).also(SecureRandom()::nextBytes)
            temporary.writeText(Base64.getEncoder().encodeToString(bytes) + "\n", Charsets.US_ASCII)
            android.system.Os.chmod(temporary.absolutePath, 384)
            android.system.Os.rename(temporary.absolutePath, File(directory, name).absolutePath)
        } finally {
            temporary.delete()
        }
    }

    private fun stopProcess(started: Process) {
        // EOF reaches the guest supervisor both on an explicit stop and when Android kills the owner.
        started.outputStream.close()
        if (!started.waitFor(12, TimeUnit.SECONDS)) {
            started.destroy()
            if (!started.waitFor(2, TimeUnit.SECONDS)) started.destroyForcibly()
        }
    }

    private fun awaitReportedPort(started: Process): Int {
        val reportedPort = AtomicInteger(0)
        val ready = CountDownLatch(1)
        val startupError = java.util.concurrent.atomic.AtomicReference<String>()
        Thread({
            try {
                started.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (reportedPort.get() == 0 && line.startsWith("{") && line.length <= 4096) {
                            val event = runCatching { JSONObject(line) }.getOrNull()
                            when (event?.optString("status")) {
                                "headless_server_listening" -> {
                                    val candidate = event.optInt("port")
                                    if (event.optString("address") == "127.0.0.1" && candidate in 1..65535) {
                                        reportedPort.set(candidate)
                                        ready.countDown()
                                    }
                                }
                                "headless_server_start_failed" -> startupError.set("Studio 初始化失败")
                            }
                        }
                    }
                }
            } finally {
                ready.countDown()
            }
        }, "opl-studio-output").apply {
            isDaemon = true
            start()
        }

        require(ready.await(30, TimeUnit.SECONDS)) { "Studio startup timed out before reporting a loopback port" }
        val port = reportedPort.get()
        require(port in 1..65535) {
            val exit = if (started.isAlive) "still running" else "exited with code ${started.exitValue()}"
            startupError.get() ?: "Studio did not report a loopback port before it $exit"
        }
        return port
    }

    private companion object {
        // The pipe belongs to this manager. EOF also releases the guest if the app process dies.
        // PRoot --kill-on-exit reaps descendants when this supervisor exits.
        val STUDIO_SUPERVISOR = """
            exec 3<&0
            /usr/bin/dash "$1" </dev/null 3<&- &
            studio_pid=$!
            (read -r stop <&3
             kill -TERM "${'$'}studio_pid" 2>/dev/null
             sleep 6
             kill -KILL "${'$'}studio_pid" 2>/dev/null) &
            wait "${'$'}studio_pid"
        """.trimIndent()
    }
}
