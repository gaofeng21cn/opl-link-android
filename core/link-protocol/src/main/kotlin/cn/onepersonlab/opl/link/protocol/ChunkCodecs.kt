package cn.onepersonlab.opl.link.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

internal fun monotonicMillis(): Long = System.nanoTime() / 1_000_000

/** Plaintext DSH Remote fragmentation, inside Noise. Use one codec per connection. */
class SecureMessageCodec(clockMillis: () -> Long = ::monotonicMillis) {
    private val codec = ChunkCodec("DSHF", CHUNK_BYTES, hasSize = true, clockMillis)

    fun encode(message: ByteArray): List<ByteArray> = codec.encode(message)
    fun decode(frame: ByteArray): ByteArray? = codec.decode(frame)

    companion object {
        const val CHUNK_BYTES = 48 * 1024
        const val MAX_MESSAGE_BYTES = RemoteWire.MAX_MESSAGE_BYTES
    }
}

/** DataChannel fragmentation, outside Noise. Use one codec per connection. */
class RtcChunkCodec(clockMillis: () -> Long = ::monotonicMillis) {
    private val codec = ChunkCodec("RTCH", CHUNK_BYTES, hasSize = false, clockMillis)

    fun encode(message: ByteArray): List<ByteArray> = codec.encode(message)
    fun decode(frame: ByteArray): ByteArray? = codec.decode(frame)

    companion object {
        const val CHUNK_BYTES = 8192
        const val MAX_BYTES = RemoteWire.MAX_MESSAGE_BYTES
    }
}

private class ChunkCodec(
    magic: String,
    private val chunkBytes: Int,
    private val hasSize: Boolean,
    private val clockMillis: () -> Long,
) {
    private val magic = magic.toByteArray(Charsets.US_ASCII)
    private val headerBytes = if (hasSize) 17 else 12
    private var nextId = 1u
    private val assemblies = mutableMapOf<UInt, Assembly>()

    private class Assembly(val total: Int, val size: Int?, var updated: Long) {
        var next = 0
        val bytes = ByteArrayOutputStream()
    }

    fun encode(message: ByteArray): List<ByteArray> {
        wireCheck(message.size <= RemoteWire.MAX_MESSAGE_BYTES, "Message size limit exceeded")
        if (message.size <= chunkBytes) return listOf(message)
        val id = nextId
        nextId = if (id == UInt.MAX_VALUE) 1u else id + 1u
        val total = chunkCount(message.size)
        return List(total) { index ->
            val offset = index * chunkBytes
            val length = minOf(chunkBytes, message.size - offset)
            val frame = ByteBuffer.allocate(headerBytes + length).put(magic)
            if (hasSize) frame.put(1)
            frame.putInt(id.toInt()).putShort(index.toShort()).putShort(total.toShort())
            if (hasSize) frame.putInt(message.size)
            frame.put(message, offset, length).array()
        }
    }

    fun decode(frame: ByteArray): ByteArray? {
        val now = clockMillis()
        assemblies.entries.removeAll { now - it.value.updated >= EXPIRY_MILLIS }
        if (frame.size < magic.size || !magic.indices.all { frame[it] == magic[it] }) {
            // The pinned RTCH decoder accepts unframed messages up to the reassembly limit.
            val rawLimit = if (hasSize) chunkBytes else RemoteWire.MAX_MESSAGE_BYTES
            wireCheck(frame.size <= rawLimit, "Unframed message size limit exceeded")
            return frame
        }
        wireCheck(frame.size in headerBytes..(chunkBytes + headerBytes), "Invalid frame size")
        val header = ByteBuffer.wrap(frame)
        header.position(magic.size)
        if (hasSize) wireCheck(header.get() == 1.toByte(), "Unsupported DSHF version")
        val id = header.int.toUInt()
        val index = header.short.toUShort().toInt()
        val total = header.short.toUShort().toInt()
        val size = if (hasSize) header.int else null
        val length = frame.size - headerBytes
        wireCheck(id != 0u && total in 2..chunkCount(RemoteWire.MAX_MESSAGE_BYTES) && index < total)
        if (size != null) {
            wireCheck(size in (chunkBytes + 1)..RemoteWire.MAX_MESSAGE_BYTES && total == chunkCount(size))
            wireCheck(length == minOf(chunkBytes, size - index * chunkBytes))
        } else {
            wireCheck(if (index == total - 1) length in 1..chunkBytes else length == chunkBytes)
        }

        val assembly = assemblies[id] ?: run {
            wireCheck(index == 0 && assemblies.size < MAX_INFLIGHT, "Missing assembly or inflight limit reached")
            Assembly(total, size, now).also { assemblies[id] = it }
        }
        if (assembly.total != total || assembly.size != size || assembly.next != index) {
            assemblies.remove(id)
            throw WireException("Inconsistent or out-of-order frame")
        }
        assembly.bytes.write(frame, headerBytes, length)
        assembly.updated = now
        assembly.next++
        if (assembly.next != total) return null
        assemblies.remove(id)
        if (size != null) wireCheck(assembly.bytes.size() == size, "Wrong assembled message size")
        return assembly.bytes.toByteArray()
    }

    private fun chunkCount(size: Int): Int = (size + chunkBytes - 1) / chunkBytes

    companion object {
        private const val MAX_INFLIGHT = 8
        private const val EXPIRY_MILLIS = 30_000L
    }
}
