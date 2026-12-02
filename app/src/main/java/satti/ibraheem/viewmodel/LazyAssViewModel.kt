package satti.ibraheem.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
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
        },
        appContext = application
    )

    private val vlcControlCoordinator = VlcControlCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        vlcPlaybackRepo = vlcPlaybackRepo,
        onTriggerClickHaptic = ::triggerClickHaptic,
        onTriggerSliderTickHaptic = ::triggerSliderTickHaptic,
        onTriggerPowerHaptic = ::triggerPowerHaptic,
        onTriggerSuccessHaptic = ::triggerSuccessHaptic,
        onTriggerErrorHaptic = ::triggerErrorHaptic,
        onHandleRejectionError = { connectionCoordinator.handleRejectionError(it) },
        onShowNotification = ::showNotification
    )

    private val profileCoordinator = ProfileCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        isAppInForeground = _isAppInForeground.asStateFlow(),
        prefsRepo = prefsRepo,
        dao = dao,
        vlcPlaybackRepo = vlcPlaybackRepo,
        powerScheduleRepo = powerScheduleRepo,
        connectionCoordinator = connectionCoordinator,
        onTriggerClickHaptic = ::triggerClickHaptic,
        onTriggerSuccessHaptic = ::triggerSuccessHaptic,
        onTriggerErrorHaptic = ::triggerErrorHaptic,
        onShowNotification = ::showNotification
    )

    private val updateCoordinator = UpdateCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        isAppInForeground = _isAppInForeground.asStateFlow(),
        prefsRepo = prefsRepo,
        onTriggerClickHaptic = ::triggerClickHaptic,
        onTriggerSuccessHaptic = ::triggerSuccessHaptic,
        onTriggerErrorHaptic = ::triggerErrorHaptic,
        onShowNotification = ::showNotification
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
        vlcControlCoordinator.startObserving()
        observeSettings()
        profileCoordinator.observeProfiles()
        initDeviceIdentity()
        connectionCoordinator.startHeartbeat()
        updateCoordinator.startPeriodicChecks()
    }

    fun setForegroundState(inForeground: Boolean) {
        if (_isAppInForeground.value == inForeground) return
        _isAppInForeground.value = inForeground
        if (inForeground) {
            AppLogger.d("Lifecycle", "App entered foreground - resuming monitoring")
            connectionCoordinator.startHeartbeat()
            updateCoordinator.onForegroundResumed()
            if (!_uiState.value.isSimulatedMode && _uiState.value.selectedProfile != null) {
                refreshConnectionStatus(isManual = false)
            }
        } else {
            AppLogger.d("Lifecycle", "App entered background - pausing heartbeat and SSE listeners")
            connectionCoordinator.pauseMonitoring()
            updateCoordinator.pausePeriodicChecks()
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
                val cachedAppUpdate = settings.cachedAppUpdate?.takeIf {
                    it.versionCode > satti.ibraheem.BuildConfig.VERSION_CODE
                }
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
                        logLevel = settings.logLevel,
                        volumeKeysControlRemote = settings.volumeKeysControlRemote,
                        dismissedAppUpdateCode = settings.dismissedAppUpdateCode,
                        dismissedCompanionUpdateVersion = settings.dismissedCompanionUpdateVersion,
                        appUpdateAvailable = current.appUpdateAvailable ?: cachedAppUpdate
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

    fun triggerVolumeKeyHoldEndHaptic() {
        triggerSliderTickHaptic()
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

    fun setVolumeKeysControlRemote(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setVolumeKeysControlRemote(enabled) }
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

    // --- CONNECTION MONITORING, UPDATES & PAIRING DELEGATES ---

    fun selectProfile(profile: PcProfile) = connectionCoordinator.selectProfile(profile)

    fun toggleSimulatedMode() {
        triggerClickHaptic()
        setDemoModeEnabled(!_uiState.value.isSimulatedMode)
    }

    fun retrustCurrentHostCert() = connectionCoordinator.retrustCurrentHostCert()

    fun findMovedPc() = connectionCoordinator.findMovedPc()

    fun refreshConnectionStatus(isManual: Boolean = false) =
        connectionCoordinator.refreshConnectionStatus(isManual)

    fun checkForCompanionUpdate() = connectionCoordinator.checkForCompanionUpdate()

    fun checkForAppUpdate() = updateCoordinator.checkForAppUpdate(isManual = true)

    fun dismissUpdateBanner() = updateCoordinator.dismissUpdateBanner()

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

    fun stepSystemVolume(delta: Int, triggerHaptic: Boolean = true) =
        systemControlCoordinator.stepSystemVolume(delta, triggerHaptic)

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

    fun syncVlcNotification() = vlcControlCoordinator.syncNotification()

    fun vlcTogglePlayPause() = vlcControlCoordinator.togglePlayPause()

    fun vlcStop() = vlcControlCoordinator.stop()

    fun vlcNext() = vlcControlCoordinator.next()

    fun vlcPrevious() = vlcControlCoordinator.previous()

    fun vlcSeekDelta(deltaSeconds: Int) = vlcControlCoordinator.seekDelta(deltaSeconds)

    fun vlcSeekPosition(fraction: Float) = vlcControlCoordinator.seekPosition(fraction)

    fun vlcSetVolume(percent: Int) = vlcControlCoordinator.setVolume(percent)

    fun vlcStepVolume(deltaPercent: Int, triggerHaptic: Boolean = true) =
        vlcControlCoordinator.stepVolume(deltaPercent, triggerHaptic)

    fun vlcToggleShuffle() = vlcControlCoordinator.toggleShuffle()

    fun vlcCycleRepeatMode() = vlcControlCoordinator.cycleRepeatMode()

    fun vlcToggleFullscreen() = vlcControlCoordinator.toggleFullscreen()

    fun vlcSetPlaybackRate(rate: Float) = vlcControlCoordinator.setPlaybackRate(rate)

    fun fetchVlcPlaylist() = vlcControlCoordinator.fetchPlaylist()

    fun playVlcPlaylistItem(itemId: String) = vlcControlCoordinator.playPlaylistItem(itemId)

    fun removeVlcPlaylistItem(itemId: String) = vlcControlCoordinator.removePlaylistItem(itemId)

    fun clearVlcPlaylist() = vlcControlCoordinator.clearPlaylist()

    fun setVlcAudioTrack(trackId: Int) = vlcControlCoordinator.setAudioTrack(trackId)

    fun setVlcSubtitleTrack(trackId: Int) = vlcControlCoordinator.setSubtitleTrack(trackId)

    fun setVlcSubtitleScale(scalePercent: Int) = vlcControlCoordinator.setSubtitleScale(scalePercent)

    fun stepVlcSubtitleScale(deltaPercent: Int) = vlcControlCoordinator.stepSubtitleScale(deltaPercent)

    fun resetVlcSubtitleScale() = vlcControlCoordinator.resetSubtitleScale()

    fun setVlcAspectRatio(ratio: String) = vlcControlCoordinator.setAspectRatio(ratio)

    fun cycleVlcAspectRatio() = vlcControlCoordinator.cycleAspectRatio()

    fun cycleVlcCrop() = vlcControlCoordinator.cycleCrop()

    fun resetVlcCrop() = vlcControlCoordinator.resetCrop()

    fun launchVlcOnPc() = vlcControlCoordinator.launchVlcOnPc()

    fun browseVlcMedia(folder: String? = null) = vlcControlCoordinator.browseMedia(folder)

    fun removeVlcRecentMedia(target: String, mediaType: String) =
        vlcControlCoordinator.removeRecentMedia(target, mediaType)

    fun clearVlcRecentMedia() = vlcControlCoordinator.clearRecentMedia()

    fun openVlcMediaPath(path: String, enqueue: Boolean = false) =
        vlcControlCoordinator.openMediaPath(path, enqueue)

    fun loadVlcSubtitlePath(path: String) =
        vlcControlCoordinator.loadSubtitlePath(path)

    fun openVlcStreamUrl(url: String, enqueue: Boolean = false) =
        vlcControlCoordinator.openStreamUrl(url, enqueue)

    fun armVlcEndAction(action: PowerAction, mode: VlcEndActionMode) =
        vlcControlCoordinator.armEndAction(action, mode)

    fun cancelVlcEndAction() = vlcControlCoordinator.cancelEndAction()

    // --- PROFILE CRUD & BACKUP DELEGATES ---

    fun exportProfilesJson(): String = profileCoordinator.exportProfilesJson()

    fun importProfiles(imported: List<PcProfile>, replaceExisting: Boolean) =
        profileCoordinator.importProfiles(imported, replaceExisting)

    fun saveProfile(profile: PcProfile) = profileCoordinator.saveProfile(profile)

    fun deleteProfile(profile: PcProfile) = profileCoordinator.deleteProfile(profile)

    fun setDefaultProfile(profile: PcProfile) = profileCoordinator.setDefaultProfile(profile)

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
        updateCoordinator.onCleared()
    }
}
