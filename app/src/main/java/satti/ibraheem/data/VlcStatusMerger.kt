package satti.ibraheem.data

import satti.ibraheem.model.VlcStatus
import kotlin.math.abs

internal object VlcStatusMerger {

    fun merge(
        current: VlcStatus,
        incoming: VlcStatus,
        keepPendingVideoTools: Boolean,
        keepPendingPlaybackModes: Boolean = false,
        keepPendingVolume: Boolean = false
    ): VlcStatus {
        val hasMediaIdentity = current.title.isNotBlank() ||
            current.filename.isNotBlank() ||
            current.lengthSeconds > 0L
        val sameMedia = incoming.isConnected &&
            (current.isConnected || hasMediaIdentity) &&
            current.title == incoming.title &&
            current.filename == incoming.filename &&
            current.lengthSeconds == incoming.lengthSeconds

        val mergedAudioId = when {
            incoming.hasReportedAudioTrack -> incoming.currentAudioTrackId
            sameMedia && current.hasReportedAudioTrack -> current.currentAudioTrackId
            sameMedia && current.currentAudioTrackId != -1 &&
                incoming.audioTracks.any { it.id == current.currentAudioTrackId } -> current.currentAudioTrackId
            incoming.audioTracks.size == 1 -> incoming.audioTracks.first().id
            else -> incoming.currentAudioTrackId
        }
        val mergedAudioReported = incoming.hasReportedAudioTrack ||
            (sameMedia && current.hasReportedAudioTrack)

        val mergedSubtitleId = when {
            incoming.hasReportedSubtitleTrack -> incoming.currentSubtitleTrackId
            sameMedia && current.hasReportedSubtitleTrack &&
                (current.currentSubtitleTrackId == -1 ||
                    incoming.subtitleTracks.any { it.id == current.currentSubtitleTrackId }) -> current.currentSubtitleTrackId
            else -> incoming.currentSubtitleTrackId
        }
        val mergedSubtitleReported = incoming.hasReportedSubtitleTrack ||
            (sameMedia && current.hasReportedSubtitleTrack)

        val mergedScale = when {
            !incoming.isConnected -> 100
            incoming.hasReportedSubtitleScale -> incoming.subtitleScalePercent
            current.isConnected -> current.subtitleScalePercent
            else -> 100
        }
        val mergedScaleReported = incoming.isConnected &&
            (incoming.hasReportedSubtitleScale || (current.isConnected && current.hasReportedSubtitleScale))

        val mergedExternalSubtitle = when {
            !incoming.isConnected || !sameMedia || mergedSubtitleId == -1 -> ""
            incoming.activeExternalSubtitle.isNotBlank() -> incoming.activeExternalSubtitle
            current.activeExternalSubtitle.isNotBlank() &&
                (current.currentSubtitleTrackId == -1 || mergedSubtitleId == current.currentSubtitleTrackId) ->
                current.activeExternalSubtitle
            else -> ""
        }

        val applyPendingTools = keepPendingVideoTools && sameMedia
        val applyPendingModes = keepPendingPlaybackModes && incoming.isConnected
        val applyPendingVolume = keepPendingVolume && incoming.isConnected
        return incoming.copy(
            volume = if (applyPendingVolume) current.volume else incoming.volume,
            volumePercent = if (applyPendingVolume) current.volumePercent else incoming.volumePercent,
            currentAudioTrackId = mergedAudioId,
            currentSubtitleTrackId = mergedSubtitleId,
            subtitleScalePercent = mergedScale.coerceIn(10, 500),
            aspectRatio = if (applyPendingTools) current.aspectRatio else incoming.aspectRatio,
            cropRatio = if (applyPendingTools) current.cropRatio else incoming.cropRatio,
            shuffleEnabled = if (applyPendingModes) current.shuffleEnabled else incoming.shuffleEnabled,
            repeatEnabled = if (applyPendingModes) current.repeatEnabled else incoming.repeatEnabled,
            loopEnabled = if (applyPendingModes) current.loopEnabled else incoming.loopEnabled,
            hasReportedAudioTrack = mergedAudioReported,
            hasReportedSubtitleTrack = mergedSubtitleReported,
            hasReportedSubtitleScale = mergedScaleReported,
            activeExternalSubtitle = mergedExternalSubtitle,
            audioTracks = incoming.audioTracks.map { it.copy(isSelected = it.id == mergedAudioId) },
            subtitleTracks = incoming.subtitleTracks.map { track ->
                val isSelected = track.id == mergedSubtitleId
                val shouldUseExternalName = isSelected &&
                    mergedExternalSubtitle.isNotBlank() &&
                    track.isGenericLabel
                track.copy(
                    name = if (shouldUseExternalName) mergedExternalSubtitle else track.name,
                    isSelected = isSelected
                )
            }
        )
    }

    fun shouldSyncNotification(
        previous: VlcStatus?,
        next: VlcStatus,
        lastNotifiedSeekSeconds: Int,
        seekSeconds: Int
    ): Boolean {
        return previous == null ||
            previous.isConnected != next.isConnected ||
            previous.state != next.state ||
            previous.title != next.title ||
            previous.artist != next.artist ||
            previous.album != next.album ||
            previous.filename != next.filename ||
            previous.artworkUrl != next.artworkUrl ||
            previous.lengthSeconds != next.lengthSeconds ||
            previous.playbackRate != next.playbackRate ||
            lastNotifiedSeekSeconds != seekSeconds ||
            abs(next.timeSeconds - previous.timeSeconds) > 2L
    }
}
