package satti.ibraheem.data

import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.service.VlcMediaReceiver

internal class VlcTransportActions(
    private val host: VlcSessionHost,
    private val simulationController: VlcSimulationController,
    private val commandDispatcher: VlcCommandDispatcher,
    private val volumeSynchronizer: VlcVolumeSynchronizer,
    private val notificationSync: VlcNotificationSync,
    private val ensureTickerState: () -> Unit
) {
    @Volatile
    private var ignoreIncomingPlayStateUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingSeekUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingFullscreenUntilMs: Long = 0L

    @Volatile
    private var ignoreIncomingRateUntilMs: Long = 0L

    fun resetCooldowns() {
        ignoreIncomingPlayStateUntilMs = 0L
        ignoreIncomingSeekUntilMs = 0L
        ignoreIncomingFullscreenUntilMs = 0L
        ignoreIncomingRateUntilMs = 0L
    }

    fun markSeekCooldown() {
        ignoreIncomingSeekUntilMs = host.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
    }

    fun clearRateCooldown() {
        ignoreIncomingRateUntilMs = 0L
    }

    fun shouldKeepPendingPlayState(incoming: VlcStatus): Boolean =
        isWithinCooldown(ignoreIncomingPlayStateUntilMs, incoming) { ignoreIncomingPlayStateUntilMs = 0L }

    fun shouldKeepPendingSeek(incoming: VlcStatus): Boolean =
        isWithinCooldown(ignoreIncomingSeekUntilMs, incoming) { ignoreIncomingSeekUntilMs = 0L }

    fun shouldKeepPendingFullscreen(incoming: VlcStatus): Boolean =
        isWithinCooldown(ignoreIncomingFullscreenUntilMs, incoming) { ignoreIncomingFullscreenUntilMs = 0L }

    fun shouldKeepPendingRate(incoming: VlcStatus): Boolean =
        isWithinCooldown(ignoreIncomingRateUntilMs, incoming) { ignoreIncomingRateUntilMs = 0L }

    private inline fun isWithinCooldown(
        untilMs: Long,
        incoming: VlcStatus,
        clear: () -> Unit
    ): Boolean {
        if (!incoming.isConnected) return false
        if (host.clockMs() < untilMs) return true
        clear()
        return false
    }

    fun dispatchNotificationAction(action: String, seekSeconds: Int, onComplete: () -> Unit) {
        when (action) {
            VlcMediaReceiver.ACTION_PLAY_PAUSE -> togglePlayPauseInternal(onComplete)
            VlcMediaReceiver.ACTION_PREV -> previousInternal(onComplete)
            VlcMediaReceiver.ACTION_NEXT -> nextInternal(onComplete)
            VlcMediaReceiver.ACTION_SEEK_BACK -> seekDeltaInternal(-seekSeconds, onComplete)
            VlcMediaReceiver.ACTION_SEEK_FWD -> seekDeltaInternal(seekSeconds, onComplete)
            else -> onComplete()
        }
    }

    fun togglePlayPause() = togglePlayPauseInternal(null)

    private fun togglePlayPauseInternal(onComplete: (() -> Unit)?) {
        if (!host.isSimulatedMode) {
            ignoreIncomingPlayStateUntilMs = host.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        host.mutateStatus {
            val next = if (it.state == PlaybackState.PLAYING) PlaybackState.PAUSED else PlaybackState.PLAYING
            it.copy(state = next)
        }
        ensureTickerState()
        notificationSync.syncNotification()
        commandDispatcher.dispatchVlcCommand("pl_pause", onComplete = onComplete)
    }

    fun stop() {
        if (!host.isSimulatedMode) {
            val until = host.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
            ignoreIncomingPlayStateUntilMs = until
            ignoreIncomingSeekUntilMs = until
        }
        host.mutateStatus { it.copy(state = PlaybackState.STOPPED, timeSeconds = 0, positionPercent = 0f) }
        ensureTickerState()
        notificationSync.clearMediaNotification()
        commandDispatcher.dispatchVlcCommand("pl_stop")
    }

    fun next() = nextInternal(null)

    private fun nextInternal(onComplete: (() -> Unit)?) {
        if (host.isSimulatedMode) {
            simulationController.nextTrack()
            onComplete?.invoke()
            return
        }
        commandDispatcher.dispatchVlcCommand("pl_next", onComplete = onComplete)
    }

    fun previous() = previousInternal(null)

    private fun previousInternal(onComplete: (() -> Unit)?) {
        if (host.isSimulatedMode) {
            simulationController.previousTrack()
            onComplete?.invoke()
            return
        }
        commandDispatcher.dispatchVlcCommand("pl_previous", onComplete = onComplete)
    }

    fun seekDelta(deltaSeconds: Int) = seekDeltaInternal(deltaSeconds, null)

    private fun seekDeltaInternal(deltaSeconds: Int, onComplete: (() -> Unit)?) {
        if (!host.isSimulatedMode) {
            ignoreIncomingSeekUntilMs = host.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        host.mutateStatus {
            val total = it.lengthSeconds
            val target = (it.timeSeconds + deltaSeconds).coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
            it.copy(timeSeconds = target, positionPercent = if (total > 0) target.toFloat() / total else 0f)
        }
        notificationSync.syncNotification()
        val param = if (deltaSeconds >= 0) "+${deltaSeconds}s" else "${deltaSeconds}s"
        commandDispatcher.dispatchVlcCommand("seek", mapOf("val" to param), onComplete = onComplete)
    }

    private fun applyLocalSeek(targetSeconds: Long, fraction: Float) {
        if (!host.isSimulatedMode) {
            ignoreIncomingSeekUntilMs = host.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        host.mutateStatus { it.copy(timeSeconds = targetSeconds, positionPercent = fraction) }
        notificationSync.syncNotification()
        commandDispatcher.dispatchVlcCommand("seek", mapOf("val" to targetSeconds.toString()))
    }

    fun seekPosition(fraction: Float) {
        val total = host.currentStatus.lengthSeconds
        applyLocalSeek((fraction * total).toLong().coerceIn(0L, total), fraction)
    }

    fun seekToSeconds(seconds: Long) {
        val total = host.currentStatus.lengthSeconds
        val target = seconds.coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
        applyLocalSeek(target, if (total > 0) target.toFloat() / total.toFloat() else 0f)
    }

    fun setVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        val rawVlcVolume = VlcStatus.percentToRawVolume(clamped)
        host.mutateStatus { it.copy(volumePercent = clamped, volume = rawVlcVolume) }
        volumeSynchronizer.setVolume(clamped, rawVlcVolume, host.isSimulatedMode)
    }

    fun stepVolume(deltaPercent: Int) = setVolume((host.currentStatus.volumePercent + deltaPercent).coerceIn(0, 200))

    fun toggleFullscreen() {
        if (!host.isSimulatedMode) {
            ignoreIncomingFullscreenUntilMs = host.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        host.mutateStatus { it.copy(isFullscreen = !it.isFullscreen) }
        commandDispatcher.dispatchVlcCommand("fullscreen")
    }

    fun setPlaybackRate(rate: Float) {
        if (!host.isSimulatedMode) {
            ignoreIncomingRateUntilMs = host.clockMs() + TRANSPORT_SETTLE_COOLDOWN_MS
        }
        host.mutateStatus { it.copy(playbackRate = rate) }
        notificationSync.syncNotification()
        commandDispatcher.dispatchVlcCommand("rate", mapOf("val" to rate.toString()))
    }

    private companion object {
        const val TRANSPORT_SETTLE_COOLDOWN_MS = 850L
    }
}
