package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class ThreadCacheTest {
    @Test fun cacheEncryptsEveryHostAndHarnessBucketAndEvictsLeastRecentlyUsedThreads() {
        val temp = Files.createTempDirectory("link-cache-test").toFile()
        try {
            val cache = ThreadCache(temp, ::seal, ::open, maxBytes = 1_000_000, maxThreads = 2)
            val computerA = cache.owner("server|scope|host-a")
            val computerB = cache.owner("server|scope|host-b")
            val snapshot = obj("id" to str("same"), "turns" to JsonValue.Array(emptyList()), "secret" to str("private message"))
            computerA.refresh("codex", "same", null, false) { snapshot }
            assertEquals(snapshot, computerA.thread("codex", "same"))
            assertNull(computerA.thread("dsh", "same"))
            assertNull(computerB.thread("codex", "same"))

            val entry = temp.walkTopDown().first { it.isFile }
            assertFalse(entry.readBytes().toString(Charsets.UTF_8).contains("private message"))

            computerB.refresh("codex", "same", null, false) { snapshot }
            assertEquals(snapshot, computerB.thread("codex", "same"))
            computerA.refresh("codex", "second", null, false) { snapshot.copy(fields = snapshot.fields + ("id" to str("second"))) }
            assertNull(computerA.thread("codex", "same"))
            assertNotNull(computerA.thread("codex", "second"))
            assertNotNull(computerB.thread("codex", "same"))
        } finally { temp.deleteRecursively() }
    }

    @Test fun clearRevokesOldCacheHandlesSoLateReadsCannotRecreateClearedFiles() {
        val temp = Files.createTempDirectory("link-cache-clear-test").toFile()
        try {
            val cache = ThreadCache(temp, ::seal, ::open)
            val old = cache.owner("host")
            val snapshot = obj("id" to str("thread"), "turns" to JsonValue.Array(emptyList()))
            old.refresh("codex", "thread", null, false) { snapshot }
            cache.clear("host")
            val fresh = cache.owner("host")
            assertNull(fresh.thread("codex", "thread"))
            assertNull(old.thread("codex", "thread"))
            try {
                old.refresh("codex", "thread", null, false) { snapshot }
                fail("cleared cache handle wrote a stale snapshot")
            } catch (_: java.io.IOException) { }
            assertTrue(temp.listFiles()?.isEmpty() == true)
        } finally { temp.deleteRecursively() }
    }

    @Test fun failedHostReadLeavesTheExistingOfflineProjectionAvailable() {
        val temp = Files.createTempDirectory("link-cache-read-test").toFile()
        try {
            val cache = ThreadCache(temp, ::seal, ::open)
            val owner = cache.owner("host")
            val snapshot = obj("id" to str("thread"), "turns" to JsonValue.Array(emptyList()))
            owner.refresh("codex", "thread", null, false) { snapshot }
            try { owner.refresh("codex", "thread", owner.thread("codex", "thread"), false) { error("offline") } }
            catch (_: IllegalStateException) { }
            assertEquals(snapshot, owner.thread("codex", "thread"))
        } finally { temp.deleteRecursively() }
    }

    private fun seal(aad: String, plain: ByteArray) = aad.encodeToByteArray() + byteArrayOf(0) + plain.map { (it.toInt() xor 0x5a).toByte() }
    private fun open(aad: String, sealed: ByteArray): ByteArray {
        val marker = aad.encodeToByteArray() + byteArrayOf(0)
        require(sealed.take(marker.size) == marker.toList().map { it })
        return sealed.copyOfRange(marker.size, sealed.size).map { (it.toInt() xor 0x5a).toByte() }.toByteArray()
    }
}
