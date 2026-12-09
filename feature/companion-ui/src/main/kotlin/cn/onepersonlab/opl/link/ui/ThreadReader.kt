package cn.onepersonlab.opl.link.ui

import android.util.LruCache
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cn.onepersonlab.opl.link.protocol.CanonicalThread
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import kotlinx.coroutines.launch

private data class MessageRow(val turnId: String, val item: JsonValue, val key: String)

private sealed interface ReaderRow {
    val key: String
    data class Message(val row: MessageRow) : ReaderRow {
        override val key: String get() = row.key
    }
    data class ProcessGroup(val items: List<MessageRow>, override val key: String) : ReaderRow
}

private fun isMessageItem(kind: String?): Boolean = kind in setOf("userMessage", "agentMessage", "assistantMessage")

@Composable
internal fun ThreadReader(
    thread: CanonicalThread,
    older: () -> Unit,
    readItem: (String, String, (JsonValue) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val turns = thread.snapshot["turns"].entries()
    val rows = remember(turns) {
        buildList {
            turns.forEachIndexed { turnIndex, turn ->
                val turnId = turn["id"]?.string.orEmpty()
                val processBuffer = mutableListOf<MessageRow>()
                fun flushProcess() {
                    if (processBuffer.isEmpty()) return
                    add(ReaderRow.ProcessGroup(processBuffer.toList(), "proc:$turnIndex:${processBuffer.first().key}"))
                    processBuffer.clear()
                }
                turn["items"].entries().forEachIndexed { itemIndex, item ->
                    val itemId = item["id"]?.string
                    val key = if (turnId.isBlank() || itemId.isNullOrBlank()) "index:$turnIndex:$itemIndex" else "id:${turnId.length}:$turnId$itemId"
                    val row = MessageRow(turnId, item, key)
                    if (isMessageItem(item["type"]?.string)) {
                        flushProcess()
                        add(ReaderRow.Message(row))
                    } else {
                        processBuffer.add(row)
                    }
                }
                flushProcess()
            }
        }.asReversed()
    }
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val awayFromLatest by remember { derivedStateOf { scroll.firstVisibleItemIndex != 0 || scroll.firstVisibleItemScrollOffset > 0 } }
    val streaming = thread.snapshot["status"]?.get("type")?.string == "active" ||
        (thread.snapshot["status"]?.get("activeFlags") as? JsonValue.Array)?.values?.any {
            it.string?.contains("running", ignoreCase = true) == true
        } == true
    Box(modifier.fillMaxWidth()) {
        // Item zero is the latest. Stable row keys anchor readers when either end grows.
        LazyColumn(
            state = scroll, reverseLayout = true, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.Top),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (streaming) {
                item(key = "streaming-status", contentType = "streaming") {
                    Surface(
                        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("正在思考与生成回复…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            items(
                rows,
                key = ReaderRow::key,
                contentType = { entry ->
                    when (entry) {
                        is ReaderRow.Message -> entry.row.item["type"]?.string ?: "item"
                        is ReaderRow.ProcessGroup -> "processGroup"
                    }
                },
            ) { entry ->
                when (entry) {
                    is ReaderRow.Message -> TimelineItem(thread.canonicalThreadId, entry.row, readItem)
                    is ReaderRow.ProcessGroup -> ProcessGroupCard(thread.canonicalThreadId, entry.items, readItem)
                }
            }
            if (thread.snapshot["hasOlderTurns"]?.boolean == true) {
                item(key = "older") { TextButton(onClick = older) { Text("加载更早的轮次") } }
            }
            if (rows.isEmpty()) item(key = "empty") { Text("暂无消息", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (awayFromLatest) {
            FilledTonalButton(
                onClick = { scope.launch { scroll.scrollToItem(0) } },
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            ) { Text("回到最新") }
        }
    }
}

private fun JsonValue?.entries(): List<JsonValue> = (this as? JsonValue.Array)?.values.orEmpty()

@Composable
private fun TimelineItem(threadId: String, row: MessageRow, readItem: (String, String, (JsonValue) -> Unit) -> Unit) {
    val preview = row.item
    val itemId = preview["id"]?.string.orEmpty()
    val kind = preview["type"]?.string
    val user = kind == "userMessage"
    val message = user || kind == "agentMessage" || kind == "assistantMessage"
    var expanded by rememberSaveable { mutableStateOf(false) }
    var full by remember(preview) { mutableStateOf<JsonValue?>(null) }
    var capped by remember(preview) { mutableStateOf(false) }
    val value = full ?: preview
    val title = when (kind) {
        "userMessage" -> "你"
        "reasoning" -> "思考过程"
        "plan" -> "计划"
        "commandExecution" -> "执行命令"
        "fileChange" -> "文件变更"
        "webSearch" -> "搜索"
        "imageGeneration" -> "生成图片"
        else -> value["tool"]?.string ?: "执行步骤"
    }
    val colors = MaterialTheme.colorScheme
    val color = when {
        user -> colors.secondaryContainer
        message -> colors.surface
        else -> colors.surfaceVariant
    }
    val clipboard = LocalClipboardManager.current
    val sanitizedUser = remember(value, user) {
        if (user) CanonicalThread.sanitizeUserMessageBody(itemBody(value)) else null
    }
    val resolvedBody = sanitizedUser?.text ?: remember(value) { itemBody(value) }
    Surface(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), color = color, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (user) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, style = MaterialTheme.typography.labelLarge)
                    if (sanitizedUser?.hadCrossBackendHandoff == true) {
                        Text(
                            "已自动续接前序模型上下文",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSecondaryContainer.copy(alpha = 0.72f),
                        )
                    }
                }
            } else if (message && resolvedBody.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { clipboard.setText(AnnotatedString(resolvedBody)) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("复制", style = MaterialTheme.typography.labelSmall) }
                }
            }
            if (!message) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.Start)) {
                    Text((if (expanded) "收起" else "展开") + " · " + title)
                }
            }
            if (message || expanded) {
                val body = resolvedBody
                if (body.isNotBlank()) {
                    if (user) SelectionContainer { Text(body) }
                    else if (message) MarkdownText(body)
                    else {
                        val monospace = kind == "fileChange" || kind == "commandExecution"
                        if (monospace) CodeBlock(body, null) else SelectionContainer { Text(body) }
                    }
                }
                if (preview["truncated"]?.boolean == true && full == null && row.turnId.isNotBlank() && itemId.isNotBlank()) {
                    TextButton(onClick = {
                        readItem(row.turnId, itemId) { response ->
                            val candidate = response["item"]
                            if (response["threadId"]?.string == threadId && response["turnId"]?.string == row.turnId &&
                                candidate?.get("id")?.string == itemId && candidate["type"]?.string == kind) {
                                full = candidate
                                capped = response["truncated"]?.boolean != false || candidate["truncated"]?.boolean == true
                            }
                        }
                    }) { Text("查看完整内容") }
                }
                if (capped) Text("此项内容超过单次传输上限，可在原设备查看全文。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ProcessGroupCard(
    threadId: String,
    items: List<MessageRow>,
    readItem: (String, String, (JsonValue) -> Unit) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
        color = colors.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "执行过程 · ${items.size} 步",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                )
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(if (expanded) "收起" else "展开", style = MaterialTheme.typography.labelSmall)
                }
            }
            if (expanded) {
                items.forEach { row ->
                    ProcessStepRow(threadId = threadId, row = row, readItem = readItem)
                }
            }
        }
    }
}

