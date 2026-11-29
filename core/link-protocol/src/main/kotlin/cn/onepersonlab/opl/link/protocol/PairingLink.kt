package cn.onepersonlab.opl.link.protocol

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException
import java.time.Clock
import java.time.Instant

internal fun parseUri(raw: String): URI = try {
    URI(raw)
} catch (_: URISyntaxException) {
    throw WireException("Invalid URI")
}

/** URL admission. The network adapter must use system TLS trust and disable redirects. */
class OriginPolicy(
    private val debugBuild: Boolean = false,
    private val enableLoopbackHttp: Boolean = false,
) {
    fun origin(raw: String): URI {
        val uri = validateRequest(raw)
        wireCheck(uri.rawQuery == null && uri.rawPath in setOf("", "/"), "Expected service origin")
        val normalized = if (uri.scheme.equals("https", ignoreCase = true)) "https://" + uri.host.lowercase()
            else "http://127.0.0.1:" + uri.port
        return URI(normalized)
    }

    fun validateRequest(raw: String): URI {
        val uri = parseUri(raw)
        val host = uri.host?.lowercase() ?: throw WireException("Missing service host")
        wireCheck(uri.rawUserInfo == null && uri.rawFragment == null, "Invalid service URL")
        val scheme = uri.scheme?.lowercase()
        val sslPort = uri.port == -1 || uri.port == 443
        val fixedHttps = scheme == "https" && sslPort && host in PRODUCTION_HOSTS &&
            uri.rawAuthority.equals(if (uri.port == 443) "$host:443" else host, ignoreCase = true)
        val debugHttp = debugBuild && enableLoopbackHttp && scheme == "http" &&
            host == "127.0.0.1" && uri.port in 1..65535 && uri.rawAuthority == "$host:" + uri.port
        wireCheck(fixedHttps || debugHttp, "Service origin is outside policy")
        return uri
    }

    fun validateResponseStatus(status: Int) {
        wireCheck(status !in 300..399, "HTTP redirects are disabled")
    }

    companion object {
        const val RELAY_ORIGIN = "https://link.medopl.com"
        const val GATEWAY_ORIGIN = "https://gateway.medopl.com"
        private val PRODUCTION_HOSTS = setOf("link.medopl.com", "gateway.medopl.com")
    }
}

class PairingLink private constructor(
    val serverOrigin: URI,
    val accountScope: String,
    val hostDeviceId: String,
    val hostIdentityKey: String,
    val enrollmentToken: String,
    val code: String,
    val expiresAt: Instant,
) {
    val credentialKey: String get() = credentialScopeKey(serverOrigin, accountScope, hostDeviceId)

    companion object {
        const val TTL_SECONDS = 120L
        private val fields = setOf(
            "serverUrl", "accountScope", "hostDeviceId", "hostIdentityKey", "enrollmentToken", "code", "expiresAt",
        )

        fun parse(raw: String, clock: Clock = Clock.systemUTC()): PairingLink {
            wireCheck(raw.toByteArray(Charsets.UTF_8).size <= 16_384, "Pairing URL too long")
            val uri = parseUri(raw.trim())
            wireCheck(uri.scheme.equals("opllink", ignoreCase = true) && uri.rawAuthority == "pair")
            wireCheck(uri.rawPath.isEmpty() && uri.rawFragment == null)
            val query = uri.rawQuery ?: throw WireException("Missing pairing fields")
            val values = mutableMapOf<String, String>()
            for (item in query.split('&')) {
                val split = item.indexOf('=')
                wireCheck(split > 0)
                val key = queryValue(item.substring(0, split))
                wireCheck(key in fields && key !in values, "Unknown or duplicate pairing field")
                values[key] = queryValue(item.substring(split + 1))
            }
            wireCheck(values.keys == fields, "Missing pairing fields")
            val server = OriginPolicy().origin(values.getValue("serverUrl"))
            wireCheck(server.toString() == OriginPolicy.RELAY_ORIGIN)
            val scope = values.getValue("accountScope")
            val host = values.getValue("hostDeviceId")
            val key = values.getValue("hostIdentityKey")
            val enrollment = values.getValue("enrollmentToken")
            val code = values.getValue("code")
            wireCheck(RemoteWire.decodeBase64Url(scope).size == 32 && RemoteWire.decodeBase64Url(key).size == 32)
            wireCheck(validScopePart(host) && host.toByteArray(Charsets.UTF_8).size <= 128)
            wireCheck(enrollment.toByteArray(Charsets.UTF_8).size in 16..4096 && enrollment.none { it.isWhitespace() || it.isISOControl() })
            wireCheck(code.toByteArray(Charsets.UTF_8).size in 20..256 && code.none { it.isWhitespace() || it.isISOControl() })
            val expiresAt = parseWireInstant(values.getValue("expiresAt"))
            val now = clock.instant()
            wireCheck(expiresAt > now && expiresAt <= now.plusSeconds(TTL_SECONDS), "Pairing URL expired or outside its TTL")
            return PairingLink(server, scope, host, key, enrollment, code, expiresAt)
        }

        // Query components use percent encoding, preserving literal '+' characters.
        private fun queryValue(value: String): String {
            val input = value.toByteArray(Charsets.UTF_8)
            val output = ByteArrayOutputStream(input.size)
            var index = 0
            while (index < input.size) {
                val byte = input[index++]
                if (byte == '%'.code.toByte()) {
                    wireCheck(index + 1 < input.size, "Invalid query escape")
                    val digits = String(input, index, 2, Charsets.US_ASCII).toIntOrNull(16)
                    output.write(digits ?: throw WireException("Invalid query escape"))
                    index += 2
                } else {
                    output.write(byte.toInt())
                }
            }
            return strictUtf8(output.toByteArray())
        }
    }
}

internal fun parseWireInstant(value: String): Instant {
    val milliseconds = value.toLongOrNull()
    if (milliseconds != null) {
        wireCheck(milliseconds in 1..RemoteWire.MAX_SAFE_INTEGER)
        return Instant.ofEpochMilli(milliseconds)
    }
    return try {
        Instant.parse(value)
    } catch (_: java.time.format.DateTimeParseException) {
        throw WireException("Invalid wire timestamp")
    }
}

private fun validScopePart(value: String): Boolean =
    value.isNotBlank() && value.none { it == '|' || it.isISOControl() }

fun credentialScopeKey(serverOrigin: URI, accountScope: String, hostDeviceId: String): String {
    wireCheck(validScopePart(accountScope) && validScopePart(hostDeviceId))
    val origin = OriginPolicy(debugBuild = true, enableLoopbackHttp = true).origin(serverOrigin.toString())
    return "$origin|$accountScope|$hostDeviceId"
}

object LoopbackTarget {
    const val ORIGIN = "http://127.0.0.1:43177"
    const val PREFIX = "/api/link/"

    fun validate(raw: String): URI {
        val uri = parseUri(raw)
        wireCheck(uri.scheme == "http" && uri.rawAuthority == "127.0.0.1:43177" && uri.rawFragment == null)
        val path = uri.rawPath
        wireCheck(path.startsWith(PREFIX) && '%' !in path && "//" !in path && uri.normalize().rawPath == path)
        val route = path.removePrefix(PREFIX).substringBefore('/')
        wireCheck(route !in setOf("pair", "devices"), "Desktop management route is outside loopback policy")
        return uri
    }
}
