package cn.onepersonlab.opl.link

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.onepersonlab.opl.link.protocol.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.webrtc.*
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class LinkRtcNativeSmokeTest {
    @Test
    fun arm64LibWebRtcNegotiatesDataChannelAndCarriesNoiseFragments() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vectorFixture = RemoteWire.decode(
            InstrumentationRegistry.getInstrumentation().context.assets.open("noise-ik.json").use { it.readBytes() },
        ) as JsonValue.Object
        val vector = (vectorFixture["vectors"] as? JsonValue.Array)?.values?.firstOrNull() as? JsonValue.Object
            ?: error("Missing test vector")
        val initiatorStatic = vector["staticKeys"]?.get("initiator") as? JsonValue.Object ?: error("Missing initiator key")
        val responderStatic = vector["staticKeys"]?.get("responder") as? JsonValue.Object ?: error("Missing responder key")
        val prologue = RemoteWire.decodeBase64Url(vector["prologue"]?.get("bytes")?.string ?: error("Missing prologue"))
        val initiator = NoiseIkChannel(NoiseIkChannel.Role.INITIATOR,
            RemoteWire.decodeBase64Url(initiatorStatic["privateKey"]?.string ?: error("Missing private key")),
            RemoteWire.decodeBase64Url(responderStatic["publicKey"]?.string ?: error("Missing public key")), prologue,
            RemoteWire.decodeBase64Url(vector["ephemeralPrivateKeys"]?.get("initiator")?.string ?: error("Missing ephemeral")))
        val responder = NoiseIkChannel(NoiseIkChannel.Role.RESPONDER,
            RemoteWire.decodeBase64Url(responderStatic["privateKey"]?.string ?: error("Missing private key")),
            RemoteWire.decodeBase64Url(initiatorStatic["publicKey"]?.string ?: error("Missing public key")), prologue,
            RemoteWire.decodeBase64Url(vector["ephemeralPrivateKeys"]?.get("responder")?.string ?: error("Missing ephemeral")))
        val greeting = ByteArray(100_000) { (it % 251).toByte() }
        val clientSecure = SecureMessageCodec()
        val hostSecure = SecureMessageCodec()
        val clientChunks = RtcChunkCodec()
        val hostChunks = RtcChunkCodec()
        var verified = ByteArray(0)
        val received = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val fixture = DataChannelPair(context, failure, onHostFrame = { bytes ->
            try {
                val plain = responder.decrypt(bytes)
                hostSecure.decode(plain)?.let { verified = it; received.countDown() }
            } catch (error: Throwable) {
                failure.set(error)
                received.countDown()
            }
        })

        try {
            // Validate the shared Noise fixture before exercising both transport fragmenters.
            val handshake = vector["handshake"] as? JsonValue.Object ?: error("Missing handshake vectors")
            val message1 = handshake["message1"] as? JsonValue.Object ?: error("Missing message 1")
            val message2 = handshake["message2"] as? JsonValue.Object ?: error("Missing message 2")
            val first = initiator.writeHandshake(RemoteWire.decodeBase64Url(message1["payload"]?.string ?: error("Missing payload")))
            assertEquals(message1["message"]?.string, RemoteWire.base64Url(first))
            val firstPayload = responder.readHandshake(first)
            assertArrayEquals(RemoteWire.decodeBase64Url(message1["payload"]?.string ?: error("Missing payload")), firstPayload)
            val second = responder.writeHandshake(RemoteWire.decodeBase64Url(message2["payload"]?.string ?: error("Missing payload")))
            assertEquals(message2["message"]?.string, RemoteWire.base64Url(second))
            assertArrayEquals(RemoteWire.decodeBase64Url(message2["payload"]?.string ?: error("Missing payload")), initiator.readHandshake(second))
            assertEquals(0uL, initiator.counters.sending)
            assertEquals(0uL, responder.counters.receiving)

            assertTrue("libwebrtc ICE/data channel failed to open", fixture.open.await(35, TimeUnit.SECONDS))
            for (message in clientSecure.encode(greeting)) {
                val ciphertext = initiator.encrypt(message)
                for (frame in clientChunks.encode(ciphertext)) fixture.send(frame)
            }
            assertTrue("No DataChannel payload arrived", received.await(15, TimeUnit.SECONDS))
            failure.get()?.let { throw AssertionError("DataChannel could not authenticate the payload", it) }
            assertArrayEquals(greeting, verified)
        } finally {
            fixture.close()
            initiator.close()
            responder.close()
        }
    }

    private class DataChannelPair(
        context: Context,
        private val failure: AtomicReference<Throwable?>,
        private val onHostFrame: (ByteArray) -> Unit,
    ) : Closeable {
        val open = CountDownLatch(1)
        private val closed = AtomicReference(false)
        private var factory: PeerConnectionFactory
        private var clientPeer: PeerConnection
        private var hostPeer: PeerConnection
        private lateinit var clientChannel: DataChannel
        private var hostChannel: DataChannel? = null
        private val incoming = RtcChunkCodec()
        private val pendingClientCandidates = mutableListOf<IceCandidate>()
        private val pendingHostCandidates = mutableListOf<IceCandidate>()
        private var clientRemoteReady = false
        private var hostRemoteReady = false

        init {
            val app = context.applicationContext
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions(),
            )
            factory = PeerConnectionFactory.builder().createPeerConnectionFactory()
            clientPeer = peerConnection(clientObserver)
            hostPeer = peerConnection(hostObserver)
            clientChannel = clientPeer.createDataChannel("dsh", DataChannel.Init().apply { ordered = true })
                ?: error("Could not create an ordered WebRTC channel")
            clientChannel.registerObserver(clientChannelObserver())
            clientPeer.createOffer(sdpObserver(onCreate = { offer ->
                clientPeer.setLocalDescription(sdpObserver(onSet = {
                    // Complete ICE gathering before passing the SDP to the in-process responder.
                    awaitGathering(clientPeer) {
                        hostPeer.setRemoteDescription(sdpObserver(onSet = {
                            hostRemoteReady = true
                            pendingHostCandidates.forEach(hostPeer::addIceCandidate)
                            pendingHostCandidates.clear()
                            hostPeer.createAnswer(sdpObserver(onCreate = { answer ->
                                hostPeer.setLocalDescription(sdpObserver(onSet = {
                                    awaitGathering(hostPeer) {
                                        clientPeer.setRemoteDescription(sdpObserver(onSet = {
                                            clientRemoteReady = true
                                            pendingClientCandidates.forEach(clientPeer::addIceCandidate)
                                            pendingClientCandidates.clear()
                                        }), answer)
                                    }
                                }), answer)
                            }), MediaConstraints())
                        }), offer)
                    }
                }), offer)
            }), MediaConstraints())
        }

        fun send(frame: ByteArray) {
            check(!closed.get())
            check(clientChannel.send(DataChannel.Buffer(ByteBuffer.wrap(frame), true)))
        }

        private fun awaitGathering(peer: PeerConnection, ready: () -> Unit) {
            if (peer.iceGatheringState() == PeerConnection.IceGatheringState.COMPLETE) ready()
            else gatheringReady[peer] = ready
        }

        private val gatheringReady = mutableMapOf<PeerConnection, () -> Unit>()

        private fun peerConnection(observer: PeerConnection.Observer) = factory.createPeerConnection(
            PeerConnection.RTCConfiguration(emptyList()).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                iceTransportsType = PeerConnection.IceTransportsType.ALL
            }, observer,
        ) ?: error("Could not create WebRTC peer")

        private fun sdpObserver(
            onCreate: (SessionDescription) -> Unit = {},
            onSet: () -> Unit = {},
        ) = object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) = onCreate(description)
            override fun onSetSuccess() = onSet()
            override fun onCreateFailure(error: String?) = fail("SDP create failed", error)
            override fun onSetFailure(error: String?) = fail("SDP set failed", error)

            private fun fail(operation: String, reason: String?) {
                failure.compareAndSet(null, AssertionError("$operation: ${reason ?: "unknown error"}"))
                open.countDown()
            }
        }

        private fun onCandidate(peerIsClient: Boolean, candidate: IceCandidate) {
            if (peerIsClient) {
                if (hostRemoteReady) hostPeer.addIceCandidate(candidate) else pendingHostCandidates += candidate
            } else {
                if (clientRemoteReady) clientPeer.addIceCandidate(candidate) else pendingClientCandidates += candidate
            }
        }

        private fun baseObserver(client: Boolean) = object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                if (state == PeerConnection.IceConnectionState.FAILED) {
                    failure.compareAndSet(null, AssertionError("ICE connection failed"))
                    open.countDown()
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) gatheringReady.remove(if (client) clientPeer else hostPeer)?.invoke()
            }
            override fun onIceCandidate(candidate: IceCandidate) = onCandidate(client, candidate)
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onDataChannel(channel: DataChannel) {
                if (client) { channel.close(); channel.dispose(); return }
                hostChannel = channel
                channel.registerObserver(hostChannelObserver)
            }
            override fun onRenegotiationNeeded() {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
        }

        private val clientObserver get() = baseObserver(true)
        private val hostObserver get() = baseObserver(false)

        private fun clientChannelObserver() = object : DataChannel.Observer {
            override fun onBufferedAmountChange(amount: Long) {}
            override fun onStateChange() { if (clientChannel.state() == DataChannel.State.OPEN) open.countDown() }
            override fun onMessage(buffer: DataChannel.Buffer) {}
        }
        private val hostChannelObserver = object : DataChannel.Observer {
            override fun onBufferedAmountChange(amount: Long) {}
            override fun onStateChange() {}
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (!buffer.binary) { open.countDown(); return }
                try {
                    val frame = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                    incoming.decode(frame)?.let(onHostFrame)
                } catch (_: Throwable) { open.countDown() }
            }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            clientChannel.unregisterObserver()
            hostChannel?.unregisterObserver()
            clientChannel.close()
            hostChannel?.close()
            clientPeer.dispose()
            hostPeer.dispose()
            factory.dispose()
        }
    }
}
