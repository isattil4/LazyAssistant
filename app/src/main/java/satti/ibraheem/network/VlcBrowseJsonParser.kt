package satti.ibraheem.network

import org.json.JSONArray
import org.json.JSONObject
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaFolder
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcTrackInfo

internal object VlcBrowseJsonParser {

    fun parseNextEpisode(obj: JSONObject?): VlcNextEpisodeInfo? {
        if (obj == null) return null
        val path = obj.optString("path", "").trim()
        val name = obj.optString("name", "").trim()
        if (path.isBlank() || name.isBlank()) return null
        return VlcNextEpisodeInfo(
            name = name,
            path = path,
            episodeLabel = obj.optString("episode_label", "").trim(),
            afterName = obj.optString("after_name", "").trim(),
            isFinished = obj.optBoolean("is_finished", false)
        )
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
                                mediaKind = obj.optString("media_kind", ""),
                                resumeTimeSeconds = obj.optLong("resume_time_seconds", 0L).coerceAtLeast(0L),
                                lengthSeconds = obj.optLong("length_seconds", 0L).coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }
        }
        return VlcMediaBrowseResult(
            currentFolder = json.optString("current_folder", "").takeIf { it.isNotBlank() && !json.isNull("current_folder") },
            rootFolder = json.optString("root_folder", "").takeIf { it.isNotBlank() && !json.isNull("root_folder") },
            parentFolder = json.optString("parent_folder", "").takeIf { it.isNotBlank() && !json.isNull("parent_folder") },
            folders = folders,
            entries = entries,
            recent = parseRecentMediaArray(json.optJSONArray("recent")),
            nextEpisode = parseNextEpisode(json.optJSONObject("next_episode")),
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
                            playedAtSeconds = obj.optDouble("played_at", 0.0),
                            resumeTimeSeconds = obj.optLong("resume_time_seconds", 0L).coerceAtLeast(0L),
                            lengthSeconds = obj.optLong("length_seconds", 0L).coerceAtLeast(0L)
                        )
                    )
                    if (size >= 4) break
                }
            }
        }
    }

    fun reconcileLoadedSubtitle(
        subtitleTracks: MutableList<VlcTrackInfo>,
        loadedSubtitle: String,
        loadedSubtitleTrackId: Int?,
        reportedSubtitleId: Int?
    ): Int? {
        if (loadedSubtitle.isBlank()) return reportedSubtitleId
        if (loadedSubtitleTrackId != null) {
            val idx = subtitleTracks.indexOfFirst { it.id == loadedSubtitleTrackId }
            if (idx >= 0) {
                val existing = subtitleTracks[idx]
                val needsBetterName = existing.isGenericLabel ||
                    (!existing.matchesSubtitleName(loadedSubtitle) && existing.language.isBlank())
                if (needsBetterName) {
                    subtitleTracks[idx] = existing.copy(name = loadedSubtitle)
                }
            } else {
                subtitleTracks.add(
                    VlcTrackInfo(
                        id = loadedSubtitleTrackId,
                        name = loadedSubtitle,
                        isSelected = true,
                        language = "External",
                        codec = "subt"
                    )
                )
            }
            return loadedSubtitleTrackId
        }
        if (reportedSubtitleId == null || reportedSubtitleId == -1) {
            val matched = subtitleTracks.lastOrNull { it.matchesSubtitleName(loadedSubtitle) }
            if (matched != null) return matched.id
        }
        return reportedSubtitleId
    }
}
