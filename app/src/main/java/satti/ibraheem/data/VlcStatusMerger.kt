package satti.ibraheem.data

import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import kotlin.math.abs

internal object VlcStatusMerger {

    fun merge(
        current: VlcStatus,
        incoming: VlcStatus,
        keepPendingVideoTools: Boolean,
        keepPendingPlaybackModes: Boolean = false,
        keepPendingVolume: Boolean = false,
        keepPendingSubtitleScale: Boolean = false,
        keepPendingPlayState: Boolean = false,
        keepPendingSeek: Boolean = false,
        keepPendingFullscreen: Boolean = false,
        keepPendingRate: Boolean = false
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

        val applyPendingSubtitleScale = keepPendingSubtitleScale && incoming.isConnected
        val mergedScale = when {
            !incoming.isConnected -> 100
            applyPendingSubtitleScale -> current.subtitleScalePercent
            incoming.hasReportedSubtitleScale -> incoming.subtitleScalePercent
            current.isConnected -> current.subtitleScalePercent
            else -> 100
        }
        val mergedScaleReported = incoming.isConnected &&
            (applyPendingSubtitleScale || incoming.hasReportedSubtitleScale || (current.isConnected && current.hasReportedSubtitleScale))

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
        val applyPendingPlayState = keepPendingPlayState && sameMedia
        val applyPendingSeek = keepPendingSeek && sameMedia
        val applyPendingFullscreen = keepPendingFullscreen && incoming.isConnected
        val applyPendingRate = keepPendingRate && sameMedia
        val mergedResumeState = when {
            !incoming.isConnected -> null
            applyPendingSeek && current.resumeState == null -> null
            else -> incoming.resumeState
        }
        val sameOrContinuingTitle = incoming.isConnected &&
            current.nextEpisode != null &&
            incoming.state != satti.ibraheem.model.PlaybackState.STOPPED &&
            ((incoming.title.isNotBlank() && incoming.title == current.title) ||
                (incoming.filename.isNotBlank() && incoming.filename.equals(current.filename, ignoreCase = true)))
        val mergedNextEpisode = when {
            incoming.nextEpisode != null -> incoming.nextEpisode
            sameMedia || sameOrContinuingTitle -> current.nextEpisode
            else -> null
        }

        return incoming.copy(
            state = if (applyPendingPlayState) current.state else incoming.state,
            timeSeconds = if (applyPendingSeek) current.timeSeconds else incoming.timeSeconds,
            positionPercent = if (applyPendingSeek) current.positionPercent else incoming.positionPercent,
            volume = if (applyPendingVolume) current.volume else incoming.volume,
            volumePercent = if (applyPendingVolume) current.volumePercent else incoming.volumePercent,
            isFullscreen = if (applyPendingFullscreen) current.isFullscreen else incoming.isFullscreen,
            playbackRate = if (applyPendingRate) current.playbackRate else incoming.playbackRate,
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
            resumeState = mergedResumeState,
            nextEpisode = mergedNextEpisode,
            audioTracks = reconcileMergedAudioTracks(
                tracks = incoming.audioTracks,
                previousTracks = current.audioTracks,
                selectedId = mergedAudioId,
                preservePreviousWhenEmpty = sameMedia
            ),
            subtitleTracks = reconcileMergedSubtitleTracks(
                tracks = incoming.subtitleTracks,
                previousTracks = current.subtitleTracks,
                selectedId = mergedSubtitleId,
                externalSubtitle = mergedExternalSubtitle,
                preservePreviousWhenEmpty = sameMedia
            )
        )
    }

    private fun reconcileMergedAudioTracks(
        tracks: List<VlcTrackInfo>,
        previousTracks: List<VlcTrackInfo>,
        selectedId: Int,
        preservePreviousWhenEmpty: Boolean
    ): List<VlcTrackInfo> {
        if (tracks.isEmpty()) {
            return if (preservePreviousWhenEmpty) previousTracks.ifEmpty { tracks } else tracks
        }
        var allMatch = true
        for (i in tracks.indices) {
            val track = tracks[i]
            if (track.isSelected != (track.id == selectedId)) {
                allMatch = false
                break
            }
        }
        val resolved = if (allMatch) {
            tracks
        } else {
            tracks.map { track ->
                val shouldSelect = track.id == selectedId
                if (track.isSelected == shouldSelect) track else track.copy(isSelected = shouldSelect)
            }
        }
        return if (resolved == previousTracks) previousTracks else resolved
    }

    private fun reconcileMergedSubtitleTracks(
        tracks: List<VlcTrackInfo>,
        previousTracks: List<VlcTrackInfo>,
        selectedId: Int,
        externalSubtitle: String,
        preservePreviousWhenEmpty: Boolean
    ): List<VlcTrackInfo> {
        if (tracks.isEmpty()) {
            return if (preservePreviousWhenEmpty) previousTracks.ifEmpty { tracks } else tracks
        }
        var allMatch = true
        for (i in tracks.indices) {
            val track = tracks[i]
            val isSelected = track.id == selectedId
            val desiredName = if (isSelected && externalSubtitle.isNotBlank() && track.isGenericLabel) {
                externalSubtitle
            } else {
                track.name
            }
            if (track.isSelected != isSelected || track.name != desiredName) {
                allMatch = false
                break
            }
        }
        val resolved = if (allMatch) {
            tracks
        } else {
            tracks.map { track ->
                val isSelected = track.id == selectedId
                val desiredName = if (isSelected && externalSubtitle.isNotBlank() && track.isGenericLabel) {
                    externalSubtitle
                } else {
                    track.name
                }
                if (track.isSelected == isSelected && track.name == desiredName) {
                    track
                } else {
                    track.copy(name = desiredName, isSelected = isSelected)
                }
            }
        }
        return if (resolved == previousTracks) previousTracks else resolved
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
