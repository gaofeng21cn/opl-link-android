package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.LoopbackTarget
import cn.onepersonlab.opl.link.protocol.OriginPolicy
import cn.onepersonlab.opl.link.protocol.RemoteWire
import cn.onepersonlab.opl.link.protocol.RemoteTransportEvidence
import cn.onepersonlab.opl.link.protocol.WireException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.Closeable
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import okio.Buffer
import okio.AsyncTimeout

/** Direct transport to the local OPL Studio Host. It never resolves or follows another origin. */
internal class LoopbackStudioRoute(client: OkHttpClient, internal val port: Int) : LinkRoute {
    private val origin: HttpUrl
    private val client: OkHttpClient
    private val closed = AtomicBoolean()
    private val handles = ConcurrentHashMap<String, ResponseHandle>()

    private class ResponseHandle(val call: okhttp3.Call) : Closeable {
        val reading = AtomicBoolean()
        val response = AtomicReference<okhttp3.Response?>()
        val totalBytes = AtomicLong()

        override fun close() {
            call.cancel()
            response.getAndSet(null)?.close()
        }
    }

    init {
        require(port in 1..65535)
        origin = "http://127.0.0.1:$port/".toHttpUrl()
        this.client = client.newBuilder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    override fun call(params: JsonValue): JsonValue {
        check(!closed.get()) { "本机 Host 连接已关闭" }
        val fields = (params as? JsonValue.Object)?.fields ?: throw WireException("Invalid loopback request")
        return when (params.text("op")) {
            "http.open" -> open(fields)
            "http.read" -> read(fields)
            "close" -> closeHandle(fields)
            else -> throw WireException("Only local Studio HTTP requests are available")
        }
    }

    private fun open(fields: Map<String, JsonValue>): JsonValue {
        require(fields.keys.all { it in OPEN_FIELDS } && fields.keys.containsAll(OPEN_FIELDS - setOf("body")))
        val id = requestId(fields)
        val requestPort = RemoteWire.integer(fields["port"], 1, 65535).toInt()
        require(requestPort == port) { "Loopback port is outside the configured Host origin" }
        val url = url(fields["path"]?.string ?: throw WireException("Missing local Host path"))
        val method = fields["method"]?.string ?: throw WireException("Missing HTTP method")
        require(method in METHODS)
        val headers = requestHeaders(fields["headers"])
        val body = when (val value = fields["body"]) {
            null -> null
            is JsonValue.StringValue -> RemoteWire.decodeBase64(value.value)
            else -> throw WireException("Invalid local Host request body")
        }
        require(body == null || body.size <= MAX_REQUEST_BYTES) { "本机 Host 请求超过大小限制" }
        require(body == null || method in BODY_METHODS)

        val requestBody = when {
            body != null -> body.toRequestBody()
            method in BODY_METHODS -> ByteArray(0).toRequestBody()
            else -> null
        }
        val request = Request.Builder().url(url).method(method, requestBody).apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.build()
        val call = client.newCall(request)
        val handle = ResponseHandle(call)
        require(handles.putIfAbsent(id, handle) == null) { "本机 Host 请求 ID 已在使用" }
        require(handles.size <= MAX_HANDLES) {
            handles.remove(id, handle)
            "本机 Host 并行请求数超限"
        }

        try {
            check(!closed.get() && handles[id] === handle) { "本机 Host 连接已关闭" }
            val openTimeout = object : AsyncTimeout() {
                override fun timedOut() = call.cancel()
            }
            openTimeout.timeout(OPEN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            openTimeout.enter()
            val response = try {
                call.execute().also(handle.response::set)
            } finally {
                openTimeout.exit()
            }
            OriginPolicy().validateResponseStatus(response.code)
            require(response.headers.byteCount() <= MAX_RESPONSE_HEADERS_BYTES)
            check(!closed.get() && handles[id] === handle) { "本机 Host 连接已关闭" }
            return obj(
                "status" to num(response.code.toLong()),
                "headers" to JsonValue.Array(responseHeaders(response).map { (name, value) ->
                    JsonValue.Array(listOf(str(name), str(value)))
                }),
            )
        } catch (error: Exception) {
            handles.remove(id, handle)
            handle.close()
            throw error
        }
    }

    private fun read(fields: Map<String, JsonValue>): JsonValue {
        require(fields.keys == setOf("op", "id"))
        val id = requestId(fields)
        val handle = handles[id] ?: throw IOException("本机 Host 请求已关闭")
        check(handle.reading.compareAndSet(false, true)) { "本机 Host 请求不支持并行读取" }
        try {
            check(!closed.get() && handles[id] === handle) { "本机 Host 连接已关闭" }
            val response = handle.response.get() ?: throw IOException("本机 Host 响应尚未就绪")
            val source = response.body?.source() ?: throw IOException("本机 Host 返回空响应")
            val buffer = Buffer()
            val count = source.read(buffer, MAX_READ_BYTES.toLong())
            val done = count < 0
            val bytes = if (done) ByteArray(0) else buffer.readByteArray(count)
            val total = handle.totalBytes.addAndGet(bytes.size.toLong())
            require(total <= MAX_RESPONSE_BYTES) { "本机 Host 响应超过大小限制" }
            if (done) closeHandle(id)
            return obj("data" to str(RemoteWire.base64(bytes)), "done" to JsonValue.Bool(done))
        } catch (error: Exception) {
            closeHandle(id)
            throw error
        } finally {
            handle.reading.set(false)
        }
    }

    private fun closeHandle(fields: Map<String, JsonValue>): JsonValue {
        require(fields.keys == setOf("op", "id"))
        val id = requestId(fields)
        closeHandle(id)
        return obj("closed" to JsonValue.Bool(true))
    }

    private fun closeHandle(id: String) {
        handles.remove(id)?.close()
    }

    private fun url(path: String): HttpUrl {
        require(path.startsWith(LoopbackTarget.PREFIX) && path.length <= MAX_PATH_BYTES)
        val target = LoopbackTarget.validate(LoopbackTarget.ORIGIN + path)
        return origin.newBuilder().encodedPath(target.rawPath).encodedQuery(target.rawQuery).build()
    }

    private fun requestHeaders(value: JsonValue?): List<Pair<String, String>> {
        val entries = (value as? JsonValue.Array)?.values ?: throw WireException("Missing local Host request headers")
        require(entries.size <= MAX_REQUEST_HEADERS)
        val names = mutableSetOf<String>()
        var totalBytes = 0
        return entries.map { entry ->
            val pair = (entry as? JsonValue.Array)?.values ?: throw WireException("Invalid local Host header")
            require(pair.size == 2)
            val name = pair[0].string?.lowercase() ?: throw WireException("Invalid local Host header")
            val headerValue = pair[1].string ?: throw WireException("Invalid local Host header")
            require(name in REQUEST_HEADERS && names.add(name)) { "Unsupported or duplicate local Host header" }
            require(name.matches(HEADER_NAME) && headerValue.length <= MAX_HEADER_VALUE_BYTES && headerValue.none(Char::isISOControl))
            totalBytes += name.length + headerValue.length
            require(totalBytes <= MAX_REQUEST_HEADERS_BYTES)
            name to headerValue
        }
    }

    private fun responseHeaders(response: okhttp3.Response): List<Pair<String, String>> =
        RESPONSE_HEADERS.mapNotNull { name -> response.header(name)?.let { name to it } }

    private fun requestId(fields: Map<String, JsonValue>): String {
        val id = fields["id"]?.string ?: throw WireException("Missing local Host request ID")
        require(id.matches(REQUEST_ID))
        return id
    }

    override fun evidence(): RemoteTransportEvidence? = null

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        handles.values.toList().forEach { handle ->
            handles.entries.removeIf { it.value === handle }
            handle.close()
        }
    }

    private companion object {
        const val MAX_HANDLES = 16
        const val MAX_REQUEST_BYTES = 1024 * 1024
        const val MAX_RESPONSE_BYTES = 64L * 1024 * 1024
        const val MAX_READ_BYTES = 256 * 1024
        const val MAX_PATH_BYTES = 8192
        const val MAX_REQUEST_HEADERS = 16
        const val MAX_REQUEST_HEADERS_BYTES = 32 * 1024
        const val MAX_HEADER_VALUE_BYTES = 8192
        const val MAX_RESPONSE_HEADERS_BYTES = 32 * 1024L
        const val OPEN_TIMEOUT_SECONDS = 20L
        val REQUEST_ID = Regex("[A-Za-z0-9-]{1,128}")
        val HEADER_NAME = Regex("[a-z0-9!#$%&'*+.^_`|~-]+")
        val METHODS = setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
        val BODY_METHODS = setOf("POST", "PUT", "PATCH", "DELETE")
        val REQUEST_HEADERS = setOf("authorization", "content-type", "accept", "if-match", "accept-encoding")
        val RESPONSE_HEADERS = setOf(
            "content-type", "content-encoding", "content-length", "content-disposition", "cache-control",
            "etag", "if-match", "x-content-type-options", "x-opl-file-size", "x-opl-file-offset", "x-opl-file-eof",
        )
        val OPEN_FIELDS = setOf("op", "id", "port", "path", "method", "headers", "body")
    }
}
