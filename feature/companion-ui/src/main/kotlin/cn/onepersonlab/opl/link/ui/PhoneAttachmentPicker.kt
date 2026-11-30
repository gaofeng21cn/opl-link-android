package cn.onepersonlab.opl.link.ui

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import cn.onepersonlab.opl.link.protocol.UploadPlanner
import cn.onepersonlab.opl.link.transport.LinkAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

typealias PhoneAttachment = LinkAttachment

internal fun readPhoneAttachment(context: Context, uri: Uri, photo: Boolean): PhoneAttachment {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "请选择系统文件或照片" }
    val resolver = context.contentResolver
    var filename = if (photo) "照片" else "附件"
    var sourceSize: Long? = null
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
        if (it.moveToFirst()) {
            val name = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (name >= 0) filename = it.getString(name) ?: filename
            val size = it.getColumnIndex(OpenableColumns.SIZE)
            if (size >= 0 && !it.isNull(size)) sourceSize = it.getLong(size)
        }
    }
    filename = filename.replace(Regex("""[/\\:\p{Cntrl}]"""), "_").trimStart('.').take(176).ifBlank { "附件" }
    val mime = resolver.getType(uri)?.substringBefore(';')
        ?.takeIf { it.matches(Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+")) && it.length <= 160 }
        ?: "application/octet-stream"
    if (photo && mime.startsWith("image/")) {
        require(sourceSize == null || sourceSize <= MAX_SOURCE_IMAGE_BYTES) { "照片文件过大" }
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val largest = maxOf(info.size.width, info.size.height)
            if (largest > 2560) {
                val scale = 2560.0 / largest
                decoder.setTargetSize(maxOf(1, (info.size.width * scale).toInt()), maxOf(1, (info.size.height * scale).toInt()))
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        try {
            val output = ByteArrayOutputStream()
            require(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)) { "照片转码失败" }
            UploadPlanner.validateSizes(listOf(output.size()))
            return LinkAttachment(filename.substringBeforeLast('.', filename) + ".jpg", "image/jpeg", output.toByteArray())
        } finally {
            bitmap.recycle()
        }
    }
    require(sourceSize == null || sourceSize <= UploadPlanner.MAX_FILE_BYTES) { "单个附件最多 10 MiB" }
    val bytes = requireNotNull(resolver.openInputStream(uri)) { "无法读取此文件" }.use { input ->
        val buffer = ByteArray(16 * 1024)
        val output = ByteArrayOutputStream()
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            require(output.size() + read <= UploadPlanner.MAX_FILE_BYTES) { "单个附件最多 10 MiB" }
            output.write(buffer, 0, read)
        }
        output.toByteArray()
    }
    require(bytes.isNotEmpty()) { "附件为空" }
    return LinkAttachment(filename, mime, bytes)
}

private const val MAX_SOURCE_IMAGE_BYTES = 64L * 1024 * 1024

@Composable
fun PhoneAttachmentPicker(selected: List<PhoneAttachment>, onChange: (List<PhoneAttachment>) -> Unit, enabled: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(selected)
    val update by rememberUpdatedState(onChange)
    val active by rememberUpdatedState(enabled)
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    fun add(uri: Uri?, photo: Boolean) {
        if (uri == null || !active) return
        scope.launch {
            loading = true
            message = null
            try {
                val attachment = withContext(Dispatchers.IO) { readPhoneAttachment(context, uri, photo) }
                if (!active) return@launch
                require(latest.size < UploadPlanner.MAX_ATTACHMENTS) { "每条消息最多 5 个附件" }
                require(latest.none { it.name == attachment.name }) { "已选择同名附件" }
                update(latest + attachment)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                message = (error as? IllegalArgumentException)?.message?.takeIf { it in setOf("单个附件最多 10 MiB", "附件为空", "照片文件过大", "已选择同名附件", "每条消息最多 5 个附件") }
                    ?: "读取失败，请重新选择附件"
            } finally { loading = false }
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { add(it, false) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { add(it, true) }
    val canPick = enabled && !loading && selected.size < UploadPlanner.MAX_ATTACHMENTS
    Column {
        Row {
            TextButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = canPick) { Text("添加文件") }
            TextButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = canPick) { Text("添加照片") }
        }
        selected.forEach { attachment ->
            TextButton(onClick = { update(latest - attachment) }, enabled = enabled && !loading) { Text("移除 · " + attachment.name) }
        }
        if (loading) Text("正在读取附件…")
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
