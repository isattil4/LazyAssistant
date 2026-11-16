package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.DisplayMonitor
import satti.ibraheem.model.PairResult
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.model.SystemBroadcastEvent
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.util.AppLogger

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
    val pairedClients: Int = 1,
    val isAuthRejected: Boolean = false,
    val isRevoked: Boolean = false
)

class PcCompanionClient(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient,
    private val sseClient: OkHttpClient = NetworkClientProvider.sharedSseClient
) {

    suspend fun checkStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): CompanionStatusResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val path = "/status"
        val url = "${CompanionHttpHelper.buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        CompanionHttpHelper.applyProfileHeaders(
            builder = reqBuilder,
            profile = profile,
            method = "GET",
            path = path,
            deviceId = deviceId,
            deviceName = deviceName
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (!response.isSuccessful) {
                    val errMsg = CompanionHttpHelper.extractErrorMessage(response)
                    val authRejected = response.code == 401 || response.code == 403
                    val revoked = authRejected && errMsg.contains("revoked", ignoreCase = true)
                    return@withContext CompanionStatusResult(
                        isOnline = false,
                        latencyMs = null,
                        modeMismatchWarning = errMsg,
                        isAuthRejected = authRejected,
                        isRevoked = revoked
                    )
                }
                val body = response.body?.string() ?: ""
                val json = try {
                    JSONObject(body)
                } catch (_: Exception) {
                    JSONObject()
                }
                val hostname = json.optString("hostname", "")
                val os = json.optString("os", "")
                val isAuth = json.optBoolean("authenticated", false)
                val stateVersion = json.optLong("state_version", 0L)
                val deviceRole = json.optString("device_role", "admin")
                val activeClients = json.optInt("active_clients", 1)
                val pairedClients = json.optInt("paired_clients", 1)

                val mismatch = if (isAuth && profile.authToken.isBlank()) {
                    "Server requires an Auth Token, but none is configured in your app profile."
                } else null

                AppLogger.d("PcClient", "GET /status -> 200 OK (${elapsed}ms, host=$hostname, role=$deviceRole)")
                CompanionStatusResult(
                    isOnline = true,
                    latencyMs = elapsed,
                    hostname = hostname,
                    os = os,
                    isAuthenticated = isAuth,
                    isE2eeEnabled = false,
                    isOnlyE2ee = false,
                    modeMismatchWarning = mismatch,
                    stateVersion = stateVersion,
                    deviceRole = deviceRole,
                    activeClients = activeClients,
                    pairedClients = pairedClients
                )
            }
        } catch (e: Exception) {
            val detail = CompanionHttpHelper.formatConnectionException(e, profile.host)
            AppLogger.w("PcClient", "GET /status failed for ${profile.host}: $detail")
            CompanionStatusResult(
                isOnline = false,
                latencyMs = null,
                modeMismatchWarning = if (e is javax.net.ssl.SSLPeerUnverifiedException) detail else null
            )
        }
    }

    suspend fun ping(
        host: String,
        port: Int,
        authToken: String = "",
        useHttps: Boolean = true
    ): Pair<Boolean, Long?> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val path = "/status"
        val url = "${CompanionHttpHelper.buildBaseUrl(host, port, useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        CompanionHttpHelper.applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            authToken = authToken
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (response.isSuccessful) Pair(true, elapsed) else Pair(false, null)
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
            useHttps = profile.useHttps
        )

    suspend fun getSystemAudio(
        host: String,
        port: Int,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<SystemAudioStatus> = withContext(Dispatchers.IO) {
        val path = "/audio/status"
        val url = "${CompanionHttpHelper.buildBaseUrl(host, port, useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        CompanionHttpHelper.applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            authToken = authToken
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception(CompanionHttpHelper.extractErrorMessage(response)))
                }
                val body = response.body?.string()
                    ?: return@withContext Result.failure(Exception("Empty body"))
                val json = JSONObject(body)
                Result.success(
                    SystemAudioStatus(
                        volume = json.optInt("volume", 50).coerceIn(0, 100),
                        isMuted = json.optBoolean("muted", false),
                        isConnected = true
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(Exception(CompanionHttpHelper.formatConnectionException(e, host), e))
        }
    }

    suspend fun getSystemAudio(profile: PcProfile): Result<SystemAudioStatus> =
        getSystemAudio(profile.host, profile.agentPort, profile.authToken, profile.useHttps)

    suspend fun setSystemVolume(
        host: String,
        port: Int,
        volume: Int,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<Int> = withContext(Dispatchers.IO) {
        val clamped = volume.coerceIn(0, 100)
        val payload = JSONObject().put("volume", clamped).toString()
        CompanionHttpHelper.executePost(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/audio/volume",
            jsonBody = payload,
            authToken = authToken
        ) { clamped }
    }

    suspend fun setSystemVolume(profile: PcProfile, volume: Int): Result<Int> =
        setSystemVolume(profile.host, profile.agentPort, volume, profile.authToken, profile.useHttps)

    suspend fun toggleMute(
        host: String,
        port: Int,
        mute: Boolean,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("muted", mute).toString()
        CompanionHttpHelper.executePost(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/audio/mute",
            jsonBody = payload,
            authToken = authToken
        ) { mute }
    }

    suspend fun toggleMute(profile: PcProfile, mute: Boolean): Result<Boolean> =
        toggleMute(profile.host, profile.agentPort, mute, profile.authToken, profile.useHttps)

    suspend fun toggleMute(profile: PcProfile): Result<Boolean> {
        val currentAudio = getSystemAudio(profile).getOrNull()
        val targetMute = !(currentAudio?.isMuted ?: false)
        return toggleMute(profile, targetMute)
    }

    suspend fun getDisplayBrightnessStatus(
        host: String,
        port: Int,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<DisplayBrightnessState> = withContext(Dispatchers.IO) {
        val path = "/display/brightness"
        val url = "${CompanionHttpHelper.buildBaseUrl(host, port, useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        CompanionHttpHelper.applySecurityHeaders(
            builder = reqBuilder,
            method = "GET",
            path = path,
            authToken = authToken
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception(CompanionHttpHelper.extractErrorMessage(response)))
                }
                val body = response.body?.string()
                    ?: return@withContext Result.failure(Exception("Empty body"))
                val json = JSONObject(body)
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
                        unsupportedReason = if (!supported) {
                            errorMsg ?: "Hardware brightness control is unsupported on this PC's display."
                        } else null
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(Exception(CompanionHttpHelper.formatConnectionException(e, host), e))
        }
    }

    suspend fun getDisplayBrightnessStatus(profile: PcProfile): Result<DisplayBrightnessState> =
        getDisplayBrightnessStatus(profile.host, profile.agentPort, profile.authToken, profile.useHttps)

    suspend fun getDisplayBrightness(profile: PcProfile): Result<Int> =
        getDisplayBrightnessStatus(profile).map { it.currentBrightness }

    suspend fun setDisplayBrightness(
        host: String,
        port: Int,
        brightness: Int,
        displayId: String? = null,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<Int> = withContext(Dispatchers.IO) {
        val clamped = brightness.coerceIn(0, 100)
        val payload = JSONObject().apply {
            put("brightness", clamped)
            if (displayId != null) put("display", displayId)
        }.toString()
        CompanionHttpHelper.executePost(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/display/brightness",
            jsonBody = payload,
            authToken = authToken
        ) { clamped }
    }

    suspend fun setDisplayBrightness(
        profile: PcProfile,
        brightness: Int,
        displayId: String? = null
    ): Result<Int> = setDisplayBrightness(
        host = profile.host,
        port = profile.agentPort,
        brightness = brightness,
        displayId = displayId,
        authToken = profile.authToken,
        useHttps = profile.useHttps
    )

    suspend fun executePowerAction(
        host: String,
        port: Int,
        action: PowerAction,
        delaySeconds: Int = 0,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        val endpoint = when (action) {
            PowerAction.SHUTDOWN -> "shutdown"
            PowerAction.HIBERNATE -> "hibernate"
            PowerAction.SLEEP -> "sleep"
            PowerAction.RESTART -> "restart"
            PowerAction.LOCK -> "lock"
            PowerAction.WAKE_ON_LAN -> "wake"
        }
        val payload = JSONObject().apply {
            if (delaySeconds > 0) put("delay", delaySeconds)
        }.toString()

        CompanionHttpHelper.executePost(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/power/$endpoint",
            jsonBody = payload,
            authToken = authToken
        ) {
            if (delaySeconds > 0) "${action.title} scheduled in ${delaySeconds / 60}m"
            else "${action.title} executed successfully"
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
        useHttps = profile.useHttps
    )

    suspend fun cancelScheduledShutdown(
        host: String,
        port: Int,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executePost(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/power/cancel",
            jsonBody = "{}",
            authToken = authToken
        ) { "Scheduled shutdown cancelled" }
    }

    suspend fun cancelScheduledShutdown(profile: PcProfile): Result<String> =
        cancelScheduledShutdown(profile.host, profile.agentPort, profile.authToken, profile.useHttps)

    suspend fun executeSystemMediaAction(
        profile: PcProfile,
        action: SystemMediaAction
    ): Result<String> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/media/${action.endpoint}",
            jsonBody = "{}",
            authToken = profile.authToken
        ) { "Media: ${action.displayName}" }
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
        val payload = JSONObject().apply {
            put("pin", pin)
            put("device_id", deviceId)
            put("device_name", deviceName)
            if (role.isNotBlank()) put("role", role)
            if (sig.isNotBlank()) put("sig", sig)
            if (ts > 0L) put("ts", ts)
            if (profile.host.isNotBlank()) put("host", profile.host)
            put("port", profile.agentPort)
        }.toString()

        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/pair",
            jsonBody = payload,
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val body = response.body?.string() ?: "{}"
            val json = JSONObject(body)
            PairResult(
                isSuccess = true,
                deviceId = json.optString("device_id", deviceId),
                deviceName = json.optString("device_name", deviceName),
                role = json.optString("role", "guest"),
                token = json.optString("token", ""),
                e2eeKey = null
            )
        }
    }

    suspend fun getClients(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<ConnectedClient>> = withContext(Dispatchers.IO) {
        val path = "/clients"
        val url = "${CompanionHttpHelper.buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$path"
        val reqBuilder = Request.Builder().url(url)
        CompanionHttpHelper.applyProfileHeaders(
            builder = reqBuilder,
            profile = profile,
            method = "GET",
            path = path,
            deviceId = deviceId,
            deviceName = deviceName
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(Exception(CompanionHttpHelper.extractErrorMessage(response)))
                }
                val body = response.body?.string() ?: ""
                val json = JSONObject(body)
                val arr = json.optJSONArray("clients") ?: JSONArray()
                val list = buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.getJSONObject(i)
                        add(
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
                }
                Result.success(list)
            }
        } catch (e: Exception) {
            Result.failure(Exception(CompanionHttpHelper.formatConnectionException(e, profile.host), e))
        }
    }

    suspend fun revokeClient(
        profile: PcProfile,
        targetDeviceId: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("device_id", targetDeviceId).toString()
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/clients/revoke",
            jsonBody = payload,
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { true }
    }

    fun streamSystemEvents(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Flow<SystemBroadcastEvent> = CompanionHttpHelper.streamSse(
        sseClient = sseClient,
        profile = profile,
        path = "/events",
        deviceId = deviceId,
        deviceName = deviceName,
        parseData = { rawData ->
            val json = JSONObject(rawData)
            val dataObj = json.optJSONObject("data")
            SystemBroadcastEvent(
                version = json.optLong("version", 0L),
                event = json.optString("event", ""),
                volume = if (dataObj?.has("volume") == true) dataObj.optInt("volume") else null,
                muted = if (dataObj?.has("muted") == true) dataObj.optBoolean("muted") else null,
                brightness = if (dataObj?.has("brightness") == true) dataObj.optInt("brightness") else null,
                powerAction = dataObj?.optString("action")?.takeIf { it.isNotBlank() },
                sourceDeviceId = json.optString("source_device_id", ""),
                targetDeviceId = dataObj?.optString("device_id")?.takeIf { it.isNotBlank() }
            )
        },
        onFailure = { errMsg ->
            if (errMsg.contains("revoked", ignoreCase = true) ||
                errMsg.contains("Authentication required", ignoreCase = true) ||
                errMsg.contains("Unauthorized", ignoreCase = true) ||
                errMsg.contains("Forbidden", ignoreCase = true)
            ) {
                SystemBroadcastEvent(
                    version = 0L,
                    event = "auth_rejected",
                    powerAction = errMsg
                )
            } else {
                null
            }
        }
    )
}
