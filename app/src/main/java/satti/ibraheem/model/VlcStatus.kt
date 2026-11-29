package satti.ibraheem.model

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

data class VlcTrackInfo(
    val id: Int,
    val name: String,
    val isSelected: Boolean = false,
    val language: String = "",
    val codec: String = ""
)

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

data class VlcEndActionState(
    val armed: Boolean = false,
    val action: PowerAction? = null,
    val mode: VlcEndActionMode? = null,
    val countdownSecondsRemaining: Int? = null,
    val graceSeconds: Int = 30,
    val warning: String? = null
)

data class VlcMediaFolder(
    val name: String,
    val path: String
)

data class VlcMediaEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val extension: String = ""
)

data class VlcRecentMediaItem(
    val target: String,
    val name: String,
    val mediaType: String,
    val playedAtSeconds: Double = 0.0
)

data class VlcMediaBrowseResult(
    val currentFolder: String? = null,
    val rootFolder: String? = null,
    val parentFolder: String? = null,
    val folders: List<VlcMediaFolder> = emptyList(),
    val entries: List<VlcMediaEntry> = emptyList(),
    val recent: List<VlcRecentMediaItem> = emptyList(),
    val vlcInstalled: Boolean = true
)

data class VlcLaunchResult(
    val launched: Boolean,
    val running: Boolean,
    val vlcInstalled: Boolean,
    val vlcPort: Int? = null,
    val error: String? = null
)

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

    companion object {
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
                String.format(java.util.Locale.US, "%d:%02d:%02d", hrs, mins, secs)
            } else {
                String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
            }
        }
    }
}
