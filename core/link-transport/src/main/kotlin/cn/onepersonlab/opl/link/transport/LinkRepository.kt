package cn.onepersonlab.opl.link.transport

import android.content.Context
import cn.onepersonlab.opl.link.protocol.*
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.Closeable
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Each enrollment has its own transport identity, pinned Host key, bearer and state. */
class LinkRepository(
    context: Context,
    private val clientVersion: String = DEFAULT_CLIENT_VERSION,
) {
    private val app = context.applicationContext
    internal val ok = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).authenticator(Authenticator.NONE)
        .callTimeout(30, TimeUnit.SECONDS).build()
    internal val vault = LinkVault(app)
    val threadCache = ThreadCache(app, vault)
    val account: GatewayAccount by lazy { GatewayAccount(this) }

    fun observeNetwork(onChanged: () -> Unit): Closeable = NetworkObserver(app, onChanged)

    fun uiState(key: String): JsonValue? = vault.get(uiKey(key))
    fun putUiState(key: String, value: JsonValue) = vault.put(uiKey(key), value)
    fun removeUiState(key: String) = vault.remove(uiKey(key))
    private fun uiKey(key: String): String {
        require(key.startsWith("host:") && key.length < 4096 && key.none { it.isISOControl() })
        return "ui:$key"
    }

    fun hosts(): List<HostRef> = vault.keys().asSequence()
        .filter { it.startsWith("host:") && it != LEGACY_LOCAL_HOST_KEY }
        .mapNotNull(::load)
        .filter { it.token.isNotEmpty() }
        .map { HostRef(it.key, it.name, it.platform) }
        .sortedWith(compareBy(HostRef::name, HostRef::key))
        .toList()

    fun fingerprint(raw: String): String {
        val pin = RemoteWire.decodeBase64Url(PairingLink.parse(raw).hostIdentityKey)
        return MessageDigest.getInstance("SHA-256").digest(pin).take(8)
            .joinToString("") { "%02X".format(it) }.chunked(4).joinToString(" ")
    }

    fun pair(raw: String): HostRef {
        val link = PairingLink.parse(raw)
        val key = PairedHost.keyFor(link.accountScope, link.hostDeviceId, false)
        return synchronized(lock(key)) {
            val identity = identity(link.accountScope, link.hostDeviceId, link.hostIdentityKey, false)
            val enrolled = try {
                enroll(identity, link.enrollmentToken)
            } catch (error: EnrollmentError) {
                // A new, explicitly confirmed QR is the only way to replace a revoked QR identity.
                if (error.status != 403 || error.serviceCode != "DEVICE_REVOKED") throw error
                val replacement = PairedHost.create(link.accountScope, link.hostDeviceId, link.hostIdentityKey, false)
                save(replacement)
                enroll(replacement, link.enrollmentToken)
            }
            claim(enrolled, link.code)
        }
    }

    internal fun enrollDiscovered(scope: String, hostId: String, pin: String, grant: String, platform: String = ""): HostRef {
        val key = PairedHost.keyFor(scope, hostId, true)
        return synchronized(lock(key)) {
            val identity = identity(scope, hostId, pin, true)
            val enrolled = enroll(identity, grant)
            val updated = if (platform.isNotBlank() && enrolled.platform != platform) {
                enrolled.copy(platform = platform).also(::save)
            } else {
                enrolled
            }
            claim(updated, null)
        }
    }

    private fun identity(scope: String, hostId: String, pin: String, discovered: Boolean): PairedHost {
        val key = PairedHost.keyFor(scope, hostId, discovered)
        val previous = load(key)
        if (previous != null) {
            require(previous.pinnedKey == pin) { "设备身份已变化，请重新核对后移除旧配对。" }
            return previous
        }
        return PairedHost.create(scope, hostId, pin, discovered).also(::save)
    }

    private fun enroll(host: PairedHost, grant: String): PairedHost {
        val device = obj(
            "deviceId" to str(host.deviceId), "name" to str(resolvedDeviceName()), "role" to str("client"),
            "platform" to str("android"), "clientVersion" to str(clientVersion),
            "identityKey" to str(RemoteWire.base64Url(NoiseIkChannel.publicKey(RemoteWire.decodeBase64Url(host.privateKey)))),
        )
        val result = if (host.discovered) {
            request(host, "link/account/enroll", obj("hostDeviceId" to str(host.hostId), "device" to device), bearer = grant)
        } else {
            request(host, "link/enroll", obj("enrollmentToken" to str(grant), "device" to device))
        }
        require(result.text("serverUrl") == OriginPolicy.RELAY_ORIGIN && result.text("accountScope") == host.scope &&
            result.text("hostDeviceId") == host.hostId) { "设备注册结果与所选身份不匹配。" }
        return credentials(host, result).also(::save)
    }

    private fun claim(host: PairedHost, code: String?): HostRef {
        open(host).use { connection ->
            val claimed = connection.claim(code)
            val capabilities = connection.bootstrap()
            val resolvedPlatform = capabilities.platform?.takeIf { it.isNotBlank() } ?: claimed.platform
            val merged = if (resolvedPlatform != claimed.platform ||
                (capabilities.name.isNotBlank() && capabilities.name != claimed.name)
            ) {
                claimed.copy(
                    name = capabilities.name.ifBlank { claimed.name },
                    platform = resolvedPlatform,
                )
            } else {
                claimed
            }
            save(merged)
            return HostRef(merged.key, merged.name, merged.platform)
        }
    }

    fun connect(key: String): HostConnection = synchronized(lock(key)) {
        val host = load(key) ?: throw IOException("设备配对不存在。")
        require(host.token.isNotEmpty()) { "请重新授权这台设备。" }
        val authorized = authorized(host)
        active.remove(key)?.close()
        val connection = try {
            openAndBootstrap(authorized)
        } catch (error: HostError) {
            if (error.status != 401 || authorized.refresh.isEmpty() ||
                authorized.refreshUntil <= System.currentTimeMillis()) throw error
            val renewed = authorized(authorized.copy(access = "", accessUntil = 0))
            openAndBootstrap(renewed)
        }
        active[key] = connection
        connection
    }

    private fun openAndBootstrap(host: PairedHost): HostConnection {
        val connection = open(host)
        try {
            val capabilities = connection.bootstrap()
            val resolvedPlatform = capabilities.platform?.takeIf { it.isNotBlank() } ?: host.platform
            if (capabilities.name != host.name || resolvedPlatform != host.platform) {
                save(host.copy(name = capabilities.name, platform = resolvedPlatform))
            }
            return connection
        } catch (error: Exception) {
            runCatching { connection.close() }
            throw error
        }
    }

    private fun authorized(host: PairedHost): PairedHost {
        val now = System.currentTimeMillis()
        if (host.access.isNotEmpty() && host.accessUntil > now + 30_000) return host
        if (host.refresh.isEmpty() || host.refreshUntil <= now) throw IOException("设备凭据已到期，请重新授权。")
        return credentials(host, request(host, "auth/refresh", obj("deviceId" to str(host.deviceId),
            "refreshToken" to str(host.refresh)))).also(::save)
    }

    private fun credentials(host: PairedHost, value: JsonValue): PairedHost {
        if (value["deviceId"] != null) require(value.text("deviceId") == host.deviceId)
        val accessUntil = RemoteWire.integer(value["accessTokenExpiresAt"], 1)
        val refreshUntil = RemoteWire.integer(value["refreshTokenExpiresAt"], accessUntil)
        require(accessUntil > System.currentTimeMillis()) { "收到的连接凭据已到期。" }
        return host.copy(access = GatewayApi.token(value, "accessToken"), refresh = GatewayApi.token(value, "refreshToken"),
            accessUntil = accessUntil, refreshUntil = refreshUntil)
    }

    /** Sign-out ends account sessions while keeping the device identity bound to its original Host. */
    internal fun endDiscoveredSessions(scope: String) {
        var failure: IOException? = null
        for (key in vault.keys().filter { it.startsWith("host:") && it != LEGACY_LOCAL_HOST_KEY }) {
            synchronized(lock(key)) {
                val host = load(key) ?: return@synchronized
                if (host.scope != scope || !host.discovered) return@synchronized
                active.remove(key)?.close()
                try {
                    if (host.access.isNotEmpty()) {
                        val authorized = authorized(host)
                        request(authorized, "link/account/session/" + authorized.deviceId,
                            bearer = authorized.access, delete = true)
                    }
                } catch (error: Exception) {
                    failure = IOException("部分设备的远程会话撤销结果待确认。", error)
                } finally {
                    save(host.cleared())
                    threadCache.clear(key)
                    clearUiState(key)
                }
            }
        }
        failure?.let { throw it }
    }

    /** Explicit removal also revokes the Relay grant, including when the computer is offline. */
    fun forget(key: String) {
        synchronized(lock(key)) {
        val host = load(key) ?: return@synchronized
        active.remove(key)?.close()
        var failure: Exception? = null
        try {
            if (host.access.isNotEmpty()) {
                val authorized = authorized(host)
                if (host.token.isNotEmpty()) {
                    try {
                        open(authorized).use { connection ->
                            val reply = connection.exchange("disconnect", "POST", RemoteWire.encode(obj()),
                                mapOf("content-type" to "application/json"))
                            if (reply.status !in 200..299 && reply.status != 401) throw HostError(reply.status)
                        }
                    } catch (error: Exception) { failure = error }
                }
                request(authorized, "link/devices/" + authorized.deviceId, bearer = authorized.access, delete = true)
            }
        } catch (error: Exception) { failure = error }
        finally {
            if (host.discovered) save(host.cleared()) else vault.remove(key)
            threadCache.clear(key)
            clearUiState(key)
        }
        if (failure != null) throw IOException("本机连接已移除，远程撤销结果待确认。", failure)
        }
    }

    private fun open(host: PairedHost) = HostConnection(LinkRtcRoutes.connect(app, ok, host), host)

    private fun clearUiState(hostKey: String) {
        vault.keys().filter { it.startsWith("ui:$hostKey:") }.forEach(vault::remove)
    }

    private fun save(host: PairedHost) = vault.put(host.key, host.toJson())
    private fun load(key: String): PairedHost? {
        require(key.startsWith("host:"))
        return vault.get(key)?.let(PairedHost::decode)?.also { require(it.key == key) }
    }

    private fun request(host: PairedHost, path: String, body: JsonValue? = null, bearer: String? = null,
                        delete: Boolean = false): JsonValue {
        val request = Request.Builder().url(OriginPolicy.RELAY_ORIGIN + "/api/v1/" + path)
            .header("X-OPL-Account", host.scope).header("Accept", "application/json")
        if (bearer != null) request.header("Authorization", "Bearer $bearer")
        if (body != null) request.post(RemoteWire.encode(body).toRequestBody("application/json".toMediaType()))
        if (delete) request.delete()
        return ok.newCall(request.build()).execute().use { response ->
            val source = response.body?.source() ?: throw IOException("连接服务返回空响应。")
            if (source.request(65537)) throw IOException("连接服务响应过大。")
            val bytes = source.readByteArray()
            if (!response.isSuccessful) {
                val code = runCatching { RemoteWire.decode(bytes, 65536)["error"]?.get("code")?.string }.getOrNull()
                throw EnrollmentError(response.code, code)
            }
            if (response.code == 204 && bytes.isEmpty()) JsonValue.Null else RemoteWire.decode(bytes, 65536)
        }
    }

    private class EnrollmentError(val status: Int, val serviceCode: String?) :
        IOException(if (status == 410) "配对链接已过期，请在原设备上重新生成。" else "连接服务未接受请求（HTTP $status）。")

    companion object {
        private const val LEGACY_LOCAL_HOST_KEY = "host:local"
        private const val DEVICE_NAME = "OPL Link Android"
        private const val DEFAULT_CLIENT_VERSION = "0.4.0"

        internal fun resolvedDeviceName(): String {
            val model = android.os.Build.MODEL.orEmpty().trim().filter { !it.isISOControl() }.take(64)
            return if (model.isNotEmpty()) model else DEVICE_NAME
        }
        // More than one Android component can briefly own a repository during recreation.
        private val locks = Array(64) { Any() }
        private fun lock(key: String) = locks[Math.floorMod(key.hashCode(), locks.size)]
        private val active = ConcurrentHashMap<String, HostConnection>()
    }
}
