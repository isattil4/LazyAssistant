package satti.ibraheem.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    private data class QueuedCommandBatch(
        val seq: Long,
        val commands: List<Pair<String, Map<String, String>>>
    )

    private data class QueuedSingleCommand(
        val seq: Long,
        val command: String,
        val params: Map<String, String>
    )

    private val videoToolsChannel = Channel<QueuedSingleCommand>(Channel.UNLIMITED)
    private val videoToolsSeq = AtomicLong(0L)
    private val pendingVideoToolsOps = AtomicInteger(0)
    private val playbackModeChannel = Channel<QueuedCommandBatch>(Channel.UNLIMITED)
    private val playbackModeSeq = AtomicLong(0L)
    private val pendingPlaybackModeOps = AtomicInteger(0)
    private val subtitleScaleChannel = Channel<QueuedSingleCommand>(Channel.UNLIMITED)
    private val subtitleScaleSeq = AtomicLong(0L)
    private val pendingSubtitleScaleOps = AtomicInteger(0)
    private val pendingSubtitleStepCount = AtomicInteger(0)
    private var subtitleScaleDebounceJob: Job? = null

    init {
        scope.launch {
            for (batch in playbackModeChannel) {
                executePlaybackModeBatch(batch)
            }
        }
        scope.launch {
            for (op in subtitleScaleChannel) {
                executeSubtitleScaleOp(op)
            }
        }
        scope.launch {
            for (op in videoToolsChannel) {
                executeVideoToolOp(op)
            }
        }
    }

    @Volatile
    private var pendingSubtitleLastDelta: Int = 0

    @Volatile
    private var supportsAtomicRepeatMode: Boolean = false

    @Volatile
    private var ignoreIncomingPlaybackModesUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingVideoToolsUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingSubtitleScaleUntilMs: Long = 0L

    fun setSupportsAtomicRepeatMode(supported: Boolean) {
        supportsAtomicRepeatMode = supported
    }

    fun shouldKeepPendingVideoTools(incoming: VlcStatus): Boolean {
        if (!incoming.isConnected) return false
        if (pendingVideoToolsOps.get() > 0 || clockMs() < ignoreIncomingVideoToolsUntilMs) {
            return true
        }
        ignoreIncomingVideoToolsUntilMs = 0L
        return false
    }

    fun shouldKeepPendingPlaybackModes(incoming: VlcStatus): Boolean {
        if (!incoming.isConnected) return false
        if (pendingPlaybackModeOps.get() > 0 || clockMs() < ignoreIncomingPlaybackModesUntilMs) {
            return true
        }
        ignoreIncomingPlaybackModesUntilMs = 0L
        return false
    }

    fun shouldKeepPendingSubtitleScale(incoming: VlcStatus): Boolean {
        if (!incoming.isConnected) return false
        if (subtitleScaleDebounceJob?.isActive == true ||
            pendingSubtitleStepCount.get() > 0 ||
            pendingSubtitleScaleOps.get() > 0 ||
            clockMs() < ignoreIncomingSubtitleScaleUntilMs
        ) {
            return true
        }
        ignoreIncomingSubtitleScaleUntilMs = 0L
        return false
    }

    fun resetPendingStates() {
        ignoreIncomingPlaybackModesUntilMs = 0L
        ignoreIncomingVideoToolsUntilMs = 0L
        ignoreIncomingSubtitleScaleUntilMs = 0L
        cancelPendingSubtitleDebounce()
    }

    private fun cancelPendingSubtitleDebounce() {
        subtitleScaleDebounceJob?.cancel()
        subtitleScaleDebounceJob = null
        pendingSubtitleStepCount.set(0)
    }

    fun toggleShuffle() {
        mutatePlaybackMode(
            commandsProvider = { listOf("pl_random" to emptyMap()) },
            transform = { current -> current.copy(shuffleEnabled = !current.shuffleEnabled) }
        )
    }

    fun cycleRepeatMode() {
        mutatePlaybackMode(
            commandsProvider = { current ->
                val nextMode = current.repeatMode.next()
                if (supportsAtomicRepeatMode) {
                    val modeVal = when (nextMode) {
                        VlcRepeatMode.OFF -> "off"
                        VlcRepeatMode.LOOP_QUEUE -> "queue"
                        VlcRepeatMode.LOOP_ONE -> "one"
                    }
                    listOf("repeat_mode" to mapOf("val" to modeVal))
                } else {
                    when (current.repeatMode) {
                        VlcRepeatMode.OFF -> listOf("pl_loop" to emptyMap())
                        VlcRepeatMode.LOOP_QUEUE -> listOf("pl_loop" to emptyMap(), "pl_repeat" to emptyMap())
                        VlcRepeatMode.LOOP_ONE -> if (current.loopEnabled) {
                            listOf("pl_repeat" to emptyMap(), "pl_loop" to emptyMap())
                        } else {
                            listOf("pl_repeat" to emptyMap())
                        }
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
        cancelPendingSubtitleDebounce()
        statusFlow.update {
            it.copy(subtitleScalePercent = clamped, hasReportedSubtitleScale = true)
        }
        if (isSimulatedMode()) {
            ignoreIncomingSubtitleScaleUntilMs = 0L
            return
        }
        ignoreIncomingSubtitleScaleUntilMs = clockMs() + SHORT_SETTLE_COOLDOWN_MS
        enqueueSubtitleScaleCommand("subtitle_scale", mapOf("val" to clamped.toString()))
    }

    fun stepSubtitleScale(deltaPercent: Int) {
        val next = (statusFlow.value.subtitleScalePercent + deltaPercent).coerceIn(10, 500)
        statusFlow.update {
            it.copy(subtitleScalePercent = next, hasReportedSubtitleScale = true)
        }
        if (isSimulatedMode()) {
            cancelPendingSubtitleDebounce()
            ignoreIncomingSubtitleScaleUntilMs = 0L
            return
        }
        ignoreIncomingSubtitleScaleUntilMs = clockMs() + SUBTITLE_SCALE_DEBOUNCE_MS + SHORT_SETTLE_COOLDOWN_MS
        pendingSubtitleStepCount.incrementAndGet()
        pendingSubtitleLastDelta = deltaPercent
        subtitleScaleDebounceJob?.cancel()
        subtitleScaleDebounceJob = scope.launch {
            delay(SUBTITLE_SCALE_DEBOUNCE_MS)
            val steps = pendingSubtitleStepCount.getAndSet(0)
            if (steps <= 0) return@launch
            if (steps == 1) {
                val hotkey = if (pendingSubtitleLastDelta >= 0) {
                    "subtitle-text-scale-up"
                } else {
                    "subtitle-text-scale-down"
                }
                enqueueSubtitleScaleCommand("key", mapOf("val" to hotkey))
            } else {
                val targetScale = statusFlow.value.subtitleScalePercent.coerceIn(10, 500)
                enqueueSubtitleScaleCommand("subtitle_scale", mapOf("val" to targetScale.toString()))
            }
        }
    }

    fun resetSubtitleScale() {
        cancelPendingSubtitleDebounce()
        statusFlow.update { it.copy(subtitleScalePercent = 100, hasReportedSubtitleScale = true) }
        if (isSimulatedMode()) {
            ignoreIncomingSubtitleScaleUntilMs = 0L
            return
        }
        ignoreIncomingSubtitleScaleUntilMs = clockMs() + SHORT_SETTLE_COOLDOWN_MS
        enqueueSubtitleScaleCommand("key", mapOf("val" to "subtitle-text-scale-normal"))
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
        commandsProvider: (VlcStatus) -> List<Pair<String, Map<String, String>>>,
        transform: (VlcStatus) -> VlcStatus
    ) {
        if (!isSimulatedMode()) {
            ignoreIncomingPlaybackModesUntilMs = clockMs() + PLAYBACK_MODE_SETTLE_COOLDOWN_MS
        }
        var commandsToSend: List<Pair<String, Map<String, String>>> = emptyList()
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

    private fun dispatchPlaybackModeCommands(commands: List<Pair<String, Map<String, String>>>) {
        if (isSimulatedMode() || commands.isEmpty()) {
            ignoreIncomingPlaybackModesUntilMs = 0L
            return
        }
        val mySeq = playbackModeSeq.incrementAndGet()
        pendingPlaybackModeOps.incrementAndGet()
        playbackModeChannel.trySend(QueuedCommandBatch(mySeq, commands))
    }

    private suspend fun executePlaybackModeBatch(batch: QueuedCommandBatch) {
        var latestFinalStatus: VlcStatus? = null
        var failed = false
        try {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                failed = true
                reportMissingProfile(batch.commands.first().first)
                return
            }
            val (devId, devName) = ensureDeviceIdentity()
            for ((index, entry) in batch.commands.withIndex()) {
                val (cmd, params) = entry
                val result = mediaRepo.sendCommand(profile, cmd, params, devId, devName)
                val err = result.exceptionOrNull()
                if (err != null) {
                    failed = true
                    reportVlcCommandFailure(cmd, profile, err)
                    return
                }
                if (index == batch.commands.lastIndex) {
                    latestFinalStatus = result.getOrNull()
                }
            }
        } finally {
            val isLatest = playbackModeSeq.get() == batch.seq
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

    private fun enqueueSubtitleScaleCommand(command: String, params: Map<String, String>) {
        val mySeq = subtitleScaleSeq.incrementAndGet()
        pendingSubtitleScaleOps.incrementAndGet()
        subtitleScaleChannel.trySend(QueuedSingleCommand(mySeq, command, params))
    }

    private suspend fun executeSubtitleScaleOp(op: QueuedSingleCommand) = executeSingleToolOp(
        op = op,
        seqCounter = subtitleScaleSeq,
        pendingCounter = pendingSubtitleScaleOps,
        setCooldown = { ignoreIncomingSubtitleScaleUntilMs = it }
    )

    private fun dispatchVideoToolCommand(command: String, params: Map<String, String>) {
        if (isSimulatedMode()) {
            ignoreIncomingVideoToolsUntilMs = 0L
            return
        }
        ignoreIncomingVideoToolsUntilMs = clockMs() + SHORT_SETTLE_COOLDOWN_MS
        val mySeq = videoToolsSeq.incrementAndGet()
        pendingVideoToolsOps.incrementAndGet()
        videoToolsChannel.trySend(QueuedSingleCommand(mySeq, command, params))
    }

    private suspend fun executeVideoToolOp(op: QueuedSingleCommand) = executeSingleToolOp(
        op = op,
        seqCounter = videoToolsSeq,
        pendingCounter = pendingVideoToolsOps,
        setCooldown = { ignoreIncomingVideoToolsUntilMs = it }
    )

    private suspend fun executeSingleToolOp(
        op: QueuedSingleCommand,
        seqCounter: AtomicLong,
        pendingCounter: AtomicInteger,
        setCooldown: (Long) -> Unit
    ) {
        var failed = false
        var returnedStatus: VlcStatus? = null
        try {
            val profile = resolveDefaultProfile()
            if (profile == null) {
                failed = true
                reportMissingProfile(op.command)
                return
            }
            val (devId, devName) = ensureDeviceIdentity()
            mediaRepo.sendCommand(profile, op.command, op.params, devId, devName)
                .onSuccess { returnedStatus = it }
                .onFailure { err ->
                    failed = true
                    reportVlcCommandFailure(op.command, profile, err)
                }
        } finally {
            val isLatest = seqCounter.get() == op.seq
            if (isLatest) {
                setCooldown(if (failed) 0L else clockMs() + SHORT_SETTLE_COOLDOWN_MS)
            }
            val remaining = pendingCounter.decrementAndGet().coerceAtLeast(0)
            if (remaining == 0 && isLatest) {
                returnedStatus?.let { returned ->
                    if (returned.errorMessage.isNullOrBlank() &&
                        (!isStreamActive() || !statusFlow.value.isConnected)
                    ) {
                        updateStatus(returned.copy(latencyMs = statusFlow.value.latencyMs))
                    }
                }
            }
        }
    }

    private companion object {
        const val PLAYBACK_MODE_SETTLE_COOLDOWN_MS = 1200L
        const val SHORT_SETTLE_COOLDOWN_MS = 850L
        const val SUBTITLE_SCALE_DEBOUNCE_MS = 140L
        val ASPECT_PRESETS = listOf("default", "16:9", "4:3", "16:10", "221:100", "1:1")
        val CROP_LABELS = listOf("Default", "16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "5:4", "1:1")
    }
}
