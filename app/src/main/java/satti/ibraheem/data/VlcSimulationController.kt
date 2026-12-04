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
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo

enum class DemoVlcSampleMode(val label: String) {
    VIDEO("Video"),
    AUDIO("Music"),
    OFFLINE("Offline")
}

/**
 * Stateful in-memory controller managing simulated VLC playback, playlist mutations,
 * media browsing/recent history, sample media switching, and end-of-playback grace countdowns
 * when Interactive Demo Mode is active.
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
    private var recentItems: List<VlcRecentMediaItem> = DemoSimulationDefaults.defaultRecentItems()
    private var nextPlaylistId: Int = 100
    private var sampleMode: DemoVlcSampleMode = DemoVlcSampleMode.VIDEO
    private var endCountdownJob: Job? = null

    fun onEnterSimulation() {
        endCountdownJob?.cancel()
        recentItems = DemoSimulationDefaults.defaultRecentItems()
        sampleMode = DemoVlcSampleMode.VIDEO
        applyPlaylist(DemoSimulationDefaults.defaultPlaylist())
        applyBrowseResult(DemoSimulationDefaults.browseResult(folder = null, recentItems = recentItems))
        applyStatus(DemoSimulationDefaults.videoDemoStatus())
    }

    fun onExitSimulation() {
        endCountdownJob?.cancel()
        endCountdownJob = null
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
        val newStatus = buildStatusForPlaylistItem(target, curr)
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

    fun browseMedia(folder: String?) {
        applyBrowseResult(DemoSimulationDefaults.browseResult(folder, recentItems))
    }

    fun removeRecentMedia(target: String, mediaType: String) {
        recentItems = recentItems.filterNot {
            it.target == target && it.mediaType.equals(mediaType, ignoreCase = true)
        }.take(4)
        applyBrowseResult(currentBrowse().copy(recent = recentItems))
    }

    fun clearRecentMedia() {
        recentItems = emptyList()
        applyBrowseResult(currentBrowse().copy(recent = emptyList()))
    }

    fun openMedia(
        path: String?,
        url: String?,
        enqueue: Boolean,
        onResult: ((Boolean, String) -> Unit)?
    ) {
        val targetUri = path?.takeIf { it.isNotBlank() } ?: url?.takeIf { it.isNotBlank() } ?: return
        val mediaType = if (!path.isNullOrBlank()) "file" else "stream"
        val label = VlcStatus.filenameFromPath(
            path,
            fallback = VlcStatus.filenameFromPath(url, fallback = "Media Stream")
        )

        val newId = (nextPlaylistId++).toString()
        val duration = if (AUDIO_EXTS.any { targetUri.lowercase().endsWith(it) }) 245L else 360L
        val existingPlaylist = currentPlaylist()

        if (enqueue) {
            val appended = existingPlaylist + VlcPlaylistItem(
                id = newId,
                name = label,
                durationSeconds = duration,
                isCurrent = false,
                uri = targetUri
            )
            applyPlaylist(appended)
            onResult?.invoke(true, "Queued $label [Simulated]")
            return
        }

        val updatedList = existingPlaylist.map { it.copy(isCurrent = false) } + VlcPlaylistItem(
            id = newId,
            name = label,
            durationSeconds = duration,
            isCurrent = true,
            uri = targetUri
        )
        applyPlaylist(updatedList)

        recentItems = (listOf(VlcRecentMediaItem(targetUri, label, mediaType)) +
            recentItems.filterNot { it.target == targetUri }).take(4)
        applyBrowseResult(currentBrowse().copy(recent = recentItems))

        val curr = currentStatus()
        val openedStatus = buildStatusForUri(label = label, uri = targetUri, durationSeconds = duration, curr = curr)
        sampleMode = if (openedStatus.subtitleTracks.isEmpty() && AUDIO_EXTS.any { targetUri.lowercase().endsWith(it) }) {
            DemoVlcSampleMode.AUDIO
        } else {
            DemoVlcSampleMode.VIDEO
        }
        applyStatus(openedStatus)
        onResult?.invoke(true, "Playing $label [Simulated]")
    }

    fun loadSubtitle(
        path: String,
        onResult: ((Boolean, String) -> Unit)?
    ) {
        val curr = currentStatus()
        if (!curr.hasActiveMedia) {
            onResult?.invoke(false, "There is no media playing in VLC.")
            return
        }
        val label = VlcStatus.filenameFromPath(path, fallback = "Subtitle")
        val existing = curr.subtitleTracks.firstOrNull { it.name.equals(label, ignoreCase = true) }
        val nextId = existing?.id ?: ((curr.subtitleTracks.maxOfOrNull { it.id } ?: 2) + 1)
        val updatedTracks = if (existing != null) {
            curr.subtitleTracks.map { it.copy(isSelected = it.id == nextId) }
        } else {
            curr.subtitleTracks.map { it.copy(isSelected = false) } +
                VlcTrackInfo(id = nextId, name = label, isSelected = true, language = "External", codec = "subt")
        }
        applyStatus(
            curr.copy(
                subtitleTracks = updatedTracks,
                currentSubtitleTrackId = nextId,
                hasReportedSubtitleTrack = true,
                activeExternalSubtitle = label
            )
        )
        onResult?.invoke(true, "Loaded subtitle: $label [Simulated]")
    }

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

    private fun buildStatusForPlaylistItem(item: VlcPlaylistItem, curr: VlcStatus): VlcStatus {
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

    private fun buildStatusForUri(
        label: String,
        uri: String,
        durationSeconds: Long,
        curr: VlcStatus
    ): VlcStatus {
        val isAudio = AUDIO_EXTS.any { uri.lowercase().endsWith(it) || label.lowercase().endsWith(it) }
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
                VlcTrackInfo(id = 1, name = if (isAudio) "Lossless Stereo" else "English - 5.1", isSelected = true, language = "English", codec = if (isAudio) "flac" else "aac")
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

    private companion object {
        val AUDIO_EXTS = listOf(".flac", ".mp3", ".wav", ".aac", ".ogg", ".m4a", ".opus")
    }
}
