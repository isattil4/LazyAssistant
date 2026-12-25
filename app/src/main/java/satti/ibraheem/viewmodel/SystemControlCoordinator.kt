package satti.ibraheem.viewmodel

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction

internal class SystemControlCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val systemRepo: PcSystemRepository,
    private val powerScheduleRepo: PowerScheduleRepository,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val onIncrementStateVersion: () -> Unit,
    private val onHandleRejectionError: (String?) -> Unit,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerPowerHaptic: () -> Unit,
    private val onTriggerSliderTickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit,
    private val onWakeOnLanSent: () -> Unit = {}
) {
    private var volumeJob: Job? = null
    private var brightnessJob: Job? = null

    init {
        scope.launch {
            powerScheduleRepo.scheduledState.collectLatest { sched ->
                uiState.update {
                    it.copy(
                        scheduledShutdownSecondsRemaining = sched.secondsRemaining,
                        scheduledPowerAction = sched.action
                    )
                }
            }
        }
        scope.launch {
            uiState.map { it.deviceRole.equals("admin", ignoreCase = true) }
                .distinctUntilChanged()
                .collectLatest { isAdmin ->
                    powerScheduleRepo.setCanCancel(isAdmin)
                }
        }
    }

    private fun isAdminRole(): Boolean = uiState.value.deviceRole.equals("admin", ignoreCase = true)

    private fun rejectIfGuestVlcOnly(): Boolean {
        if (!uiState.value.isGuestSystemControlsLocked) return false
        onTriggerErrorHaptic()
        onShowNotification("Restricted: Guest access is limited to VLC controls by the PC admin", true)
        return true
    }

    private fun resolveEffectiveProfile(): PcProfile? {
        return uiState.value.selectedProfile
            ?: if (uiState.value.isSimulatedMode) DemoSimulationDefaults.demoProfile else null
    }

    fun executePowerAction(action: PowerAction, delayMinutes: Int = 0) {
        if (!isAdminRole()) {
            onTriggerErrorHaptic()
            onShowNotification("Admin permission required to execute PC power actions", true)
            return
        }
        val profile = resolveEffectiveProfile() ?: return
        val delaySec = delayMinutes * 60
        onTriggerPowerHaptic()

        scope.launch {
            uiState.update { it.copy(isExecutingAction = true) }

            if (uiState.value.isSimulatedMode) {
                delay(500)
                uiState.update { it.copy(isExecutingAction = false) }
                onTriggerSuccessHaptic()
                if (delaySec > 0) {
                    startShutdownTimer(action, delaySec)
                    onShowNotification("${action.title} scheduled in $delayMinutes minute(s) [Simulated]", false)
                } else {
                    onShowNotification("${action.title} executed successfully! [Simulated]", false)
                }
                return@launch
            }

            val result = systemRepo.executePowerAction(profile, action, delaySec)
            uiState.update { it.copy(isExecutingAction = false) }

            result.onSuccess { msg ->
                onTriggerSuccessHaptic()
                if (delaySec > 0) startShutdownTimer(action, delaySec)
                onShowNotification(msg, false)
            }.onFailure { err ->
                onTriggerErrorHaptic()
                onHandleRejectionError(err.message)
                onShowNotification(
                    "${action.title} failed: ${err.message ?: "Could not reach PC companion"}",
                    true
                )
            }
        }
    }

    fun replaceWithPowerAction(action: PowerAction, delayMinutes: Int = 0) {
        if (!isAdminRole()) {
            onTriggerErrorHaptic()
            onShowNotification("Admin permission required to execute PC power actions", true)
            return
        }
        val profile = resolveEffectiveProfile() ?: return
        val isSimulated = uiState.value.isSimulatedMode
        val shouldCancelVlcEnd = vlcPlaybackRepo.vlcStatus.value.endAction.armed
        val shouldCancelScheduled = powerScheduleRepo.scheduledState.value.secondsRemaining != null

        if (!shouldCancelVlcEnd && !shouldCancelScheduled) {
            executePowerAction(action, delayMinutes)
            return
        }

        scope.launch {
            uiState.update { it.copy(isExecutingAction = true) }
            if (shouldCancelVlcEnd) {
                val vlcCancelRes = vlcPlaybackRepo.cancelEndActionAndAwait()
                if (vlcCancelRes.isFailure) {
                    uiState.update { it.copy(isExecutingAction = false) }
                    onTriggerErrorHaptic()
                    val msg = vlcCancelRes.exceptionOrNull()?.message
                        ?: "Failed to cancel armed VLC finish action"
                    onHandleRejectionError(msg)
                    onShowNotification(msg, true)
                    return@launch
                }
            }
            if (shouldCancelScheduled) {
                val schedCancelRes = powerScheduleRepo.cancelFromUi(
                    profile = profile,
                    isSimulated = isSimulated,
                    canCancel = true
                )
                if (schedCancelRes.isFailure) {
                    uiState.update { it.copy(isExecutingAction = false) }
                    onTriggerErrorHaptic()
                    val msg = schedCancelRes.exceptionOrNull()?.message
                        ?: "Failed to cancel scheduled power action"
                    onHandleRejectionError(msg)
                    onShowNotification(msg, true)
                    return@launch
                }
            }
            executePowerAction(action, delayMinutes)
        }
    }

    fun cancelScheduledShutdown() {
        if (!isAdminRole()) {
            onTriggerErrorHaptic()
            onShowNotification("Admin permission required to cancel scheduled power actions", true)
            return
        }
        val profile = resolveEffectiveProfile() ?: return
        val isSimulated = uiState.value.isSimulatedMode
        onTriggerClickHaptic()

        scope.launch {
            val res = powerScheduleRepo.cancelFromUi(profile, isSimulated, canCancel = true)
            res.onSuccess { msg ->
                onTriggerSuccessHaptic()
                onShowNotification(msg, false)
            }.onFailure { err ->
                onTriggerErrorHaptic()
                onHandleRejectionError(err.message)
                onShowNotification("Cancel failed: ${err.message}", true)
            }
        }
    }

    fun syncScheduledTimerFromSse(action: PowerAction, delaySeconds: Int) {
        if (delaySeconds <= 0) {
            if (!uiState.value.isSimulatedMode) {
                powerScheduleRepo.clearRemoteTimerIfActive()
            }
            return
        }
        if (uiState.value.isSimulatedMode) {
            startShutdownTimer(action, delaySeconds)
        } else {
            powerScheduleRepo.reconcileRemoteTimer(
                action = action,
                secondsRemaining = delaySeconds,
                profile = resolveEffectiveProfile(),
                canCancel = isAdminRole()
            )
        }
    }

    fun clearRemoteTimer() {
        powerScheduleRepo.clearRemoteTimerIfActive()
    }

    fun clearLocalTimer() {
        powerScheduleRepo.clearLocalTimer()
    }

    private fun startShutdownTimer(action: PowerAction, initialSeconds: Int) {
        val profile = resolveEffectiveProfile()
        val isSimulated = uiState.value.isSimulatedMode
        val canCancel = isAdminRole()
        powerScheduleRepo.startScheduledTimer(
            action = action,
            initialSeconds = initialSeconds,
            profile = profile,
            isSimulated = isSimulated,
            canCancel = canCancel,
            onPreExpirationWarning = {
                scope.launch {
                    onTriggerPowerHaptic()
                    val warningMsg = if (isAdminRole()) {
                        "${action.title} in 1 minute — tap Cancel to abort"
                    } else {
                        "${action.title} in 1 minute"
                    }
                    onShowNotification(warningMsg, true)
                }
            },
            onExpired = {
                scope.launch {
                    onShowNotification(expiredMessageFor(action), false)
                }
            }
        )
    }

    private fun expiredMessageFor(action: PowerAction): String = when (action) {
        PowerAction.RESTART -> "Restart timer expired - PC restarting"
        PowerAction.SHUTDOWN -> "Shutdown timer expired - PC powering down"
        else -> "${action.title} timer expired"
    }

    fun setSystemVolume(newVolume: Int, triggerHaptic: Boolean = true) {
        if (rejectIfGuestVlcOnly()) return
        val clamped = newVolume.coerceIn(0, 100)
        onIncrementStateVersion()
        if (triggerHaptic) {
            onTriggerSliderTickHaptic()
        }
        uiState.update { it.copy(systemAudio = it.systemAudio.copy(volume = clamped, isMuted = false)) }

        if (uiState.value.isSimulatedMode) return
        val profile = resolveEffectiveProfile() ?: return

        volumeJob?.cancel()
        volumeJob = scope.launch {
            delay(50)
            systemRepo.setSystemVolume(profile, clamped).onFailure { err ->
                onTriggerErrorHaptic()
                onHandleRejectionError(err.message)
                onShowNotification("System volume error: ${err.message ?: "Could not reach PC"}", true)
            }
        }
    }

    fun stepSystemVolume(delta: Int, triggerHaptic: Boolean = true) {
        setSystemVolume(uiState.value.systemAudio.volume + delta, triggerHaptic = triggerHaptic)
    }

    fun toggleSystemMute() {
        if (rejectIfGuestVlcOnly()) return
        onTriggerClickHaptic()
        onIncrementStateVersion()
        val newMute = !uiState.value.systemAudio.isMuted
        uiState.update { it.copy(systemAudio = it.systemAudio.copy(isMuted = newMute)) }

        if (uiState.value.isSimulatedMode) return
        val profile = resolveEffectiveProfile() ?: return

        scope.launch {
            systemRepo.toggleMute(profile, newMute).onFailure { err ->
                onTriggerErrorHaptic()
                onHandleRejectionError(err.message)
                onShowNotification("Mute toggle error: ${err.message ?: "Could not reach PC"}", true)
            }
        }
    }

    fun selectBrightnessMonitor(monitorId: String?) {
        onTriggerClickHaptic()
        uiState.update { current ->
            val updatedState = current.displayBrightnessState.copy(selectedMonitorId = monitorId)
            current.copy(
                displayBrightnessState = updatedState,
                displayBrightness = updatedState.effectiveBrightness
            )
        }
    }

    fun setDisplayBrightness(newBrightness: Int) {
        if (rejectIfGuestVlcOnly()) return
        val clamped = newBrightness.coerceIn(0, 100)
        onIncrementStateVersion()
        onTriggerSliderTickHaptic()

        val selectedMonId = uiState.value.displayBrightnessState.selectedMonitorId
        uiState.update { current ->
            val updatedMonitors = if (selectedMonId != null) {
                current.displayBrightnessState.monitors.map { m ->
                    if (m.id == selectedMonId) m.copy(brightness = clamped) else m
                }
            } else {
                current.displayBrightnessState.monitors.map { it.copy(brightness = clamped) }
            }
            val nextBrightnessState = current.displayBrightnessState.copy(
                currentBrightness = clamped,
                monitors = updatedMonitors
            )
            current.copy(
                displayBrightness = clamped,
                displayBrightnessState = nextBrightnessState
            )
        }

        if (uiState.value.isSimulatedMode) return
        val profile = resolveEffectiveProfile() ?: return

        brightnessJob?.cancel()
        brightnessJob = scope.launch {
            delay(50)
            systemRepo.setDisplayBrightness(profile, clamped, selectedMonId).onFailure { err ->
                onTriggerErrorHaptic()
                onHandleRejectionError(err.message)
                onShowNotification("Display brightness error: ${err.message ?: "Could not reach PC"}", true)
            }
        }
    }

    fun stepDisplayBrightness(delta: Int) {
        if (rejectIfGuestVlcOnly()) return
        onTriggerClickHaptic()
        val currentVal = uiState.value.displayBrightnessState.effectiveBrightness
        setDisplayBrightness(currentVal + delta)
    }

    fun sendWakeOnLan() {
        val profile = resolveEffectiveProfile() ?: return
        onTriggerPowerHaptic()

        if (!profile.isWolEnabled) {
            onTriggerErrorHaptic()
            onShowNotification("Wake-on-LAN is disabled for this PC in configurations", true)
            return
        }

        if (profile.macAddress.isBlank()) {
            onTriggerErrorHaptic()
            onShowNotification("Please set MAC address in Profile settings to use Wake-on-LAN", true)
            return
        }

        scope.launch {
            if (uiState.value.isSimulatedMode) {
                onTriggerSuccessHaptic()
                onShowNotification("Wake-on-LAN magic packet sent to ${profile.macAddress} [Simulated]", false)
                delay(700L)
                uiState.update {
                    it.copy(
                        isCompanionOnline = true,
                        companionLatencyMs = 8L,
                        isSseConnected = true,
                        lastCheckedTimestamp = SystemClock.elapsedRealtime()
                    )
                }
                onTriggerSuccessHaptic()
                onShowNotification("${profile.name} woke up via Wake-on-LAN [Simulated]", false)
                return@launch
            }
            systemRepo.sendWakeOnLan(profile.macAddress, profile.host, profile.subnetPrefixLength).onSuccess {
                onTriggerSuccessHaptic()
                onShowNotification(it, false)
                onWakeOnLanSent()
            }.onFailure {
                onTriggerErrorHaptic()
                onShowNotification("WOL error: ${it.message}", true)
            }
        }
    }

    fun executeSystemMediaAction(action: SystemMediaAction) {
        if (rejectIfGuestVlcOnly()) return
        val profile = uiState.value.selectedProfile
        onTriggerClickHaptic()

        if (uiState.value.isSimulatedMode || profile == null) {
            onTriggerSuccessHaptic()
            onShowNotification("${action.displayName} simulated (Spotify/YouTube/Media)", false)
            return
        }

        scope.launch {
            uiState.update { it.copy(isExecutingAction = true) }
            val result = systemRepo.executeSystemMediaAction(profile, action)
            uiState.update { it.copy(isExecutingAction = false) }

            result.onSuccess {
                onTriggerSuccessHaptic()
                onShowNotification("Media: ${action.displayName}", false)
            }.onFailure { err ->
                onTriggerErrorHaptic()
                onHandleRejectionError(err.message)
                onShowNotification("Media action failed: ${err.message}", true)
            }
        }
    }

    fun onCleared() {
        volumeJob?.cancel()
        brightnessJob?.cancel()
    }
}
