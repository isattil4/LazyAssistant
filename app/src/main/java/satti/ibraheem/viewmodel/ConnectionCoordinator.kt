package satti.ibraheem.viewmodel

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcDiscoveryRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.TofuCertStore
import satti.ibraheem.util.AppLogger
import satti.ibraheem.util.QrConnectionPayload

internal class ConnectionCoordinator(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<LazyAssUiState>,
    private val isAppInForeground: StateFlow<Boolean>,
    private val prefsRepo: LazyAssPreferencesRepository,
    private val systemRepo: PcSystemRepository,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val vlcMediaRepo: VlcMediaRepository,
    private val dao: PcProfileDao,
    private val onTriggerClickHaptic: () -> Unit,
    private val onTriggerSuccessHaptic: () -> Unit,
    private val onTriggerErrorHaptic: () -> Unit,
    private val onShowNotification: (String, Boolean) -> Unit,
    private val onPowerTimerScheduled: (PowerAction, Int) -> Unit = { _, _ -> },
    private val onPowerTimerCancelled: () -> Unit = {},
    private val onSyncDemoOverride: (Boolean?) -> Unit = {},
    private val appContext: Context? = null,
    private val discoveryRepo: PcDiscoveryRepository? = appContext?.let { PcDiscoveryRepository(it) }
) {
    private var pingJob: Job? = null
    private var heartbeatJob: Job? = null
    private var sseEventsJob: Job? = null
    private var wakeReconnectJob: Job? = null
    private var updateCheckJob: Job? = null

    private var activeSseProfileKey: String? = null
    private var activeVlcStreamProfileKey: String? = null

    @Volatile
    private var lastKnownStateVersion: Long = 0L

    private var activePingRequestId: Long = 0L

    private val demoCoordinator = DemoTelemetryCoordinator(
        scope = scope,
        uiState = uiState,
        vlcPlaybackRepo = vlcPlaybackRepo,
        nextStateVersion = { ++lastKnownStateVersion },
        resetStateVersionToOne = { lastKnownStateVersion = 1L },
        onTriggerClickHaptic = onTriggerClickHaptic,
        onTriggerSuccessHaptic = onTriggerSuccessHaptic,
        onTriggerErrorHaptic = onTriggerErrorHaptic,
        onShowNotification = onShowNotification,
        onPowerTimerCancelled = onPowerTimerCancelled
    )

    private val pairingCoordinator = DevicePairingCoordinator(
        scope = scope,
        uiState = uiState,
        prefsRepo = prefsRepo,
        systemRepo = systemRepo,
        vlcPlaybackRepo = vlcPlaybackRepo,
        dao = dao,
        demoCoordinator = demoCoordinator,
        onResetTrackingForProfileSwitch = ::resetTrackingForProfileSwitch,
        onStopStreams = {
            stopSystemEventStream()
            stopVlcEventStream()
        },
        onRefreshConnectionStatus = ::refreshConnectionStatus,
        onHandleRejectionError = ::handleRejectionError,
        onSyncDemoOverride = onSyncDemoOverride,
        onTriggerClickHaptic = onTriggerClickHaptic,
        onTriggerSuccessHaptic = onTriggerSuccessHaptic,
        onTriggerErrorHaptic = onTriggerErrorHaptic,
        onShowNotification = onShowNotification
    )

    private val hostRebindCoordinator: HostRebindCoordinator? = discoveryRepo?.let { repo ->
        HostRebindCoordinator(
            context = appContext,
            scope = scope,
            uiState = uiState,
            isAppInForeground = isAppInForeground,
            prefsRepo = prefsRepo,
            systemRepo = systemRepo,
            discoveryRepo = repo,
            vlcPlaybackRepo = vlcPlaybackRepo,
            dao = dao,
            onNetworkShifted = { refreshConnectionStatus(isManual = false) },
            onRebindSucceeded = { _ -> refreshConnectionStatus(isManual = false) },
            onTriggerSuccessHaptic = onTriggerSuccessHaptic,
            onTriggerErrorHaptic = onTriggerErrorHaptic,
            onShowNotification = onShowNotification
        ).also { it.registerNetworkCallback() }
    }

    fun profileStreamKey(profile: PcProfile): String =
        "${profile.id}|${profile.host}|${profile.agentPort}|${profile.useHttps}|${profile.authToken}"

    fun incrementStateVersion() {
        lastKnownStateVersion++
        uiState.update { it.copy(stateVersion = lastKnownStateVersion) }
    }

    fun populateDemoTelemetry(forceDefaults: Boolean = false) = demoCoordinator.populateDemoTelemetry(forceDefaults)
    fun clearDemoTelemetryIfNoProfile() = demoCoordinator.clearDemoTelemetryIfNoProfile()
    fun toggleDemoRole() = demoCoordinator.toggleDemoRole()
    fun toggleDemoGuestPolicy() = demoCoordinator.toggleDemoGuestPolicy()
    fun toggleDemoPcOnline() = demoCoordinator.toggleDemoPcOnline()
    fun cycleDemoVlcShowcase() = demoCoordinator.cycleDemoVlcShowcase()
    fun toggleDemoBrightnessSupported() = demoCoordinator.toggleDemoBrightnessSupported()
    fun resetDemoSession() = demoCoordinator.resetDemoSession()

    fun resetTrackingForProfileSwitch() {
        lastKnownStateVersion = 0L
        wakeReconnectJob?.cancel()
        wakeReconnectJob = null
        updateCheckJob?.cancel()
        updateCheckJob = null
        stopSystemEventStream()
        stopVlcEventStream()
        uiState.update {
            it.copy(
                companionServerVersion = null,
                companionApiVersion = null,
                companionUpdateAvailable = null,
                isCheckingCompanionUpdate = false,
                lastCompanionUpdateCheckStatus = null,
                guestVlcOnly = false
            )
        }
    }

    fun pauseMonitoring() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        wakeReconnectJob?.cancel()
        wakeReconnectJob = null
        stopSystemEventStream()
        stopVlcEventStream()
    }

    fun startWakeReconnectPolling() {
        wakeReconnectJob?.cancel()
        wakeReconnectJob = scope.launch {
            repeat(10) {
                delay(2500L)
                if (!isAppInForeground.value || uiState.value.isCompanionOnline || uiState.value.isSimulatedMode) return@launch
                refreshConnectionStatus(isManual = false)
            }
        }
    }

    fun startHeartbeat() {
        heartbeatJob?.cancel()
        if (!isAppInForeground.value) return
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(uiState.value.heartbeatIntervalSeconds.coerceAtLeast(1) * 1000L)
                if (isAppInForeground.value && uiState.value.autoHeartbeatEnabled && !uiState.value.isSimulatedMode) {
                    refreshConnectionStatus(isManual = false)
                }
            }
        }
    }

    fun selectProfile(profile: PcProfile) {
        onTriggerClickHaptic()
        resetTrackingForProfileSwitch()
        uiState.update { it.copy(selectedProfile = profile, deviceRole = profile.role) }
        scope.launch { prefsRepo.setDeviceRole(profile.role) }
        vlcPlaybackRepo.setActiveProfile(profile, uiState.value.isSimulatedMode)
        refreshConnectionStatus(isManual = true)
    }

    fun retrustCurrentHostCert() {
        val profile = uiState.value.selectedProfile ?: return
        TofuCertStore.clearPin(profile.host)
        refreshConnectionStatus(isManual = true)
    }

    fun findMovedPc() {
        onTriggerClickHaptic()
        hostRebindCoordinator?.findMovedPc()
    }

    fun checkForCompanionUpdate() {
        val state = uiState.value
        onTriggerClickHaptic()
        if (!state.deviceRole.equals("admin", ignoreCase = true)) {
            onTriggerErrorHaptic()
            onShowNotification("Admin role required to trigger a PC companion update check.", true)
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
            onShowNotification("Connect to your PC companion first to check for updates.", true)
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
                        val msg = err.message ?: "Failed to check PC companion updates"
                        handleRejectionError(msg)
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

    fun refreshConnectionStatus(isManual: Boolean = false) {
        if (!isManual && pingJob?.isActive == true && uiState.value.isManualRefreshing) return
        val isSimulated = uiState.value.isSimulatedMode
        val profile = uiState.value.selectedProfile
        if (!isSimulated && profile == null) {
            uiState.update { it.copy(isCheckingConnection = false, isManualRefreshing = false) }
            if (isManual) onShowNotification("No PC selected. Add or select a computer first.", false)
            return
        }

        pingJob?.cancel()
        val requestId = ++activePingRequestId
        if (isManual) vlcPlaybackRepo.resetReconnection()

        pingJob = scope.launch {
            uiState.update { it.copy(isCheckingConnection = true, isManualRefreshing = isManual) }
            try {
                if (uiState.value.isSimulatedMode) {
                    delay(250)
                    if (!uiState.value.isSimulatedMode) {
                        uiState.update { it.copy(isCheckingConnection = false, isManualRefreshing = false) }
                        return@launch
                    }
                    populateDemoTelemetry(forceDefaults = false)
                    if (isManual) {
                        onTriggerSuccessHaptic()
                        onShowNotification("Connection active: 8ms latency [Simulator]", false)
                    }
                    return@launch
                }

                val targetProfile = profile ?: return@launch
                val devId = prefsRepo.getDeviceId()
                val devName = prefsRepo.getDeviceName()
                CompanionHttpHelper.setDefaultDeviceIdentity(devId, devName)

                val profileKey = profileStreamKey(targetProfile)
                val sseAlreadyActive = uiState.value.isSseConnected &&
                    sseEventsJob?.isActive == true &&
                    activeSseProfileKey == profileKey
                val vlcStreamAlreadyActive = !isManual &&
                    activeVlcStreamProfileKey == profileKey &&
                    vlcPlaybackRepo.isEventStreamActive()

                val (statusResult, vlcRes) = coroutineScope {
                    val statusDeferred = async { systemRepo.checkStatus(targetProfile, devId, devName) }
                    val vlcDeferred = if (vlcStreamAlreadyActive) null else async {
                        vlcMediaRepo.getStatus(targetProfile, devId, devName)
                    }
                    statusDeferred.await() to (vlcDeferred?.await() ?: uiState.value.vlcStatus)
                }

                val online = statusResult.isOnline
                val latency = statusResult.latencyMs
                val modeMismatch = statusResult.modeMismatchWarning
                if (statusResult.stateVersion > lastKnownStateVersion) {
                    lastKnownStateVersion = statusResult.stateVersion
                }

                uiState.update { applyConnectionStatusResult(it, targetProfile, statusResult, vlcRes, vlcStreamAlreadyActive) }

                if (statusResult.isRevoked && targetProfile.authToken.isNotBlank()) {
                    pairingCoordinator.handleCurrentDeviceRevoked(targetProfile, modeMismatch)
                    return@launch
                }
                if (!vlcStreamAlreadyActive) vlcPlaybackRepo.updateStatus(vlcRes)

                val schedAction = statusResult.scheduledPowerAction
                val schedSec = statusResult.scheduledPowerSecondsRemaining
                if (online && schedAction != null && schedSec != null && schedSec > 0) {
                    onPowerTimerScheduled(schedAction, schedSec)
                } else if (online && !uiState.value.isSimulatedMode) {
                    onPowerTimerCancelled()
                }

                syncProfileMetadataAndCertPin(targetProfile, statusResult, dao)?.let { updatedProfile ->
                    uiState.update { it.copy(selectedProfile = updatedProfile) }
                    vlcPlaybackRepo.setActiveProfile(updatedProfile, uiState.value.isSimulatedMode)
                }

                if (online) {
                    wakeReconnectJob?.cancel()
                    wakeReconnectJob = null
                    if (isManual || !sseAlreadyActive) {
                        fetchOnlineTelemetrySnapshot(targetProfile, devId, devName, systemRepo, uiState, ::handleRejectionError)
                    }
                    if (!sseAlreadyActive || isManual) {
                        startSystemEventStream(targetProfile, forceRestart = isManual)
                    }
                } else {
                    stopSystemEventStream()
                    if (!statusResult.isAuthRejected && !statusResult.isRevoked) {
                        hostRebindCoordinator?.onTargetUnreachable(targetProfile, isManualRefresh = isManual)
                    }
                }

                if (vlcRes.isConnected) {
                    if (activeVlcStreamProfileKey != profileKey || isManual || !vlcPlaybackRepo.isEventStreamActive()) {
                        startVlcEventStream(targetProfile)
                    }
                } else {
                    stopVlcEventStream()
                }

                emitRefreshFeedback(
                    isManual = isManual,
                    modeMismatch = modeMismatch,
                    online = online,
                    vlcConnected = vlcRes.isConnected,
                    targetName = targetProfile.name,
                    targetHost = targetProfile.host,
                    latencyMs = latency ?: vlcRes.latencyMs,
                    onTriggerSuccessHaptic = onTriggerSuccessHaptic,
                    onTriggerErrorHaptic = onTriggerErrorHaptic,
                    onShowNotification = onShowNotification
                )
            } finally {
                if (activePingRequestId == requestId) {
                    uiState.update { it.copy(isCheckingConnection = false, isManualRefreshing = false) }
                }
            }
        }
    }

    fun startVlcEventStream(profile: PcProfile?) {
        if (profile == null) return
        val key = profileStreamKey(profile)
        activeVlcStreamProfileKey = key
        vlcPlaybackRepo.startStream(
            profile = profile,
            onStatus = { status -> uiState.update { it.copy(isVlcOnline = true, vlcStatus = status) } },
            onError = { errMsg ->
                if (activeVlcStreamProfileKey == key) activeVlcStreamProfileKey = null
                uiState.update {
                    it.copy(
                        isVlcOnline = false,
                        vlcStatus = it.vlcStatus.copy(
                            isConnected = false,
                            subtitleScalePercent = 100,
                            hasReportedSubtitleScale = false
                        )
                    )
                }
                AppLogger.w("VlcStream", errMsg)
            }
        )
    }

    fun stopVlcEventStream() {
        activeVlcStreamProfileKey = null
        vlcPlaybackRepo.stopStream()
    }

    fun handleRejectionError(rawMessage: String?) {
        val msg = rawMessage ?: return
        val kind = classifyRejectionMessage(msg)
        if (kind == RejectionKind.NONE) return
        if (kind == RejectionKind.REVOKED) {
            uiState.value.selectedProfile?.let { profile ->
                scope.launch { pairingCoordinator.handleCurrentDeviceRevoked(profile, msg) }
                return
            }
        }
        val isAuthFail = kind == RejectionKind.AUTH_FAIL || kind == RejectionKind.REVOKED
        if (isAuthFail) {
            stopSystemEventStream()
            stopVlcEventStream()
        }
        uiState.update { applyRejectionState(it, msg, isAuthFail) }
        onTriggerErrorHaptic()
        onShowNotification("⚠️ Server Rejection: $msg", true)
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
                    lastKnownStateVersion = handleSystemEventItem(
                        event = event,
                        profile = profile,
                        devId = devId,
                        lastKnownStateVersion = lastKnownStateVersion,
                        uiState = uiState,
                        vlcPlaybackRepo = vlcPlaybackRepo,
                        pairingCoordinator = pairingCoordinator,
                        onPowerTimerScheduled = onPowerTimerScheduled,
                        onPowerTimerCancelled = onPowerTimerCancelled,
                        onRefreshConnectedClients = ::refreshConnectedClients
                    )
                }
        }
    }

    fun pairDevice(pin: String, requestedRole: String = "", sig: String = "", ts: Long = 0L) =
        pairingCoordinator.pairDevice(pin, requestedRole, sig, ts)

    fun connectFromQrPayload(payload: QrConnectionPayload) = pairingCoordinator.connectFromQrPayload(payload)

    fun revokeClient(targetDeviceId: String) = pairingCoordinator.revokeClient(targetDeviceId)

    fun updateDeviceName(newName: String) = pairingCoordinator.updateDeviceName(newName)

    fun refreshConnectedClients() = pairingCoordinator.refreshConnectedClients()

    fun onCleared() {
        sseEventsJob?.cancel()
        pingJob?.cancel()
        heartbeatJob?.cancel()
        updateCheckJob?.cancel()
        hostRebindCoordinator?.onCleared()
        pairingCoordinator.onCleared()
    }
}
