package satti.ibraheem.util

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val iv: String,
    val ciphertext: String,
    val isEncrypted: Boolean = true
) {
    fun toJsonString(): String {
        return """{"encrypted":true,"iv":"$iv","ciphertext":"$ciphertext"}"""
    }

    companion object {
        fun fromJsonString(jsonStr: String): EncryptedPayload? {
            val trimmed = jsonStr.trim()
            if (!trimmed.contains("\"encrypted\":true") && !trimmed.contains("\"encrypted\": true")) {
                return null
            }
            val ivMatch = Regex(""""iv"\s*:\s*"([^"]+)"""").find(trimmed)?.groupValues?.get(1)
            val cipherMatch =
                Regex(""""ciphertext"\s*:\s*"([^"]+)"""").find(trimmed)?.groupValues?.get(1)
            return if (ivMatch != null && cipherMatch != null) {
                EncryptedPayload(iv = ivMatch, ciphertext = cipherMatch, isEncrypted = true)
            } else {
                null
            }
        }
    }
}

object CryptoUtil {

    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private val secureRandom = SecureRandom()

    private const val BASE64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val BASE64_DECODE_TABLE = IntArray(256) { -1 }.apply {
        for (i in BASE64_ALPHABET.indices) {
            this[BASE64_ALPHABET[i].code] = i
        }
    }

    fun base64Encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(BASE64_ALPHABET[(triple ushr 18) and 0x3F])
            out.append(BASE64_ALPHABET[(triple ushr 12) and 0x3F])
            out.append(if (hasB1) BASE64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) BASE64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    fun base64Decode(str: String): ByteArray {
        val clean = str.filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        require(clean.length % 4 == 0) { "Invalid Base64 length" }
        val padding = when {
            clean.endsWith("==") -> 2
            clean.endsWith("=") -> 1
            else -> 0
        }
        val out = ByteArray((clean.length / 4) * 3 - padding)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = decodeBase64Char(clean[i])
            val c1 = decodeBase64Char(clean[i + 1])
            val c2Char = clean[i + 2]
            val c3Char = clean[i + 3]
            val c2 = if (c2Char == '=') 0 else decodeBase64Char(c2Char)
            val c3 = if (c3Char == '=') 0 else decodeBase64Char(c3Char)
            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3

            out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (c2Char != '=' && outIdx < out.size) {
                out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            }
            if (c3Char != '=' && outIdx < out.size) {
                out[outIdx++] = (triple and 0xFF).toByte()
            }
            i += 4
        }
        return out
    }

    private fun decodeBase64Char(ch: Char): Int {
        val code = ch.code
        val value = if (code < BASE64_DECODE_TABLE.size) BASE64_DECODE_TABLE[code] else -1
        require(value >= 0) { "Illegal Base64 character: $ch" }
        return value
    }

    /**
     * Derives a deterministic 256-bit AES key from a secret string using SHA-256.
     * 100% interoperable with Python's hashlib.sha256(key.encode('utf-8')).digest().
     */
    fun deriveKey(secret: String): SecretKeySpec {
        val md = MessageDigest.getInstance("SHA-256")
        val keyBytes = md.digest(secret.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(keyBytes, "AES")
    }

    /**
     * Encrypts plaintext using AES-256-GCM (AEAD).
     * Output includes the 12-byte IV and the GCM authentication tag attached to ciphertext.
     */
    fun encryptAesGcm(plainText: String, secretKey: String): EncryptedPayload {
        require(secretKey.isNotBlank()) { "Secret key must not be blank" }

        val iv = ByteArray(GCM_IV_LENGTH)
        secureRandom.nextBytes(iv)

        val keySpec = deriveKey(secretKey)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, spec)

        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        return EncryptedPayload(
            iv = base64Encode(iv),
            ciphertext = base64Encode(cipherBytes),
            isEncrypted = true
        )
    }

    /**
     * Decrypts AES-256-GCM ciphertext using the derived 256-bit secret key.
     * Throws an exception if the key is wrong or if the ciphertext has been tampered with.
     */
    fun decryptAesGcm(ivBase64: String, ciphertextBase64: String, secretKey: String): String {
        require(secretKey.isNotBlank()) { "Secret key must not be blank" }

        val iv = base64Decode(ivBase64)
        val cipherBytes = base64Decode(ciphertextBase64)

        val keySpec = deriveKey(secretKey)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, spec)

        val decryptedBytes = cipher.doFinal(cipherBytes)
        return String(decryptedBytes, Charsets.UTF_8)
    }

    /**
     * Computes HMAC-SHA256 signature over data string using secret token/key.
     * Returns a lowercase hex string.
     */
    fun computeHmacSha256(data: String, secret: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val hmacBytes = mac.doFinal(data.toByteArray(Charsets.UTF_8))
        return hmacBytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Creates standard signing payload string from timestamp, method, path, and body.
     */
    fun buildSignaturePayload(
        timestampMs: Long,
        method: String,
        path: String,
        body: String
    ): String {
        return "$timestampMs\n${method.uppercase()}\n$path\n$body"
    }

    /**
     * Wraps a JSON payload in an AES-256-GCM encrypted envelope if secretKey is provided and not HTTPS.
     */
    fun wrapJsonIfEncrypted(
        plainJson: String,
        secretKey: String,
        isE2eeEnabled: Boolean,
        useHttps: Boolean = false
    ): String {
        if (useHttps || !isE2eeEnabled || secretKey.isBlank()) {
            return plainJson
        }
        val encrypted = encryptAesGcm(plainJson, secretKey)
        return encrypted.toJsonString()
    }

    /**
     * Unwraps and decrypts an AES-256-GCM encrypted response envelope if present and not HTTPS.
     */
    fun unwrapJsonIfEncrypted(
        rawBody: String,
        secretKey: String,
        useHttps: Boolean = false
    ): String {
        if (useHttps || secretKey.isBlank()) return rawBody
        val payload = EncryptedPayload.fromJsonString(rawBody) ?: return rawBody
        return try {
            decryptAesGcm(payload.iv, payload.ciphertext, secretKey)
        } catch (_: Exception) {
            rawBody
        }
    }

    /**
     * Generates a cryptographically strong random token (32 hex characters = 128-bit entropy).
     */
    fun generateRandomToken(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Generates a cryptographically strong 256-bit passphrase / key (64 hex characters).
     */
    fun generateStrongEncryptionKey(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
