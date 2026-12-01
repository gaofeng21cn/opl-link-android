package cn.onepersonlab.opl.link

import android.os.Process
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.runtime.AndroidLocalRuntimeManager
import cn.onepersonlab.opl.link.runtime.LocalRuntimeStatus
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the signed runtime's local Framework and Codex startup without account credentials. */
@RunWith(AndroidJUnit4::class)
class LocalFrameworkCodexSmokeTest {
    @Test
    fun readsFastFrameworkStateAndInitializesOfficialCodexAppServer() {
        val arguments = InstrumentationRegistry.getArguments()
        val runtimeArguments = listOf("runtimeArchive", "runtimeManifest", "runtimeSignature")
            .map(arguments::getString)
        assumeTrue("Supply all three signed runtime files to run the packaged-runtime probe",
            runtimeArguments.any { it != null })
        require(runtimeArguments.all { it != null }) {
            "runtimeArchive, runtimeManifest, and runtimeSignature must be supplied together"
        }
        val (archivePath, manifestPath, signaturePath) = runtimeArguments.map(::requireNotNull)
        val archive = File(archivePath)
        val manifest = File(manifestPath)
        val signature = File(signaturePath)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val appUid = Process.myUid()
        val manager = AndroidLocalRuntimeManager(context)

        assertTrue("Runtime archive is missing", archive.isFile)
        assertTrue("Signed runtime manifest is missing", manifest.isFile)
        assertTrue("Runtime manifest signature is missing", signature.isFile)

        try {
            val manifestBytes = manifest.readBytes()
            val expectedCodexVersion = JSONObject(String(manifestBytes, Charsets.UTF_8)).getString("codexVersion")
            val installed = manager.install(manifestBytes, signature.readBytes(), archive)
            assertEquals(installed.detail, LocalRuntimeStatus.VERIFIED, installed.status)

            val started = manager.start()
            assertEquals(started.detail, LocalRuntimeStatus.RUNNING, started.status)
            assertNotNull("Studio did not report its loopback port", started.port)
            assertEquals(manager.health().detail, LocalRuntimeStatus.RUNNING, manager.health().status)

            val rootfs = File(context.filesDir, "local-runtime").listFiles()
                ?.firstOrNull { it.name.startsWith("runtime-0.1.19-") }
                ?.let { File(it, "rootfs") }
            assertNotNull("Installed signed runtime rootfs is missing", rootfs)
            val runtimeRoot = requireNotNull(rootfs)
            val native = File(context.applicationInfo.nativeLibraryDir)

            val framework = runNode(runtimeRoot, native, "opld-fast", """
                globalThis.probeStartedAt = Date.now();
                const { OpldClient } = await import('/app/plugins/core/opl-framework-bridge/src/opld-client.mjs');
                const fs = await import('node:fs');
                const client = new OpldClient({ env: process.env, requestTimeoutMs: 45000 });
                try {
                  const handshake = await client.connect();
                  const state = await client.call('app.state.get', { profile: 'fast' }, 45000);
                  const daemonSession = JSON.parse(fs.readFileSync('/data/opl/state/run/opld.session.json', 'utf8'));
                  const appState = state?.app_state;
                  if (!appState || typeof appState !== 'object') throw new Error('app.state.get returned no app_state');
                  console.log(JSON.stringify({
                    probe: 'opld-app-state-fast',
                    handshake: 'pass',
                    apiVersion: client.serverApiVersion,
                    daemonPid: daemonSession.pid,
                    stateKeys: Object.keys(state).sort(),
                    appStateKeys: Object.keys(appState).sort(),
                    elapsedMs: Date.now() - globalThis.probeStartedAt,
                  }));
                } finally {
                  await client.close();
                }
            """.trimIndent())
            assertEquals("Framework fast-state RPC failed: $framework", 0, framework.exitCode)
            assertTrue("Framework result omitted its RPC marker: ${framework.output}",
                framework.output.contains("\"probe\":\"opld-app-state-fast\""))
            Log.i(TAG, "framework uid=$appUid result=${framework.output.trim()}")

            val isolatedCodexHome = File(context.filesDir, "local-host/data/phase0-codex-home")
            isolatedCodexHome.deleteRecursively()
            assertTrue(isolatedCodexHome.mkdirs())
            android.system.Os.chmod(isolatedCodexHome.absolutePath, 448)

            val codexCli = runRuntimeCommand(
                runtimeRoot,
                native,
                "codex-version",
                "/opt/codex/bin/codex",
                "--version",
            )
            assertEquals("Codex CLI could not run from the signed runtime: ${codexCli.output}", 0, codexCli.exitCode)
            assertTrue("Codex CLI version differs from the signed runtime manifest: ${codexCli.output}",
                codexCli.output.trim().endsWith(" $expectedCodexVersion"))

            val codex = runAppServer(runtimeRoot, native, "/data/phase0-codex-home")
            assertTrue("Codex app-server initialization failed: ${codex.initialize}",
                codex.initialize.has("result") && !codex.initialize.has("error"))
            assertTrue("Codex server omitted serverInfo: ${codex.initialize}",
                codex.initialize.getJSONObject("result").has("serverInfo"))
            assertNotNull("Codex account/read did not return an account state", codex.accountRead)
            val accountRead = requireNotNull(codex.accountRead)
            assertEquals("Codex app-server returned an unexpected account/read response ID", 2,
                accountRead.optInt("responseId", -1))
            assertTrue("Codex account/read did not return a result: $accountRead",
                accountRead.optBoolean("hasResult"))
            assertTrue("Fresh Codex home should request OpenAI auth without an account: $accountRead",
                accountRead.optBoolean("requiresOpenaiAuth")
                    && !accountRead.optBoolean("accountPresent")
                    && !accountRead.optBoolean("hasError"))
            assertEquals("Codex app-server child exited unexpectedly", 0, codex.exitCode)
            assertEquals("Probe process changed Android application UID", appUid, framework.uid)
            assertEquals("Codex app-server probe changed Android application UID", appUid, codex.uid)
            Log.i(TAG, "codex uid=$appUid cli=${codexCli.output.trim()} manifestVersion=$expectedCodexVersion appServerVersion=${codex.serverReportedVersion} initialize=pass accountRead=pass requiresOpenaiAuth=true childExit=${codex.exitCode}")
        } finally {
            val stopped = manager.stop()
            assertTrue("Studio should stop cleanly: ${stopped.detail}", stopped.status != LocalRuntimeStatus.RUNNING)
        }
    }

