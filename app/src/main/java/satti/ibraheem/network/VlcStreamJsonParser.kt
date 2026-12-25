package satti.ibraheem.network

import org.json.JSONObject
import satti.ibraheem.model.VlcTrackInfo

internal object VlcStreamJsonParser {

    private const val STREAM_KEY_PREFIX = "Stream"
    private const val STREAM_FLAG_SELECTED = 1
    private const val STREAM_FLAG_DECODED = 2

    data class ParsedStreamCategory(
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

    fun parseStreamCategory(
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
            val streamNum = parseStreamKeyNumber(key)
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

    fun optIntAnyKey(json: JSONObject, vararg keys: String): Int? {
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

    fun reconcileTrackSelection(tracks: List<VlcTrackInfo>, selectedId: Int): List<VlcTrackInfo> {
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

    fun parseStreamKeyNumber(key: String): Int? {
        val len = key.length
        var start = 0
        while (start < len && key[start].isWhitespace()) start++
        var end = len
        while (end > start && key[end - 1].isWhitespace()) end--
        if (end - start <= STREAM_KEY_PREFIX.length) return null
        if (!key.regionMatches(start, STREAM_KEY_PREFIX, 0, STREAM_KEY_PREFIX.length, ignoreCase = true)) {
            return null
        }
        var idx = start + STREAM_KEY_PREFIX.length
        while (idx < end && key[idx].isWhitespace()) idx++
        if (idx >= end) return null
        var value = 0L
        while (idx < end) {
            val ch = key[idx]
            if (ch !in '0'..'9') return null
            value = value * 10L + (ch - '0')
            if (value > Int.MAX_VALUE) return null
            idx++
        }
        return value.toInt()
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
}
