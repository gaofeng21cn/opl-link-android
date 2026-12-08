package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.*
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream

class LinkResponse(val status: Int, val headers: Map<String, String>, val body: ByteArray)
class HostError(
    val status: Int,
    val code: String? = null,
    val serverMessage: String? = null,
) : IOException(serverMessage?.takeIf { it.isNotBlank() } ?: "电脑返回 HTTP $status")

/** The connection is bound to exactly one transport epoch. Handles never migrate. */
class HostConnection private constructor(
    private val route: LinkRoute,
    private var host: PairedHost?,
    private val localHost: LocalHostCredentials?,
) : Closeable {
    internal constructor(route: LinkRoute, host: PairedHost) : this(route, host, null)
    internal constructor(route: LinkRoute, localHost: LocalHostCredentials) : this(route, null, localHost)

    lateinit var capabilities: HostCapabilities
        private set
    var cwd: String? = null
        private set
    private var acceptsGzip = false
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)
    private val expectedHostId: String get() = localHost?.hostId ?: host?.ownerId.orEmpty()
    private val accessToken: String get() = localHost?.token ?: host?.token.orEmpty()
    private val loopbackPort: Int get() = (route as? LoopbackStudioRoute)?.port ?: LEGACY_LOOPBACK_PORT

    init {
        require(localHost == null || route is LoopbackStudioRoute) {
            "Local Host credentials require the direct loopback route"
        }
    }

    internal fun claim(code: String?): PairedHost {
        val currentHost = host ?: throw IllegalStateException("本机 Host 不支持远程配对")
        val value = json(if (code == null) "account/claim" else "claim",
            obj("deviceName" to str(LinkRepository.resolvedDeviceName()), "code" to code?.let(::str)))
        require(value.text("schema") == LinkInvokeRequest.SCHEMA)
        val owner = value["host"] ?: throw WireException("Missing Host")
        require(value["device"]?.text("id")?.isNotBlank() == true)
        val token = value.text("token")
        require(token.isNotBlank() && token.length <= 8192 && token.all { it.code in 33..126 })
        val ownerId = owner.text("id")
        require(ownerId.isNotBlank() && (currentHost.ownerId.isEmpty() || currentHost.ownerId == ownerId))
        host = currentHost.copy(token = token, ownerId = ownerId, name = owner["name"]?.string ?: currentHost.name)
        return checkNotNull(host)
    }

    fun bootstrap(): HostCapabilities {
        val value = json("bootstrap")
        require(expectedHostId.isNotEmpty() && value["host"]?.text("id") == expectedHostId)
        capabilities = HostCapabilities.decode(value)
        cwd = value["cwd"]?.string
        acceptsGzip = value["capabilities"]?.items()?.any { it.string == "gzipResponse" } == true
        return capabilities
    }

    fun invoke(method: LinkInvokeMethod, payload: JsonValue.Object = obj(), requestId: String = UUID.randomUUID().toString()): JsonValue {
        val id = payload["harnessId"]?.string
        val resolved = if (capabilities.legacyStudio) "codex" else id
        if (method.mutates || resolved != null) {
            require(id == null || id == resolved)
            val harness = capabilities.harnesses.singleOrNull { it.id == resolved }
                ?: throw WireException("请选择操作所属的电脑和 Harness")
            require(harness.supports(method)) { "当前 Harness 不支持此操作" }
        }
        val routed = if (capabilities.legacyStudio) JsonValue.Object(payload.fields - "harnessId") else payload
        val result = json("invoke", LinkInvokeRequest(method, routed, requestId).toJson(),
            if (method == LinkInvokeMethod.readThread) 64 * 1024 * 1024 else 8 * 1024 * 1024)
        return result["result"] ?: throw WireException("Missing invocation result")
    }

    private fun json(route: String, value: JsonValue? = null, maximum: Int = 8 * 1024 * 1024): JsonValue {
        val headers = mutableMapOf("accept" to "application/json")
        if (value != null) headers["content-type"] = "application/json"
        if (acceptsGzip) headers["accept-encoding"] = "gzip"
        val response = exchange(route, if (value != null) "POST" else "GET", value?.let(RemoteWire::encode), headers, maximum)
        if (response.status !in 200..299) {
            val parsed = runCatching { RemoteWire.decode(response.body, maximum) }.getOrNull()
            val err = parsed?.get("error")
            throw HostError(response.status, err?.get("code")?.string, err?.get("message")?.string)
        }
        return RemoteWire.decode(response.body, maximum)
    }

    fun exchange(route: String, method: String = "GET", body: ByteArray? = null,
                 headers: Map<String, String> = emptyMap(), maximum: Int = 8 * 1024 * 1024): LinkResponse {
        require(maximum in 1..64 * 1024 * 1024)
        return withHandle(route, method, body, headers) { id, status, metadata ->
            val collected = ByteArrayOutputStream()
            read(id) { chunk ->
                require(chunk.size <= maximum - collected.size()) { "响应超过大小限制" }
                collected.write(chunk)
                true
            }
            val raw = collected.toByteArray()
            val bytes = when (metadata["content-encoding"]?.lowercase(Locale.ROOT)) {
                null, "identity" -> raw
                "gzip" -> GZIPInputStream(raw.inputStream()).use { input ->
                    val result = ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    while (true) {
                        val size = input.read(buffer)
                        if (size < 0) break
                        require(size <= maximum - result.size()) { "解压后的响应超过大小限制" }
                        result.write(buffer, 0, size)
                    }
                    result.toByteArray()
                }
                else -> throw WireException("不支持的内容编码")
            }
            LinkResponse(status, metadata, bytes)
        }
    }

    /** Blocks on a background reader until rollover, EOF or close. */
    fun consumeEvents(onEvent: (OwnerEvent) -> Unit) {
        withHandle("events", "GET", null, mapOf("accept" to "text/event-stream")) { id, status, metadata ->
            if (status != 200) throw HostError(status)
            require(metadata["content-type"]?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) == "text/event-stream")
            val parser = SseByteParser()
            try {
                read(id) { bytes ->
                    parser.feed(bytes).forEach(onEvent)
                    !parser.rolloverRequired
                }
            } finally { parser.finish() }
        }
    }

    private fun <T> withHandle(route: String, method: String, body: ByteArray?, headers: Map<String, String>,
                               block: (String, Int, Map<String, String>) -> T): T {
        check(!closed.get())
        require(method in setOf("GET", "POST", "PUT", "DELETE", "HEAD", "PATCH"))
        require(route.isNotBlank() && !route.startsWith('/') && '\\' !in route)
        val path = if (localHost == null) {
            val target = LoopbackTarget.validate(LoopbackTarget.ORIGIN + LoopbackTarget.PREFIX + route)
            target.rawPath + (target.rawQuery?.let { "?$it" } ?: "")
        } else {
            require('#' !in route && '%' !in route.substringBefore('?'))
            LoopbackTarget.PREFIX + route
        }
        val id = UUID.randomUUID().toString()
        val pairs = headers.map { (key, value) ->
            val name = key.lowercase(Locale.ROOT)
            require(name in setOf("accept", "accept-encoding", "content-type", "if-match"))
            require(value.none { it.isISOControl() })
            JsonValue.Array(listOf(str(name), str(value)))
        }.toMutableList()
        if (accessToken.isNotEmpty() && route !in setOf("claim", "account/claim"))
            pairs.add(JsonValue.Array(listOf(str("authorization"), str("Bearer " + accessToken))))
        val head = this.route.call(obj("op" to str("http.open"), "id" to str(id), "port" to num(loopbackPort.toLong()),
            "path" to str(path), "method" to str(method), "headers" to JsonValue.Array(pairs),
            "body" to body?.let { str(RemoteWire.base64(it)) }))
        try {
            val status = RemoteWire.integer(head["status"], 100, 599).toInt()
            OriginPolicy().validateResponseStatus(status)
            val metadata = mutableMapOf<String, String>()
            for (entry in head["headers"]?.items() ?: throw WireException("Missing headers")) {
                val pair = entry.items()
                require(pair.size == 2)
                val name = pair[0].string?.lowercase(Locale.ROOT) ?: throw WireException("Invalid header")
                val value = pair[1].string ?: throw WireException("Invalid header")
                require(name.matches(HEADER_NAME) && value.none { it == '\r' || it == '\n' } && metadata.put(name, value) == null)
            }
            return block(id, status, metadata)
        } finally {
            if (!closed.get()) runCatching { this.route.call(obj("op" to str("close"), "id" to str(id))) }
        }
    }

    private fun read(id: String, receive: (ByteArray) -> Boolean) {
        do {
            check(!closed.get())
            val chunk = route.call(obj("op" to str("http.read"), "id" to str(id)))
            val data = RemoteWire.decodeBase64(chunk.text("data"))
            require(data.size <= 1024 * 1024)
            val done = chunk["done"]?.boolean ?: throw WireException("Invalid read response")
            if (!receive(data)) return
        } while (!done)
    }

    fun evidence(): RemoteTransportEvidence? = route.evidence()
    override fun close() {
        if (closed.compareAndSet(false, true)) route.close()
    }

    private companion object {
        const val LEGACY_LOOPBACK_PORT = 43177
        val HEADER_NAME = Regex("[a-z0-9!#$%&'*+.^_`|~-]+")
    }
}
