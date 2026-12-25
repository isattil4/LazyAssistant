package satti.ibraheem.network

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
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
    val discoveryKey: String = "",
    val guestVlcOnly: Boolean = false,
    val supportsRepeatMode: Boolean = false
)

@Immutable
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
    ): CompanionStatusResult = CompanionHttpHelper.executeProfileGet(
        client = httpClient,
        profile = profile,
        path = "/status",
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

    suspend fun getSystemAudio(profile: PcProfile): Result<SystemAudioStatus> =
        CompanionHttpHelper.executeProfileGet(
            client = client,
            profile = profile,
            path = "/audio/status"
        ) { response, _ ->
            val body = response.body?.string() ?: throw IllegalStateException("Empty body")
            val json = JSONObject(body)
            SystemAudioStatus(
                volume = json.optInt("volume", 50).coerceIn(0, 100),
                isMuted = json.optBoolean("muted", false),
                isConnected = true
            )
        }

    suspend fun setSystemVolume(profile: PcProfile, volume: Int): Result<Int> {
        val clamped = volume.coerceIn(0, 100)
        val payload = JSONObject().put("volume", clamped).toString()
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/audio/volume",
            jsonBody = payload
        ) { clamped }
    }

    suspend fun toggleMute(profile: PcProfile, mute: Boolean): Result<Boolean> {
        val payload = JSONObject().put("muted", mute).toString()
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/audio/mute",
            jsonBody = payload
        ) { mute }
    }

    suspend fun getDisplayBrightnessStatus(profile: PcProfile): Result<DisplayBrightnessState> =
        CompanionHttpHelper.executeProfileGet(
            client = client,
            profile = profile,
            path = "/display/brightness"
        ) { response, _ ->
            val body = response.body?.string() ?: throw IllegalStateException("Empty body")
            CompanionJsonParser.parseDisplayBrightnessState(body)
        }

    suspend fun setDisplayBrightness(
        profile: PcProfile,
        brightness: Int,
        displayId: String? = null
    ): Result<Int> {
        val clamped = brightness.coerceIn(0, 100)
        val payload = JSONObject().apply {
            put("brightness", clamped)
            if (displayId != null) put("display", displayId)
        }.toString()
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/display/brightness",
            jsonBody = payload
        ) { clamped }
    }

    suspend fun executePowerAction(
        profile: PcProfile,
        action: PowerAction,
        delaySeconds: Int = 0
    ): Result<String> {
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

        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/power/$endpoint",
            jsonBody = payload
        ) {
            if (delaySeconds > 0) "${action.title} scheduled in ${CompanionJsonParser.formatDelayLabel(delaySeconds)}"
            else "${action.title} executed successfully"
        }
    }

    suspend fun cancelScheduledShutdown(profile: PcProfile, action: PowerAction? = null): Result<String> {
        val label = action?.title?.lowercase() ?: "power timer"
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/power/cancel",
            jsonBody = "{}"
        ) { "Scheduled $label cancelled" }
    }

    suspend fun executeSystemMediaAction(
        profile: PcProfile,
        action: SystemMediaAction
    ): Result<String> = CompanionHttpHelper.executeProfilePost(
        client = client,
        profile = profile,
        path = "/media/${action.endpoint}",
        jsonBody = "{}"
    ) { "Media: ${action.displayName}" }

    suspend fun pairDevice(
        profile: PcProfile,
        pin: String,
        deviceId: String,
        deviceName: String,
        role: String = "",
        sig: String = "",
        ts: Long = 0L,
        certFp: String = ""
    ): Result<PairResult> {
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

        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/pair",
            jsonBody = payload,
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
    ): Result<List<ConnectedClient>> = CompanionHttpHelper.executeProfileGet(
        client = client,
        profile = profile,
        path = "/clients",
        deviceId = deviceId,
        deviceName = deviceName
    ) { response, _ ->
        CompanionJsonParser.parseClientsList(response.body?.string().orEmpty())
    }

    suspend fun revokeClient(
        profile: PcProfile,
        targetDeviceId: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Boolean> {
        val payload = JSONObject().put("device_id", targetDeviceId).toString()
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/clients/revoke",
            jsonBody = payload,
            deviceId = deviceId,
            deviceName = deviceName
        ) { true }
    }

    suspend fun fetchInviteQr(
        profile: PcProfile,
        role: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<String> {
        val normalizedRole = if (role.equals("admin", ignoreCase = true)) "admin" else "guest"
        val body = JSONObject().put("role", normalizedRole).toString()
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/clients/qr",
            jsonBody = body,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val json = JSONObject(raw)
            val qrPayload = json.optString("qr_payload", "").trim()
            if (qrPayload.isBlank()) {
                throw IllegalStateException("Server response missing invite QR payload")
            }
            qrPayload
        }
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
                SystemBroadcastEvent(
                    version = 0L,
                    event = "stream_disconnected",
                    powerAction = errMsg
                )
            }
        }
    )

    suspend fun checkCompanionUpdates(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<CompanionUpdateCheckResult> = CompanionHttpHelper.executeProfilePost(
        client = client,
        profile = profile,
        path = "/updates/check",
        jsonBody = "{}",
        deviceId = deviceId,
        deviceName = deviceName
    ) { response ->
        CompanionJsonParser.parseCompanionUpdateCheckResult(response.body?.string().orEmpty())
    }

}
