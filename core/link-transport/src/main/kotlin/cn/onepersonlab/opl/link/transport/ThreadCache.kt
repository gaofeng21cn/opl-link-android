package cn.onepersonlab.opl.link.transport

import android.content.Context
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.MessageDigest

/** A disposable encrypted projection. The online Host owns revisions and write permissions. */
class ThreadCache internal constructor(
    private val root: File,
    private val encrypt: (String, ByteArray) -> ByteArray,
    private val decrypt: (String, ByteArray) -> ByteArray,
    private val maxBytes: Int = 50 * 1024 * 1024,
    private val maxThreads: Int = 100,
) {
    internal constructor(context: Context, vault: LinkVault) : this(
        File(context.cacheDir, "link-thread-cache-v1"), vault::encrypt, vault::decrypt,
    )

    // A new Activity may construct another repository while the old IO job is finishing.
    // Share revocation epochs and atomic disk operations across those instances.
    private companion object {
        val epochs = HashMap<File, Any>()
        var lastTouch = 0L
        fun touch(file: File) {
            lastTouch = maxOf(System.currentTimeMillis(), lastTouch + 1)
            file.setLastModified(lastTouch)
        }
    }

    fun owner(hostKey: String): HostThreadCache = synchronized(epochs) {
        require(hostKey.isNotBlank())
        val directory = File(root, digest(hostKey))
        HostThreadCache(this, directory, epochs.getOrPut(directory) { Any() })
    }

    fun clear(hostKey: String) = synchronized(epochs) {
        val directory = File(root, digest(hostKey))
        epochs.remove(directory)
        if (directory.exists() && !directory.deleteRecursively()) throw IOException("无法清理设备的阅读缓存")
    }

    internal fun isCurrent(directory: File, epoch: Any): Boolean = synchronized(epochs) { epochs[directory] === epoch }

    internal fun read(directory: File, epoch: Any, name: String): JsonValue? = synchronized(epochs) {
        if (epochs[directory] !== epoch) return null
        val file = File(directory, name)
        if (!file.isFile || file.length() !in 1L..maxBytes.toLong()) return null
        try {
            val aad = "link-thread-cache.v1/${directory.name}/$name"
            val value = RemoteWire.decode(decrypt(aad, file.readBytes()), maximum = maxBytes)
            touch(file)
            value
        } catch (_: IOException) { null }
          catch (_: GeneralSecurityException) { null }
          catch (_: IllegalArgumentException) { null }
    }

    internal fun write(directory: File, epoch: Any, name: String, value: JsonValue) = synchronized(epochs) {
        if (epochs[directory] !== epoch) throw IOException("设备连接已变化")
        try {
            val bytes = RemoteWire.encode(value, maximum = maxBytes)
            val aad = "link-thread-cache.v1/${directory.name}/$name"
            val encrypted = encrypt(aad, bytes)
            if (encrypted.size > maxBytes) return
            Files.createDirectories(directory.toPath())
            val target = File(directory, name)
            // Fixed temporary name, guarded by the cache lock, also replaces an interrupted write.
            val staging = File(directory, "write.tmp")
            try {
                staging.writeBytes(encrypted)
                Files.move(staging.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally { staging.delete() }
            touch(target)
            evict()
        } catch (_: IOException) {
            // A live result remains usable when the disposable cache is full or unavailable.
        } catch (_: GeneralSecurityException) {
            // Device key unavailable.
        } catch (_: IllegalArgumentException) {
            // Wire-size limit.
        }
    }

    private fun evict() {
        val files = root.listFiles().orEmpty().flatMap { it.listFiles().orEmpty().asList() }
            .filter { it.isFile && it.name.endsWith(".cache") }.sortedBy(File::lastModified)
        var threads = files.count { it.name != DIRECTORY_FILE }
        var bytes = files.sumOf(File::length)
        for (file in files) {
            val thread = file.name != DIRECTORY_FILE
            if (bytes <= maxBytes && (!thread || threads <= maxThreads)) continue
            val size = file.length()
            if (file.delete()) {
                bytes -= size
                if (thread) threads--
            }
        }
    }
}

private const val DIRECTORY_FILE = "directory.cache"

private fun digest(text: String): String =
    RemoteWire.base64Url(MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)))

class HostThreadCache internal constructor(
    private val cache: ThreadCache,
    private val directory: File,
    private val epoch: Any,
) {
    fun directory(): JsonValue? = cache.read(directory, epoch, DIRECTORY_FILE)
    fun saveDirectory(result: JsonValue) = cache.write(directory, epoch, DIRECTORY_FILE, result)

    fun thread(harnessId: String, threadId: String): JsonValue.Object? =
        cache.read(directory, epoch, name(harnessId, threadId)) as? JsonValue.Object

    @Synchronized
    fun refresh(
        harnessId: String, threadId: String, previous: JsonValue.Object?, legacyStudio: Boolean,
        windowed: Boolean = !legacyStudio, read: (JsonValue.Object) -> JsonValue,
    ): JsonValue.Object {
        requireCurrent()
        val window = ThreadCacheWindow(harnessId, threadId, legacyStudio, windowed)
        val value = window.refresh(previous, read)
        cache.write(directory, epoch, name(harnessId, threadId), value)
        return value
    }

    @Synchronized
    fun older(
        harnessId: String, threadId: String, previous: JsonValue.Object?, legacyStudio: Boolean,
        windowed: Boolean = !legacyStudio, read: (JsonValue.Object) -> JsonValue,
    ): JsonValue.Object {
        requireCurrent()
        val window = ThreadCacheWindow(harnessId, threadId, legacyStudio, windowed)
        val value = window.older(previous, read)
        cache.write(directory, epoch, name(harnessId, threadId), value)
        return value
    }

    private fun requireCurrent() {
        if (!cache.isCurrent(directory, epoch)) throw IOException("设备连接已变化")
    }

    private fun name(harnessId: String, threadId: String): String {
        require(harnessId.isNotBlank() && threadId.isNotBlank())
        return "${digest(harnessId)}.${digest(threadId)}.cache"
    }
}
