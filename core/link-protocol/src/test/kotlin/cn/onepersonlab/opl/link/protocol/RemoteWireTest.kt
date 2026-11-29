package cn.onepersonlab.opl.link.protocol

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer

internal fun json(text: String): JsonValue = RemoteWire.decode(text.encodeToByteArray())

class RemoteWireTest {
    @Test
    fun strictJsonRejectsAmbiguousOrMalformedInputs() {
        val invalid = listOf(
            """{"a":1,"a":2}""", """{"a":1,"\u0061":2}""", """{"😀":1,"\ud83d\ude00":2}""",
            """{"nested":{"x":0,"x":1}}""", "null false", "[1,]", """{"a":1,}""",
            "\"control\u001f\"", "\"\u0000\"", """ "\uxxxx" """, """ "\ud83d" """, "\"unfinished",
            "0x10", "01", "1e+", "-.1", "NaN", "Infinity", "1e309", "123.",
        )
        invalid.forEach { bad -> assertThrows(bad, WireException::class.java) { json(bad) } }
        for (bad in listOf(byteArrayOf(0xc0.toByte(), 0xaf.toByte()), byteArrayOf(0xed.toByte(), 0xa0.toByte(), 0x80.toByte()))) {
            assertThrows(WireException::class.java) { RemoteWire.decode(byteArrayOf(34) + bad + byteArrayOf(34)) }
        }
        val nested = "[".repeat(64) + "0" + "]".repeat(64)
        assertEquals(nested, RemoteWire.encode(json(nested)).decodeToString())
        assertThrows(WireException::class.java) { json("[$nested]") }
        assertThrows(WireException::class.java) { json("[".repeat(65) + "]".repeat(65)) }
        val value = json("""{"name":"汉字/😀","\u0061":null,"b":true}""")
        assertEquals("汉字/😀", value["name"]?.string)
        assertEquals(JsonValue.Null, value["a"])
        assertEquals(value, json(RemoteWire.encode(value).decodeToString()))
    }

    @Test
    fun safeIntegersAndEnvelopesCheckExactValues() {
        assertEquals(RemoteWire.MAX_SAFE_INTEGER, RemoteWire.integer(json("9007199254740991")))
        assertEquals(100L, RemoteWire.integer(json("1.00e2")))
        for (bad in listOf("-1", "9007199254740992", "9007199254740990.99", "1.000000000000000001", "1e-400", "true", "\"1\"")) {
            assertThrows(WireException::class.java) { RemoteWire.integer(json(bad)) }
        }
        val valid = RemoteWire.envelope("rpc", JsonValue.Null, "test", 1)
        assertEquals(valid, RemoteWire.decodeEnvelope(RemoteWire.encodeEnvelope(valid)))
        val envelope = """{"v":1,"id":"test","type":"rpc","timestamp":1,"payload":null}"""
        for (bad in listOf(
            envelope.replace("\"rpc\"", "\"\""), envelope.replace("\"test\"", "\"\""),
            envelope.replace("\"v\":1", "\"v\":2"), envelope.replace("\"timestamp\":1", "\"timestamp\":0"),
            envelope.replace("\"timestamp\":1", "\"timestamp\":9007199254740992"),
            envelope.replace(",\"payload\":null", ""),
        )) {
            assertThrows(WireException::class.java) { RemoteWire.decodeEnvelope(bad.encodeToByteArray()) }
        }
    }

    @Test
    fun base64RequiresCanonicalAlphabetPaddingAndBits() {
        assertEquals("/w==", RemoteWire.base64(byteArrayOf(-1)))
        assertEquals("_w", RemoteWire.base64Url(byteArrayOf(-1)))
        assertArrayEquals(byteArrayOf(-1), RemoteWire.decodeBase64("/w=="))
        assertArrayEquals(byteArrayOf(-1), RemoteWire.decodeBase64Url("_w"))
        assertArrayEquals(byteArrayOf(), RemoteWire.decodeBase64(""))
        assertArrayEquals(byteArrayOf(), RemoteWire.decodeBase64Url(""))
        listOf("/x==", "/w", "/w=", "A", "_w==", "/w==\n").forEach {
            assertThrows(WireException::class.java) { RemoteWire.decodeBase64(it) }
        }
        listOf("_x", "_w=", "A", "/w", "_w\n").forEach {
            assertThrows(WireException::class.java) { RemoteWire.decodeBase64Url(it) }
        }
    }

