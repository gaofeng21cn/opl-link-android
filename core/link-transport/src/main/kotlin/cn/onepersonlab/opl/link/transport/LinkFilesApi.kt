package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.*
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

class LinkAttachment(val name: String, val mimeType: String, val bytes: ByteArray)

private fun LinkResponse.receipt(): JsonValue {
    if (status !in 200..299) throw IOException("设备拒绝了文件传输（HTTP $status）")
    return RemoteWire.decode(body, 64 * 1024)
}

fun HostConnection.uploadAttachments(
    harnessId: String,
    threadId: String?,
    cwd: String?,
    attachments: List<LinkAttachment>,
): JsonValue.Array {
    UploadPlanner.validateSizes(attachments.map { it.bytes.size })
    require(attachments.distinctBy { it.name }.size == attachments.size) { "请为附件选择不同的文件名" }
    val harness = capabilities.harnesses.single { it.id == harnessId }
    require(harness.supports(LinkInvokeMethod.startTurn)) { "这个执行器不接受附件" }
    val uploadThreadId = threadId?.takeIf(String::isNotBlank)
    val uploadCwd = cwd.takeIf { uploadThreadId == null }
    val receipts = mutableListOf<JsonValue>()
    val ids = mutableListOf<String>()
    try {
        for (attachment in attachments) {
            val digest = MessageDigest.getInstance("SHA-256").digest(attachment.bytes).joinToString("") { "%02x".format(it) }
            val metadata = UploadPlanner.createRequest(UUID.randomUUID().toString(), uploadThreadId, uploadCwd, attachment.name,
                attachment.mimeType, attachment.bytes.size, digest)
            val fields = if (capabilities.legacyStudio) metadata else JsonValue.Object(metadata.fields + ("harnessId" to str(harnessId)))
            val headers = mapOf("content-type" to "application/json")
            val created = exchange("uploads", "POST", RemoteWire.encode(fields), headers, 64 * 1024).receipt()
            val size = attachment.bytes.size
            val id = UploadPlanner.validateReceipt(created, size, 0, Instant.now())
            ids.add(id)
            var offset = 0
            while (offset < size) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val part = UploadPlanner.part(attachment.bytes, offset, managed = true)
                val receipt = exchange("uploads/$id", "PUT", part.jsonBody, headers, 64 * 1024).receipt()
                UploadPlanner.validateReceipt(receipt, size, part.nextOffset, Instant.now(), id)
                offset = part.nextOffset
            }
            receipts.add(UploadPlanner.reference(id))
        }
        return JsonValue.Array(receipts)
    } catch (error: Exception) {
        // A failed batch never reaches startTurn. Known receipts are disposable.
        for (id in ids) runCatching { exchange("uploads/$id", "DELETE", maximum = 64 * 1024) }
        throw error
    }
}

fun HostConnection.removeUploads(references: JsonValue?) {
    val items = (references as? JsonValue.Array)?.values ?: return
    for (item in items) {
        val id = item["uploadId"]?.string ?: continue
        runCatching { exchange("uploads/$id", "DELETE", maximum = 64 * 1024) }
    }
}

private const val EXPORTED_FILE_RETENTION_MILLIS = 24 * 60 * 60 * 1000L

data class LinkWorkspaceEntry(val name: String, val path: String, val directory: Boolean)
data class LinkWorkspaceListing(val entries: List<LinkWorkspaceEntry>, val truncated: Boolean)
data class LinkWorkspacePreview(val text: String?, val truncated: Boolean)
data class LinkWorkspaceGitFile(val path: String, val status: String, val deleted: Boolean)
data class LinkWorkspaceGitStatus(
    val available: Boolean,
    val reason: String? = null,
    val branch: String = "",
    val files: List<LinkWorkspaceGitFile> = emptyList(),
    val unstagedDiff: String = "",
    val stagedDiff: String = "",
)

private fun HostConnection.workspacePayload(thread: CanonicalThread, relativePath: String) = obj(
    "harnessId" to thread.harnessId.takeUnless { capabilities.legacyStudio }?.let(::str),
    "threadId" to str(thread.canonicalThreadId),
    "relativePath" to str(relativePath),
)

private fun workspacePath(path: String): Boolean = path.isNotBlank() && path.length <= 4096 &&
    path.split('/').all { it.isNotEmpty() && it != "." && it != ".." && it.none { c -> c == '\\' || c.isISOControl() } }

