package satti.ibraheem.data

import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaFolder
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo

/**
 * Simulated VLC demo payloads used when Demo / Simulated Mode is active.
 */
internal object VlcSimulationDefaults {

    fun defaultStatus(): VlcStatus = VlcStatus(
        isConnected = true,
        latencyMs = 10L,
        state = PlaybackState.PLAYING,
        title = "Interstellar - Stay (Hans Zimmer)",
        artist = "Hans Zimmer",
        album = "Interstellar Soundtrack",
        filename = "Interstellar.2014.1080p.mkv",
        timeSeconds = 142,
        lengthSeconds = 412,
        positionPercent = 142f / 412f,
        volumePercent = 90,
        playbackRate = 1.0f,
        audioTracks = listOf(
            VlcTrackInfo(id = 1, name = "English - Surround 5.1", isSelected = true, language = "English", codec = "ac3"),
            VlcTrackInfo(id = 2, name = "French - Stereo", isSelected = false, language = "French", codec = "aac")
        ),
        subtitleTracks = listOf(
            VlcTrackInfo(id = 3, name = "English (SDH)", isSelected = true, language = "English", codec = "subt"),
            VlcTrackInfo(id = 4, name = "Arabic", isSelected = false, language = "Arabic", codec = "subt")
        ),
        currentAudioTrackId = 1,
        currentSubtitleTrackId = 3,
        subtitleScalePercent = 100,
        hasReportedAudioTrack = true,
        hasReportedSubtitleTrack = true,
        hasReportedSubtitleScale = true
    )

    fun nextTrackStatus(current: VlcStatus): VlcStatus = current.copy(
        title = "Blade Runner 2049 - Tears in the Rain",
        artist = "Vangelis / Zimmer",
        timeSeconds = 0,
        lengthSeconds = 320,
        positionPercent = 0f,
        state = PlaybackState.PLAYING
    )

    fun previousTrackStatus(current: VlcStatus): VlcStatus = current.copy(
        title = "Daft Punk - Tron: Solar Sailer",
        artist = "Daft Punk",
        timeSeconds = 0,
        lengthSeconds = 162,
        positionPercent = 0f,
        state = PlaybackState.PLAYING
    )

    fun playlist(): List<VlcPlaylistItem> = listOf(
        VlcPlaylistItem("1", "Hans Zimmer - Stay (Interstellar)", 412, isCurrent = true),
        VlcPlaylistItem("2", "Blade Runner 2049 - Tears in the Rain", 320, isCurrent = false),
        VlcPlaylistItem("3", "Inception - Time", 275, isCurrent = false)
    )

    fun browseResult(folder: String?): VlcMediaBrowseResult {
        val demoFolders = listOf(
            VlcMediaFolder("Movies", "/Simulated/Movies"),
            VlcMediaFolder("Music", "/Simulated/Music")
        )
        val demoEntries = when (folder) {
            "/Simulated/Movies" -> listOf(
                VlcMediaEntry("Interstellar (2014).mkv", "/Simulated/Movies/Interstellar (2014).mkv", false, 4_200_000_000L, "mkv"),
                VlcMediaEntry("Blade Runner 2049.mp4", "/Simulated/Movies/Blade Runner 2049.mp4", false, 2_800_000_000L, "mp4")
            )
            "/Simulated/Music" -> listOf(
                VlcMediaEntry("Hans Zimmer - Time.flac", "/Simulated/Music/Hans Zimmer - Time.flac", false, 42_000_000L, "flac")
            )
            else -> emptyList()
        }
        return VlcMediaBrowseResult(
            currentFolder = folder,
            rootFolder = folder,
            parentFolder = null,
            folders = demoFolders,
            entries = demoEntries,
            recent = listOf(
                VlcRecentMediaItem("/Simulated/Movies/Interstellar (2014).mkv", "Interstellar (2014).mkv", "file"),
                VlcRecentMediaItem("https://streams.videolan.org/streams/mp4/Mr_MrsSmith-h264_aac.mp4", "Sample Video Stream", "stream")
            ),
            vlcInstalled = true
        )
    }

    fun endActionWarning(status: VlcStatus, mode: VlcEndActionMode): String? = when {
        mode == VlcEndActionMode.AFTER_TRACK && status.repeatEnabled ->
            "Repeat One is enabled in VLC — the current track will loop instead of finishing."
        mode == VlcEndActionMode.AFTER_PLAYLIST && (status.repeatEnabled || status.loopEnabled) ->
            "Repeat or Loop is enabled in VLC — playback will repeat instead of stopping."
        else -> null
    }
}
