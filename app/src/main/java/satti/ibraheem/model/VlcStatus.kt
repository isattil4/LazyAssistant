package satti.ibraheem.model

enum class PlaybackState {
    PLAYING,
    PAUSED,
    STOPPED,
    UNKNOWN
}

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
    val errorMessage: String? = null
) {
    val formattedTime: String
        get() = formatDuration(timeSeconds)

    val formattedLength: String
        get() = formatDuration(lengthSeconds)

    companion object {
        fun formatDuration(seconds: Long): String {
            if (seconds <= 0) return "00:00"
            val hrs = seconds / 3600
            val mins = (seconds % 3600) / 60
            val secs = seconds % 60
            return if (hrs > 0) {
                String.format("%d:%02d:%02d", hrs, mins, secs)
            } else {
                String.format("%02d:%02d", mins, secs)
            }
        }
    }
}
