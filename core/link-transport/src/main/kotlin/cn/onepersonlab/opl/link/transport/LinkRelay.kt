package cn.onepersonlab.opl.link.transport

import android.content.Context
import cn.onepersonlab.opl.link.protocol.*
import okhttp3.*
import okio.ByteString
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** A single attempt owns the WSS control socket, selected data path, counters and pinned IK. */
internal class LinkRelay(
    client: OkHttpClient,
    private val host: PairedHost,
    private val endpoint: LinkRtcEndpoint = LinkRtcEndpoint.production,
    private val attempt: LinkRouteAttempt = LinkRouteAttempt.RELAY,
    private val context: Context? = null,
    private val triedDirect: Boolean = false,
) : WebSocketListener(), LinkRoute {
    private val client = client.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).pingInterval(25, TimeUnit.SECONDS).build()
    private enum class Phase { NEW, HELLO, CONNECTING, RTC, HANDSHAKE, READY, CLOSED }
    private var phase = Phase.NEW
    private var socket: WebSocket? = null
    private var noise: NoiseIkChannel? = null
    private var rtc: LinkRtc? = null
    private val framing = SecureMessageCodec()
    private val connected = CompletableFuture<Unit>()
    private val pending = mutableMapOf<String, CompletableFuture<JsonValue>>()
    private val earlyCiphertexts = ArrayList<ByteArray>()
    private var connectionId = ""
    private var available = emptyList<String>()
    private var selected: TransportPath? = null
    private var selectedPair: RtcSelectedPath? = null
    private var incoming = 0L
    private var outgoing = 0L
    private var earlyCiphertextBytes = 0
    private var bytesIn = 0L
    private var bytesOut = 0L
    private var rtcTimeoutMs = 12_000L
    private var controlMax = 64 * 1024
    private var relayMax = 1024 * 1024

    fun connect() {
        synchronized(this) {
            check(phase == Phase.NEW)
            phase = Phase.HELLO
            require(RemoteWire.decodeBase64Url(host.scope).size == 32)
            val request = Request.Builder().url(endpoint.connectUrl).header("X-OPL-Account", host.scope)
                .header("Sec-WebSocket-Protocol", "opl-link.v1, opl-account." + host.scope).build()
            socket = client.newWebSocket(request, this)
        }
        try { connected.get(40, TimeUnit.SECONDS) }
        catch (error: ExecutionException) { throw error.cause ?: error }
        catch (error: TimeoutException) {
            synchronized(this) {
                val cause = if (phase == Phase.RTC) LinkRtcUnavailable() else IOException("与设备建立连接超时")
                finish(cause)
                throw cause
            }
        } catch (error: InterruptedException) { close(); Thread.currentThread().interrupt(); throw error }
    }

    @Synchronized override fun onOpen(webSocket: WebSocket, response: Response) = guarded {
        check(phase == Phase.HELLO)
        val capabilities = attempt.preferences.map { str("transport.$it") }
        send("hello", obj("role" to str("client"), "deviceId" to str(host.deviceId),
            "accessToken" to str(host.access), "protocols" to JsonValue.Array(listOf(num(1))),
            "capabilities" to JsonValue.Array(capabilities)))
    }

    @Synchronized override fun onMessage(webSocket: WebSocket, text: String) = guarded {
        require(text.length <= relayMax)
        val bytes = text.toByteArray()
        require(bytes.size <= relayMax)
        val message = RemoteWire.decodeEnvelope(bytes)
        require(message.type == "relay" || bytes.size <= controlMax)
        val payload = message.payload
        when (message.type) {
            "hello.ack" -> {
                check(phase == Phase.HELLO && RemoteWire.integer(payload["protocol"]) == 1L)
                available = attempt.negotiate(payload)
                controlMax = RemoteWire.integer(payload["maxControlFrameBytes"], 1, controlMax.toLong()).toInt()
                relayMax = RemoteWire.integer(payload["maxRelayFrameBytes"], 1, relayMax.toLong()).toInt()
                payload["webrtcFallbackTimeoutMs"]?.let { rtcTimeoutMs = RemoteWire.integer(it, 1).coerceIn(6000,12000) }
                phase = Phase.CONNECTING
                send("connect.request", obj("hostDeviceId" to str(host.hostId),
                    "preferredTransports" to JsonValue.Array(available.map(::str))))
            }
            "connect.accepted" -> {
                check(phase == Phase.CONNECTING && payload["relayEndpoint"] in listOf(null, JsonValue.Null))
                connectionId = payload.text("connectionId")
                require(connectionId.isNotEmpty() && connectionId.toByteArray().size <= 128 && '\u0000' !in connectionId)
                if (attempt == LinkRouteAttempt.RELAY) startNoise(TransportPath.relay) else openRtc()
            }
            "signal.answer" -> {
                verifyTarget(payload)
                check(phase == Phase.RTC)
                checkNotNull(rtc).answer(payload.text("sdp"))
            }
            "signal.ice" -> {
                verifyTarget(payload)
                checkNotNull(rtc).candidate(checkNotNull(payload["candidate"]))
            }
            "secure.handshake" -> {
                check(phase == Phase.HANDSHAKE && RemoteWire.integer(payload["step"]) == 2L)
                verifyTarget(payload)
                noise!!.readHandshake(RemoteWire.decodeBase64Url(payload.text("data")))
                earlyCiphertexts.forEach(::receiveEncrypted)
                earlyCiphertexts.clear()
                earlyCiphertextBytes = 0
                phase = Phase.READY
                connected.complete(Unit)
            }
            "transport.selected" -> {
                verifyTarget(payload)
                val reported = payload.text("transport")
                require(reported in available)
                selected?.let { require(it.name == reported) }
            }
            "relay" -> {
                verifyTarget(payload)
                check(phase == Phase.READY && selected == TransportPath.relay && RemoteWire.integer(payload["counter"]) == incoming++)
                receiveEncrypted(RemoteWire.decodeBase64Url(payload.text("ciphertext")))
            }
            "ping" -> { require(payload.text("nonce").isNotEmpty()); send("pong", payload) }
            "pong" -> Unit
            "error", "connect.rejected" -> when (payload["code"]?.string) {
                "TOKEN_EXPIRED", "AUTH_INVALID", "UNAUTHORIZED", "AUTH_REQUIRED" -> finish(HostError(401))
                "RELAY_NOT_ENTITLED" -> finish(RelayNotEntitledException())
                else -> close()
            }
            else -> throw IOException("连接已结束")
        }
    }

    private fun openRtc() {
        phase = Phase.RTC
        val native = LinkRtc(requireNotNull(context), object : LinkRtc.Events {
            override fun signal(type: String, payload: JsonValue.Object) = synchronized(this@LinkRelay) {
                guarded { send(type, JsonValue.Object(payload.fields + target().fields)) }
            }
            override fun path(path: RtcSelectedPath) = synchronized(this@LinkRelay) {
                guarded {
                    val allowed = if (attempt == LinkRouteAttempt.TURN) path.transport == TransportPath.turn
                        else path.transport in setOf(TransportPath.lan, TransportPath.p2p)
                    if (!allowed || path.transport.name !in available) throw LinkRtcUnavailable()
                    val previous = selected
                    if (previous == null) startNoise(path.transport)
                    else if (previous != path.transport) throw IOException("网络路径已改变，请重新连接")
                    selectedPair = path
                }
            }
            override fun ciphertext(bytes: ByteArray) = synchronized(this@LinkRelay) {
                guarded {
                    if (phase == Phase.READY) receiveEncrypted(bytes)
                    else {
                        check(phase == Phase.HANDSHAKE && earlyCiphertexts.size < 8 && bytes.size <= 65535 && earlyCiphertextBytes + bytes.size <= 512 * 1024)
                        earlyCiphertexts += bytes
                        earlyCiphertextBytes += bytes.size
                    }
                }
            }
            override fun unavailable() = synchronized(this@LinkRelay) {
                if (attempt != LinkRouteAttempt.RELAY && phase == Phase.RTC) finish(LinkRtcUnavailable())
                else close()
            }
        })
        rtc = native
        val id = connectionId
        client.dispatcher.executorService.execute {
            try {
                val turn = attempt == LinkRouteAttempt.TURN
                val ice = LinkRtcRoutes.iceServers(client, host, endpoint, id).mapNotNull { it.forAttempt(turn) }
                synchronized(this) {
                    if (phase == Phase.RTC && rtc === native) {
                        if (turn && ice.isEmpty()) finish(LinkRtcUnavailable())
                        else native.start(ice, turn, if (ice.isEmpty()) minOf(4000L, rtcTimeoutMs) else rtcTimeoutMs)
                    }
                }
            } catch (error: HostError) {
                synchronized(this) { finish(error) }
            } catch (_: Exception) { synchronized(this) { finish(IOException("无法获取连接授权")) } }
        }
    }

    private fun startNoise(path: TransportPath) {
        selected = path
        noise = NoiseIkChannel(NoiseIkChannel.Role.INITIATOR, RemoteWire.decodeBase64Url(host.privateKey),
            RemoteWire.decodeBase64Url(host.pinnedKey), NoiseIkChannel.prologue(connectionId, host.hostId, host.deviceId))
        phase = Phase.HANDSHAKE
        send("transport.selected", target("transport" to str(path.name)))
        send("secure.handshake", target("step" to num(1), "data" to str(RemoteWire.base64Url(noise!!.writeHandshake()))))
    }

    private fun receiveEncrypted(ciphertext: ByteArray) {
        val frame = checkNotNull(noise).decrypt(ciphertext)
        bytesIn += ciphertext.size
        val message = framing.decode(frame) ?: return
        val reply = RemoteWire.decodeEnvelope(message)
        if (reply.type == "event") return
        val id = reply.payload.text("requestId")
        when (reply.type) {
            "rpc.response" -> pending.remove(id)?.complete(reply.payload["result"] ?: JsonValue.Null)
            "rpc.error" -> pending.remove(id)?.completeExceptionally(IOException("设备未接受请求"))
            else -> throw IOException("无效的宿主响应")
        }
    }

    override fun call(params: JsonValue): JsonValue {
        val id = UUID.randomUUID().toString()
        val reply = CompletableFuture<JsonValue>()
        synchronized(this) {
            check(phase == Phase.READY)
            val request = RemoteWire.envelope("rpc.request", obj("method" to str("loopback.call"), "params" to params), id)
            pending[id] = reply
            guarded {
                for (frame in framing.encode(RemoteWire.encodeEnvelope(request))) {
                    val cipher = checkNotNull(noise).encrypt(frame)
                    if (selected == TransportPath.relay) {
                        send("relay", target("counter" to num(outgoing++), "ciphertext" to str(RemoteWire.base64Url(cipher))))
                    } else checkNotNull(rtc).send(cipher)
                    bytesOut += cipher.size
                }
            }
        }
        return try { reply.get(30, TimeUnit.SECONDS) }
        catch (error: ExecutionException) { throw error.cause ?: error }
        catch (error: Exception) { close(); throw error }
    }

    @Synchronized override fun evidence(): RemoteTransportEvidence? {
        val path = selected ?: return null
        if (phase != Phase.READY) return null
        return RemoteTransportEvidence(path, bytesOut, bytesIn, selectedPair?.localType, selectedPair?.remoteType,
            selectedPair?.state, directAttempted = attempt == LinkRouteAttempt.DIRECT || triedDirect,
            relayFallback = path == TransportPath.relay && triedDirect)
    }

    private fun verifyTarget(payload: JsonValue) {
        require(connectionId.isNotEmpty() && payload.text("connectionId") == connectionId && payload.text("targetDeviceId") == host.deviceId)
    }
    private fun target(vararg fields: Pair<String, JsonValue>) =
        obj("connectionId" to str(connectionId), "targetDeviceId" to str(host.hostId), *fields)
    private fun send(type: String, payload: JsonValue) {
        val bytes = RemoteWire.encodeEnvelope(RemoteWire.envelope(type, payload))
        check(bytes.size <= if (type == "relay") relayMax else controlMax)
        check(socket?.send(bytes.decodeToString()) == true)
    }
    private inline fun guarded(block: () -> Unit) {
        if (phase != Phase.CLOSED) try { block() }
        catch (error: LinkRtcUnavailable) { finish(error) }
        catch (_: Exception) { close() }
    }
    override fun onMessage(webSocket: WebSocket, bytes: ByteString) = close()
    @Synchronized override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        if (response?.code == 401) finish(HostError(401)) else close()
    }
    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) = close()
    override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = close()
    @Synchronized override fun close() = finish(IOException("与设备的连接已关闭"))

    private fun finish(error: IOException) {
        if (phase == Phase.CLOSED) return
        phase = Phase.CLOSED
        rtc?.close()
        noise?.close()
        earlyCiphertexts.clear()
        earlyCiphertextBytes = 0
        socket?.cancel()
        connected.completeExceptionally(error)
        pending.values.forEach { it.completeExceptionally(error) }
        pending.clear()
    }
}
