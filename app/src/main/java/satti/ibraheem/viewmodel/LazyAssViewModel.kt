package satti.ibraheem.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.LogLevel
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.NetworkClientProvider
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
    private val dao: PcProfileDao,
    private val powerScheduleRepo: PowerScheduleRepository = PowerScheduleRepository.getInstance(application)
) : AndroidViewModel(application) {

    constructor(application: Application) : this(
        application = application,
        prefsRepo = LazyAssPreferencesRepository.getInstance(application),
        systemRepo = PcSystemRepository(),
        vlcPlaybackRepo = VlcPlaybackRepository.getInstance(application),
        vlcMediaRepo = VlcMediaRepository(),
        hapticManager = HapticFeedbackManager(application),
        dao = AppDatabase.getInstance(application).pcProfileDao(),
        powerScheduleRepo = PowerScheduleRepository.getInstance(application)
    )

    private val _uiState = MutableStateFlow(LazyAssUiState())
    val uiState: StateFlow<LazyAssUiState> = _uiState.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)
    @Volatile
    private var demoSessionOverride: Boolean? = null

    private lateinit var systemControlCoordinator: SystemControlCoordinator

    private val connectionCoordinator = ConnectionCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        isAppInForeground = _isAppInForeground.asStateFlow(),
        prefsRepo = prefsRepo,
        systemRepo = systemRepo,
        vlcPlaybackRepo = vlcPlaybackRepo,
        vlcMediaRepo = vlcMediaRepo,
        dao = dao,
        onTriggerClickHaptic = ::triggerClickHaptic,
        onTriggerSuccessHaptic = ::triggerSuccessHaptic,
        onTriggerErrorHaptic = ::triggerErrorHaptic,
        onShowNotification = ::showNotification,
        onPowerTimerScheduled = { action, delaySec ->
            systemControlCoordinator.syncScheduledTimerFromSse(action, delaySec)
        },
        onPowerTimerCancelled = {
            systemControlCoordinator.clearLocalTimer()
        },
        onSyncDemoOverride = { overrideValue ->
            demoSessionOverride = overrideValue
        }
    )

    init {
        systemControlCoordinator = SystemControlCoordinator(
            scope = viewModelScope,
            uiState = _uiState,
            systemRepo = systemRepo,
            powerScheduleRepo = powerScheduleRepo,
            onIncrementStateVersion = { connectionCoordinator.incrementStateVersion() },
            onHandleRejectionError = { connectionCoordinator.handleRejectionError(it) },
            onTriggerClickHaptic = ::triggerClickHaptic,
            onTriggerPowerHaptic = ::triggerPowerHaptic,
            onTriggerSliderTickHaptic = ::triggerSliderTickHaptic,
            onTriggerSuccessHaptic = ::triggerSuccessHaptic,
            onTriggerErrorHaptic = ::triggerErrorHaptic,
            onShowNotification = ::showNotification,
            onWakeOnLanSent = { connectionCoordinator.startWakeReconnectPolling() }
        )
        NetworkClientProvider.init(application)
        observeVlcTargetSync()
        observeSettings()
        observeProfiles()
        observePlaybackState()
        initDeviceIdentity()
        connectionCoordinator.startHeartbeat()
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
                connectionCoordinator.handleRejectionError(errMsg)
                showNotification(errMsg, isError = true)
            }
        }
    }

    fun setForegroundState(inForeground: Boolean) {
        if (_isAppInForeground.value == inForeground) return
        _isAppInForeground.value = inForeground
        if (inForeground) {
            AppLogger.d("Lifecycle", "App entered foreground - resuming monitoring")
            connectionCoordinator.startHeartbeat()
            if (!_uiState.value.isSimulatedMode && _uiState.value.selectedProfile != null) {
                refreshConnectionStatus(isManual = false)
            }
        } else {
            AppLogger.d("Lifecycle", "App entered background - pausing heartbeat and SSE listeners")
            connectionCoordinator.pauseMonitoring()
        }
    }

    private fun initDeviceIdentity() {
        viewModelScope.launch {
            val id = prefsRepo.getDeviceId()
            val name = prefsRepo.getDeviceName()
            val settings = prefsRepo.getSettings()
            AppLogger.setDebugMode(settings.isDebugMode)
            AppLogger.setMinLogLevel(settings.logLevel, pruneBuffered = true)
            CompanionHttpHelper.setDefaultDeviceIdentity(id, name)
            vlcPlaybackRepo.setDeviceIdentity(id, name)
            _uiState.update {
                it.copy(
                    deviceId = id,
                    deviceName = name,
                    deviceRole = if (it.isSimulatedMode) it.deviceRole else settings.deviceRole
                )
            }
            if (_uiState.value.isSimulatedMode) {
                connectionCoordinator.populateDemoTelemetry()
            }
            AppLogger.i("LazyAssApp", "Initialized device identity: $name ($id)")
        }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            prefsRepo.settingsFlow.distinctUntilChanged().collectLatest { settings ->
                AppLogger.setDebugMode(settings.isDebugMode)
                AppLogger.setMinLogLevel(settings.logLevel, pruneBuffered = true)
                val targetSimulated = demoSessionOverride ?: settings.demoModeUserExplicitlyEnabled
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
                        isSimulatedMode = targetSimulated,
                        demoModeUserExplicitlyEnabled = targetSimulated,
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
                    targetSimulated
                )
                if (targetSimulated) {
                    connectionCoordinator.populateDemoTelemetry()
                } else {
                    connectionCoordinator.clearDemoTelemetryIfNoProfile()
                }
            }
        }
    }

    private fun observeProfiles() {
        viewModelScope.launch {
            dao.getAllProfiles().distinctUntilChanged().collectLatest { entities ->
                if (!prefsRepo.hasInitializedProfiles()) {
                    prefsRepo.markProfilesInitialized()
                }
                if (entities.isEmpty()) {
                    _uiState.update { current ->
                        if (current.demoModeUserExplicitlyEnabled) {
                            current.copy(
                                profiles = emptyList(),
                                selectedProfile = null
                            )
                        } else {
                            current.copy(
                                profiles = emptyList(),
                                selectedProfile = null,
                                isCompanionOnline = false,
                                companionLatencyMs = null,
                                companionServerVersion = null,
                                companionApiVersion = null,
                                companionUpdateAvailable = null,
                                isSseConnected = false,
                                connectionError = null,
                                scheduledShutdownSecondsRemaining = null
                            )
                        }
                    }
                    connectionCoordinator.stopSystemEventStream()
                    connectionCoordinator.stopVlcEventStream()
                    vlcPlaybackRepo.setActiveProfile(null, _uiState.value.demoModeUserExplicitlyEnabled)
                    if (!_uiState.value.demoModeUserExplicitlyEnabled) {
                        powerScheduleRepo.clearLocalTimer()
                        connectionCoordinator.clearDemoTelemetryIfNoProfile()
                    } else {
                        connectionCoordinator.populateDemoTelemetry()
                    }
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
                        connectionCoordinator.resetTrackingForProfileSwitch()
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
        viewModelScope.launch {
            vlcPlaybackRepo.mediaBrowseResult.collectLatest { browse ->
                _uiState.update { it.copy(vlcMediaBrowse = browse) }
            }
        }
        viewModelScope.launch {
            vlcPlaybackRepo.isBrowsingMedia.collectLatest { loading ->
                _uiState.update { it.copy(isBrowsingVlcMedia = loading) }
            }
        }
        viewModelScope.launch {
            vlcPlaybackRepo.isLaunchingVlc.collectLatest { launching ->
                _uiState.update { it.copy(isLaunchingVlc = launching) }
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
            connectionCoordinator.startHeartbeat()
        }
    }

    fun setVlcSeekSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 300)
        viewModelScope.launch { prefsRepo.setVlcSeekSeconds(clamped) }
        triggerClickHaptic()
    }

    fun setDemoModeEnabled(enabled: Boolean) {
        demoSessionOverride = enabled
        _uiState.update {
            it.copy(
                isSimulatedMode = enabled,
                demoModeUserExplicitlyEnabled = enabled
            )
        }
        viewModelScope.launch {
            prefsRepo.setDemoModeExplicit(enabled)
            if (!enabled) {
                val realRole = _uiState.value.selectedProfile?.role ?: prefsRepo.getSettings().deviceRole
                _uiState.update { it.copy(deviceRole = realRole) }
            }
        }
        triggerClickHaptic()
        if (enabled) {
            connectionCoordinator.stopSystemEventStream()
            connectionCoordinator.stopVlcEventStream()
            vlcPlaybackRepo.setActiveProfile(_uiState.value.selectedProfile, true)
            connectionCoordinator.populateDemoTelemetry(forceDefaults = true)
            showNotification("Interactive Demo Mode enabled")
        } else {
            if (powerScheduleRepo.scheduledState.value.isSimulated) {
                powerScheduleRepo.clearLocalTimer()
            }
            vlcPlaybackRepo.setActiveProfile(_uiState.value.selectedProfile, false)
            connectionCoordinator.clearDemoTelemetryIfNoProfile()
            if (_uiState.value.selectedProfile != null && _isAppInForeground.value) {
                refreshConnectionStatus(isManual = false)
            }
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

    // --- CONNECTION MONITORING & PAIRING DELEGATES ---

    fun selectProfile(profile: PcProfile) = connectionCoordinator.selectProfile(profile)

    fun toggleSimulatedMode() {
        triggerClickHaptic()
        setDemoModeEnabled(!_uiState.value.isSimulatedMode)
    }

    fun retrustCurrentHostCert() = connectionCoordinator.retrustCurrentHostCert()

    fun refreshConnectionStatus(isManual: Boolean = false) =
        connectionCoordinator.refreshConnectionStatus(isManual)

    fun dismissModeMismatchWarning() {
        _uiState.update { it.copy(modeMismatchWarning = null) }
    }

    fun startSystemEventStream(profile: PcProfile?, forceRestart: Boolean = false) =
        connectionCoordinator.startSystemEventStream(profile, forceRestart)

    fun pairDevice(pin: String, requestedRole: String = "", sig: String = "", ts: Long = 0L) =
        connectionCoordinator.pairDevice(pin, requestedRole, sig, ts)

    fun connectFromQrPayload(payload: QrConnectionPayload) =
        connectionCoordinator.connectFromQrPayload(payload)

    fun revokeClient(targetDeviceId: String) = connectionCoordinator.revokeClient(targetDeviceId)

    fun updateDeviceName(newName: String) = connectionCoordinator.updateDeviceName(newName)

    fun refreshConnectedClients() = connectionCoordinator.refreshConnectedClients()

    // --- INTERACTIVE DEMO SHOWCASE DELEGATES ---

    fun toggleDemoRole() = connectionCoordinator.toggleDemoRole()

    fun toggleDemoPcOnline() = connectionCoordinator.toggleDemoPcOnline()

    fun cycleDemoVlcShowcase() = connectionCoordinator.cycleDemoVlcShowcase()

    fun toggleDemoBrightnessSupported() = connectionCoordinator.toggleDemoBrightnessSupported()

    fun triggerDemoScheduledTimer() {
        if (!_uiState.value.isSimulatedMode) return
        triggerPowerHaptic()
        systemControlCoordinator.syncScheduledTimerFromSse(PowerAction.SHUTDOWN, 65)
        showNotification("Demo 65s shutdown timer armed — pre-expiration warning triggers at 60s")
    }

    fun resetDemoSession() = connectionCoordinator.resetDemoSession()

    // --- SYSTEM CONTROLS DELEGATES ---

    fun executePowerAction(action: PowerAction, delayMinutes: Int = 0) =
        systemControlCoordinator.executePowerAction(action, delayMinutes)

    fun cancelScheduledShutdown() = systemControlCoordinator.cancelScheduledShutdown()

    fun setSystemVolume(newVolume: Int) = systemControlCoordinator.setSystemVolume(newVolume)

    fun stepSystemVolume(delta: Int) = systemControlCoordinator.stepSystemVolume(delta)

    fun toggleSystemMute() = systemControlCoordinator.toggleSystemMute()

    fun selectBrightnessMonitor(monitorId: String?) =
        systemControlCoordinator.selectBrightnessMonitor(monitorId)

    fun setDisplayBrightness(newBrightness: Int) =
        systemControlCoordinator.setDisplayBrightness(newBrightness)

    fun stepDisplayBrightness(delta: Int) = systemControlCoordinator.stepDisplayBrightness(delta)

    fun sendWakeOnLan() = systemControlCoordinator.sendWakeOnLan()

    fun executeSystemMediaAction(action: SystemMediaAction) =
        systemControlCoordinator.executeSystemMediaAction(action)

    // --- VLC PLAYER DELEGATES ---

    fun syncVlcNotification() = vlcPlaybackRepo.syncNotification()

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

    fun fetchVlcPlaylist() = vlcPlaybackRepo.fetchPlaylist()

    fun playVlcPlaylistItem(itemId: String) {
        triggerClickHaptic()
        vlcPlaybackRepo.playPlaylistItem(itemId)
    }

    fun removeVlcPlaylistItem(itemId: String) {
        triggerClickHaptic()
        vlcPlaybackRepo.removePlaylistItem(itemId)
    }

    fun clearVlcPlaylist() {
        triggerClickHaptic()
        vlcPlaybackRepo.clearPlaylist()
        showNotification("Playlist cleared")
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

    fun setVlcAspectRatio(ratio: String) {
        triggerClickHaptic()
        vlcPlaybackRepo.setAspectRatio(ratio)
        val displayLabel = if (ratio.equals("default", ignoreCase = true)) "Default" else ratio
        showNotification("Aspect ratio: $displayLabel")
    }

    fun cycleVlcAspectRatio() {
        triggerClickHaptic()
        vlcPlaybackRepo.cycleAspectRatio()
    }

    fun cycleVlcCrop() {
        triggerClickHaptic()
        vlcPlaybackRepo.cycleCrop()
    }

    fun resetVlcCrop() {
        triggerClickHaptic()
        vlcPlaybackRepo.resetCrop()
    }

    private fun notifyOperationResult(success: Boolean, message: String) {
        if (success) {
            triggerSuccessHaptic()
            showNotification(message, isError = false)
        } else {
            triggerErrorHaptic()
            showNotification(message, isError = true)
        }
    }

    fun launchVlcOnPc() {
        triggerClickHaptic()
        vlcPlaybackRepo.launchVlc(::notifyOperationResult)
    }

    fun browseVlcMedia(folder: String? = null) {
        vlcPlaybackRepo.browseMedia(folder)
    }

    fun removeVlcRecentMedia(target: String, mediaType: String) {
        triggerClickHaptic()
        vlcPlaybackRepo.removeRecentMedia(target, mediaType)
    }

    fun clearVlcRecentMedia() {
        triggerClickHaptic()
        vlcPlaybackRepo.clearRecentMedia()
        showNotification("Recent list cleared")
    }

    fun openVlcMediaPath(path: String, enqueue: Boolean = false) {
        triggerClickHaptic()
        vlcPlaybackRepo.openMedia(path = path, enqueue = enqueue, onResult = ::notifyOperationResult)
    }

    fun openVlcStreamUrl(url: String, enqueue: Boolean = false) {
        val cleaned = url.trim()
        if (cleaned.isBlank()) {
            showNotification("Enter a valid stream URL.", isError = true)
            return
        }
        triggerClickHaptic()
        vlcPlaybackRepo.openMedia(url = cleaned, enqueue = enqueue, onResult = ::notifyOperationResult)
    }

    fun armVlcEndAction(action: PowerAction, mode: VlcEndActionMode) {
        val state = _uiState.value
        if (!state.isSimulatedMode && !state.deviceRole.equals("admin", ignoreCase = true)) {
            triggerErrorHaptic()
            showNotification("Admin role required to schedule PC power actions.", isError = true)
            return
        }
        triggerPowerHaptic()
        vlcPlaybackRepo.armEndAction(action, mode, onResult = ::notifyOperationResult)
    }

    fun cancelVlcEndAction() {
        triggerClickHaptic()
        vlcPlaybackRepo.cancelEndAction(::notifyOperationResult)
    }

    // --- PROFILE CRUD & BACKUP ---

    fun exportProfilesJson(): String = ProfileBackupUtil.exportToJson(_uiState.value.profiles)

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

    // --- NOTIFICATIONS, LOGGING & NAVIGATION ---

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
            if (enabled) {
                AppLogger.i("Settings", "Debug mode enabled")
            }
        }
    }

    fun setLogLevel(level: LogLevel) {
        viewModelScope.launch {
            AppLogger.setMinLogLevel(level, pruneBuffered = true)
            prefsRepo.setLogLevel(level)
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
        connectionCoordinator.onCleared()
        systemControlCoordinator.onCleared()
    }
}
