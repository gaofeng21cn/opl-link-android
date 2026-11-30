package cn.onepersonlab.opl.link.transport

import android.content.Context
import cn.onepersonlab.opl.link.protocol.*
import org.webrtc.*
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * One ordered data-only ICE/DTLS/SCTP peer. All JNI operations, including disposal,
 * run on our serial executor; libwebrtc callbacks never wait for that executor.
 */
internal class LinkRtc(
    private val context: Context,
    private val events: Events,
) : Closeable {
    interface Events {
        fun signal(type: String, payload: JsonValue.Object)
        fun path(path: RtcSelectedPath)
        fun ciphertext(bytes: ByteArray)
        fun unavailable()
    }

    private val queue = Executors.newSingleThreadScheduledExecutor()
    private val closed = AtomicBoolean()
    private val scheduled = AtomicInteger()
    private val outgoing = RtcChunkCodec()
    private val incoming = RtcChunkCodec()
    private var peer: PeerConnection? = null
    private var channel: DataChannel? = null
    private var startingAnswer = false
    private var remoteSet = false
    private var localSet = false
    private var open = false
    private var lastPair: RtcSelectedPath? = null
    private val pendingRemote = ArrayList<IceCandidate>()
    private val pendingLocal = ArrayList<IceCandidate>()

    private fun post(delay: Long = 0, action: () -> Unit) {
        if (closed.get()) return
        if (scheduled.incrementAndGet() > 1024) {
            scheduled.decrementAndGet()
            events.unavailable()
            return
        }
        try {
            queue.schedule({
                scheduled.decrementAndGet()
                if (!closed.get()) try { action() }
                catch (_: Exception) { events.unavailable() }
                catch (_: LinkageError) { events.unavailable() }
            }, delay, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) { scheduled.decrementAndGet() }
    }

    fun start(servers: List<RtcIceServer>, turnOnly: Boolean, timeoutMs: Long) = post {
        val iceServers = servers.map { server ->
            PeerConnection.IceServer.builder(server.urls)
                .setUsername(server.username.orEmpty()).setPassword(server.credential.orEmpty()).createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = if (turnOnly) PeerConnection.IceTransportsType.RELAY else PeerConnection.IceTransportsType.ALL
        }
        val pc = checkNotNull(sharedFactory(context).createPeerConnection(config, peerObserver))
        peer = pc
        val dc = checkNotNull(pc.createDataChannel("dsh", DataChannel.Init().apply { ordered = true }))
        channel = dc
        dc.registerObserver(channelObserver)
        pc.createOffer(object : DescriptionObserver() {
            override fun onCreateSuccess(description: SessionDescription) = post {
                pc.setLocalDescription(object : DescriptionObserver() {
                    override fun onSetSuccess() = post {
                        events.signal("signal.offer", obj("sdp" to str(description.description)))
                        localSet = true
                        pendingLocal.forEach(::signalCandidate)
                        pendingLocal.clear()
                    }
                }, description)
            }
        }, MediaConstraints())
        post(timeoutMs) { if (lastPair == null) events.unavailable() }
    }

    fun answer(sdp: String) = post {
        require(!startingAnswer && sdp.isNotEmpty() && sdp.toByteArray().size < 64 * 1024)
        startingAnswer = true
        val pc = checkNotNull(peer)
        pc.setRemoteDescription(object : DescriptionObserver() {
            override fun onSetSuccess() = post {
                remoteSet = true
                pendingRemote.forEach { check(pc.addIceCandidate(it)) }
                pendingRemote.clear()
            }
        }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
    }

    fun candidate(payload: JsonValue) = post {
        val sdp = payload.text("candidate")
        require(sdp.isNotEmpty() && sdp.toByteArray().size <= 16 * 1024)
        val mid = payload["sdpMid"]
        require(mid == null || mid == JsonValue.Null || mid.string != null)
        val candidate = IceCandidate(mid?.string, RemoteWire.integer(payload["sdpMLineIndex"], 0, 65535).toInt(), sdp)
        if (remoteSet) check(checkNotNull(peer).addIceCandidate(candidate))
        else { check(pendingRemote.size < 256); pendingRemote += candidate }
    }

    private fun signalCandidate(candidate: IceCandidate) {
        val value = obj("candidate" to str(candidate.sdp), "sdpMid" to (candidate.sdpMid?.let(::str) ?: JsonValue.Null),
            "sdpMLineIndex" to num(candidate.sdpMLineIndex.toLong()))
        events.signal("signal.ice", obj("candidate" to value))
    }

    fun send(bytes: ByteArray) = post {
        val dc = checkNotNull(channel)
        for (frame in outgoing.encode(bytes)) {
            check(dc.bufferedAmount() + frame.size <= 8 * 1024 * 1024)
            check(dc.send(DataChannel.Buffer(ByteBuffer.wrap(frame), true)))
        }
    }

    private inner abstract class DescriptionObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(reason: String) = post { events.unavailable() }
        override fun onSetFailure(reason: String) = post { events.unavailable() }
    }

    private val peerObserver = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate) = post {
            if (localSet) signalCandidate(candidate) else { check(pendingLocal.size < 256); pendingLocal += candidate }
        }
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
            if (state in setOf(PeerConnection.IceConnectionState.FAILED, PeerConnection.IceConnectionState.DISCONNECTED,
                    PeerConnection.IceConnectionState.CLOSED)) post { events.unavailable() }
        }
        override fun onDataChannel(channel: DataChannel) = post {
            channel.close()
            channel.dispose()
            events.unavailable()
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
        override fun onSelectedCandidatePairChanged(event: CandidatePairChangeEvent) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddStream(stream: MediaStream) {}
        override fun onRemoveStream(stream: MediaStream) {}
    }

    private val channelObserver = object : DataChannel.Observer {
        override fun onBufferedAmountChange(amount: Long) {}
        override fun onStateChange() = post {
            when (channel?.state()) {
                DataChannel.State.OPEN -> if (!open) { open = true; inspectPath() }
                DataChannel.State.CLOSING, DataChannel.State.CLOSED -> events.unavailable()
                else -> Unit
            }
        }
        override fun onMessage(buffer: DataChannel.Buffer) {
            if (closed.get()) return
            if (!buffer.binary || buffer.data.remaining() > RtcChunkCodec.CHUNK_BYTES + 12) {
                post { events.unavailable() }
                return
            }
            // The native buffer is valid only until this callback returns.
            val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
            post { incoming.decode(bytes)?.let { require(it.size <= 65535); events.ciphertext(it) } }
        }
    }

    private fun inspectPath() {
        peer?.getStats { report ->
            val stats = report.statsMap.values.filter { it.type in STATS_TYPES }.map { entry ->
                val fields = mutableMapOf<String, JsonValue>("id" to str(entry.id), "type" to str(entry.type))
                for ((key, value) in entry.members) if (key in STATS_FIELDS) when (value) {
                    is String -> fields[key] = str(value)
                    is Boolean -> fields[key] = JsonValue.Bool(value)
                }
                JsonValue.Object(fields)
            }
            val current = RtcSelectedPath.inspect(stats)
            post {
                if (current != null && current != lastPair) {
                    lastPair = current
                    events.path(current)
                }
                post(if (current == null) 90 else 2500) { inspectPath() }
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            queue.execute {
                channel?.unregisterObserver()
                channel?.dispose()
                peer?.dispose()
                queue.shutdownNow()
            }
        } catch (_: RejectedExecutionException) {}
    }

    companion object {
        private val STATS_TYPES = setOf("local-candidate", "remote-candidate", "transport", "candidate-pair")
        private val STATS_FIELDS = setOf("address", "ip", "candidateType", "localCandidateId", "remoteCandidateId",
            "selectedCandidatePairId", "nominated", "selected", "state")
        private var factory: PeerConnectionFactory? = null

        @Synchronized private fun sharedFactory(context: Context): PeerConnectionFactory {
            factory?.let { return it }
            val options = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(options)
            return PeerConnectionFactory.builder().createPeerConnectionFactory().also { factory = it }
        }
    }
}
