package cn.onepersonlab.opl.link.runtime

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import cn.onepersonlab.opl.link.protocol.WireException
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.net.HttpURLConnection
import java.io.File
import java.util.UUID

data class LocalStudioAuthorization(
    val hostId: String,
    val deviceId: String,
    val name: String,
    val token: String,
)

data class LocalRemoteAccessStatus(
    val status: String,
    val enabled: Boolean,
    val reasonCode: String? = null,
    val deviceCount: Int = 0,
)

data class LocalRemotePairing(
    val link: String,
    val fingerprint: String,
    val expiresAtMillis: Long,
)

/** Creates one Android device authorization through the Studio's existing local pairing API. */
object LocalStudioLinkAuthorization {
    private const val DEVICE_NAME = "OPL Link Android 本机"
    private const val MAX_RESPONSE_BYTES = 64 * 1024

    fun authorize(port: Int, password: String, existing: LocalStudioAuthorization? = null): LocalStudioAuthorization {
        require(port in 1..65535)
        require(password.length >= 32)
        val origin = "http://127.0.0.1:$port"
        existing?.let { current ->
            val currentResponse = request(origin, "/api/link/bootstrap", "GET", mapOf(
                "authorization" to "Bearer ${current.token}",
            ))
            if (currentResponse.status == 200) return current.fromBootstrap(currentResponse.json())
            require(currentResponse.status == 401) { "本机 OPL App 授权检查失败（HTTP ${currentResponse.status}）。" }
            revokeOldDevice(origin, password, current.deviceId)
        }

        val session = loginWebSession(port, password)
        val managementHeaders = mapOf("cookie" to session.cookie, "x-csrf-token" to session.csrf)
        val pairing = request(origin, "/api/link/pair", "POST", managementHeaders, jsonObject(
            "endpoint" to jsonString(origin),
        ))
        require(pairing.status == 200) { "本机 OPL App 未能建立 Link 配对（HTTP ${pairing.status}）。" }
        val code = pairing.json().text("code")
        require(code.length in 20..256 && code.none(Char::isISOControl))

        val claim = request(origin, "/api/link/claim", "POST", body = jsonObject(
            "code" to jsonString(code), "deviceName" to jsonString(DEVICE_NAME),
        ))
        require(claim.status == 200) { "本机 OPL App 未接受 Link 授权（HTTP ${claim.status}）。" }
        val token = claim.json().text("token")
        require(token.matches(Regex("[A-Za-z0-9_-]{43}")) && RemoteWire.decodeBase64Url(token).size == 32)
        val bootstrap = request(origin, "/api/link/bootstrap", "GET", mapOf("authorization" to "Bearer $token"))
        require(bootstrap.status == 200) { "本机 OPL App 授权回读失败（HTTP ${bootstrap.status}）。" }
        return LocalStudioAuthorization("", "", "", token).fromBootstrap(bootstrap.json())
    }

    internal fun loginWebSession(port: Int, password: String, instanceGeneration: Long = 0L): StudioWebSession {
        require(port in 1..65535 && password.length >= 32)
        val origin = "http://127.0.0.1:$port"
        val login = request(origin, "/api/auth/login", "POST", body = jsonObject(
            "username" to jsonString("opl"), "password" to jsonString(password),
        ))
        require(login.status == 200) { "本机 Studio 登录失败（HTTP ${login.status}）。" }
        val cookie = login.headers["set-cookie"]?.substringBefore(';')
            ?.takeIf { it.length <= 4096 && it.matches(Regex("opl-studio-session=[A-Za-z0-9_-]+[.][A-Za-z0-9_-]+")) }
            ?: throw IllegalStateException("本机 Studio 未签发工作台会话。")
        val csrf = login.json().text("csrfToken")
        require(csrf.isNotBlank() && csrf.length <= 512 && csrf.none(Char::isISOControl))
        return StudioWebSession(origin, cookie, csrf, instanceGeneration)
    }

