package satti.ibraheem.model

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.roundToInt

enum class PlaybackState {
    PLAYING,
    PAUSED,
    STOPPED,
    UNKNOWN
}

enum class VlcRepeatMode {
    OFF,
    LOOP_QUEUE,
    LOOP_ONE;

    fun next(): VlcRepeatMode = when (this) {
        OFF -> LOOP_QUEUE
        LOOP_QUEUE -> LOOP_ONE
        LOOP_ONE -> OFF
    }
}

@Immutable
data class VlcTrackInfo(
    val id: Int,
    val name: String,
    val isSelected: Boolean = false,
    val language: String = "",
    val codec: String = ""
) {
    val isGenericLabel: Boolean
        get() = name.startsWith("Stream ", ignoreCase = true) ||
            (codec.isNotBlank() && name.equals(codec, ignoreCase = true))

    fun matchesSubtitleName(subtitleFilename: String): Boolean {
        val trimmed = subtitleFilename.trim()
        if (trimmed.isBlank()) return false
        val stem = trimmed.substringBeforeLast('.')
        return name.equals(trimmed, ignoreCase = true) ||
            name.contains(trimmed, ignoreCase = true) ||
            trimmed.contains(name, ignoreCase = true) ||
            (stem.isNotBlank() && name.contains(stem, ignoreCase = true))
    }
}

@Immutable
data class VlcPlaylistItem(
    val id: String,
    val name: String,
    val durationSeconds: Long = 0,
    val isCurrent: Boolean = false,
    val uri: String = ""
) {
    val formattedDuration: String
        get() = if (durationSeconds > 0) VlcStatus.formatDuration(durationSeconds) else ""
}

enum class VlcEndActionMode(val wireValue: String, val label: String) {
    AFTER_TRACK("after_track", "After Current Track"),
    AFTER_PLAYLIST("after_playlist", "After Playlist Ends");

    companion object {
        fun fromWire(value: String?): VlcEndActionMode? = when (value?.trim()?.lowercase()) {
            AFTER_TRACK.wireValue -> AFTER_TRACK
            AFTER_PLAYLIST.wireValue -> AFTER_PLAYLIST
            else -> null
        }
    }
}

@Immutable
data class VlcEndActionState(
    val armed: Boolean = false,
    val action: PowerAction? = null,
    val mode: VlcEndActionMode? = null,
    val countdownSecondsRemaining: Int? = null,
    val graceSeconds: Int = 30,
    val warning: String? = null
)

@Immutable
data class VlcMediaFolder(
    val name: String,
    val path: String
)

enum class VlcMediaKind(val wireValue: String) {
    DIRECTORY("dir"),
    VIDEO("video"),
    AUDIO("audio"),
    SUBTITLE("subtitle"),
    PLAYLIST("playlist"),
    OTHER("file");

    companion object {
        private val VIDEO_EXTS = setOf(
            "mp4", "mkv", "avi", "mov", "webm", "wmv", "m4v", "ts", "flv", "mpg", "mpeg", "3gp", "ogv"
        )
        private val AUDIO_EXTS = setOf(
            "mp3", "flac", "wav", "aac", "ogg", "m4a", "opus", "wma", "alac"
        )
        private val SUBTITLE_EXTS = setOf(
            "srt", "ass", "ssa", "sub", "vtt", "idx", "smi"
        )
        private val PLAYLIST_EXTS = setOf("m3u", "m3u8", "pls")

        fun resolve(isDirectory: Boolean, wireKind: String, extension: String): VlcMediaKind {
            if (isDirectory) return DIRECTORY
            return when (wireKind.trim().lowercase(Locale.US)) {
                "dir" -> DIRECTORY
                "video" -> VIDEO
                "audio" -> AUDIO
                "subtitle" -> SUBTITLE
                "playlist" -> PLAYLIST
                else -> when (extension.trimStart('.').lowercase(Locale.US)) {
                    in SUBTITLE_EXTS -> SUBTITLE
                    in AUDIO_EXTS -> AUDIO
                    in PLAYLIST_EXTS -> PLAYLIST
                    in VIDEO_EXTS -> VIDEO
                    else -> OTHER
                }
            }
        }
    }
}

