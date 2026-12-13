package satti.ibraheem.data

import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.DisplayMonitor
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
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
 * Sample presets and simulated device/workstation identities for Interactive Demo Mode.
 * None of these records are persisted to the user's Room profile database.
 */
internal object DemoSimulationDefaults {

    const val DEMO_ADMIN_PIN = "4242"
    const val DEMO_ADMIN_ALT_PIN = "1234"
    const val DEMO_GUEST_PIN = "0000"

    val demoProfile = PcProfile(
        id = -1L,
        name = "Demo Workstation",
        host = "192.168.1.42",
        agentPort = 5000,
        vlcPort = 8080,
        vlcPassword = "",
        macAddress = "00:11:22:33:44:55",
        isWolEnabled = true,
        osType = OsType.WINDOWS,
        isDefault = false,
        isReachable = true,
        latencyMs = 8L,
        authToken = "demo_showcase_token_9f2a",
        useHttps = true,
        role = "admin",
        subnetPrefixLength = 24
    )

    fun defaultDisplayBrightnessState(): DisplayBrightnessState = DisplayBrightnessState(
        isSupported = true,
        currentBrightness = 80,
        selectedMonitorId = null,
        monitors = listOf(
            DisplayMonitor("0", "LG UltraWide 34\"", 80),
            DisplayMonitor("1", "Dell 27\" 4K", 65)
        )
    )

    fun unsupportedDisplayBrightnessState(): DisplayBrightnessState = DisplayBrightnessState(
        isSupported = false,
        currentBrightness = 80,
        selectedMonitorId = null,
        monitors = emptyList(),
        unsupportedReason = "Simulated hardware DDC/CI unavailable on this external display"
    )

    fun defaultConnectedClients(
        deviceId: String,
        deviceName: String,
        currentRole: String
    ): List<ConnectedClient> {
        val resolvedId = deviceId.ifBlank { "demo-android-device" }
        val resolvedName = deviceName.ifBlank { "This Phone" }
        val now = System.currentTimeMillis()
        return listOf(
            ConnectedClient(
                deviceId = resolvedId,
                name = resolvedName,
                role = currentRole.ifBlank { "admin" },
                lastSeen = now,
                ip = "192.168.1.105",
                isActive = true
            ),
            ConnectedClient(
                deviceId = "demo-ipad-living-room",
                name = "Living Room Tablet",
                role = "guest",
                lastSeen = now - 15_000L,
                ip = "192.168.1.118",
                isActive = true
            ),
            ConnectedClient(
                deviceId = "demo-desk-browser",
                name = "Browser Dashboard",
                role = "admin",
                lastSeen = now - 90_000L,
                ip = "192.168.1.42",
                isActive = false
            )
        )
    }

    fun videoDemoStatus(
        preserveVolumePercent: Int = 90,
        preserveRate: Float = 1.0f,
        preserveShuffle: Boolean = false,
        preserveRepeat: Boolean = false,
        preserveLoop: Boolean = false
    ): VlcStatus = VlcStatus(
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
        volume = VlcStatus.percentToRawVolume(preserveVolumePercent),
        volumePercent = preserveVolumePercent,
        playbackRate = preserveRate,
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
        hasReportedSubtitleScale = true,
        shuffleEnabled = preserveShuffle,
        repeatEnabled = preserveRepeat,
        loopEnabled = preserveLoop,
        artworkUrl = "demo://interstellar",
        vlcInstalled = true
    )

    fun audioDemoStatus(
        preserveVolumePercent: Int = 85,
        preserveRate: Float = 1.0f,
        preserveShuffle: Boolean = false,
        preserveRepeat: Boolean = false,
        preserveLoop: Boolean = false
    ): VlcStatus = VlcStatus(
        isConnected = true,
        latencyMs = 9L,
        state = PlaybackState.PLAYING,
        title = "Time - Inception OST",
        artist = "Hans Zimmer",
        album = "Inception (Soundtrack)",
        filename = "Hans Zimmer - Time.flac",
        timeSeconds = 64,
        lengthSeconds = 275,
        positionPercent = 64f / 275f,
        volume = VlcStatus.percentToRawVolume(preserveVolumePercent),
        volumePercent = preserveVolumePercent,
        playbackRate = preserveRate,
        audioTracks = listOf(
            VlcTrackInfo(id = 1, name = "FLAC Lossless Stereo", isSelected = true, language = "Instrumental", codec = "flac")
        ),
        subtitleTracks = emptyList(),
        currentAudioTrackId = 1,
        currentSubtitleTrackId = -1,
        subtitleScalePercent = 100,
        hasReportedAudioTrack = true,
        hasReportedSubtitleTrack = false,
        hasReportedSubtitleScale = false,
        shuffleEnabled = preserveShuffle,
        repeatEnabled = preserveRepeat,
        loopEnabled = preserveLoop,
        artworkUrl = "demo://inception",
        vlcInstalled = true
    )

