package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.util.AppToast

internal class VlcMediaSessionActions(
    private val appContext: Context,
    private val host: VlcSessionHost,
    private val simulationController: VlcSimulationController,
    private val nextEpisodeResolver: VlcNextEpisodeResolver,
    private val resumeCoordinator: VlcResumeCoordinator
) {
    private fun applyBrowseResult(result: VlcMediaBrowseResult) {
        val trimmedResult = result.copy(recent = result.recent.take(4))
        host.mediaBrowseResult.value = trimmedResult
        nextEpisodeResolver.syncNextEpisodeFromBrowse(trimmedResult)
    }

    private fun notifyResult(
        onResult: ((Boolean, String) -> Unit)?,
        success: Boolean,
        message: String
    ) {
        if (onResult != null) {
            onResult.invoke(success, message)
        } else if (!success) {
            host.emitCommandError(message)
        }
    }

    fun launchVlc(onResult: ((Boolean, String) -> Unit)? = null) {
        if (host.isSimulatedMode) {
            simulationController.launchVlc(onResult)
            return
        }
        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            host.isLaunchingVlc.value = true
            try {
                host.mediaRepo.launchVlc(profile, devId, devName)
                    .onSuccess { res ->
                        if (res.launched) {
                            val updated = host.mediaRepo.getStatus(profile, devId, devName)
                            host.updateStatus(updated)
                            onResult?.invoke(
                                true,
                                if (updated.isConnected || res.running) {
                                    "VLC launched on ${profile.name}"
                                } else {
                                    "VLC launched — tap Refresh in a moment if it's still starting"
                                }
                            )
                        } else {
                            val errMsg = res.error ?: "VLC is not installed on ${profile.name}"
                            host.mutateStatus { it.copy(vlcInstalled = res.vlcInstalled) }
                            onResult?.invoke(false, errMsg)
                        }
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to launch VLC"
                        host.emitCommandError(detail)
                        onResult?.invoke(false, detail)
                    }
            } finally {
                host.isLaunchingVlc.value = false
            }
        }
    }

    fun browseMedia(folder: String? = null) {
        if (host.isSimulatedMode) {
            simulationController.browseMedia(folder)
            return
        }

        host.withDefaultProfile(false, null) { profile, devId, devName ->
            host.isBrowsingMedia.value = true
            try {
                host.mediaRepo.browseMedia(profile, folder, devId, devName)
                    .onSuccess(::applyBrowseResult)
                    .onFailure { err ->
                        host.emitCommandError(err.message ?: "Failed to browse PC media folders")
                    }
            } finally {
                host.isBrowsingMedia.value = false
            }
        }
    }

    fun removeRecentMedia(target: String, mediaType: String) {
        if (host.isSimulatedMode) {
            simulationController.removeRecentMedia(target, mediaType)
            return
        }
        host.mediaBrowseResult.update { current ->
            current.copy(
                recent = current.recent.filterNot {
                    it.target == target && it.mediaType.equals(mediaType, ignoreCase = true)
                }.take(4)
            )
        }
        syncRecentRemoval(
            target = target,
            mediaType = mediaType,
            clearAll = false,
            failureMessage = "Failed to remove recent item"
        )
    }

    fun clearRecentMedia() {
        if (host.isSimulatedMode) {
            simulationController.clearRecentMedia()
            return
        }
        host.mediaBrowseResult.update { it.copy(recent = emptyList()) }
        syncRecentRemoval(clearAll = true, failureMessage = "Failed to clear recent items")
    }

    fun openMedia(
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        if (!enqueue) {
            resumeCoordinator.resetDismissedResume()
            nextEpisodeResolver.resetNextEpisodeFallback()
            host.clearRateCooldown()
        }
        if (host.isSimulatedMode) {
            simulationController.openMedia(path, url, enqueue, onResult)
            return
        }

        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            host.mediaRepo.openMedia(profile, path, url, enqueue, devId, devName)
                .onSuccess { returnedStatus ->
                    if (returnedStatus.errorMessage.isNullOrBlank()) {
                        host.updateStatus(returnedStatus.copy(latencyMs = host.currentStatus.latencyMs))
                    }
                    if (enqueue) {
                        host.fetchPlaylist()
                    }
                    host.mediaRepo.browseMedia(profile, host.mediaBrowseResult.value.currentFolder, devId, devName)
                        .onSuccess(::applyBrowseResult)
                    val label = returnedStatus.title.takeIf { it.isNotBlank() && it != "No media loaded" }
                        ?: VlcStatus.filenameFromPath(path, fallback = url ?: "Media")
                    onResult?.invoke(true, if (enqueue) "Added to playlist: $label" else "Playing on PC: $label")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to open media in VLC"
                    host.emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun loadSubtitle(
        path: String,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        if (!host.currentStatus.hasActiveMedia) {
            notifyResult(onResult, false, "There is no media playing in VLC.")
            return
        }
        if (host.isSimulatedMode) {
            simulationController.loadSubtitle(path, onResult)
            return
        }

        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            val label = VlcStatus.filenameFromPath(path, fallback = "Subtitle")
            host.mediaRepo.loadSubtitle(profile, path, devId, devName)
                .onSuccess { returnedStatus ->
                    val statusErr = returnedStatus.errorMessage?.takeIf { it.isNotBlank() }
                    if (statusErr != null) {
                        notifyResult(onResult, false, statusErr)
                        return@onSuccess
                    }
                    host.updateStatus(
                        returnedStatus.copy(
                            latencyMs = host.currentStatus.latencyMs,
                            activeExternalSubtitle = returnedStatus.activeExternalSubtitle.ifBlank { label }
                        )
                    )
                    onResult?.invoke(true, "Loaded subtitle: $label")
                    if (!returnedStatus.hasReportedSubtitleTrack ||
                        returnedStatus.currentSubtitleTrackId == -1 ||
                        returnedStatus.subtitleTracks.isEmpty()
                    ) {
                        delay(250L)
                        val refreshed = host.mediaRepo.getStatus(profile, devId, devName)
                        if (refreshed.isConnected && refreshed.errorMessage.isNullOrBlank()) {
                            host.updateStatus(
                                refreshed.copy(
                                    activeExternalSubtitle = refreshed.activeExternalSubtitle.ifBlank { label }
                                )
                            )
                        }
                    }
                }
                .onFailure { err ->
                    notifyResult(onResult, false, err.message ?: "Failed to load subtitle in VLC")
                }
        }
    }

    fun armEndAction(
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val profileSnapshot = host.activeProfile
        if (!host.canCancelEndAction || (!host.isSimulatedMode && profileSnapshot?.isGuest == true)) {
            notifyResult(onResult, false, "Admin role required to schedule PC power actions.")
            return
        }
        if (host.isSimulatedMode) {
            simulationController.armEndAction(action, mode, graceSeconds, onResult)
            return
        }

        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            host.mediaRepo.setVlcEndAction(profile, action, mode, graceSeconds, devId, devName)
                .onSuccess { newEndState ->
                    host.mutateStatus { it.copy(endAction = newEndState) }
                    host.syncEndActionNotification(newEndState)
                    onResult?.invoke(true, "${action.title} armed (${mode.label})")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to arm VLC finish action"
                    host.emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun cancelEndAction(onResult: ((Boolean, String) -> Unit)? = null) {
        performCancelEndAction { ok, msg -> onResult?.invoke(ok, msg) }
    }

    suspend fun cancelEndActionAndAwait(): Result<String> {
        val profileSnapshot = host.activeProfile
        if (!host.canCancelEndAction || (!host.isSimulatedMode && profileSnapshot?.isGuest == true)) {
            return Result.failure(IllegalStateException("Admin role required to cancel VLC finish actions."))
        }
        if (host.isSimulatedMode) {
            var simResult: Result<String> = Result.success("VLC finish action cancelled [Simulated]")
            simulationController.cancelEndAction(null) { ok, msg ->
                simResult = if (ok) Result.success(msg) else Result.failure(IllegalStateException(msg))
            }
            return simResult
        }
        val profile = host.resolveDefaultProfile() ?: run {
            val cleared = VlcEndActionState()
            host.mutateStatus { it.copy(endAction = cleared) }
            host.syncEndActionNotification(cleared)
            return Result.failure(IllegalStateException("No PC profile selected."))
        }
        if (profile.isGuest) {
            return Result.failure(IllegalStateException("Admin role required to cancel VLC finish actions."))
        }
        val (devId, devName) = host.ensureDeviceIdentity()
        return host.mediaRepo.cancelVlcEndAction(profile, devId, devName)
            .onSuccess { cancelled ->
                host.mutateStatus { it.copy(endAction = cancelled) }
                host.syncEndActionNotification(cancelled)
            }
            .map { "VLC finish action cancelled" }
    }

    fun cancelEndActionFromNotification(onComplete: () -> Unit) {
        performCancelEndAction(onComplete = onComplete) { ok, msg ->
            AppToast.show(appContext, msg, isError = !ok)
        }
    }

    private fun syncRecentRemoval(
        target: String? = null,
        mediaType: String? = null,
        clearAll: Boolean = false,
        failureMessage: String
    ) {
        host.withDefaultProfile(false, null) { profile, devId, devName ->
            host.mediaRepo.removeRecentMedia(
                profile = profile,
                target = target,
                mediaType = mediaType,
                clearAll = clearAll,
                deviceId = devId,
                deviceName = devName
            ).onSuccess { updatedRecent ->
                host.mediaBrowseResult.update { it.copy(recent = updatedRecent.take(4)) }
            }.onFailure { err ->
                host.emitCommandError(err.message ?: failureMessage)
            }
        }
    }

    private fun performCancelEndAction(
        onComplete: (() -> Unit)? = null,
        onResult: (Boolean, String) -> Unit
    ) {
        val profileSnapshot = host.activeProfile
        if (!host.canCancelEndAction || (!host.isSimulatedMode && profileSnapshot?.isGuest == true)) {
            onResult(false, "Admin role required to cancel VLC finish actions.")
            onComplete?.invoke()
            return
        }
        if (host.isSimulatedMode) {
            simulationController.cancelEndAction(onComplete, onResult)
            return
        }

        host.scope.launch {
            try {
                val profile = host.resolveDefaultProfile()
                if (profile == null) {
                    val cleared = VlcEndActionState()
                    host.mutateStatus { it.copy(endAction = cleared) }
                    host.syncEndActionNotification(cleared)
                    onResult(false, "No PC profile selected.")
                    return@launch
                }
                if (profile.isGuest) {
                    onResult(false, "Admin role required to cancel VLC finish actions.")
                    return@launch
                }
                val (devId, devName) = host.ensureDeviceIdentity()
                host.mediaRepo.cancelVlcEndAction(profile, devId, devName)
                    .onSuccess { cancelled ->
                        host.mutateStatus { it.copy(endAction = cancelled) }
                        host.syncEndActionNotification(cancelled)
                        onResult(true, "VLC finish action cancelled")
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to cancel VLC finish action"
                        host.emitCommandError(detail)
                        onResult(false, detail)
                    }
            } finally {
                onComplete?.invoke()
            }
        }
    }
}
