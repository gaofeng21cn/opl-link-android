package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.HostPlatformInfo
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.NoiseIkChannel
import cn.onepersonlab.opl.link.protocol.OriginPolicy
import cn.onepersonlab.opl.link.protocol.RemoteWire
import cn.onepersonlab.opl.link.protocol.credentialScopeKey
import java.net.URI
import java.util.UUID

data class HostRef(val key: String, val name: String, val platform: String = "") {
    val platformInfo: HostPlatformInfo get() = HostPlatformInfo.resolve(platform, name)
}

internal data class PairedHost(
    val scope: String,
    val hostId: String,
    val pinnedKey: String,
    val deviceId: String,
    val privateKey: String,
    val access: String = "",
    val refresh: String = "",
    val accessUntil: Long = 0,
    val refreshUntil: Long = 0,
    val token: String = "",
    val name: String = "",
    val ownerId: String = "",
    val discovered: Boolean = false,
    val platform: String = "",
) {
    override fun toString() = "PairedHost([redacted])"

    val key get() = keyFor(scope, hostId, discovered)

    fun toJson() = obj(
        "scope" to str(scope), "hostId" to str(hostId), "pinnedKey" to str(pinnedKey),
        "deviceId" to str(deviceId), "privateKey" to str(privateKey), "access" to str(access),
        "refresh" to str(refresh), "accessUntil" to num(accessUntil), "refreshUntil" to num(refreshUntil),
        "token" to str(token), "name" to str(name), "ownerId" to str(ownerId),
        "discovered" to JsonValue.Bool(discovered), "platform" to str(platform),
    )

    fun cleared() = copy(access = "", refresh = "", accessUntil = 0, refreshUntil = 0, token = "", ownerId = "", name = "", platform = "")

    companion object {
        fun keyFor(scope: String, hostId: String, discovered: Boolean): String {
            val base = credentialScopeKey(URI(OriginPolicy.RELAY_ORIGIN), scope, hostId)
            return "host:$base|" + if (discovered) "account" else "qr"
        }

        fun create(scope: String, hostId: String, pin: String, discovered: Boolean): PairedHost {
            require(RemoteWire.decodeBase64Url(scope).size == 32 && RemoteWire.decodeBase64Url(pin).size == 32)
            return PairedHost(scope, hostId, pin, UUID.randomUUID().toString(),
                RemoteWire.base64Url(NoiseIkChannel.generatePrivateKey()), discovered = discovered)
        }

        fun decode(value: JsonValue) = PairedHost(
            value.text("scope"), value.text("hostId"), value.text("pinnedKey"), value.text("deviceId"), value.text("privateKey"),
            value.text("access"), value.text("refresh"), RemoteWire.integer(value["accessUntil"]), RemoteWire.integer(value["refreshUntil"]),
            value.text("token"), value.text("name"), value.text("ownerId"),
            value["discovered"] == JsonValue.Bool(true),
            value["platform"]?.string?.trim().orEmpty(),
        )
    }
}