@Composable
private fun ProcessStepRow(
    threadId: String,
    row: MessageRow,
    readItem: (String, String, (JsonValue) -> Unit) -> Unit,
) {
    val preview = row.item
    val itemId = preview["id"]?.string.orEmpty()
    val kind = preview["type"]?.string
    var full by remember(preview) { mutableStateOf<JsonValue?>(null) }
    var capped by remember(preview) { mutableStateOf(false) }
    val value = full ?: preview
    val title = when (kind) {
        "reasoning" -> "思考过程"
        "plan" -> "计划"
        "commandExecution" -> "执行命令"
        "fileChange" -> "文件变更"
        "webSearch" -> "搜索"
        "imageGeneration" -> "生成图片"
        else -> value["tool"]?.string ?: "执行步骤"
    }
    val body = remember(value) { itemBody(value) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (body.isNotBlank()) {
            val monospace = kind == "fileChange" || kind == "commandExecution"
            if (monospace) CodeBlock(body, null) else SelectionContainer { Text(body, style = MaterialTheme.typography.bodySmall) }
        }
        if (preview["truncated"]?.boolean == true && full == null && row.turnId.isNotBlank() && itemId.isNotBlank()) {
            TextButton(onClick = {
                readItem(row.turnId, itemId) { response ->
                    val candidate = response["item"]
                    if (response["threadId"]?.string == threadId && response["turnId"]?.string == row.turnId &&
                        candidate?.get("id")?.string == itemId && candidate["type"]?.string == kind) {
                        full = candidate
                        capped = response["truncated"]?.boolean != false || candidate["truncated"]?.boolean == true
                    }
                }
            }) { Text("查看完整内容") }
        }
        if (capped) Text("此项内容超过单次传输上限，可在原设备查看全文。", style = MaterialTheme.typography.bodySmall)
    }
}

