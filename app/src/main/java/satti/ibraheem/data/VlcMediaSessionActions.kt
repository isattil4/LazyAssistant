package satti.ibraheem.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.util.AppToast
import java.util.Locale

internal class VlcMediaSessionActions(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val mediaRepo: VlcMediaRepository,
    private val simulationController: VlcSimulationController,
    private val isSimulatedMode: () -> Boolean,
    private val getActiveProfile: () -> PcProfile? = { null },
    private val canCancelEndAction: () -> Boolean = { true },
    private val resolveDefaultProfile: suspend () -> PcProfile?,
    private val ensureDeviceIdentity: suspend () -> Pair<String, String>,
    private val currentStatus: () -> VlcStatus,
    private val updateStatus: (VlcStatus) -> Unit,
    private val mutateStatus: ((VlcStatus) -> VlcStatus) -> Unit,
    private val syncEndActionNotification: (VlcEndActionState) -> Unit,
    private val fetchPlaylist: () -> Unit,
    private val markSeekCooldown: () -> Unit = {},
    private val emitCommandError: (String) -> Unit,
    private val withDefaultProfile: (
        emitMissingError: Boolean,
        onMissingProfile: (suspend (String) -> Unit)?,
        block: suspend (PcProfile, String, String) -> Unit
    ) -> Unit,
    val mediaBrowseResult: MutableStateFlow<VlcMediaBrowseResult>,
    val isBrowsingMedia: MutableStateFlow<Boolean>,
    val isLaunchingVlc: MutableStateFlow<Boolean>
) {
    @Volatile
    private var dismissedResumeKey: String? = null

    private val fallbackLock = Any()
    private var lastFallbackLookupKey: String? = null
    private var fallbackLookupJob: Job? = null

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

    fun resetNextEpisodeFallback() {
        synchronized(fallbackLock) {
            lastFallbackLookupKey = null
            fallbackLookupJob?.cancel()
            fallbackLookupJob = null
        }
    }

    private fun fallbackLookupKeyFor(status: VlcStatus): String? {
        if (!status.hasActiveMedia) return null
        return VlcEpisodeUtils.mediaHintsFor(status).firstOrNull()?.lowercase(Locale.US)
    }

    private fun syncNextEpisodeFromBrowse(browseResult: VlcMediaBrowseResult) {
        val latest = currentStatus()
        if (!latest.hasActiveMedia || latest.nextEpisode != null) return
        val matched = VlcEpisodeUtils.resolveNextEpisodeFromBrowse(latest, browseResult) ?: return
        mutateStatus { curr ->
            if (!curr.hasActiveMedia || curr.nextEpisode != null) curr
            else curr.copy(nextEpisode = matched)
        }
    }

    fun ensureNextEpisodeFromAllowedFoldersIfNeeded(status: VlcStatus) {
        if (isSimulatedMode() || !status.hasActiveMedia || status.nextEpisode != null) return
        val lookupKey = fallbackLookupKeyFor(status) ?: return
        val jobToLaunch: Job
        synchronized(fallbackLock) {
            if (lastFallbackLookupKey == lookupKey) return
            lastFallbackLookupKey = lookupKey
            fallbackLookupJob?.cancel()
            jobToLaunch = scope.launch {
                delay(NEXT_EPISODE_FALLBACK_DEBOUNCE_MS)
                val latest = currentStatus()
                if (!latest.hasActiveMedia || latest.nextEpisode != null) return@launch
                if (fallbackLookupKeyFor(latest) != lookupKey) return@launch

                val profile = getActiveProfile() ?: resolveDefaultProfile() ?: return@launch
                val (devId, devName) = ensureDeviceIdentity()
                val resolved = resolveNextEpisodeViaAllowedFolders(profile, devId, devName, latest)
                    ?: return@launch

                mutateStatus { curr ->
                    if (!curr.hasActiveMedia || curr.nextEpisode != null) curr
                    else if (fallbackLookupKeyFor(curr) != lookupKey) curr
                    else curr.copy(nextEpisode = resolved)
                }
            }
            fallbackLookupJob = jobToLaunch
        }
    }

    private suspend fun resolveNextEpisodeViaAllowedFolders(
        profile: PcProfile,
        devId: String,
        devName: String,
        status: VlcStatus
    ): VlcNextEpisodeInfo? {
        val hints = VlcEpisodeUtils.mediaHintsFor(status)
        if (hints.isEmpty()) return null

        val rootBrowse = mediaRepo.browseMedia(profile, null, devId, devName).getOrNull() ?: return null
        if (currentStatus().nextEpisode != null) return null

        // 1. Direct parent folder of matching recent file item
        val matchingRecent = rootBrowse.recent.firstOrNull { recent ->
            !recent.mediaType.equals("stream", ignoreCase = true) &&
                recent.target.isNotBlank() &&
                VlcEpisodeUtils.matchesMediaHint(recent.name.ifBlank { recent.target }, hints)
        }
        if (matchingRecent != null) {
            val parentFolder = matchingRecent.target
                .replace('\\', '/')
                .substringBeforeLast('/', "")
                .trim()
            if (parentFolder.isNotBlank()) {
                val parentBrowse = mediaRepo.browseMedia(profile, parentFolder, devId, devName).getOrNull()
                if (parentBrowse != null) {
                    VlcEpisodeUtils.resolveNextEpisodeFromBrowse(status, parentBrowse)?.let { return it }
                }
            }
        }

        // 2. Top-scoring shared media folders (+ up to 1 child directory level)
        val rankedRoots = rootBrowse.folders
            .sortedByDescending { VlcEpisodeUtils.folderMatchScore(it.name, it.path, hints) }
            .take(3)
        for (folder in rankedRoots) {
            if (currentStatus().nextEpisode != null) return null
            val dirBrowse = mediaRepo.browseMedia(profile, folder.path, devId, devName).getOrNull() ?: continue
            VlcEpisodeUtils.resolveNextEpisodeFromBrowse(status, dirBrowse)?.let { return it }

            val matchingChildDirs = dirBrowse.entries
                .asSequence()
                .filter { it.isDirectory }
                .map { it to VlcEpisodeUtils.folderMatchScore(it.name, it.path, hints) }
                .filter { (_, score) -> score > 0 }
                .sortedByDescending { (_, score) -> score }
                .take(2)
                .map { (entry, _) -> entry }
                .toList()
            for (childDir in matchingChildDirs) {
                if (currentStatus().nextEpisode != null) return null
                val childBrowse = mediaRepo.browseMedia(profile, childDir.path, devId, devName).getOrNull()
                    ?: continue
                VlcEpisodeUtils.resolveNextEpisodeFromBrowse(status, childBrowse)?.let { return it }
            }
        }
        return null
    }

    fun launchVlc(onResult: ((Boolean, String) -> Unit)? = null) {
        if (isSimulatedMode()) {
            simulationController.launchVlc(onResult)
            return
        }
        withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            isLaunchingVlc.value = true
            try {
                mediaRepo.launchVlc(profile, devId, devName)
                    .onSuccess { res ->
                        if (res.launched) {
                            val updated = mediaRepo.getStatus(profile, devId, devName)
                            updateStatus(updated)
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
                            mutateStatus { it.copy(vlcInstalled = res.vlcInstalled) }
                            onResult?.invoke(false, errMsg)
                        }
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to launch VLC"
                        emitCommandError(detail)
                        onResult?.invoke(false, detail)
                    }
            } finally {
                isLaunchingVlc.value = false
            }
        }
    }

    fun browseMedia(folder: String? = null) {
        if (isSimulatedMode()) {
            simulationController.browseMedia(folder)
            return
        }

        withDefaultProfile(false, null) { profile, devId, devName ->
            isBrowsingMedia.value = true
            try {
                mediaRepo.browseMedia(profile, folder, devId, devName)
                    .onSuccess { result ->
                        val trimmedResult = result.copy(recent = result.recent.take(4))
                        mediaBrowseResult.value = trimmedResult
                        syncNextEpisodeFromBrowse(trimmedResult)
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to browse PC media folders"
                        emitCommandError(detail)
                    }
            } finally {
                isBrowsingMedia.value = false
            }
        }
    }

    fun removeRecentMedia(target: String, mediaType: String) {
        if (isSimulatedMode()) {
            simulationController.removeRecentMedia(target, mediaType)
            return
        }
        mediaBrowseResult.update { current ->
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
        if (isSimulatedMode()) {
            simulationController.clearRecentMedia()
            return
        }
        mediaBrowseResult.update { it.copy(recent = emptyList()) }
        syncRecentRemoval(clearAll = true, failureMessage = "Failed to clear recent items")
    }

    fun openMedia(
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        if (!enqueue) {
            dismissedResumeKey = null
            resetNextEpisodeFallback()
        }
        if (isSimulatedMode()) {
            simulationController.openMedia(path, url, enqueue, onResult)
            return
        }

        withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            mediaRepo.openMedia(profile, path, url, enqueue, devId, devName)
                .onSuccess { returnedStatus ->
                    if (returnedStatus.errorMessage.isNullOrBlank()) {
                        updateStatus(returnedStatus.copy(latencyMs = currentStatus().latencyMs))
                    }
                    if (enqueue) {
                        fetchPlaylist()
                    }
                    mediaRepo.browseMedia(profile, mediaBrowseResult.value.currentFolder, devId, devName)
                        .onSuccess {
                            val trimmedResult = it.copy(recent = it.recent.take(4))
                            mediaBrowseResult.value = trimmedResult
                            syncNextEpisodeFromBrowse(trimmedResult)
                        }
                    val label = returnedStatus.title.takeIf { it.isNotBlank() && it != "No media loaded" }
                        ?: VlcStatus.filenameFromPath(path, fallback = url ?: "Media")
                    onResult?.invoke(true, if (enqueue) "Added to playlist: $label" else "Playing on PC: $label")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to open media in VLC"
                    emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun resumeSavedPlayback(onResult: ((Boolean, String) -> Unit)? = null) {
        if (isSimulatedMode()) {
            simulationController.resumeSavedPlayback(onResult)
            return
        }
        val snapshot = currentStatus()
        val rs = snapshot.resumeState
        if (rs == null || rs.timeSeconds <= 0L) {
            onResult?.invoke(false, "No saved playback position to resume.")
            return
        }
        dismissedResumeKey = resumeKeyFor(snapshot)
        markSeekCooldown()
        val total = snapshot.lengthSeconds.coerceAtLeast(rs.lengthSeconds)
        val newAudio = rs.audioTrackId ?: snapshot.currentAudioTrackId
        val newSub = rs.subtitleTrackId ?: snapshot.currentSubtitleTrackId
        mutateStatus { curr ->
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

        withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            val res = mediaRepo.resumeVlcPlayback(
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
                    updateStatus(returnedStatus.copy(latencyMs = currentStatus().latencyMs, resumeState = null))
                }
                onResult?.invoke(true, "Resumed from ${rs.formattedResumeTime}")
            }.onFailure { err ->
                // Older server fallback: dispatch individual seek & track commands
                val seekRes = mediaRepo.sendCommand(
                    profile = profile,
                    command = "seek",
                    params = mapOf("val" to rs.timeSeconds.toString()),
                    deviceId = devId,
                    deviceName = devName
                )
                if (seekRes.isSuccess) {
                    rs.audioTrackId?.let { aId ->
                        mediaRepo.sendCommand(profile, "audio_track", mapOf("val" to aId.toString()), devId, devName)
                    }
                    rs.subtitleTrackId?.let { sId ->
                        mediaRepo.sendCommand(profile, "subtitle_track", mapOf("val" to sId.toString()), devId, devName)
                    }
                    onResult?.invoke(true, "Resumed from ${rs.formattedResumeTime}")
                } else {
                    val detail = err.message ?: "Failed to resume playback"
                    emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
            }
        }
    }

    fun dismissResumePrompt() {
        if (isSimulatedMode()) {
            simulationController.dismissResumePrompt()
            return
        }
        val snapshot = currentStatus()
        dismissedResumeKey = resumeKeyFor(snapshot)
        mutateStatus { it.copy(resumeState = null) }
        withDefaultProfile(false, null) { profile, devId, devName ->
            mediaRepo.dismissVlcResume(profile, devId, devName)
        }
    }

    fun loadSubtitle(
        path: String,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        if (!currentStatus().hasActiveMedia) {
            val msg = "There is no media playing in VLC."
            if (onResult != null) {
                onResult.invoke(false, msg)
            } else {
                emitCommandError(msg)
            }
            return
        }
        if (isSimulatedMode()) {
            simulationController.loadSubtitle(path, onResult)
            return
        }

        withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            val label = VlcStatus.filenameFromPath(path, fallback = "Subtitle")
            mediaRepo.loadSubtitle(profile, path, devId, devName)
                .onSuccess { returnedStatus ->
                    val statusErr = returnedStatus.errorMessage?.takeIf { it.isNotBlank() }
                    if (statusErr != null) {
                        if (onResult != null) {
                            onResult.invoke(false, statusErr)
                        } else {
                            emitCommandError(statusErr)
                        }
                        return@onSuccess
                    }
                    updateStatus(
                        returnedStatus.copy(
                            latencyMs = currentStatus().latencyMs,
                            activeExternalSubtitle = returnedStatus.activeExternalSubtitle.ifBlank { label }
                        )
                    )
                    onResult?.invoke(true, "Loaded subtitle: $label")
                    if (!returnedStatus.hasReportedSubtitleTrack ||
                        returnedStatus.currentSubtitleTrackId == -1 ||
                        returnedStatus.subtitleTracks.isEmpty()
                    ) {
                        delay(250L)
                        val refreshed = mediaRepo.getStatus(profile, devId, devName)
                        if (refreshed.isConnected && refreshed.errorMessage.isNullOrBlank()) {
                            updateStatus(
                                refreshed.copy(
                                    activeExternalSubtitle = refreshed.activeExternalSubtitle.ifBlank { label }
                                )
                            )
                        }
                    }
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to load subtitle in VLC"
                    if (onResult != null) {
                        onResult.invoke(false, detail)
                    } else {
                        emitCommandError(detail)
                    }
                }
        }
    }

    fun armEndAction(
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int = 30,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val profileSnapshot = getActiveProfile()
        if (!canCancelEndAction() || (!isSimulatedMode() && profileSnapshot?.isGuest == true)) {
            val msg = "Admin role required to schedule PC power actions."
            if (onResult != null) {
                onResult.invoke(false, msg)
            } else {
                emitCommandError(msg)
            }
            return
        }
        if (isSimulatedMode()) {
            simulationController.armEndAction(action, mode, graceSeconds, onResult)
            return
        }

        withDefaultProfile(true, { msg -> onResult?.invoke(false, msg) }) { profile, devId, devName ->
            mediaRepo.setVlcEndAction(profile, action, mode, graceSeconds, devId, devName)
                .onSuccess { newEndState ->
                    mutateStatus { it.copy(endAction = newEndState) }
                    syncEndActionNotification(newEndState)
                    onResult?.invoke(true, "${action.title} armed (${mode.label})")
                }
                .onFailure { err ->
                    val detail = err.message ?: "Failed to arm VLC finish action"
                    emitCommandError(detail)
                    onResult?.invoke(false, detail)
                }
        }
    }

    fun cancelEndAction(onResult: ((Boolean, String) -> Unit)? = null) {
        performCancelEndAction { ok, msg -> onResult?.invoke(ok, msg) }
    }

    suspend fun cancelEndActionAndAwait(): Result<String> {
        val profileSnapshot = getActiveProfile()
        if (!canCancelEndAction() || (!isSimulatedMode() && profileSnapshot?.isGuest == true)) {
            return Result.failure(IllegalStateException("Admin role required to cancel VLC finish actions."))
        }
        if (isSimulatedMode()) {
            var simResult: Result<String> = Result.success("VLC finish action cancelled [Simulated]")
            simulationController.cancelEndAction(null) { ok, msg ->
                simResult = if (ok) Result.success(msg) else Result.failure(IllegalStateException(msg))
            }
            return simResult
        }
        val profile = resolveDefaultProfile() ?: run {
            val cleared = VlcEndActionState()
            mutateStatus { it.copy(endAction = cleared) }
            syncEndActionNotification(cleared)
            return Result.failure(IllegalStateException("No PC profile selected."))
        }
        if (profile.isGuest) {
            return Result.failure(IllegalStateException("Admin role required to cancel VLC finish actions."))
        }
        val (devId, devName) = ensureDeviceIdentity()
        return mediaRepo.cancelVlcEndAction(profile, devId, devName)
            .onSuccess { cancelled ->
                mutateStatus { it.copy(endAction = cancelled) }
                syncEndActionNotification(cancelled)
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
        withDefaultProfile(false, null) { profile, devId, devName ->
            mediaRepo.removeRecentMedia(
                profile = profile,
                target = target,
                mediaType = mediaType,
                clearAll = clearAll,
                deviceId = devId,
                deviceName = devName
            ).onSuccess { updatedRecent ->
                mediaBrowseResult.update { it.copy(recent = updatedRecent.take(4)) }
            }.onFailure { err ->
                emitCommandError(err.message ?: failureMessage)
            }
        }
    }

    private fun performCancelEndAction(
        onComplete: (() -> Unit)? = null,
        onResult: (Boolean, String) -> Unit
    ) {
        val profileSnapshot = getActiveProfile()
        if (!canCancelEndAction() || (!isSimulatedMode() && profileSnapshot?.isGuest == true)) {
            onResult(false, "Admin role required to cancel VLC finish actions.")
            onComplete?.invoke()
            return
        }
        if (isSimulatedMode()) {
            simulationController.cancelEndAction(onComplete, onResult)
            return
        }

        scope.launch {
            try {
                val profile = resolveDefaultProfile()
                if (profile == null) {
                    val cleared = VlcEndActionState()
                    mutateStatus { it.copy(endAction = cleared) }
                    syncEndActionNotification(cleared)
                    onResult(false, "No PC profile selected.")
                    return@launch
                }
                if (profile.isGuest) {
                    onResult(false, "Admin role required to cancel VLC finish actions.")
                    return@launch
                }
                val (devId, devName) = ensureDeviceIdentity()
                mediaRepo.cancelVlcEndAction(profile, devId, devName)
                    .onSuccess { cancelled ->
                        mutateStatus { it.copy(endAction = cancelled) }
                        syncEndActionNotification(cancelled)
                        onResult(true, "VLC finish action cancelled")
                    }
                    .onFailure { err ->
                        val detail = err.message ?: "Failed to cancel VLC finish action"
                        emitCommandError(detail)
                        onResult(false, detail)
                    }
            } finally {
                onComplete?.invoke()
            }
        }
    }

    private companion object {
        const val NEXT_EPISODE_FALLBACK_DEBOUNCE_MS = 350L
    }
}