    private data class CommandResult(val exitCode: Int, val output: String, val uid: Int)

    internal data class AppServerResult(
        val initialize: JSONObject,
        val accountRead: JSONObject?,
        val serverReportedVersion: String?,
        val exitCode: Int,
        val uid: Int,
    )

    private companion object {
        const val TAG = "LocalRuntimePhase0"
    }

    private fun runNode(rootfs: File, native: File, label: String, script: String): CommandResult =
        runRuntimeCommand(rootfs, native, label, "/usr/local/bin/node", "--input-type=module", "-e", script)

    private fun runRuntimeCommand(
        rootfs: File,
        native: File,
        label: String,
        vararg guestArguments: String,
    ): CommandResult {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val temporary = File(context.cacheDir, "local-host/tmp").also { assertTrue(it.mkdirs() || it.isDirectory) }
        val data = File(context.filesDir, "local-host/data")
        val projects = File(context.filesDir, "local-host/projects").also { assertTrue(it.mkdirs() || it.isDirectory) }
        val command = mutableListOf(
            File(native, "libproot.so").absolutePath,
            "--kill-on-exit",
            "-r", rootfs.absolutePath,
            "-b", "${data.absolutePath}:/data",
            "-b", "${projects.absolutePath}:/projects",
            "-b", "/dev:/dev",
            "-b", "/proc:/proc",
            "-b", "${temporary.absolutePath}:/tmp",
            "-w", "/",
        )
        command.addAll(guestArguments)
        val process = ProcessBuilder(command).apply {
            directory(context.filesDir)
            redirectErrorStream(true)
            environment().clear()
            environment().putAll(
                mapOf(
                    "PROOT_TMP_DIR" to temporary.absolutePath,
                    "PROOT_LOADER" to File(native, "libloader.so").absolutePath,
                    "LD_LIBRARY_PATH" to native.absolutePath,
                    "HOME" to "/data",
                    "TMPDIR" to "/tmp",
                    "PATH" to "/opt/opl-framework/bin:/opt/codex/bin:/usr/local/bin:/usr/bin:/bin",
                    "OPL_DATA_DIR" to "/data",
                    "OPL_APP_OPL_BIN" to "/opt/opl-framework/bin/opl",
                    "OPL_CODEX_BIN" to "/opt/codex/bin/codex",
                    "NODE_ENV" to "production",
                ),
            )
        }.start()
        val reader = FutureTask { process.inputStream.bufferedReader().use { it.readText() } }
        Thread(reader, "phase0-$label-output").start()
        val output = try {
            reader.get(90, TimeUnit.SECONDS)
        } catch (error: Throwable) {
            process.destroyForcibly()
            throw AssertionError("$label process did not finish its response", error)
        }
        assertTrue("$label process timed out", process.waitFor(5, TimeUnit.SECONDS))
        return CommandResult(process.exitValue(), output, Process.myUid())
    }

