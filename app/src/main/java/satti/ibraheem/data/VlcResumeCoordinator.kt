package satti.ibraheem.data

import satti.ibraheem.model.VlcStatus

internal class VlcResumeCoordinator(
    private val host: VlcSessionHost,
    private val simulationController: VlcSimulationController
) {
    @Volatile
    private var dismissedResumeKey: String? = null

    private fun resumeKeyFor(status: VlcStatus): String? {
        val rs = status.resumeState ?: return null
        val name = (rs.filename.ifBlank { status.filename.ifBlank { status.title } }).trim().lowercase()
        val len = if (rs.lengthSeconds > 0L) rs.lengthSeconds else status.lengthSeconds
        return if (name.isBlank()) null else "$name::$len::${rs.timeSeconds}"
    }

    fun shouldSuppressResume(status: VlcStatus): Boolean {
        val key = resumeKeyFor(status) ?: return false
        return key == dismissedResumeKey
    }

    fun resetDismissedResume() {
        dismissedResumeKey = null
    }

    fun syncDismissedResumeForTransition(previous: VlcStatus, next: VlcStatus) {
        if (!next.hasActiveMedia) {
            dismissedResumeKey = null
            return
        }
        val prevTitle = previous.title.trim()
        val prevFile = previous.filename.trim()
        val nextTitle = next.title.trim()
        val nextFile = next.filename.trim()
        val hadActive = previous.hasActiveMedia
        val mediaChanged = hadActive &&
            (prevFile.isNotEmpty() || prevTitle.isNotEmpty()) &&
            !prevFile.equals(nextFile, ignoreCase = true) &&
            !prevTitle.equals(nextTitle, ignoreCase = true)
        val restartedFromStart = hadActive &&
            previous.timeSeconds >= 15L &&
            next.timeSeconds <= 5L
        if (mediaChanged || restartedFromStart) {
            dismissedResumeKey = null
        }
    }

    fun resumeSavedPlayback(onResult: ((Boolean, String) -> Unit)? = null) {
        if (host.isSimulatedMode) {
            simulationController.resumeSavedPlayback(onResult)
            return
        }
        val snapshot = host.currentStatus
        val rs = snapshot.resumeState
        if (rs == null || rs.timeSeconds <= 0L) {
            onResult?.invoke(false, "No saved playback position to resume.")
            return
        }
        dismissedResumeKey = resumeKeyFor(snapshot)
        host.markSeekCooldown()
        val total = snapshot.lengthSeconds.coerceAtLeast(rs.lengthSeconds)
        val newAudio = rs.audioTrackId ?: snapshot.currentAudioTrackId
        val newSub = rs.subtitleTrackId ?: snapshot.currentSubtitleTrackId
        host.mutateStatus { curr ->
            curr.copy(
                timeSeconds = rs.timeSeconds,
                positionPercent = if (total > 0L) rs.timeSeconds.toFloat() / total else curr.positionPercent,
                currentAudioTrackId = newAudio,
                currentSubtitleTrackId = newSub,
                hasReportedAudioTrack = curr.hasReportedAudioTrack || rs.audioTrackId != null,
                hasReportedSubtitleTrack = curr.hasReportedSubtitleTrack || rs.subtitleTrackId != null,
                audioTracks = curr.audioTracks.map { it.copy(isSelected = it.id == newAudio) },
                subtitleTracks = curr.subtitleTracks.map { it.copy(isSelected = it.id == newSub) },
                resumeState = null
            )
        }

        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            val res = host.mediaRepo.resumeVlcPlayback(
                profile = profile,
                timeSeconds = rs.timeSeconds,
                audioTrackId = rs.audioTrackId,
                subtitleTrackId = rs.subtitleTrackId,
                deviceId = devId,
                deviceName = devName
            )
            res.onSuccess { returnedStatus ->
                if (returnedStatus.isConnected &&
                    returnedStatus.errorMessage.isNullOrBlank() &&
                    (returnedStatus.hasActiveMedia || returnedStatus.timeSeconds > 0L)
                ) {
                    host.updateStatus(returnedStatus.copy(latencyMs = host.currentStatus.latencyMs, resumeState = null))
                }
                onResult?.invoke(true, "Resumed from ${rs.formattedResumeTime}")
            }.onFailure { err ->
                val seekRes = host.mediaRepo.sendCommand(
                    profile = profile,
                    command = "seek",
                    params = mapOf("val" to rs.timeSeconds.toString()),
                    deviceId = devId,
                    deviceName = devName
                )
                if (seekRes.isSuccess) {
                    rs.audioTrackId?.let { aId ->
                        host.mediaRepo.sendCommand(profile, "audio_track", mapOf("val" to aId.toString()), devId, devName)
                    }
                    rs.subtitleTrackId?.let { sId ->
                        host.mediaRepo.sendCommand(profile, "subtitle_track", mapOf("val" to sId.toString()), devId, devName)
                    }
                    onResult?.invoke(true, "Resumed from ${rs.formattedResumeTime}")
                } else {
                    val detail = err.message ?: "Failed to resume playback"
                    host.emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
            }
        }
    }

    fun dismissResumePrompt() {
        if (host.isSimulatedMode) {
            simulationController.dismissResumePrompt()
            return
        }
        val snapshot = host.currentStatus
        dismissedResumeKey = resumeKeyFor(snapshot)
        host.mutateStatus { it.copy(resumeState = null) }
        host.withDefaultProfile(false, null) { profile, devId, devName ->
            host.mediaRepo.dismissVlcResume(profile, devId, devName)
        }
    }
}
