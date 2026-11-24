package satti.ibraheem.viewmodel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.DisplayMonitor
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
    private val onPowerTimerCancelled: () -> Unit = {}
) {
    private var pingJob: Job? = null
    private var heartbeatJob: Job? = null
    private var sseEventsJob: Job? = null
    private var clientsJob: Job? = null
    private var wakeReconnectJob: Job? = null

    private var activeSseProfileKey: String? = null
    private var activeVlcStreamProfileKey: String? = null

    @Volatile
    private var lastKnownStateVersion: Long = 0L

    private var activePingRequestId: Long = 0L

    fun profileStreamKey(profile: PcProfile): String =
        "${profile.id}|${profile.host}|${profile.agentPort}|${profile.useHttps}|${profile.authToken}"

    fun incrementStateVersion() {
        lastKnownStateVersion++
    }

    fun resetTrackingForProfileSwitch() {
        lastKnownStateVersion = 0L
        wakeReconnectJob?.cancel()
        wakeReconnectJob = null
        stopSystemEventStream()
        stopVlcEventStream()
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
                it.copy(
                    isCheckingConnection = true,
                    isManualRefreshing = isManual
                )
            }
            try {
                if (uiState.value.isSimulatedMode) {
                    delay(250)
                    uiState.update {
                        it.copy(
                            isCompanionOnline = true,
                            companionLatencyMs = 8L,
                            isVlcOnline = true,
                            vlcLatencyMs = 12L,
                            isCheckingConnection = false,
                            isManualRefreshing = false,
                            lastCheckedTimestamp = System.currentTimeMillis(),
                            connectionError = null,
                            displayBrightnessState = DisplayBrightnessState(
                                isSupported = true,
                                currentBrightness = 80,
                                selectedMonitorId = null,
                                monitors = listOf(
                                    DisplayMonitor("0", "LG UltraWide 34\"", 80),
                                    DisplayMonitor("1", "Dell 27\" 4K", 65)
                                )
                            )
                        )
                    }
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

                // Probe companion /status (and /vlc/status unless live VLC SSE is already streaming)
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
                        isVlcOnline = vlcRes.isConnected,
                        vlcLatencyMs = vlcRes.latencyMs ?: if (vlcStreamAlreadyActive) it.vlcLatencyMs else null,
                        vlcStatus = if (vlcRes.isConnected) vlcRes else it.vlcStatus.copy(isConnected = false),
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
                    handleCurrentDeviceRevoked(targetProfile, modeMismatch)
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

                if (online && statusResult.deviceRole.isNotBlank() && statusResult.deviceRole != targetProfile.role) {
                    val updatedProfile = targetProfile.copy(role = statusResult.deviceRole)
                    dao.updateProfile(PcProfileEntity.fromDomain(updatedProfile))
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
                            }.onFailure { err ->
                                handleRejectionError(err.message)
                            }

                            brightnessDeferred.await().onSuccess { brightnessState ->
                                uiState.update {
                                    it.copy(
                                        displayBrightnessState = brightnessState,
                                        displayBrightness = brightnessState.effectiveBrightness
                                    )
                                }
                            }.onFailure { err ->
                                handleRejectionError(err.message)
                            }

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
                        onShowNotification("Connected to ${targetProfile.name} (${latency ?: vlcRes.latencyMs ?: 0}ms)", false)
                    } else {
                        onTriggerErrorHaptic()
                        onShowNotification("Connection failed: PC is unreachable at ${targetProfile.host}", true)
                    }
                }
            } finally {
                if (activePingRequestId == requestId) {
                    uiState.update {
                        it.copy(
                            isCheckingConnection = false,
                            isManualRefreshing = false
                        )
                    }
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
                        vlcStatus = it.vlcStatus.copy(isConnected = false)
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
                        handleCurrentDeviceRevoked(profile, msg)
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

    private suspend fun handleCurrentDeviceRevoked(profile: PcProfile, customMessage: String? = null) {
        val msg = customMessage?.takeIf { it.isNotBlank() }
            ?: "Access revoked: This device was revoked by the PC host. Re-pair with 4-digit PIN or QR code to reconnect."
        stopSystemEventStream()
        stopVlcEventStream()
        prefsRepo.setDeviceRole("guest")
        prefsRepo.setDeviceToken("")
        val revokedProfile = if (profile.authToken.isNotBlank() || !profile.role.equals("guest", ignoreCase = true)) {
            val cleared = profile.copy(authToken = "", role = "guest")
            dao.updateProfile(PcProfileEntity.fromDomain(cleared))
            cleared
        } else {
            profile
        }
        vlcPlaybackRepo.setActiveProfile(revokedProfile, uiState.value.isSimulatedMode)
        uiState.update {
            it.copy(
                selectedProfile = if (it.selectedProfile?.id == revokedProfile.id) revokedProfile else it.selectedProfile,
                isCompanionOnline = false,
                isVlcOnline = false,
                isSseConnected = false,
                deviceRole = "guest",
                connectedClients = emptyList(),
                modeMismatchWarning = msg,
                connectionError = msg
            )
        }
        onTriggerErrorHaptic()
        onShowNotification("⚠️ $msg", true)
    }

    fun stopSystemEventStream() {
        sseEventsJob?.cancel()
        sseEventsJob = null
        activeSseProfileKey = null
        if (uiState.value.isSseConnected) {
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
                        handleCurrentDeviceRevoked(profile, event.powerAction)
                        return@collect
                    }
                    if (event.event == "client_revoked" && event.targetDeviceId == devId) {
                        handleCurrentDeviceRevoked(profile)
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

    fun pairDevice(pin: String, requestedRole: String = "", sig: String = "", ts: Long = 0L) {
        val profile = uiState.value.selectedProfile ?: return
        onTriggerClickHaptic()
        scope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            uiState.update { it.copy(isExecutingAction = true) }
            val res = systemRepo.pairDevice(profile, pin, devId, devName, requestedRole, sig, ts)
            uiState.update { it.copy(isExecutingAction = false) }
            res.onSuccess { pairRes ->
                onTriggerSuccessHaptic()
                prefsRepo.setDeviceRole(pairRes.role)
                val newAuthToken = pairRes.token.ifBlank { profile.authToken }
                if (pairRes.token.isNotBlank()) {
                    prefsRepo.setDeviceToken(pairRes.token)
                }
                val updatedProfile = profile.copy(
                    authToken = newAuthToken,
                    isE2eeEnabled = false,
                    encryptionKey = "",
                    role = pairRes.role
                )
                dao.updateProfile(PcProfileEntity.fromDomain(updatedProfile))
                uiState.update {
                    it.copy(
                        selectedProfile = updatedProfile,
                        deviceRole = pairRes.role,
                        modeMismatchWarning = null
                    )
                }
                vlcPlaybackRepo.setActiveProfile(updatedProfile, uiState.value.isSimulatedMode)
                onShowNotification("Paired with ${profile.name} as ${pairRes.role.uppercase()}", false)
                refreshConnectedClients()
                refreshConnectionStatus(isManual = false)
            }.onFailure { err ->
                onTriggerErrorHaptic()
                onShowNotification("Pairing failed: ${err.message}", true)
            }
        }
    }

    fun connectFromQrPayload(payload: QrConnectionPayload) {
        scope.launch {
            onTriggerSuccessHaptic()
            TofuCertStore.clearPin(payload.host)

            val existingList = dao.getAllProfiles().first()
            val baseDomain = payload.toDomainProfile()
            val nameCount = existingList.count { it.name.startsWith(baseDomain.name) }
            val uniqueName = if (nameCount > 0) {
                "${baseDomain.name} (${payload.role.replaceFirstChar { it.uppercase() }}${if (nameCount > 1) " $nameCount" else ""})"
            } else {
                baseDomain.name
            }
            val profileToSave = baseDomain.copy(
                id = 0L,
                name = uniqueName,
                isDefault = existingList.isEmpty(),
                isE2eeEnabled = false,
                encryptionKey = "",
                useHttps = payload.useHttps,
                role = payload.role
            )
            val newId = dao.insertProfile(PcProfileEntity.fromDomain(profileToSave))
            val finalProfile = profileToSave.copy(id = newId)

            resetTrackingForProfileSwitch()

            uiState.update {
                it.copy(
                    selectedProfile = finalProfile,
                    deviceRole = payload.role,
                    isSimulatedMode = false,
                    demoModeUserExplicitlyEnabled = false,
                    modeMismatchWarning = null
                )
            }
            vlcPlaybackRepo.setActiveProfile(finalProfile, false)
            prefsRepo.setDemoModeExplicit(false)
            prefsRepo.setDeviceRole(payload.role)
            if (payload.token.isNotBlank()) {
                prefsRepo.setDeviceToken(payload.token)
            }

            onShowNotification("Added & connected to ${finalProfile.name} as ${payload.role.uppercase()}", false)

            val pairPin = payload.pin.ifBlank { if (payload.role == "guest") "guest" else "" }
            if (payload.token.isBlank() || payload.pin.isNotBlank() || payload.sig.isNotBlank()) {
                pairDevice(pairPin, requestedRole = payload.role, sig = payload.sig, ts = payload.ts)
            } else {
                refreshConnectionStatus(isManual = true)
            }
        }
    }

    fun revokeClient(targetDeviceId: String) {
        val profile = uiState.value.selectedProfile ?: return
        onTriggerClickHaptic()
        scope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            systemRepo.revokeClient(profile, targetDeviceId, devId, devName)
                .onSuccess {
                    onTriggerSuccessHaptic()
                    onShowNotification("Revoked device remote access", false)
                    refreshConnectedClients()
                }
                .onFailure { err ->
                    onTriggerErrorHaptic()
                    onShowNotification("Revoke failed: ${err.message}", true)
                }
        }
    }

    fun updateDeviceName(newName: String) {
        onTriggerClickHaptic()
        scope.launch {
            prefsRepo.setDeviceName(newName)
            val resolvedId = uiState.value.deviceId.ifBlank { prefsRepo.getDeviceId() }
            CompanionHttpHelper.setDefaultDeviceIdentity(resolvedId, newName)
            vlcPlaybackRepo.setDeviceIdentity(resolvedId, newName)
            uiState.update { it.copy(deviceId = resolvedId, deviceName = newName) }
            onShowNotification("Device name updated to '$newName'", false)
            refreshConnectedClients()
        }
    }

    fun refreshConnectedClients() {
        val profile = uiState.value.selectedProfile ?: return
        if (uiState.value.isSimulatedMode) return
        clientsJob?.cancel()
        clientsJob = scope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            systemRepo.getClients(profile, devId, devName)
                .onSuccess { clients ->
                    uiState.update { it.copy(connectedClients = clients) }
                }
                .onFailure { err ->
                    handleRejectionError(err.message)
                }
        }
    }

    fun onCleared() {
        sseEventsJob?.cancel()
        pingJob?.cancel()
        heartbeatJob?.cancel()
        clientsJob?.cancel()
    }
}