    fun secondaryVideoDemoStatus(
        preserveVolumePercent: Int = 90,
        preserveRate: Float = 1.0f,
        preserveShuffle: Boolean = false,
        preserveRepeat: Boolean = false,
        preserveLoop: Boolean = false
    ): VlcStatus = VlcStatus(
        isConnected = true,
        latencyMs = 11L,
        state = PlaybackState.PLAYING,
        title = "Blade Runner 2049 - Tears in the Rain",
        artist = "Hans Zimmer & Benjamin Wallfisch",
        album = "Blade Runner 2049",
        filename = "Blade.Runner.2049.mp4",
        timeSeconds = 0,
        lengthSeconds = 320,
        positionPercent = 0f,
        volume = VlcStatus.percentToRawVolume(preserveVolumePercent),
        volumePercent = preserveVolumePercent,
        playbackRate = preserveRate,
        audioTracks = listOf(
            VlcTrackInfo(id = 1, name = "English - DTS-HD", isSelected = true, language = "English", codec = "dts"),
            VlcTrackInfo(id = 2, name = "Commentary", isSelected = false, language = "English", codec = "aac")
        ),
        subtitleTracks = listOf(
            VlcTrackInfo(id = 3, name = "English", isSelected = true, language = "English", codec = "subt")
        ),
        currentAudioTrackId = 1,
        currentSubtitleTrackId = 3,
        subtitleScalePercent = 100,
        hasReportedAudioTrack = true,
        hasReportedSubtitleTrack = true,
        hasReportedSubtitleScale = true,
        shuffleEnabled = preserveShuffle,
        repeatEnabled = preserveRepeat,
        loopEnabled = preserveLoop,
        artworkUrl = "demo://blade_runner",
        vlcInstalled = true
    )

    fun offlineDemoStatus(): VlcStatus = VlcStatus(
        isConnected = false,
        latencyMs = null,
        state = PlaybackState.STOPPED,
        title = "No media loaded",
        artist = "",
        album = "",
        filename = "",
        timeSeconds = 0,
        lengthSeconds = 0,
        positionPercent = 0f,
        vlcInstalled = true
    )

    fun defaultPlaylist(): List<VlcPlaylistItem> = listOf(
        VlcPlaylistItem(
            id = "1",
            name = "Interstellar - Stay (Hans Zimmer)",
            durationSeconds = 412,
            isCurrent = true,
            uri = "/Simulated/Movies/Interstellar.2014.1080p.mkv"
        ),
        VlcPlaylistItem(
            id = "2",
            name = "Time - Inception OST (FLAC)",
            durationSeconds = 275,
            isCurrent = false,
            uri = "/Simulated/Music/Hans Zimmer - Time.flac"
        ),
        VlcPlaylistItem(
            id = "3",
            name = "Blade Runner 2049 - Tears in the Rain",
            durationSeconds = 320,
            isCurrent = false,
            uri = "/Simulated/Movies/Blade.Runner.2049.mp4"
        )
    )

    fun defaultRecentItems(): List<VlcRecentMediaItem> = listOf(
        VlcRecentMediaItem(
            target = "/Simulated/Movies/Interstellar.2014.1080p.mkv",
            name = "Interstellar.2014.1080p.mkv",
            mediaType = "file"
        ),
        VlcRecentMediaItem(
            target = "https://streams.videolan.org/streams/mp4/Mr_MrsSmith-h264_aac.mp4",
            name = "Sample Video Stream",
            mediaType = "stream"
        )
    )

