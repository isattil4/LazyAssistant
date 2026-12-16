package satti.ibraheem.network

import org.json.JSONArray
import org.json.JSONObject
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcLaunchResult
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo

internal object VlcJsonParser {

    private val STREAM_KEY_REGEX = Regex("""^Stream\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private const val STREAM_FLAG_SELECTED = 1
    private const val STREAM_FLAG_DECODED = 2

    private data class ParsedStreamCategory(
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val filename: String = "",
        val artworkUrl: String = "",
        val audioTracks: List<VlcTrackInfo> = emptyList(),
        val subtitleTracks: MutableList<VlcTrackInfo> = mutableListOf(),
        val reportedAudioId: Int? = null,
        val reportedSubtitleId: Int? = null
    )

    fun parseEndActionState(obj: JSONObject?): VlcEndActionState {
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

    fun parseResumeState(obj: JSONObject?): VlcResumeState? {
        if (obj == null) return null
        val timeSeconds = obj.optLong("time_seconds", 0L)
        if (timeSeconds < 10L) return null
        val filename = obj.optString("filename", "").trim()
        val title = obj.optString("title", "").trim()
        val lengthSeconds = obj.optLong("length_seconds", 0L).coerceAtLeast(0L)
        val audioTrackId = if (obj.has("audio_track_id") && !obj.isNull("audio_track_id")) {
            obj.optInt("audio_track_id")
        } else {
            null
        }
        val subtitleTrackId = if (obj.has("subtitle_track_id") && !obj.isNull("subtitle_track_id")) {
            obj.optInt("subtitle_track_id")
        } else {
            null
        }
        return VlcResumeState(
            filename = filename,
            title = title,
            timeSeconds = timeSeconds,
            lengthSeconds = lengthSeconds,
            audioTrackId = audioTrackId,
            subtitleTrackId = subtitleTrackId,
            updatedAt = obj.optDouble("updated_at", 0.0)
        )
    }

    fun parseLaunchResult(raw: String): VlcLaunchResult {
        val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
        return VlcLaunchResult(
            launched = obj.optBoolean("launched", true),
            running = obj.optBoolean("running", false),
            vlcInstalled = obj.optBoolean("vlc_installed", true),
            vlcPort = obj.optInt("vlc_port", 0).takeIf { it > 0 },
            error = obj.optString("error", "").takeIf { it.isNotBlank() }
        )
    }

    fun parsePlaylistJson(jsonString: String): List<VlcPlaylistItem> {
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

    fun parseVlcStatusJson(jsonString: String, latencyMs: Long? = null): VlcStatus {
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
            val resumeState = parseResumeState(json.optJSONObject("resume_state"))
            val nextEpisode = VlcBrowseJsonParser.parseNextEpisode(json.optJSONObject("next_episode"))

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
                    nextEpisode = nextEpisode,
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
            val volumePercent = VlcStatus.rawVolumeToPercent(rawVolume)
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

            val loadedSubtitle = json.optString("loaded_subtitle", "").trim()
            val loadedSubtitleTrackId = optIntAnyKey(json, "loaded_subtitle_track_id")
            if (loadedSubtitleTrackId != null) {
                reportedSubtitleId = loadedSubtitleTrackId
            }

            val parsedCategory = parseStreamCategory(
                categoryObj = json.optJSONObject("information")?.optJSONObject("category"),
                initialArtworkUrl = json.optString("artwork_url", ""),
                initialAudioId = reportedAudioId,
                initialSubtitleId = reportedSubtitleId
            )

            val resolvedAudioId = parsedCategory.reportedAudioId ?: -1
            reportedSubtitleId = VlcBrowseJsonParser.reconcileLoadedSubtitle(
                subtitleTracks = parsedCategory.subtitleTracks,
                loadedSubtitle = loadedSubtitle,
                loadedSubtitleTrackId = loadedSubtitleTrackId,
                reportedSubtitleId = parsedCategory.reportedSubtitleId
            )

            val resolvedSubtitleId = reportedSubtitleId ?: -1
            val resolvedAudioTracks = reconcileTrackSelection(parsedCategory.audioTracks, resolvedAudioId)
            val resolvedSubtitleTracks = reconcileTrackSelection(parsedCategory.subtitleTracks, resolvedSubtitleId)

            val displayTitle = when {
                parsedCategory.title.isNotBlank() -> parsedCategory.title
                parsedCategory.filename.isNotBlank() -> parsedCategory.filename
                state == PlaybackState.PLAYING -> "Active Playback"
                else -> "No Media Playing"
            }

            val rawAspect = json.optString("aspect_ratio", "")
                .ifBlank { json.optString("aspectratio", "") }
            val aspectRatio = VlcStatus.normalizeAspectRatio(rawAspect)
            val cropRatio = json.optString("crop_ratio", "Default").ifBlank { "Default" }

            val title = parsedCategory.title
            val artist = parsedCategory.artist
            val album = parsedCategory.album
            val filename = parsedCategory.filename
            val artworkUrl = parsedCategory.artworkUrl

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
                activeExternalSubtitle = loadedSubtitle,
                resumeState = resumeState,
                nextEpisode = nextEpisode,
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

    fun parseMediaBrowseJson(jsonString: String): VlcMediaBrowseResult =
        VlcBrowseJsonParser.parseMediaBrowseJson(jsonString)

    fun parseRecentMediaArray(recentArr: JSONArray?): List<VlcRecentMediaItem> =
        VlcBrowseJsonParser.parseRecentMediaArray(recentArr)

    private fun parseStreamCategory(
        categoryObj: JSONObject?,
        initialArtworkUrl: String,
        initialAudioId: Int?,
        initialSubtitleId: Int?
    ): ParsedStreamCategory {
        if (categoryObj == null) {
            return ParsedStreamCategory(
                artworkUrl = initialArtworkUrl,
                reportedAudioId = initialAudioId,
                reportedSubtitleId = initialSubtitleId
            )
        }
        var title = ""
        var artist = ""
        var album = ""
        var filename = ""
        var artworkUrl = initialArtworkUrl
        categoryObj.optJSONObject("meta")?.let { metaObj ->
            title = metaObj.optString("title", "")
            artist = metaObj.optString("artist", "")
            album = metaObj.optString("album", "")
            filename = metaObj.optString("filename", "")
            artworkUrl = metaObj.optString("artwork_url", artworkUrl)
        }

        var streamEntries: MutableList<Pair<Int, String>>? = null
        val keys = categoryObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val trimmed = key.trim()
            if (!trimmed.startsWith("Stream", ignoreCase = true)) continue
            val streamNum = STREAM_KEY_REGEX.matchEntire(trimmed)?.groupValues?.get(1)?.toIntOrNull()
            if (streamNum != null) {
                val list = streamEntries ?: mutableListOf<Pair<Int, String>>().also { streamEntries = it }
                list.add(streamNum to key)
            }
        }
        if (streamEntries == null) {
            return ParsedStreamCategory(
                title = title,
                artist = artist,
                album = album,
                filename = filename,
                artworkUrl = artworkUrl,
                reportedAudioId = initialAudioId,
                reportedSubtitleId = initialSubtitleId
            )
        }
        if (streamEntries.size > 1) {
            streamEntries.sortBy { it.first }
        }

        val audioTracks = mutableListOf<VlcTrackInfo>()
        val subtitleTracks = mutableListOf<VlcTrackInfo>()
        var reportedAudioId = initialAudioId
        var reportedSubtitleId = initialSubtitleId
        var audioDecodedId: Int? = null
        var subDecodedId: Int? = null

        for ((streamNum, key) in streamEntries) {
            val streamObj = categoryObj.optJSONObject(key) ?: continue
            val type = streamObj.optString("Type", "")
            val isAudio = type.equals("Audio", ignoreCase = true)
            val isSubtitle = !isAudio && type.equals("Subtitle", ignoreCase = true)
            if (!isAudio && !isSubtitle) continue

            val streamId = optIntAnyKey(streamObj, "id", "track_id", "es_id") ?: streamNum
            val lang = streamObj.optString("Language", "")
            val codec = streamObj.optString("Codec", "")
            val desc = streamObj.optString("Description", "")
            val flags = scanStreamFlags(streamObj)
            val isSelected = (flags and STREAM_FLAG_SELECTED) != 0
            val isDecoded = (flags and STREAM_FLAG_DECODED) != 0
            val label = buildStreamLabel(key, lang, desc, codec)
            val info = VlcTrackInfo(id = streamId, name = label, isSelected = isSelected, language = lang, codec = codec)

            if (isAudio) {
                audioTracks.add(info)
                if (isSelected && reportedAudioId == null) reportedAudioId = streamId
                if (isDecoded && audioDecodedId == null) audioDecodedId = streamId
            } else {
                subtitleTracks.add(info)
                if (isSelected && reportedSubtitleId == null) reportedSubtitleId = streamId
                if (isDecoded && subDecodedId == null) subDecodedId = streamId
            }
        }

        return ParsedStreamCategory(
            title = title,
            artist = artist,
            album = album,
            filename = filename,
            artworkUrl = artworkUrl,
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            reportedAudioId = reportedAudioId ?: audioDecodedId,
            reportedSubtitleId = reportedSubtitleId ?: subDecodedId
        )
    }

    private fun buildStreamLabel(key: String, lang: String, desc: String, codec: String): String = buildString {
        if (lang.isNotBlank()) append(lang)
        if (desc.isNotBlank()) {
            if (isNotEmpty()) append(" - ")
            append(desc)
        } else if (codec.isNotBlank()) {
            if (isNotEmpty()) append(" (").append(codec.take(20)).append(")") else append(codec.take(20))
        }
        if (isEmpty()) append(key)
    }

    private fun scanStreamFlags(obj: JSONObject): Int {
        var flags = 0
        val iterator = obj.keys()
        while (iterator.hasNext()) {
            val actualKey = iterator.next()
            if ((flags and STREAM_FLAG_SELECTED) == 0 &&
                (actualKey.equals("selected", ignoreCase = true) ||
                    actualKey.equals("active", ignoreCase = true))
            ) {
                if (isTruthyStreamValue(obj.opt(actualKey))) {
                    flags = flags or STREAM_FLAG_SELECTED
                }
            } else if ((flags and STREAM_FLAG_DECODED) == 0 &&
                actualKey.startsWith("Decoded", ignoreCase = true) &&
                !obj.isNull(actualKey)
            ) {
                val hasDecoded = when (val raw = obj.opt(actualKey)) {
                    is Number -> raw.toLong() != 0L
                    is Boolean -> raw
                    is String -> {
                        val t = raw.trim()
                        t.isNotEmpty() && t != "0"
                    }
                    else -> raw != null && raw.toString().trim().let { it.isNotEmpty() && it != "0" }
                }
                if (hasDecoded) {
                    flags = flags or STREAM_FLAG_DECODED
                }
            }
            if (flags == (STREAM_FLAG_SELECTED or STREAM_FLAG_DECODED)) break
        }
        return flags
    }

    private fun isTruthyStreamValue(raw: Any?): Boolean = when (raw) {
        is Boolean -> raw
        is Number -> raw.toInt() == 1
        is String -> {
            val normalized = raw.trim().lowercase()
            normalized == "true" || normalized == "yes" || normalized == "1" ||
                normalized == "active" || normalized == "selected"
        }
        else -> false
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

    private fun reconcileTrackSelection(tracks: List<VlcTrackInfo>, selectedId: Int): List<VlcTrackInfo> {
        if (tracks.isEmpty()) return tracks
        var allMatch = true
        for (i in tracks.indices) {
            val track = tracks[i]
            if (track.isSelected != (track.id == selectedId)) {
                allMatch = false
                break
            }
        }
        if (allMatch) return tracks
        return tracks.map { track ->
            val shouldSelect = track.id == selectedId
            if (track.isSelected == shouldSelect) track else track.copy(isSelected = shouldSelect)
        }
    }
}
