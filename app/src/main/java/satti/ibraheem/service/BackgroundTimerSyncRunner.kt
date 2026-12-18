package satti.ibraheem.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemBroadcastEvent
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.util.AppLogger

/**
 * Hybrid background sync engine combining:
 * 1) Real-time companion SSE event listening (/events) while the UI is backgrounded or closed
 * 2) Periodic and reconnect-triggered /status + /vlc/status reconciliation so remote
 *    cancellations are caught reliably even across Doze or brief Wi-Fi drops.
 */
internal class BackgroundTimerSyncRunner(
    private val powerScheduleRepo: PowerScheduleRepository,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val systemRepo: PcSystemRepository,
    private val vlcMediaRepo: VlcMediaRepository,
    private val resolveProfile: suspend () -> PcProfile?,
    private val resolveIdentity: suspend () -> Pair<String, String>,
    private val reconcileIntervalMs: Long = DEFAULT_RECONCILE_INTERVAL_MS
) {
    fun hasActiveLiveWork(): Boolean {
        val sched = powerScheduleRepo.scheduledState.value
        val hasPower = sched.secondsRemaining != null && !sched.isSimulated
        val hasVlcEnd = vlcPlaybackRepo.vlcStatus.value.endAction.armed && !vlcPlaybackRepo.isSimulatedMode
        return hasPower || hasVlcEnd
    }

    suspend fun runSyncLoop() = coroutineScope {
        val profile = resolveProfile() ?: return@coroutineScope
        val (devId, devName) = resolveIdentity()
        if (devId.isNotBlank()) {
            CompanionHttpHelper.setDefaultDeviceIdentity(devId, devName)
        }

        // Immediate catch-up check in case cancellation occurred during UI -> background handoff
        reconcileOnce(profile, devId, devName)
        if (!hasActiveLiveWork()) return@coroutineScope

        val sseJob = launch {
            var backoffMs = INITIAL_BACKOFF_MS
            while (isActive && hasActiveLiveWork()) {
                try {
                    systemRepo.streamSystemEvents(profile, devId, devName).collect { event ->
                        if (event.event == "stream_disconnected") {
                            return@collect
                        }
                        backoffMs = INITIAL_BACKOFF_MS
                        handleBackgroundEvent(event, profile, devId)
                    }
                    if (!hasActiveLiveWork()) break
                    reconcileOnce(profile, devId, devName)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Background SSE stream error: ${e.message}")
                    if (!hasActiveLiveWork()) break
                    reconcileOnce(profile, devId, devName)
                }
                if (!isActive || !hasActiveLiveWork()) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }

        val pollJob = launch {
            while (isActive && hasActiveLiveWork()) {
                delay(reconcileIntervalMs)
                if (!isActive || !hasActiveLiveWork()) break
                reconcileOnce(profile, devId, devName)
            }
        }

        while (isActive && hasActiveLiveWork()) {
            delay(500L)
        }
        sseJob.cancel()
        pollJob.cancel()
    }

    suspend fun triggerNetworkReconcile() {
        val profile = resolveProfile() ?: return
        val (devId, devName) = resolveIdentity()
        if (devId.isNotBlank()) {
            CompanionHttpHelper.setDefaultDeviceIdentity(devId, devName)
        }
        reconcileOnce(profile, devId, devName)
    }

    suspend fun reconcileOnce(
        profile: PcProfile,
        devId: String,
        devName: String
    ) {
        try {
            val statusResult = systemRepo.checkStatus(profile, devId, devName)
            if (statusResult.isOnline) {
                val canCancel = !statusResult.deviceRole.equals("guest", ignoreCase = true) && !profile.isGuest
                vlcPlaybackRepo.setCanCancelEndAction(canCancel)
                powerScheduleRepo.reconcileRemoteTimer(
                    action = statusResult.scheduledPowerAction,
                    secondsRemaining = statusResult.scheduledPowerSecondsRemaining,
                    profile = profile,
                    canCancel = canCancel
                )
            } else if (statusResult.isAuthRejected || statusResult.isRevoked) {
                clearAllRemoteTimers()
                return
            }

            if (vlcPlaybackRepo.vlcStatus.value.endAction.armed && !vlcPlaybackRepo.isSimulatedMode) {
                val vlcStatus = vlcMediaRepo.getStatus(profile, devId, devName)
                if (vlcStatus.isConnected) {
                    vlcPlaybackRepo.updateEndActionFromSystemEvent(vlcStatus.endAction)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Background /status reconcile error: ${e.message}")
        }
    }

    internal fun handleBackgroundEvent(
        event: SystemBroadcastEvent,
        profile: PcProfile,
        devId: String
    ) {
        if (event.event == "stream_disconnected") {
            return
        }
        if (event.event == "auth_rejected" || (event.event == "client_revoked" && event.targetDeviceId == devId)) {
            clearAllRemoteTimers()
            return
        }
        if (event.vlcEndAction != null) {
            vlcPlaybackRepo.updateEndActionFromSystemEvent(event.vlcEndAction)
        }
        if (event.event == "power_action" || event.event == "initial_state") {
            val canCancel = !profile.isGuest
            when (event.powerAction?.lowercase()) {
                "cancel" -> powerScheduleRepo.clearRemoteTimerIfActive()
                "shutdown" -> {
                    val delaySec = event.powerDelaySeconds ?: 0
                    if (delaySec > 0) {
                        powerScheduleRepo.reconcileRemoteTimer(PowerAction.SHUTDOWN, delaySec, profile, canCancel)
                    } else if (event.event == "initial_state") {
                        powerScheduleRepo.clearRemoteTimerIfActive()
                    }
                }
                "restart" -> {
                    val delaySec = event.powerDelaySeconds ?: 0
                    if (delaySec > 0) {
                        powerScheduleRepo.reconcileRemoteTimer(PowerAction.RESTART, delaySec, profile, canCancel)
                    } else if (event.event == "initial_state") {
                        powerScheduleRepo.clearRemoteTimerIfActive()
                    }
                }
                null -> if (event.event == "initial_state") {
                    powerScheduleRepo.clearRemoteTimerIfActive()
                }
            }
        }
    }

    private fun clearAllRemoteTimers() {
        powerScheduleRepo.clearRemoteTimerIfActive()
        if (vlcPlaybackRepo.vlcStatus.value.endAction.armed && !vlcPlaybackRepo.isSimulatedMode) {
            vlcPlaybackRepo.updateEndActionFromSystemEvent(VlcEndActionState(armed = false))
        }
    }

    companion object {
        private const val TAG = "PowerSyncRunner"
        const val DEFAULT_RECONCILE_INTERVAL_MS = 20_000L
        private const val INITIAL_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 15_000L
    }
}
