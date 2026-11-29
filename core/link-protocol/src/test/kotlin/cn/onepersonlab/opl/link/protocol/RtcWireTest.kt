package cn.onepersonlab.opl.link.protocol

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class RtcWireTest {
    @Test
    fun iceServerFiltersAttemptsAndDoesNotCarryTurnSecretsIntoStun() {
        val server = RtcIceServer.decode(json("""
            {"urls":["stun:stun.example","stuns:stun.example","turn:turn.example?transport=udp","turns:turn.example"],
             "username":"temporary-user","credential":"temporary-password"}
        """.trimIndent()))
        assertEquals(listOf("stun:stun.example", "stuns:stun.example"), server.forAttempt(false)?.urls)
        assertNull(server.forAttempt(false)?.username)
        assertNull(server.forAttempt(false)?.credential)
        assertEquals(listOf("turn:turn.example?transport=udp", "turns:turn.example"), server.forAttempt(true)?.urls)
        assertEquals("temporary-user", server.forAttempt(true)?.username)
        assertEquals("temporary-password", server.forAttempt(true)?.credential)
        val stun = RtcIceServer.decode(json("""{"urls":"stun:example.test","credential":null}"""))
        assertNull(stun.forAttempt(true))
    }

    @Test
    fun iceServerBoundsUrlCountLengthAndCredentialTypes() {
        val invalid = listOf(
            """{"urls":[]}""", """{"urls":["stun:ok",9]}""", """{"urls":"https://example.test"}""",
            """{"urls":"stun:"}""", """{"urls":"stun:ok","username":true}""",
            """{"urls":"stun:ok","credential":{}}""",
            """{"urls":"stun:""" + "中".repeat(682) + "\"}",
            """{"urls":[""" + List(17) { "\"stun:ok\"" }.joinToString(",") + "]}",
        )
        invalid.forEach { assertThrows(WireException::class.java) { RtcIceServer.decode(json(it)) } }
    }

    @Test
    fun selectedPairReportsOnlyPrivacySafeClassification() {
        val local = """{"id":"local-secret","type":"local-candidate","candidateType":"host","address":"192.168.1.7","sdp":"secret-sdp"}"""
        val remote = """{"id":"remote-secret","type":"remote-candidate","candidateType":"host","ip":"10.0.0.5"}"""
        val pair = """{"id":"pair-secret","type":"candidate-pair","state":"succeeded","localCandidateId":"local-secret","remoteCandidateId":"remote-secret"}"""
        val transport = """{"id":"transport-secret","type":"transport","selectedCandidatePairId":"pair-secret"}"""
        fun inspect(vararg entries: String) = RtcSelectedPath.inspect(entries.map(::json))
        assertNull(inspect(local, remote, pair))
        val selected = inspect(local, remote, pair, transport)
        assertEquals(RtcSelectedPath(TransportPath.lan, IceCandidateType.host, IceCandidateType.host, IcePairState.succeeded), selected)
        for (sensitive in listOf("192.168.1.7", "10.0.0.5", "secret-sdp", "pair-secret", "local-secret", "remote-secret")) {
            assertFalse(selected.toString().contains(sensitive))
        }
        val nominated = pair.dropLast(1) + ""","nominated":true}"""
        assertEquals(TransportPath.p2p, inspect(local, remote.replace("10.0.0.5", "8.8.8.8"), nominated)?.transport)
        assertEquals(TransportPath.turn, inspect(local, remote.replace("\"host\"", "\"relay\""), nominated)?.transport)
        assertEquals(TransportPath.p2p, inspect(local, remote.replace("\"host\"", "\"srflx\""), nominated)?.transport)
        assertEquals(TransportPath.p2p, inspect(local, remote.replace("10.0.0.5", "100.64.0.1"), nominated)?.transport)
        assertEquals(TransportPath.lan, inspect(local, remote.replace("10.0.0.5", "masked.local"), nominated)?.transport)
        assertNull(inspect(local, remote, nominated.replace("succeeded", "failed")))
        assertNull(inspect(local, remote.replace("\"host\"", "\"secret\""), pair, transport))
        assertEquals(TransportPath.lan, inspect(local, remote.replace("10.0.0.5", "fe81::5"), pair, transport)?.transport)
    }

    @Test
    fun transportUsageSeparatesMigrationsFromAttributedBytesAndPreservesLiveBaselineOnReset() {
        val usage = TransportUsage()
        val session = UUID.randomUUID()
        usage.record(session, RemoteTransportEvidence(TransportPath.lan, 100, 50))
        usage.record(session, RemoteTransportEvidence(TransportPath.p2p, 120, 60))
        usage.record(session, RemoteTransportEvidence(TransportPath.p2p, 135, 80))
        usage.record(session, RemoteTransportEvidence(TransportPath.p2p, 110, 70))
        assertEquals(TransportByteCount(100, 50), usage.report().paths[TransportPath.lan])
        assertEquals(TransportByteCount(15, 20), usage.report().paths[TransportPath.p2p])
        assertEquals(TransportByteCount(20, 10), usage.report().unattributableMigrationBytes)

        usage.reset()
        usage.record(session, RemoteTransportEvidence(TransportPath.p2p, 140, 80))
        usage.record(UUID.randomUUID(), RemoteTransportEvidence(TransportPath.turn, 5, 6))
        usage.record(UUID.randomUUID(), RemoteTransportEvidence(TransportPath.relay, 7, 8))
        assertEquals(mapOf(
            TransportPath.p2p to TransportByteCount(5, 0),
            TransportPath.turn to TransportByteCount(5, 6),
            TransportPath.relay to TransportByteCount(7, 8),
        ), usage.report().paths)
        assertEquals(TransportByteCount(), usage.report().unattributableMigrationBytes)
        assertFalse(usage.report().toString().contains(session.toString()))
    }
}