    fun browseResult(
        folder: String?,
        recentItems: List<VlcRecentMediaItem> = defaultRecentItems()
    ): VlcMediaBrowseResult {
        val demoFolders = listOf(
            VlcMediaFolder("Movies", "/Simulated/Movies"),
            VlcMediaFolder("Music", "/Simulated/Music"),
            VlcMediaFolder("Series", "/Simulated/Series")
        )
        val (parentFolder, demoEntries) = when (folder) {
            "/Simulated/Movies" -> null to listOf(
                VlcMediaEntry("Sci-Fi Collection", "/Simulated/Movies/Sci-Fi", isDirectory = true, mediaKind = "dir"),
                VlcMediaEntry("Interstellar.2014.1080p.mkv", "/Simulated/Movies/Interstellar.2014.1080p.mkv", isDirectory = false, sizeBytes = 4_200_000_000L, extension = "mkv", mediaKind = "video"),
                VlcMediaEntry("Interstellar.2014.1080p.en.srt", "/Simulated/Movies/Interstellar.2014.1080p.en.srt", isDirectory = false, sizeBytes = 94_200L, extension = "srt", mediaKind = "subtitle"),
                VlcMediaEntry("Blade.Runner.2049.mp4", "/Simulated/Movies/Blade.Runner.2049.mp4", isDirectory = false, sizeBytes = 2_800_000_000L, extension = "mp4", mediaKind = "video"),
                VlcMediaEntry("Blade.Runner.2049.ar.ass", "/Simulated/Movies/Blade.Runner.2049.ar.ass", isDirectory = false, sizeBytes = 128_000L, extension = "ass", mediaKind = "subtitle")
            )
            "/Simulated/Movies/Sci-Fi" -> "/Simulated/Movies" to listOf(
                VlcMediaEntry("Arrival (2016).mkv", "/Simulated/Movies/Sci-Fi/Arrival (2016).mkv", isDirectory = false, sizeBytes = 3_100_000_000L, extension = "mkv", mediaKind = "video"),
                VlcMediaEntry("Arrival (2016).en.vtt", "/Simulated/Movies/Sci-Fi/Arrival (2016).en.vtt", isDirectory = false, sizeBytes = 76_400L, extension = "vtt", mediaKind = "subtitle")
            )
            "/Simulated/Music" -> null to listOf(
                VlcMediaEntry("Hans Zimmer - Time.flac", "/Simulated/Music/Hans Zimmer - Time.flac", isDirectory = false, sizeBytes = 42_000_000L, extension = "flac", mediaKind = "audio"),
                VlcMediaEntry("Daft Punk - Solar Sailer.mp3", "/Simulated/Music/Daft Punk - Solar Sailer.mp3", isDirectory = false, sizeBytes = 9_400_000L, extension = "mp3", mediaKind = "audio")
            )
            "/Simulated/Series" -> null to listOf(
                VlcMediaEntry("Planet Earth II - S01E01.mp4", "/Simulated/Series/Planet Earth II - S01E01.mp4", isDirectory = false, sizeBytes = 1_450_000_000L, extension = "mp4", mediaKind = "video"),
                VlcMediaEntry("Planet Earth II - S01E02.mp4", "/Simulated/Series/Planet Earth II - S01E02.mp4", isDirectory = false, sizeBytes = 1_420_000_000L, extension = "mp4", mediaKind = "video"),
                VlcMediaEntry("Planet Earth II - S01E10.mp4", "/Simulated/Series/Planet Earth II - S01E10.mp4", isDirectory = false, sizeBytes = 1_510_000_000L, extension = "mp4", mediaKind = "video"),
                VlcMediaEntry("Planet Earth II - S01E01.srt", "/Simulated/Series/Planet Earth II - S01E01.srt", isDirectory = false, sizeBytes = 64_500L, extension = "srt", mediaKind = "subtitle")
            )
            else -> null to emptyList()
        }
        val sortedEntries = demoEntries.sortedWith { a, b ->
            when {
                a.isDirectory != b.isDirectory -> if (a.isDirectory) -1 else 1
                else -> VlcEpisodeUtils.compareNatural(a.name, b.name)
            }
        }
        val folderNextEpisode = if (folder == "/Simulated/Series") {
            VlcEpisodeUtils.findNextEpisodeInFolder("Planet Earth II - S01E01.mp4", sortedEntries)
        } else {
            null
        }
        return VlcMediaBrowseResult(
            currentFolder = folder,
            rootFolder = if (folder != null) "/Simulated" else null,
            parentFolder = parentFolder,
            folders = demoFolders,
            entries = sortedEntries,
            recent = recentItems.take(4),
            nextEpisode = folderNextEpisode,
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
