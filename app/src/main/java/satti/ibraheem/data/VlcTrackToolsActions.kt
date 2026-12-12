package satti.ibraheem.data

import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcRepeatMode
import satti.ibraheem.model.VlcStatus
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal class VlcTrackToolsActions(
    private val host: VlcSessionHost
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
        host.scope.launch {
            for (batch in playbackModeChannel) {
                executePlaybackModeBatch(batch)
            }
        }
        host.scope.launch {
            for (op in subtitleScaleChannel) {
                executeSubtitleScaleOp(op)
            }
        }
        host.scope.launch {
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
        if (pendingVideoToolsOps.get() > 0 || host.clockMs() < ignoreIncomingVideoToolsUntilMs) {
            return true
        }
        ignoreIncomingVideoToolsUntilMs = 0L
        return false
    }

    fun shouldKeepPendingPlaybackModes(incoming: VlcStatus): Boolean {
        if (!incoming.isConnected) return false
        if (pendingPlaybackModeOps.get() > 0 || host.clockMs() < ignoreIncomingPlaybackModesUntilMs) {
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
            host.clockMs() < ignoreIncomingSubtitleScaleUntilMs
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

    fun close() {
        resetPendingStates()
        playbackModeChannel.close()
        subtitleScaleChannel.close()
        videoToolsChannel.close()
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
        host.mutateStatus { current ->
            current.copy(
                currentAudioTrackId = trackId,
                hasReportedAudioTrack = true,
                audioTracks = current.audioTracks.map { it.copy(isSelected = it.id == trackId) }
            )
        }
        if (host.isSimulatedMode) return

        host.dispatchVlcCommand("audio_track", mapOf("val" to trackId.toString()), true) { profile ->
            host.refreshStatusAfterCommand(profile, 150L, false, true)
        }
    }

    fun setSubtitleTrack(trackId: Int) {
        host.mutateStatus { current ->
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
        if (host.isSimulatedMode) return

        host.dispatchVlcCommand("subtitle_track", mapOf("val" to trackId.toString()), true) { profile ->
            host.refreshStatusAfterCommand(profile, 150L, false, true)
        }
    }

    fun setSubtitleScale(scalePercent: Int) {
        val clamped = scalePercent.coerceIn(10, 500)
        cancelPendingSubtitleDebounce()
        host.mutateStatus {
            it.copy(subtitleScalePercent = clamped, hasReportedSubtitleScale = true)
        }
        if (host.isSimulatedMode) {
            ignoreIncomingSubtitleScaleUntilMs = 0L
            return
        }
        ignoreIncomingSubtitleScaleUntilMs = host.clockMs() + SHORT_SETTLE_COOLDOWN_MS
        enqueueSubtitleScaleCommand("subtitle_scale", mapOf("val" to clamped.toString()))
    }

    fun stepSubtitleScale(deltaPercent: Int) {
        val next = (host.currentStatus.subtitleScalePercent + deltaPercent).coerceIn(10, 500)
        host.mutateStatus {
            it.copy(subtitleScalePercent = next, hasReportedSubtitleScale = true)
        }
        if (host.isSimulatedMode) {
            cancelPendingSubtitleDebounce()
            ignoreIncomingSubtitleScaleUntilMs = 0L
            return
        }
        ignoreIncomingSubtitleScaleUntilMs = host.clockMs() + SUBTITLE_SCALE_DEBOUNCE_MS + SHORT_SETTLE_COOLDOWN_MS
        pendingSubtitleStepCount.incrementAndGet()
        pendingSubtitleLastDelta = deltaPercent
        subtitleScaleDebounceJob?.cancel()
        subtitleScaleDebounceJob = host.scope.launch {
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
                val targetScale = host.currentStatus.subtitleScalePercent.coerceIn(10, 500)
                enqueueSubtitleScaleCommand("subtitle_scale", mapOf("val" to targetScale.toString()))
            }
        }
    }

    fun resetSubtitleScale() {
        cancelPendingSubtitleDebounce()
        host.mutateStatus { it.copy(subtitleScalePercent = 100, hasReportedSubtitleScale = true) }
        if (host.isSimulatedMode) {
            ignoreIncomingSubtitleScaleUntilMs = 0L
            return
        }
        ignoreIncomingSubtitleScaleUntilMs = host.clockMs() + SHORT_SETTLE_COOLDOWN_MS
        enqueueSubtitleScaleCommand("key", mapOf("val" to "subtitle-text-scale-normal"))
    }

    fun setAspectRatio(ratio: String) {
        val normalized = VlcStatus.normalizeAspectRatio(ratio)
        host.mutateStatus { it.copy(aspectRatio = normalized) }
        dispatchVideoToolCommand(command = "aspectratio", params = mapOf("val" to normalized))
    }

    fun cycleAspectRatio() {
        val currIdx = ASPECT_PRESETS.indexOfFirst {
            it.equals(host.currentStatus.aspectRatio, ignoreCase = true)
        }
        setAspectRatio(ASPECT_PRESETS[(currIdx + 1) % ASPECT_PRESETS.size])
    }

    fun cycleCrop() {
        val currIdx = CROP_LABELS.indexOfFirst {
            it.equals(host.currentStatus.cropRatio, ignoreCase = true)
        }
        val next = CROP_LABELS[(currIdx + 1) % CROP_LABELS.size]
        host.mutateStatus { it.copy(cropRatio = next) }
        dispatchVideoToolCommand(command = "key", params = mapOf("val" to "crop"))
    }

    fun resetCrop() {
        host.mutateStatus { it.copy(cropRatio = "Default") }
        dispatchVideoToolCommand(command = "crop_reset", params = emptyMap())
    }

    private fun mutatePlaybackMode(
        commandsProvider: (VlcStatus) -> List<Pair<String, Map<String, String>>>,
        transform: (VlcStatus) -> VlcStatus
    ) {
        if (!host.isSimulatedMode) {
            ignoreIncomingPlaybackModesUntilMs = host.clockMs() + PLAYBACK_MODE_SETTLE_COOLDOWN_MS
        }
        var commandsToSend: List<Pair<String, Map<String, String>>> = emptyList()
        var latestEndAction: VlcEndActionState? = null
        host.mutateStatus { current ->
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
        latestEndAction?.let(host::syncEndActionNotification)
        dispatchPlaybackModeCommands(commandsToSend)
    }

    private fun dispatchPlaybackModeCommands(commands: List<Pair<String, Map<String, String>>>) {
        if (host.isSimulatedMode || commands.isEmpty()) {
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
            val profile = host.resolveDefaultProfile()
            if (profile == null) {
                failed = true
                host.reportMissingProfile(batch.commands.first().first)
                return
            }
            val (devId, devName) = host.ensureDeviceIdentity()
            for ((index, entry) in batch.commands.withIndex()) {
                val (cmd, params) = entry
                val result = host.mediaRepo.sendCommand(profile, cmd, params, devId, devName)
                val err = result.exceptionOrNull()
                if (err != null) {
                    failed = true
                    host.reportVlcCommandFailure(cmd, profile, err)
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
                    host.clockMs() + PLAYBACK_MODE_SETTLE_COOLDOWN_MS
                }
            }
            val remaining = pendingPlaybackModeOps.decrementAndGet().coerceAtLeast(0)
            if (remaining == 0 && isLatest) {
                latestFinalStatus?.let { returned ->
                    if (returned.errorMessage.isNullOrBlank() &&
                        (!host.isStreamActive || !host.currentStatus.isConnected)
                    ) {
                        host.updateStatus(returned.copy(latencyMs = host.currentStatus.latencyMs))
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
        if (host.isSimulatedMode) {
            ignoreIncomingVideoToolsUntilMs = 0L
            return
        }
        ignoreIncomingVideoToolsUntilMs = host.clockMs() + SHORT_SETTLE_COOLDOWN_MS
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
            val profile = host.resolveDefaultProfile()
            if (profile == null) {
                failed = true
                host.reportMissingProfile(op.command)
                return
            }
            val (devId, devName) = host.ensureDeviceIdentity()
            host.mediaRepo.sendCommand(profile, op.command, op.params, devId, devName)
                .onSuccess { returnedStatus = it }
                .onFailure { err ->
                    failed = true
                    host.reportVlcCommandFailure(op.command, profile, err)
                }
        } finally {
            val isLatest = seqCounter.get() == op.seq
            if (isLatest) {
                setCooldown(if (failed) 0L else host.clockMs() + SHORT_SETTLE_COOLDOWN_MS)
            }
            val remaining = pendingCounter.decrementAndGet().coerceAtLeast(0)
            if (remaining == 0 && isLatest) {
                returnedStatus?.let { returned ->
                    if (returned.errorMessage.isNullOrBlank() &&
                        (!host.isStreamActive || !host.currentStatus.isConnected)
                    ) {
                        host.updateStatus(returned.copy(latencyMs = host.currentStatus.latencyMs))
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
