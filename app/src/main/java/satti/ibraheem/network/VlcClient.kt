package satti.ibraheem.network

import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import okhttp3.Response
import org.json.JSONObject
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcLaunchResult
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcStatus

class VlcClient(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient,
    private val sseClient: OkHttpClient = NetworkClientProvider.sharedSseClient
) {

    internal companion object {
        private const val VLC_OFFLINE_MESSAGE = "VLC Player is not running on PC or HTTP interface is disabled"
    }

    suspend fun getStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): VlcStatus = CompanionHttpHelper.executeProfileGet(
        client = client,
        profile = profile,
        path = "/vlc/status",
        deviceId = deviceId,
        deviceName = deviceName,
        badGatewayMessage = VLC_OFFLINE_MESSAGE
    ) { response, elapsed ->
        val body = response.body?.string()
        if (!body.isNullOrBlank()) {
            VlcJsonParser.parseVlcStatusJson(body, elapsed)
        } else {
            VlcStatus(isConnected = true, latencyMs = elapsed)
        }
    }.fold(
        onSuccess = { it },
        onFailure = { err ->
            var instanceCount = 0
            var instanceWarning: String? = null
            var reportedPort: Int? = null
            var endActionState = VlcEndActionState()
            var vlcInstalled = true
            if (err is CompanionHttpHelper.HttpResponseException && !err.rawBody.isNullOrBlank()) {
                try {
                    val errJson = JSONObject(err.rawBody)
                    instanceCount = errJson.optInt("vlc_instance_count", 0).coerceAtLeast(0)
                    instanceWarning = errJson.optString("vlc_instance_warning", "").takeIf { it.isNotBlank() }
                    reportedPort = errJson.optInt("vlc_port", 0).takeIf { it > 0 }
                    endActionState = VlcJsonParser.parseEndActionState(errJson.optJSONObject("end_action"))
                    if (errJson.has("vlc_installed")) {
                        vlcInstalled = errJson.optBoolean("vlc_installed", true)
                    }
                } catch (_: Exception) {
                }
            }
            val message = when (err) {
                is CompanionHttpHelper.ConnectionRequestException ->
                    "Cannot reach Lazy Assistant at ${profile.host}:${profile.agentPort} (${err.message})"
                else -> instanceWarning ?: err.message ?: VLC_OFFLINE_MESSAGE
            }
            VlcStatus(
                isConnected = false,
                latencyMs = null,
                endAction = endActionState,
                vlcInstalled = vlcInstalled,
                vlcInstanceCount = instanceCount,
                vlcInstanceWarning = instanceWarning,
                vlcPort = reportedPort,
                errorMessage = message
            )
        }
    )

    suspend fun sendCommand(
        profile: PcProfile,
        command: String,
        params: Map<String, String> = emptyMap(),
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        val queryMap = linkedMapOf("command" to command).apply { putAll(params) }
        return CompanionHttpHelper.executeProfileGet(
            client = client,
            profile = profile,
            path = "/vlc/command",
            queryParams = queryMap,
            deviceId = deviceId,
            deviceName = deviceName,
            badGatewayMessage = VLC_OFFLINE_MESSAGE
        ) { response, _ -> parseStatusResponse(response) }
    }

    suspend fun getPlaylist(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<VlcPlaylistItem>> = CompanionHttpHelper.executeProfileGet(
        client = client,
        profile = profile,
        path = "/vlc/playlist",
        deviceId = deviceId,
        deviceName = deviceName,
        badGatewayMessage = VLC_OFFLINE_MESSAGE
    ) { response, _ ->
        val body = response.body?.string()
        if (!body.isNullOrBlank()) {
            VlcJsonParser.parsePlaylistJson(body)
        } else {
            emptyList()
        }
    }

    fun streamVlcEvents(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Flow<VlcStatus> = CompanionHttpHelper.streamSse(
        sseClient = sseClient,
        profile = profile,
        path = "/vlc/events",
        deviceId = deviceId,
        deviceName = deviceName,
        parseData = { rawData -> VlcJsonParser.parseVlcStatusJson(rawData) },
        onFailure = { errMsg ->
            VlcStatus(
                isConnected = false,
                isSseTransportError = true,
                errorMessage = errMsg
            )
        }
    )

    suspend fun setVlcEndAction(
        profile: PcProfile,
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcEndActionState> {
        val wireAction = when (action) {
            PowerAction.SLEEP -> "sleep"
            PowerAction.SHUTDOWN -> "shutdown"
            PowerAction.HIBERNATE -> "hibernate"
            PowerAction.LOCK -> "lock"
            else -> return Result.failure(
                IllegalArgumentException("${action.title} is not supported for VLC finish timer")
            )
        }
        val payload = JSONObject()
            .put("action", wireAction)
            .put("mode", mode.wireValue)
            .put("grace_seconds", graceSeconds.coerceIn(0, 120))
            .toString()
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/vlc/end-action",
            jsonBody = payload,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response -> parseEndActionResponse(response) }
    }

    suspend fun cancelVlcEndAction(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcEndActionState> = CompanionHttpHelper.executeProfilePost(
        client = client,
        profile = profile,
        path = "/vlc/end-action/cancel",
        jsonBody = "{}",
        deviceId = deviceId,
        deviceName = deviceName
    ) { response -> parseEndActionResponse(response) }

    suspend fun launchVlc(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcLaunchResult> = CompanionHttpHelper.executeProfilePost(
        client = client,
        profile = profile,
        path = "/vlc/launch",
        jsonBody = "{}",
        deviceId = deviceId,
        deviceName = deviceName
    ) { response ->
        VlcJsonParser.parseLaunchResult(response.body?.string().orEmpty())
    }

    suspend fun browseMedia(
        profile: PcProfile,
        folder: String? = null,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcMediaBrowseResult> {
        val query = if (!folder.isNullOrBlank()) mapOf("folder" to folder) else emptyMap()
        return CompanionHttpHelper.executeProfileGet(
            client = client,
            profile = profile,
            path = "/vlc/media/browse",
            queryParams = query,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response, _ ->
            val body = response.body?.string().orEmpty()
            VlcJsonParser.parseMediaBrowseJson(body)
        }
    }

    suspend fun removeRecentMedia(
        profile: PcProfile,
        target: String? = null,
        mediaType: String? = null,
        clearAll: Boolean = false,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<VlcRecentMediaItem>> {
        val payload = JSONObject().put("clear_all", clearAll)
        if (!target.isNullOrBlank()) {
            payload.put("target", target)
        }
        if (!mediaType.isNullOrBlank()) {
            payload.put("media_type", mediaType)
        }
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/vlc/media/recent/remove",
            jsonBody = payload.toString(),
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            VlcJsonParser.parseRecentMediaArray(obj.optJSONArray("recent"))
        }
    }

    suspend fun openMedia(
        profile: PcProfile,
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        val payload = JSONObject().put("enqueue", enqueue)
        if (!path.isNullOrBlank()) {
            payload.put("path", path)
        }
        if (!url.isNullOrBlank()) {
            payload.put("url", url)
        }
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/vlc/open",
            jsonBody = payload.toString(),
            deviceId = deviceId,
            deviceName = deviceName
        ) { response -> parseStatusResponse(response) }
    }

    suspend fun loadSubtitle(
        profile: PcProfile,
        path: String,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        val payload = JSONObject().put("path", path)
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/vlc/subtitle/load",
            jsonBody = payload.toString(),
            deviceId = deviceId,
            deviceName = deviceName
        ) { response -> parseStatusResponse(response) }
    }

    suspend fun resumeVlcPlayback(
        profile: PcProfile,
        timeSeconds: Long,
        audioTrackId: Int? = null,
        subtitleTrackId: Int? = null,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> {
        val payload = JSONObject().put("time_seconds", timeSeconds.coerceAtLeast(0L))
        if (audioTrackId != null) {
            payload.put("audio_track_id", audioTrackId)
        }
        if (subtitleTrackId != null) {
            payload.put("subtitle_track_id", subtitleTrackId)
        }
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/vlc/resume",
            jsonBody = payload.toString(),
            deviceId = deviceId,
            deviceName = deviceName
        ) { response -> parseStatusResponse(response) }
    }

    suspend fun dismissVlcResume(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Unit> = CompanionHttpHelper.executeProfilePost(
        client = client,
        profile = profile,
        path = "/vlc/resume/dismiss",
        jsonBody = "{}",
        deviceId = deviceId,
        deviceName = deviceName
    ) { }

    suspend fun queueFolderMedia(
        profile: PcProfile,
        path: String,
        mediaKind: String = "all",
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Int> {
        val payload = JSONObject()
            .put("path", path)
            .put("media_kind", mediaKind.ifBlank { "all" })
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/vlc/media/queue-folder",
            jsonBody = payload.toString(),
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            obj.optInt("queued_count", 0)
        }
    }

    suspend fun clearResumeMarker(
        profile: PcProfile,
        target: String? = null,
        filename: String? = null,
        title: String? = null,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<Int> {
        val payload = JSONObject()
        if (!target.isNullOrBlank()) payload.put("target", target)
        if (!filename.isNullOrBlank()) payload.put("filename", filename)
        if (!title.isNullOrBlank()) payload.put("title", title)
        return CompanionHttpHelper.executeProfilePost(
            client = client,
            profile = profile,
            path = "/vlc/resume/clear",
            jsonBody = payload.toString(),
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            obj.optInt("cleared_count", 0)
        }
    }

    private fun parseEndActionResponse(response: Response): VlcEndActionState {
        val raw = response.body?.string().orEmpty()
        val root = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
        return VlcJsonParser.parseEndActionState(root.optJSONObject("end_action") ?: root)
    }

    private fun parseStatusResponse(response: Response): VlcStatus {
        val body = response.body?.string()
        return if (!body.isNullOrBlank()) {
            VlcJsonParser.parseVlcStatusJson(body)
        } else {
            VlcStatus(isConnected = true)
        }
    }
}
