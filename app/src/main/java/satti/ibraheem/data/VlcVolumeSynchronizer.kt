package satti.ibraheem.data

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import satti.ibraheem.model.VlcStatus
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates debounced VLC volume dispatch and guards against stale SSE/poll snapshots
 * reverting the UI volume slider immediately after a drag release or rapid key taps.
 */
internal class VlcVolumeSynchronizer(
    private val host: VlcSessionHost
) {
    private val mutex = Mutex()
    private val dispatchedSeq = AtomicLong(0L)
    private val completedSeq = AtomicLong(0L)

    @Volatile
    private var ignoreIncomingVolumeUntilMs: Long = 0L

    private var dispatchJob: Job? = null

    fun setVolume(clampedPercent: Int, rawVlcVolume: Int, isSimulatedMode: Boolean) {
        ignoreIncomingVolumeUntilMs = host.clockMs() + VOLUME_SETTLE_COOLDOWN_MS
        if (isSimulatedMode) {
            ignoreIncomingVolumeUntilMs = 0L
            return
        }

        val mySeq = dispatchedSeq.incrementAndGet()
        dispatchJob?.cancel()
        dispatchJob = host.scope.launch {
            delay(VOLUME_DEBOUNCE_MS)
            var latestReturned: VlcStatus? = null
            mutex.withLock {
                if (dispatchedSeq.get() != mySeq) return@withLock
                val profile = host.resolveDefaultProfile()
                if (profile == null) {
                    completedSeq.set(mySeq)
                    host.reportMissingProfile("volume")
                    return@withLock
                }
                val (devId, devName) = host.ensureDeviceIdentity()
                host.mediaRepo.sendCommand(
                    profile = profile,
                    command = "volume",
                    params = mapOf("val" to rawVlcVolume.toString()),
                    deviceId = devId,
                    deviceName = devName
                ).onSuccess { returnedStatus ->
                    latestReturned = returnedStatus
                }.onFailure { err ->
                    host.reportVlcCommandFailure("volume", profile, err)
                }
                if (dispatchedSeq.get() == mySeq) {
                    ignoreIncomingVolumeUntilMs = host.clockMs() + VOLUME_SETTLE_COOLDOWN_MS
                    completedSeq.set(mySeq)
                }
            }
            if (dispatchedSeq.get() == mySeq) {
                latestReturned?.let { returned ->
                    if (returned.errorMessage.isNullOrBlank() &&
                        (!host.isStreamActive || !host.currentStatus.isConnected)
                    ) {
                        host.updateStatus(returned.copy(latencyMs = host.currentStatus.latencyMs))
                    }
                }
            }
        }
    }

    fun isDispatchPending(): Boolean = dispatchedSeq.get() != completedSeq.get()

    fun shouldKeepPendingVolume(incoming: VlcStatus): Boolean {
        if (!incoming.isConnected) return false
        if (dispatchedSeq.get() != completedSeq.get() || host.clockMs() < ignoreIncomingVolumeUntilMs) {
            return true
        }
        ignoreIncomingVolumeUntilMs = 0L
        return false
    }

    fun reset() {
        dispatchJob?.cancel()
        dispatchJob = null
        ignoreIncomingVolumeUntilMs = 0L
        completedSeq.set(dispatchedSeq.get())
    }

    companion object {
        internal const val VOLUME_DEBOUNCE_MS = 140L
        internal const val VOLUME_SETTLE_COOLDOWN_MS = 850L
    }
}
