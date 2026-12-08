package satti.ibraheem.data

import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo

internal object VlcSimulationPresets {

    val AUDIO_EXTENSIONS = listOf(".flac", ".mp3", ".wav", ".aac", ".ogg", ".m4a", ".opus")

    fun isAudioUri(uri: String, label: String = ""): Boolean {
        val lowerUri = uri.lowercase()
        val lowerLabel = label.lowercase()
        return AUDIO_EXTENSIONS.any { lowerUri.endsWith(it) || lowerLabel.endsWith(it) }
    }

    fun buildStatusForPlaylistItem(item: VlcPlaylistItem, curr: VlcStatus): VlcStatus {
        return when (item.id) {
            "1" -> DemoSimulationDefaults.videoDemoStatus(
                preserveVolumePercent = curr.volumePercent,
                preserveRate = curr.playbackRate,
                preserveShuffle = curr.shuffleEnabled,
                preserveRepeat = curr.repeatEnabled,
                preserveLoop = curr.loopEnabled
            ).copy(timeSeconds = 0, positionPercent = 0f, endAction = curr.endAction)
            "2" -> DemoSimulationDefaults.audioDemoStatus(
                preserveVolumePercent = curr.volumePercent,
                preserveRate = curr.playbackRate,
                preserveShuffle = curr.shuffleEnabled,
                preserveRepeat = curr.repeatEnabled,
                preserveLoop = curr.loopEnabled
            ).copy(timeSeconds = 0, positionPercent = 0f, endAction = curr.endAction)
            "3" -> DemoSimulationDefaults.secondaryVideoDemoStatus(
                preserveVolumePercent = curr.volumePercent,
                preserveRate = curr.playbackRate,
                preserveShuffle = curr.shuffleEnabled,
                preserveRepeat = curr.repeatEnabled,
                preserveLoop = curr.loopEnabled
            ).copy(endAction = curr.endAction)
            else -> buildStatusForUri(
                label = item.name,
                uri = item.uri.ifBlank { item.name },
                durationSeconds = item.durationSeconds.coerceAtLeast(180L),
                curr = curr
            )
        }
    }

    fun buildStatusForUri(
        label: String,
        uri: String,
        durationSeconds: Long,
        curr: VlcStatus
    ): VlcStatus {
        val isAudio = isAudioUri(uri, label)
        val subtitles = if (isAudio) {
            emptyList()
        } else {
            listOf(
                VlcTrackInfo(id = 3, name = "English (CC)", isSelected = true, language = "English", codec = "subt")
            )
        }
        return curr.copy(
            isConnected = true,
            latencyMs = 10L,
            state = PlaybackState.PLAYING,
            title = label,
            artist = if (isAudio) "Demo Artist" else "Demo Workstation",
            album = if (isAudio) "Demo Audio Collection" else "",
            filename = uri,
            timeSeconds = 0,
            lengthSeconds = durationSeconds,
            positionPercent = 0f,
            audioTracks = listOf(
                VlcTrackInfo(
                    id = 1,
                    name = if (isAudio) "Lossless Stereo" else "English - 5.1",
                    isSelected = true,
                    language = "English",
                    codec = if (isAudio) "flac" else "aac"
                )
            ),
            subtitleTracks = subtitles,
            currentAudioTrackId = 1,
            currentSubtitleTrackId = if (isAudio) -1 else 3,
            hasReportedAudioTrack = true,
            hasReportedSubtitleTrack = !isAudio,
            activeExternalSubtitle = "",
            vlcInstalled = true
        )
    }
}