    internal fun runAppServer(rootfs: File, native: File, codexHome: String): AppServerResult {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val temporary = File(context.cacheDir, "local-host/tmp")
        val data = File(context.filesDir, "local-host/data")
        val projects = File(context.filesDir, "local-host/projects")
        val command = listOf(
            File(native, "libproot.so").absolutePath,
            "--kill-on-exit",
            "-r", rootfs.absolutePath,
            "-b", "${data.absolutePath}:/data",
            "-b", "${projects.absolutePath}:/projects",
            "-b", "/dev:/dev",
            "-b", "/proc:/proc",
            "-b", "${temporary.absolutePath}:/tmp",
            "-w", "/",
            "/usr/local/bin/node", "--input-type=module", "-e",
            """
                globalThis.probeStartedAt = Date.now();
                import { spawn } from 'node:child_process';
                const server = spawn('/opt/codex/bin/codex', ['app-server'], {
                  cwd: '/projects',
                  env: { ...process.env, HOME: '/data', CODEX_HOME: '$codexHome' },
                  stdio: ['pipe', 'pipe', 'pipe'],
                });
                let stderr = '';
                server.stderr.setEncoding('utf8').on('data', chunk => { stderr += chunk; });
                let buffered = '';
                const waitForResponse = id => new Promise((resolve, reject) => {
                  const timer = setTimeout(() => reject(new Error('Codex app-server response timed out')), 45000);
                  const onData = chunk => {
                    buffered += chunk;
                    for (;;) {
                      const newline = buffered.indexOf('\n');
                      if (newline < 0) break;
                      const line = buffered.slice(0, newline); buffered = buffered.slice(newline + 1);
                      let message;
                      try { message = JSON.parse(line); } catch { continue; }
                      if (message.id === id) {
                        clearTimeout(timer); server.stdout.off('data', onData); resolve(message); return;
                      }
                    }
                  };
                  server.stdout.setEncoding('utf8').on('data', onData);
                });
                const send = message => server.stdin.write(JSON.stringify(message) + '\n');
                const initialized = waitForResponse(1);
                send({ jsonrpc: '2.0', id: 1, method: 'initialize', params: {
                  clientInfo: { name: 'opl-link-android-phase0', title: 'OPL Link Android Phase 0', version: '0.2.0' }
                }});
                const initializationResponse = await initialized;
                send({ jsonrpc: '2.0', method: 'initialized' });
                const account = waitForResponse(2);
                send({ jsonrpc: '2.0', id: 2, method: 'account/read', params: { refreshToken: false } });
                const accountResponse = await account;
                server.stdin.end();
                const exitCode = await new Promise(resolve => server.once('exit', resolve));
                console.log(JSON.stringify({
                  probe: 'codex-app-server-initialize',
                  serverVersion: initializationResponse.result?.serverInfo?.version ?? null,
                  serverName: initializationResponse.result?.serverInfo?.name ?? null,
                  initializeError: initializationResponse.error ?? null,
                  accountRead: {
                    responseId: accountResponse.id ?? null,
                    hasResult: accountResponse.result != null,
                    accountPresent: accountResponse.result?.account != null,
                    requiresOpenaiAuth: accountResponse.result?.requiresOpenaiAuth ?? false,
                    hasError: Boolean(accountResponse.error),
                  },
                  stderrTail: stderr.slice(-2000),
                  exitCode,
                }));
                if (initializationResponse.error || !initializationResponse.result?.serverInfo || exitCode !== 0) process.exitCode = 1;
            """.trimIndent(),
        )
        val process = ProcessBuilder(command).apply {
            directory(context.filesDir)
            redirectErrorStream(true)
            environment().clear()
            environment().putAll(
                mapOf(
                    "PROOT_TMP_DIR" to temporary.absolutePath,
                    "PROOT_LOADER" to File(native, "libloader.so").absolutePath,
                    "LD_LIBRARY_PATH" to native.absolutePath,
                    "HOME" to "/data",
                    "CODEX_HOME" to codexHome,
                    "TMPDIR" to "/tmp",
                    "PATH" to "/opt/opl-framework/bin:/opt/codex/bin:/usr/local/bin:/usr/bin:/bin",
                    "OPL_DATA_DIR" to "/data",
                    "OPL_APP_OPL_BIN" to "/opt/opl-framework/bin/opl",
                    "OPL_CODEX_BIN" to "/opt/codex/bin/codex",
                    "NODE_ENV" to "production",
                ),
            )
        }.start()
        val reader = BufferedReader(InputStreamReader(process.inputStream))
        val line = FutureTask { reader.readLine() }
        Thread(line, "phase0-codex-app-server-output").start()
        assertTrue("Codex initialization output timed out", runCatching { line.get(90, TimeUnit.SECONDS) }.isSuccess)
        val output = try {
            requireNotNull(line.get()) { "Codex app-server returned no initialization result" }
        } catch (error: Throwable) {
            process.destroyForcibly()
            throw AssertionError("Codex app-server initialization did not finish", error)
        }
        assertTrue("Codex probe did not emit JSON: $output", output.startsWith("{"))
        val parsed = JSONObject(output)
        val waitTask = FutureTask { process.waitFor(30, TimeUnit.SECONDS) }
        Thread(waitTask, "phase0-codex-app-server-wait").start()
        assertTrue("Codex app-server did not exit after stdin closed", waitTask.get(35, TimeUnit.SECONDS))
        assertFalse(process.isAlive)
        val initialization = JSONObject()
        if (!parsed.isNull("initializeError")) initialization.put("error", parsed.get("initializeError"))
        else initialization.put("result", JSONObject().put("serverInfo", JSONObject()
            .put("name", parsed.optString("serverName"))
            .put("version", parsed.optString("serverVersion"))))
        return AppServerResult(
            initialization,
            parsed.optJSONObject("accountRead"),
            parsed.optString("serverVersion").takeUnless { it.isBlank() || it == "null" },
            parsed.optInt("exitCode", process.exitValue()),
            Process.myUid(),
        )
    }
}
