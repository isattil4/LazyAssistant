package satti.ibraheem.util

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedDiscoveryProbe(
    val packetBytes: ByteArray,
    val lookupId: ByteArray,
    val nonce: ByteArray
)

data class DecryptedDiscoveryReply(
    val serverId: String,
    val port: Int,
    val useHttps: Boolean,
    val subnetPrefix: Int
)

object CryptoUtil {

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
     * Creates nonce-bound signing payload string matching server v2 canonicalization.
     */
    fun buildSignaturePayload(
        timestampMs: Long,
        nonce: String,
        method: String,
        path: String,
        body: String
    ): String {
        return "$timestampMs\n$nonce\n${method.uppercase()}\n$path\n$body"
    }

    /**
     * Generates a cryptographically strong per-request nonce (32 hex chars = 128-bit entropy).
     */
    fun generateRequestNonce(): String = generateRandomToken()

    /**
     * Percent-encodes UTF-8 bytes keeping only unreserved characters [A-Za-z0-9_.-~] unencoded
     * to match Python `urllib.parse.quote(value, safe="")` for HMAC query canonicalization.
     */
    fun percentEncodeRfc3986(value: String): String {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size)
        val hex = "0123456789ABCDEF"
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isUnreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
            if (isUnreserved) {
                out.append(c.toChar())
            } else {
                out.append('%')
                out.append(hex[(c ushr 4) and 0x0F])
                out.append(hex[c and 0x0F])
            }
        }
        return out.toString()
    }

    fun canonicalizeQueryParams(queryParams: Map<String, String>): String {
        if (queryParams.isEmpty()) return ""
        return queryParams.entries
            .sortedWith(compareBy<Map.Entry<String, String>>({ it.key }, { it.value }))
            .joinToString("&") { (k, v) ->
                "${percentEncodeRfc3986(k)}=${percentEncodeRfc3986(v)}"
            }
    }

    fun canonicalPathWithQuery(path: String, queryParams: Map<String, String> = emptyMap()): String {
        val canonicalQuery = canonicalizeQueryParams(queryParams)
        return if (canonicalQuery.isEmpty()) path else "$path?$canonicalQuery"
    }

    /**
     * Generates a cryptographically strong random token (32 hex characters = 128-bit entropy).
     */
    fun generateRandomToken(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    const val DISCOVERY_BUCKET_SECONDS = 300L
    private const val DISCOVERY_LOOKUP_ID_LEN = 8
    private const val DISCOVERY_NONCE_LEN = 12
    private const val DISCOVERY_GCM_TAG_BITS = 128
    private const val DISCOVERY_MIN_REPLY_BYTES = DISCOVERY_NONCE_LEN + 16 + 2
    private val PROBE_AAD_PREFIX = "lazyass-udp-v1-probe:".toByteArray(Charsets.UTF_8)
    private val REPLY_AAD_PREFIX = "lazyass-udp-v1-reply:".toByteArray(Charsets.UTF_8)

    fun decodeDiscoveryKeyHex(keyHex: String): ByteArray? {
        val cleaned = keyHex.trim()
        if (cleaned.length != 64) return null
        val out = ByteArray(32)
        for (i in 0 until 32) {
            val hi = Character.digit(cleaned[i * 2], 16)
            val lo = Character.digit(cleaned[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun computeDiscoveryLookupId(keyBytes: ByteArray, bucket: Long): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyBytes, "HmacSHA256"))
        val digest = mac.doFinal("lazyass-lookup-v1:$bucket".toByteArray(Charsets.UTF_8))
        return digest.copyOfRange(0, DISCOVERY_LOOKUP_ID_LEN)
    }

    fun buildEncryptedDiscoveryProbe(
        discoveryKeyHex: String,
        nowMs: Long = System.currentTimeMillis(),
        explicitNonce: ByteArray? = null
    ): EncryptedDiscoveryProbe? {
        val keyBytes = decodeDiscoveryKeyHex(discoveryKeyHex) ?: return null
        val nonce = if (explicitNonce != null) {
            if (explicitNonce.size != DISCOVERY_NONCE_LEN) return null
            explicitNonce.copyOf()
        } else {
            ByteArray(DISCOVERY_NONCE_LEN).also { secureRandom.nextBytes(it) }
        }
        val bucket = (nowMs / 1000L) / DISCOVERY_BUCKET_SECONDS
        val lookupId = computeDiscoveryLookupId(keyBytes, bucket)
        val plaintext = """{"op":"probe","ts":$nowMs}""".toByteArray(Charsets.UTF_8)
        val aad = PROBE_AAD_PREFIX + lookupId

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(DISCOVERY_GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad)
        val ctAndTag = cipher.doFinal(plaintext)

        val packet = ByteArray(lookupId.size + nonce.size + ctAndTag.size)
        System.arraycopy(lookupId, 0, packet, 0, lookupId.size)
        System.arraycopy(nonce, 0, packet, lookupId.size, nonce.size)
        System.arraycopy(ctAndTag, 0, packet, lookupId.size + nonce.size, ctAndTag.size)
        return EncryptedDiscoveryProbe(packetBytes = packet, lookupId = lookupId, nonce = nonce)
    }

    fun parseEncryptedDiscoveryReply(
        packetBytes: ByteArray,
        packetLength: Int,
        discoveryKeyHex: String,
        lookupId: ByteArray,
        expectedProbeNonce: ByteArray,
        expectedServerId: String = ""
    ): DecryptedDiscoveryReply? {
        if (packetLength < DISCOVERY_MIN_REPLY_BYTES || packetLength > packetBytes.size) return null
        val keyBytes = decodeDiscoveryKeyHex(discoveryKeyHex) ?: return null
        if (lookupId.size != DISCOVERY_LOOKUP_ID_LEN || expectedProbeNonce.size != DISCOVERY_NONCE_LEN) return null

        val replyNonce = packetBytes.copyOfRange(0, DISCOVERY_NONCE_LEN)
        val ctAndTag = packetBytes.copyOfRange(DISCOVERY_NONCE_LEN, packetLength)
        val aad = REPLY_AAD_PREFIX + lookupId

        val plaintextBytes = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(DISCOVERY_GCM_TAG_BITS, replyNonce)
            )
            cipher.updateAAD(aad)
            cipher.doFinal(ctAndTag)
        } catch (_: Exception) {
            return null
        }

        return try {
            val json = JSONObject(String(plaintextBytes, Charsets.UTF_8))
            if (json.optString("op") != "pong") return null
            val echoedNonceHex = json.optString("probe_nonce", "").trim().lowercase()
            val expectedHex = expectedProbeNonce.joinToString("") { "%02x".format(it) }
            if (!MessageDigest.isEqual(
                    echoedNonceHex.toByteArray(Charsets.UTF_8),
                    expectedHex.toByteArray(Charsets.UTF_8)
                )
            ) {
                return null
            }

            val serverId = json.optString("server_id", "").trim()
            if (serverId.isBlank()) return null
            if (expectedServerId.isNotBlank() && serverId != expectedServerId) return null

            val port = json.optInt("port", 5000).takeIf { it in 1..65535 } ?: 5000
            val useHttps = json.optBoolean("https", true)
            val prefix = json.optInt("subnet_prefix", 24).let { if (it in 1..32) it else 24 }
            DecryptedDiscoveryReply(
                serverId = serverId,
                port = port,
                useHttps = useHttps,
                subnetPrefix = prefix
            )
        } catch (_: Exception) {
            null
        }
    }
}
