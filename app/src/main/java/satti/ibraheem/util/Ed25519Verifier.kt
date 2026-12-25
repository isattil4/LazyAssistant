package satti.ibraheem.util

import android.util.Base64
import java.math.BigInteger
import java.security.MessageDigest
import java.util.TreeMap

/**
 * Pure-Kotlin RFC 8032 Ed25519 signature verifier and deterministic JSON canonicalizer.
 * Works identically across all Android API levels (API 24+) and JVM unit tests without extra dependencies.
 */
object Ed25519Verifier {

    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19L))
    private val L: BigInteger = BigInteger.ONE.shiftLeft(252)
        .add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger = BigInteger.valueOf(-121665L)
        .multiply(BigInteger.valueOf(121666L).modInverse(P))
        .mod(P)
    private val I: BigInteger = BigInteger.valueOf(2L)
        .modPow(P.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4L)), P)

    private data class Point(
        val x: BigInteger,
        val y: BigInteger,
        val z: BigInteger,
        val t: BigInteger
    )

    private val ZERO = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
    private val B: Point by lazy {
        val by = BigInteger.valueOf(4L).multiply(BigInteger.valueOf(5L).modInverse(P)).mod(P)
        val bx = xRecover(by) ?: error("Invalid Ed25519 base point")
        Point(bx, by, BigInteger.ONE, bx.multiply(by).mod(P))
    }

    private fun xRecover(y: BigInteger): BigInteger? {
        val yy = y.multiply(y).mod(P)
        val denom = D.multiply(yy).add(BigInteger.ONE).mod(P)
        if (denom == BigInteger.ZERO) return null
        val xx = yy.subtract(BigInteger.ONE).multiply(denom.modInverse(P)).mod(P)
        var x = xx.modPow(P.add(BigInteger.valueOf(3L)).divide(BigInteger.valueOf(8L)), P)
        if (x.multiply(x).subtract(xx).mod(P) != BigInteger.ZERO) {
            x = x.multiply(I).mod(P)
        }
        if (x.multiply(x).subtract(xx).mod(P) != BigInteger.ZERO) {
            return null
        }
        if (x.testBit(0)) {
            x = P.subtract(x)
        }
        return x
    }

    private fun edAdd(pt1: Point, pt2: Point): Point {
        val two = BigInteger.valueOf(2L)
        val a = pt1.y.subtract(pt1.x).multiply(pt2.y.subtract(pt2.x)).mod(P)
        val b = pt1.y.add(pt1.x).multiply(pt2.y.add(pt2.x)).mod(P)
        val c = pt1.t.multiply(two).multiply(D).multiply(pt2.t).mod(P)
        val d = pt1.z.multiply(two).multiply(pt2.z).mod(P)
        val e = b.subtract(a).mod(P)
        val f = d.subtract(c).mod(P)
        val g = d.add(c).mod(P)
        val h = b.add(a).mod(P)
        return Point(
            x = e.multiply(f).mod(P),
            y = g.multiply(h).mod(P),
            z = f.multiply(g).mod(P),
            t = e.multiply(h).mod(P)
        )
    }

    private fun scalarMult(pt: Point, scalar: BigInteger): Point {
        var res = ZERO
        var cur = pt
        val bitLen = scalar.bitLength()
        for (bit in 0 until bitLen) {
            if (scalar.testBit(bit)) {
                res = edAdd(res, cur)
            }
            if (bit + 1 < bitLen) {
                cur = edAdd(cur, cur)
            }
        }
        return res
    }

    private fun littleEndianToBigInt(bytes: ByteArray): BigInteger {
        val reversed = ByteArray(bytes.size)
        for (i in bytes.indices) {
            reversed[i] = bytes[bytes.size - 1 - i]
        }
        return BigInteger(1, reversed)
    }

    private fun bigIntToLittleEndian32(value: BigInteger): ByteArray {
        val out = ByteArray(32)
        val bigEndian = value.toByteArray()
        var srcIdx = bigEndian.size - 1
        var dstIdx = 0
        while (srcIdx >= 0 && dstIdx < 32) {
            out[dstIdx++] = bigEndian[srcIdx--]
        }
        return out
    }

    private fun encodePoint(pt: Point): ByteArray {
        val invZ = pt.z.modInverse(P)
        val xp = pt.x.multiply(invZ).mod(P)
        val yp = pt.y.multiply(invZ).mod(P)
        val bits = if (xp.testBit(0)) yp.setBit(255) else yp
        return bigIntToLittleEndian32(bits)
    }

    private fun decodePoint(rawBytes: ByteArray): Point? {
        if (rawBytes.size != 32) return null
        val bits = littleEndianToBigInt(rawBytes)
        val xSign = bits.testBit(255)
        val y = bits.clearBit(255)
        if (y >= P) return null
        var x = xRecover(y) ?: return null
        if (x.testBit(0) != xSign) {
            if (x == BigInteger.ZERO) return null
            x = P.subtract(x)
        }
        return Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    fun decodeBase64KeyOrSignature(raw: String): ByteArray? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.length % 2 == 0 && cleaned.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return ByteArray(cleaned.length / 2) { idx ->
                cleaned.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }
        val padLen = (4 - (cleaned.length % 4)) % 4
        val padded = cleaned + "=".repeat(padLen)
        return try {
            Base64.decode(padded, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            try {
                Base64.decode(padded, Base64.URL_SAFE)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    fun verify(publicKeyBytes: ByteArray, signatureBytes: ByteArray, messageBytes: ByteArray): Boolean {
        if (publicKeyBytes.size != 32 || signatureBytes.size != 64) return false
        return try {
            val aPt = decodePoint(publicKeyBytes) ?: return false
            val rBytes = signatureBytes.copyOfRange(0, 32)
            val rPt = decodePoint(rBytes) ?: return false
            val s = littleEndianToBigInt(signatureBytes.copyOfRange(32, 64))
            if (s >= L) return false

            val digest = MessageDigest.getInstance("SHA-512").apply {
                update(rBytes)
                update(publicKeyBytes)
                update(messageBytes)
            }.digest()
            val k = littleEndianToBigInt(digest).mod(L)

            val lhs = encodePoint(scalarMult(B, s))
            val rhs = encodePoint(edAdd(rPt, scalarMult(aPt, k)))
            MessageDigest.isEqual(lhs, rhs)
        } catch (_: Exception) {
            false
        }
    }
}

/**
 * Deterministic JSON parser and serializer that reproduces Python's:
 * `json.dumps(stripped, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")`
 * without escaping `/` as `\/` (unlike Android's `org.json.JSONObject`).
 */
internal object CanonicalManifestJson {

    private data class RawNumber(val literal: String)

    private class Parser(private val src: String) {
        private var pos = 0

        fun parseDocument(): Map<String, Any?> {
            skipWhitespace()
            val obj = parseObject()
            skipWhitespace()
            if (pos != src.length) {
                throw IllegalArgumentException("Unexpected trailing JSON characters")
            }
            return obj
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected JSON token at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            val map = TreeMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): RawNumber {
            val start = pos
            if (src[pos] == '-') pos++
            if (pos >= src.length || src[pos] !in '0'..'9') {
                throw IllegalArgumentException("Invalid JSON number at $start")
            }
            while (pos < src.length && src[pos] in '0'..'9') pos++
            if (pos < src.length && src[pos] == '.') {
                pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid JSON fraction at $start")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid JSON exponent at $start")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            return RawNumber(src.substring(start, pos))
        }

        private fun parseLiteral(expected: String, value: Any?): Any? {
            if (!src.startsWith(expected, pos)) {
                throw IllegalArgumentException("Invalid literal at $pos")
            }
            pos += expected.length
            return value
        }

        private fun expect(ch: Char) {
            if (pos >= src.length || src[pos] != ch) {
                throw IllegalArgumentException("Expected '$ch' at $pos")
            }
            pos++
        }

        private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'

        private fun skipWhitespace() {
            while (pos < src.length) {
                val c = src[pos]
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                    pos++
                } else {
                    break
                }
            }
        }
    }

    fun canonicalPayloadBytesExcludingSignature(rawJson: String): ByteArray {
        val parsed = Parser(rawJson).parseDocument()
        val stripped = TreeMap<String, Any?>()
        for ((k, v) in parsed) {
            if (k != "signature" && k != "sig") {
                stripped[k] = v
            }
        }
        val sb = StringBuilder()
        appendValue(sb, stripped)
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun appendValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (value) "true" else "false")
            is RawNumber -> sb.append(value.literal)
            is Number -> sb.append(value.toString())
            is String -> appendEscapedString(sb, value)
            is List<*> -> {
                sb.append('[')
                value.forEachIndexed { idx, item ->
                    if (idx > 0) sb.append(',')
                    appendValue(sb, item)
                }
                sb.append(']')
            }
            is Map<*, *> -> {
                val sorted: Map<*, *> = if (value is java.util.SortedMap<*, *>) {
                    value
                } else {
                    TreeMap<String, Any?>().also { map ->
                        value.forEach { (k, v) ->
                            if (k is String) map[k] = v
                        }
                    }
                }
                sb.append('{')
                var first = true
                for ((k, v) in sorted) {
                    if (k !is String) continue
                    if (!first) sb.append(',')
                    first = false
                    appendEscapedString(sb, k)
                    sb.append(':')
                    appendValue(sb, v)
                }
                sb.append('}')
            }
            else -> appendEscapedString(sb, value.toString())
        }
    }

    private fun appendEscapedString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format(java.util.Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }
}
