package satti.ibraheem.network

import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.util.CryptoUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class PcCompanionClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .writeTimeout(2500, TimeUnit.MILLISECONDS)
        .build()

    private fun buildBaseUrl(host: String, port: Int, useHttps: Boolean): String {
        val scheme = if (useHttps) "https" else "http"
        return "$scheme://$host:$port"
    }

    private fun applySecurityHeaders(
        builder: Request.Builder,
        method: String,
        path: String,
        bodyString: String,
        authToken: String,
        isE2eeEnabled: Boolean,
        encryptionKey: String
    ) {
        val timestamp = System.currentTimeMillis()
        builder.header("X-DeskPulse-Timestamp", timestamp.toString())

        if (authToken.isNotBlank()) {
            builder.header("Authorization", "Bearer $authToken")
            builder.header("X-DeskPulse-Token", authToken)
            // Compute HMAC-SHA256 signature for complete request authentication and integrity
            val signaturePayload = CryptoUtil.buildSignaturePayload(timestamp, method, path, bodyString)
            val signature = CryptoUtil.computeHmacSha256(signaturePayload, authToken)
            builder.header("X-DeskPulse-Signature", signature)
        }

        if (isE2eeEnabled && encryptionKey.isNotBlank()) {
            builder.header("X-DeskPulse-Encrypted", "true")
        }
    }

    suspend fun ping(
        host: String,
        port: Int,
        authToken: String = "",
        useHttps: Boolean = false
    ): Pair<Boolean, Long?> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val path = "/status"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            bodyString = "",
            authToken = authToken,
            isE2eeEnabled = false,
            encryptionKey = ""
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (response.isSuccessful) {
                    Pair(true, elapsed)
                } else {
                    Pair(false, null)
                }
            }
        } catch (_: Exception) {
            Pair(false, null)
        }
    }

    suspend fun ping(profile: PcProfile): Pair<Boolean, Long?> =
        ping(profile.host, profile.agentPort, profile.authToken, profile.useHttps)

    suspend fun getSystemAudio(
        host: String,
        port: Int,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<SystemAudioStatus> = withContext(Dispatchers.IO) {
        val path = "/audio/status"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            bodyString = "",
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP ${response.code}"))
                }
                val rawBody = response.body?.string() ?: return@withContext Result.failure(Exception("Empty body"))
                val decryptedBody = if (isE2eeEnabled && encryptionKey.isNotBlank()) {
                    CryptoUtil.unwrapJsonIfEncrypted(rawBody, encryptionKey)
                } else {
                    rawBody
                }
                val json = JSONObject(decryptedBody)
                val volume = json.optInt("volume", 50)
                val muted = json.optBoolean("muted", false)
                Result.success(
                    SystemAudioStatus(
                        volume = volume.coerceIn(0, 100),
                        isMuted = muted,
                        isConnected = true
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getSystemAudio(profile: PcProfile): Result<SystemAudioStatus> =
        getSystemAudio(
            host = profile.host,
            port = profile.agentPort,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

    suspend fun setSystemVolume(
        host: String,
        port: Int,
        volume: Int,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        val clamped = volume.coerceIn(0, 100)
        val path = "/audio/volume"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val rawJsonPayload = JSONObject().put("volume", clamped).toString()
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled)

        val reqBuilder = Request.Builder()
            .url(url)
            .post(finalBody.toRequestBody(jsonMediaType))

        applySecurityHeaders(
            builder = reqBuilder,
            method = "POST",
            path = path,
            bodyString = finalBody,
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(clamped)
                } else {
                    Result.failure(Exception("Failed to set volume: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setSystemVolume(profile: PcProfile, volume: Int): Result<Int> =
        setSystemVolume(
            host = profile.host,
            port = profile.agentPort,
            volume = volume,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

    suspend fun toggleMute(
        host: String,
        port: Int,
        mute: Boolean,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val path = "/audio/mute"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val rawJsonPayload = JSONObject().put("muted", mute).toString()
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled)

        val reqBuilder = Request.Builder()
            .url(url)
            .post(finalBody.toRequestBody(jsonMediaType))

        applySecurityHeaders(
            builder = reqBuilder,
            method = "POST",
            path = path,
            bodyString = finalBody,
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(mute)
                } else {
                    Result.failure(Exception("Failed to toggle mute: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun toggleMute(profile: PcProfile, mute: Boolean): Result<Boolean> =
        toggleMute(
            host = profile.host,
            port = profile.agentPort,
            mute = mute,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

    suspend fun getDisplayBrightness(
        host: String,
        port: Int,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        val path = "/display/brightness"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            bodyString = "",
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception("HTTP ${response.code}"))
                }
                val rawBody = response.body?.string() ?: return@withContext Result.failure(Exception("Empty body"))
                val decryptedBody = if (isE2eeEnabled && encryptionKey.isNotBlank()) {
                    CryptoUtil.unwrapJsonIfEncrypted(rawBody, encryptionKey)
                } else {
                    rawBody
                }
                val json = JSONObject(decryptedBody)
                val brightness = json.optInt("brightness", 80).coerceIn(0, 100)
                Result.success(brightness)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getDisplayBrightness(profile: PcProfile): Result<Int> =
        getDisplayBrightness(
            host = profile.host,
            port = profile.agentPort,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

    suspend fun setDisplayBrightness(
        host: String,
        port: Int,
        brightness: Int,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        val clamped = brightness.coerceIn(0, 100)
        val path = "/display/brightness"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val rawJsonPayload = JSONObject().put("brightness", clamped).toString()
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled)

        val reqBuilder = Request.Builder()
            .url(url)
            .post(finalBody.toRequestBody(jsonMediaType))

        applySecurityHeaders(
            builder = reqBuilder,
            method = "POST",
            path = path,
            bodyString = finalBody,
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(clamped)
                } else {
                    Result.failure(Exception("Failed to set brightness: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setDisplayBrightness(profile: PcProfile, brightness: Int): Result<Int> =
        setDisplayBrightness(
            host = profile.host,
            port = profile.agentPort,
            brightness = brightness,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

    suspend fun executePowerAction(
        host: String,
        port: Int,
        action: PowerAction,
        delaySeconds: Int = 0,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        val endpoint = when (action) {
            PowerAction.SHUTDOWN -> "shutdown"
            PowerAction.HIBERNATE -> "hibernate"
            PowerAction.SLEEP -> "sleep"
            PowerAction.RESTART -> "restart"
            PowerAction.LOCK -> "lock"
            PowerAction.WAKE_ON_LAN -> "wake"
        }

        val path = "/power/$endpoint"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val json = JSONObject()
        if (delaySeconds > 0) {
            json.put("delay", delaySeconds)
        }
        val rawJsonPayload = json.toString()
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled)

        val reqBuilder = Request.Builder()
            .url(url)
            .post(finalBody.toRequestBody(jsonMediaType))

        applySecurityHeaders(
            builder = reqBuilder,
            method = "POST",
            path = path,
            bodyString = finalBody,
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    val msg = if (delaySeconds > 0) {
                        "${action.title} scheduled in ${delaySeconds / 60}m"
                    } else {
                        "${action.title} executed successfully"
                    }
                    Result.success(msg)
                } else {
                    Result.failure(Exception("${action.title} failed: HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun executePowerAction(
        profile: PcProfile,
        action: PowerAction,
        delaySeconds: Int = 0
    ): Result<String> = executePowerAction(
        host = profile.host,
        port = profile.agentPort,
        action = action,
        delaySeconds = delaySeconds,
        authToken = profile.authToken,
        isE2eeEnabled = profile.isE2eeEnabled,
        encryptionKey = profile.encryptionKey,
        useHttps = profile.useHttps
    )

    suspend fun cancelScheduledShutdown(
        host: String,
        port: Int,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        val path = "/power/cancel"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val rawJsonPayload = "{}"
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled)

        val reqBuilder = Request.Builder()
            .url(url)
            .post(finalBody.toRequestBody(jsonMediaType))

        applySecurityHeaders(
            builder = reqBuilder,
            method = "POST",
            path = path,
            bodyString = finalBody,
            authToken = authToken,
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success("Scheduled shutdown cancelled")
                } else {
                    Result.failure(Exception("Failed to cancel shutdown"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun cancelScheduledShutdown(profile: PcProfile): Result<String> =
        cancelScheduledShutdown(
            host = profile.host,
            port = profile.agentPort,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

    suspend fun executeSystemMediaAction(
        profile: PcProfile,
        action: satti.ibraheem.model.SystemMediaAction
    ): Result<String> = withContext(Dispatchers.IO) {
        val path = "/media/${action.endpoint}"
        val url = "${buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
        val rawJsonPayload = "{}"
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, profile.encryptionKey, profile.isE2eeEnabled)

        val reqBuilder = Request.Builder()
            .url(url)
            .post(finalBody.toRequestBody(jsonMediaType))

        applySecurityHeaders(
            builder = reqBuilder,
            method = "POST",
            path = path,
            bodyString = finalBody,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success("Media: ${action.displayName}")
                } else {
                    Result.failure(Exception("HTTP ${response.code}: Failed to send media action"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
