package satti.ibraheem.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed (AndroidKeyStore) AES-256-GCM box for encrypting sensitive credentials
 * (companion device tokens, VLC passwords, discovery keys) stored in Room / DataStore.
 *
 * Legacy plaintext entries (without the `enc:v1:` prefix) decrypt transparently so existing
 * installations migrate seamlessly on next write. In pure JVM unit tests without AndroidKeyStore,
 * [AndroidKeyStoreKeyProvider] returns null cleanly without crashing.
 */
object LocalSecretBox {

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "lazyass_local_secret_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LEN_BYTES = 12
    private const val TAG_BITS = 128
    internal const val ENCRYPTED_PREFIX = "enc:v1:"

    interface KeyProvider {
        fun getOrCreateKey(): SecretKey?
    }

    private object AndroidKeyStoreKeyProvider : KeyProvider {
        override fun getOrCreateKey(): SecretKey? {
            return try {
                val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
                if (existing != null) return existing

                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(false)
                    .build()
                keyGen.init(spec)
                keyGen.generateKey()
            } catch (_: Throwable) {
                null
            }
        }
    }

    private val secureRandom = SecureRandom()

    @Volatile
    private var keyProvider: KeyProvider = AndroidKeyStoreKeyProvider

    internal fun setKeyProviderForTesting(provider: KeyProvider?) {
        keyProvider = provider ?: AndroidKeyStoreKeyProvider
    }

    fun isEncrypted(value: String): Boolean = value.startsWith(ENCRYPTED_PREFIX)

    fun encrypt(plaintext: String): String {
        if (plaintext.isBlank() || isEncrypted(plaintext)) return plaintext
        val key = keyProvider.getOrCreateKey() ?: return plaintext
        return encryptWithKey(plaintext, key)
    }

    fun decrypt(stored: String): String {
        if (stored.isBlank() || !isEncrypted(stored)) return stored
        val key = keyProvider.getOrCreateKey() ?: return ""
        return decryptWithKey(stored, key) ?: ""
    }

    internal fun encryptWithKey(plaintext: String, key: SecretKey): String {
        val iv = ByteArray(IV_LEN_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return "$ENCRYPTED_PREFIX${CryptoUtil.base64Encode(iv)}:${CryptoUtil.base64Encode(ciphertext)}"
    }

    internal fun decryptWithKey(stored: String, key: SecretKey): String? {
        if (!isEncrypted(stored)) return stored
        val body = stored.removePrefix(ENCRYPTED_PREFIX)
        val sep = body.indexOf(':')
        if (sep <= 0 || sep >= body.length - 1) return null
        return try {
            val iv = CryptoUtil.base64Decode(body.substring(0, sep))
            val ciphertext = CryptoUtil.base64Decode(body.substring(sep + 1))
            if (iv.size != IV_LEN_BYTES || ciphertext.size < 16) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }
}
