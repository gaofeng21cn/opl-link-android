package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.WireException

fun obj(vararg pairs: Pair<String, JsonValue?>) = JsonValue.Object(
    pairs.mapNotNull { (key, value) -> value?.let { key to it } }.toMap()
)
fun str(value: String) = JsonValue.StringValue(value)
fun num(value: Long) = JsonValue.Number(value)
fun JsonValue.text(key: String): String = this[key]?.string ?: throw WireException("Missing text field: $key")
fun JsonValue.items(): List<JsonValue> = (this as? JsonValue.Array)?.values ?: throw WireException("Expected list")
