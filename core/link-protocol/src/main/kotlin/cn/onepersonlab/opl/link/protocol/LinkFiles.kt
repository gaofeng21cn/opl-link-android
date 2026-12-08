package cn.onepersonlab.opl.link.protocol

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.UUID

object UploadPlanner {
    const val MAX_ATTACHMENTS = 5
    const val MAX_FILE_BYTES = 10 * 1024 * 1024
    const val MANAGED_CHUNK_BYTES = 128 * 1024
    const val DIRECT_CHUNK_BYTES = 512 * 1024
    const val MANAGED_ENCODED_REQUEST_BYTES = 256 * 1024
    const val RECEIPT_TTL_SECONDS = 600L

    data class Part(val nextOffset: Int, val jsonBody: ByteArray)

    fun validateSizes(sizes: Collection<Int>) {
        wireCheck(sizes.size <= MAX_ATTACHMENTS && sizes.all { it in 1..MAX_FILE_BYTES }, "Attachment limit exceeded")
    }

    fun part(data: ByteArray, offset: Int, managed: Boolean): Part {
        wireCheck(data.size <= MAX_FILE_BYTES && offset in data.indices, "Invalid upload range")
        val next = minOf(data.size, offset + if (managed) MANAGED_CHUNK_BYTES else DIRECT_CHUNK_BYTES)
        val base64 = RemoteWire.base64(data.copyOfRange(offset, next))
        val body = RemoteWire.encode(JsonValue.Object(linkedMapOf(
            "offset" to JsonValue.Number(offset.toLong()),
            "base64" to JsonValue.StringValue(base64),
        )))
        // Loopback RPC base64-wraps the JSON PUT body once more.
        if (managed) wireCheck(encodedBase64Length(body.size) <= MANAGED_ENCODED_REQUEST_BYTES)
        return Part(next, body)
    }

    fun createRequest(
        requestId: String,
        threadId: String?,
        cwd: String?,
        name: String,
        mimeType: String,
        size: Int,
        sha256: String,
    ): JsonValue.Object {
        validateSizes(listOf(size))
        wireCheck(requestId.matches(Regex("[A-Za-z0-9_-]{16,128}")), "Invalid upload request ID")
        wireCheck(name.isNotBlank() && name.length <= 180 && !name.startsWith('.') &&
            name.none { it == '/' || it == '\\' || it == '\u0000' }, "Invalid attachment filename")
        wireCheck(mimeType.length <= 200, "Invalid attachment MIME type")
        wireCheck(!threadId.isNullOrBlank() xor !cwd.isNullOrBlank(), "Expected exactly one upload scope")
        wireCheck(sha256.matches(Regex("[0-9a-fA-F]{64}")), "Invalid upload SHA-256")
        val scope = if (!threadId.isNullOrBlank()) "threadId" to JsonValue.StringValue(threadId)
            else "cwd" to JsonValue.StringValue(requireNotNull(cwd))
        return JsonValue.Object(mapOf(
            "requestId" to JsonValue.StringValue(requestId),
            scope,
            "name" to JsonValue.StringValue(name),
            "mimeType" to JsonValue.StringValue(mimeType),
            "size" to JsonValue.Number(size.toLong()),
            "sha256" to JsonValue.StringValue(sha256.lowercase()),
        ))
    }

    fun reference(uploadId: String): JsonValue.Object {
        validateUploadId(uploadId)
        return JsonValue.Object(mapOf("uploadId" to JsonValue.StringValue(uploadId)))
    }

    fun validateReceipt(
        value: JsonValue,
        expectedSize: Int,
        expectedOffset: Int,
        now: Instant,
        expectedId: String? = null,
    ): String {
        validateSizes(listOf(expectedSize))
        wireCheck(expectedOffset in 0..expectedSize)
        val id = value["id"]?.string ?: throw WireException("Missing upload ID")
        validateUploadId(id)
        wireCheck(expectedId == null || id == expectedId)
        wireCheck(RemoteWire.integer(value["size"]) == expectedSize.toLong())
        wireCheck(RemoteWire.integer(value["receivedBytes"]) == expectedOffset.toLong())
        val status = value["status"]?.string
        if (expectedOffset == expectedSize) {
            wireCheck(status == "complete" || status == "ready")
        } else {
            wireCheck(status == "uploading")
        }
        val expiresAt = parseWireInstant(value["expiresAt"]?.string ?: throw WireException("Missing upload expiry"))
        wireCheck(expiresAt > now && expiresAt <= now.plusSeconds(RECEIPT_TTL_SECONDS), "Invalid upload receipt expiry")
        return id
    }

