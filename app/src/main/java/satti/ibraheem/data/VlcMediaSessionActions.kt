package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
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
        val openGeneration = if (!enqueue) {
            resumeCoordinator.resetDismissedResume()
            nextEpisodeResolver.resetNextEpisodeFallback()
            host.clearRateCooldown()
            host.advanceStatusGeneration()
        } else {
            host.currentStatusGeneration()
        }
        if (host.isSimulatedMode) {
            simulationController.openMedia(path, url, enqueue, onResult)
            return
        }

        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            host.mediaRepo.openMedia(profile, path, url, enqueue, devId, devName)
                .onSuccess { returnedStatus ->
                    if (returnedStatus.errorMessage.isNullOrBlank()) {
                        host.updateStatusIfCurrent(
                            openGeneration,
                            returnedStatus.copy(latencyMs = host.currentStatus.latencyMs)
                        )
                    }
                    if (enqueue) {
                        host.fetchPlaylist()
                    }
                    val label = returnedStatus.title.takeIf { it.isNotBlank() && it != "No media loaded" }
                        ?: VlcStatus.filenameFromPath(path, fallback = url ?: "Media")
                    onResult?.invoke(true, if (enqueue) "Added to playlist: $label" else "Playing on PC: $label")
                    val browseSnapshot = host.mediaBrowseResult.value
                    if (browseSnapshot.currentFolder != null ||
                        browseSnapshot.folders.isNotEmpty() ||
                        browseSnapshot.recent.isNotEmpty()
                    ) {
                        host.scope.launch {
                            host.mediaRepo.browseMedia(profile, browseSnapshot.currentFolder, devId, devName)
                                .onSuccess(::applyBrowseResult)
                        }
                    }
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to open media in VLC"
                    host.emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun queueFolder(
        folderPath: String,
        mediaKind: String = "all",
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val cleanedPath = folderPath.trim()
        if (cleanedPath.isBlank()) {
            notifyResult(onResult, false, "Select a folder to queue.")
            return
        }
        if (host.isSimulatedMode) {
            simulationController.queueFolder(cleanedPath, mediaKind, onResult)
            return
        }
        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            host.mediaRepo.queueFolderMedia(profile, cleanedPath, mediaKind, devId, devName)
                .onSuccess { queuedCount ->
                    host.fetchPlaylist()
                    onResult?.invoke(true, "Queued $queuedCount item(s) to VLC")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to queue folder in VLC"
                    host.emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun clearResumeMarker(
        target: String = "",
        filename: String = "",
        title: String = "",
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val cleanTarget = target.trim()
        val cleanFilename = filename.trim()
        val cleanTitle = title.trim()
        if (cleanTarget.isBlank() && cleanFilename.isBlank() && cleanTitle.isBlank()) {
            notifyResult(onResult, false, "No media entry selected.")
            return
        }
        if (host.isSimulatedMode) {
            simulationController.clearResumeMarker(cleanTarget, cleanFilename, cleanTitle, onResult)
            return
        }

        fun matchesMedia(candidatePath: String, candidateName: String): Boolean {
            val baseName = VlcStatus.filenameFromPath(candidatePath, candidateName)
            val targetName = VlcStatus.filenameFromPath(cleanTarget, cleanFilename)
            return (cleanTarget.isNotBlank() && candidatePath.equals(cleanTarget, ignoreCase = true)) ||
                (cleanFilename.isNotBlank() && (candidateName.equals(cleanFilename, ignoreCase = true) || baseName.equals(cleanFilename, ignoreCase = true))) ||
                (targetName.isNotBlank() && baseName.equals(targetName, ignoreCase = true)) ||
                (cleanTitle.isNotBlank() && candidateName.equals(cleanTitle, ignoreCase = true))
        }

        host.mediaBrowseResult.update { browse ->
            browse.copy(
                entries = browse.entries.map { entry ->
                    if (!entry.isDirectory && matchesMedia(entry.path, entry.name)) {
                        entry.copy(resumeTimeSeconds = 0L)
                    } else {
                        entry
                    }
                },
                recent = browse.recent.map { item ->
                    if (matchesMedia(item.target, item.name)) {
                        item.copy(resumeTimeSeconds = 0L)
                    } else {
                        item
                    }
                }
            )
        }
        val curr = host.currentStatus
        val rs = curr.resumeState
        if (rs != null && (matchesMedia(curr.filename, curr.title) || matchesMedia(rs.filename, rs.title))) {
            host.mutateStatus { it.copy(resumeState = null) }
        }

        host.withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            host.mediaRepo.clearResumeMarker(
                profile = profile,
                target = cleanTarget.takeIf { it.isNotBlank() },
                filename = cleanFilename.takeIf { it.isNotBlank() },
                title = cleanTitle.takeIf { it.isNotBlank() },
                deviceId = devId,
                deviceName = devName
            )
                .onSuccess {
                    val activeFolder = host.mediaBrowseResult.value.currentFolder
                    if (!activeFolder.isNullOrBlank()) {
                        host.mediaRepo.browseMedia(profile, activeFolder, devId, devName)
                            .onSuccess(::applyBrowseResult)
                    }
                    onResult?.invoke(true, "Cleared resume point")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to clear resume point"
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

    private fun endActionAdminDenialMessage(
        actionVerb: String,
        profile: PcProfile? = host.activeProfile
    ): String? = if (!host.canCancelEndAction || (!host.isSimulatedMode && profile?.isGuest == true)) {
        "Admin role required to $actionVerb."
    } else {
        null
    }

    fun armEndAction(
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        endActionAdminDenialMessage("schedule PC power actions")?.let { denial ->
            notifyResult(onResult, false, denial)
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
        endActionAdminDenialMessage("cancel VLC finish actions")?.let { denial ->
            return Result.failure(IllegalStateException(denial))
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
        endActionAdminDenialMessage("cancel VLC finish actions", profile)?.let { denial ->
            return Result.failure(IllegalStateException(denial))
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
        endActionAdminDenialMessage("cancel VLC finish actions")?.let { denial ->
            onResult(false, denial)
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
                val denial = endActionAdminDenialMessage("cancel VLC finish actions", profile)
                if (denial != null) {
                    onResult(false, denial)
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
