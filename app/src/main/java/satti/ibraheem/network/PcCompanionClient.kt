package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.PairResult
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.model.SystemBroadcastEvent
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.util.AppLogger
import java.security.cert.X509Certificate

data class CompanionStatusResult(
    val isOnline: Boolean,
    val latencyMs: Long? = null,
    val hostname: String = "",
    val os: String = "",
    val isAuthenticated: Boolean = false,
    val modeMismatchWarning: String? = null,
    val stateVersion: Long = 0L,
    val deviceRole: String = "admin",
    val activeClients: Int = 1,
    val pairedClients: Int = 1,
    val isAuthRejected: Boolean = false,
    val isRevoked: Boolean = false,
    val scheduledPowerAction: PowerAction? = null,
    val scheduledPowerSecondsRemaining: Int? = null,
    val subnetPrefixLength: Int? = null,
    val serverVersion: String? = null,
    val apiVersion: Int? = null,
    val availableUpdate: CompanionUpdateInfo? = null,
    val serverId: String = "",
    val peerCertFingerprint: String? = null,
    val discoveryKey: String = ""
)

data class CompanionUpdateInfo(
    val version: String,
    val channel: String = "stable",
    val publishedAt: String = "",
    val releaseNotes: String = "",
    val minAndroidVersionCode: Int? = null,
    val url: String = ""
)

data class CompanionUpdateCheckResult(
    val status: String,
    val currentVersion: String? = null,
    val availableUpdate: CompanionUpdateInfo? = null,
    val error: String? = null
)

