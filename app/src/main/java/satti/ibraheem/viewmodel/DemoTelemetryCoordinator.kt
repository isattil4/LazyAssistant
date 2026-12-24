package satti.ibraheem.viewmodel

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.BuildConfig
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.data.DemoVlcSampleMode
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.DisplayBrightnessState

internal class DemoTelemetryCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val nextStateVersion: () -> Long,
    private val resetStateVersionToOne: () -> Unit,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit,
    private val onPowerTimerCancelled: () -> Unit
) {
    fun populateDemoTelemetry(forceDefaults: Boolean = false) {
        if (!uiState.value.isSimulatedMode) return
        val version = nextStateVersion().coerceAtLeast(1L)
        val state = uiState.value
        val role = if (forceDefaults) "admin" else state.deviceRole.ifBlank { "admin" }
        val nextClients = if (forceDefaults || state.connectedClients.isEmpty()) {
            DemoSimulationDefaults.defaultConnectedClients(state.deviceId, state.deviceName, role)
        } else {
            state.connectedClients
        }
        val nextBrightness = if (
            forceDefaults ||
            (state.displayBrightnessState.monitors.isEmpty() && state.displayBrightnessState.isSupported)
        ) {
            DemoSimulationDefaults.defaultDisplayBrightnessState()
        } else {
            state.displayBrightnessState
        }

        val vlcConnected = forceDefaults || vlcPlaybackRepo.vlcStatus.value.isConnected
        uiState.update {
            it.copy(
                isCompanionOnline = true,
                companionLatencyMs = 8L,
                companionServerVersion = BuildConfig.VERSION_NAME,
                companionApiVersion = 1,
                companionUpdateAvailable = null,
                isCheckingCompanionUpdate = false,
                lastCompanionUpdateCheckStatus = null,
                isVlcOnline = vlcConnected,
                vlcLatencyMs = if (vlcConnected) 10L else null,
                isSseConnected = true,
                deviceRole = role,
                guestVlcOnly = if (forceDefaults) false else state.guestVlcOnly,
                connectedClients = nextClients,
                displayBrightnessState = nextBrightness,
                displayBrightness = nextBrightness.effectiveBrightness,
                stateVersion = version,
                lastCheckedTimestamp = SystemClock.elapsedRealtime(),
                connectionError = null,
                modeMismatchWarning = null
            )
        }
    }

    fun clearDemoTelemetryIfNoProfile() {
        if (uiState.value.selectedProfile != null) return
        uiState.update {
            it.copy(
                isCompanionOnline = false,
                companionLatencyMs = null,
                companionServerVersion = null,
                companionApiVersion = null,
                companionUpdateAvailable = null,
                isCheckingCompanionUpdate = false,
                lastCompanionUpdateCheckStatus = null,
                isVlcOnline = false,
                vlcLatencyMs = null,
                isSseConnected = false,
                guestVlcOnly = false,
                connectedClients = emptyList(),
                displayBrightnessState = DisplayBrightnessState(),
                lastCheckedTimestamp = null,
                connectionError = null,
                modeMismatchWarning = null
            )
        }
    }

    fun toggleDemoRole() {
        if (!uiState.value.isSimulatedMode) return
        onTriggerClickHaptic()
        val nextRole = if (uiState.value.deviceRole.equals("admin", ignoreCase = true)) "guest" else "admin"
        val version = nextStateVersion()
        uiState.update { state ->
            val updatedClients = state.connectedClients.map { client ->
                if (client.deviceId == state.deviceId) client.copy(role = nextRole) else client
            }
            state.copy(
                deviceRole = nextRole,
                connectedClients = updatedClients,
                stateVersion = version
            )
        }
        onShowNotification(
            if (nextRole == "guest") {
                "Demo switched to GUEST role (power actions locked)"
            } else {
                "Demo switched to ADMIN role (full control unlocked)"
            },
            false
        )
    }

    fun toggleDemoGuestPolicy() {
        if (!uiState.value.isSimulatedMode) return
        onTriggerClickHaptic()
        val nextRestricted = !uiState.value.guestVlcOnly
        val nextRole = if (nextRestricted) "guest" else uiState.value.deviceRole
        val version = nextStateVersion()
        uiState.update { state ->
            val updatedClients = state.connectedClients.map { client ->
                if (client.deviceId == state.deviceId) client.copy(role = nextRole) else client
            }
            state.copy(
                guestVlcOnly = nextRestricted,
                deviceRole = nextRole,
                connectedClients = updatedClients,
                stateVersion = version
            )
        }
        onShowNotification(
            if (nextRestricted) {
                "Demo Guest policy: VLC-Only (Host audio, media & brightness hidden)"
            } else {
                "Demo Guest policy: Standard Guest (Volume, media & display unlocked)"
            },
            false
        )
    }

    fun toggleDemoPcOnline() {
        if (!uiState.value.isSimulatedMode) return
        onTriggerClickHaptic()
        val nextOnline = !uiState.value.isCompanionOnline
        val version = nextStateVersion()
        uiState.update {
            it.copy(
                isCompanionOnline = nextOnline,
                companionLatencyMs = if (nextOnline) 8L else null,
                isSseConnected = nextOnline,
                stateVersion = version,
                lastCheckedTimestamp = SystemClock.elapsedRealtime()
            )
        }
        onShowNotification(
            if (nextOnline) "Demo Workstation is ONLINE" else "Demo Workstation in Standby — test Wake-on-LAN!",
            false
        )
    }

    fun cycleDemoVlcShowcase() {
        if (!uiState.value.isSimulatedMode) return
        onTriggerClickHaptic()
        val nextSample = vlcPlaybackRepo.cycleDemoShowcase()
        val version = nextStateVersion()
        val online = nextSample != DemoVlcSampleMode.OFFLINE
        uiState.update {
            it.copy(
                isVlcOnline = online,
                vlcLatencyMs = if (online) 10L else null,
                stateVersion = version
            )
        }
        onShowNotification("Demo VLC preset: ${nextSample.label}", false)
    }

    fun toggleDemoBrightnessSupported() {
        if (!uiState.value.isSimulatedMode) return
        onTriggerClickHaptic()
        val nextSupported = !uiState.value.displayBrightnessState.isSupported
        val nextState = if (nextSupported) {
            DemoSimulationDefaults.defaultDisplayBrightnessState()
        } else {
            DemoSimulationDefaults.unsupportedDisplayBrightnessState()
        }
        val version = nextStateVersion()
        uiState.update {
            it.copy(
                displayBrightnessState = nextState,
                displayBrightness = nextState.effectiveBrightness,
                stateVersion = version
            )
        }
        onShowNotification(
            if (nextSupported) "Display preview: Dual Monitors (LG + Dell)" else "Display preview: Unsupported Hardware State",
            false
        )
    }

    fun resetDemoSession() {
        if (!uiState.value.isSimulatedMode) return
        onTriggerClickHaptic()
        onPowerTimerCancelled()
        vlcPlaybackRepo.resetDemoSimulation()
        resetStateVersionToOne()
        populateDemoTelemetry(forceDefaults = true)
        onShowNotification("Demo session reset to default showcase", false)
    }

    fun pairDemoDevice(pin: String) {
        onTriggerClickHaptic()
        scope.launch {
            val cleanPin = pin.trim().uppercase()
            val targetRole = when {
                cleanPin == DemoSimulationDefaults.DEMO_ADMIN_PIN -> "admin"
                cleanPin == DemoSimulationDefaults.DEMO_GUEST_PIN || cleanPin.equals("GUEST", ignoreCase = true) -> "guest"
                else -> null
            }
            if (targetRole == null) {
                onTriggerErrorHaptic()
                onShowNotification(
                    "Invalid code. Demo tip: use ${DemoSimulationDefaults.DEMO_ADMIN_PIN} for Admin or ${DemoSimulationDefaults.DEMO_GUEST_PIN} for Guest.",
                    true
                )
                return@launch
            }
            onTriggerSuccessHaptic()
            val version = nextStateVersion()
            uiState.update { state ->
                val existingClients = if (state.connectedClients.isEmpty()) {
                    DemoSimulationDefaults.defaultConnectedClients(state.deviceId, state.deviceName, targetRole)
                } else {
                    state.connectedClients.map { client ->
                        if (client.deviceId == state.deviceId) client.copy(role = targetRole) else client
                    }
                }
                state.copy(
                    deviceRole = targetRole,
                    connectedClients = existingClients,
                    stateVersion = version,
                    modeMismatchWarning = null
                )
            }
            onShowNotification(
                "Paired with ${DemoSimulationDefaults.demoProfile.name} as ${targetRole.uppercase()} [Simulated]",
                false
            )
        }
    }

    fun revokeDemoClient(targetDeviceId: String) {
        onTriggerClickHaptic()
        val version = nextStateVersion()
        uiState.update { state ->
            state.copy(
                connectedClients = state.connectedClients.filterNot { it.deviceId == targetDeviceId },
                stateVersion = version
            )
        }
        onTriggerSuccessHaptic()
        onShowNotification("Revoked device remote access [Simulated]", false)
    }

    fun refreshDemoClients() {
        val version = nextStateVersion()
        uiState.update { state ->
            val list = state.connectedClients.ifEmpty {
                DemoSimulationDefaults.defaultConnectedClients(
                    state.deviceId,
                    state.deviceName,
                    state.deviceRole
                )
            }.map { client ->
                if (client.deviceId == state.deviceId) {
                    client.copy(name = state.deviceName.ifBlank { client.name }, role = state.deviceRole)
                } else {
                    client
                }
            }
            state.copy(connectedClients = list, stateVersion = version)
        }
    }
}
