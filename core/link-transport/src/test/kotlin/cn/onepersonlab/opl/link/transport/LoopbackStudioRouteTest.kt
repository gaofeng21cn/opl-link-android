package cn.onepersonlab.opl.link.transport

import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.LinkInvokeMethod
import cn.onepersonlab.opl.link.protocol.RemoteWire
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LoopbackStudioRouteTest {
    private val hostId = "00000000-0000-4000-8000-000000000011"
    private val deviceId = "00000000-0000-4000-8000-000000000012"
    private val token = "local-host-bearer-token"

    @Test
    fun localConnectionBootstrapsAndInvokesUsingOnlyTheLocalBearer() = withServer({ request, output ->
        assertEquals("Bearer $token", request.headers["authorization"])
        assertNull(request.headers["x-opl-account"])
        assertNull(request.headers["cookie"])
        when (request.path) {
            "/api/link/bootstrap" -> {
                assertEquals("GET", request.method)
                respond(output, 200, """{"schema":"opl_link_studio_wire.v2","host":{"id":"$hostId","name":"Local Studio"},"cwd":"/workspace","capabilities":["listThreads","readThread"]}""")
            }
            "/api/link/invoke" -> {
                assertEquals("POST", request.method)
                val body = RemoteWire.decode(request.body) as JsonValue.Object
                assertEquals("listThreads", body.text("method"))
                assertEquals("request-1", body.text("requestId"))
                respond(output, 200, """{"result":{"items":[{"id":"thread-1"}]}}""")
            }
            else -> respond(output, 404, "{}")
        }
    }) { server ->
        val route = LoopbackStudioRoute(OkHttpClient(), server.port)
        val connection = HostConnection(route, LocalHostCredentials(hostId, "Local Studio", token, deviceId))
        try {
            val capabilities = connection.bootstrap()
            assertEquals("Local Studio", capabilities.name)
            assertEquals("/workspace", connection.cwd)
            val result = connection.invoke(LinkInvokeMethod.listThreads, requestId = "request-1")
            assertEquals("thread-1", result["items"]?.items()?.single()?.text("id"))
            assertNull(connection.evidence())
        } finally {
            connection.close()
            server.close()
        }
    }

    @Test
    fun rejectsNonLoopbackPortsAbsoluteOriginsAndManagementPathsBeforeConnecting() = withServer({ _, output ->
        respond(output, 200, "{}")
    }) { server ->
        val route = LoopbackStudioRoute(OkHttpClient(), server.port)
        try {
            assertThrows(IllegalArgumentException::class.java) { route.call(open("wrong-port", server.port + 1, "/api/link/bootstrap")) }
            assertThrows(IllegalArgumentException::class.java) { route.call(open("absolute", server.port, "https://example.com/api/link/bootstrap")) }
            assertThrows(IllegalArgumentException::class.java) { route.call(open("traversal", server.port, "/api/link/../bootstrap")) }
            assertThrows(IllegalArgumentException::class.java) { route.call(open("normalized", server.port, "/api/link/unused/../bootstrap")) }
            assertThrows(IllegalArgumentException::class.java) { route.call(open("management", server.port, "/api/link/devices")) }
            assertEquals(0, server.requestCount.get())
        } finally {
            route.close()
            server.close()
        }
    }

    @Test
    fun rejectsRedirectResponsesWithoutFollowingTheirLocation() = withServer({ _, output ->
        respond(output, 302, "redirect", mapOf("Location" to "http://127.0.0.1:1/api/link/bootstrap"))
    }) { server ->
        val route = LoopbackStudioRoute(OkHttpClient(), server.port)
        try {
            assertThrows(IllegalArgumentException::class.java) {
                route.call(open("redirect", server.port, "/api/link/bootstrap"))
            }
            assertEquals(1, server.requestCount.get())
        } finally {
            route.close()
            server.close()
        }
    }

    @Test
    fun longLivedSseReadsIncrementallyAndCloseCancelsThePendingRead() = withServer({ _, output ->
        val initial = "data: {\"method\":\"host/ready\",\"params\":{}}\n\n".toByteArray(StandardCharsets.UTF_8)
        output.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream; charset=utf-8\r\nTransfer-Encoding: chunked\r\n\r\n".toByteArray())
        output.write("${initial.size.toString(16)}\r\n".toByteArray())
        output.write(initial)
        output.write("\r\n".toByteArray())
        output.flush()
        Thread.sleep(10_000)
    }) { server ->
        val route = LoopbackStudioRoute(OkHttpClient(), server.port)
        val id = "sse-handle"
        try {
            val head = route.call(open(id, server.port, "/api/link/events", accept = "text/event-stream"))
            assertEquals(200L, RemoteWire.integer(head["status"]))
            assertEquals("text/event-stream; charset=utf-8", head["headers"]?.items()?.first()?.items()?.last()?.string)
            val first = route.call(obj("op" to str("http.read"), "id" to str(id)))
            assertFalse(first["done"]?.boolean ?: true)
            assertTrue(RemoteWire.decodeBase64(first.text("data")).decodeToString().contains("host/ready"))

            val pending = Executors.newSingleThreadExecutor()
            try {
                val read = pending.submit<JsonValue> { route.call(obj("op" to str("http.read"), "id" to str(id))) }
                Thread.sleep(100)
                route.call(obj("op" to str("close"), "id" to str(id)))
                assertThrows(Exception::class.java) { read.get(3, TimeUnit.SECONDS) }
                assertThrows(IOException::class.java) { route.call(obj("op" to str("http.read"), "id" to str(id))) }
            } finally {
                pending.shutdownNow()
            }
        } finally {
            route.close()
            server.close()
        }
    }

    private class MockRequest(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)

    private class MockServer(private val handler: (MockRequest, OutputStream) -> Unit) : Closeable {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val executor = Executors.newCachedThreadPool()
        private val clients = ConcurrentHashMap.newKeySet<Socket>()
        private val accepting = AtomicInteger(1)
        val requestCount = AtomicInteger()
        val port: Int get() = socket.localPort

        init {
            executor.execute {
                while (accepting.get() == 1) {
                    try {
                        val client = socket.accept()
                        clients.add(client)
                        executor.execute { serve(client) }
                    } catch (_: IOException) {
                        if (accepting.get() == 1) throw IllegalStateException("Mock server accept failed")
                    }
                }
            }
        }

        private fun serve(client: Socket) {
            client.use { connection ->
                try {
                    connection.soTimeout = 5000
                    val input = connection.getInputStream()
                    val requestLine = input.readAsciiLine().split(' ')
                    require(requestLine.size == 3)
                    val headers = linkedMapOf<String, String>()
                    while (true) {
                        val line = input.readAsciiLine()
                        if (line.isEmpty()) break
                        val separator = line.indexOf(':')
                        require(separator > 0)
                        headers[line.substring(0, separator).lowercase()] = line.substring(separator + 1).trim()
                    }
                    val size = headers["content-length"]?.toIntOrNull() ?: 0
                    require(size in 0..(1024 * 1024))
                    val body = ByteArray(size)
                    input.readFully(body)
                    requestCount.incrementAndGet()
                    handler(MockRequest(requestLine[0], requestLine[1], headers, body), connection.getOutputStream())
                } catch (_: IOException) {
                    // A cancelled SSE body closes its socket while the fixture is writing.
                } finally {
                    clients.remove(connection)
                }
            }
        }

        override fun close() {
            if (accepting.getAndSet(0) == 0) return
            socket.close()
            clients.toList().forEach { runCatching { it.close() } }
            executor.shutdownNow()
            executor.awaitTermination(2, TimeUnit.SECONDS)
        }
    }

    private fun withServer(handler: (MockRequest, OutputStream) -> Unit, block: (MockServer) -> Unit) {
        val server = MockServer(handler)
        try { block(server) }
        finally { server.close() }
    }

    private fun open(id: String, port: Int, path: String, accept: String = "application/json") = obj(
        "op" to str("http.open"), "id" to str(id), "port" to num(port.toLong()), "path" to str(path),
        "method" to str("GET"), "headers" to JsonValue.Array(listOf(
            JsonValue.Array(listOf(str("authorization"), str("Bearer $token"))),
            JsonValue.Array(listOf(str("accept"), str(accept))),
        )),
    )

    private fun respond(output: OutputStream, status: Int, body: String, headers: Map<String, String> = emptyMap()) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val reason = when (status) { 200 -> "OK"; 302 -> "Found"; 404 -> "Not Found"; else -> "Response" }
        val responseHeaders = headers + mapOf("Content-Type" to "application/json; charset=utf-8", "Content-Length" to bytes.size.toString(), "Connection" to "close")
        output.write("HTTP/1.1 $status $reason\r\n".toByteArray())
        responseHeaders.forEach { (name, value) -> output.write("$name: $value\r\n".toByteArray()) }
        output.write("\r\n".toByteArray())
        output.write(bytes)
        output.flush()
    }

}

private fun InputStream.readAsciiLine(): String {
    val bytes = ByteArrayOutputStream()
    while (true) {
        val next = read()
        if (next < 0) throw IOException("Unexpected end of request")
        if (next == '\n'.code) break
        if (next != '\r'.code) bytes.write(next)
        require(bytes.size() <= 16 * 1024)
    }
    return bytes.toString(StandardCharsets.US_ASCII)
}

private fun InputStream.readFully(target: ByteArray) {
    var offset = 0
    while (offset < target.size) {
        val count = read(target, offset, target.size - offset)
        if (count < 0) throw IOException("Incomplete request body")
        offset += count
    }
}
