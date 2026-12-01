package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteTransportEvidence
import java.io.Closeable

internal interface LinkRoute : Closeable {
    fun call(params: JsonValue): JsonValue
    fun evidence(): RemoteTransportEvidence?
}

/** Local Studio Host authorization, retrieved from the encrypted app store. */
data class LocalHostCredentials(
    val hostId: String,
    val name: String,
    val token: String,
    val deviceId: String = "",
) {
    init {
        require(hostId.isNotBlank() && hostId.length <= 128 && hostId.none(Char::isISOControl))
        require(name.isNotBlank() && name.length <= 256 && name.none(Char::isISOControl))
        require(token.isNotBlank() && token.length <= 8192 && token.all { it.code in 33..126 })
        require(deviceId.isEmpty() || (deviceId.length == 36 && runCatching {
            java.util.UUID.fromString(deviceId).toString() == deviceId.lowercase()
        }.getOrDefault(false)))
    }

    override fun toString() = "LocalHostCredentials(hostId=$hostId, name=$name, token=[redacted])"
}
