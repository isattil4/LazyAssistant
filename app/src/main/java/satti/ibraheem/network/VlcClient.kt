package satti.ibraheem.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo

class VlcClient(
    private val client: OkHttpClient = NetworkClientProvider.sharedClient,
    private val sseClient: OkHttpClient = NetworkClientProvider.sharedSseClient
) {

    private companion object {
        const val VLC_OFFLINE_MESSAGE = "VLC Player is not running on PC or HTTP interface is disabled"
    }

    suspend fun getStatus(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): VlcStatus = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val companionPath = "/vlc/status"
        val companionUrl = "${CompanionHttpHelper.buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$companionPath"
        val reqBuilder = Request.Builder().url(companionUrl)
        CompanionHttpHelper.applyProfileHeaders(
            builder = reqBuilder,
            profile = profile,
            method = "GET",
            path = companionPath,
            deviceId = deviceId,
            deviceName = deviceName,
            includeVlcHeaders = true
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                val elapsed = System.currentTimeMillis() - start
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        return@withContext parseVlcStatusJson(body, elapsed)
                    }
                    return@withContext VlcStatus(isConnected = true, latencyMs = elapsed)
                } else {
                    return@withContext VlcStatus(
                        isConnected = false,
                        latencyMs = null,
                        errorMessage = CompanionHttpHelper.extractErrorMessage(response, VLC_OFFLINE_MESSAGE)
                    )
                }
            }
        } catch (e: Exception) {
            VlcStatus(
                isConnected = false,
                latencyMs = null,
                errorMessage = "Cannot reach Lazy Assistant at ${profile.host}:${profile.agentPort} (${CompanionHttpHelper.formatConnectionException(e, profile.host)})"
            )
        }
    }

    suspend fun sendCommand(
        profile: PcProfile,
        command: String,
        params: Map<String, String> = emptyMap(),
        deviceId: String = "",
        deviceName: String = ""
    ): Result<VlcStatus> = withContext(Dispatchers.IO) {
        val companionPath = "/vlc/command"
        val queryMap = linkedMapOf("command" to command).apply { putAll(params) }
        val url = CompanionHttpHelper.buildUrlWithQuery(
            host = profile.host,
            port = profile.agentPort,
            useHttps = profile.useHttps,
            path = companionPath,
            queryParams = queryMap
        ) ?: return@withContext Result.failure(IllegalArgumentException("Invalid host or URL"))

        val reqBuilder = Request.Builder().url(url)
        CompanionHttpHelper.applyProfileHeaders(
            builder = reqBuilder,
            profile = profile,
            method = "GET",
            path = companionPath,
            deviceId = deviceId,
            deviceName = deviceName,
            includeVlcHeaders = true
        )

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) {
                        return@withContext Result.success(parseVlcStatusJson(body))
                    }
                    Result.success(VlcStatus(isConnected = true))
                } else {
                    Result.failure(Exception(CompanionHttpHelper.extractErrorMessage(response, VLC_OFFLINE_MESSAGE)))
                }
            }
        } catch (e: Exception) {
            Result.failure(Exception(CompanionHttpHelper.formatConnectionException(e, profile.host), e))
        }
    }

    suspend fun getPlaylist(
        profile: PcProfile,
        deviceId: String = "",
        deviceName: String = ""
    ): Result<List<VlcPlaylistItem>> =
        withContext(Dispatchers.IO) {
            val companionPath = "/vlc/playlist"
            val companionUrl = "${CompanionHttpHelper.buildBaseUrl(profile.host, profile.agentPort, profile.useHttps)}$companionPath"
            val reqBuilder = Request.Builder().url(companionUrl)
            CompanionHttpHelper.applyProfileHeaders(
                builder = reqBuilder,
                profile = profile,
                method = "GET",
                path = companionPath,
                deviceId = deviceId,
                deviceName = deviceName,
                includeVlcHeaders = true
            )

            try {
                client.newCall(reqBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string()
                        if (!body.isNullOrBlank()) {
                            return@withContext Result.success(parsePlaylistJson(body))
                        }
                        Result.success(emptyList())
                    } else {
                        Result.failure(Exception(CompanionHttpHelper.extractErrorMessage(response, VLC_OFFLINE_MESSAGE)))
                    }
                }
            } catch (e: Exception) {
                Result.failure(Exception(CompanionHttpHelper.formatConnectionException(e, profile.host), e))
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
        includeVlcHeaders = true,
        parseData = { rawData -> parseVlcStatusJson(rawData) },
        onFailure = { errMsg -> VlcStatus(isConnected = false, errorMessage = errMsg) }
    )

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

    private fun parseVlcStatusJson(jsonString: String, latencyMs: Long? = null): VlcStatus {
        return try {
            val json = JSONObject(jsonString)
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

            var title = ""
            var artist = ""
            var album = ""
            var filename = ""
            val audioTracks = mutableListOf<VlcTrackInfo>()
            val subtitleTracks = mutableListOf<VlcTrackInfo>()

            val categoryObj = json.optJSONObject("information")?.optJSONObject("category")
            if (categoryObj != null) {
                categoryObj.optJSONObject("meta")?.let { metaObj ->
                    title = metaObj.optString("title", "")
                    artist = metaObj.optString("artist", "")
                    album = metaObj.optString("album", "")
                    filename = metaObj.optString("filename", "")
                }

                var audioIdx = 1
                var subIdx = 0
                val keys = categoryObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key.startsWith("Stream", ignoreCase = true)) {
                        val streamObj = categoryObj.optJSONObject(key) ?: continue
                        val type = streamObj.optString("Type", "")
                        val lang = streamObj.optString("Language", "")
                        val codec = streamObj.optString("Codec", "")
                        val desc = streamObj.optString("Description", "")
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
                                    id = audioIdx++,
                                    name = label,
                                    language = lang,
                                    codec = codec
                                )
                            )
                        } else if (type.equals("Subtitle", ignoreCase = true)) {
                            subtitleTracks.add(
                                VlcTrackInfo(
                                    id = subIdx++,
                                    name = label,
                                    language = lang,
                                    codec = codec
                                )
                            )
                        }
                    }
                }
            }

            val displayTitle = when {
                title.isNotBlank() -> title
                filename.isNotBlank() -> filename
                state == PlaybackState.PLAYING -> "Active Playback"
                else -> "No Media Playing"
            }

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
                audioTracks = audioTracks,
                subtitleTracks = subtitleTracks,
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
}