    fun readRemoteAccess(port: Int, password: String): LocalRemoteAccessStatus {
        val origin = "http://127.0.0.1:$port"
        val session = loginWebSession(port, password)
        val headers = mapOf("cookie" to session.cookie)
        val response = request(origin, "/api/link-management/devices", "GET", headers)
        require(response.status == 200) { "读取本机远程访问状态失败（HTTP ${response.status}）。" }
        return parseRemoteDevices(response.json())
    }

    fun setRemoteAccess(port: Int, password: String, enable: Boolean): LocalRemoteAccessStatus {
        val origin = "http://127.0.0.1:$port"
        val session = loginWebSession(port, password)
        val headers = mapOf("cookie" to session.cookie, "x-csrf-token" to session.csrf)
        val path = if (enable) "/api/link-management/enable" else "/api/link-management/disable"
        val response = request(origin, path, "POST", headers, jsonObject())
        require(response.status == 200) {
            val detail = runCatching { response.json()["error"]?.get("message")?.string }.getOrNull()
            detail ?: "切换本机远程访问失败（HTTP ${response.status}）。"
        }
        return runCatching { readRemoteAccess(port, password) }
            .getOrElse { parseRemoteInternetObject(response.json(), 0) }
    }

    fun reconnectRemoteAccess(port: Int, password: String): LocalRemoteAccessStatus {
        val origin = "http://127.0.0.1:$port"
        val session = loginWebSession(port, password)
        val headers = mapOf("cookie" to session.cookie, "x-csrf-token" to session.csrf)
        val response = request(origin, "/api/link-management/reconnect", "POST", headers, jsonObject())
        require(response.status == 200) { "重连本机远程服务失败（HTTP ${response.status}）。" }
        return runCatching { readRemoteAccess(port, password) }
            .getOrElse { parseRemoteInternetObject(response.json(), 0) }
    }

    fun createRemotePairing(port: Int, password: String): LocalRemotePairing {
        val origin = "http://127.0.0.1:$port"
        val session = loginWebSession(port, password)
        val headers = mapOf("cookie" to session.cookie, "x-csrf-token" to session.csrf)
        val response = request(origin, "/api/link-management/pair", "POST", headers, jsonObject())
        require(response.status == 200) {
            val detail = runCatching { response.json()["error"]?.get("message")?.string }.getOrNull()
            detail ?: "生成本机配对链接失败（HTTP ${response.status}）。"
        }
        val payload = response.json()
        val link = (payload["pairingURL"] ?: payload["url"] ?: payload["link"])?.string?.trim()
            ?.takeIf { it.startsWith("opllink://pair?", ignoreCase = true) }
            ?: throw IllegalStateException("本机 OPL App 未返回有效的配对链接。")
        val fingerprint = (payload["hostFingerprint"] ?: payload["fingerprint"])?.string?.trim().orEmpty()
        val expiresAtMillis = when (val raw = payload["expiresAt"]) {
            is JsonValue.Number -> raw.value.toLong()
            is JsonValue.StringValue -> runCatching { java.time.Instant.parse(raw.value).toEpochMilli() }.getOrDefault(0L)
            else -> 0L
        }
        return LocalRemotePairing(link = link, fingerprint = fingerprint, expiresAtMillis = expiresAtMillis)
    }

