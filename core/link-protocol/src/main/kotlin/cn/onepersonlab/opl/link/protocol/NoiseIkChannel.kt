package cn.onepersonlab.opl.link.protocol

import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.math.ec.rfc7748.X25519
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Fixed-suite Noise IK. Both roles authenticate the remote static key pinned by the caller. */
class NoiseIkChannel(
    private val role: Role,
    privateKey: ByteArray,
    remotePublicKey: ByteArray,
    prologue: ByteArray,
    ephemeralPrivateKey: ByteArray? = null,
) : AutoCloseable {
    enum class Role { INITIATOR, RESPONDER }
    data class Counters(val sending: ULong, val receiving: ULong)

    private enum class Step { WRITE_ONE, READ_ONE, WRITE_TWO, READ_TWO, TRANSPORT, CLOSED }

    private val localStatic = checkedKey(privateKey)
    private val pinnedStatic = checkedKey(remotePublicKey)
    private val localEphemeral = ephemeralPrivateKey?.let(::checkedKey) ?: generatePrivateKey()
    private var remoteEphemeral: ByteArray? = null
    private var handshake: SymmetricState? = SymmetricState(
        prologue,
        if (role == Role.INITIATOR) pinnedStatic else publicKey(localStatic),
    )
    private var sender: CipherState? = null
    private var receiver: CipherState? = null
    private var step = if (role == Role.INITIATOR) Step.WRITE_ONE else Step.READ_ONE

    val complete: Boolean @Synchronized get() = step == Step.TRANSPORT
    val closed: Boolean @Synchronized get() = step == Step.CLOSED
    val counters: Counters @Synchronized get() = Counters(sender?.nonce ?: 0uL, receiver?.nonce ?: 0uL)

    @Synchronized
    fun writeHandshake(payload: ByteArray = byteArrayOf()): ByteArray = guarded {
        val state = requireNotNull(handshake)
        when (step) {
            Step.WRITE_ONE -> {
                wireCheck(payload.size <= MAX_FRAME_BYTES - MESSAGE_ONE_OVERHEAD)
                val ephemeral = publicKey(localEphemeral)
                state.mixHash(ephemeral)
                state.mixDh(localEphemeral, pinnedStatic) // es
                val staticCiphertext = state.encryptAndHash(publicKey(localStatic))
                state.mixDh(localStatic, pinnedStatic) // ss
                val message = ephemeral + staticCiphertext + state.encryptAndHash(payload)
                step = Step.READ_TWO
                message
            }
            Step.WRITE_TWO -> {
                wireCheck(payload.size <= MAX_FRAME_BYTES - MESSAGE_TWO_OVERHEAD)
                val ephemeral = publicKey(localEphemeral)
                state.mixHash(ephemeral)
                state.mixDh(localEphemeral, requireNotNull(remoteEphemeral)) // ee
                state.mixDh(localEphemeral, pinnedStatic) // se
                val message = ephemeral + state.encryptAndHash(payload)
                split(state)
                message
            }
            else -> throw WireException("Unexpected Noise handshake write")
        }
    }

    @Synchronized
    fun readHandshake(message: ByteArray): ByteArray = guarded {
        val state = requireNotNull(handshake)
        when (step) {
            Step.READ_ONE -> {
                wireCheck(message.size in MESSAGE_ONE_OVERHEAD..MAX_FRAME_BYTES)
                val ephemeral = message.copyOfRange(0, KEY_BYTES)
                state.mixHash(ephemeral)
                state.mixDh(localStatic, ephemeral) // es
                val staticEnd = 2 * KEY_BYTES + TAG_BYTES
                val remoteStatic = state.decryptAndHash(message.copyOfRange(KEY_BYTES, staticEnd))
                wireCheck(MessageDigest.isEqual(remoteStatic, pinnedStatic), "Noise peer pin mismatch")
                state.mixDh(localStatic, remoteStatic) // ss
                val payload = state.decryptAndHash(message.copyOfRange(staticEnd, message.size))
                remoteEphemeral = ephemeral
                step = Step.WRITE_TWO
                payload
            }
            Step.READ_TWO -> {
                wireCheck(message.size in MESSAGE_TWO_OVERHEAD..MAX_FRAME_BYTES)
                val ephemeral = message.copyOfRange(0, KEY_BYTES)
                state.mixHash(ephemeral)
                state.mixDh(localEphemeral, ephemeral) // ee
                state.mixDh(localStatic, ephemeral) // se
                val payload = state.decryptAndHash(message.copyOfRange(KEY_BYTES, message.size))
                split(state)
                payload
            }
            else -> throw WireException("Unexpected Noise handshake read")
        }
    }

    @Synchronized
    fun encrypt(plaintext: ByteArray): ByteArray = guarded {
        wireCheck(plaintext.size <= MAX_FRAME_BYTES - TAG_BYTES, "Noise frame size limit exceeded")
        requireNotNull(sender).crypt(true, EMPTY, plaintext)
    }

    @Synchronized
    fun decrypt(ciphertext: ByteArray): ByteArray = guarded {
        wireCheck(ciphertext.size in TAG_BYTES..MAX_FRAME_BYTES, "Invalid Noise frame size")
        requireNotNull(receiver).crypt(false, EMPTY, ciphertext)
    }

    @Synchronized
    override fun close() {
        step = Step.CLOSED
        discardHandshake()
        sender?.clear()
        receiver?.clear()
        sender = null
        receiver = null
    }

    private fun <T> guarded(operation: () -> T): T {
        wireCheck(step != Step.CLOSED, "Noise channel is closed")
        try {
            return operation()
        } catch (error: Exception) {
            close()
            if (error is WireException) throw error
            throw WireException("Noise operation failed")
        }
    }

    private fun split(state: SymmetricState) {
        val (first, second) = state.split()
        sender = if (role == Role.INITIATOR) first else second
        receiver = if (role == Role.INITIATOR) second else first
        discardHandshake()
        step = Step.TRANSPORT
    }

    private fun discardHandshake() {
        handshake?.clear()
        handshake = null
        remoteEphemeral = null
        localStatic.fill(0)
        localEphemeral.fill(0)
    }

    private class CipherState(private val key: ByteArray) {
        var nonce = 0uL
            private set

        fun crypt(encrypt: Boolean, associated: ByteArray, input: ByteArray): ByteArray {
            wireCheck(nonce != ULong.MAX_VALUE, "Noise nonce exhausted")
            val iv = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(0).putLong(nonce.toLong()).array()
            val cipher = ChaCha20Poly1305()
            cipher.init(encrypt, AEADParameters(KeyParameter(key), TAG_BYTES * 8, iv, associated))
            val output = ByteArray(cipher.getOutputSize(input.size))
            val written = cipher.processBytes(input, 0, input.size, output, 0)
            cipher.doFinal(output, written)
            nonce++
            return output
        }

        fun clear() = key.fill(0)
    }

    private class SymmetricState(prologue: ByteArray, responderStatic: ByteArray) {
        private var hash = SUITE.toByteArray(Charsets.US_ASCII).copyOf(KEY_BYTES)
        private var chainingKey = hash.copyOf()
        private var cipher: CipherState? = null

        init {
            mixHash(prologue)
            mixHash(responderStatic)
        }

        fun mixHash(data: ByteArray) {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update(hash)
            hash = digest.digest(data)
        }

        fun mixDh(privateKey: ByteArray, publicKey: ByteArray) {
            val secret = ByteArray(KEY_BYTES)
            try {
                wireCheck(X25519.calculateAgreement(privateKey, 0, publicKey, 0, secret, 0), "Invalid Noise DH key")
                val (next, key) = hkdf(chainingKey, secret)
                chainingKey.fill(0)
                chainingKey = next
                cipher?.clear()
                cipher = CipherState(key)
            } finally {
                secret.fill(0)
            }
        }

        fun encryptAndHash(data: ByteArray): ByteArray =
            requireNotNull(cipher).crypt(true, hash, data).also(::mixHash)

        fun decryptAndHash(data: ByteArray): ByteArray =
            requireNotNull(cipher).crypt(false, hash, data).also { mixHash(data) }

        fun split(): Pair<CipherState, CipherState> {
            val (first, second) = hkdf(chainingKey, EMPTY)
            return CipherState(first) to CipherState(second)
        }

        fun clear() {
            chainingKey.fill(0)
            hash.fill(0)
            cipher?.clear()
        }
    }

    companion object {
        const val SUITE = "Noise_IK_25519_ChaChaPoly_SHA256"
        const val MAX_FRAME_BYTES = 65_535
        private const val KEY_BYTES = 32
        private const val TAG_BYTES = 16
        private const val MESSAGE_ONE_OVERHEAD = KEY_BYTES * 2 + TAG_BYTES * 2
        private const val MESSAGE_TWO_OVERHEAD = KEY_BYTES + TAG_BYTES
        private val EMPTY = byteArrayOf()
        private val random = SecureRandom()

        fun prologue(connectionId: String, hostDeviceId: String, clientDeviceId: String): ByteArray {
            wireCheck(listOf(connectionId, hostDeviceId, clientDeviceId).all { it.isNotEmpty() && '\u0000' !in it })
            return "DSH-REMOTE\u0000v=1\u0000connection=$connectionId\u0000host=$hostDeviceId\u0000client=$clientDeviceId"
                .toByteArray(Charsets.UTF_8)
        }

        fun generatePrivateKey(): ByteArray = ByteArray(KEY_BYTES).also { X25519.generatePrivateKey(random, it) }

        fun publicKey(privateKey: ByteArray): ByteArray {
            wireCheck(privateKey.size == KEY_BYTES, "Invalid Noise key length")
            return ByteArray(KEY_BYTES).also { X25519.generatePublicKey(privateKey, 0, it, 0) }
        }

        private fun checkedKey(key: ByteArray): ByteArray {
            wireCheck(key.size == KEY_BYTES, "Invalid Noise key length")
            return key.copyOf()
        }


        private fun hkdf(chainingKey: ByteArray, input: ByteArray): Pair<ByteArray, ByteArray> {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(chainingKey, "HmacSHA256"))
            val temp = mac.doFinal(input)
            try {
                mac.init(SecretKeySpec(temp, "HmacSHA256"))
                val first = mac.doFinal(byteArrayOf(1))
                mac.update(first)
                return first to mac.doFinal(byteArrayOf(2))
            } finally {
                temp.fill(0)
            }
        }
    }
}
