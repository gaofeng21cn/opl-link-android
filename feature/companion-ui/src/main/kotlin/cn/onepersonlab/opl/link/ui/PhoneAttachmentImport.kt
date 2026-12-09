package cn.onepersonlab.opl.link.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Displays an explicit review step for Android shares. The sender cannot select
 * a destination, so importing never transmits data or writes the host thread.
 */
@Composable
fun PhoneAttachmentImport(
    intent: Intent?,
    targetLabel: String?,
    selected: List<PhoneAttachment>,
    onImport: (String, List<PhoneAttachment>) -> Unit,
    onDismiss: () -> Unit,
) {
    val action = intent?.action
    if (intent == null || action !in setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) return
    if (targetLabel.isNullOrBlank()) {
        val dismiss by rememberUpdatedState(onDismiss)
        var open by remember(intent) { mutableStateOf(true) }
        if (!open) return
        AlertDialog(
            onDismissRequest = { open = false; dismiss() },
            title = { Text("请先选择设备与对话") },
            text = { Text("请先在左侧或上方选择目标设备并打开可写对话，然后再将分享内容加入消息草稿。") },
            confirmButton = {
                TextButton(onClick = { open = false; dismiss() }) { Text("知道了") }
            },
        )
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestSelected by rememberUpdatedState(selected)
    val latestImport by rememberUpdatedState(onImport)
    val dismiss by rememberUpdatedState(onDismiss)
    var open by remember(intent) { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val uris = remember(intent) {
        buildList {
            if (action == Intent.ACTION_SEND) {
                val single = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    else @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
                single?.let(::add)
            } else {
                val shared = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                    else @Suppress("DEPRECATION") (intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))
                shared.orEmpty().forEach(::add)
            }
            intent.clipData?.let { clip ->
                for (index in 0 until clip.itemCount) clip.getItemAt(index).uri?.let(::add)
            }
        }.distinct().take(UploadLimit)
    }
    val text = remember(intent) {
        intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }.orEmpty()
    }
    if (!open) return

    AlertDialog(
        onDismissRequest = { if (!busy) { open = false; dismiss() } },
        title = { Text("加入当前消息草稿") },
        text = {
            Column {
                Text(targetLabel)
                if (text.isNotBlank()) Text(text.take(500), maxLines = 5)
                uris.forEach { uri -> Text(context.contentResolver.getType(uri) ?: "共享文件") }
                if (uris.isEmpty() && text.isBlank()) Text("分享内容为空")
                if (busy) LinearProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && (text.isNotBlank() || uris.isNotEmpty()) && latestSelected.size + uris.size <= UploadLimit,
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val files = withContext(Dispatchers.IO) {
                                uris.map { uri ->
                                    val isPhoto = context.contentResolver.getType(uri)?.startsWith("image/") == true
                                    readPhoneAttachment(context, uri, isPhoto)
                                }
                            }
                            require(latestSelected.size + files.size <= UploadLimit) { "当前草稿最多添加 5 个文件" }
                            require((latestSelected + files).distinctBy { it.name }.size == latestSelected.size + files.size) {
                                "附件包含同名文件，请重命名后再添加"
                            }
                            latestImport(text, latestSelected + files)
                            open = false
                            dismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = (failure as? IllegalArgumentException)?.message
                                ?.takeIf { it in setOf("单个附件最多 10 MiB", "照片文件过大", "附件为空", "当前草稿最多添加 5 个文件", "附件包含同名文件，请重命名后再添加") }
                                ?: "无法读取分享内容，请从系统文件选择器重新添加"
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text("加入草稿") }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = { open = false; dismiss() }) { Text("取消") }
        },
    )
}

private const val UploadLimit = 5