    fun loginGatewayAccount(
        port: Int,
        password: String,
        email: String,
        accountPassword: String,
    ): LocalRemoteAccessStatus {
        require(email.isNotBlank() && accountPassword.isNotEmpty()) { "请输入 OPL 账号邮箱与密码。" }
        val origin = "http://127.0.0.1:$port"
        val session = loginWebSession(port, password)
        val headers = mapOf("cookie" to session.cookie, "x-csrf-token" to session.csrf)
        val response = request(
            origin = origin,
            path = "/api/opl-runtime/gateway-account-login",
            method = "POST",
            headers = headers,
            body = jsonObject("email" to jsonString(email.trim()), "password" to jsonString(accountPassword)),
            readTimeoutMs = 30_000,
        )
        require(response.status == 200) {
            val detail = runCatching {
                val err = response.json()
                err["error"]?.get("message")?.string
                    ?: err["errorCode"]?.string
                    ?: err["message"]?.string
            }.getOrNull()
            android.util.Log.w("OplLink", "Local gateway login HTTP ${response.status}: $detail")
            detail ?: "本机节点登录 OPL 账号失败（HTTP ${response.status}）。"
        }
        val payload = runCatching { response.json() }.getOrNull()
        val ok = payload?.get("ok")?.boolean == true || payload?.get("stateRefreshRequired")?.boolean == true
        if (!ok) {
            val errCode = payload?.get("errorCode")?.string
                ?: payload?.get("error")?.get("message")?.string
                ?: payload?.get("message")?.string
                ?: "unknown"
            android.util.Log.w("OplLink", "Local gateway login rejected: code=$errCode")
            throw IllegalStateException("本机节点未能完成 OPL 账号登录（$errCode）。")
        }
        // Automatically bind Gateway managed keys for Codex & Antigravity CLI and trigger Link sync.
        runCatching {
            val activate = request(
                origin = origin,
                path = "/api/opl/action",
                method = "POST",
                headers = headers,
                body = jsonObject(
                    "actionId" to jsonString("gateway_account_use_for_model_access"),
                    "dryRun" to JsonValue.Bool(false),
                ),
                readTimeoutMs = 30_000,
            )
            android.util.Log.i("OplLink", "Local gateway model activation HTTP ${activate.status}")
        }.onFailure { err ->
            android.util.Log.w("OplLink", "Local gateway model activation warning: ${err.message}")
        }
        var status = readRemoteAccess(port, password)
        repeat(3) {
            if (status.status !in setOf("account_required", "connecting", "reconnecting") &&
                status.reasonCode != "account_required"
            ) return status
            Thread.sleep(1_500)
            status = readRemoteAccess(port, password)
        }
        return status
    }

    private fun parseRemoteDevices(value: JsonValue): LocalRemoteAccessStatus {
        val devices = (value["devices"] as? JsonValue.Array)?.values?.size ?: 0
        val internet = value["internet"]
        return parseRemoteInternetObject(internet, devices)
    }

    private fun parseRemoteInternetObject(internet: JsonValue?, deviceCount: Int): LocalRemoteAccessStatus {
        val status = internet?.get("status")?.string?.trim().orEmpty().ifEmpty { "disabled" }
        val enabled = internet?.get("enabled")?.boolean ?: (status !in setOf("disabled", "off"))
        val reason = internet?.get("reasonCode")?.string?.trim()?.takeIf { it.isNotEmpty() }
        return LocalRemoteAccessStatus(
            status = status,
            enabled = enabled,
            reasonCode = reason,
            deviceCount = deviceCount,
        )
    }

    private fun revokeOldDevice(origin: String, password: String, deviceId: String) {
        if (!deviceId.matches(UUID_PATTERN)) return
        val session = loginWebSession(URI(origin).port, password)
        val headers = mapOf("cookie" to session.cookie, "x-csrf-token" to session.csrf)
        val deleted = request(origin, "/api/link/devices/$deviceId", "DELETE", headers)
        require(deleted.status in setOf(200, 404)) {
            "本机 OPL App 未能撤销过期的 Link 授权（HTTP ${deleted.status}）。"
        }
    }

    private fun LocalStudioAuthorization.fromBootstrap(value: JsonValue): LocalStudioAuthorization {
        require(value.text("schema") == "opl_link_studio_wire.v2")
        val host = value["host"] ?: throw IllegalStateException("本机 OPL App 未返回 Host 身份。")
        val device = value["device"] ?: throw IllegalStateException("本机 OPL App 未返回 Android 设备身份。")
        val hostId = host.text("id")
        val deviceId = device.text("id")
        val name = host.text("name")
        require(hostId.matches(UUID_PATTERN) && deviceId.matches(UUID_PATTERN))
        require(name.isNotBlank() && name.length <= 80 && name.none(Char::isISOControl))
        return copy(hostId = hostId, deviceId = deviceId, name = name)
    }

