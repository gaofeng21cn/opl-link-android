package cn.onepersonlab.opl.link.protocol

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class NoiseIkChannelTest {
    private val fixture = RemoteWire.decode(Files.readAllBytes(Path.of("fixtures/protocol/noise-ik.json")))
    private val vectors = (fixture["vectors"] as JsonValue.Array).values
    private val vector = vectors.first()

    @Test
    fun deterministicHandshakeAndTransportMatchEveryFixtureByteAndCounter() {
        assertEquals(NoiseIkChannel.SUITE, fixture["suite"]?.string)
        for (vector in vectors) {
            val prologue = prologue(vector)
            assertArrayEquals(bytes(vector["prologue"]!!, "bytes"), prologue)
            for (role in listOf("initiator", "responder")) {
                assertArrayEquals(static(vector, role, "publicKey"), NoiseIkChannel.publicKey(static(vector, role, "privateKey")))
            }
            val (initiator, responder) = channels(vector)
            initiator.use {
                responder.use {
                    val handshake = vector["handshake"]!!
                    val first = handshake["message1"]!!
                    val second = handshake["message2"]!!
                    val one = initiator.writeHandshake(bytes(first, "payload"))
                    assertArrayEquals(bytes(first, "message"), one)
                    assertArrayEquals(bytes(first, "payload"), responder.readHandshake(one))
                    val two = responder.writeHandshake(bytes(second, "payload"))
                    assertArrayEquals(bytes(second, "message"), two)
                    assertArrayEquals(bytes(second, "payload"), initiator.readHandshake(two))
                    assertTrue(initiator.complete && responder.complete)
                    assertCounters(vector["countersAfterHandshake"]!!, initiator, responder)
                    val exchanges = (vector["transport"] as JsonValue.Array).values
                    assertEquals(3, exchanges.size)
                    for (record in exchanges) {
                        val initiates = record["sender"]?.string == "initiator"
                        val sender = if (initiates) initiator else responder
                        val receiver = if (initiates) responder else initiator
                        val plaintext = bytes(record, "plaintext")
                        val ciphertext = sender.encrypt(plaintext)
                        assertArrayEquals(bytes(record, "ciphertext"), ciphertext)
                        assertArrayEquals(plaintext, receiver.decrypt(ciphertext))
                        assertCounters(record["countersAfter"]!!, initiator, responder)
                    }
                }
            }
        }
    }

    @Test
    fun liveNodeClatterResponderAuthenticatesAndExchangesBothDirections() {
        val moduleRoot = System.getenv("OPL_NOISE_NODE_MODULE_ROOT")
        assumeTrue("OPL_NOISE_NODE_MODULE_ROOT enables the live peer", !moduleRoot.isNullOrBlank())
        val packageJson = Path.of(moduleRoot!!, "node_modules/@lukeburns/clatterjs/package.json")
        assertEquals("1.0.0", RemoteWire.decode(Files.readAllBytes(packageJson))["version"]?.string)
        val process = ProcessBuilder("node", "fixtures/protocol/node-noise-peer.mjs")
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
        try {
            val output = process.inputStream.bufferedReader()
            val input = process.outputStream.bufferedWriter()
            fun send(vararg fields: Pair<String, String>) {
                val json = JsonValue.Object(fields.toMap().mapValues { JsonValue.StringValue(it.value) })
                input.write(RemoteWire.encode(json).decodeToString())
                input.newLine()
                input.flush()
            }
            fun receive(): JsonValue {
                val line = CompletableFuture.supplyAsync { output.readLine() }.get(15, TimeUnit.SECONDS)
                return RemoteWire.decode(requireNotNull(line) { "Node closed stdout" }.encodeToByteArray())
            }
            NoiseIkChannel(
                NoiseIkChannel.Role.INITIATOR,
                static(vector, "initiator", "privateKey"),
                static(vector, "responder", "publicKey"),
                prologue(vector),
            ).use { initiator ->
                val client = "Kotlin 发出的消息".encodeToByteArray()
                val node = "Node 返回的消息".encodeToByteArray()
                send(
                    "op" to "init",
                    "prologue" to RemoteWire.base64Url(prologue(vector)),
                    "privateKey" to RemoteWire.base64Url(static(vector, "responder", "privateKey")),
                    "publicKey" to RemoteWire.base64Url(static(vector, "responder", "publicKey")),
                    "remotePublicKey" to RemoteWire.base64Url(static(vector, "initiator", "publicKey")),
                    "message" to RemoteWire.base64Url(initiator.writeHandshake(client)),
                )
                val response = receive()
                assertArrayEquals(client, bytes(response, "payload"))
                assertArrayEquals(byteArrayOf(), initiator.readHandshake(bytes(response, "message")))
                repeat(3) {
                    send("op" to "exchange", "ciphertext" to RemoteWire.base64Url(initiator.encrypt(client)),
                        "reply" to RemoteWire.base64Url(node))
                    val reply = receive()
                    assertArrayEquals(client, bytes(reply, "plaintext"))
                    assertArrayEquals(node, initiator.decrypt(bytes(reply, "ciphertext")))
                }
                assertEquals(NoiseIkChannel.Counters(3uL, 3uL), initiator.counters)
            }
            send("op" to "end")
            input.close()
            assertTrue("Node peer did not exit", process.waitFor(15, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue())
        } finally {
            process.destroyForcibly()
        }
    }

    @Test
    fun rejectsWrongPinLowOrderKeysAndBadTransitionsPermanently() {
        val (initiator, responder) = channels()
        val first = initiator.writeHandshake()
        assertThrows(WireException::class.java) { initiator.writeHandshake() }
        assertTrue(initiator.closed)
        assertThrows(WireException::class.java) { initiator.readHandshake(byteArrayOf()) }
        assertThrows(WireException::class.java) {
            responder.readHandshake(first.copyOf().also { it.fill(0, 0, 32) })
        }
        assertTrue(responder.closed)

        val (other, unusedResponder) = channels()
        unusedResponder.close()
        val wrongPin = NoiseIkChannel(
            NoiseIkChannel.Role.RESPONDER, static(vector, "responder", "privateKey"),
            static(vector, "responder", "publicKey"), prologue(vector),
        )
        assertThrows(WireException::class.java) { wrongPin.readHandshake(other.writeHandshake()) }
        assertTrue(wrongPin.closed)
        other.close()
    }

    @Test
    fun enforcesFrameBoundsAndClosesAfterAuthenticationFailure() {
        val (initiator, responder) = completeChannels()
        val payload = ByteArray(65_519) { it.toByte() }
        val maximum = initiator.encrypt(payload)
        assertEquals(65_535, maximum.size)
        assertArrayEquals(payload, responder.decrypt(maximum))
        val valid = initiator.encrypt(byteArrayOf(1, 2))
        val corrupted = valid.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertThrows(WireException::class.java) { responder.decrypt(corrupted) }
        assertTrue(responder.closed)
        assertThrows(WireException::class.java) { responder.decrypt(valid) }
        assertThrows(WireException::class.java) { initiator.encrypt(ByteArray(65_520)) }
        assertTrue(initiator.closed)

        val (unstarted, peer) = channels()
        assertThrows(WireException::class.java) { unstarted.writeHandshake(ByteArray(65_440)) }
        assertTrue(unstarted.closed)
        peer.close()
    }

    private fun completeChannels(): Pair<NoiseIkChannel, NoiseIkChannel> = channels().also { (initiator, responder) ->
        responder.readHandshake(initiator.writeHandshake())
        initiator.readHandshake(responder.writeHandshake())
    }

    private fun channels(vector: JsonValue = this.vector): Pair<NoiseIkChannel, NoiseIkChannel> {
        val prologue = prologue(vector)
        val ephemeral = vector["ephemeralPrivateKeys"]!!
        return NoiseIkChannel(
            NoiseIkChannel.Role.INITIATOR, static(vector, "initiator", "privateKey"),
            static(vector, "responder", "publicKey"), prologue, bytes(ephemeral, "initiator"),
        ) to NoiseIkChannel(
            NoiseIkChannel.Role.RESPONDER, static(vector, "responder", "privateKey"),
            static(vector, "initiator", "publicKey"), prologue, bytes(ephemeral, "responder"),
        )
    }

    private fun static(vector: JsonValue, role: String, key: String) =
        bytes(vector["staticKeys"]!![role]!!, key)

    private fun prologue(vector: JsonValue): ByteArray = vector["prologue"]!!.let {
        NoiseIkChannel.prologue(it["connectionId"]!!.string!!, it["hostDeviceId"]!!.string!!, it["clientDeviceId"]!!.string!!)
    }

    private fun bytes(value: JsonValue, key: String) = RemoteWire.decodeBase64Url(value[key]!!.string!!)

    private fun assertCounters(expected: JsonValue, initiator: NoiseIkChannel, responder: NoiseIkChannel) {
        assertEquals(expected["initiatorSending"]?.string, initiator.counters.sending.toString())
        assertEquals(expected["initiatorReceiving"]?.string, initiator.counters.receiving.toString())
        assertEquals(expected["responderSending"]?.string, responder.counters.sending.toString())
        assertEquals(expected["responderReceiving"]?.string, responder.counters.receiving.toString())
    }
}