@Immutable
data class VlcResumeState(
    val filename: String = "",
    val title: String = "",
    val timeSeconds: Long = 0L,
    val lengthSeconds: Long = 0L,
    val audioTrackId: Int? = null,
    val subtitleTrackId: Int? = null,
    val updatedAt: Double = 0.0
) {
    val formattedResumeTime: String
        get() = VlcStatus.formatTimestampHms(timeSeconds)
}

@Immutable
data class VlcNextEpisodeInfo(
    val name: String = "",
    val path: String = "",
    val episodeLabel: String = "",
    val afterName: String = "",
    val isFinished: Boolean = false
)

@Immutable
data class VlcMediaEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val extension: String = "",
    val mediaKind: String = "",
    val resumeTimeSeconds: Long = 0L,
    val lengthSeconds: Long = 0L
) {
    val resolvedMediaKind: VlcMediaKind
        get() = VlcMediaKind.resolve(isDirectory, mediaKind, extension)

    val formattedResumeTime: String
        get() = if (resumeTimeSeconds >= 10L) VlcStatus.formatTimestampHms(resumeTimeSeconds) else ""
}

@Immutable
data class VlcRecentMediaItem(
    val target: String,
    val name: String,
    val mediaType: String,
    val playedAtSeconds: Double = 0.0,
    val resumeTimeSeconds: Long = 0L,
    val lengthSeconds: Long = 0L
) {
    val formattedResumeTime: String
        get() = if (resumeTimeSeconds >= 10L) VlcStatus.formatTimestampHms(resumeTimeSeconds) else ""
}

@Immutable
data class VlcMediaBrowseResult(
    val currentFolder: String? = null,
    val rootFolder: String? = null,
    val parentFolder: String? = null,
    val folders: List<VlcMediaFolder> = emptyList(),
    val entries: List<VlcMediaEntry> = emptyList(),
    val recent: List<VlcRecentMediaItem> = emptyList(),
    val nextEpisode: VlcNextEpisodeInfo? = null,
    val vlcInstalled: Boolean = true
)

data class VlcLaunchResult(
    val launched: Boolean,
    val running: Boolean,
    val vlcInstalled: Boolean,
    val vlcPort: Int? = null,
    val error: String? = null
)

