package satti.ibraheem.viewmodel

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.R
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
    private var wakeReconnectJob: Job? = null
    private var powerOffRecheckJob: Job? = null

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

    private lateinit var streamController: SystemStreamController

    private val pairingCoordinator = DevicePairingCoordinator(
        scope = scope,
        uiState = uiState,
        prefsRepo = prefsRepo,
        systemRepo = systemRepo,
        vlcPlaybackRepo = vlcPlaybackRepo,
        dao = dao,
        demoCoordinator = demoCoordinator,
        onResetTrackingForProfileSwitch = ::resetTrackingForProfileSwitch,
        onStopStreams = { streamController.stopAllStreams() },
        onRefreshConnectionStatus = ::refreshConnectionStatus,
        onHandleRejectionError = ::handleRejectionError,
        onSyncDemoOverride = onSyncDemoOverride,
        onTriggerClickHaptic = onTriggerClickHaptic,
        onTriggerSuccessHaptic = onTriggerSuccessHaptic,
        onTriggerErrorHaptic = onTriggerErrorHaptic,
        onShowNotification = onShowNotification
    )

    init {
        streamController = SystemStreamController(
            scope = scope,
            uiState = uiState,
            isAppInForeground = isAppInForeground,
            prefsRepo = prefsRepo,
            systemRepo = systemRepo,
            vlcPlaybackRepo = vlcPlaybackRepo,
            pairingCoordinator = pairingCoordinator,
            profileStreamKey = ::profileStreamKey,
            getLastKnownStateVersion = { lastKnownStateVersion },
            updateLastKnownStateVersion = { lastKnownStateVersion = it },
            onHandleRejectionError = ::handleRejectionError,
            onPowerTimerScheduled = onPowerTimerScheduled,
            onPowerTimerCancelled = onPowerTimerCancelled,
            onRefreshConnectedClients = ::refreshConnectedClients,
            onTriggerClickHaptic = onTriggerClickHaptic,
            onTriggerSuccessHaptic = onTriggerSuccessHaptic,
            onTriggerErrorHaptic = onTriggerErrorHaptic,
            onShowNotification = onShowNotification,
            onImmediatePowerOff = ::handleImmediatePowerOff,
            onStreamDisconnected = { refreshConnectionStatus(isManual = false) },
            appContext = appContext
        )
    }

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
        powerOffRecheckJob?.cancel()
        powerOffRecheckJob = null
        streamController.resetForProfileSwitch()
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
        powerOffRecheckJob?.cancel()
        powerOffRecheckJob = null
        streamController.stopAllStreams()
    }

    private fun handleImmediatePowerOff() {
        if (uiState.value.isSimulatedMode) return
        streamController.stopAllStreams()
        vlcPlaybackRepo.setCompanionOnline(false)
        vlcPlaybackRepo.markDisconnected()
        uiState.update {
            it.copy(
                isCompanionOnline = false,
                companionLatencyMs = null,
                isVlcOnline = false,
                vlcLatencyMs = null,
                isSseConnected = false
            )
        }
        powerOffRecheckJob?.cancel()
        powerOffRecheckJob = scope.launch {
            delay(2500L)
            if (isAppInForeground.value && !uiState.value.isSimulatedMode && uiState.value.selectedProfile != null) {
                refreshConnectionStatus(isManual = false)
            }
        }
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

    fun checkForCompanionUpdate() = streamController.checkForCompanionUpdate()

    fun refreshConnectionStatus(isManual: Boolean = false) {
        if (!isManual && pingJob?.isActive == true && uiState.value.isManualRefreshing) return
        val isSimulated = uiState.value.isSimulatedMode
        val profile = uiState.value.selectedProfile
        if (!isSimulated && profile == null) {
            uiState.update { it.copy(isCheckingConnection = false, isManualRefreshing = false) }
            if (isManual) {
                onShowNotification(
                    appContext?.getString(R.string.notif_no_pc_selected)
                        ?: "No PC selected. Add or select a computer first.",
                    false
                )
            }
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
                        onShowNotification(
                            appContext?.getString(R.string.notif_sim_connection_active)
                                ?: "Connection active: 8ms latency [Simulator]",
                            false
                        )
                    }
                    return@launch
                }

                val targetProfile = profile ?: return@launch
                val devId = prefsRepo.getDeviceId()
                val devName = prefsRepo.getDeviceName()
                CompanionHttpHelper.setDefaultDeviceIdentity(devId, devName)

                val profileKey = profileStreamKey(targetProfile)
                val sseAlreadyActive = streamController.isSystemStreamActiveFor(profileKey)
                val vlcStreamAlreadyActive = !isManual && streamController.isVlcStreamActiveFor(profileKey)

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

                val isRevoked = statusResult.isRevoked && targetProfile.authToken.isNotBlank()
                vlcPlaybackRepo.setCompanionOnline(online && !isRevoked)
                if (online && !isRevoked) {
                    vlcPlaybackRepo.setSupportsAtomicRepeatMode(statusResult.supportsRepeatMode)
                }
                if (!online) {
                    streamController.stopSystemEventStream()
                    streamController.stopVlcEventStream()
                    vlcPlaybackRepo.markDisconnected()
                } else if (!vlcStreamAlreadyActive && !isRevoked) {
                    vlcPlaybackRepo.updateStatus(vlcRes)
                }
                val effectiveVlcStreamActive = online && vlcStreamAlreadyActive
                val effectiveVlcRes = when {
                    !online -> vlcPlaybackRepo.vlcStatus.value.copy(isConnected = false, latencyMs = null)
                    !vlcStreamAlreadyActive && !isRevoked && vlcRes.isConnected -> vlcPlaybackRepo.vlcStatus.value
                    else -> vlcRes
                }

                uiState.update { applyConnectionStatusResult(it, targetProfile, statusResult, effectiveVlcRes, effectiveVlcStreamActive) }

                if (isRevoked) {
                    pairingCoordinator.handleCurrentDeviceRevoked(targetProfile, modeMismatch)
                    return@launch
                }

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
                    powerOffRecheckJob?.cancel()
                    powerOffRecheckJob = null
                    if (isManual || !sseAlreadyActive) {
                        fetchOnlineTelemetrySnapshot(targetProfile, devId, devName, systemRepo, uiState, ::handleRejectionError)
                    }
                    if (!sseAlreadyActive || isManual) {
                        streamController.startSystemEventStream(targetProfile, forceRestart = isManual)
                    }
                } else {
                    if (!statusResult.isAuthRejected && !statusResult.isRevoked) {
                        hostRebindCoordinator?.onTargetUnreachable(targetProfile, isManualRefresh = isManual)
                    }
                }

                if (online && effectiveVlcRes.isConnected) {
                    if (!streamController.isVlcStreamActiveFor(profileKey) || isManual) {
                        streamController.startVlcEventStream(targetProfile)
                    }
                } else {
                    streamController.stopVlcEventStream()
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
            streamController.stopAllStreams()
        }
        uiState.update { applyRejectionState(it, msg, isAuthFail) }
        onTriggerErrorHaptic()
        val formattedMsg = appContext?.getString(R.string.notif_server_rejection, msg)
            ?: "⚠️ Server Rejection: $msg"
        onShowNotification(formattedMsg, true)
    }

    fun startSystemEventStream(profile: PcProfile?, forceRestart: Boolean = false) =
        streamController.startSystemEventStream(profile, forceRestart)

    fun stopSystemEventStream() = streamController.stopSystemEventStream()

    fun startVlcEventStream(profile: PcProfile?) = streamController.startVlcEventStream(profile)

    fun stopVlcEventStream() = streamController.stopVlcEventStream()

    fun pairDevice(pin: String, requestedRole: String = "", sig: String = "", ts: Long = 0L) =
        pairingCoordinator.pairDevice(pin, requestedRole, sig, ts)

    fun connectFromQrPayload(payload: QrConnectionPayload) = pairingCoordinator.connectFromQrPayload(payload)

    fun revokeClient(targetDeviceId: String) = pairingCoordinator.revokeClient(targetDeviceId)

    fun updateDeviceName(newName: String) = pairingCoordinator.updateDeviceName(newName)

    fun refreshConnectedClients() = pairingCoordinator.refreshConnectedClients()

    fun onCleared() {
        streamController.onCleared()
        pingJob?.cancel()
        heartbeatJob?.cancel()
        wakeReconnectJob?.cancel()
        powerOffRecheckJob?.cancel()
        hostRebindCoordinator?.onCleared()
        pairingCoordinator.onCleared()
    }
}
