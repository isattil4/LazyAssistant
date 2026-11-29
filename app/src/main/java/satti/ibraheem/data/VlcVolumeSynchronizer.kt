package satti.ibraheem.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.VlcStatus

/**
 * Coordinates debounced VLC volume dispatch and guards against stale SSE/poll snapshots
 * reverting the UI volume slider immediately after a drag release or rapid key taps.
 */
internal class VlcVolumeSynchronizer(
    private val scope: CoroutineScope,
    private val mediaRepo: VlcMediaRepository,
    private val resolveDefaultProfile: suspend () -> PcProfile?,
    private val ensureDeviceIdentity: suspend () -> Pair<String, String>,
    private val isStreamActive: () -> Boolean,
    private val currentStatus: () -> VlcStatus,
    private val reportMissingProfile: (String) -> Unit,
    private val reportCommandFailure: (String, PcProfile, Throwable) -> Unit,
    private val applyReturnedStatus: (VlcStatus) -> Unit,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val mutex = Mutex()
    private val dispatchedSeq = AtomicLong(0L)
    private val completedSeq = AtomicLong(0L)

    @Volatile
    private var pendingTargetVolumePercent: Int? = null

    @Volatile
    private var ignoreIncomingVolumeUntilMs: Long = 0L

    private var dispatchJob: Job? = null

    fun setVolume(clampedPercent: Int, rawVlcVolume: Int, isSimulatedMode: Boolean) {
        pendingTargetVolumePercent = clampedPercent
        ignoreIncomingVolumeUntilMs = clockMs() + VOLUME_SETTLE_COOLDOWN_MS
        if (isSimulatedMode) {
            pendingTargetVolumePercent = null
            ignoreIncomingVolumeUntilMs = 0L
            return
        }

        val mySeq = dispatchedSeq.incrementAndGet()
        dispatchJob?.cancel()
        dispatchJob = scope.launch {
            delay(VOLUME_DEBOUNCE_MS)
            var latestReturned: VlcStatus? = null
            mutex.withLock {
                if (dispatchedSeq.get() != mySeq) return@withLock
                val profile = resolveDefaultProfile()
                if (profile == null) {
                    completedSeq.set(mySeq)
                    reportMissingProfile("volume")
                    return@withLock
                }
                val (devId, devName) = ensureDeviceIdentity()
                mediaRepo.sendCommand(
                    profile = profile,
                    command = "volume",
                    params = mapOf("val" to rawVlcVolume.toString()),
                    deviceId = devId,
                    deviceName = devName
                ).onSuccess { returnedStatus ->
                    latestReturned = returnedStatus
                }.onFailure { err ->
                    reportCommandFailure("volume", profile, err)
                }
                if (dispatchedSeq.get() == mySeq) {
                    ignoreIncomingVolumeUntilMs = clockMs() + VOLUME_SETTLE_COOLDOWN_MS
                    completedSeq.set(mySeq)
                }
            }
            if (dispatchedSeq.get() == mySeq) {
                latestReturned?.let { returned ->
                    if (returned.errorMessage.isNullOrBlank() &&
                        (!isStreamActive() || !currentStatus().isConnected)
                    ) {
                        applyReturnedStatus(returned.copy(latencyMs = currentStatus().latencyMs))
                    }
                }
            }
        }
    }

    fun shouldKeepPendingVolume(incoming: VlcStatus): Boolean {
        if (!incoming.isConnected) return false
        val target = pendingTargetVolumePercent
        val inFlight = dispatchedSeq.get() != completedSeq.get()
        if (target != null && !inFlight && incoming.volumePercent == target) {
            pendingTargetVolumePercent = null
            ignoreIncomingVolumeUntilMs = 0L
            return false
        }
        if (inFlight || clockMs() < ignoreIncomingVolumeUntilMs) {
            return true
        }
        pendingTargetVolumePercent = null
        ignoreIncomingVolumeUntilMs = 0L
        return false
    }

    fun reset() {
        dispatchJob?.cancel()
        dispatchJob = null
        pendingTargetVolumePercent = null
        ignoreIncomingVolumeUntilMs = 0L
        completedSeq.set(dispatchedSeq.get())
    }

    companion object {
        internal const val VOLUME_DEBOUNCE_MS = 140L
        internal const val VOLUME_SETTLE_COOLDOWN_MS = 850L
    }
}