@Immutable
data class VlcStatus(
    val isConnected: Boolean = false,
    val latencyMs: Long? = null,
    val state: PlaybackState = PlaybackState.STOPPED,
    val title: String = "No media loaded",
    val artist: String = "",
    val album: String = "",
    val filename: String = "",
    val timeSeconds: Long = 0,
    val lengthSeconds: Long = 0,
    val positionPercent: Float = 0f,
    val volume: Int = 256, // VLC default 256 = 100%
    val volumePercent: Int = 100,
    val isFullscreen: Boolean = false,
    val playbackRate: Float = 1.0f,
    val audioTracks: List<VlcTrackInfo> = emptyList(),
    val subtitleTracks: List<VlcTrackInfo> = emptyList(),
    val currentAudioTrackId: Int = -1,
    val currentSubtitleTrackId: Int = -1,
    val subtitleScalePercent: Int = 100,
    val aspectRatio: String = "default",
    val cropRatio: String = "Default",
    val hasReportedAudioTrack: Boolean = false,
    val hasReportedSubtitleTrack: Boolean = false,
    val hasReportedSubtitleScale: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatEnabled: Boolean = false,
    val loopEnabled: Boolean = false,
    val artworkUrl: String = "",
    val endAction: VlcEndActionState = VlcEndActionState(),
    val vlcInstalled: Boolean = true,
    val vlcInstanceCount: Int = 0,
    val vlcInstanceWarning: String? = null,
    val vlcPort: Int? = null,
    val activeExternalSubtitle: String = "",
    val resumeState: VlcResumeState? = null,
    val nextEpisode: VlcNextEpisodeInfo? = null,
    val isSseTransportError: Boolean = false,
    val errorMessage: String? = null
) {
    val formattedTime: String
        get() = formatDuration(timeSeconds)

    val formattedLength: String
        get() = formatDuration(lengthSeconds)

    val repeatMode: VlcRepeatMode
        get() = when {
            repeatEnabled -> VlcRepeatMode.LOOP_ONE
            loopEnabled -> VlcRepeatMode.LOOP_QUEUE
            else -> VlcRepeatMode.OFF
        }

    val artworkMediaKey: String
        get() {
            if (!isConnected || state == PlaybackState.STOPPED) return ""
            if (title.isBlank() && filename.isBlank()) return ""
            return "$artworkUrl|$title|$artist|$album|$filename"
        }

    val hasActiveMedia: Boolean
        get() {
            if (!isConnected) return false
            if (state != PlaybackState.PLAYING && state != PlaybackState.PAUSED) return false
            val trimmedTitle = title.trim()
            val hasMeaningfulTitle = trimmedTitle.isNotEmpty() &&
                !trimmedTitle.equals("No media loaded", ignoreCase = true) &&
                !trimmedTitle.equals("No Media Playing", ignoreCase = true)
            return hasMeaningfulTitle || filename.isNotBlank() || lengthSeconds > 0L
        }

    val activeSubtitleTrack: VlcTrackInfo?
        get() = if (currentSubtitleTrackId == -1) {
            null
        } else {
            subtitleTracks.firstOrNull { it.id == currentSubtitleTrackId }
        }

    val activeSubtitleDisplayName: String
        get() = if (hasActiveMedia && currentSubtitleTrackId != -1) {
            activeExternalSubtitle.ifBlank { activeSubtitleTrack?.name.orEmpty() }
        } else {
            ""
        }

    val shouldHighlightNextEpisodeBanner: Boolean
        get() {
            val next = nextEpisode ?: return false
            if (resumeState != null) return false
            if (next.isFinished) return true
            if (!isConnected) return false
            if (lengthSeconds >= 30L) {
                val threshold = (lengthSeconds * 0.85f).toLong().coerceAtLeast(lengthSeconds - 120L)
                if (timeSeconds >= threshold) return true
            }
            return false
        }

    fun matchesActiveSubtitle(entryName: String): Boolean {
        if (!hasActiveMedia || currentSubtitleTrackId == -1) return false
        if (activeExternalSubtitle.isNotBlank() &&
            entryName.equals(activeExternalSubtitle, ignoreCase = true)
        ) {
            return true
        }
        return activeSubtitleTrack?.matchesSubtitleName(entryName) == true
    }

    companion object {
        private val DEFAULT_ASPECT_VALUES = setOf("", "default", "reset", "none", "0:0")

        fun normalizeAspectRatio(raw: String): String {
            val trimmed = raw.trim()
            return if (trimmed.lowercase(Locale.US) in DEFAULT_ASPECT_VALUES) "default" else trimmed
        }

        fun filenameFromPath(path: String?, fallback: String): String {
            return path?.substringAfterLast('/')?.substringAfterLast('\\')
                ?.takeIf { it.isNotBlank() } ?: fallback
        }

        fun percentToRawVolume(percent: Int): Int {
            return ((percent.coerceIn(0, 200) / 100.0) * 256.0).roundToInt().coerceIn(0, 512)
        }

        fun rawVolumeToPercent(rawVolume: Int): Int {
            return ((rawVolume.coerceAtLeast(0) / 256.0) * 100.0).roundToInt().coerceIn(0, 200)
        }

        fun formatDuration(seconds: Long): String {
            if (seconds <= 0) return "00:00"
            val hrs = seconds / 3600
            val mins = (seconds % 3600) / 60
            val secs = seconds % 60
            return if (hrs > 0) {
                String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
            } else {
                String.format(Locale.US, "%02d:%02d", mins, secs)
            }
        }

        fun formatTimestampHms(seconds: Long): String {
            val clamped = seconds.coerceAtLeast(0L)
            val hrs = clamped / 3600
            val mins = (clamped % 3600) / 60
            val secs = clamped % 60
            return String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
        }
    }
}
