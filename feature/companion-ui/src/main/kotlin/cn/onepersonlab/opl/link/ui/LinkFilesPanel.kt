package cn.onepersonlab.opl.link.ui

import android.content.Intent
import android.webkit.MimeTypeMap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.transport.HostConnection
import cn.onepersonlab.opl.link.transport.LinkWorkspaceEntry
import cn.onepersonlab.opl.link.transport.downloadWorkspace
import cn.onepersonlab.opl.link.transport.listWorkspace
import cn.onepersonlab.opl.link.transport.previewWorkspace
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class Downloaded(val file: File)

@Composable
fun LinkFilesButton(connection: HostConnection, thread: CanonicalThread) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val features = connection.capabilities.harnesses.singleOrNull { it.id == thread.harnessId }
    val canRead = features?.let {
        it.supports(LinkInvokeMethod.listThreadWorkspace, thread) &&
            it.supports(LinkInvokeMethod.readThreadWorkspaceFile, thread)
    } == true
    val canDownload = connection.capabilities.legacyStudio || features?.let { "download" in it.capabilities } == true
    if (!canRead) return
    var open by remember { mutableStateOf(false) }
    var folder by remember(thread.harnessId, thread.canonicalThreadId) { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<LinkWorkspaceEntry>>(emptyList()) }
    var selected by remember { mutableStateOf<LinkWorkspaceEntry?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var downloaded by remember { mutableStateOf<Downloaded?>(null) }
    var busy by remember { mutableStateOf(false) }
    val savePicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
        val item = downloaded
        if (uri == null && item != null) {
            item.file.parentFile?.deleteRecursively()
            downloaded = null
        }
        if (uri != null && item != null) scope.launch {
            busy = true
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w")!!.use { output -> item.file.inputStream().use { it.copyTo(output) } }
                }
                item.file.parentFile?.deleteRecursively()
                downloaded = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "保存失败，请重试" }
            finally { busy = false }
        }
    }
    fun load(path: String) {
        folder = path
        entries = emptyList()
        selected = null
        preview = null
        error = null
        busy = true
        scope.launch {
            try { entries = withContext(Dispatchers.IO) { connection.listWorkspace(thread, path).entries } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "无法读取工作区" }
            finally { busy = false }
        }
    }
    fun previewFile(entry: LinkWorkspaceEntry) {
        selected = entry
        preview = null
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { connection.previewWorkspace(thread, entry.path) }
                preview = result.text ?: "此文件不适合文字预览，可以保存或分享。"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "无法预览此文件" }
            finally { busy = false }
        }
    }
    fun downloadFile(entry: LinkWorkspaceEntry, share: Boolean) {
        busy = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    connection.downloadWorkspace(thread, entry.path, File(context.cacheDir, "shared-workspace"))
                }
                if (share) {
                    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", result)
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(result.extension.lowercase()) ?: "application/octet-stream"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, "分享文件"))
                    // External receivers may open the URI after the chooser returns.
                } else {
                    downloaded = Downloaded(result)
                    savePicker.launch(result.name)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "下载失败，文件可能已更改，请重新打开" }
            finally { busy = false }
        }
    }

    TextButton(onClick = { open = true; load("") }) { Text("工作区文件") }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text("工作区") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(thread.projectLabel)
                if (folder.isNotEmpty()) TextButton(onClick = { load(folder.substringBeforeLast('/', "")) }) { Text("返回上一级") }
                entries.forEach { entry ->
                    if (entry.directory) TextButton(onClick = { load(entry.path) }) { Text("文件夹 · " + entry.name) }
                    else Column(Modifier.fillMaxWidth().clickable(enabled = !busy) { previewFile(entry) }.padding(vertical = 4.dp)) {
                        Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                        if (selected?.path == entry.path) {
                            preview?.let { Text(it, maxLines = 20) }
                            Row {
                                if (canDownload) {
                                    TextButton(onClick = { downloadFile(entry, false) }, enabled = !busy) { Text("保存") }
                                    TextButton(onClick = { downloadFile(entry, true) }, enabled = !busy) { Text("分享") }
                                }
                            }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }, enabled = !busy) { Text("完成") } },
    )
}
