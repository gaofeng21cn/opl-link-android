package cn.onepersonlab.opl.link.protocol

import java.io.ByteArrayOutputStream

data class OwnerEvent(val method: String, val params: JsonValue) {
    val cursorlessDelta: Boolean get() = method.endsWith("/delta") || method.endsWith("Delta")
    val threadId: String? get() = params["threadId"]?.string ?: params["thread"]?.get("id")?.string

    companion object {
        fun decode(value: JsonValue): OwnerEvent {
            val method = value["method"]?.string ?: throw WireException("Missing owner event method")
            wireCheck(method.isNotEmpty())
            return OwnerEvent(method, value["params"] ?: JsonValue.Null)
        }
    }
}

class SseByteParser(private val clockMillis: () -> Long = ::monotonicMillis) {
    private val line = ByteArrayOutputStream()
    private val data = ByteArrayOutputStream()
    private var dataLines = 0
    private var lastRead = clockMillis()
    private var closed = false
    var bytesRead: Int = 0
        private set

    val rolloverRequired: Boolean get() = bytesRead == MAX_STREAM_BYTES

    fun feed(bytes: ByteArray): List<OwnerEvent> {
        check(!closed) { "SSE stream is closed" }
        try {
            checkReadIdle()
            wireCheck(bytes.size <= MAX_STREAM_BYTES - bytesRead, "SSE stream rollover required")
            if (bytes.isNotEmpty()) lastRead = clockMillis()
            bytesRead += bytes.size
            val events = mutableListOf<OwnerEvent>()
            var start = 0
            for (index in bytes.indices) {
                if (bytes[index] == LF) {
                    appendLine(bytes, start, index)
                    endLine()?.let(events::add)
                    start = index + 1
                }
            }
            appendLine(bytes, start, bytes.size)
            return events
        } catch (error: WireException) {
            finish()
            throw error
        }
    }

    /** Also call if no bytes arrive, so an idle read cannot keep an old stream open. */
    fun checkReadIdle() {
        if (clockMillis() - lastRead >= READ_IDLE_MILLIS) {
            finish()
            throw WireException("SSE read idle deadline reached")
        }
    }

    /** EOF or disconnect discards a partial event. Reopen after canonical readback. */
    fun finish() {
        closed = true
        line.reset()
        data.reset()
        dataLines = 0
    }

    private fun appendLine(bytes: ByteArray, start: Int, end: Int) {
        val length = end - start
        wireCheck(length <= MAX_EVENT_BYTES - line.size(), "SSE line size limit exceeded")
        line.write(bytes, start, length)
    }

    private fun endLine(): OwnerEvent? {
        val bytes = line.toByteArray()
        line.reset()
        val value = strictUtf8(if (bytes.lastOrNull() == CR) bytes.copyOf(bytes.size - 1) else bytes)
        if (value.isEmpty()) {
            if (dataLines == 0) return null
            val event = OwnerEvent.decode(RemoteWire.decode(data.toByteArray(), MAX_EVENT_BYTES))
            data.reset()
            dataLines = 0
            return event
        }
        if (value == "data" || value.startsWith("data:")) {
            val content = value.substringAfter(':', "").removePrefix(" ").toByteArray(Charsets.UTF_8)
            val newlineBytes = if (dataLines == 0) 0 else 1
            wireCheck(content.size <= MAX_EVENT_BYTES - data.size() - newlineBytes, "SSE event size limit exceeded")
            if (newlineBytes == 1) data.write(LF.toInt())
            data.write(content)
            dataLines++
        }
        return null
    }

    companion object {
        const val MAX_STREAM_BYTES = 64 * 1024 * 1024
        const val MAX_EVENT_BYTES = 8 * 1024 * 1024
        const val HEARTBEAT_MILLIS = 15_000L
        const val READ_IDLE_MILLIS = 20_000L
        private const val LF: Byte = 10
        private const val CR: Byte = 13
    }
}