    private fun fromBootstrap(value: JsonValue, token: String): LocalStudioAuthorization =
        LocalStudioAuthorization("", "", "", token).fromBootstrap(value)

    private fun request(
        origin: String,
        path: String,
        method: String,
        headers: Map<String, String> = emptyMap(),
        body: JsonValue.Object? = null,
        readTimeoutMs: Int = 10_000,
    ): Response {
        require(path in API_PATHS || path.matches(DEVICE_PATH))
        require(method in setOf("GET", "POST", "DELETE"))
        val uri = URI(origin)
        require(uri.scheme == "http" && uri.host == "127.0.0.1" && uri.port in 1..65535 &&
            uri.rawUserInfo == null && uri.rawPath.isEmpty() && uri.rawQuery == null && uri.rawFragment == null)
        val connection = (URL(origin + path).openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
            connectTimeout = 3_000
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            requestMethod = method
            setRequestProperty("accept", "application/json")
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
            if (body != null) {
                doOutput = true
                setRequestProperty("content-type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(RemoteWire.encode(body)) }
            val status = connection.responseCode
            val source = if (status in 200..399) connection.inputStream else connection.errorStream
            val bytes = source?.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(count <= MAX_RESPONSE_BYTES - output.size()) { "本机 OPL App 响应超过大小限制。" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            return Response(status, connection.headerFields.entries
                .filter { it.key != null && it.value.size == 1 }
                .associate { it.key!!.lowercase() to it.value.single() }, bytes)
        } finally {
            connection.disconnect()
        }
    }

    private data class Response(val status: Int, val headers: Map<String, String>, val body: ByteArray) {
        fun json(): JsonValue = RemoteWire.decode(body, MAX_RESPONSE_BYTES)
    }

    private val API_PATHS = setOf(
        "/api/auth/login", "/api/link/bootstrap", "/api/link/pair", "/api/link/claim",
        "/api/link-management/devices", "/api/link-management/enable",
        "/api/link-management/disable", "/api/link-management/reconnect",
        "/api/link-management/pair", "/api/opl-runtime/gateway-account-login", "/api/opl/action",
    )
    private val DEVICE_PATH = Regex("/api/link/devices/[0-9a-fA-F-]{36}")
    private val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
}

fun AndroidLocalRuntimeManager.authorizeLocalHost(
    appFilesDirectory: File,
    existing: LocalStudioAuthorization? = null,
): LocalStudioAuthorization {
    val healthy = health()
    val port = healthy.port ?: throw IllegalStateException("本机 OPL App 尚未启动。")
    require(healthy.status == LocalRuntimeStatus.RUNNING) { "本机 OPL App 健康检查未通过。" }
    val passwordFile = File(appFilesDirectory, "local-host/data/.opl-studio/webui-password")
    require(passwordFile.isFile) { "本机 OPL App 管理凭据不可用。" }
    val password = passwordFile.readText(Charsets.US_ASCII).trim()
    return LocalStudioLinkAuthorization.authorize(port, password, existing)
}

private fun jsonObject(vararg pairs: Pair<String, JsonValue>) = JsonValue.Object(pairs.toMap())
private fun jsonString(value: String) = JsonValue.StringValue(value)
private fun JsonValue.text(key: String): String =
    this[key]?.string ?: throw WireException("Missing local Studio field: $key")

/** In-memory credentials for this one authenticated loopback origin. */
class StudioWebSession internal constructor(
    val origin: String,
    val cookie: String,
    internal val csrf: String,
    internal val instanceGeneration: Long = 0L,
)
