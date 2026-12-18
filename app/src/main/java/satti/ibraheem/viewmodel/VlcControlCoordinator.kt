package satti.ibraheem.viewmodel

import android.content.Context
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.R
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
    private val onShowNotification: (String, Boolean) -> Unit,
    private val appContext: Context? = null
) {

    private fun resolveStr(@StringRes resId: Int, fallback: String): String =
        appContext?.getString(resId) ?: fallback

    private fun resolveFmt(@StringRes resId: Int, fallback: String, vararg args: Any): String =
        appContext?.getString(resId, *args) ?: fallback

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
                    val effectiveVlcOnline = status.isConnected && (current.isCompanionOnline || current.isSimulatedMode)
                    val effectiveStatus = if (effectiveVlcOnline || !status.isConnected) {
                        status
                    } else {
                        status.copy(isConnected = false, latencyMs = null)
                    }
                    current.copy(
                        vlcStatus = effectiveStatus,
                        isVlcOnline = effectiveVlcOnline,
                        vlcLatencyMs = if (effectiveVlcOnline) (status.latencyMs ?: current.vlcLatencyMs) else null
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
        onShowNotification(resolveStr(R.string.notif_playlist_cleared, "Playlist cleared"), false)
    }

    fun setAudioTrack(trackId: Int) {
        onTriggerClickHaptic()
        uiState.update { it.copy(selectedAudioTrackId = trackId) }
        vlcPlaybackRepo.setAudioTrack(trackId)
        val trackName = uiState.value.vlcStatus.audioTracks.find { it.id == trackId }?.name
        onShowNotification(
            if (trackName != null) {
                resolveFmt(R.string.notif_audio_track_named, "Audio: $trackName", trackName)
            } else {
                resolveStr(R.string.notif_audio_track_changed, "Audio track changed")
            },
            false
        )
    }

    fun setSubtitleTrack(trackId: Int) {
        onTriggerClickHaptic()
        uiState.update { it.copy(selectedSubtitleTrackId = trackId) }
        vlcPlaybackRepo.setSubtitleTrack(trackId)
        val trackName = uiState.value.vlcStatus.subtitleTracks.find { it.id == trackId }?.name
        onShowNotification(
            when {
                trackId < 0 -> resolveStr(R.string.notif_subtitles_disabled, "Subtitles disabled")
                trackName != null -> resolveFmt(R.string.notif_subtitles_named, "Subtitles: $trackName", trackName)
                else -> resolveStr(R.string.notif_subtitle_track_changed, "Subtitle track changed")
            },
            false
        )
    }

    fun setSubtitleScale(scalePercent: Int) {
        onTriggerClickHaptic()
        val clamped = scalePercent.coerceIn(10, 500)
        vlcPlaybackRepo.setSubtitleScale(clamped)
        onShowNotification(
            resolveFmt(R.string.notif_subtitle_scale_pct, "Subtitle scale: $clamped%", clamped),
            false
        )
    }

    fun stepSubtitleScale(deltaPercent: Int) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.stepSubtitleScale(deltaPercent)
    }

    fun resetSubtitleScale() {
        onTriggerClickHaptic()
        vlcPlaybackRepo.resetSubtitleScale()
        onShowNotification(
            resolveStr(R.string.notif_subtitle_scale_reset, "Subtitle scale reset to 100%"),
            false
        )
    }

    fun setAspectRatio(ratio: String) {
        onTriggerClickHaptic()
        vlcPlaybackRepo.setAspectRatio(ratio)
        val displayLabel = if (ratio.equals("default", ignoreCase = true)) "Default" else ratio
        onShowNotification(
            resolveFmt(R.string.notif_aspect_ratio, "Aspect ratio: $displayLabel", displayLabel),
            false
        )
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
        onShowNotification(resolveStr(R.string.notif_recent_cleared, "Recent list cleared"), false)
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
            onShowNotification(
                resolveStr(R.string.notif_enter_valid_stream_url, "Enter a valid stream URL."),
                true
            )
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

    private fun requireAdminRole(errorMessage: String): Boolean {
        if (uiState.value.deviceRole.equals("admin", ignoreCase = true)) return true
        onTriggerErrorHaptic()
        onShowNotification(errorMessage, true)
        return false
    }

    fun armEndAction(action: PowerAction, mode: VlcEndActionMode) {
        if (!requireAdminRole(resolveStr(R.string.notif_admin_required_power, "Admin role required to schedule PC power actions."))) return
        onTriggerPowerHaptic()
        vlcPlaybackRepo.armEndAction(action, mode, onResult = ::notifyOperationResult)
    }

    fun replaceWithVlcEndAction(action: PowerAction, mode: VlcEndActionMode) {
        if (!requireAdminRole(resolveStr(R.string.notif_admin_required_power, "Admin role required to schedule PC power actions."))) return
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
                    ?: resolveStr(R.string.notif_cancel_power_failed, "Failed to cancel scheduled power action")
                onHandleRejectionError(msg)
                onShowNotification(msg, true)
                return@launch
            }
            armEndAction(action, mode)
        }
    }

    fun cancelEndAction() {
        if (!requireAdminRole(resolveStr(R.string.notif_admin_required_vlc_end_cancel, "Admin role required to cancel VLC finish actions."))) return
        onTriggerClickHaptic()
        vlcPlaybackRepo.cancelEndAction(::notifyOperationResult)
    }
}
