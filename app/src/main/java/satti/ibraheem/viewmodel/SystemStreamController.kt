package satti.ibraheem.viewmodel

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.R
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.util.AppLogger

internal class SystemStreamController(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val isAppInForeground: StateFlow<Boolean>,
    private val prefsRepo: LazyAssPreferencesRepository,
    private val systemRepo: PcSystemRepository,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val pairingCoordinator: DevicePairingCoordinator,
    private val profileStreamKey: (PcProfile) -> String,
    private val getLastKnownStateVersion: () -> Long,
    private val updateLastKnownStateVersion: (Long) -> Unit,
    private val onHandleRejectionError: (String?) -> Unit,
    private val onPowerTimerScheduled: (PowerAction, Int) -> Unit,
    private val onPowerTimerCancelled: () -> Unit,
    private val onRefreshConnectedClients: () -> Unit,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit,
    private val onImmediatePowerOff: () -> Unit = {},
    private val onStreamDisconnected: () -> Unit = {},
    private val appContext: Context? = null
) {
    private var sseEventsJob: Job? = null
    private var updateCheckJob: Job? = null
    private var activeSseProfileKey: String? = null
    private var activeVlcStreamProfileKey: String? = null

    fun isSystemStreamActiveFor(profileKey: String): Boolean =
        uiState.value.isSseConnected &&
            sseEventsJob?.isActive == true &&
            activeSseProfileKey == profileKey

    fun isVlcStreamActiveFor(profileKey: String): Boolean =
        activeVlcStreamProfileKey == profileKey &&
            vlcPlaybackRepo.isEventStreamActive()

    fun resetForProfileSwitch() {
        updateCheckJob?.cancel()
        updateCheckJob = null
        stopSystemEventStream()
        stopVlcEventStream()
    }

    fun stopAllStreams() {
        stopSystemEventStream()
        stopVlcEventStream()
    }

    fun startVlcEventStream(profile: PcProfile?) {
        if (profile == null) return
        val key = profileStreamKey(profile)
        activeVlcStreamProfileKey = key
        vlcPlaybackRepo.startStream(
            profile = profile,
            onStatus = { status ->
                val cur = uiState.value
                if (!cur.isVlcOnline && status.isConnected && (cur.isCompanionOnline || cur.isSimulatedMode)) {
                    uiState.update { it.copy(isVlcOnline = true, vlcLatencyMs = status.latencyMs ?: it.vlcLatencyMs) }
                }
            },
            onError = { errMsg ->
                if (activeVlcStreamProfileKey == key) activeVlcStreamProfileKey = null
                if (uiState.value.isVlcOnline || uiState.value.vlcLatencyMs != null) {
                    uiState.update { it.copy(isVlcOnline = false, vlcLatencyMs = null) }
                }
                AppLogger.w("VlcStream", errMsg)
            }
        )
    }

    fun stopVlcEventStream() {
        activeVlcStreamProfileKey = null
        vlcPlaybackRepo.stopStream()
    }

    fun stopSystemEventStream() {
        sseEventsJob?.cancel()
        sseEventsJob = null
        activeSseProfileKey = null
        if (uiState.value.isSseConnected && !uiState.value.isSimulatedMode) {
            uiState.update { it.copy(isSseConnected = false) }
        }
    }

    fun startSystemEventStream(profile: PcProfile?, forceRestart: Boolean = false) {
        if (profile == null || uiState.value.isSimulatedMode || !isAppInForeground.value) return
        val key = profileStreamKey(profile)
        if (!forceRestart && sseEventsJob?.isActive == true && activeSseProfileKey == key) return

        sseEventsJob?.cancel()
        activeSseProfileKey = key
        sseEventsJob = scope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            systemRepo.streamSystemEvents(profile, devId, devName)
                .catch { e ->
                    if (e is CancellationException) throw e
                    AppLogger.w("SSE", "System event stream error: ${e.message}")
                }
                .onCompletion {
                    if (activeSseProfileKey == key) {
                        activeSseProfileKey = null
                        uiState.update { it.copy(isSseConnected = false) }
                    }
                }
                .collect { event ->
                    if (event.event == "stream_disconnected") {
                        AppLogger.w("SSE", "System event stream disconnected: ${event.powerAction}")
                        if (activeSseProfileKey == key) {
                            activeSseProfileKey = null
                            uiState.update { it.copy(isSseConnected = false) }
                        }
                        if (isAppInForeground.value && uiState.value.isCompanionOnline && !uiState.value.isSimulatedMode) {
                            onStreamDisconnected()
                        }
                        return@collect
                    }
                    val nextVersion = handleSystemEventItem(
                        event = event,
                        profile = profile,
                        devId = devId,
                        lastKnownStateVersion = getLastKnownStateVersion(),
                        uiState = uiState,
                        vlcPlaybackRepo = vlcPlaybackRepo,
                        pairingCoordinator = pairingCoordinator,
                        onPowerTimerScheduled = onPowerTimerScheduled,
                        onPowerTimerCancelled = onPowerTimerCancelled,
                        onRefreshConnectedClients = onRefreshConnectedClients,
                        onImmediatePowerOff = onImmediatePowerOff
                    )
                    updateLastKnownStateVersion(nextVersion)
                }
        }
    }

    fun checkForCompanionUpdate() {
        val state = uiState.value
        onTriggerClickHaptic()
        if (!state.deviceRole.equals("admin", ignoreCase = true)) {
            onTriggerErrorHaptic()
            onShowNotification(
                appContext?.getString(R.string.notif_admin_required_update)
                    ?: "Admin role required to trigger a PC companion update check.",
                true
            )
            return
        }
        if (state.isSimulatedMode) {
            uiState.update { it.copy(lastCompanionUpdateCheckStatus = "Demo companion is up to date") }
            onShowNotification("Demo companion is up to date", false)
            return
        }
        val profile = state.selectedProfile
        if (profile == null || !state.isCompanionOnline) {
            onTriggerErrorHaptic()
            onShowNotification(
                appContext?.getString(R.string.notif_connect_pc_for_update)
                    ?: "Connect to your PC companion first to check for updates.",
                true
            )
            return
        }
        if (state.isCheckingCompanionUpdate) return

        updateCheckJob?.cancel()
        updateCheckJob = scope.launch {
            uiState.update { it.copy(isCheckingCompanionUpdate = true, lastCompanionUpdateCheckStatus = null) }
            try {
                val devId = prefsRepo.getDeviceId()
                val devName = prefsRepo.getDeviceName()
                systemRepo.checkCompanionUpdates(profile, devId, devName)
                    .onSuccess { res ->
                        val (statusMsg, isErr) = formatCompanionUpdateOutcome(res)
                        uiState.update {
                            it.copy(
                                isCheckingCompanionUpdate = false,
                                companionUpdateAvailable = res.availableUpdate,
                                lastCompanionUpdateCheckStatus = statusMsg
                            )
                        }
                        if (isErr) onTriggerErrorHaptic() else onTriggerSuccessHaptic()
                        onShowNotification(statusMsg, isErr)
                    }
                    .onFailure { err ->
                        val msg = err.message
                            ?: appContext?.getString(R.string.notif_update_check_failed)
                            ?: "Failed to check PC companion updates"
                        onHandleRejectionError(msg)
                        uiState.update { it.copy(isCheckingCompanionUpdate = false, lastCompanionUpdateCheckStatus = msg) }
                        onTriggerErrorHaptic()
                        onShowNotification(msg, true)
                    }
            } finally {
                if (uiState.value.isCheckingCompanionUpdate) {
                    uiState.update { it.copy(isCheckingCompanionUpdate = false) }
                }
            }
        }
    }

    fun onCleared() {
        sseEventsJob?.cancel()
        updateCheckJob?.cancel()
    }
}
