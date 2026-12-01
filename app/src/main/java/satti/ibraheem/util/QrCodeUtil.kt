package satti.ibraheem.util

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONObject
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile

data class QrConnectionPayload(
    val type: String = "lazyass_connection",
    val version: Int = 1,
    val name: String,
    val host: String,
    val port: Int = 5000,
    val vlcPort: Int = 8080,
    val useHttps: Boolean = true,
    val role: String = "guest", // "guest" or "admin"
    val token: String = "",
    val pin: String = "",
    val vlcPassword: String = "",
    val macAddress: String = "",
    val osType: String = "WINDOWS",
    val ts: Long = 0L,
    val sig: String = "",
    val subnetPrefixLength: Int = 24,
    val serverId: String = "",
    val certFingerprint: String = ""
) {
    val isAdmin: Boolean get() = role.equals("admin", ignoreCase = true)

    fun toJson(): String {
        return JSONObject().apply {
            put("type", type)
            put("v", version)
            put("name", name)
            put("host", host)
            put("subnet_prefix", subnetPrefixLength.coerceIn(1, 32))
            put("port", port)
            if (vlcPort > 0) put("vlc_port", vlcPort)
            put("https", useHttps)
            put("role", role)
            if (token.isNotBlank()) put("token", token)
            if (pin.isNotBlank()) put("pin", pin)
            if (vlcPassword.isNotBlank()) put("vlc_pwd", vlcPassword)
            if (macAddress.isNotBlank()) put("mac", macAddress)
            put("os", osType)
            if (ts > 0L) put("ts", ts)
            if (sig.isNotBlank()) put("sig", sig)
            if (serverId.isNotBlank()) put("server_id", serverId)
            if (certFingerprint.isNotBlank()) put("cert_fp", certFingerprint.trim().lowercase())
        }.toString()
    }

    fun toDomainProfile(): PcProfile {
        val detectedOs = try {
            OsType.valueOf(osType.uppercase())
        } catch (_: Exception) {
            OsType.WINDOWS
        }
        return PcProfile(
            name = name,
            host = host,
            agentPort = port,
            vlcPort = if (vlcPort > 0) vlcPort else port,
            useHttps = true,
            authToken = token,
            vlcPassword = vlcPassword,
            macAddress = macAddress,
            isWolEnabled = macAddress.isNotBlank(),
            osType = detectedOs,
            role = role,
            subnetPrefixLength = subnetPrefixLength.coerceIn(1, 32),
            serverId = serverId
        )
    }

    companion object {
        fun computeQrSignature(
            host: String,
            port: Int,
            role: String,
            ts: Long,
            secret: String,
            certFingerprint: String = ""
        ): String {
            if (secret.isBlank()) return ""
            val cleanFp = certFingerprint.trim().lowercase()
            val canonicalData = if (cleanFp.isNotBlank()) {
                "v=2&host=$host&port=$port&role=${role.lowercase()}&ts=$ts&cert_fp=$cleanFp"
            } else {
                "v=1&host=$host&port=$port&role=${role.lowercase()}&ts=$ts"
            }
            return CryptoUtil.computeHmacSha256(canonicalData, secret)
        }

        fun fromProfile(
            profile: PcProfile,
            role: String,
            pin: String = "",
            certFingerprint: String = ""
        ): QrConnectionPayload {
            val isAdmin = role.equals("admin", ignoreCase = true)
            val ts = System.currentTimeMillis()
            val cleanFp = certFingerprint.trim().lowercase()
            // Sign QR invites strictly with high-entropy authToken; never use a 4-digit PIN as an HMAC key.
            val calculatedSig = if (profile.authToken.isNotBlank()) {
                computeQrSignature(
                    host = profile.host,
                    port = profile.agentPort,
                    role = if (isAdmin) "admin" else "guest",
                    ts = ts,
                    secret = profile.authToken,
                    certFingerprint = cleanFp
                )
            } else ""

            return QrConnectionPayload(
                version = if (cleanFp.isNotBlank()) 2 else 1,
                name = profile.name,
                host = profile.host,
                port = profile.agentPort,
                vlcPort = 0,
                useHttps = true,
                role = if (isAdmin) "admin" else "guest",
                // Never embed reusable master/device bearer tokens inside shareable QR payloads.
                token = "",
                pin = if (isAdmin) pin else "",
                vlcPassword = "",
                macAddress = if (isAdmin) profile.macAddress else "",
                osType = profile.osType.name,
                ts = ts,
                sig = calculatedSig,
                subnetPrefixLength = profile.subnetPrefixLength.coerceIn(1, 32),
                serverId = profile.serverId,
                certFingerprint = cleanFp
            )
        }

        fun fromString(str: String): QrConnectionPayload? {
            return try {
                val trimmed = str.trim()
                if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                    val json = JSONObject(trimmed)
                    val host = json.optString("host", "")
                    if (host.isBlank()) return null
                    val useHttps = json.optBoolean("https", true)
                    val rawPrefix = json.optInt("subnet_prefix", 24)
                    val prefix = if (rawPrefix in 1..32) rawPrefix else 24
                    val parsedServerId = json.optString("server_id", json.optString("serverId", "")).trim()
                    val parsedCertFp = json.optString("cert_fp", json.optString("certFingerprint", "")).trim().lowercase()
                    QrConnectionPayload(
                        version = json.optInt("v", if (parsedCertFp.isNotBlank()) 2 else 1),
                        name = json.optString("name", "Remote PC"),
                        host = host,
                        port = json.optInt("port", 5000),
                        vlcPort = json.optInt("vlc_port", 0),
                        useHttps = useHttps,
                        role = json.optString("role", "guest"),
                        token = json.optString("token", ""),
                        pin = json.optString("pin", ""),
                        vlcPassword = json.optString("vlc_pwd", ""),
                        macAddress = json.optString("mac", ""),
                        osType = json.optString("os", "WINDOWS"),
                        ts = json.optLong("ts", 0L),
                        sig = json.optString("sig", ""),
                        subnetPrefixLength = prefix,
                        serverId = parsedServerId,
                        certFingerprint = parsedCertFp
                    )
                } else if (trimmed.contains("://") || trimmed.startsWith("lazyass:") || trimmed.startsWith("deskpulse:")) {
                    val uri = trimmed.toUri()
                    val queryHost = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() }
                    val host = queryHost
                        ?: uri.host?.takeIf { it.isNotBlank() && it != "connect" && it != "pair" }
                        ?: return null
                    val port = uri.getQueryParameter("port")?.toIntOrNull()
                        ?: uri.port.takeIf { it > 0 }
                        ?: 5000
                    val httpsParam = uri.getQueryParameter("https")
                    val useHttps = if (httpsParam != null) {
                        httpsParam == "1" || httpsParam.equals("true", ignoreCase = true)
                    } else {
                        uri.scheme?.equals("https", ignoreCase = true) ?: true
                    }
                    val prefix = uri.getQueryParameter("subnet_prefix")?.toIntOrNull()?.takeIf { it in 1..32 } ?: 24
                    val parsedServerId = (uri.getQueryParameter("server_id") ?: uri.getQueryParameter("serverId") ?: "").trim()
                    val parsedCertFp = (uri.getQueryParameter("cert_fp") ?: uri.getQueryParameter("certFingerprint") ?: "").trim().lowercase()
                    QrConnectionPayload(
                        version = uri.getQueryParameter("v")?.toIntOrNull() ?: if (parsedCertFp.isNotBlank()) 2 else 1,
                        name = uri.getQueryParameter("name") ?: "Remote PC",
                        host = host,
                        port = port,
                        vlcPort = uri.getQueryParameter("vlc_port")?.toIntOrNull() ?: 0,
                        useHttps = useHttps,
                        role = uri.getQueryParameter("role") ?: "guest",
                        token = uri.getQueryParameter("token") ?: "",
                        pin = uri.getQueryParameter("pin") ?: "",
                        vlcPassword = uri.getQueryParameter("vlc_pwd") ?: "",
                        macAddress = uri.getQueryParameter("mac") ?: "",
                        osType = uri.getQueryParameter("os") ?: "WINDOWS",
                        ts = uri.getQueryParameter("ts")?.toLongOrNull() ?: 0L,
                        sig = uri.getQueryParameter("sig") ?: "",
                        subnetPrefixLength = prefix,
                        serverId = parsedServerId,
                        certFingerprint = parsedCertFp
                    )
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

object QrCodeUtil {

    fun generateQrCodeBitmap(
        content: String,
        sizePx: Int = 512,
        foregroundColor: Int = Color.BLACK,
        backgroundColor: Int = Color.WHITE
    ): Bitmap {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
        )
        val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (bitMatrix.get(x, y)) foregroundColor else backgroundColor
            }
        }
        val bitmap = createBitmap(width, height)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    fun decodeQrCode(bitmap: Bitmap): String? {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val source = RGBLuminanceSource(width, height, pixels)
            val hints = mapOf<com.google.zxing.DecodeHintType, Any>(
                com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                com.google.zxing.DecodeHintType.TRY_HARDER to true,
                com.google.zxing.DecodeHintType.CHARACTER_SET to "UTF-8"
            )
            val reader = MultiFormatReader().apply { setHints(hints) }

            // 1. Standard HybridBinarizer
            try {
                return reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
            } catch (_: Exception) {} finally { reader.reset() }

            // 2. GlobalHistogramBinarizer (superior for computer monitor scanning and screen glare)
            try {
                return reader.decodeWithState(BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(source))).text
            } catch (_: Exception) {} finally { reader.reset() }

            // 3. Inverted HybridBinarizer
            try {
                return reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert()))).text
            } catch (_: Exception) {} finally { reader.reset() }

            // 4. Inverted GlobalHistogramBinarizer
            try {
                return reader.decodeWithState(BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(source.invert()))).text
            } catch (_: Exception) {} finally { reader.reset() }

            null
        } catch (_: Exception) {
            null
        }
    }
}
