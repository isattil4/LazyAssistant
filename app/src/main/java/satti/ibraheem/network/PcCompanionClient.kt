package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.DisplayMonitor
import satti.ibraheem.model.PairResult
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.model.SystemBroadcastEvent
import satti.ibraheem.util.CryptoUtil
import java.util.concurrent.TimeUnit

data class CompanionStatusResult(
    val isOnline: Boolean,
    val latencyMs: Long? = null,
    val hostname: String = "",
    val os: String = "",
    val isAuthenticated: Boolean = false,
    val isE2eeEnabled: Boolean = false,
    val isOnlyE2ee: Boolean = false,
    val modeMismatchWarning: String? = null,
    val stateVersion: Long = 0L,
    val deviceRole: String = "admin",
    val activeClients: Int = 1,
    val pairedClients: Int = 1
)

class PcCompanionClient(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient
) {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun extractErrorMessage(response: okhttp3.Response): String {
        val rawBody = try {
            response.body?.string()
        } catch (_: Exception) {
            null
        }
        if (!rawBody.isNullOrBlank()) {
            try {
                val json = JSONObject(rawBody)
                val err = json.optString("error", "")
                if (err.isNotBlank()) return err
                val msg = json.optString("message", "")
                if (msg.isNotBlank()) return msg
            } catch (_: Exception) {
                return rawBody.take(150)
            }
        }
        return when (response.code) {
            401 -> "Unauthorized: Server requires an authentication token or device PIN"
            403 -> "Forbidden: Server rejected request (mode mismatch, invalid key, or Admin role required)"
            else -> "HTTP ${response.code}"
        }
    }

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
        encryptionKey: String,
        deviceId: String = "",
        deviceName: String = "",
        useHttps: Boolean = false
    ) {
        val timestamp = System.currentTimeMillis()
        builder.header("X-LazyAss-Timestamp", timestamp.toString())
        builder.header("X-LazyAssistant-Timestamp", timestamp.toString())
        builder.header("X-DeskPulse-Timestamp", timestamp.toString())

        if (deviceId.isNotBlank()) {
            builder.header("X-LazyAss-Device-Id", deviceId)
            builder.header("X-LazyAssistant-Device-Id", deviceId)
            builder.header("X-DeskPulse-Device-Id", deviceId)
            builder.header("X-Device-Id", deviceId)
        }

        if (deviceName.isNotBlank()) {
            builder.header("X-LazyAss-Device-Name", deviceName)
            builder.header("X-LazyAssistant-Device-Name", deviceName)
            builder.header("X-DeskPulse-Device-Name", deviceName)
            builder.header("X-Device-Name", deviceName)
        }

        if (authToken.isNotBlank()) {
            builder.header("Authorization", "Bearer $authToken")
            builder.header("X-LazyAss-Token", authToken)
            builder.header("X-LazyAssistant-Token", authToken)
            builder.header("X-DeskPulse-Token", authToken)
            val signaturePayload =
                CryptoUtil.buildSignaturePayload(timestamp, method, path, bodyString)
            val signature = CryptoUtil.computeHmacSha256(signaturePayload, authToken)
            builder.header("X-LazyAss-Signature", signature)
            builder.header("X-LazyAssistant-Signature", signature)
            builder.header("X-DeskPulse-Signature", signature)
        }

        // Disable E2EE headers if HTTPS is active (TLS already provides transport encryption)
        if (!useHttps && isE2eeEnabled && encryptionKey.isNotBlank()) {
            builder.header("X-LazyAss-Encrypted", "true")
            builder.header("X-LazyAssistant-Encrypted", "true")
            builder.header("X-DeskPulse-Encrypted", "true")
        }
    }

    suspend fun checkStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): CompanionStatusResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val path = "/status"
            val url = "${buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
            val reqBuilder = Request.Builder().url(url)
            applySecurityHeaders(
                builder = reqBuilder,
                method = "GET",
                path = path,
                bodyString = "",
                authToken = profile.authToken,
                isE2eeEnabled = profile.isE2eeEnabled,
                encryptionKey = profile.encryptionKey,
                deviceId = deviceId,
                deviceName = deviceName,
                useHttps = profile.useHttps
            )

            try {
                client.newCall(reqBuilder.build()).execute().use { response ->
                    val elapsed = System.currentTimeMillis() - start
                    if (!response.isSuccessful) {
                        val errMsg = extractErrorMessage(response)
                        return@withContext CompanionStatusResult(
                            isOnline = false,
                            latencyMs = null,
                            modeMismatchWarning = errMsg
                        )
                    }
                    val rawBody = response.body?.string() ?: ""
                    val body = if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                        CryptoUtil.unwrapJsonIfEncrypted(rawBody, profile.encryptionKey, profile.useHttps)
                    } else {
                        rawBody
                    }
                    val json = try {
                        JSONObject(body)
                    } catch (_: Exception) {
                        JSONObject()
                    }
                    val hostname = json.optString("hostname", "")
                    val os = json.optString("os", "")
                    val isAuth = json.optBoolean("authenticated", false)
                    val isE2ee = json.optBoolean("e2ee_enabled", false)
                    val onlyE2ee = json.optBoolean("only_e2ee", false)
                    val stateVersion = json.optLong("state_version", 0L)
                    val deviceRole = json.optString("device_role", "admin")
                    val activeClients = json.optInt("active_clients", 1)
                    val pairedClients = json.optInt("paired_clients", 1)

                    // Proactively detect connection mode mismatches before user triggers actions (HTTP only)
                    var mismatch: String? = null
                    if (!profile.useHttps) {
                        val serverRequiresE2ee = isE2ee || onlyE2ee
                        if (serverRequiresE2ee && !profile.isE2eeEnabled) {
                            mismatch =
                                "Server is in End-to-End Encrypted (E2EE) mode, but your app profile has E2EE disabled. Commands will be rejected."
                        } else if (!serverRequiresE2ee && profile.isE2eeEnabled) {
                            mismatch =
                                "Server is in Unencrypted (Open LAN) mode, but your app profile has E2EE enabled. Commands will be rejected."
                        }
                    }
                    if (isAuth && profile.authToken.isBlank()) {
                        mismatch =
                            "Server requires an Auth Token, but none is configured in your app profile."
                    }

                    val result = CompanionStatusResult(
                        isOnline = true,
                        latencyMs = elapsed,
                        hostname = hostname,
                        os = os,
                        isAuthenticated = isAuth,
                        isE2eeEnabled = isE2ee,
                        isOnlyE2ee = onlyE2ee,
                        modeMismatchWarning = mismatch,
                        stateVersion = stateVersion,
                        deviceRole = deviceRole,
                        activeClients = activeClients,
                        pairedClients = pairedClients
                    )
                    satti.ibraheem.util.AppLogger.d("PcClient", "GET /status -> 200 OK (${elapsed}ms, host=$hostname, role=$deviceRole)")
                    result
                }
            } catch (e: Exception) {
                satti.ibraheem.util.AppLogger.w("PcClient", "GET /status failed for ${profile.host}: ${e.message}")
                CompanionStatusResult(isOnline = false, latencyMs = null)
            }
        }

    suspend fun ping(
        host: String,
        port: Int,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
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
            isE2eeEnabled = isE2eeEnabled,
            encryptionKey = encryptionKey,
            useHttps = useHttps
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
        ping(
            host = profile.host,
            port = profile.agentPort,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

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
            encryptionKey = encryptionKey,
            useHttps = useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val errMsg = extractErrorMessage(response)
                    return@withContext Result.failure(Exception(errMsg))
                }
                val rawBody = response.body?.string()
                    ?: return@withContext Result.failure(Exception("Empty body"))
                val decryptedBody = if (!useHttps && isE2eeEnabled && encryptionKey.isNotBlank()) {
                    CryptoUtil.unwrapJsonIfEncrypted(rawBody, encryptionKey, useHttps)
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
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled, useHttps)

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
            encryptionKey = encryptionKey,
            useHttps = useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(clamped)
                } else {
                    val errMsg = extractErrorMessage(response)
                    Result.failure(Exception(errMsg))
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
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled, useHttps)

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
            encryptionKey = encryptionKey,
            useHttps = useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(mute)
                } else {
                    val errMsg = extractErrorMessage(response)
                    Result.failure(Exception(errMsg))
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

    suspend fun toggleMute(profile: PcProfile): Result<Boolean> {
        val currentAudio = getSystemAudio(profile).getOrNull()
        val targetMute = !(currentAudio?.isMuted ?: false)
        return toggleMute(profile, targetMute)
    }

    suspend fun getDisplayBrightnessStatus(
        host: String,
        port: Int,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<DisplayBrightnessState> = withContext(Dispatchers.IO) {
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
            encryptionKey = encryptionKey,
            useHttps = useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val errMsg = extractErrorMessage(response)
                    return@withContext Result.failure(Exception(errMsg))
                }
                val rawBody = response.body?.string()
                    ?: return@withContext Result.failure(Exception("Empty body"))
                val decryptedBody = if (!useHttps && isE2eeEnabled && encryptionKey.isNotBlank()) {
                    CryptoUtil.unwrapJsonIfEncrypted(rawBody, encryptionKey, useHttps)
                } else {
                    rawBody
                }
                val json = JSONObject(decryptedBody)
                val supported = json.optBoolean("supported", true)
                val brightness = json.optInt("brightness", 80).coerceIn(0, 100)
                val errorMsg = if (json.has("error")) json.optString("error") else null

                val monitorsList = mutableListOf<DisplayMonitor>()
                val monitorsArray = json.optJSONArray("monitors")
                if (monitorsArray != null) {
                    for (i in 0 until monitorsArray.length()) {
                        val mObj = monitorsArray.getJSONObject(i)
                        monitorsList.add(
                            DisplayMonitor(
                                id = mObj.optString("id", i.toString()),
                                name = mObj.optString("name", "Display ${i + 1}"),
                                brightness = mObj.optInt("brightness", brightness).coerceIn(0, 100)
                            )
                        )
                    }
                }

                Result.success(
                    DisplayBrightnessState(
                        isSupported = supported,
                        currentBrightness = brightness,
                        selectedMonitorId = null,
                        monitors = monitorsList,
                        unsupportedReason = if (!supported) (errorMsg ?: "Hardware brightness control is unsupported on this PC's display.") else null
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getDisplayBrightnessStatus(profile: PcProfile): Result<DisplayBrightnessState> =
        getDisplayBrightnessStatus(
            host = profile.host,
            port = profile.agentPort,
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

    suspend fun getDisplayBrightness(profile: PcProfile): Result<Int> {
        val res = getDisplayBrightnessStatus(profile)
        return res.map { it.currentBrightness }
    }

    suspend fun setDisplayBrightness(
        host: String,
        port: Int,
        brightness: Int,
        displayId: String? = null,
        authToken: String = "",
        isE2eeEnabled: Boolean = false,
        encryptionKey: String = "",
        useHttps: Boolean = false
    ): Result<Int> = withContext(Dispatchers.IO) {
        val clamped = brightness.coerceIn(0, 100)
        val path = "/display/brightness"
        val url = "${buildBaseUrl(host, port, useHttps)}$path"
        val rawJsonPayload = JSONObject().apply {
            put("brightness", clamped)
            if (displayId != null) {
                put("display", displayId)
            }
        }.toString()
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled, useHttps)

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
            encryptionKey = encryptionKey,
            useHttps = useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(clamped)
                } else {
                    val errMsg = extractErrorMessage(response)
                    Result.failure(Exception(errMsg))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setDisplayBrightness(
        profile: PcProfile,
        brightness: Int,
        displayId: String? = null
    ): Result<Int> =
        setDisplayBrightness(
            host = profile.host,
            port = profile.agentPort,
            brightness = brightness,
            displayId = displayId,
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
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled, useHttps)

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
            encryptionKey = encryptionKey,
            useHttps = useHttps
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
                    val errMsg = extractErrorMessage(response)
                    Result.failure(Exception(errMsg))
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
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJsonPayload, encryptionKey, isE2eeEnabled, useHttps)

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
            encryptionKey = encryptionKey,
            useHttps = useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success("Scheduled shutdown cancelled")
                } else {
                    val errMsg = extractErrorMessage(response)
                    Result.failure(Exception(errMsg))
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
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(
            rawJsonPayload,
            profile.encryptionKey,
            profile.isE2eeEnabled,
            profile.useHttps
        )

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
            encryptionKey = profile.encryptionKey,
            useHttps = profile.useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success("Media: ${action.displayName}")
                } else {
                    val errMsg = extractErrorMessage(response)
                    Result.failure(Exception(errMsg))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun pairDevice(
        profile: PcProfile,
        pin: String,
        deviceId: String,
        deviceName: String,
        role: String = "",
        sig: String = "",
        ts: Long = 0L
    ): Result<PairResult> = withContext(Dispatchers.IO) {
        val path = "/pair"
        val url = "${buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
        val rawJson = JSONObject().apply {
            put("pin", pin)
            put("device_id", deviceId)
            put("device_name", deviceName)
            if (role.isNotBlank()) put("role", role)
            if (sig.isNotBlank()) put("sig", sig)
            if (ts > 0L) put("ts", ts)
            if (profile.host.isNotBlank()) put("host", profile.host)
            put("port", profile.agentPort)
        }.toString()
        // The client sends the 4-digit PIN in plain JSON (or over TLS) to /pair
        val finalBody = rawJson

        val reqBuilder = Request.Builder()
            .url(url)
            .post(finalBody.toRequestBody(jsonMediaType))

        applySecurityHeaders(
            builder = reqBuilder,
            method = "POST",
            path = path,
            bodyString = finalBody,
            authToken = profile.authToken,
            isE2eeEnabled = false, // /pair does not require pre-request E2EE
            encryptionKey = "",
            deviceId = deviceId,
            deviceName = deviceName,
            useHttps = profile.useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    val json = JSONObject(body)
                    Result.success(
                        PairResult(
                            isSuccess = true,
                            deviceId = json.optString("device_id", deviceId),
                            deviceName = json.optString("device_name", deviceName),
                            role = json.optString("role", "guest"),
                            token = json.optString("token", ""),
                            e2eeKey = json.optString("e2ee_key").takeIf { it.isNotBlank() }
                        )
                    )
                } else {
                    val err = extractErrorMessage(response)
                    Result.failure(Exception(err))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getClients(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<ConnectedClient>> = withContext(Dispatchers.IO) {
        val path = "/clients"
        val url = "${buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            bodyString = "",
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            deviceId = deviceId,
            deviceName = deviceName,
            useHttps = profile.useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception(extractErrorMessage(response)))
                }
                val rawBody = response.body?.string() ?: ""
                val body = if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                    CryptoUtil.unwrapJsonIfEncrypted(rawBody, profile.encryptionKey, profile.useHttps)
                } else {
                    rawBody
                }
                val json = JSONObject(body)
                val arr = json.optJSONArray("clients") ?: org.json.JSONArray()
                val list = mutableListOf<ConnectedClient>()
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    list.add(
                        ConnectedClient(
                            deviceId = item.optString("device_id"),
                            name = item.optString("name"),
                            role = item.optString("role", "guest"),
                            lastSeen = item.optLong("last_seen", 0L),
                            ip = item.optString("last_ip", ""),
                            isActive = item.optBoolean("is_active", false)
                        )
                    )
                }
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun revokeClient(
        profile: PcProfile,
        targetDeviceId: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val path = "/clients/revoke"
        val url = "${buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
        val rawJson = JSONObject().apply {
            put("device_id", targetDeviceId)
        }.toString()
        val finalBody = CryptoUtil.wrapJsonIfEncrypted(rawJson, profile.encryptionKey, profile.isE2eeEnabled, profile.useHttps)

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
            encryptionKey = profile.encryptionKey,
            deviceId = deviceId,
            deviceName = deviceName,
            useHttps = profile.useHttps
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(true)
                } else {
                    val err = extractErrorMessage(response)
                    Result.failure(Exception(err))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun streamSystemEvents(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Flow<SystemBroadcastEvent> = flow {
        val path = "/events"
        val url = "${buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")

        applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            bodyString = "",
            authToken = profile.authToken,
            isE2eeEnabled = profile.isE2eeEnabled,
            encryptionKey = profile.encryptionKey,
            deviceId = deviceId,
            deviceName = deviceName,
            useHttps = profile.useHttps
        )

        val sseClient = client.newBuilder()
            .connectTimeout(3000, TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        val response = try {
            sseClient.newCall(reqBuilder.build()).execute()
        } catch (_: Exception) {
            return@flow
        }

        try {
            if (!response.isSuccessful) return@flow
            val source = response.body?.source() ?: return@flow
            while (true) {
                val line = try {
                    if (source.exhausted()) break
                    source.readUtf8Line() ?: break
                } catch (_: Exception) {
                    break
                }
                if (line.startsWith("data:")) {
                    val rawData = line.removePrefix("data:").trim()
                    if (rawData.isNotBlank()) {
                        val parsed = try {
                            val body =
                                if (!profile.useHttps && profile.isE2eeEnabled && profile.encryptionKey.isNotBlank()) {
                                    CryptoUtil.unwrapJsonIfEncrypted(rawData, profile.encryptionKey, profile.useHttps)
                                } else {
                                    rawData
                                }
                            val json = JSONObject(body)
                            val ver = json.optLong("version", 0L)
                            val evType = json.optString("event", "")
                            val dataObj = json.optJSONObject("data")
                            val srcDev = json.optString("source_device_id", "")
                            val vol = dataObj?.optInt("volume")
                            val muted = if (dataObj?.has("muted") == true) dataObj.optBoolean("muted") else null
                            val bright = dataObj?.optInt("brightness")
                            val pwr = dataObj?.optString("action")
                            SystemBroadcastEvent(
                                version = ver,
                                event = evType,
                                volume = vol,
                                muted = muted,
                                brightness = bright,
                                powerAction = pwr,
                                sourceDeviceId = srcDev
                            )
                        } catch (_: Exception) {
                            null
                        }
                        if (parsed != null) {
                            emit(parsed)
                        }
                    }
                }
            }
        } finally {
            try {
                response.close()
            } catch (_: Exception) {
            }
        }
    }
}