private fun itemBody(item: JsonValue): String {
    fun JsonValue?.asText() = when (this) {
        null, JsonValue.Null -> ""
        is JsonValue.StringValue -> value
        else -> RemoteWire.encode(this, 16 * 1024 * 1024).decodeToString()
    }
    val content = item["content"].entries().map { part ->
        part.string ?: part["text"]?.string ?: part["path"]?.string ?: when (part["type"]?.string) {
            "image", "localImage" -> "[图片]"
            else -> "[附件]"
        }
    }
    return when (item["type"]?.string) {
        "commandExecution" -> listOfNotNull(item["command"]?.string, item["aggregatedOutput"]?.string).joinToString("\n\n")
        "fileChange" -> item["changes"].entries().joinToString("\n\n") { change ->
            listOfNotNull(change["path"]?.string, change["diff"]?.string).joinToString("\n")
        }
        "reasoning" -> (item["summary"].entries().mapNotNull { it.string ?: it["text"]?.string } + content).joinToString("\n")
        "mcpToolCall" -> item["result"]?.get("content").entries().mapNotNull { it["text"]?.string }
            .joinToString("\n").ifEmpty { item["arguments"].asText() }
        else -> item["text"]?.string ?: item["message"]?.string ?: item["content"]?.string
            ?: content.takeIf { it.isNotEmpty() }?.joinToString("\n")
            ?: listOf("query", "plan", "description", "output", "result").firstNotNullOfOrNull { item[it] }.asText()
    }
}

private sealed interface ReadingBlock {
    data class Paragraph(val body: String) : ReadingBlock
    data class Heading(val body: String, val level: Int) : ReadingBlock
    data class Code(val body: String, val language: String) : ReadingBlock
    data class Table(val rows: List<List<String>>) : ReadingBlock
}

private val tableDivider = Regex(":?-{3,}:?")
private val tablePipeSplit = Regex("(?<!\\\\)\\|")
private val listPrefix = Regex("^(\\s*)([-+*]|\\d+\\.)\\s+(.*)$")
private val heading = Regex("^(#{1,6})\\s+(.*)$")
private val blockCache = object : LruCache<String, List<ReadingBlock>>(64) {}
private val inlineCache = object : LruCache<String, AnnotatedString>(256) {}

private fun tableCells(line: String): List<String> = line.trim().removePrefix("|").removeSuffix("|")
    .split(tablePipeSplit).map { it.trim().replace("\\|", "|") }

