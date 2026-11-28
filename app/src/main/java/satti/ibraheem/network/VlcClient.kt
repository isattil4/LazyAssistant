package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcLaunchResult
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaFolder
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo

class VlcClient(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient,
    private val sseClient: OkHttpClient = NetworkClientProvider.sharedSseClient
) {

    internal companion object {
        private const val VLC_OFFLINE_MESSAGE = "VLC Player is not running on PC or HTTP interface is disabled"

        internal fun parseEndActionState(obj: JSONObject?): VlcEndActionState {
            if (obj == null) return VlcEndActionState()
            val armed = obj.optBoolean("armed", false)
            val action = when (obj.optString("action", "").trim().lowercase()) {
                "sleep" -> PowerAction.SLEEP
                "shutdown" -> PowerAction.SHUTDOWN
                "hibernate" -> PowerAction.HIBERNATE
                "lock" -> PowerAction.LOCK
                else -> null
            }
            val mode = VlcEndActionMode.fromWire(obj.optString("mode", ""))
            val countdown = if (obj.has("countdown_remaining") && !obj.isNull("countdown_remaining")) {
                obj.optInt("countdown_remaining")
            } else {
                null
            }
            val grace = obj.optInt("grace_seconds", 30).coerceIn(0, 120)
            val warning = obj.optString("warning", "").takeIf { it.isNotBlank() }
            return VlcEndActionState(
                armed = armed,
                action = action,
                mode = mode,
                countdownSecondsRemaining = countdown,
                graceSeconds = grace,
                warning = warning
            )
        }
    }

    suspend fun getStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): VlcStatus = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executeGet(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/status",
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName,
            badGatewayMessage = VLC_OFFLINE_MESSAGE
        ) { response, elapsed ->
            val body = response.body?.string()
            if (!body.isNullOrBlank()) {
                parseVlcStatusJson(body, elapsed)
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
                        endActionState = parseEndActionState(errJson.optJSONObject("end_action"))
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
    }

    suspend fun sendCommand(
        profile: PcProfile,
        command: String,
        params: Map<String, String> = emptyMap(),
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> = withContext(Dispatchers.IO) {
        val queryMap = linkedMapOf("command" to command).apply { putAll(params) }
        CompanionHttpHelper.executeGet(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/command",
            queryParams = queryMap,
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName,
            badGatewayMessage = VLC_OFFLINE_MESSAGE
        ) { response, _ ->
            val body = response.body?.string()
            if (!body.isNullOrBlank()) {
                parseVlcStatusJson(body)
            } else {
                VlcStatus(isConnected = true)
            }
        }
    }

    suspend fun getPlaylist(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<VlcPlaylistItem>> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executeGet(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/playlist",
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName,
            badGatewayMessage = VLC_OFFLINE_MESSAGE
        ) { response, _ ->
            val body = response.body?.string()
            if (!body.isNullOrBlank()) {
                parsePlaylistJson(body)
            } else {
                emptyList()
            }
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
        parseData = { rawData -> parseVlcStatusJson(rawData) },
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
    ): Result<VlcEndActionState> = withContext(Dispatchers.IO) {
        val wireAction = when (action) {
            PowerAction.SLEEP -> "sleep"
            PowerAction.SHUTDOWN -> "shutdown"
            PowerAction.HIBERNATE -> "hibernate"
            PowerAction.LOCK -> "lock"
            else -> return@withContext Result.failure(
                IllegalArgumentException("${action.title} is not supported for VLC finish timer")
            )
        }
        val payload = JSONObject()
            .put("action", wireAction)
            .put("mode", mode.wireValue)
            .put("grace_seconds", graceSeconds.coerceIn(0, 120))
            .toString()
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/end-action",
            jsonBody = payload,
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val root = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            parseEndActionState(root.optJSONObject("end_action") ?: root)
        }
    }

    suspend fun cancelVlcEndAction(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcEndActionState> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/end-action/cancel",
            jsonBody = "{}",
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val root = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            parseEndActionState(root.optJSONObject("end_action") ?: root)
        }
    }

    suspend fun launchVlc(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcLaunchResult> = withContext(Dispatchers.IO) {
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/launch",
            jsonBody = "{}",
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            VlcLaunchResult(
                launched = obj.optBoolean("launched", true),
                running = obj.optBoolean("running", false),
                vlcInstalled = obj.optBoolean("vlc_installed", true),
                vlcPort = obj.optInt("vlc_port", 0).takeIf { it > 0 },
                error = obj.optString("error", "").takeIf { it.isNotBlank() }
            )
        }
    }

    suspend fun browseMedia(
        profile: PcProfile,
        folder: String? = null,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcMediaBrowseResult> = withContext(Dispatchers.IO) {
        val query = if (!folder.isNullOrBlank()) mapOf("folder" to folder) else emptyMap()
        CompanionHttpHelper.executeGet(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/media/browse",
            queryParams = query,
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response, _ ->
            val body = response.body?.string().orEmpty()
            parseMediaBrowseJson(body)
        }
    }

    suspend fun removeRecentMedia(
        profile: PcProfile,
        target: String? = null,
        mediaType: String? = null,
        clearAll: Boolean = false,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<VlcRecentMediaItem>> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("clear_all", clearAll)
        if (!target.isNullOrBlank()) {
            payload.put("target", target)
        }
        if (!mediaType.isNullOrBlank()) {
            payload.put("media_type", mediaType)
        }
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/media/recent/remove",
            jsonBody = payload.toString(),
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val raw = response.body?.string().orEmpty()
            val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
            parseRecentMediaArray(obj.optJSONArray("recent"))
        }
    }

    suspend fun openMedia(
        profile: PcProfile,
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("enqueue", enqueue)
        if (!path.isNullOrBlank()) {
            payload.put("path", path)
        }
        if (!url.isNullOrBlank()) {
            payload.put("url", url)
        }
        CompanionHttpHelper.executePost(
            client = client,
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = "/vlc/open",
            jsonBody = payload.toString(),
            authToken = profile.authToken,
            deviceId = deviceId,
            deviceName = deviceName
        ) { response ->
            val body = response.body?.string()
            if (!body.isNullOrBlank()) {
                parseVlcStatusJson(body)
            } else {
                VlcStatus(isConnected = true)
            }
        }
    }

    private fun parsePlaylistJson(jsonString: String): List<VlcPlaylistItem> {
        val result = mutableListOf<VlcPlaylistItem>()
        try {
            val root = JSONObject(jsonString)
            fun traverse(node: JSONObject) {
                val children = node.optJSONArray("children") ?: return
                for (i in 0 until children.length()) {
                    val child = children.optJSONObject(i) ?: continue
                    when (child.optString("type")) {
                        "leaf" -> result.add(
                            VlcPlaylistItem(
                                id = child.optString("id"),
                                name = child.optString("name"),
                                durationSeconds = child.optLong("duration", 0L),
                                isCurrent = child.has("current"),
                                uri = child.optString("uri", "")
                            )
                        )
                        "node" -> traverse(child)
                    }
                }
            }
            traverse(root)
        } catch (_: Exception) {
        }
        return result
    }

    internal fun parseVlcStatusJson(jsonString: String, latencyMs: Long? = null): VlcStatus {
        return try {
            val json = JSONObject(jsonString)
            val vlcInstanceCount = json.optInt("vlc_instance_count", 0).coerceAtLeast(0)
            val vlcInstanceWarning = json.optString("vlc_instance_warning", "").takeIf { it.isNotBlank() }
            val reportedVlcPort = json.optInt("vlc_port", 0).takeIf { it > 0 }
            val isVlcOffline = json.optBoolean("vlc_offline", false)
            val serverError = json.optString("error", "").takeIf { it.isNotBlank() }
            val shuffleEnabled = json.optBoolean("random", false)
            val repeatEnabled = json.optBoolean("repeat", false)
            val loopEnabled = json.optBoolean("loop", false)
            val vlcInstalled = if (json.has("vlc_installed")) json.optBoolean("vlc_installed", true) else true
            val endActionState = parseEndActionState(json.optJSONObject("end_action"))

            if (isVlcOffline) {
                return VlcStatus(
                    isConnected = false,
                    latencyMs = latencyMs,
                    state = PlaybackState.STOPPED,
                    shuffleEnabled = shuffleEnabled,
                    repeatEnabled = repeatEnabled,
                    loopEnabled = loopEnabled,
                    endAction = endActionState,
                    vlcInstalled = vlcInstalled,
                    vlcInstanceCount = vlcInstanceCount,
                    vlcInstanceWarning = vlcInstanceWarning,
                    vlcPort = reportedVlcPort,
                    isSseTransportError = false,
                    errorMessage = vlcInstanceWarning ?: serverError
                )
            }

            val state = when (json.optString("state", "stopped").lowercase()) {
                "playing" -> PlaybackState.PLAYING
                "paused" -> PlaybackState.PAUSED
                "stopped" -> PlaybackState.STOPPED
                else -> PlaybackState.UNKNOWN
            }

            val time = json.optLong("time", 0L)
            val length = json.optLong("length", 0L)
            val position = json.optDouble("position", 0.0).toFloat()
            val rawVolume = json.optInt("volume", 256)
            val volumePercent = ((rawVolume / 256.0) * 100).toInt().coerceIn(0, 200)
            val isFullscreen = json.optBoolean("fullscreen", false)
            val rate = json.optDouble("rate", 1.0).toFloat()

            var reportedAudioId = optIntAnyKey(
                json,
                "audio_track",
                "currentaudio",
                "audio_es",
                "audio-es",
                "current_audio_track"
            )
            var reportedSubtitleId = optIntAnyKey(
                json,
                "subtitle_track",
                "subtitles",
                "spu_es",
                "spu-es",
                "spu",
                "sub_track",
                "sub-track",
                "subtitle",
                "currentsubtitle",
                "current_subtitle_track"
            )
            val reportedSubtitleScale = optIntAnyKey(
                json,
                "sub_text_scale",
                "sub-text-scale",
                "subtitle_text_scale",
                "subtitle_scale"
            )

            var title = ""
            var artist = ""
            var album = ""
            var filename = ""
            var artworkUrl = json.optString("artwork_url", "")
            val audioTracks = mutableListOf<VlcTrackInfo>()
            val subtitleTracks = mutableListOf<VlcTrackInfo>()

            val categoryObj = json.optJSONObject("information")?.optJSONObject("category")
            if (categoryObj != null) {
                categoryObj.optJSONObject("meta")?.let { metaObj ->
                    title = metaObj.optString("title", "")
                    artist = metaObj.optString("artist", "")
                    album = metaObj.optString("album", "")
                    filename = metaObj.optString("filename", "")
                    artworkUrl = metaObj.optString("artwork_url", artworkUrl)
                }

                val streamRegex = Regex("""^Stream\s*(\d+)$""", RegexOption.IGNORE_CASE)
                val streamEntries = mutableListOf<Pair<Int, String>>()
                val keys = categoryObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val match = streamRegex.matchEntire(key.trim())
                    if (match != null) {
                        val streamNum = match.groupValues[1].toIntOrNull()
                        if (streamNum != null) {
                            streamEntries.add(streamNum to key)
                        }
                    }
                }
                streamEntries.sortBy { it.first }

                var audioDecodedId: Int? = null
                var subDecodedId: Int? = null

                for ((streamNum, key) in streamEntries) {
                    val streamObj = categoryObj.optJSONObject(key) ?: continue
                    val streamId = optIntAnyKey(streamObj, "id", "track_id", "es_id") ?: streamNum
                    val type = streamObj.optString("Type", "")
                    val lang = streamObj.optString("Language", "")
                    val codec = streamObj.optString("Codec", "")
                    val desc = streamObj.optString("Description", "")
                    val isExplicitSelected = isTruthyStreamFlag(streamObj, "selected", "active")
                    val isDecoded = hasDecodedStreamMarker(streamObj)

                    val label = buildString {
                        if (lang.isNotBlank()) append(lang)
                        if (desc.isNotBlank()) {
                            if (isNotEmpty()) append(" - ")
                            append(desc)
                        } else if (codec.isNotBlank()) {
                            if (isNotEmpty()) append(" (")
                            append(codec.take(20))
                            if (isNotEmpty()) append(")")
                        }
                        if (isEmpty()) append(key)
                    }

                    if (type.equals("Audio", ignoreCase = true)) {
                        audioTracks.add(
                            VlcTrackInfo(
                                id = streamId,
                                name = label,
                                isSelected = isExplicitSelected,
                                language = lang,
                                codec = codec
                            )
                        )
                        if (isExplicitSelected && reportedAudioId == null) {
                            reportedAudioId = streamId
                        }
                        if (isDecoded && audioDecodedId == null) {
                            audioDecodedId = streamId
                        }
                    } else if (type.equals("Subtitle", ignoreCase = true)) {
                        subtitleTracks.add(
                            VlcTrackInfo(
                                id = streamId,
                                name = label,
                                isSelected = isExplicitSelected,
                                language = lang,
                                codec = codec
                            )
                        )
                        if (isExplicitSelected && reportedSubtitleId == null) {
                            reportedSubtitleId = streamId
                        }
                        if (isDecoded && subDecodedId == null) {
                            subDecodedId = streamId
                        }
                    }
                }

                if (reportedAudioId == null && audioDecodedId != null) {
                    reportedAudioId = audioDecodedId
                }
                if (reportedSubtitleId == null && subDecodedId != null) {
                    reportedSubtitleId = subDecodedId
                }
            }

            val resolvedAudioId = reportedAudioId ?: -1
            val resolvedSubtitleId = reportedSubtitleId ?: -1
            val resolvedAudioTracks = audioTracks.map { it.copy(isSelected = it.id == resolvedAudioId) }
            val resolvedSubtitleTracks = subtitleTracks.map { it.copy(isSelected = it.id == resolvedSubtitleId) }

            val displayTitle = when {
                title.isNotBlank() -> title
                filename.isNotBlank() -> filename
                state == PlaybackState.PLAYING -> "Active Playback"
                else -> "No Media Playing"
            }

            val rawAspect = json.optString("aspect_ratio", "")
                .ifBlank { json.optString("aspectratio", "") }
                .trim()
            val aspectRatio = if (rawAspect.lowercase() in setOf("", "default", "reset", "none", "0:0")) {
                "default"
            } else {
                rawAspect
            }
            val cropRatio = json.optString("crop_ratio", "Default").ifBlank { "Default" }

            VlcStatus(
                isConnected = true,
                latencyMs = latencyMs,
                state = state,
                title = displayTitle,
                artist = artist,
                album = album,
                filename = filename,
                timeSeconds = time,
                lengthSeconds = length,
                positionPercent = position,
                volume = rawVolume,
                volumePercent = volumePercent,
                isFullscreen = isFullscreen,
                playbackRate = rate,
                audioTracks = resolvedAudioTracks,
                subtitleTracks = resolvedSubtitleTracks,
                currentAudioTrackId = resolvedAudioId,
                currentSubtitleTrackId = resolvedSubtitleId,
                subtitleScalePercent = (reportedSubtitleScale ?: 100).coerceIn(10, 500),
                aspectRatio = aspectRatio,
                cropRatio = cropRatio,
                hasReportedAudioTrack = reportedAudioId != null,
                hasReportedSubtitleTrack = reportedSubtitleId != null,
                hasReportedSubtitleScale = reportedSubtitleScale != null,
                shuffleEnabled = shuffleEnabled,
                repeatEnabled = repeatEnabled,
                loopEnabled = loopEnabled,
                artworkUrl = artworkUrl.trim(),
                endAction = endActionState,
                vlcInstalled = vlcInstalled,
                vlcInstanceCount = vlcInstanceCount,
                vlcInstanceWarning = vlcInstanceWarning,
                vlcPort = reportedVlcPort,
                errorMessage = null
            )
        } catch (e: Exception) {
            VlcStatus(
                isConnected = true,
                latencyMs = latencyMs,
                errorMessage = "Failed to parse VLC status: ${e.message}"
            )
        }
    }

    internal fun parseMediaBrowseJson(jsonString: String): VlcMediaBrowseResult {
        if (jsonString.isBlank()) return VlcMediaBrowseResult()
        val json = JSONObject(jsonString)
        val foldersArr = json.optJSONArray("folders")
        val folders = buildList {
            if (foldersArr != null) {
                for (i in 0 until foldersArr.length()) {
                    val obj = foldersArr.optJSONObject(i) ?: continue
                    val path = obj.optString("path", "")
                    if (path.isNotBlank()) {
                        add(VlcMediaFolder(name = obj.optString("name", path), path = path))
                    }
                }
            }
        }
        val entriesArr = json.optJSONArray("entries")
        val entries = buildList {
            if (entriesArr != null) {
                for (i in 0 until entriesArr.length()) {
                    val obj = entriesArr.optJSONObject(i) ?: continue
                    val path = obj.optString("path", "")
                    if (path.isNotBlank()) {
                        add(
                            VlcMediaEntry(
                                name = obj.optString("name", path),
                                path = path,
                                isDirectory = obj.optString("entry_type", "file") == "dir",
                                sizeBytes = obj.optLong("size_bytes", 0L),
                                extension = obj.optString("extension", "")
                            )
                        )
                    }
                }
            }
        }
        val recent = parseRecentMediaArray(json.optJSONArray("recent"))
        return VlcMediaBrowseResult(
            currentFolder = json.optString("current_folder", "").takeIf { it.isNotBlank() && !json.isNull("current_folder") },
            rootFolder = json.optString("root_folder", "").takeIf { it.isNotBlank() && !json.isNull("root_folder") },
            parentFolder = json.optString("parent_folder", "").takeIf { it.isNotBlank() && !json.isNull("parent_folder") },
            folders = folders,
            entries = entries,
            recent = recent,
            vlcInstalled = json.optBoolean("vlc_installed", true)
        )
    }

    private fun parseRecentMediaArray(recentArr: org.json.JSONArray?): List<VlcRecentMediaItem> {
        if (recentArr == null) return emptyList()
        return buildList {
            for (i in 0 until recentArr.length()) {
                val obj = recentArr.optJSONObject(i) ?: continue
                val target = obj.optString("target", "")
                if (target.isNotBlank()) {
                    add(
                        VlcRecentMediaItem(
                            target = target,
                            name = obj.optString("name", target),
                            mediaType = obj.optString("media_type", "stream"),
                            playedAtSeconds = obj.optDouble("played_at", 0.0)
                        )
                    )
                    if (size >= 4) break
                }
            }
        }
    }

    internal fun parseEndActionState(obj: JSONObject?): VlcEndActionState =
        Companion.parseEndActionState(obj)

    private fun isTruthyStreamFlag(obj: JSONObject, vararg keys: String): Boolean {
        val iterator = obj.keys()
        while (iterator.hasNext()) {
            val actualKey = iterator.next()
            if (keys.any { it.equals(actualKey, ignoreCase = true) }) {
                when (val raw = obj.opt(actualKey)) {
                    is Boolean -> if (raw) return true
                    is Number -> if (raw.toInt() == 1) return true
                    is String -> {
                        val normalized = raw.trim().lowercase()
                        if (normalized == "true" || normalized == "yes" || normalized == "1" ||
                            normalized == "active" || normalized == "selected"
                        ) {
                            return true
                        }
                    }
                }
            }
        }
        return false
    }

    private fun hasDecodedStreamMarker(obj: JSONObject): Boolean {
        val iterator = obj.keys()
        while (iterator.hasNext()) {
            val actualKey = iterator.next()
            if (actualKey.startsWith("Decoded", ignoreCase = true) && !obj.isNull(actualKey)) {
                val raw = obj.opt(actualKey)?.toString()?.trim().orEmpty()
                if (raw.isNotEmpty() && raw != "0") {
                    return true
                }
            }
        }
        return false
    }

    private fun optIntAnyKey(json: JSONObject, vararg keys: String): Int? {
        for (k in keys) {
            if (json.has(k) && !json.isNull(k)) {
                val raw = json.opt(k)
                when (raw) {
                    is Number -> return raw.toInt()
                    is String -> raw.trim().toIntOrNull()?.let { return it }
                }
            }
        }
        return null
    }
}
