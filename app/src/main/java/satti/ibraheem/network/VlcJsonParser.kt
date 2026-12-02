package satti.ibraheem.network

import org.json.JSONArray
import org.json.JSONObject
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

internal object VlcJsonParser {

    private val STREAM_KEY_REGEX = Regex("""^Stream\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val DEFAULT_ASPECT_VALUES = setOf("", "default", "reset", "none", "0:0")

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

                val streamEntries = mutableListOf<Pair<Int, String>>()
                val keys = categoryObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val match = STREAM_KEY_REGEX.matchEntire(key.trim())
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
            val aspectRatio = if (rawAspect.lowercase() in DEFAULT_ASPECT_VALUES) {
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

    fun parseMediaBrowseJson(jsonString: String): VlcMediaBrowseResult {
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
                                extension = obj.optString("extension", ""),
                                mediaKind = obj.optString("media_kind", "")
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

    fun parseRecentMediaArray(recentArr: JSONArray?): List<VlcRecentMediaItem> {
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
