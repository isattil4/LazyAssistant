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
import satti.ibraheem.model.VlcMediaKind
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcResumeState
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
    private val watchHistoryByFile: MutableMap<String, VlcResumeState> = mutableMapOf()
    private var nextPlaylistId: Int = 100
    private var sampleMode: DemoVlcSampleMode = DemoVlcSampleMode.VIDEO
    private var endCountdownJob: Job? = null

    fun onEnterSimulation() {
        endCountdownJob?.cancel()
        recentItems = DemoSimulationDefaults.defaultRecentItems()
        watchHistoryByFile.clear()
        sampleMode = DemoVlcSampleMode.VIDEO
        applyPlaylist(DemoSimulationDefaults.defaultPlaylist())
        applyBrowseResult(DemoSimulationDefaults.browseResult(folder = null, recentItems = recentItems))
        applyStatus(DemoSimulationDefaults.videoDemoStatus())
    }

    fun onExitSimulation() {
        endCountdownJob?.cancel()
        endCountdownJob = null
        watchHistoryByFile.clear()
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

    private fun recordCurrentToDemoHistory(status: VlcStatus) {
        val fileKey = VlcStatus.filenameFromPath(status.filename, "").lowercase()
        if (fileKey.isNotBlank() && status.timeSeconds >= 10L && status.lengthSeconds >= 30L) {
            watchHistoryByFile[fileKey] = VlcResumeState(
                filename = status.filename,
                title = status.title,
                timeSeconds = status.timeSeconds,
                lengthSeconds = status.lengthSeconds,
                audioTrackId = status.currentAudioTrackId.takeIf { it >= 0 },
                subtitleTrackId = if (status.hasReportedSubtitleTrack) status.currentSubtitleTrackId else null
            )
        }
    }

    fun browseMedia(folder: String?) {
        recordCurrentToDemoHistory(currentStatus())
        val base = DemoSimulationDefaults.browseResult(folder, recentItems)
        val annotatedEntries = base.entries.map { entry ->
            val saved = watchHistoryByFile[entry.name.lowercase()]
            if (saved != null) entry.copy(resumeTimeSeconds = saved.timeSeconds, lengthSeconds = saved.lengthSeconds) else entry
        }
        val annotatedRecent = base.recent.map { item ->
            val key = VlcStatus.filenameFromPath(item.target, item.name).lowercase()
            val saved = watchHistoryByFile[key]
            if (saved != null) item.copy(resumeTimeSeconds = saved.timeSeconds, lengthSeconds = saved.lengthSeconds) else item
        }
        applyBrowseResult(base.copy(entries = annotatedEntries, recent = annotatedRecent))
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
        path: String? = null,
        url: String? = null,
        enqueue: Boolean = false,
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val targetUri = path?.takeIf { it.isNotBlank() } ?: url?.takeIf { it.isNotBlank() } ?: return
        val mediaType = if (!path.isNullOrBlank()) "file" else "stream"
        val label = VlcStatus.filenameFromPath(
            path,
            fallback = VlcStatus.filenameFromPath(url, fallback = "Media Stream")
        )

        val curr = currentStatus()
        recordCurrentToDemoHistory(curr)

        val newId = (nextPlaylistId++).toString()
        val isAudio = VlcSimulationPresets.isAudioUri(targetUri, label)
        val duration = if (isAudio) 245L else 360L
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

        val parentFolder = targetUri.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
        val folderBrowse = DemoSimulationDefaults.browseResult(parentFolder, recentItems)
        val nextEpisode = VlcEpisodeUtils.findNextEpisodeInFolder(label, folderBrowse.entries, currentPath = targetUri)
        val savedResume = watchHistoryByFile[label.lowercase()]

        val openedStatus = VlcSimulationPresets.buildStatusForUri(
            label = label,
            uri = targetUri,
            durationSeconds = duration,
            curr = curr
        ).copy(
            resumeState = savedResume,
            nextEpisode = nextEpisode
        )
        sampleMode = if (openedStatus.subtitleTracks.isEmpty() && isAudio) {
            DemoVlcSampleMode.AUDIO
        } else {
            DemoVlcSampleMode.VIDEO
        }
        applyStatus(openedStatus)
        onResult?.invoke(true, "Playing $label [Simulated]")
    }

    fun resumeSavedPlayback(onResult: ((Boolean, String) -> Unit)? = null) {
        val curr = currentStatus()
        val rs = curr.resumeState
        if (rs == null || rs.timeSeconds <= 0L) {
            onResult?.invoke(false, "No saved playback position to resume.")
            return
        }
        val audioId = rs.audioTrackId ?: curr.currentAudioTrackId
        val subId = rs.subtitleTrackId ?: curr.currentSubtitleTrackId
        val targetTime = rs.timeSeconds.coerceIn(0L, curr.lengthSeconds.takeIf { it > 0L } ?: rs.timeSeconds)
        applyStatus(
            curr.copy(
                timeSeconds = targetTime,
                positionPercent = if (curr.lengthSeconds > 0L) targetTime.toFloat() / curr.lengthSeconds else 0f,
                currentAudioTrackId = audioId,
                currentSubtitleTrackId = subId,
                audioTracks = curr.audioTracks.map { it.copy(isSelected = it.id == audioId) },
                subtitleTracks = curr.subtitleTracks.map { it.copy(isSelected = it.id == subId) },
                resumeState = null
            )
        )
        refreshMediaNotification()
        onResult?.invoke(true, "Resumed at ${rs.formattedResumeTime} [Simulated]")
    }

    fun dismissResumePrompt() {
        val curr = currentStatus()
        if (curr.resumeState != null) {
            applyStatus(curr.copy(resumeState = null))
        }
    }

    fun queueFolder(
        folderPath: String,
        mediaKind: String = "all",
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val base = DemoSimulationDefaults.browseResult(folderPath, recentItems)
        val kindNorm = mediaKind.trim().lowercase()
        val matched = base.entries.filter { entry ->
            if (entry.isDirectory) return@filter false
            val kind = entry.resolvedMediaKind
            if (kind == VlcMediaKind.SUBTITLE || kind == VlcMediaKind.OTHER) return@filter false
            when (kindNorm) {
                "video" -> kind == VlcMediaKind.VIDEO
                "audio" -> kind == VlcMediaKind.AUDIO
                "playlist" -> kind == VlcMediaKind.PLAYLIST
                else -> true
            }
        }
        if (matched.isEmpty()) {
            onResult?.invoke(false, "No playable media files found in this folder.")
            return
        }
        val appended = currentPlaylist() + matched.map { entry ->
            val duration = if (entry.resolvedMediaKind == VlcMediaKind.AUDIO) 245L else 360L
            VlcPlaylistItem(
                id = (nextPlaylistId++).toString(),
                name = entry.name,
                durationSeconds = duration,
                isCurrent = false,
                uri = entry.path
            )
        }
        applyPlaylist(appended)
        onResult?.invoke(true, "Queued ${matched.size} item(s) to VLC [Simulated]")
    }

    fun clearResumeMarker(
        target: String = "",
        filename: String = "",
        title: String = "",
        onResult: ((Boolean, String) -> Unit)? = null
    ) {
        val cleanTarget = target.trim()
        val cleanFilename = filename.ifBlank { VlcStatus.filenameFromPath(cleanTarget, title) }.trim()
        val cleanTitle = title.trim()

        val keysToRemove = watchHistoryByFile.entries.mapNotNull { (k, saved) ->
            val matches = (cleanFilename.isNotEmpty() && k.equals(cleanFilename, ignoreCase = true)) ||
                (cleanTitle.isNotEmpty() && saved.title.equals(cleanTitle, ignoreCase = true)) ||
                (cleanTarget.isNotEmpty() && saved.filename.equals(cleanTarget, ignoreCase = true))
            if (matches) k else null
        }
        keysToRemove.forEach { watchHistoryByFile.remove(it) }

        fun matchesItem(itemTarget: String, itemName: String): Boolean {
            return (cleanTarget.isNotEmpty() && itemTarget.equals(cleanTarget, ignoreCase = true)) ||
                (cleanFilename.isNotEmpty() && itemName.equals(cleanFilename, ignoreCase = true)) ||
                (cleanTitle.isNotEmpty() && itemName.equals(cleanTitle, ignoreCase = true))
        }

        recentItems = recentItems.map { item ->
            if (matchesItem(item.target, item.name)) item.copy(resumeTimeSeconds = 0L) else item
        }

        val browse = currentBrowse()
        applyBrowseResult(
            browse.copy(
                entries = browse.entries.map { entry ->
                    if (!entry.isDirectory && matchesItem(entry.path, entry.name)) {
                        entry.copy(resumeTimeSeconds = 0L)
                    } else {
                        entry
                    }
                },
                recent = browse.recent.map { item ->
                    if (matchesItem(item.target, item.name)) item.copy(resumeTimeSeconds = 0L) else item
                }
            )
        )

        val curr = currentStatus()
        val rs = curr.resumeState
        if (rs != null) {
            val statusMatches = matchesItem(curr.filename, VlcStatus.filenameFromPath(curr.filename, curr.title)) ||
                matchesItem(rs.filename, rs.title)
            if (statusMatches) {
                applyStatus(curr.copy(resumeState = null))
            }
        }
        onResult?.invoke(true, "Cleared resume point [Simulated]")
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
