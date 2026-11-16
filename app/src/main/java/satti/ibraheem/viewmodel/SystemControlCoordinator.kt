package satti.ibraheem.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction

internal class SystemControlCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val systemRepo: PcSystemRepository,
    private val onIncrementStateVersion: () -> Unit,
    private val onHandleRejectionError: (String?) -> Unit,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerPowerHaptic: () -> Unit,
    private val onTriggerSliderTickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit
) {
    private var timerJob: Job? = null
    private var volumeJob: Job? = null
    private var brightnessJob: Job? = null

    fun executePowerAction(action: PowerAction, delayMinutes: Int = 0) {
        val profile = uiState.value.selectedProfile ?: return
        val delaySec = delayMinutes * 60
        onTriggerPowerHaptic()

        scope.launch {
            uiState.update { it.copy(isExecutingAction = true) }

            if (uiState.value.isSimulatedMode) {
                delay(500)
                uiState.update { it.copy(isExecutingAction = false) }
                onTriggerSuccessHaptic()
                if (delaySec > 0) {
                    startShutdownTimer(delaySec)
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
                if (delaySec > 0) startShutdownTimer(delaySec)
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

    fun cancelScheduledShutdown() {
        val profile = uiState.value.selectedProfile ?: return
        onTriggerClickHaptic()
        timerJob?.cancel()
        uiState.update { it.copy(scheduledShutdownSecondsRemaining = null) }

        scope.launch {
            if (uiState.value.isSimulatedMode) {
                onTriggerSuccessHaptic()
                onShowNotification("Scheduled shutdown cancelled [Simulated]", false)
                return@launch
            }
            val res = systemRepo.cancelScheduledShutdown(profile)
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

    private fun startShutdownTimer(initialSeconds: Int) {
        timerJob?.cancel()
        uiState.update { it.copy(scheduledShutdownSecondsRemaining = initialSeconds) }
        timerJob = scope.launch {
            var remaining = initialSeconds
            while (remaining > 0 && isActive) {
                delay(1000)
                remaining -= 1
                uiState.update { it.copy(scheduledShutdownSecondsRemaining = remaining) }
            }
            if (remaining <= 0) {
                uiState.update { it.copy(scheduledShutdownSecondsRemaining = null) }
                onShowNotification("Shutdown timer expired - PC powering down", false)
            }
        }
    }

    fun setSystemVolume(newVolume: Int) {
        val clamped = newVolume.coerceIn(0, 100)
        onIncrementStateVersion()
        onTriggerSliderTickHaptic()
        uiState.update { it.copy(systemAudio = it.systemAudio.copy(volume = clamped, isMuted = false)) }

        val profile = uiState.value.selectedProfile ?: return
        if (uiState.value.isSimulatedMode) return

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

    fun stepSystemVolume(delta: Int) {
        onTriggerClickHaptic()
        setSystemVolume(uiState.value.systemAudio.volume + delta)
    }

    fun toggleSystemMute() {
        onTriggerClickHaptic()
        onIncrementStateVersion()
        val newMute = !uiState.value.systemAudio.isMuted
        uiState.update { it.copy(systemAudio = it.systemAudio.copy(isMuted = newMute)) }

        val profile = uiState.value.selectedProfile ?: return
        if (uiState.value.isSimulatedMode) return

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

        val profile = uiState.value.selectedProfile ?: return
        if (uiState.value.isSimulatedMode) return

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
        onTriggerClickHaptic()
        val currentVal = uiState.value.displayBrightnessState.effectiveBrightness
        setDisplayBrightness(currentVal + delta)
    }

    fun sendWakeOnLan() {
        val profile = uiState.value.selectedProfile ?: return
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
                return@launch
            }
            systemRepo.sendWakeOnLan(profile.macAddress).onSuccess {
                onTriggerSuccessHaptic()
                onShowNotification(it, false)
            }.onFailure {
                onTriggerErrorHaptic()
                onShowNotification("WOL error: ${it.message}", true)
            }
        }
    }

    fun executeSystemMediaAction(action: SystemMediaAction) {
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
        timerJob?.cancel()
        volumeJob?.cancel()
        brightnessJob?.cancel()
    }
}