    internal fun validateTurnAttachments(value: JsonValue?) {
        if (value == null) return
        val attachments = (value as? JsonValue.Array)?.values ?: throw WireException("Invalid attachments")
        wireCheck(attachments.size <= MAX_ATTACHMENTS)
        for (entry in attachments) {
            val fields = (entry as? JsonValue.Object)?.fields ?: throw WireException("Invalid attachment")
            wireCheck(fields.keys == setOf("uploadId"), "Turn attachments require an upload ID")
            validateUploadId(fields["uploadId"]?.string.orEmpty())
        }
    }

    private fun validateUploadId(id: String) {
        val uuid = try {
            UUID.fromString(id)
        } catch (_: IllegalArgumentException) {
            throw WireException("Invalid upload ID")
        }
        wireCheck(uuid.toString().equals(id, ignoreCase = true), "Invalid upload ID")
    }

    private fun encodedBase64Length(bytes: Int) = (bytes + 2) / 3 * 4
}

data class DownloadRange(val offset: Int, val length: Int, val ifMatch: String?)

data class DownloadRangeResponse(
    val status: Int,
    val etag: String?,
    val size: Int?,
    val offset: Int?,
    val eof: Boolean?,
    val bytes: ByteArray,
) {
    companion object {
        fun decode(status: Int, headers: Map<String, String>, bytes: ByteArray): DownloadRangeResponse {
            val normalized = headers.mapKeys { it.key.lowercase() }
            wireCheck(normalized.size == headers.size, "Ambiguous download response headers")
            return DownloadRangeResponse(
                status,
                normalized["etag"],
                normalized["x-opl-file-size"]?.toIntOrNull(),
                normalized["x-opl-file-offset"]?.toIntOrNull(),
                normalized["x-opl-file-eof"]?.toBooleanStrictOrNull(),
                bytes,
            )
        }
    }
}

class DownloadChangedException : IOException("Workspace file changed during download")

/** Owns a temporary file until the full, version-stable ranged download is available. */
class RangedDownloadTracker(directory: Path) : AutoCloseable {
    private enum class State { OPEN, COMPLETE, ABORTED }

    private val file = Files.createTempFile(directory, "opl-link-", ".part")
    private val output = try {
        Files.newOutputStream(file)
    } catch (error: Exception) {
        Files.deleteIfExists(file)
        throw error
    }
    private var state = State.OPEN
    private var offset = 0
    private var etag: String? = null
    private var expectedSize: Int? = null

    fun nextRange(): DownloadRange {
        check(state == State.OPEN)
        return DownloadRange(offset, CHUNK_BYTES, etag)
    }

    fun accept(response: DownloadRangeResponse): Path? {
        check(state == State.OPEN)
        try {
            if (response.status == 412) throw DownloadChangedException()
            val size = response.size ?: throw WireException("Missing download size")
            val version = response.etag?.takeIf { it.isNotBlank() && it.none(Char::isISOControl) }
                ?: throw WireException("Missing download ETag")
            wireCheck(response.status in 200..299 && size in 0..MAX_BYTES)
            if (etag != null && etag != version) throw DownloadChangedException()
            wireCheck(expectedSize == null || expectedSize == size)
            wireCheck(response.offset == offset && response.bytes.size <= minOf(CHUNK_BYTES, size - offset))
            val next = offset + response.bytes.size
            wireCheck(response.eof == (next == size) && (next == size || response.bytes.isNotEmpty()))
            output.write(response.bytes)
            offset = next
            etag = version
            expectedSize = size
            if (response.eof != true) return null
            output.close()
            state = State.COMPLETE
            return file
        } catch (error: Exception) {
            try {
                close()
            } catch (cleanup: Exception) {
                error.addSuppressed(cleanup)
            }
            throw error
        }
    }

    override fun close() {
        if (state != State.OPEN) return
        state = State.ABORTED
        try {
            output.close()
        } finally {
            Files.deleteIfExists(file)
        }
    }

    companion object {
        const val CHUNK_BYTES = 512 * 1024
        const val MAX_BYTES = 256 * 1024 * 1024
    }
}
