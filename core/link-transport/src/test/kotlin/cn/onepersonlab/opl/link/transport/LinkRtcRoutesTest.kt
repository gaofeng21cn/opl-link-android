package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.OriginPolicy
import cn.onepersonlab.opl.link.protocol.RemoteWire
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.Executors

class LinkRtcRoutesTest {
    @Test
    fun attemptsFollowDirectThenTurnThenRelayPreferences() {
        assertEquals(listOf("lan", "p2p", "relay"), LinkRouteAttempt.DIRECT.preferences)
        assertEquals(listOf("turn", "relay"), LinkRouteAttempt.TURN.preferences)
        assertEquals(listOf("relay"), LinkRouteAttempt.RELAY.preferences)
    }

    @Test
    fun directAndTurnFallbackBeforeBusinessTrafficWhenRelayHasNoIcePath() {
        val response = JsonValue.Object(mapOf(
            "capabilities" to JsonValue.Array(listOf(JsonValue.StringValue("transport.relay"))),
        ))
        assertThrows(LinkRtcUnavailable::class.java) { LinkRouteAttempt.DIRECT.negotiate(response) }
        assertThrows(LinkRtcUnavailable::class.java) { LinkRouteAttempt.TURN.negotiate(response) }
        assertEquals(listOf("relay"), LinkRouteAttempt.RELAY.negotiate(response))
    }

    @Test
    fun directUsesOnlyTheNegotiatedPathCapabilities() {
        val response = JsonValue.Object(mapOf(
            "capabilities" to JsonValue.Array(listOf(
                "transport.lan", "transport.p2p", "transport.turn", "transport.relay",
            ).map(JsonValue::StringValue)),
        ))
        assertEquals(listOf("lan", "p2p", "relay"), LinkRouteAttempt.DIRECT.negotiate(response))
        assertEquals(listOf("turn", "relay"), LinkRouteAttempt.TURN.negotiate(response))
    }

    @Test
    fun productionAndDebugOriginsStayWithinThePinnedPolicy() {
        assertEquals("https://link.medopl.com/", LinkRtcEndpoint.production.origin.toString())
        if (BuildConfig.DEBUG) {
            assertEquals("https://link.medopl.com:8443/", LinkRtcEndpoint.fixtureTls(8443).origin.toString())
        } else {
            assertThrows(IllegalArgumentException::class.java) { LinkRtcEndpoint.fixtureTls(8443) }
        }
        if (BuildConfig.DEBUG) {
            val endpoint = LinkRtcEndpoint.debugLoopback(8443, true)
            assertEquals("http://127.0.0.1:8443/", endpoint.origin.toString())
            assertThrows(IllegalArgumentException::class.java) { LinkRtcEndpoint.debugLoopback(8443, false) }
            assertThrows(IllegalArgumentException::class.java) { LinkRtcEndpoint.debugLoopback(0, true) }
        } else {
            assertThrows(IllegalArgumentException::class.java) { LinkRtcEndpoint.debugLoopback(8443, true) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            OriginPolicy().validateRequest("https://attacker.example")
        }
    }

    @Test
    fun relayNotEntitledErrorStopsFallbackWithExplicitMessage() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val pool = Executors.newSingleThreadExecutor()
        try {
            pool.submit {
                server.accept().use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    var key = ""
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) {
                            key = line.substringAfter(':').trim()
                        }
                    }
                    val accept = Base64.getEncoder().encodeToString(
                        MessageDigest.getInstance("SHA-1")
                            .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()),
                    )
                    val out = sock.getOutputStream()
                    out.write(
                        ("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                            "Sec-WebSocket-Accept: $accept\r\n\r\n").toByteArray(),
                    )
                    out.flush()
                    fun sendTextFrame(json: String) {
                        val payload = json.toByteArray()
                        val frame = ByteArrayOutputStream()
                        frame.write(0x81)
                        when {
                            payload.size < 126 -> frame.write(payload.size)
                            else -> {
                                frame.write(126)
                                frame.write((payload.size ushr 8) and 0xFF)
                                frame.write(payload.size and 0xFF)
                            }
                        }
                        frame.write(payload)
                        out.write(frame.toByteArray())
                        out.flush()
                    }
                    sendTextFrame("""{"v":1,"id":"msg-1","timestamp":1,"type":"hello.ack","payload":{"protocol":1,"capabilities":["transport.relay"],"maxControlFrameBytes":65536,"maxRelayFrameBytes":1048576}}""")
                    Thread.sleep(50)
                    sendTextFrame("""{"v":1,"id":"msg-2","timestamp":2,"type":"error","payload":{"code":"RELAY_NOT_ENTITLED","message":"denied","retryable":false}}""")
                    Thread.sleep(200)
                }
            }
            val host = PairedHost(
                scope = RemoteWire.base64Url(ByteArray(32) { 3 }),
                hostId = "host-1",
                pinnedKey = RemoteWire.base64Url(ByteArray(32) { 4 }),
                deviceId = "client-1",
                privateKey = RemoteWire.base64Url(ByteArray(32) { 5 }),
                access = "relay-access-token-12345",
            )
            val relay = LinkRelay(
                OkHttpClient(),
                host,
                LinkRtcEndpoint.debugLoopback(server.localPort, true),
                LinkRouteAttempt.RELAY,
            )
            val error = assertThrows(RelayNotEntitledException::class.java) { relay.connect() }
            assertEquals("直连或 P2P 未能建立，当前账号未开通云端中转（Relay/TURN），请联系管理员开通。", error.message)
        } finally {
            server.close()
            pool.shutdownNow()
        }
    }
}