private fun readingBlocks(value: String): List<ReadingBlock> {
    if (value.length <= 32_768) blockCache.get(value)?.let { return it }
    val computed = buildList {
        val lines = value.lineSequence().toList()
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) add(ReadingBlock.Paragraph(paragraph.joinToString("\n")))
            paragraph.clear()
        }
        var at = 0
        while (at < lines.size) {
            val line = lines[at++]
            val trimmed = line.trimStart()
            val fenceChar = trimmed.firstOrNull()
            val fence = trimmed.takeWhile { it == fenceChar }
            val title = heading.matchEntire(trimmed)
            when {
                (fenceChar == '`' || fenceChar == '~') && fence.length >= 3 -> {
                    flush()
                    val code = mutableListOf<String>()
                    while (at < lines.size) {
                        val bodyLine = lines[at++]
                        val marker = bodyLine.trim()
                        if (marker.length >= fence.length && marker.all { it == fenceChar }) break
                        code += bodyLine
                    }
                    add(ReadingBlock.Code(code.joinToString("\n"), trimmed.drop(fence.length).trim()))
                }
                '|' in line && at < lines.size && tableCells(lines[at]).all { tableDivider.matches(it) } -> {
                    flush()
                    at++
                    val table = mutableListOf(tableCells(line))
                    while (at < lines.size && '|' in lines[at]) table += listOf(tableCells(lines[at++]))
                    add(ReadingBlock.Table(table))
                }
                title != null -> { flush(); add(ReadingBlock.Heading(title.groupValues[2], title.groupValues[1].length)) }
                trimmed.isBlank() -> flush()
                else -> {
                    val bullet = listPrefix.matchEntire(line)
                    if (bullet == null) paragraph += line
                    else {
                        flush()
                        val prefix = if (bullet.groupValues[2].first().isDigit()) bullet.groupValues[2] else "•"
                        add(ReadingBlock.Paragraph(bullet.groupValues[1] + prefix + " " + bullet.groupValues[3]))
                    }
                }
            }
        }
        flush()
    }
    if (value.length <= 32_768) blockCache.put(value, computed)
    return computed
}

private val inlineMarkdown = Regex("""\*\*([^*\n]+)\*\*|`([^`\n]+)`|\[([^]\n]+)]\(([^)\n]+)\)""")
private fun inlineText(value: String): AnnotatedString {
    if (value.length <= 4_096) inlineCache.get(value)?.let { return it }
    val computed = buildAnnotatedString {
        var at = 0
        for (match in inlineMarkdown.findAll(value)) {
            append(value.substring(at, match.range.first))
            when {
                match.groups[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(match.groupValues[1]) }
                match.groups[2] != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(match.groupValues[2]) }
                else -> { append(match.groupValues[3]); append(" ("); append(match.groupValues[4]); append(")") }
            }
            at = match.range.last + 1
        }
        append(value.substring(at))
    }
    if (value.length <= 4_096) inlineCache.put(value, computed)
    return computed
}

@Composable
private fun MarkdownText(value: String) {
    val blocks = remember(value) { readingBlocks(value) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is ReadingBlock.Paragraph -> SelectionContainer { Text(remember(block) { inlineText(block.body) }) }
                is ReadingBlock.Heading -> SelectionContainer {
                    Text(remember(block) { inlineText(block.body) },
                        style = if (block.level <= 2) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold)
                }
                is ReadingBlock.Code -> CodeBlock(block.body, block.language)
                is ReadingBlock.Table -> Column(Modifier.horizontalScroll(rememberScrollState())) {
                    block.rows.forEachIndexed { index, cells ->
                        Row {
                            cells.forEach { cell -> SelectionContainer { Text(remember(cell) { inlineText(cell) },
                                modifier = Modifier.width(160.dp).padding(6.dp),
                                fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal) } }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlock(body: String, language: String?) {
    val clipboard = LocalClipboardManager.current
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.small) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(language?.ifBlank { null } ?: "代码", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = { clipboard.setText(AnnotatedString(body)) }) { Text("复制") }
            }
            SelectionContainer {
                Text(body, Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                    fontFamily = FontFamily.Monospace, softWrap = false, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