    @Test
    fun dshfHeaderOrderBoundariesAndMalformedFrames() {
        val sender = SecureMessageCodec()
        val receiver = SecureMessageCodec()
        val limit = SecureMessageCodec.CHUNK_BYTES
        val raw = ByteArray(limit)
        assertArrayEquals(raw, receiver.decode(sender.encode(raw).single()))
        val message = ByteArray(limit + 3) { it.toByte() }
        val (first, last) = sender.encode(message)
        val expected = ByteBuffer.allocate(17).put("DSHF".encodeToByteArray()).put(1)
            .putInt(1).putShort(0).putShort(2).putInt(message.size).array()
        assertArrayEquals(expected, first.copyOf(17))
        assertThrows(WireException::class.java) { receiver.decode(last) }
        assertNull(receiver.decode(first))
        assertArrayEquals(message, receiver.decode(last))
        val malformed = listOf(
            first.copyOf(16), first.copyOf(first.size - 1), first + 0.toByte(),
            first.copyOf().also { it[4] = 2 }, first.copyOf().also { ByteBuffer.wrap(it).putInt(5, 0) },
            first.copyOf().also { ByteBuffer.wrap(it).putShort(11, 3) },
            first.copyOf().also { ByteBuffer.wrap(it).putInt(13, limit) }, ByteArray(limit + 1),
        )
        malformed.forEach { assertThrows(WireException::class.java) { receiver.decode(it) } }
        val max = ByteArray(SecureMessageCodec.MAX_MESSAGE_BYTES)
        assertArrayEquals(max, sender.encode(max).mapNotNull(receiver::decode).single())
        assertThrows(WireException::class.java) { sender.encode(ByteArray(max.size + 1)) }
    }

    @Test
    fun rtchHeaderOrderLimitsAndLastChunkRules() {
        val sender = RtcChunkCodec()
        val receiver = RtcChunkCodec()
        val limit = RtcChunkCodec.CHUNK_BYTES
        val raw = ByteArray(limit)
        assertArrayEquals(raw, receiver.decode(sender.encode(raw).single()))
        val message = ByteArray(limit + 1) { it.toByte() }
        val (first, last) = sender.encode(message)
        val expected = ByteBuffer.allocate(12).put("RTCH".encodeToByteArray())
            .putInt(1).putShort(0).putShort(2).array()
        assertArrayEquals(expected, first.copyOf(12))
        assertThrows(WireException::class.java) { receiver.decode(last) }
        assertNull(receiver.decode(first))
        assertArrayEquals(message, receiver.decode(last))
        val malformed = listOf(
            first.copyOf(11), first.copyOf(first.size - 1), first + 0.toByte(),
            first.copyOf().also { ByteBuffer.wrap(it).putInt(4, 0) },
            first.copyOf().also { ByteBuffer.wrap(it).putShort(10, 513) },
            first.copyOf().also { ByteBuffer.wrap(it).putShort(8, 2) },
            last.copyOf(12), ByteArray(RtcChunkCodec.MAX_BYTES + 1),
        )
        malformed.forEach { assertThrows(WireException::class.java) { receiver.decode(it) } }
        val max = ByteArray(RtcChunkCodec.MAX_BYTES)
        assertSame(max, receiver.decode(max))
        val frames = sender.encode(max)
        assertEquals(512, frames.size)
        assertArrayEquals(max, frames.mapNotNull(receiver::decode).single())
        assertThrows(WireException::class.java) { sender.encode(ByteArray(max.size + 1)) }
    }

    @Test
    fun bothCodecsBoundInflightAssembliesAndExpireOnMonotonicClock() {
        var now = 0L
        val dshf = SecureMessageCodec { now }
        val rtch = RtcChunkCodec { now }
        fun exercise(chunk: Int, encode: (ByteArray) -> List<ByteArray>, decode: (ByteArray) -> ByteArray?) {
            now = 0
            val payload = ByteArray(chunk + 1)
            val frames = List(9) { encode(payload) }
            frames.take(8).forEach { assertNull(decode(it[0])) }
            assertThrows(WireException::class.java) { decode(frames[8][0]) }
            now = 29_999
            assertArrayEquals(payload, decode(frames[0][1]))
            assertNull(decode(frames[8][0]))
            now = 30_000
            assertThrows(WireException::class.java) { decode(frames[1][1]) }
            assertArrayEquals(payload, decode(frames[8][1]))
            assertNull(decode(frames[1][0]))
            assertThrows(WireException::class.java) { decode(frames[1][0]) }
        }
        exercise(SecureMessageCodec.CHUNK_BYTES, dshf::encode, dshf::decode)
        exercise(RtcChunkCodec.CHUNK_BYTES, rtch::encode, rtch::decode)
    }
}
