package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.OriginPolicy
import org.junit.Assert.*
import org.junit.Test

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
}
