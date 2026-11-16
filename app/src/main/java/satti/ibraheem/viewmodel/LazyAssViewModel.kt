package satti.ibraheem.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.DisplayMonitor
import satti.ibraheem.model.LogLevel
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.network.TofuCertStore
import satti.ibraheem.service.VlcMediaNotificationManager
import satti.ibraheem.util.AppLogger
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.util.ProfileBackupUtil
import satti.ibraheem.util.QrConnectionPayload

class LazyAssViewModel(
    application: Application,
    private val prefsRepo: LazyAssPreferencesRepository,
    private val systemRepo: PcSystemRepository,
    private val vlcPlaybackRepo: VlcPlaybackRepository,
    private val vlcMediaRepo: VlcMediaRepository,
    private val hapticManager: HapticFeedbackManager,
    private val dao: PcProfileDao
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        prefsRepo = LazyAssPreferencesRepository.getInstance(application),
        systemRepo = PcSystemRepository(),
        vlcPlaybackRepo = VlcPlaybackRepository.getInstance(application),
        vlcMediaRepo = VlcMediaRepository(),
        hapticManager = HapticFeedbackManager(application),
        dao = AppDatabase.getInstance(application).pcProfileDao()
    )

    private val _uiState = MutableStateFlow(LazyAssUiState())
    val uiState: StateFlow<LazyAssUiState> = _uiState.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)

    private var pingJob: Job? = null
    private var timerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var volumeJob: Job? = null
    private var brightnessJob: Job? = null
    private var sseEventsJob: Job? = null
    private var clientsJob: Job? = null

    private var activeSseProfileKey: String? = null
    private var activeVlcStreamProfileKey: String? = null
    private var lastKnownStateVersion: Long = 0L

    init {
        NetworkClientProvider.init(application)
        observeVlcTargetSync()
        observeSettings()
        observeProfiles()
        observePlaybackState()
        observeLogs()
        initDeviceIdentity()
        startHeartbeat()
    }

    private fun observeVlcTargetSync() {
        viewModelScope.launch {
            _uiState
                .map { it.selectedProfile to it.isSimulatedMode }
                .distinctUntilChanged()
                .collect { (profile, simulated) ->
                    vlcPlaybackRepo.setActiveProfile(profile, simulated)
                }
        }
        viewModelScope.launch {
            vlcPlaybackRepo.commandErrors.collect { errMsg ->
                triggerErrorHaptic()
                handleRejectionError(errMsg)
                showNotification(errMsg, isError = true)
            }
        }
    }

    private fun profileStreamKey(profile: PcProfile): String =
        "${profile.id}|${profile.host}|${profile.agentPort}|${profile.useHttps}|${profile.authToken}"

    fun setForegroundState(inForeground: Boolean) {
        if (_isAppInForeground.value == inForeground) return
        _isAppInForeground.value = inForeground
        if (inForeground) {
            AppLogger.d("Lifecycle", "App entered foreground - resuming monitoring")
            startHeartbeat()
            if (!_uiState.value.isSimulatedMode && _uiState.value.selectedProfile != null) {
                refreshConnectionStatus(isManual = false)
            }
        } else {
            AppLogger.d("Lifecycle", "App entered background - pausing heartbeat and SSE listeners")
            heartbeatJob?.cancel()
            heartbeatJob = null
            stopSystemEventStream()
            stopVlcEventStream()
        }
    }

    private fun observeLogs() {
        viewModelScope.launch {
            AppLogger.logs.collectLatest { logs ->
                _uiState.update { it.copy(appLogs = logs) }
            }
        }
    }

    private fun initDeviceIdentity() {
        viewModelScope.launch {
            val id = prefsRepo.getDeviceId()
            val name = prefsRepo.getDeviceName()
            val settings = prefsRepo.getSettings()
            CompanionHttpHelper.setDefaultDeviceIdentity(id, name)
            vlcPlaybackRepo.setDeviceIdentity(id, name)
            _uiState.update { it.copy(deviceId = id, deviceName = name, deviceRole = settings.deviceRole) }
            AppLogger.i("LazyAssApp", "Initialized device identity: $name ($id)")
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            prefsRepo.settingsFlow.collectLatest { settings ->
                AppLogger.setDebugMode(settings.isDebugMode)
                AppLogger.setMinLogLevel(settings.logLevel)
                _uiState.update { current ->
                    current.copy(
                        hapticEnabled = settings.hapticEnabled,
                        hapticIntensity = settings.hapticIntensity,
                        hapticOnButtons = settings.hapticOnButtons,
                        hapticOnSliders = settings.hapticOnSliders,
                        hapticOnPowerActions = settings.hapticOnPowerActions,
                        autoHeartbeatEnabled = settings.autoHeartbeatEnabled,
                        heartbeatIntervalSeconds = settings.heartbeatIntervalSeconds,
                        vlcSeekSeconds = settings.vlcSeekSeconds,
                        isSimulatedMode = settings.demoModeUserExplicitlyEnabled,
                        demoModeUserExplicitlyEnabled = settings.demoModeUserExplicitlyEnabled,
                        themeMode = settings.themeMode,
                        isAmoledDark = settings.isAmoledDark,
                        isDynamicColor = settings.isDynamicColor,
                        isPortraitLocked = settings.isPortraitLocked,
                        quickTilesRequireUnlock = settings.quickTilesRequireUnlock,
                        quickTilesShutdownDelaySeconds = settings.quickTilesShutdownDelaySeconds,
                        quickTilesRestartDelaySeconds = settings.quickTilesRestartDelaySeconds,
                        controlOrder = settings.controlOrder,
                        isDebugMode = settings.isDebugMode,
                        logLevel = settings.logLevel
                    )
                }
                vlcPlaybackRepo.setSeekSeconds(settings.vlcSeekSeconds)
                vlcPlaybackRepo.setActiveProfile(
                    _uiState.value.selectedProfile,
                    settings.demoModeUserExplicitlyEnabled
                )
            }
        }
    }

    private fun observeProfiles() {
        viewModelScope.launch {
            dao.getAllProfiles().collectLatest { entities ->
                val alreadyInitialized = prefsRepo.hasInitializedProfiles()
                if (entities.isEmpty() && !alreadyInitialized) {
                    val defaultProfile = PcProfileEntity(
                        name = "My Desktop PC",
                        host = "192.168.1.100",
                        agentPort = 5000,
                        vlcPort = 8080,
                        vlcPassword = "",
                        macAddress = "00:11:22:33:44:55",
                        osType = "WINDOWS",
                        isDefault = true
                    )
                    dao.insertProfile(defaultProfile)
                    prefsRepo.markProfilesInitialized()
                } else if (entities.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            profiles = emptyList(),
                            selectedProfile = null
                        )
                    }
                    vlcPlaybackRepo.setActiveProfile(null, _uiState.value.demoModeUserExplicitlyEnabled)
                    stopSystemEventStream()
                    stopVlcEventStream()
                } else {
                    val domainProfiles = entities.map { it.toDomain() }
                    val currentSelected = _uiState.value.selectedProfile
                    val selected = domainProfiles.find { it.id == currentSelected?.id }
                        ?: domainProfiles.find { it.isDefault }
                        ?: domainProfiles.firstOrNull()

                    val isSimulated = _uiState.value.demoModeUserExplicitlyEnabled
                    val profileChanged = currentSelected == null ||
                        currentSelected.id != selected?.id ||
                        currentSelected.host != selected?.host ||
                        currentSelected.agentPort != selected?.agentPort ||
                        currentSelected.useHttps != selected?.useHttps ||
                        currentSelected.authToken != selected?.authToken

                    val repoOutOfSync = vlcPlaybackRepo.activeProfile != selected ||
                        vlcPlaybackRepo.isSimulatedMode != isSimulated

                    _uiState.update {
                        it.copy(
                            profiles = domainProfiles,
                            selectedProfile = selected,
                            isSimulatedMode = isSimulated
                        )
                    }

                    if (profileChanged || repoOutOfSync) {
                        vlcPlaybackRepo.setActiveProfile(selected, isSimulated)
                    }

                    if (profileChanged) {
                        lastKnownStateVersion = 0L
                        stopSystemEventStream()
                        stopVlcEventStream()
                        if (_isAppInForeground.value) {
                            refreshConnectionStatus(isManual = false)
                        }
                    }
                }
            }
        }
    }

    private fun observePlaybackState() {
        viewModelScope.launch {
            vlcPlaybackRepo.vlcStatus.collectLatest { status ->
                _uiState.update { current ->
                    current.copy(
                        vlcStatus = status,
                        isVlcOnline = status.isConnected,
                        vlcLatencyMs = status.latencyMs ?: current.vlcLatencyMs
                    )
                }
            }
        }
        viewModelScope.launch {
            vlcPlaybackRepo.playlist.collectLatest { list ->
                _uiState.update { it.copy(vlcPlaylist = list) }
            }
        }
        viewModelScope.launch {
            vlcPlaybackRepo.isLoadingPlaylist.collectLatest { loading ->
                _uiState.update { it.copy(isLoadingPlaylist = loading) }
            }
        }
        viewModelScope.launch {
            vlcPlaybackRepo.reconnectionState.collectLatest { recon ->
                _uiState.update { it.copy(reconnectionState = recon) }
            }
        }
    }

    // --- HAPTIC TRIGGER METHODS ---

    fun triggerClickHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled && state.hapticOnButtons) {
            hapticManager.performClick(true, state.hapticIntensity)
        }
    }

    fun triggerPowerHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled && state.hapticOnPowerActions) {
            hapticManager.performPowerAction(true, state.hapticIntensity)
        }
    }

    fun triggerSliderTickHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled && state.hapticOnSliders) {
            hapticManager.performSliderTick(true, state.hapticIntensity)
        }
    }

    fun triggerSuccessHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled) {
            hapticManager.performSuccess(true)
        }
    }

    fun triggerErrorHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled) {
            hapticManager.performError(true)
        }
    }

    // --- SETTINGS DISPATCHERS ---

    fun setHapticEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHapticEnabled(enabled) }
        if (enabled) {
            hapticManager.performClick(true, _uiState.value.hapticIntensity)
        }
    }

    fun setHapticIntensity(intensity: HapticIntensity) {
        viewModelScope.launch { prefsRepo.setHapticIntensity(intensity) }
        hapticManager.performPowerAction(true, intensity)
    }

    fun setHapticOnButtons(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHapticOnButtons(enabled) }
        triggerClickHaptic()
    }

    fun setHapticOnSliders(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHapticOnSliders(enabled) }
        triggerSliderTickHaptic()
    }

    fun setHapticOnPowerActions(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHapticOnPowerActions(enabled) }
        triggerPowerHaptic()
    }

    fun testHapticFeedback(intensity: HapticIntensity) {
        hapticManager.performPowerAction(true, intensity)
    }

    fun setAutoHeartbeatEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoHeartbeatEnabled(enabled) }
        triggerClickHaptic()
        if (enabled && _isAppInForeground.value) {
            refreshConnectionStatus(isManual = false)
        }
    }

    fun setHeartbeatInterval(seconds: Int) {
        val clamped = seconds.coerceIn(1, 120)
        viewModelScope.launch { prefsRepo.setHeartbeatIntervalSeconds(clamped) }
        triggerClickHaptic()
        if (_isAppInForeground.value) {
            startHeartbeat()
        }
    }

    fun setVlcSeekSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 300)
        viewModelScope.launch { prefsRepo.setVlcSeekSeconds(clamped) }
        triggerClickHaptic()
    }

    fun setDemoModeEnabled(enabled: Boolean) {
        _uiState.update {
            it.copy(
                isSimulatedMode = enabled,
                demoModeUserExplicitlyEnabled = enabled
            )
        }
        viewModelScope.launch { prefsRepo.setDemoModeExplicit(enabled) }
        triggerClickHaptic()
        if (enabled) {
            stopSystemEventStream()
            stopVlcEventStream()
        }
        vlcPlaybackRepo.setActiveProfile(_uiState.value.selectedProfile, enabled)
        if (!enabled && _isAppInForeground.value) {
            refreshConnectionStatus(isManual = false)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
        triggerClickHaptic()
    }

    fun setAmoledDark(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAmoledDark(enabled) }
        triggerClickHaptic()
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDynamicColor(enabled) }
        triggerClickHaptic()
    }

    fun setPortraitLocked(locked: Boolean) {
        viewModelScope.launch { prefsRepo.setPortraitLocked(locked) }
        triggerClickHaptic()
    }

    fun setQuickTilesRequireUnlock(require: Boolean) {
        viewModelScope.launch { prefsRepo.setQuickTilesRequireUnlock(require) }
        triggerClickHaptic()
    }

    fun setQuickTilesShutdownDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 300)
        viewModelScope.launch { prefsRepo.setQuickTilesShutdownDelaySeconds(clamped) }
        triggerClickHaptic()
    }

    fun setQuickTilesRestartDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 300)
        viewModelScope.launch { prefsRepo.setQuickTilesRestartDelaySeconds(clamped) }
        triggerClickHaptic()
    }

    // --- DASHBOARD REORDERING ---

    fun reorderControls(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        val current = _uiState.value.controlOrder.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        viewModelScope.launch { prefsRepo.setControlOrder(current) }
        triggerClickHaptic()
    }

    fun moveControl(element: DashboardControlElement, direction: Int) {
        val current = _uiState.value.controlOrder.toMutableList()
        val index = current.indexOf(element)
        if (index == -1) return
        val targetIndex = (index + direction).coerceIn(0, current.size - 1)
        if (targetIndex != index) {
            current.removeAt(index)
            current.add(targetIndex, element)
            viewModelScope.launch { prefsRepo.setControlOrder(current) }
            triggerClickHaptic()
        }
    }

    fun resetControlOrder() {
        val defaultList = DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
        viewModelScope.launch { prefsRepo.setControlOrder(defaultList) }
        triggerClickHaptic()
    }

    // --- CONNECTION MONITORING & PROFILES ---

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        if (!_isAppInForeground.value) return
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                val interval = _uiState.value.heartbeatIntervalSeconds.coerceAtLeast(1)
                delay(interval * 1000L)
                if (_isAppInForeground.value &&
                    _uiState.value.autoHeartbeatEnabled &&
                    !_uiState.value.isSimulatedMode
                ) {
                    refreshConnectionStatus(isManual = false)
                }
            }
        }
    }

    fun selectProfile(profile: PcProfile) {
        triggerClickHaptic()
        lastKnownStateVersion = 0L
        stopSystemEventStream()
        stopVlcEventStream()
        _uiState.update { it.copy(selectedProfile = profile, deviceRole = profile.role) }
        viewModelScope.launch {
            prefsRepo.setDeviceRole(profile.role)
        }
        vlcPlaybackRepo.setActiveProfile(profile, _uiState.value.isSimulatedMode)
        refreshConnectionStatus(isManual = true)
    }

    fun toggleSimulatedMode() {
        triggerClickHaptic()
        val next = !_uiState.value.isSimulatedMode
        setDemoModeEnabled(next)
    }

    fun retrustCurrentHostCert() {
        val profile = _uiState.value.selectedProfile ?: return
        TofuCertStore.clearPin(profile.host)
        refreshConnectionStatus(isManual = true)
    }

    fun refreshConnectionStatus(isManual: Boolean = false) {
        val profile = _uiState.value.selectedProfile ?: return
        pingJob?.cancel()

        if (isManual) {
            vlcPlaybackRepo.resetReconnection()
        }

        pingJob = viewModelScope.launch {
            _uiState.update { it.copy(isCheckingConnection = true) }

            if (_uiState.value.isSimulatedMode) {
                delay(250)
                _uiState.update {
                    it.copy(
                        isCompanionOnline = true,
                        companionLatencyMs = 8L,
                        isVlcOnline = true,
                        vlcLatencyMs = 12L,
                        isCheckingConnection = false,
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
                    triggerSuccessHaptic()
                    showNotification("Connection active: 8ms latency [Simulator]")
                }
                return@launch
            }

            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            CompanionHttpHelper.setDefaultDeviceIdentity(devId, devName)

            // Probe companion /status and /vlc/status concurrently
            val (statusResult, vlcRes) = coroutineScope {
                val statusDeferred = async { systemRepo.checkStatus(profile, devId, devName) }
                val vlcDeferred = async { vlcMediaRepo.getStatus(profile, devId, devName) }
                statusDeferred.await() to vlcDeferred.await()
            }

            val online = statusResult.isOnline
            val latency = statusResult.latencyMs
            val modeMismatch = statusResult.modeMismatchWarning

            if (statusResult.stateVersion > lastKnownStateVersion) {
                lastKnownStateVersion = statusResult.stateVersion
            }

            val profileKey = profileStreamKey(profile)
            val sseAlreadyActive = _uiState.value.isSseConnected &&
                sseEventsJob?.isActive == true &&
                activeSseProfileKey == profileKey

            _uiState.update {
                it.copy(
                    isCompanionOnline = online,
                    companionLatencyMs = latency,
                    isVlcOnline = vlcRes.isConnected,
                    vlcLatencyMs = vlcRes.latencyMs,
                    vlcStatus = if (vlcRes.isConnected) vlcRes else it.vlcStatus.copy(isConnected = false),
                    isCheckingConnection = false,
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
                        modeMismatch ?: "Target ${profile.host} unreachable. Verify PC IP and server script."
                    } else {
                        modeMismatch
                    }
                )
            }

            if (statusResult.isRevoked && profile.authToken.isNotBlank()) {
                handleCurrentDeviceRevoked(profile, modeMismatch)
                return@launch
            }

            vlcPlaybackRepo.updateStatus(vlcRes)

            if (online && statusResult.deviceRole.isNotBlank() && statusResult.deviceRole != profile.role) {
                val updatedProfile = profile.copy(role = statusResult.deviceRole)
                dao.updateProfile(PcProfileEntity.fromDomain(updatedProfile))
                _uiState.update { it.copy(selectedProfile = updatedProfile) }
                vlcPlaybackRepo.setActiveProfile(updatedProfile, _uiState.value.isSimulatedMode)
            }

            if (modeMismatch != null) {
                triggerErrorHaptic()
                if (isManual) {
                    showNotification("⚠️ Server Rejection: $modeMismatch", isError = true)
                }
            }

            if (online) {
                // Only poll audio, brightness, and clients concurrently on manual refresh or before SSE is live
                if (isManual || !sseAlreadyActive) {
                    coroutineScope {
                        val audioDeferred = async { systemRepo.getSystemAudio(profile) }
                        val brightnessDeferred = async { systemRepo.getDisplayBrightnessStatus(profile) }
                        val clientsDeferred = async { systemRepo.getClients(profile, devId, devName) }

                        audioDeferred.await().onSuccess { audio ->
                            _uiState.update { it.copy(systemAudio = audio) }
                        }.onFailure { err ->
                            handleRejectionError(err.message)
                        }

                        brightnessDeferred.await().onSuccess { brightnessState ->
                            _uiState.update {
                                it.copy(
                                    displayBrightnessState = brightnessState,
                                    displayBrightness = brightnessState.effectiveBrightness
                                )
                            }
                        }.onFailure { err ->
                            handleRejectionError(err.message)
                        }

                        clientsDeferred.await().onSuccess { clients ->
                            _uiState.update { it.copy(connectedClients = clients) }
                        }
                    }
                }

                // Start SSE only if not already actively connected for this profile (or user manually refreshed)
                if (!sseAlreadyActive || isManual) {
                    startSystemEventStream(profile, forceRestart = isManual)
                }
            } else {
                stopSystemEventStream()
            }

            if (vlcRes.isConnected) {
                if (activeVlcStreamProfileKey != profileKey || isManual) {
                    startVlcEventStream(profile)
                }
            } else {
                stopVlcEventStream()
            }

            if (isManual) {
                if (modeMismatch != null) {
                    triggerErrorHaptic()
                    showNotification("⚠️ Connection Mode Mismatch: $modeMismatch", isError = true)
                } else if (online || vlcRes.isConnected) {
                    triggerSuccessHaptic()
                    showNotification("Connected to ${profile.name} (${latency ?: vlcRes.latencyMs ?: 0}ms)")
                } else {
                    triggerErrorHaptic()
                    showNotification("Connection failed: PC is unreachable at ${profile.host}", isError = true)
                }
            }
        }
    }

    private fun startVlcEventStream(profile: PcProfile?) {
        if (profile == null) return
        val key = profileStreamKey(profile)
        activeVlcStreamProfileKey = key
        vlcPlaybackRepo.startStream(
            profile = profile,
            onStatus = { status ->
                _uiState.update { it.copy(isVlcOnline = true, vlcStatus = status) }
            },
            onError = { errMsg ->
                if (activeVlcStreamProfileKey == key) {
                    activeVlcStreamProfileKey = null
                }
                _uiState.update {
                    it.copy(
                        isVlcOnline = false,
                        vlcStatus = it.vlcStatus.copy(isConnected = false)
                    )
                }
                AppLogger.w("VlcStream", errMsg)
            }
        )
    }

    private fun stopVlcEventStream() {
        activeVlcStreamProfileKey = null
        vlcPlaybackRepo.stopStream()
    }

    // --- SYSTEM CONTROLS (VOLUME, BRIGHTNESS, POWER, WOL) ---

    fun executePowerAction(action: PowerAction, delayMinutes: Int = 0) {
        val profile = _uiState.value.selectedProfile ?: return
        val delaySec = delayMinutes * 60
        triggerPowerHaptic()

        viewModelScope.launch {
            _uiState.update { it.copy(isExecutingAction = true) }

            if (_uiState.value.isSimulatedMode) {
                delay(500)
                _uiState.update { it.copy(isExecutingAction = false) }
                triggerSuccessHaptic()
                if (delaySec > 0) {
                    startShutdownTimer(delaySec)
                    showNotification("${action.title} scheduled in $delayMinutes minute(s) [Simulated]")
                } else {
                    showNotification("${action.title} executed successfully! [Simulated]")
                }
                return@launch
            }

            val result = systemRepo.executePowerAction(profile, action, delaySec)
            _uiState.update { it.copy(isExecutingAction = false) }

            result.onSuccess { msg ->
                triggerSuccessHaptic()
                if (delaySec > 0) startShutdownTimer(delaySec)
                showNotification(msg)
            }.onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification(
                    "${action.title} failed: ${err.message ?: "Could not reach PC companion"}",
                    isError = true
                )
            }
        }
    }

    fun cancelScheduledShutdown() {
        val profile = _uiState.value.selectedProfile ?: return
        triggerClickHaptic()
        timerJob?.cancel()
        _uiState.update { it.copy(scheduledShutdownSecondsRemaining = null) }

        viewModelScope.launch {
            if (_uiState.value.isSimulatedMode) {
                triggerSuccessHaptic()
                showNotification("Scheduled shutdown cancelled [Simulated]")
                return@launch
            }
            val res = systemRepo.cancelScheduledShutdown(profile)
            res.onSuccess { msg ->
                triggerSuccessHaptic()
                showNotification(msg)
            }.onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification("Cancel failed: ${err.message}", isError = true)
            }
        }
    }

    private fun startShutdownTimer(initialSeconds: Int) {
        timerJob?.cancel()
        _uiState.update { it.copy(scheduledShutdownSecondsRemaining = initialSeconds) }
        timerJob = viewModelScope.launch {
            var remaining = initialSeconds
            while (remaining > 0 && isActive) {
                delay(1000)
                remaining -= 1
                _uiState.update { it.copy(scheduledShutdownSecondsRemaining = remaining) }
            }
            if (remaining <= 0) {
                _uiState.update { it.copy(scheduledShutdownSecondsRemaining = null) }
                showNotification("Shutdown timer expired - PC powering down")
            }
        }
    }

    fun setSystemVolume(newVolume: Int) {
        val clamped = newVolume.coerceIn(0, 100)
        lastKnownStateVersion++
        triggerSliderTickHaptic()
        _uiState.update { it.copy(systemAudio = it.systemAudio.copy(volume = clamped, isMuted = false)) }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        volumeJob?.cancel()
        volumeJob = viewModelScope.launch {
            delay(50)
            systemRepo.setSystemVolume(profile, clamped).onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification("System volume error: ${err.message ?: "Could not reach PC"}", isError = true)
            }
        }
    }

    fun stepSystemVolume(delta: Int) {
        triggerClickHaptic()
        setSystemVolume(_uiState.value.systemAudio.volume + delta)
    }

    fun toggleSystemMute() {
        triggerClickHaptic()
        lastKnownStateVersion++
        val newMute = !_uiState.value.systemAudio.isMuted
        _uiState.update { it.copy(systemAudio = it.systemAudio.copy(isMuted = newMute)) }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            systemRepo.toggleMute(profile, newMute).onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification("Mute toggle error: ${err.message ?: "Could not reach PC"}", isError = true)
            }
        }
    }

    fun selectBrightnessMonitor(monitorId: String?) {
        triggerClickHaptic()
        _uiState.update { current ->
            val updatedState = current.displayBrightnessState.copy(selectedMonitorId = monitorId)
            current.copy(
                displayBrightnessState = updatedState,
                displayBrightness = updatedState.effectiveBrightness
            )
        }
    }

    fun setDisplayBrightness(newBrightness: Int) {
        val clamped = newBrightness.coerceIn(0, 100)
        lastKnownStateVersion++
        triggerSliderTickHaptic()

        val selectedMonId = _uiState.value.displayBrightnessState.selectedMonitorId
        _uiState.update { current ->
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

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        brightnessJob?.cancel()
        brightnessJob = viewModelScope.launch {
            delay(50)
            systemRepo.setDisplayBrightness(profile, clamped, selectedMonId).onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification("Display brightness error: ${err.message ?: "Could not reach PC"}", isError = true)
            }
        }
    }

    fun stepDisplayBrightness(delta: Int) {
        triggerClickHaptic()
        val currentVal = _uiState.value.displayBrightnessState.effectiveBrightness
        setDisplayBrightness(currentVal + delta)
    }

    fun exportProfilesJson(): String {
        return ProfileBackupUtil.exportToJson(_uiState.value.profiles)
    }

    fun importProfiles(imported: List<PcProfile>, replaceExisting: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (replaceExisting) {
                    dao.deleteAllProfiles()
                }
                var hasDefault = false
                val entities = imported.mapIndexed { idx, p ->
                    val makeDefault = if (!hasDefault && (p.isDefault || (idx == 0 && replaceExisting))) {
                        hasDefault = true
                        true
                    } else {
                        false
                    }
                    PcProfileEntity.fromDomain(p.copy(id = 0, isDefault = makeDefault))
                }
                dao.insertAll(entities)
                triggerSuccessHaptic()
                showNotification("Successfully imported ${imported.size} PC profile(s)!")
            } catch (e: Exception) {
                triggerErrorHaptic()
                showNotification("Failed to import profiles: ${e.localizedMessage ?: "Database error"}", isError = true)
            }
        }
    }

    fun sendWakeOnLan() {
        val profile = _uiState.value.selectedProfile ?: return
        triggerPowerHaptic()

        if (!profile.isWolEnabled) {
            triggerErrorHaptic()
            showNotification("Wake-on-LAN is disabled for this PC in configurations", isError = true)
            return
        }

        if (profile.macAddress.isBlank()) {
            triggerErrorHaptic()
            showNotification("Please set MAC address in Profile settings to use Wake-on-LAN", isError = true)
            return
        }

        viewModelScope.launch {
            if (_uiState.value.isSimulatedMode) {
                triggerSuccessHaptic()
                showNotification("Wake-on-LAN magic packet sent to ${profile.macAddress} [Simulated]")
                return@launch
            }
            systemRepo.sendWakeOnLan(profile.macAddress).onSuccess {
                triggerSuccessHaptic()
                showNotification(it)
            }.onFailure {
                triggerErrorHaptic()
                showNotification("WOL error: ${it.message}", isError = true)
            }
        }
    }

    fun executeSystemMediaAction(action: SystemMediaAction) {
        val profile = _uiState.value.selectedProfile
        triggerClickHaptic()

        if (_uiState.value.isSimulatedMode || profile == null) {
            triggerSuccessHaptic()
            showNotification("${action.displayName} simulated (Spotify/YouTube/Media)")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isExecutingAction = true) }
            val result = systemRepo.executeSystemMediaAction(profile, action)
            _uiState.update { it.copy(isExecutingAction = false) }

            result.onSuccess {
                triggerSuccessHaptic()
                showNotification("Media: ${action.displayName}")
            }.onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification("Media action failed: ${err.message}", isError = true)
            }
        }
    }

    // --- VLC PLAYER DELEGATES ---

    fun syncVlcNotification() {
        vlcPlaybackRepo.syncNotification()
    }

    fun vlcTogglePlayPause() {
        triggerClickHaptic()
        vlcPlaybackRepo.togglePlayPause()
    }

    fun vlcStop() {
        triggerClickHaptic()
        vlcPlaybackRepo.stop()
    }

    fun vlcNext() {
        triggerClickHaptic()
        vlcPlaybackRepo.next()
    }

    fun vlcPrevious() {
        triggerClickHaptic()
        vlcPlaybackRepo.previous()
    }

    fun vlcSeekDelta(deltaSeconds: Int) {
        triggerClickHaptic()
        vlcPlaybackRepo.seekDelta(deltaSeconds)
    }

    fun vlcSeekPosition(fraction: Float) {
        triggerSliderTickHaptic()
        vlcPlaybackRepo.seekPosition(fraction)
    }

    fun vlcSetVolume(percent: Int) {
        triggerSliderTickHaptic()
        vlcPlaybackRepo.setVolume(percent)
    }

    fun vlcToggleFullscreen() {
        triggerClickHaptic()
        vlcPlaybackRepo.toggleFullscreen()
    }

    fun vlcSetPlaybackRate(rate: Float) {
        triggerClickHaptic()
        vlcPlaybackRepo.setPlaybackRate(rate)
    }

    fun fetchVlcPlaylist() {
        vlcPlaybackRepo.fetchPlaylist()
    }

    fun playVlcPlaylistItem(itemId: String) {
        triggerClickHaptic()
        vlcPlaybackRepo.playPlaylistItem(itemId)
    }

    fun setVlcAudioTrack(trackId: Int) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedAudioTrackId = trackId) }
        vlcPlaybackRepo.setAudioTrack(trackId)
        val trackName = _uiState.value.vlcStatus.audioTracks.find { it.id == trackId }?.name
        showNotification(if (trackName != null) "Audio: $trackName" else "Audio track changed")
    }

    fun setVlcSubtitleTrack(trackId: Int) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedSubtitleTrackId = trackId) }
        vlcPlaybackRepo.setSubtitleTrack(trackId)
        val trackName = _uiState.value.vlcStatus.subtitleTracks.find { it.id == trackId }?.name
        showNotification(
            when {
                trackId < 0 -> "Subtitles disabled"
                trackName != null -> "Subtitles: $trackName"
                else -> "Subtitle track changed"
            }
        )
    }

    fun setVlcSubtitleScale(scalePercent: Int) {
        triggerClickHaptic()
        val clamped = scalePercent.coerceIn(10, 500)
        vlcPlaybackRepo.setSubtitleScale(clamped)
        showNotification("Subtitle scale: $clamped%")
    }

    fun stepVlcSubtitleScale(deltaPercent: Int) {
        triggerClickHaptic()
        vlcPlaybackRepo.stepSubtitleScale(deltaPercent)
    }

    fun resetVlcSubtitleScale() {
        triggerClickHaptic()
        vlcPlaybackRepo.resetSubtitleScale()
        showNotification("Subtitle scale reset to 100%")
    }

    // --- PROFILE CRUD ---

    fun saveProfile(profile: PcProfile) {
        triggerClickHaptic()
        viewModelScope.launch {
            val entity = PcProfileEntity.fromDomain(profile)
            if (profile.id == 0L) {
                val newId = dao.insertProfile(entity)
                if (profile.isDefault) {
                    dao.clearDefaultFlags()
                    dao.setDefaultProfile(newId)
                }
                showNotification("Added PC profile: ${profile.name}")
            } else {
                dao.updateProfile(entity)
                if (profile.isDefault) {
                    dao.clearDefaultFlags()
                    dao.setDefaultProfile(profile.id)
                }
                showNotification("Updated PC profile: ${profile.name}")
            }
            if (!_uiState.value.demoModeUserExplicitlyEnabled) {
                _uiState.update { it.copy(isSimulatedMode = false) }
                refreshConnectionStatus(isManual = false)
            }
        }
    }

    fun deleteProfile(profile: PcProfile) {
        triggerClickHaptic()
        viewModelScope.launch {
            dao.deleteProfile(PcProfileEntity.fromDomain(profile))
            showNotification("Deleted ${profile.name}")
        }
    }

    fun setDefaultProfile(profile: PcProfile) {
        triggerClickHaptic()
        viewModelScope.launch {
            dao.clearDefaultFlags()
            dao.setDefaultProfile(profile.id)
            showNotification("${profile.name} set as primary PC")
        }
    }

    private fun handleRejectionError(rawMessage: String?) {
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
                val profile = _uiState.value.selectedProfile
                if (profile != null) {
                    viewModelScope.launch {
                        handleCurrentDeviceRevoked(profile, msg)
                    }
                    return
                }
            }
            if (isAuthFail) {
                stopSystemEventStream()
                stopVlcEventStream()
            }
            _uiState.update {
                it.copy(
                    modeMismatchWarning = msg,
                    isCompanionOnline = if (isAuthFail) false else it.isCompanionOnline,
                    isSseConnected = if (isAuthFail) false else it.isSseConnected,
                    isVlcOnline = if (isAuthFail) false else it.isVlcOnline,
                    deviceRole = if (isAuthFail) "guest" else it.deviceRole,
                    connectedClients = if (isAuthFail) emptyList() else it.connectedClients
                )
            }
            triggerErrorHaptic()
            showNotification("⚠️ Server Rejection: $msg", isError = true)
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
        vlcPlaybackRepo.setActiveProfile(revokedProfile, _uiState.value.isSimulatedMode)
        _uiState.update {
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
        triggerErrorHaptic()
        showNotification("⚠️ $msg", isError = true)
    }

    fun dismissModeMismatchWarning() {
        _uiState.update { it.copy(modeMismatchWarning = null) }
    }

    private fun stopSystemEventStream() {
        sseEventsJob?.cancel()
        sseEventsJob = null
        activeSseProfileKey = null
        if (_uiState.value.isSseConnected) {
            _uiState.update { it.copy(isSseConnected = false) }
        }
    }

    fun startSystemEventStream(profile: PcProfile?, forceRestart: Boolean = false) {
        if (profile == null || _uiState.value.isSimulatedMode || !_isAppInForeground.value) return
        val key = profileStreamKey(profile)
        if (!forceRestart && sseEventsJob?.isActive == true && activeSseProfileKey == key) {
            return
        }

        sseEventsJob?.cancel()
        activeSseProfileKey = key
        sseEventsJob = viewModelScope.launch {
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
                        _uiState.update { it.copy(isSseConnected = false) }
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
                    _uiState.update { it.copy(isSseConnected = true) }
                    if (event.version >= lastKnownStateVersion) {
                        lastKnownStateVersion = event.version
                        _uiState.update { current ->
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
                        if (event.event == "client_paired" || event.event == "client_revoked") {
                            refreshConnectedClients()
                        }
                    }
                }
        }
    }

    fun pairDevice(pin: String, requestedRole: String = "", sig: String = "", ts: Long = 0L) {
        val profile = _uiState.value.selectedProfile ?: return
        triggerClickHaptic()
        viewModelScope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            _uiState.update { it.copy(isExecutingAction = true) }
            val res = systemRepo.pairDevice(profile, pin, devId, devName, requestedRole, sig, ts)
            _uiState.update { it.copy(isExecutingAction = false) }
            res.onSuccess { pairRes ->
                triggerSuccessHaptic()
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
                _uiState.update {
                    it.copy(
                        selectedProfile = updatedProfile,
                        deviceRole = pairRes.role,
                        modeMismatchWarning = null
                    )
                }
                vlcPlaybackRepo.setActiveProfile(updatedProfile, _uiState.value.isSimulatedMode)
                showNotification("Paired with ${profile.name} as ${pairRes.role.uppercase()}")
                refreshConnectedClients()
                refreshConnectionStatus(isManual = false)
            }.onFailure { err ->
                triggerErrorHaptic()
                showNotification("Pairing failed: ${err.message}", isError = true)
            }
        }
    }

    fun connectFromQrPayload(payload: QrConnectionPayload) {
        viewModelScope.launch {
            triggerSuccessHaptic()
            // Clear any stale TOFU TLS cert pin for this host when onboarding via a freshly scanned QR code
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

            lastKnownStateVersion = 0L
            stopSystemEventStream()
            stopVlcEventStream()

            _uiState.update {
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

            showNotification("Added & connected to ${finalProfile.name} as ${payload.role.uppercase()}")

            val pairPin = payload.pin.ifBlank { if (payload.role == "guest") "guest" else "" }
            if (payload.token.isBlank() || payload.pin.isNotBlank() || payload.sig.isNotBlank()) {
                pairDevice(pairPin, requestedRole = payload.role, sig = payload.sig, ts = payload.ts)
            } else {
                refreshConnectionStatus(isManual = true)
            }
        }
    }

    fun revokeClient(targetDeviceId: String) {
        val profile = _uiState.value.selectedProfile ?: return
        triggerClickHaptic()
        viewModelScope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            systemRepo.revokeClient(profile, targetDeviceId, devId, devName)
                .onSuccess {
                    triggerSuccessHaptic()
                    showNotification("Revoked device remote access")
                    refreshConnectedClients()
                }
                .onFailure { err ->
                    triggerErrorHaptic()
                    showNotification("Revoke failed: ${err.message}", isError = true)
                }
        }
    }

    fun updateDeviceName(newName: String) {
        triggerClickHaptic()
        viewModelScope.launch {
            prefsRepo.setDeviceName(newName)
            val resolvedId = _uiState.value.deviceId.ifBlank { prefsRepo.getDeviceId() }
            CompanionHttpHelper.setDefaultDeviceIdentity(resolvedId, newName)
            vlcPlaybackRepo.setDeviceIdentity(resolvedId, newName)
            _uiState.update { it.copy(deviceId = resolvedId, deviceName = newName) }
            showNotification("Device name updated to '$newName'")
            refreshConnectedClients()
        }
    }

    fun refreshConnectedClients() {
        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return
        clientsJob?.cancel()
        clientsJob = viewModelScope.launch {
            val devId = prefsRepo.getDeviceId()
            val devName = prefsRepo.getDeviceName()
            systemRepo.getClients(profile, devId, devName)
                .onSuccess { clients ->
                    _uiState.update { it.copy(connectedClients = clients) }
                }
                .onFailure { err ->
                    handleRejectionError(err.message)
                }
        }
    }

    fun clearNotification() {
        _uiState.update { it.copy(lastNotification = null) }
    }

    private fun showNotification(message: String, isError: Boolean = false) {
        if (isError) {
            AppLogger.e("Notification", message)
        } else {
            AppLogger.i("Notification", message)
        }
        _uiState.update {
            it.copy(lastNotification = UiNotification(message = message, isError = isError))
        }
    }

    fun setDebugMode(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDebugMode(enabled)
            AppLogger.setDebugMode(enabled)
            AppLogger.i("Settings", "Debug mode set to $enabled")
        }
    }

    fun setLogLevel(level: LogLevel) {
        viewModelScope.launch {
            prefsRepo.setLogLevel(level)
            AppLogger.setMinLogLevel(level)
            AppLogger.i("Settings", "Log level set to ${level.label}")
        }
    }

    fun clearLogs() {
        AppLogger.clear()
        showNotification("Application logs cleared")
    }

    fun setCurrentTabName(tabName: String) {
        if (_uiState.value.currentTabName == tabName) return
        _uiState.update { it.copy(currentTabName = tabName) }
    }

    override fun onCleared() {
        super.onCleared()
        VlcMediaNotificationManager.cancelNotification(getApplication())
        vlcPlaybackRepo.stopStream()
        sseEventsJob?.cancel()
        pingJob?.cancel()
        timerJob?.cancel()
        heartbeatJob?.cancel()
        volumeJob?.cancel()
        brightnessJob?.cancel()
        clientsJob?.cancel()
    }
}
