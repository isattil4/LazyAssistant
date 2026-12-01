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
import satti.ibraheem.data.PcProfileEntity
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
        nextStateVersion = {
            lastKnownStateVersion += 1L
            lastKnownStateVersion
        },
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

    fun populateDemoTelemetry(forceDefaults: Boolean = false) =
        demoCoordinator.populateDemoTelemetry(forceDefaults)

    fun clearDemoTelemetryIfNoProfile() = demoCoordinator.clearDemoTelemetryIfNoProfile()

    fun toggleDemoRole() = demoCoordinator.toggleDemoRole()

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
                lastCompanionUpdateCheckStatus = null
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
                if (!isAppInForeground.value || uiState.value.isCompanionOnline || uiState.value.isSimulatedMode) {
                    return@launch
                }
                refreshConnectionStatus(isManual = false)
            }
        }
    }

    fun startHeartbeat() {
        heartbeatJob?.cancel()
        if (!isAppInForeground.value) return
        heartbeatJob = scope.launch {
            while (isActive) {
                val interval = uiState.value.heartbeatIntervalSeconds.coerceAtLeast(1)
                delay(interval * 1000L)
                if (isAppInForeground.value &&
                    uiState.value.autoHeartbeatEnabled &&
                    !uiState.value.isSimulatedMode
                ) {
                    refreshConnectionStatus(isManual = false)
                }
            }
        }
    }

    fun selectProfile(profile: PcProfile) {
        onTriggerClickHaptic()
        resetTrackingForProfileSwitch()
        uiState.update { it.copy(selectedProfile = profile, deviceRole = profile.role) }
        scope.launch {
            prefsRepo.setDeviceRole(profile.role)
        }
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
        if (state.isSimulatedMode) {
            uiState.update {
                it.copy(lastCompanionUpdateCheckStatus = "Demo companion is up to date")
            }
            onShowNotification("Demo companion is up to date", false)
            return
        }
        val profile = state.selectedProfile
        if (profile == null || !state.isCompanionOnline) {
            onTriggerErrorHaptic()
            onShowNotification("Connect to your PC companion first to check for updates.", true)
            return
        }
        if (!state.deviceRole.equals("admin", ignoreCase = true)) {
            onTriggerErrorHaptic()
            onShowNotification("Admin role required to trigger a PC companion update check.", true)
            return
        }
        if (state.isCheckingCompanionUpdate) return

        updateCheckJob?.cancel()
        updateCheckJob = scope.launch {
            uiState.update {
                it.copy(
                    isCheckingCompanionUpdate = true,
                    lastCompanionUpdateCheckStatus = null
                )
            }
            try {
                val devId = prefsRepo.getDeviceId()
                val devName = prefsRepo.getDeviceName()
                systemRepo.checkCompanionUpdates(profile, devId, devName)
                    .onSuccess { res ->
                        val statusMsg = when (res.status) {
                            "update_available" -> res.availableUpdate?.let { "Update ready: v${it.version}" }
                                ?: "PC companion update available"
                            "up_to_date" -> "PC companion is up to date"
                            "unconfigured" -> res.error ?: "Update feed is not configured on PC"
                            "offline" -> res.error ?: "PC cannot reach update feed right now"
                            "error" -> res.error ?: "Update check failed on PC"
                            else -> res.error ?: "Update check completed"
                        }
                        val isErr = res.status == "error" || res.status == "offline"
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
                        uiState.update {
                            it.copy(
                                isCheckingCompanionUpdate = false,
                                lastCompanionUpdateCheckStatus = msg
                            )
                        }
                        onTriggerErrorHaptic()
                        onShowNotification(msg, true)
                    }
            } finally {
                uiState.update { it.copy(isCheckingCompanionUpdate = false) }
            }
        }
    }

    fun refreshConnectionStatus(isManual: Boolean = false) {
        if (!isManual && pingJob?.isActive == true && uiState.value.isManualRefreshing) {
            return
        }
        val isSimulated = uiState.value.isSimulatedMode
        val profile = uiState.value.selectedProfile
        if (!isSimulated && profile == null) {
            uiState.update { it.copy(isCheckingConnection = false, isManualRefreshing = false) }
            if (isManual) {
                onShowNotification("No PC selected. Add or select a computer first.", false)
            }
            return
        }

        pingJob?.cancel()
        val requestId = ++activePingRequestId

        if (isManual) {
            vlcPlaybackRepo.resetReconnection()
        }

        pingJob = scope.launch {
            uiState.update {
                it.copy(isCheckingConnection = true, isManualRefreshing = isManual)
            }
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
                    val vlcDeferred = if (vlcStreamAlreadyActive) {
                        null
                    } else {
                        async { vlcMediaRepo.getStatus(targetProfile, devId, devName) }
                    }
                    val status = statusDeferred.await()
                    val vlc = vlcDeferred?.await() ?: uiState.value.vlcStatus
                    status to vlc
                }

                val online = statusResult.isOnline
                val latency = statusResult.latencyMs
                val modeMismatch = statusResult.modeMismatchWarning

                if (statusResult.stateVersion > lastKnownStateVersion) {
                    lastKnownStateVersion = statusResult.stateVersion
                }

                uiState.update {
                    it.copy(
                        isCompanionOnline = online,
                        companionLatencyMs = latency,
                        companionServerVersion = if (online) statusResult.serverVersion else null,
                        companionApiVersion = if (online) statusResult.apiVersion else null,
                        companionUpdateAvailable = if (online) statusResult.availableUpdate else null,
                        lastCompanionUpdateCheckStatus = if (online) it.lastCompanionUpdateCheckStatus else null,
                        isVlcOnline = vlcRes.isConnected,
                        vlcLatencyMs = vlcRes.latencyMs ?: if (vlcStreamAlreadyActive) it.vlcLatencyMs else null,
                        vlcStatus = if (vlcRes.isConnected) vlcRes else it.vlcStatus.copy(
                            isConnected = false,
                            subtitleScalePercent = 100,
                            hasReportedSubtitleScale = false
                        ),
                        isCheckingConnection = false,
                        isManualRefreshing = false,
                        lastCheckedTimestamp = System.currentTimeMillis(),
                        modeMismatchWarning = modeMismatch,
                        deviceRole = when {
                            online -> statusResult.deviceRole
                            statusResult.isAuthRejected -> "guest"
                            else -> it.deviceRole
                        },
                        connectedClients = if (statusResult.isAuthRejected) emptyList() else it.connectedClients,
                        stateVersion = statusResult.stateVersion,
                        isSseConnected = if (online) it.isSseConnected else false,
                        connectionError = if (!online && !vlcRes.isConnected) {
                            modeMismatch ?: "Target ${targetProfile.host} unreachable. Verify PC IP and server script."
                        } else {
                            modeMismatch
                        }
                    )
                }

                if (statusResult.isRevoked && targetProfile.authToken.isNotBlank()) {
                    pairingCoordinator.handleCurrentDeviceRevoked(targetProfile, modeMismatch)
                    return@launch
                }

                if (!vlcStreamAlreadyActive) {
                    vlcPlaybackRepo.updateStatus(vlcRes)
                }

                val schedAction = statusResult.scheduledPowerAction
                val schedSec = statusResult.scheduledPowerSecondsRemaining
                if (online && schedAction != null && schedSec != null && schedSec > 0) {
                    onPowerTimerScheduled(schedAction, schedSec)
                }

                val resolvedRole = if (online && statusResult.deviceRole.isNotBlank()) {
                    statusResult.deviceRole
                } else {
                    targetProfile.role
                }
                val resolvedPrefix = if (online && statusResult.subnetPrefixLength != null) {
                    statusResult.subnetPrefixLength
                } else {
                    targetProfile.subnetPrefixLength
                }
                val resolvedServerId = if (online && statusResult.serverId.isNotBlank()) {
                    statusResult.serverId
                } else {
                    targetProfile.serverId
                }
                val resolvedDiscoveryKey = if (online && statusResult.discoveryKey.isNotBlank()) {
                    statusResult.discoveryKey
                } else {
                    targetProfile.discoveryKey
                }
                if (online && resolvedServerId.isNotBlank()) {
                    if (!statusResult.peerCertFingerprint.isNullOrBlank()) {
                        TofuCertStore.recordServerFingerprint(resolvedServerId, statusResult.peerCertFingerprint)
                    } else {
                        TofuCertStore.recordServerPin(resolvedServerId, targetProfile.host)
                    }
                }
                if (online && (
                        resolvedRole != targetProfile.role ||
                        resolvedPrefix != targetProfile.subnetPrefixLength ||
                        resolvedServerId != targetProfile.serverId ||
                        resolvedDiscoveryKey != targetProfile.discoveryKey
                    )
                ) {
                    val updatedProfile = targetProfile.copy(
                        role = resolvedRole,
                        subnetPrefixLength = resolvedPrefix,
                        serverId = resolvedServerId,
                        discoveryKey = resolvedDiscoveryKey
                    )
                    dao.updateProfile(PcProfileEntity.fromDomainEncrypted(updatedProfile))
                    uiState.update { it.copy(selectedProfile = updatedProfile) }
                    vlcPlaybackRepo.setActiveProfile(updatedProfile, uiState.value.isSimulatedMode)
                }

                if (modeMismatch != null) {
                    onTriggerErrorHaptic()
                    if (isManual) {
                        onShowNotification("⚠️ Server Rejection: $modeMismatch", true)
                    }
                }

                if (online) {
                    wakeReconnectJob?.cancel()
                    wakeReconnectJob = null
                    if (isManual || !sseAlreadyActive) {
                        coroutineScope {
                            val audioDeferred = async { systemRepo.getSystemAudio(targetProfile) }
                            val brightnessDeferred = async { systemRepo.getDisplayBrightnessStatus(targetProfile) }
                            val clientsDeferred = async { systemRepo.getClients(targetProfile, devId, devName) }

                            audioDeferred.await().onSuccess { audio ->
                                uiState.update { it.copy(systemAudio = audio) }
                            }.onFailure { err -> handleRejectionError(err.message) }

                            brightnessDeferred.await().onSuccess { brightnessState ->
                                uiState.update {
                                    it.copy(
                                        displayBrightnessState = brightnessState,
                                        displayBrightness = brightnessState.effectiveBrightness
                                    )
                                }
                            }.onFailure { err -> handleRejectionError(err.message) }

                            clientsDeferred.await().onSuccess { clients ->
                                uiState.update { it.copy(connectedClients = clients) }
                            }
                        }
                    }

                    if (!sseAlreadyActive || isManual) {
                        startSystemEventStream(targetProfile, forceRestart = isManual)
                    }
                } else {
                    stopSystemEventStream()
                    if (!statusResult.isAuthRejected && !statusResult.isRevoked) {
                        hostRebindCoordinator?.onTargetUnreachable(
                            profile = targetProfile,
                            isManualRefresh = isManual
                        )
                    }
                }

                if (vlcRes.isConnected) {
                    if (activeVlcStreamProfileKey != profileKey || isManual || !vlcPlaybackRepo.isEventStreamActive()) {
                        startVlcEventStream(targetProfile)
                    }
                } else {
                    stopVlcEventStream()
                }

                if (isManual) {
                    if (modeMismatch != null) {
                        onTriggerErrorHaptic()
                        onShowNotification("⚠️ Connection Mode Mismatch: $modeMismatch", true)
                    } else if (online || vlcRes.isConnected) {
                        onTriggerSuccessHaptic()
                        onShowNotification(
                            "Connected to ${targetProfile.name} (${latency ?: vlcRes.latencyMs ?: 0}ms)",
                            false
                        )
                    } else {
                        onTriggerErrorHaptic()
                        onShowNotification("Connection failed: PC is unreachable at ${targetProfile.host}", true)
                    }
                }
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
            onStatus = { status ->
                uiState.update { it.copy(isVlcOnline = true, vlcStatus = status) }
            },
            onError = { errMsg ->
                if (activeVlcStreamProfileKey == key) {
                    activeVlcStreamProfileKey = null
                }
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
        val isRevoked = msg.contains("revoked", ignoreCase = true)
        val isAuthFail = isRevoked ||
            msg.contains("Authentication required", ignoreCase = true) ||
            msg.contains("Unauthorized", ignoreCase = true)
        if (isAuthFail ||
            msg.contains("Mismatch", ignoreCase = true) ||
            msg.contains("Forbidden", ignoreCase = true) ||
            msg.contains("TLS certificate changed", ignoreCase = true)
        ) {
            if (isRevoked) {
                val profile = uiState.value.selectedProfile
                if (profile != null) {
                    scope.launch {
                        pairingCoordinator.handleCurrentDeviceRevoked(profile, msg)
                    }
                    return
                }
            }
            if (isAuthFail) {
                stopSystemEventStream()
                stopVlcEventStream()
            }
            uiState.update {
                it.copy(
                    modeMismatchWarning = msg,
                    isCompanionOnline = if (isAuthFail) false else it.isCompanionOnline,
                    isSseConnected = if (isAuthFail) false else it.isSseConnected,
                    isVlcOnline = if (isAuthFail) false else it.isVlcOnline,
                    deviceRole = if (isAuthFail) "guest" else it.deviceRole,
                    connectedClients = if (isAuthFail) emptyList() else it.connectedClients
                )
            }
            onTriggerErrorHaptic()
            onShowNotification("⚠️ Server Rejection: $msg", true)
        }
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
        if (!forceRestart && sseEventsJob?.isActive == true && activeSseProfileKey == key) {
            return
        }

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
                    if (event.event == "auth_rejected") {
                        pairingCoordinator.handleCurrentDeviceRevoked(profile, event.powerAction)
                        return@collect
                    }
                    if (event.event == "client_revoked" && event.targetDeviceId == devId) {
                        pairingCoordinator.handleCurrentDeviceRevoked(profile)
                        return@collect
                    }
                    uiState.update { it.copy(isSseConnected = true) }
                    if (event.version >= lastKnownStateVersion) {
                        lastKnownStateVersion = event.version
                        uiState.update { current ->
                            var updatedAudio = current.systemAudio
                            if (event.volume != null) {
                                updatedAudio = updatedAudio.copy(volume = event.volume, isMuted = event.muted ?: false)
                            } else if (event.muted != null) {
                                updatedAudio = updatedAudio.copy(isMuted = event.muted)
                            }
                            var updatedBrightness = current.displayBrightness
                            var updatedBrightnessState = current.displayBrightnessState
                            if (event.brightness != null) {
                                updatedBrightness = event.brightness
                                updatedBrightnessState = updatedBrightnessState.copy(currentBrightness = event.brightness)
                            }
                            current.copy(
                                systemAudio = updatedAudio,
                                displayBrightness = updatedBrightness,
                                displayBrightnessState = updatedBrightnessState,
                                stateVersion = event.version,
                                isSseConnected = true
                            )
                        }
                        if (event.vlcEndAction != null) {
                            vlcPlaybackRepo.updateEndActionFromSystemEvent(event.vlcEndAction)
                        }
                        if (event.event == "power_action" || event.event == "initial_state") {
                            when (event.powerAction?.lowercase()) {
                                "cancel" -> onPowerTimerCancelled()
                                "shutdown" -> if ((event.powerDelaySeconds ?: 0) > 0) {
                                    onPowerTimerScheduled(PowerAction.SHUTDOWN, event.powerDelaySeconds!!)
                                }
                                "restart" -> if ((event.powerDelaySeconds ?: 0) > 0) {
                                    onPowerTimerScheduled(PowerAction.RESTART, event.powerDelaySeconds!!)
                                }
                            }
                        }
                        if (event.event == "client_paired" || event.event == "client_revoked") {
                            refreshConnectedClients()
                        }
                    }
                }
        }
    }

    fun pairDevice(pin: String, requestedRole: String = "", sig: String = "", ts: Long = 0L) =
        pairingCoordinator.pairDevice(pin, requestedRole, sig, ts)

    fun connectFromQrPayload(payload: QrConnectionPayload) =
        pairingCoordinator.connectFromQrPayload(payload)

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
