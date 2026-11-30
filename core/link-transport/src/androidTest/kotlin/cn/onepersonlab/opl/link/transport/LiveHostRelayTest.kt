package cn.onepersonlab.opl.link.transport

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.protocol.NoiseIkChannel
import cn.onepersonlab.opl.link.protocol.RemoteWire
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import android.os.ParcelFileDescriptor
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

@RunWith(AndroidJUnit4::class)
class LiveHostRelayTest {
    @Test
    fun readsTranscriptUploadsAttachmentAndDownloadsWorkspaceFileOverIsolatedRelay() {
        val fixturePath = InstrumentationRegistry.getArguments().getString("fixture_path")
            ?: throw AssertionError("Pass the private device-side fixture path")
        require(fixturePath.matches(Regex("/data/local/tmp/opl-link-android-live-[A-Za-z0-9._-]+[.]json")))
        val shellRead = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("cat $fixturePath")
        val fixtureBytes = ParcelFileDescriptor.AutoCloseInputStream(shellRead).use { it.readBytes() }
        val fixture = RemoteWire.decode(fixtureBytes)
        fun value(key: String): String = fixture[key]?.string ?: throw AssertionError("Missing " + key)
        val certificateDer = value("certificatePem").lineSequence()
            .filterNot { it.startsWith("-----") }
            .joinToString("")
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(certificateDer))) as X509Certificate
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers() = arrayOf(certificate)
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                assertEquals(1, chain.size)
                assertEquals(certificate, chain.single())
                certificate.checkValidity()
            }
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), null)
        }
        val client = OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .dns(object : Dns {
                override fun lookup(hostName: String): List<InetAddress> {
                    assertTrue(hostName == "link.medopl.com" || hostName == "127.0.0.1")
                    return listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
                }
            })
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .build()
        val port = RemoteWire.integer(fixture["relayPort"], 1, 65535).toInt()
        val apiOrigin = value("enrollmentOrigin")
        val accountScope = value("scope")
        val hostId = value("hostId")
        val hostKey = value("hostKey")
        val localPrivate = NoiseIkChannel.generatePrivateKey()
        val localPublic = NoiseIkChannel.publicKey(localPrivate)
        val deviceId = UUID.randomUUID().toString()
        val descriptor = """{"deviceId":"DEVICE","name":"OPL Link Android live verification","role":"client","platform":"android","identityKey":"PUBLIC","clientVersion":"0.1.0"}"""
            .replace("DEVICE", deviceId)
            .replace("PUBLIC", RemoteWire.base64Url(localPublic))
        val enrollBody = """{"enrollmentToken":"TOKEN","device":DESCRIPTOR}"""
            .replace("TOKEN", value("enrollmentToken"))
            .replace("DESCRIPTOR", descriptor)
        val enrollRequest = Request.Builder()
            .url(apiOrigin + "/api/v1/link/enroll")
            .header("X-OPL-Account", accountScope)
            .post(enrollBody.toRequestBody("application/json".toMediaType()))
            .build()
        val credentials = client.newCall(enrollRequest).execute().use { response ->
            assertEquals(200, response.code)
            RemoteWire.decode(response.body!!.bytes())
        }
        val host = PairedHost(
            scope = accountScope,
            hostId = hostId,
            pinnedKey = hostKey,
            deviceId = deviceId,
            privateKey = RemoteWire.base64Url(localPrivate),
            access = credentials["accessToken"]?.string ?: throw AssertionError("Missing access"),
            refresh = credentials["refreshToken"]?.string ?: throw AssertionError("Missing refresh"),
            accessUntil = RemoteWire.integer(credentials["accessTokenExpiresAt"], 1),
            refreshUntil = RemoteWire.integer(credentials["refreshTokenExpiresAt"], 1),
        )
        val relay = LinkRelay(client, host, LinkRtcEndpoint.fixtureTls(port), LinkRouteAttempt.RELAY)
        val connection = HostConnection(relay, host)
        try {
            relay.connect()
            val claimed = connection.claim(value("code"))
            assertEquals(hostId, claimed.hostId)
            val capabilities = connection.bootstrap()
            val desktop = capabilities.harnesses.single { it.id == "antigravity-desktop" }
            assertFalse(desktop.writable)
            assertTrue(desktop.capabilities.containsAll(listOf("listThreads", "readThread")))

            val directory = connection.invoke(LinkInvokeMethod.listThreads, obj(
                "harnessId" to str("antigravity-desktop"),
                "limit" to num(20),
            ))
            val threads = (directory["data"] as JsonValue.Array).values
            val thread = threads.single { it["id"]?.string == value("sessionId") }
            assertEquals(JsonValue.Bool(true), thread["readOnly"])

            val snapshot = connection.invoke(LinkInvokeMethod.readThread, obj(
                "harnessId" to str("antigravity-desktop"),
                "threadId" to str(value("sessionId")),
                "slim" to JsonValue.Bool(true),
                "tailTurns" to num(10),
            ))
            assertTrue(RemoteWire.encode(snapshot).decodeToString().contains(value("question")))
            assertTrue(RemoteWire.encode(snapshot).decodeToString().contains(value("answer")))

            val uploadThreadId = value("uploadThreadId")
            val attachmentBytes = ByteArray(300_000) { index -> ((index * 31 + 7) and 0xff).toByte() }
            val attachmentDigest = MessageDigest.getInstance("SHA-256").digest(attachmentBytes)
                .joinToString("") { "%02x".format(it) }
            val uploads = connection.uploadAttachments(
                harnessId = "android-upload-fixture",
                threadId = uploadThreadId,
                cwd = null,
                attachments = listOf(LinkAttachment("multi-chunk.txt", "text/plain", attachmentBytes)),
            )
            assertEquals(1, uploads.values.size)
            assertEquals(setOf("uploadId"), (uploads.values.single() as JsonValue.Object).fields.keys)
            val turn = connection.invoke(LinkInvokeMethod.startTurn, obj(
                "harnessId" to str("android-upload-fixture"),
                "threadId" to str(uploadThreadId),
                "prompt" to str("Verify the isolated staged attachment"),
                "attachments" to uploads,
            ))
            assertEquals(JsonValue.Bool(true), turn["accepted"])
            val stagedAttachment = turn["fixtureStagedAttachments"]?.items()?.single()
                ?: throw AssertionError("Temporary Host did not report a staged attachment")
            assertEquals("multi-chunk.txt", stagedAttachment.text("name"))
            assertEquals(attachmentBytes.size.toLong(), RemoteWire.integer(stagedAttachment["bytes"]))
            assertEquals(attachmentDigest, stagedAttachment.text("sha256"))

            val workspaceThread = CanonicalThread.decode(connection.invoke(LinkInvokeMethod.readThread, obj(
                "harnessId" to str("android-upload-fixture"),
                "threadId" to str(uploadThreadId),
            )))
            val downloadRoot = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "live-download")
            val downloadedFile = connection.downloadWorkspace(workspaceThread, value("downloadFileName"), downloadRoot)
            try {
                assertEquals(RemoteWire.integer(fixture["downloadFileSize"]), downloadedFile.length())
                val downloadedDigest = MessageDigest.getInstance("SHA-256").digest(downloadedFile.readBytes())
                    .joinToString("") { "%02x".format(it) }
                assertEquals(value("downloadSha256"), downloadedDigest)
            } finally {
                downloadedFile.parentFile?.deleteRecursively()
            }

            val mutationRejected = try {
                connection.invoke(LinkInvokeMethod.startTurn, obj(
                    "harnessId" to str("antigravity-desktop"),
                    "threadId" to str(value("sessionId")),
                    "prompt" to str("must not be delivered"),
                ))
                false
            } catch (_: IllegalArgumentException) {
                true
            }
            assertTrue("Read-only Antigravity Desktop must reject turns before sending", mutationRejected)
        } finally {
            connection.close()
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }
}