fun HostConnection.listWorkspace(thread: CanonicalThread, path: String): LinkWorkspaceListing {
    require(path.isEmpty() || workspacePath(path))
    val result = invoke(LinkInvokeMethod.listThreadWorkspace, workspacePayload(thread, path))
    require(result.text("schema") == "opl_thread_workspace_listing.v1" && result.text("threadId") == thread.canonicalThreadId &&
        result.text("relativePath") == path)
    val entries = requireNotNull(result["entries"]).items().mapNotNull { row ->
        val name = row.text("name")
        val relative = row.text("relativePath")
        val kind = row.text("kind")
        val expected = if (path.isEmpty()) name else "$path/$name"
        if (kind !in setOf("file", "directory") || !workspacePath(relative) || '/' in name || relative != expected) null
        else LinkWorkspaceEntry(name, relative, kind == "directory")
    }
    return LinkWorkspaceListing(entries, result["truncated"]?.boolean == true)
}

fun HostConnection.previewWorkspace(thread: CanonicalThread, path: String): LinkWorkspacePreview {
    require(workspacePath(path))
    val result = invoke(LinkInvokeMethod.readThreadWorkspaceFile, workspacePayload(thread, path))
    require(result.text("schema") == "opl_thread_workspace_file.v1" && result.text("threadId") == thread.canonicalThreadId &&
        result.text("relativePath") == path)
    val binary = result["binary"]?.boolean == true || result["encoding"]?.string == "binary"
    val text = if (binary) null else result.text("content")
    return LinkWorkspacePreview(text, result["truncated"]?.boolean == true)
}

fun HostConnection.readWorkspaceGit(thread: CanonicalThread): LinkWorkspaceGitStatus {
    val result = invoke(LinkInvokeMethod.readThreadWorkspaceGit, workspacePayload(thread, ""))
    val available = result["status"]?.string != "unavailable"
    val reason = result["reason"]?.string?.takeIf { it.isNotBlank() }
    if (!available) return LinkWorkspaceGitStatus(available = false, reason = reason)
    val branch = result["branch"]?.string?.takeIf { it.isNotBlank() } ?: "HEAD"
    val files = (result["files"] as? JsonValue.Array)?.values.orEmpty().mapNotNull { row ->
        val path = row["path"]?.string?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val index = row["index"]?.string.orEmpty()
        val workingTree = row["workingTree"]?.string.orEmpty()
        val code = (index + workingTree).trim().ifEmpty { "M" }
        LinkWorkspaceGitFile(path = path, status = code, deleted = index == "D" || workingTree == "D")
    }
    return LinkWorkspaceGitStatus(
        available = true,
        reason = reason,
        branch = branch,
        files = files,
        unstagedDiff = result["unstagedDiff"]?.string.orEmpty(),
        stagedDiff = result["stagedDiff"]?.string.orEmpty(),
    )
}

fun HostConnection.downloadWorkspace(thread: CanonicalThread, path: String, directory: File): File {
    require(workspacePath(path))
    val query = workspacePayload(thread, path).fields.entries.joinToString("&") { (key, value) ->
        key + "=" + URLEncoder.encode(requireNotNull(value.string), "UTF-8").replace("+", "%20")
    }
    Files.createDirectories(directory.toPath())
    val expiry = System.currentTimeMillis() - EXPORTED_FILE_RETENTION_MILLIS
    directory.listFiles()?.filter { it.isDirectory && it.name.startsWith("export-") && it.lastModified() < expiry }
        ?.forEach { it.deleteRecursively() }
    val subdirectory = Files.createTempDirectory(directory.toPath(), "export-")
    try {
        RangedDownloadTracker(subdirectory).use { tracker ->
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val range = tracker.nextRange()
                val headers = range.ifMatch?.let { mapOf("if-match" to it) }.orEmpty()
                val response = exchange("download?$query&offset=${range.offset}&length=${range.length}",
                    headers = headers, maximum = range.length)
                val completed = tracker.accept(DownloadRangeResponse.decode(response.status, response.headers, response.body))
                if (completed != null) return Files.move(completed, subdirectory.resolve(path.substringAfterLast('/'))).toFile()
            }
        }
    } catch (error: Exception) {
        subdirectory.toFile().deleteRecursively()
        throw error
    }
}
