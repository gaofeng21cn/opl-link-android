package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.OriginPolicy
import cn.onepersonlab.opl.link.protocol.RemoteWire
import cn.onepersonlab.opl.link.protocol.WireException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

data class GatewayProfile(val id: String, val email: String)
data class GatewayHost(
    val scope: String, val hostId: String, val name: String, val online: Boolean, val pinnedKey: String,
)

sealed interface GatewayLoginResult {
    data class SignedIn(val profile: GatewayProfile) : GatewayLoginResult
    data object VerificationRequired : GatewayLoginResult
}

open class GatewayError internal constructor(message: String) : IOException(message)

internal class GatewayHttpError(val status: Int) : GatewayError(when (status) {
    401 -> "账号验证已失效，请重新登录。"
    403 -> "账号未获得 OPL Link 访问权限。"
    429 -> "请求过于频繁，请稍后再试。"
    else -> "账号服务暂时无法完成请求（HTTP $status）。"
})

internal class IssuedGrant(val value: String, val expiresAt: Long)
internal class GatewayApi(client: OkHttpClient) {
    private val http = client.newBuilder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .authenticator(okhttp3.Authenticator.NONE).callTimeout(15, TimeUnit.SECONDS).build()

    fun login(email: String, password: String) =
        auth("login", obj("email" to str(email.trim()), "password" to str(password)))

    fun verify(challenge: String, code: String) =
        auth("login/2fa", obj("temp_token" to str(challenge), "totp_code" to str(code.trim())))

    fun identity(access: String): GatewayProfile {
        val identity = auth("me", token = access)
        val id = RemoteWire.integer(identity["id"], 1).toString()
        val email = identity.text("email")
        check(email.isNotBlank() && identity.text("status") == "active" &&
            identity.text("role") in setOf("user", "admin")) { "此 OPL 账号尚未启用。" }
        return GatewayProfile(id, email)
    }

    fun refresh(refreshToken: String) = auth("refresh", obj("refresh_token" to str(refreshToken)))

    fun logout(access: String, refresh: String) {
        request(GATEWAY_AUTH + "logout", obj("refresh_token" to str(refresh)), access)
    }

    fun grant(actorId: String, access: String): IssuedGrant? {
        val value = try {
            request(CLOUD_GRANT, obj("service" to str("link_relay"), "scope" to str("device:enroll")), access)
        } catch (error: GatewayHttpError) {
            if (error.status in setOf(404, 408, 429) || error.status >= 500) return null
            throw error
        } catch (error: IOException) {
            if (error is GatewayError || error is SSLException) throw error
            return null
        } catch (error: WireException) {
            throw IOException("主机发现授权无效。", error)
        }
        val expiry = value["expires_at"]?.string?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        if (value["enabled"]?.boolean != true || value["service"]?.string != "link_relay" ||
            value["actor_id"]?.string != actorId || value["origin"]?.string != OriginPolicy.RELAY_ORIGIN ||
            expiry == null || expiry <= System.currentTimeMillis()) throw GatewayError("主机发现授权无效。")
        val grantToken = try {
            token(value, "grant_token")
        } catch (error: WireException) {
            throw IOException("主机发现授权无效。", error)
        }
        return IssuedGrant(grantToken, expiry)
    }

    fun directory(grant: IssuedGrant): Pair<String, List<GatewayHost>> {
        val directory = request(OriginPolicy.RELAY_ORIGIN + "/api/v1/link/account/hosts", token = grant.value)
        val scope = directory.text("accountScope")
        require(RemoteWire.decodeBase64Url(scope).size == 32)
        val seen = mutableSetOf<String>()
        val entries = directory["items"]?.items() ?: throw WireException("缺少电脑目录。")
        return scope to entries.map { entry ->
            val id = entry.text("deviceId")
            val name = entry.text("name")
            val key = entry.text("identityKey")
            require(UUID.fromString(id).toString().equals(id, ignoreCase = true) && seen.add(id.lowercase()))
            require(name.isNotBlank() && name.toByteArray().size <= 320 && RemoteWire.decodeBase64Url(key).size == 32)
            val online = entry["online"]?.boolean ?: throw WireException("缺少电脑连接状态。")
            GatewayHost(scope, id, name, online, key)
        }
    }

    private fun auth(route: String, body: JsonValue? = null, token: String? = null): JsonValue {
        val value = request(GATEWAY_AUTH + route, body, token)
        if (RemoteWire.integer(value["code"]) != 0L) throw IOException("账号服务拒绝了本次请求。")
        return value["data"] as? JsonValue.Object ?: throw WireException("账号服务响应无效。")
    }

    private fun request(url: String, body: JsonValue? = null, token: String? = null): JsonValue {
        checkEndpoint(if (body == null) "GET" else "POST", url)
        val request = Request.Builder().url(url).header("Accept", "application/json")
        if (token != null) request.header("Authorization", "Bearer " + token)
        if (body != null) request.post(RemoteWire.encode(body).toRequestBody("application/json".toMediaType()))
        return http.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw GatewayHttpError(response.code)
            val source = response.body?.source() ?: throw GatewayError("账号服务响应为空。")
            if (source.request(RESPONSE_LIMIT.toLong() + 1)) throw GatewayError("账号服务响应超过大小限制。")
            val bytes = source.readByteArray()
            if (bytes.isEmpty() && response.code == 204) JsonValue.Null else RemoteWire.decode(bytes, RESPONSE_LIMIT)
        }
    }

    companion object {
        private const val GATEWAY_AUTH = OriginPolicy.GATEWAY_ORIGIN + "/api/v1/auth/"
        private const val CLOUD_GRANT = "https://cloud.medopl.com/api/v2/client/service-grant"
        private const val RESPONSE_LIMIT = 256 * 1024

        internal fun checkEndpoint(method: String, url: String) {
            if (method == "POST" && url == CLOUD_GRANT) return
            OriginPolicy().validateRequest(url)
        }

        fun token(value: JsonValue, key: String, minLength: Int = 16): String {
            val text = value.text(key)
            if (text.length !in minLength..8192 || text.any { it.code !in 33..126 }) {
                throw WireException("账号凭据格式无效。")
            }
            return text
        }
    }
}
