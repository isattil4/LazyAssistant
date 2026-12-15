package satti.ibraheem.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode

internal class VlcControlCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val powerScheduleRepo: PowerScheduleRepository,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerSliderTickHaptic: () -> Unit,
    private val onTriggerPowerHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onHandleRejectionError: (String?) -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit
) {

    fun startObserving() {
        observeVlcTargetSync()
        observePlaybackState()
    }

    private fun observeVlcTargetSync() {
        scope.launch {
            uiState
                .map { it.selectedProfile to it.isSimulatedMode }
                .distinctUntilChanged()
                .collect { (profile, simulated) ->
                    vlcPlaybackRepo.setActiveProfile(profile, simulated)
                }
        }
        scope.launch {
            uiState
                .map { it.deviceRole.equals("admin", ignoreCase = true) }
                .distinctUntilChanged()
                .collect { isAdmin ->
                    vlcPlaybackRepo.setCanCancelEndAction(isAdmin)
                }
        }
        scope.launch {
            vlcPlaybackRepo.commandErrors.collect { errMsg ->
                onTriggerErrorHaptic()
                onHandleRejectionError(errMsg)
                onShowNotification(errMsg, true)
            }
        }
    }

    private fun observePlaybackState() {
        scope.launch {
            vlcPlaybackRepo.vlcStatus.collectLatest { status ->
                uiState.update { current ->
                    current.copy(
                        vlcStatus = status,
                        isVlcOnline = status.isConnected,
                        vlcLatencyMs = status.latencyMs ?: current.vlcLatencyMs
                    )
                }
            }
        }
        scope.launch {
            vlcPlaybackRepo.playlist.collectLatest { list ->
                uiState.update { it.copy(vlcPlaylist = list) }
            }
        }
        scope.launch {
            vlcPlaybackRepo.isLoadingPlaylist.collectLatest { loading ->
                uiState.update { it.copy(isLoadingPlaylist = loading) }
            }
        }
        scope.launch {
            vlcPlaybackRepo.reconnectionState.collectLatest { recon ->
                uiState.update { it.copy(reconnectionState = recon) }
            }
        }
        scope.launch {
            vlcPlaybackRepo.mediaBrowseResult.collectLatest { browse ->
                uiState.update { it.copy(vlcMediaBrowse = browse) }
            }
        }
        scope.launch {
            vlcPlaybackRepo.isBrowsingMedia.collectLatest { loading ->
                uiState.update { it.copy(isBrowsingVlcMedia = loading) }
            }
        }
        scope.launch {
            vlcPlaybackRepo.isLaunchingVlc.collectLatest { launching ->
                uiState.update { it.copy(isLaunchingVlc = launching) }
            }
        }
    }

    fun syncNotification() = vlcPlaybackRepo.syncNotification()

    fun togglePlayPause() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.togglePlayPause()
    }

    fun stop() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.stop()
    }

    fun next() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.next()
    }

    fun previous() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.previous()
    }

    fun seekDelta(deltaSeconds: Int) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.seekDelta(deltaSeconds)
    }

    fun seekPosition(fraction: Float) {
        onTriggerSliderTickHaptic()
        vlcPlaybackRepo.seekPosition(fraction)
    }

    fun setVolume(percent: Int, triggerHaptic: Boolean = true) {
        if (triggerHaptic) {
            onTriggerSliderTickHaptic()
        }
        vlcPlaybackRepo.setVolume(percent)
    }

    fun stepVolume(deltaPercent: Int, triggerHaptic: Boolean = true) {
        if (triggerHaptic) {
            onTriggerSliderTickHaptic()
        }
        vlcPlaybackRepo.stepVolume(deltaPercent)
    }

    fun toggleShuffle() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.toggleShuffle()
    }

    fun cycleRepeatMode() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.cycleRepeatMode()
    }

    fun toggleFullscreen() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.toggleFullscreen()
    }

    fun setPlaybackRate(rate: Float) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.setPlaybackRate(rate)
    }

    fun fetchPlaylist() = vlcPlaybackRepo.fetchPlaylist()

    fun playPlaylistItem(itemId: String) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.playPlaylistItem(itemId)
    }

    fun removePlaylistItem(itemId: String) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.removePlaylistItem(itemId)
    }

    fun clearPlaylist() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.clearPlaylist()
        onShowNotification("Playlist cleared", false)
    }

    fun setAudioTrack(trackId: Int) {
        onTriggerClickHaptic()
        uiState.update { it.copy(selectedAudioTrackId = trackId) }
        vlcPlaybackRepo.setAudioTrack(trackId)
        val trackName = uiState.value.vlcStatus.audioTracks.find { it.id == trackId }?.name
        onShowNotification(if (trackName != null) "Audio: $trackName" else "Audio track changed", false)
    }

    fun setSubtitleTrack(trackId: Int) {
        onTriggerClickHaptic()
        uiState.update { it.copy(selectedSubtitleTrackId = trackId) }
        vlcPlaybackRepo.setSubtitleTrack(trackId)
        val trackName = uiState.value.vlcStatus.subtitleTracks.find { it.id == trackId }?.name
        onShowNotification(
            when {
                trackId < 0 -> "Subtitles disabled"
                trackName != null -> "Subtitles: $trackName"
                else -> "Subtitle track changed"
            },
            false
        )
    }

    fun setSubtitleScale(scalePercent: Int) {
        onTriggerClickHaptic()
        val clamped = scalePercent.coerceIn(10, 500)
        vlcPlaybackRepo.setSubtitleScale(clamped)
        onShowNotification("Subtitle scale: $clamped%", false)
    }

    fun stepSubtitleScale(deltaPercent: Int) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.stepSubtitleScale(deltaPercent)
    }

    fun resetSubtitleScale() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.resetSubtitleScale()
        onShowNotification("Subtitle scale reset to 100%", false)
    }

    fun setAspectRatio(ratio: String) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.setAspectRatio(ratio)
        val displayLabel = if (ratio.equals("default", ignoreCase = true)) "Default" else ratio
        onShowNotification("Aspect ratio: $displayLabel", false)
    }

    fun cycleAspectRatio() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.cycleAspectRatio()
    }

    fun cycleCrop() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.cycleCrop()
    }

    fun resetCrop() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.resetCrop()
    }

    private fun notifyOperationResult(
        success: Boolean,
        message: String,
        showSuccessToast: Boolean = true
    ) {
        if (success) {
            onTriggerSuccessHaptic()
            if (showSuccessToast) {
                onShowNotification(message, false)
            }
        } else {
            onTriggerErrorHaptic()
            onShowNotification(message, true)
        }
    }

    fun launchVlcOnPc() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.launchVlc(::notifyOperationResult)
    }

    fun browseMedia(folder: String? = null) {
        vlcPlaybackRepo.browseMedia(folder)
    }

    fun removeRecentMedia(target: String, mediaType: String) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.removeRecentMedia(target, mediaType)
    }

    fun clearRecentMedia() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.clearRecentMedia()
        onShowNotification("Recent list cleared", false)
    }

    fun openMediaPath(path: String, enqueue: Boolean = false) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.openMedia(
            path = path,
            enqueue = enqueue,
            onResult = { ok, msg -> notifyOperationResult(ok, msg, showSuccessToast = enqueue) }
        )
    }

    fun queueFolder(folderPath: String, mediaKind: String = "all") {
        onTriggerClickHaptic()
        vlcPlaybackRepo.queueFolderMedia(
            folderPath = folderPath,
            mediaKind = mediaKind,
            onResult = ::notifyOperationResult
        )
    }

    fun clearResumeMarker(target: String, filename: String, title: String) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.clearResumeMarker(
            target = target,
            filename = filename,
            title = title,
            onResult = ::notifyOperationResult
        )
    }

    fun loadSubtitlePath(path: String) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.loadSubtitle(path = path, onResult = ::notifyOperationResult)
    }

    fun openStreamUrl(url: String, enqueue: Boolean = false) {
        val cleaned = url.trim()
        if (cleaned.isBlank()) {
            onShowNotification("Enter a valid stream URL.", true)
            return
        }
        onTriggerClickHaptic()
        vlcPlaybackRepo.openMedia(
            url = cleaned,
            enqueue = enqueue,
            onResult = { ok, msg -> notifyOperationResult(ok, msg, showSuccessToast = enqueue) }
        )
    }

    fun resumePlayback() {
        onTriggerClickHaptic()
        val rs = uiState.value.vlcStatus.resumeState
        if (rs != null) {
            uiState.update { current ->
                current.copy(
                    selectedAudioTrackId = rs.audioTrackId ?: current.selectedAudioTrackId,
                    selectedSubtitleTrackId = rs.subtitleTrackId ?: current.selectedSubtitleTrackId
                )
            }
        }
        vlcPlaybackRepo.resumeSavedPlayback { ok, msg ->
            notifyOperationResult(ok, msg, showSuccessToast = false)
        }
    }

    fun dismissResumePrompt() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.dismissResumePrompt()
    }

    fun playNextEpisode(path: String) {
        val cleaned = path.trim()
        if (cleaned.isBlank()) return
        onTriggerClickHaptic()
        vlcPlaybackRepo.openMedia(
            path = cleaned,
            enqueue = false,
            onResult = { ok, msg -> notifyOperationResult(ok, msg, showSuccessToast = false) }
        )
    }

    fun armEndAction(action: PowerAction, mode: VlcEndActionMode) {
        if (!uiState.value.deviceRole.equals("admin", ignoreCase = true)) {
            onTriggerErrorHaptic()
            onShowNotification("Admin role required to schedule PC power actions.", true)
            return
        }
        onTriggerPowerHaptic()
        vlcPlaybackRepo.armEndAction(action, mode, onResult = ::notifyOperationResult)
    }

    fun replaceWithVlcEndAction(action: PowerAction, mode: VlcEndActionMode) {
        if (!uiState.value.deviceRole.equals("admin", ignoreCase = true)) {
            onTriggerErrorHaptic()
            onShowNotification("Admin role required to schedule PC power actions.", true)
            return
        }
        if (powerScheduleRepo.scheduledState.value.secondsRemaining == null) {
            armEndAction(action, mode)
            return
        }
        val isSimulated = uiState.value.isSimulatedMode
        val profile = uiState.value.selectedProfile
            ?: if (isSimulated) DemoSimulationDefaults.demoProfile else null

        scope.launch {
            val cancelRes = powerScheduleRepo.cancelFromUi(
                profile = profile,
                isSimulated = isSimulated,
                canCancel = true
            )
            if (cancelRes.isFailure) {
                onTriggerErrorHaptic()
                val msg = cancelRes.exceptionOrNull()?.message
                    ?: "Failed to cancel scheduled power action"
                onHandleRejectionError(msg)
                onShowNotification(msg, true)
                return@launch
            }
            armEndAction(action, mode)
        }
    }

    fun cancelEndAction() {
        if (!uiState.value.deviceRole.equals("admin", ignoreCase = true)) {
            onTriggerErrorHaptic()
            onShowNotification("Admin role required to cancel VLC finish actions.", true)
            return
        }
        onTriggerClickHaptic()
        vlcPlaybackRepo.cancelEndAction(::notifyOperationResult)
    }
}
