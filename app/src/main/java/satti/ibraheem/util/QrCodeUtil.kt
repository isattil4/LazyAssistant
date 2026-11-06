package satti.ibraheem.util

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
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
    val useHttps: Boolean = false,
    val role: String = "guest", // "guest" or "admin"
    val token: String = "",
    val pin: String = "",
    val encryptionKey: String = "",
    val isE2eeEnabled: Boolean = false,
    val vlcPassword: String = "",
    val macAddress: String = "",
    val osType: String = "WINDOWS"
) {
    val isAdmin: Boolean get() = role.equals("admin", ignoreCase = true)

    fun toJson(): String {
        return JSONObject().apply {
            put("type", type)
            put("v", version)
            put("name", name)
            put("host", host)
            put("port", port)
            put("vlc_port", vlcPort)
            put("https", useHttps)
            put("role", role)
            if (token.isNotBlank()) put("token", token)
            if (pin.isNotBlank()) put("pin", pin)
            if (encryptionKey.isNotBlank()) put("e2ee_key", encryptionKey)
            if (isE2eeEnabled) put("e2ee", true)
            if (vlcPassword.isNotBlank()) put("vlc_pwd", vlcPassword)
            if (macAddress.isNotBlank()) put("mac", macAddress)
            put("os", osType)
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
            vlcPort = vlcPort,
            useHttps = useHttps,
            authToken = token,
            encryptionKey = if (useHttps) "" else encryptionKey,
            isE2eeEnabled = if (useHttps) false else isE2eeEnabled,
            vlcPassword = vlcPassword,
            macAddress = macAddress,
            isWolEnabled = macAddress.isNotBlank(),
            osType = detectedOs
        )
    }

    companion object {
        fun fromProfile(profile: PcProfile, role: String, pin: String = ""): QrConnectionPayload {
            val isAdmin = role.equals("admin", ignoreCase = true)
            return QrConnectionPayload(
                name = profile.name,
                host = profile.host,
                port = profile.agentPort,
                vlcPort = profile.vlcPort,
                useHttps = profile.useHttps,
                role = if (isAdmin) "admin" else "guest",
                // For admin QR codes, provide the token or pin. For guest, omit sensitive token or use PIN if configured
                token = if (isAdmin) profile.authToken else "",
                pin = pin,
                encryptionKey = if (profile.useHttps) "" else profile.encryptionKey,
                isE2eeEnabled = if (profile.useHttps) false else profile.isE2eeEnabled,
                vlcPassword = profile.vlcPassword,
                macAddress = profile.macAddress,
                osType = profile.osType.name
            )
        }

        fun fromString(str: String): QrConnectionPayload? {
            return try {
                val trimmed = str.trim()
                if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                    val json = JSONObject(trimmed)
                    val host = json.optString("host", "")
                    if (host.isBlank()) return null
                    QrConnectionPayload(
                        name = json.optString("name", "Remote PC"),
                        host = host,
                        port = json.optInt("port", 5000),
                        vlcPort = json.optInt("vlc_port", 8080),
                        useHttps = json.optBoolean("https", false),
                        role = json.optString("role", "guest"),
                        token = json.optString("token", ""),
                        pin = json.optString("pin", ""),
                        encryptionKey = json.optString("e2ee_key", ""),
                        isE2eeEnabled = json.optBoolean("e2ee", false),
                        vlcPassword = json.optString("vlc_pwd", ""),
                        macAddress = json.optString("mac", ""),
                        osType = json.optString("os", "WINDOWS")
                    )
                } else if (trimmed.startsWith("lazyass://") || trimmed.startsWith("deskpulse://")) {
                    val uri = Uri.parse(trimmed)
                    val host = uri.host ?: uri.getQueryParameter("host") ?: return null
                    val port = uri.port.takeIf { it > 0 }
                        ?: uri.getQueryParameter("port")?.toIntOrNull()
                        ?: 5000
                    QrConnectionPayload(
                        name = uri.getQueryParameter("name") ?: "Remote PC",
                        host = host,
                        port = port,
                        vlcPort = uri.getQueryParameter("vlc_port")?.toIntOrNull() ?: 8080,
                        useHttps = uri.getQueryParameter("https")?.toBooleanStrictOrNull() ?: false,
                        role = uri.getQueryParameter("role") ?: "guest",
                        token = uri.getQueryParameter("token") ?: "",
                        pin = uri.getQueryParameter("pin") ?: "",
                        encryptionKey = uri.getQueryParameter("e2ee_key") ?: "",
                        isE2eeEnabled = uri.getQueryParameter("e2ee")?.toBooleanStrictOrNull() ?: false,
                        vlcPassword = uri.getQueryParameter("vlc_pwd") ?: "",
                        macAddress = uri.getQueryParameter("mac") ?: ""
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
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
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
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            val reader = MultiFormatReader()
            reader.decode(binaryBitmap).text
        } catch (_: Exception) {
            null
        }
    }
}