class PcCompanionClient(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient,
    private val sseClient: OkHttpClient = NetworkClientProvider.sharedSseClient
) {

    suspend fun checkStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): CompanionStatusResult = executeStatusCheck(
        httpClient = client,
        profile = profile,
        deviceId = deviceId,
        deviceName = deviceName,
        logFailures = true
    )

    fun createSubnetProbeClient(expectedServerFingerprint: String?): OkHttpClient =
        NetworkClientProvider.createProbeClient(
            expectedServerFingerprint = expectedServerFingerprint,
            baseClient = client
        )

    suspend fun probeStatus(
        host: String,
        port: Int,
        useHttps: Boolean,
        authToken: String = "",
        deviceId: String = "",
        deviceName: String = "",
        expectedServerFingerprint: String? = null,
        probeClient: OkHttpClient? = null
    ): CompanionStatusResult {
        val resolvedClient = probeClient ?: createSubnetProbeClient(expectedServerFingerprint)
        val probeProfile = PcProfile(
            name = host,
            host = host,
            agentPort = port,
            useHttps = useHttps,
            authToken = authToken
        )
        return executeStatusCheck(
            httpClient = resolvedClient,
            profile = probeProfile,
            deviceId = deviceId,
            deviceName = deviceName,
            logFailures = false
        )
    }

    private suspend fun executeStatusCheck(
        httpClient: OkHttpClient,
        profile: PcProfile,
        deviceId: String,
        deviceName: String,
        logFailures: Boolean
    ): CompanionStatusResult = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executeGet(
            client = httpClient,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/status",
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response, elapsed ->
            val body = response.body?.string() ?: ""
            val peerFp = (response.handshake?.peerCertificates?.firstOrNull() as? X509Certificate)
                ?.let { TofuCertStore.sha256Fingerprint(it) }
            val result = CompanionJsonParser.parseStatusResult(
                body = body,
                elapsed = elapsed,
                profile = profile,
                peerFp = peerFp
            )
            if (logFailures) {
                AppLogger.d(
                    "PcClient",
                    "GET /status -> 200 OK (${elapsed}ms, host=${result.hostname}, role=${result.deviceRole})"
                )
            }
            result
        }.fold(
            onSuccess = { it },
            onFailure = { err ->
                when (err) {
                    is CompanionHttpHelper.HttpResponseException -> {
                        val authRejected = err.code == 401 || err.code == 403
                        val revoked = authRejected && err.message.contains("revoked", ignoreCase = true)
                        CompanionStatusResult(
                            isOnline = false,
                            latencyMs = null,
                            modeMismatchWarning = err.message,
                            isAuthRejected = authRejected,
                            isRevoked = revoked
                        )
                    }
                    else -> {
                        val detail = err.message ?: "Connection error"
                        if (logFailures) {
                            AppLogger.w("PcClient", "GET /status failed for ${profile.host}: $detail")
                        }
                        val isSslChanged = err.cause is javax.net.ssl.SSLPeerUnverifiedException
                        CompanionStatusResult(
                            isOnline = false,
                            latencyMs = null,
                            modeMismatchWarning = if (isSslChanged) detail else null
                        )
                    }
                }
            }
        )
    }


    suspend fun getSystemAudio(
        host: String,
        port: Int,
        authToken: String = "",
        useHttps: Boolean = true
    ): Result<SystemAudioStatus> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executeGet(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/audio/status",
            authToken = authToken
        ) { response, _ ->
            val body = response.body?.string() ?: throw IllegalStateException("Empty body")
            val json = JSONObject(body)
            SystemAudioStatus(
                volume = json.optInt("volume", 50).coerceIn(0, 100),
                isMuted = json.optBoolean("muted", false),
                isConnected = true
            )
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
        CompanionHttpHelper.executeGet(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/display/brightness",
            authToken = authToken
        ) { response, _ ->
            val body = response.body?.string() ?: throw IllegalStateException("Empty body")
            CompanionJsonParser.parseDisplayBrightnessState(body)
        }
    }

    suspend fun getDisplayBrightnessStatus(profile: PcProfile): Result<DisplayBrightnessState> =
        getDisplayBrightnessStatus(profile.host, profile.agentPort, profile.authToken, profile.useHttps)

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
            if (delaySeconds > 0) "${action.title} scheduled in ${formatDelayLabel(delaySeconds)}"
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
        useHttps: Boolean = true,
        action: PowerAction? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val label = action?.title?.lowercase() ?: "power timer"
        CompanionHttpHelper.executePost(
            client = client,
            host = host,
            port = port,
            useHttps = useHttps,
            path = "/power/cancel",
            jsonBody = "{}",
            authToken = authToken
        ) { "Scheduled $label cancelled" }
    }

    suspend fun cancelScheduledShutdown(profile: PcProfile, action: PowerAction? = null): Result<String> =
        cancelScheduledShutdown(profile.host, profile.agentPort, profile.authToken, profile.useHttps, action)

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
        ts: Long = 0L,
        certFp: String = ""
    ): Result<PairResult> = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("pin", pin)
            put("device_id", deviceId)
            put("device_name", deviceName)
            if (role.isNotBlank()) put("role", role)
            if (sig.isNotBlank()) put("sig", sig)
            if (ts > 0L) put("ts", ts)
            if (certFp.isNotBlank()) put("cert_fp", certFp.trim().lowercase())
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
            CompanionJsonParser.parsePairResult(
                body = response.body?.string().orEmpty(),
                fallbackDeviceId = deviceId,
                fallbackDeviceName = deviceName
            )
        }
    }

    suspend fun getClients(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<ConnectedClient>> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executeGet(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/clients",
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response, _ ->
            CompanionJsonParser.parseClientsList(response.body?.string().orEmpty())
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
        parseData = { rawData -> CompanionJsonParser.parseSystemBroadcastEvent(rawData) },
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

    suspend fun checkCompanionUpdates(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<CompanionUpdateCheckResult> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/updates/check",
            jsonBody = "{}",
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            CompanionJsonParser.parseCompanionUpdateCheckResult(response.body?.string().orEmpty())
        }
    }

    companion object {
        internal fun parseCompanionUpdateInfo(upd: JSONObject?): CompanionUpdateInfo? =
            CompanionJsonParser.parseCompanionUpdateInfo(upd)

        internal fun parseScheduledPowerAction(raw: String?): PowerAction? =
            CompanionJsonParser.parseScheduledPowerAction(raw)

        internal fun formatDelayLabel(delaySeconds: Int): String =
            CompanionJsonParser.formatDelayLabel(delaySeconds)
    }
}
