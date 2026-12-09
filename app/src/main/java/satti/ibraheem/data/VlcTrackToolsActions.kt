package satti.ibraheem.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcRepeatMode
import satti.ibraheem.model.VlcStatus

internal class VlcTrackToolsActions(
    private val scope: CoroutineScope,
    private val mediaRepo: VlcMediaRepository,
    private val statusFlow: MutableStateFlow<VlcStatus>,
    private val isSimulatedMode: () -> Boolean,
    private val isStreamActive: () -> Boolean,
    private val resolveDefaultProfile: suspend () -> PcProfile?,
    private val ensureDeviceIdentity: suspend () -> Pair<String, String>,
    private val reportMissingProfile: (String) -> Unit,
    private val reportVlcCommandFailure: (String, PcProfile, Throwable) -> Unit,
    private val updateStatus: (VlcStatus) -> Unit,
    private val syncEndActionNotification: (VlcEndActionState) -> Unit,
    private val dispatchVlcCommand: (
        command: String,
        params: Map<String, String>,
        forceApplyStatus: Boolean,
        afterSend: (suspend (PcProfile) -> Unit)?
    ) -> Unit,
    private val refreshStatusAfterCommand: suspend (
        profile: PcProfile,
        delayMs: Long,
        refreshPlaylist: Boolean,
        onlyIfNoError: Boolean
    ) -> Unit,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val videoToolsMutex = Mutex()
    private val videoToolsSeq = AtomicLong(0L)
    private val pendingVideoToolsOps = AtomicInteger(0)
    private val playbackModeMutex = Mutex()
    private val playbackModeSeq = AtomicLong(0L)
    private val pendingPlaybackModeOps = AtomicInteger(0)

    @Volatile
    private var ignoreIncomingPlaybackModesUntilMs: Long = 0L

    fun hasPendingVideoTools(): Boolean = pendingVideoToolsOps.get() > 0

    fun shouldKeepPendingPlaybackModes(incoming: VlcStatus): Boolean {
        if (!incoming.isConnected) return false
        if (pendingPlaybackModeOps.get() > 0 || clockMs() < ignoreIncomingPlaybackModesUntilMs) {
            return true
        }
        ignoreIncomingPlaybackModesUntilMs = 0L
        return false
    }

    fun resetPendingPlaybackModes() {
        ignoreIncomingPlaybackModesUntilMs = 0L
    }

    fun toggleShuffle() {
        mutatePlaybackMode(
            commandsProvider = { listOf("pl_random") },
            transform = { current -> current.copy(shuffleEnabled = !current.shuffleEnabled) }
        )
    }

    fun cycleRepeatMode() {
        mutatePlaybackMode(
            commandsProvider = { current ->
                when (current.repeatMode) {
                    VlcRepeatMode.OFF -> listOf("pl_loop")
                    VlcRepeatMode.LOOP_QUEUE -> listOf("pl_loop", "pl_repeat")
                    VlcRepeatMode.LOOP_ONE -> if (current.loopEnabled) {
                        listOf("pl_repeat", "pl_loop")
                    } else {
                        listOf("pl_repeat")
                    }
                }
            },
            transform = { current ->
                when (current.repeatMode.next()) {
                    VlcRepeatMode.OFF -> current.copy(loopEnabled = false, repeatEnabled = false)
                    VlcRepeatMode.LOOP_QUEUE -> current.copy(loopEnabled = true, repeatEnabled = false)
                    VlcRepeatMode.LOOP_ONE -> current.copy(loopEnabled = false, repeatEnabled = true)
                }
            }
        )
    }

    fun setAudioTrack(trackId: Int) {
        statusFlow.update { current ->
            current.copy(
                currentAudioTrackId = trackId,
                hasReportedAudioTrack = true,
                audioTracks = current.audioTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
        if (isSimulatedMode()) return

        dispatchVlcCommand("audio_track", mapOf("val" to trackId.toString()), true) { profile ->
            refreshStatusAfterCommand(profile, 150L, false, true)
        }
    }

    fun setSubtitleTrack(trackId: Int) {
        statusFlow.update { current ->
            val selectedTrack = if (trackId == -1) null else {
                current.subtitleTracks.firstOrNull { it.id == trackId }
            }
            val keepExternal = current.activeExternalSubtitle.isNotBlank() &&
                selectedTrack?.matchesSubtitleName(current.activeExternalSubtitle) == true
            current.copy(
                currentSubtitleTrackId = trackId,
                hasReportedSubtitleTrack = true,
                activeExternalSubtitle = if (keepExternal) current.activeExternalSubtitle else "",
                subtitleTracks = current.subtitleTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
        if (isSimulatedMode()) return

        dispatchVlcCommand("subtitle_track", mapOf("val" to trackId.toString()), true) { profile ->
            refreshStatusAfterCommand(profile, 150L, false, true)
        }
    }

    fun setSubtitleScale(scalePercent: Int) {
        val clamped = scalePercent.coerceIn(10, 500)
        statusFlow.update {
            it.copy(subtitleScalePercent = clamped, hasReportedSubtitleScale = true)
        }
        if (isSimulatedMode()) return
        dispatchVlcCommand("subtitle_scale", mapOf("val" to clamped.toString()), true, null)
    }

    fun stepSubtitleScale(deltaPercent: Int) {
        val next = (statusFlow.value.subtitleScalePercent + deltaPercent).coerceIn(10, 500)
        statusFlow.update {
            it.copy(subtitleScalePercent = next, hasReportedSubtitleScale = true)
        }
        if (isSimulatedMode()) return
        val hotkey = if (deltaPercent >= 0) "subtitle-text-scale-up" else "subtitle-text-scale-down"
        dispatchVlcCommand("key", mapOf("val" to hotkey), true, null)
    }

    fun resetSubtitleScale() {
        statusFlow.update { it.copy(subtitleScalePercent = 100, hasReportedSubtitleScale = true) }
        if (isSimulatedMode()) return
        dispatchVlcCommand("key", mapOf("val" to "subtitle-text-scale-normal"), true, null)
    }

    fun setAspectRatio(ratio: String) {
        val normalized = VlcStatus.normalizeAspectRatio(ratio)
        statusFlow.update { it.copy(aspectRatio = normalized) }
        dispatchVideoToolCommand(command = "aspectratio", params = mapOf("val" to normalized))
    }

    fun cycleAspectRatio() {
        val currIdx = ASPECT_PRESETS.indexOfFirst {
            it.equals(statusFlow.value.aspectRatio, ignoreCase = true)
        }
        setAspectRatio(ASPECT_PRESETS[(currIdx + 1) % ASPECT_PRESETS.size])
    }

    fun cycleCrop() {
        val currIdx = CROP_LABELS.indexOfFirst {
            it.equals(statusFlow.value.cropRatio, ignoreCase = true)
        }
        val next = CROP_LABELS[(currIdx + 1) % CROP_LABELS.size]
        statusFlow.update { it.copy(cropRatio = next) }
        dispatchVideoToolCommand(command = "key", params = mapOf("val" to "crop"))
    }

    fun resetCrop() {
        statusFlow.update { it.copy(cropRatio = "Default") }
        dispatchVideoToolCommand(command = "crop_reset", params = emptyMap())
    }

    private fun mutatePlaybackMode(
        commandsProvider: (VlcStatus) -> List<String>,
        transform: (VlcStatus) -> VlcStatus
    ) {
        if (!isSimulatedMode()) {
            ignoreIncomingPlaybackModesUntilMs = clockMs() + PLAYBACK_MODE_SETTLE_COOLDOWN_MS
        }
        var commandsToSend: List<String> = emptyList()
        var latestEndAction: VlcEndActionState? = null
        statusFlow.update { current ->
            commandsToSend = commandsProvider(current)
            val updated = transform(current)
            val endAction = updated.endAction
            if (endAction.armed && endAction.mode != null) {
                val updatedEndAction = endAction.copy(
                    warning = DemoSimulationDefaults.endActionWarning(updated, endAction.mode)
                )
                latestEndAction = updatedEndAction
                updated.copy(endAction = updatedEndAction)
            } else {
                latestEndAction = null
                updated
            }
        }
        latestEndAction?.let(syncEndActionNotification)
        dispatchPlaybackModeCommands(commandsToSend)
    }

    private fun dispatchPlaybackModeCommands(commands: List<String>) {
        if (isSimulatedMode() || commands.isEmpty()) {
            ignoreIncomingPlaybackModesUntilMs = 0L
            return
        }
        val mySeq = playbackModeSeq.incrementAndGet()
        pendingPlaybackModeOps.incrementAndGet()
        scope.launch {
            var latestFinalStatus: VlcStatus? = null
            var failed = false
            try {
                playbackModeMutex.withLock {
                    val profile = resolveDefaultProfile()
                    if (profile == null) {
                        failed = true
                        reportMissingProfile(commands.first())
                        return@withLock
                    }
                    val (devId, devName) = ensureDeviceIdentity()
                    for ((index, cmd) in commands.withIndex()) {
                        val result = mediaRepo.sendCommand(profile, cmd, emptyMap(), devId, devName)
                        val err = result.exceptionOrNull()
                        if (err != null) {
                            failed = true
                            reportVlcCommandFailure(cmd, profile, err)
                            return@withLock
                        }
                        if (index == commands.lastIndex) {
                            latestFinalStatus = result.getOrNull()
                        }
                    }
                }
            } finally {
                val isLatest = playbackModeSeq.get() == mySeq
                if (isLatest) {
                    ignoreIncomingPlaybackModesUntilMs = if (failed) {
                        0L
                    } else {
                        clockMs() + PLAYBACK_MODE_SETTLE_COOLDOWN_MS
                    }
                }
                val remaining = pendingPlaybackModeOps.decrementAndGet().coerceAtLeast(0)
                if (remaining == 0 && isLatest) {
                    latestFinalStatus?.let { returned ->
                        if (returned.errorMessage.isNullOrBlank() &&
                            (!isStreamActive() || !statusFlow.value.isConnected)
                        ) {
                            updateStatus(returned.copy(latencyMs = statusFlow.value.latencyMs))
                        }
                    }
                }
            }
        }
    }

    private fun dispatchVideoToolCommand(command: String, params: Map<String, String>) {
        if (isSimulatedMode()) return
        val mySeq = videoToolsSeq.incrementAndGet()
        pendingVideoToolsOps.incrementAndGet()
        scope.launch {
            try {
                videoToolsMutex.withLock {
                    val profile = resolveDefaultProfile()
                    if (profile == null) {
                        reportMissingProfile(command)
                        return@withLock
                    }
                    val (devId, devName) = ensureDeviceIdentity()
                    mediaRepo.sendCommand(profile, command, params, devId, devName)
                        .onSuccess { returnedStatus ->
                            if (returnedStatus.errorMessage.isNullOrBlank() && videoToolsSeq.get() == mySeq) {
                                updateStatus(returnedStatus.copy(latencyMs = statusFlow.value.latencyMs))
                            }
                        }
                        .onFailure { err -> reportVlcCommandFailure(command, profile, err) }
                }
            } finally {
                if (pendingVideoToolsOps.decrementAndGet() < 0) {
                    pendingVideoToolsOps.set(0)
                }
            }
        }
    }

    private companion object {
        const val PLAYBACK_MODE_SETTLE_COOLDOWN_MS = 1200L
        val ASPECT_PRESETS = listOf("default", "16:9", "4:3", "16:10", "221:100", "1:1")
        val CROP_LABELS = listOf("Default", "16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "5:4", "1:1")
    }
}
