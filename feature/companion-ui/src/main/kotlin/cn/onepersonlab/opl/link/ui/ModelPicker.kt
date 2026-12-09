package cn.onepersonlab.opl.link.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.onepersonlab.opl.link.protocol.Harness
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.transport.HostConnection
import cn.onepersonlab.opl.link.transport.obj
import cn.onepersonlab.opl.link.transport.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Null values leave model and effort selection to the conversation's owner. */
internal data class ComposerChoice(val model: String? = null, val effort: String? = null)

internal data class ModelOption(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    val efforts: List<String>,
    val defaultEffort: String?,
)

private fun JsonValue.nonBlank(key: String): String? =
    this[key]?.string?.trim()?.takeIf { it.isNotEmpty() }

internal fun modelOptions(result: JsonValue): List<ModelOption> {
    val rows = (result as? JsonValue.Array ?: result["data"] as? JsonValue.Array)
        ?: throw IllegalArgumentException("Invalid model list")
    val ownerModel = result.nonBlank("defaultModel")
    val ownerEffort = result.nonBlank("defaultReasoningEffort")
    return rows.values.mapNotNull { row ->
        val id = row.nonBlank("model") ?: row.nonBlank("id") ?: return@mapNotNull null
        val name = row.nonBlank("displayName") ?: row.nonBlank("name") ?: id
        val efforts = (row["supportedReasoningEfforts"] as? JsonValue.Array)?.values.orEmpty().mapNotNull { entry ->
            entry.nonBlank("reasoningEffort") ?: entry.nonBlank("effort") ?: entry.string?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct()
        val defaultEffort = listOfNotNull(ownerEffort, row.nonBlank("defaultReasoningEffort")).firstOrNull { it in efforts }
        val isDefault = if (ownerModel == null) row["isDefault"]?.boolean == true else ownerModel == id || ownerModel == row.nonBlank("id")
        ModelOption(id, name, isDefault, efforts, defaultEffort)
    }.distinctBy { it.id }
}

private fun effortLabel(value: String): String = when (value.lowercase()) {
    "none" -> "关闭"
    "minimal" -> "极低"
    "low" -> "低"
    "medium" -> "中"
    "high" -> "高"
    "xhigh" -> "极高"
    "max" -> "最高"
    "ultra" -> "极限"
    else -> value
}

private fun modelBackendBadge(option: ModelOption, harnessId: String): String {
    val probe = "${option.id} ${option.name}".lowercase()
    return when {
        "gemini" in probe || "antigravity" in probe || "agy" in probe || harnessId.startsWith("antigravity") -> "Antigravity"
        "claude" in probe || harnessId.startsWith("claude") -> "Claude"
        "deepseek" in probe -> "DeepSeek"
        else -> "Codex"
    }
}

@Composable
internal fun ModelPicker(
    connection: HostConnection,
    harness: Harness,
    legacy: Boolean,
    choice: ComposerChoice,
    refreshKey: Any? = null,
    onChange: (ComposerChoice) -> Unit,
) {
    if (!harness.writable || !harness.supports(LinkInvokeMethod.readCodexModels)) return
    var options by remember(connection, harness.id) { mutableStateOf<List<ModelOption>?>(null) }
    var failed by remember(connection, harness.id) { mutableStateOf(false) }
    var attempt by remember(connection, harness.id) { mutableIntStateOf(0) }
    var open by remember(connection, harness.id) { mutableStateOf(false) }
    LaunchedEffect(connection, harness.id, legacy, attempt, refreshKey) {
        failed = false
        try {
            options = withContext(Dispatchers.IO) {
                val payload = if (legacy) obj() else obj("harnessId" to str(harness.id))
                modelOptions(connection.invoke(LinkInvokeMethod.readCodexModels, payload))
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            failed = true
        }
    }

    val models = options.orEmpty()
    val explicitModel = models.firstOrNull { it.id == choice.model }
    val defaultModel = models.firstOrNull { it.isDefault } ?: models.firstOrNull()
    val selected = if (choice.model == null) defaultModel else explicitModel
    LaunchedEffect(choice, options) {
        if (options != null) {
            if (choice.model != null && explicitModel == null) onChange(ComposerChoice())
            else if (choice.effort != null && choice.effort !in selected?.efforts.orEmpty()) onChange(choice.copy(effort = null))
        }
    }
    val activeBackend = selected?.let { modelBackendBadge(it, harness.id) }
    val buttonLabel = listOfNotNull(
        explicitModel?.name ?: defaultModel?.name ?: "模型",
        activeBackend,
        choice.effort?.let(::effortLabel),
    ).joinToString(" · ")
    Surface(
        onClick = { open = true },
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            buttonLabel,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (!open) return

    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("选择模型与思考深度") },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                when {
                    failed -> {
                        Text("未能读取模型列表（如刚启用本机节点，请先同步 OPL Cloud 账号）。", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { failed = false; attempt++ }) { Text("重新读取") }
                    }
                    options == null -> Text("正在读取可用模型…")
                    else -> {
                        Text("模型（Codex / Antigravity）", style = MaterialTheme.typography.titleSmall)
                        ChoiceRow(defaultModel?.let { "默认推荐（${it.name}）" } ?: "沿用默认模型", null, choice.model == null) {
                            onChange(ComposerChoice())
                        }
                        models.forEach { model ->
                            ChoiceRow(model.name, modelBackendBadge(model, harness.id), choice.model == model.id) {
                                if (choice.model != model.id) onChange(ComposerChoice(model = model.id))
                            }
                        }
                        if (!selected?.efforts.isNullOrEmpty()) {
                            Text("思考深度", modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                            val effortDefault = selected?.defaultEffort?.let { "默认（${effortLabel(it)}）" } ?: "沿用默认"
                            ChoiceRow(effortDefault, null, choice.effort == null) { onChange(choice.copy(effort = null)) }
                            selected?.efforts?.forEach { effort ->
                                ChoiceRow(effortLabel(effort), null, choice.effort == effort) { onChange(choice.copy(effort = effort)) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("完成") } },
    )
}

@Composable
private fun ChoiceRow(label: String, badge: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        badge?.let {
            Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    it,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}
