package satti.ibraheem.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus

enum class DemoVlcSampleMode(val label: String) {
    VIDEO("Video"),
    AUDIO("Music"),
    OFFLINE("Offline")
}

/**
 * Stateful in-memory controller managing simulated VLC playback, playlist mutations,
 * sample media switching, and end-of-playback grace countdowns when Interactive Demo Mode is active.
 */
internal class VlcSimulationController(
    private val scope: CoroutineScope,
    private val currentStatus: () -> VlcStatus,
    private val currentPlaylist: () -> List<VlcPlaylistItem>,
    private val currentBrowse: () -> VlcMediaBrowseResult,
    private val applyStatus: (VlcStatus) -> Unit,
    private val applyPlaylist: (List<VlcPlaylistItem>) -> Unit,
    private val applyBrowseResult: (VlcMediaBrowseResult) -> Unit,
    private val syncEndActionNotification: (VlcEndActionState) -> Unit,
    private val clearNotification: () -> Unit,
    private val refreshTicker: () -> Unit,
    private val refreshMediaNotification: () -> Unit
) {
    private var nextPlaylistId: Int = 100
    private var sampleMode: DemoVlcSampleMode = DemoVlcSampleMode.VIDEO
    private var endCountdownJob: Job? = null

    private val libraryHelper = VlcSimulationLibraryHelper(
        currentStatus = currentStatus,
        currentPlaylist = currentPlaylist,
        currentBrowse = currentBrowse,
        applyStatus = applyStatus,
        applyPlaylist = applyPlaylist,
        applyBrowseResult = applyBrowseResult,
        refreshMediaNotification = refreshMediaNotification,
        allocatePlaylistId = { (nextPlaylistId++).toString() },
        onSampleModeDetected = { sampleMode = it }
    )

    fun onEnterSimulation() {
        endCountdownJob?.cancel()
        val recentItems = libraryHelper.reset()
        sampleMode = DemoVlcSampleMode.VIDEO
        applyPlaylist(DemoSimulationDefaults.defaultPlaylist())
        applyBrowseResult(DemoSimulationDefaults.browseResult(folder = null, recentItems = recentItems))
        applyStatus(DemoSimulationDefaults.videoDemoStatus())
    }

    fun onExitSimulation() {
        endCountdownJob?.cancel()
        endCountdownJob = null
        libraryHelper.clearHistory()
        sampleMode = DemoVlcSampleMode.VIDEO
        applyPlaylist(emptyList())
        applyBrowseResult(VlcMediaBrowseResult())
    }

    fun cycleShowcaseSample(): DemoVlcSampleMode {
        endCountdownJob?.cancel()
        sampleMode = when (sampleMode) {
            DemoVlcSampleMode.VIDEO -> DemoVlcSampleMode.AUDIO
            DemoVlcSampleMode.AUDIO -> DemoVlcSampleMode.OFFLINE
            DemoVlcSampleMode.OFFLINE -> DemoVlcSampleMode.VIDEO
        }
        val curr = currentStatus()
        when (sampleMode) {
            DemoVlcSampleMode.VIDEO -> {
                if (currentPlaylist().isEmpty()) {
                    applyPlaylist(DemoSimulationDefaults.defaultPlaylist())
                } else {
                    applyPlaylist(currentPlaylist().mapIndexed { i, item -> item.copy(isCurrent = i == 0) })
                }
                applyStatus(
                    DemoSimulationDefaults.videoDemoStatus(
                        preserveVolumePercent = curr.volumePercent,
                        preserveRate = curr.playbackRate,
                        preserveShuffle = curr.shuffleEnabled,
                        preserveRepeat = curr.repeatEnabled,
                        preserveLoop = curr.loopEnabled
                    ).copy(endAction = curr.endAction)
                )
            }
            DemoVlcSampleMode.AUDIO -> {
                if (currentPlaylist().isEmpty()) {
                    applyPlaylist(DemoSimulationDefaults.defaultPlaylist())
                } else {
                    applyPlaylist(currentPlaylist().map { it.copy(isCurrent = it.id == "2") })
                }
                applyStatus(
                    DemoSimulationDefaults.audioDemoStatus(
                        preserveVolumePercent = curr.volumePercent,
                        preserveRate = curr.playbackRate,
                        preserveShuffle = curr.shuffleEnabled,
                        preserveRepeat = curr.repeatEnabled,
                        preserveLoop = curr.loopEnabled
                    ).copy(endAction = curr.endAction)
                )
            }
            DemoVlcSampleMode.OFFLINE -> {
                applyStatus(DemoSimulationDefaults.offlineDemoStatus())
            }
        }
        return sampleMode
    }

    fun nextTrack() = stepTrack(forward = true)

    fun previousTrack() = stepTrack(forward = false)

    private fun stepTrack(forward: Boolean) {
        val curr = currentStatus()
        val list = currentPlaylist()
        if (list.isEmpty()) {
            val nextStatus = if (forward) {
                DemoSimulationDefaults.secondaryVideoDemoStatus(
                    preserveVolumePercent = curr.volumePercent,
                    preserveRate = curr.playbackRate,
                    preserveShuffle = curr.shuffleEnabled,
                    preserveRepeat = curr.repeatEnabled,
                    preserveLoop = curr.loopEnabled
                )
            } else {
                DemoSimulationDefaults.audioDemoStatus(
                    preserveVolumePercent = curr.volumePercent,
                    preserveRate = curr.playbackRate,
                    preserveShuffle = curr.shuffleEnabled,
                    preserveRepeat = curr.repeatEnabled,
                    preserveLoop = curr.loopEnabled
                )
            }
            applyStatus(nextStatus.copy(endAction = curr.endAction))
            return
        }

        val currentIdx = list.indexOfFirst { it.isCurrent }.takeIf { it >= 0 } ?: 0
        val nextIdx = when {
            curr.shuffleEnabled && list.size > 1 ->
                list.indices.filter { it != currentIdx }.random()
            forward -> (currentIdx + 1) % list.size
            else -> (currentIdx - 1 + list.size) % list.size
        }
        val target = list[nextIdx]
        playPlaylistItem(target.id)
    }

    fun fetchPlaylist() {
        if (currentPlaylist().isEmpty() && currentStatus().isConnected && sampleMode != DemoVlcSampleMode.OFFLINE) {
            // Keep cleared playlist intentionally empty once user cleared it; only seed if brand new
        } else {
            applyPlaylist(currentPlaylist())
        }
    }

    fun playPlaylistItem(itemId: String) {
        val list = currentPlaylist()
        val target = list.find { it.id == itemId } ?: return
        applyPlaylist(list.map { it.copy(isCurrent = it.id == itemId) })

        val curr = currentStatus()
        val newStatus = VlcSimulationPresets.buildStatusForPlaylistItem(target, curr)
        applyStatus(newStatus)
        refreshTicker()
        refreshMediaNotification()
    }

    fun removePlaylistItem(itemId: String) {
        val currentList = currentPlaylist()
        val removed = currentList.find { it.id == itemId }
        val updatedList = currentList.filterNot { it.id == itemId }
        applyPlaylist(updatedList)

        if (removed?.isCurrent == true) {
            if (updatedList.isEmpty()) {
                applyStoppedEmptyState()
            } else {
                playPlaylistItem(updatedList.first().id)
            }
        }
    }

    fun clearPlaylist() {
        applyPlaylist(emptyList())
        applyStoppedEmptyState()
    }

    fun browseMedia(folder: String?) = libraryHelper.browseMedia(folder)
    fun removeRecentMedia(target: String, mediaType: String) = libraryHelper.removeRecentMedia(target, mediaType)
    fun clearRecentMedia() = libraryHelper.clearRecentMedia()

    fun openMedia(
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        onResult: ((Boolean, String) -> Unit)? = null
    ) = libraryHelper.openMedia(path, url, enqueue, onResult)

    fun resumeSavedPlayback(onResult: ((Boolean, String) -> Unit)? = null) =
        libraryHelper.resumeSavedPlayback(onResult)

    fun dismissResumePrompt() = libraryHelper.dismissResumePrompt()

    fun queueFolder(
        folderPath: String,
        mediaKind: String = "all",
        onResult: ((Boolean, String) -> Unit)? = null
    ) = libraryHelper.queueFolder(folderPath, mediaKind, onResult)

    fun clearResumeMarker(
        target: String = "",
        filename: String = "",
        title: String = "",
        onResult: ((Boolean, String) -> Unit)? = null
    ) = libraryHelper.clearResumeMarker(target, filename, title, onResult)

    fun loadSubtitle(path: String, onResult: ((Boolean, String) -> Unit)?) =
        libraryHelper.loadSubtitle(path, onResult)

    fun launchVlc(onResult: ((Boolean, String) -> Unit)?) {
        sampleMode = DemoVlcSampleMode.VIDEO
        if (currentPlaylist().isEmpty()) {
            applyPlaylist(DemoSimulationDefaults.defaultPlaylist())
        }
        val curr = currentStatus()
        val restored = if (curr.title.isNotBlank() && curr.title != "No media loaded") {
            curr.copy(isConnected = true, latencyMs = 10L, vlcInstalled = true)
        } else {
            DemoSimulationDefaults.videoDemoStatus(
                preserveVolumePercent = curr.volumePercent,
                preserveRate = curr.playbackRate,
                preserveShuffle = curr.shuffleEnabled,
                preserveRepeat = curr.repeatEnabled,
                preserveLoop = curr.loopEnabled
            )
        }
        applyStatus(restored)
        onResult?.invoke(true, "VLC launched on Demo Workstation [Simulated]")
    }

    fun armEndAction(
        action: PowerAction,
        mode: VlcEndActionMode,
        graceSeconds: Int,
        onResult: ((Boolean, String) -> Unit)?
    ) {
        endCountdownJob?.cancel()
        val clampedGrace = graceSeconds.coerceIn(0, 120)
        val curr = currentStatus()
        val armed = VlcEndActionState(
            armed = true,
            action = action,
            mode = mode,
            graceSeconds = clampedGrace,
            warning = DemoSimulationDefaults.endActionWarning(curr, mode)
        )
        applyStatus(curr.copy(endAction = armed))
        syncEndActionNotification(armed)
        onResult?.invoke(true, "${action.title} armed (${mode.label}) [Simulated]")
    }

    fun cancelEndAction(
        onComplete: (() -> Unit)?,
        onResult: (Boolean, String) -> Unit
    ) {
        endCountdownJob?.cancel()
        endCountdownJob = null
        val cleared = VlcEndActionState()
        applyStatus(currentStatus().copy(endAction = cleared))
        syncEndActionNotification(cleared)
        onResult(true, "VLC finish action cancelled [Simulated]")
        onComplete?.invoke()
    }

    fun onSimulatedPlaybackFinished() {
        val curr = currentStatus()
        if (curr.repeatEnabled && curr.lengthSeconds > 0 && (curr.title.isNotBlank() || curr.filename.isNotBlank())) {
            applyStatus(
                curr.copy(
                    state = PlaybackState.PLAYING,
                    timeSeconds = 0,
                    positionPercent = 0f
                )
            )
            refreshTicker()
            refreshMediaNotification()
            return
        }
        if (curr.loopEnabled && currentPlaylist().isNotEmpty()) {
            stepTrack(forward = true)
            return
        }
        if (curr.nextEpisode != null && !curr.nextEpisode.isFinished) {
            applyStatus(curr.copy(nextEpisode = curr.nextEpisode.copy(isFinished = true)))
        }
        val endAction = curr.endAction
        if (!endAction.armed) return
        val grace = endAction.graceSeconds.coerceIn(0, 120)
        if (grace == 0) {
            val cleared = VlcEndActionState()
            applyStatus(curr.copy(endAction = cleared))
            syncEndActionNotification(cleared)
            return
        }
        endCountdownJob?.cancel()
        endCountdownJob = scope.launch {
            for (sec in grace downTo 1) {
                if (!isActive) return@launch
                val active = currentStatus().endAction.copy(countdownSecondsRemaining = sec)
                applyStatus(currentStatus().copy(endAction = active))
                syncEndActionNotification(active)
                delay(1000L)
            }
            val cleared = VlcEndActionState()
            applyStatus(currentStatus().copy(endAction = cleared))
            syncEndActionNotification(cleared)
        }
    }

    private fun applyStoppedEmptyState() {
        val curr = currentStatus()
        applyStatus(
            curr.copy(
                state = PlaybackState.STOPPED,
                title = "No Media Playing",
                artist = "",
                album = "",
                filename = "",
                timeSeconds = 0,
                lengthSeconds = 0,
                positionPercent = 0f,
                activeExternalSubtitle = ""
            )
        )
        refreshTicker()
        clearNotification()
    }
}
