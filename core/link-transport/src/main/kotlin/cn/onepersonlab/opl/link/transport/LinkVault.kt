package cn.onepersonlab.opl.link.transport

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import cn.onepersonlab.opl.link.protocol.JsonValue
import cn.onepersonlab.opl.link.protocol.RemoteWire
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class LinkVault(context: Context) {
    private val prefs = context.getSharedPreferences("opl.link.vault", Context.MODE_PRIVATE)
    private val key by lazy { loadKey() }

    fun keys(): Set<String> = prefs.all.keys
    fun get(key: String): JsonValue? = prefs.getString(key, null)?.let {
        RemoteWire.decode(decrypt("entry:$key", RemoteWire.decodeBase64(it)))
    }

    fun put(key: String, value: JsonValue) {
        val packed = RemoteWire.base64(encrypt("entry:$key", RemoteWire.encode(value)))
        if (!prefs.edit().putString(key, packed).commit()) throw IOException("无法保存加密凭据。")
    }

    fun remove(key: String) {
        if (!prefs.edit().remove(key).commit()) throw IOException("无法清除加密凭据。")
    }

    fun encrypt(aad: String, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == IV_SIZE)
        cipher.updateAAD(aad.encodeToByteArray())
        return cipher.iv + cipher.doFinal(plain)
    }

    fun decrypt(aad: String, sealed: ByteArray): ByteArray {
        require(sealed.size >= IV_SIZE + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, IV_SIZE))
        cipher.updateAAD(aad.encodeToByteArray())
        return cipher.doFinal(sealed, IV_SIZE, sealed.size - IV_SIZE)
    }

    companion object {
        private const val IV_SIZE = 12
        private const val ALIAS = "cn.onepersonlab.opl.link.vault.v1"
        @Synchronized private fun loadKey(): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            return generator.generateKey()
        }
    }
}
