package cn.onepersonlab.opl.link.ui

import android.content.Intent
import android.webkit.MimeTypeMap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.protocol.ThreadArtifactRef
import cn.onepersonlab.opl.link.transport.HostConnection
import cn.onepersonlab.opl.link.transport.LinkWorkspaceEntry
import cn.onepersonlab.opl.link.transport.LinkWorkspaceGitStatus
import cn.onepersonlab.opl.link.transport.downloadWorkspace
import cn.onepersonlab.opl.link.transport.listWorkspace
import cn.onepersonlab.opl.link.transport.previewWorkspace
import cn.onepersonlab.opl.link.transport.readWorkspaceGit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class Downloaded(val file: File)

@Composable
fun LinkFilesButton(connection: HostConnection, thread: CanonicalThread) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val features = connection.capabilities.harnesses.singleOrNull { it.id == thread.harnessId }
    val canRead = features?.let {
        it.supports(LinkInvokeMethod.listThreadWorkspace, thread) &&
            it.supports(LinkInvokeMethod.readThreadWorkspaceFile, thread)
    } == true
    val canGit = features?.supports(LinkInvokeMethod.readThreadWorkspaceGit, thread) == true
    val canDownload = connection.capabilities.legacyStudio || features?.let { "download" in it.capabilities } == true
    val artifacts = remember(thread.snapshot) { thread.artifacts() }
    if (!canRead && !canGit && artifacts.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var tab by remember(thread.harnessId, thread.canonicalThreadId) {
        mutableStateOf(
            when {
                canRead -> "files"
                canGit -> "git"
                else -> "artifacts"
            },
        )
    }
    var folder by remember(thread.harnessId, thread.canonicalThreadId) { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<LinkWorkspaceEntry>>(emptyList()) }
    var selected by remember { mutableStateOf<LinkWorkspaceEntry?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    var gitStatus by remember(thread.harnessId, thread.canonicalThreadId) { mutableStateOf<LinkWorkspaceGitStatus?>(null) }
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

    fun loadGit() {
        if (!canGit) return
        error = null
        busy = true
        scope.launch {
            try { gitStatus = withContext(Dispatchers.IO) { connection.readWorkspaceGit(thread) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "无法读取 Git 状态" }
            finally { busy = false }
        }
    }

    TextButton(onClick = {
        open = true
        if (tab == "git" || !canRead) {
            tab = "git"
            loadGit()
        } else {
            load("")
        }
    }) { Text("工作区") }
    if (open) AlertDialog(
        onDismissRequest = { if (!busy) open = false },
        title = { Text("工作区") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(thread.projectLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val tabCount = (if (canRead) 1 else 0) + (if (canGit) 1 else 0) + 1
                if (tabCount > 1) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canRead) {
                            FilterChip(
                                selected = tab == "files",
                                onClick = {
                                    tab = "files"
                                    if (entries.isEmpty() && error == null) load(folder)
                                },
                                label = { Text("文件") },
                            )
                        }
                        if (canGit) {
                            FilterChip(
                                selected = tab == "git",
                                onClick = {
                                    tab = "git"
                                    loadGit()
                                },
                                label = { Text("Git 变更") },
                            )
                        }
                        FilterChip(
                            selected = tab == "artifacts",
                            onClick = { tab = "artifacts" },
                            label = { Text("产出物（${artifacts.size}）") },
                        )
                    }
                }
                if (tab == "files" && canRead) {
                    if (folder.isNotEmpty()) TextButton(onClick = { load(folder.substringBeforeLast('/', "")) }) { Text("返回上一级") }
                    entries.forEach { entry ->
                        if (entry.directory) TextButton(onClick = { load(entry.path) }) { Text("文件夹 · " + entry.name) }
                        else Column(Modifier.fillMaxWidth().clickable(enabled = !busy) { previewFile(entry) }.padding(vertical = 4.dp)) {
                            Text(entry.name, style = MaterialTheme.typography.bodyLarge)
                            if (selected?.path == entry.path) {
                                preview?.let { content ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    ) {
                                        SelectionContainer {
                                            Text(
                                                content,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(max = 260.dp)
                                                    .verticalScroll(rememberScrollState())
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(10.dp),
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.bodySmall,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(onClick = { clipboard.setText(AnnotatedString(content)) }) { Text("复制") }
                                        if (canDownload) {
                                            TextButton(onClick = { downloadFile(entry, false) }, enabled = !busy) { Text("保存") }
                                            TextButton(onClick = { downloadFile(entry, true) }, enabled = !busy) { Text("分享") }
                                        }
                                    }
                                }
                                if (preview == null && canDownload) {
                                    Row {
                                        TextButton(onClick = { downloadFile(entry, false) }, enabled = !busy) { Text("保存") }
                                        TextButton(onClick = { downloadFile(entry, true) }, enabled = !busy) { Text("分享") }
                                    }
                                }
                            }
                        }
                    }
                } else if (tab == "git" && canGit) {
                    val git = gitStatus
                    when {
                        git == null && busy -> Text("正在同步 Git 状态…", style = MaterialTheme.typography.bodySmall)
                        git == null -> Text("暂无 Git 状态信息。", style = MaterialTheme.typography.bodySmall)
                        !git.available -> Text(git.reason ?: "当前目录不是 Git 仓库。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                    Text(
                                        "分支：${git.branch}",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                                Text("${git.files.size} 处改动", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (git.files.isEmpty() && git.unstagedDiff.isBlank() && git.stagedDiff.isBlank()) {
                                Text("当前工作区干净，暂无未提交改动。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            git.files.forEach { f ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .let { base ->
                                            if (canRead && !f.deleted) base.clickable(enabled = !busy) {
                                                tab = "files"
                                                previewFile(LinkWorkspaceEntry(f.path.substringAfterLast('/'), f.path, false))
                                            } else base
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(f.path, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Text(f.status, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                            listOf("未暂存差异" to git.unstagedDiff, "已暂存差异" to git.stagedDiff).forEach { (diffLabel, diffText) ->
                                if (diffText.isNotBlank()) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(diffLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        TextButton(onClick = { clipboard.setText(AnnotatedString(diffText)) }) { Text("复制 Diff") }
                                    }
                                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                                        val isDark = MaterialTheme.colorScheme.background.red < 0.2f
                                        val coloredDiff = remember(diffText, isDark) {
                                            formatUnifiedDiff(
                                                diffText = diffText,
                                                addColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D),
                                                delColor = if (isDark) Color(0xFFF87171) else Color(0xFFB91C1C),
                                                hunkColor = if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1),
                                            )
                                        }
                                        SelectionContainer {
                                            Text(
                                                coloredDiff,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(max = 220.dp)
                                                    .verticalScroll(rememberScrollState())
                                                    .horizontalScroll(rememberScrollState())
                                                    .padding(10.dp),
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.bodySmall,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (tab == "artifacts") {
                    if (artifacts.isEmpty()) {
                        Text("本次对话尚未记录文件改动或引用产物。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        artifacts.forEach { art: ThreadArtifactRef ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .let { base ->
                                        if (canRead) base.clickable(enabled = !busy) {
                                            tab = "files"
                                            previewFile(LinkWorkspaceEntry(art.relativePath.substringAfterLast('/'), art.relativePath, false))
                                        } else base
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (art.kind == "changed") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                ) {
                                    Text(
                                        if (art.kind == "changed") "改动" else "引用",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (art.kind == "changed") MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(art.relativePath, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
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

private fun formatUnifiedDiff(
    diffText: String,
    addColor: Color,
    delColor: Color,
    hunkColor: Color,
): AnnotatedString = buildAnnotatedString {
    val lines = diffText.split('\n')
    lines.forEachIndexed { idx, line ->
        val style = when {
            line.startsWith("+++") || line.startsWith("---") || line.startsWith("@@") -> SpanStyle(color = hunkColor, fontWeight = FontWeight.Medium)
            line.startsWith("+") -> SpanStyle(color = addColor)
            line.startsWith("-") -> SpanStyle(color = delColor)
            else -> null
        }
        if (style != null) withStyle(style) { append(line) } else append(line)
        if (idx < lines.lastIndex) append('\n')
    }
}
