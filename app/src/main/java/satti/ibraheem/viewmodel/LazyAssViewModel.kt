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
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.service.PowerSyncForegroundService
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
    private val powerScheduleRepo: PowerScheduleRepository = PowerScheduleRepository.getInstance(application),
    private val enablePeriodicUpdateChecks: Boolean = true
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

    private var systemControlCoordinatorRef: SystemControlCoordinator? = null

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
        onPowerTimerScheduled = { action, delaySec -> systemControlCoordinatorRef?.syncScheduledTimerFromSse(action, delaySec) },
        onPowerTimerCancelled = { systemControlCoordinatorRef?.clearRemoteTimer() },
        onSyncDemoOverride = { demoSessionOverride = it },
        appContext = application
    )

    private val vlcControlCoordinator = VlcControlCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        vlcPlaybackRepo = vlcPlaybackRepo,
        powerScheduleRepo = powerScheduleRepo,
        onTriggerClickHaptic = ::triggerClickHaptic,
        onTriggerSliderTickHaptic = ::triggerSliderTickHaptic,
        onTriggerPowerHaptic = ::triggerPowerHaptic,
        onTriggerSuccessHaptic = ::triggerSuccessHaptic,
        onTriggerErrorHaptic = ::triggerErrorHaptic,
        onHandleRejectionError = { connectionCoordinator.handleRejectionError(it) },
        onShowNotification = ::showNotification,
        appContext = application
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

    private val systemControlCoordinator: SystemControlCoordinator = SystemControlCoordinator(
        scope = viewModelScope,
        uiState = _uiState,
        systemRepo = systemRepo,
        powerScheduleRepo = powerScheduleRepo,
        vlcPlaybackRepo = vlcPlaybackRepo,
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

    init {
        systemControlCoordinatorRef = systemControlCoordinator
        NetworkClientProvider.init(application)
        powerScheduleRepo.setForegroundUiActive(_isAppInForeground.value)
        vlcControlCoordinator.startObserving()
        observeSettings()
        profileCoordinator.observeProfiles()
        initDeviceIdentity()
        connectionCoordinator.startHeartbeat()
        if (enablePeriodicUpdateChecks) {
            updateCoordinator.startPeriodicChecks()
        }
    }

    fun setForegroundState(inForeground: Boolean) {
        if (_isAppInForeground.value == inForeground) return
        _isAppInForeground.value = inForeground
        powerScheduleRepo.setForegroundUiActive(inForeground)
        if (inForeground) {
            AppLogger.d("Lifecycle", "App entered foreground - resuming monitoring")
            connectionCoordinator.startHeartbeat()
            if (enablePeriodicUpdateChecks) {
                updateCoordinator.onForegroundResumed()
            }
            if (!_uiState.value.isSimulatedMode && _uiState.value.selectedProfile != null) {
                refreshConnectionStatus(isManual = false)
            }
        } else {
            AppLogger.d("Lifecycle", "App entered background - pausing heartbeat and SSE listeners")
            connectionCoordinator.pauseMonitoring()
            updateCoordinator.pausePeriodicChecks()
            PowerSyncForegroundService.syncServiceState(getApplication())
        }
    }

    private fun initDeviceIdentity() {
        viewModelScope.launch { initializeDeviceIdentity(prefsRepo, vlcPlaybackRepo, _uiState, connectionCoordinator) }
    }

    private fun observeSettings() {
        viewModelScope.launch {
            prefsRepo.settingsFlow.distinctUntilChanged().collectLatest { settings ->
                applyObservedSettings(settings, demoSessionOverride, _uiState, vlcPlaybackRepo, connectionCoordinator)
            }
        }
    }

    // --- HAPTIC TRIGGER METHODS ---

    fun triggerClickHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled && state.hapticOnButtons) hapticManager.performClick(true, state.hapticIntensity)
    }

    fun triggerPowerHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled && state.hapticOnPowerActions) hapticManager.performPowerAction(true, state.hapticIntensity)
    }

    fun triggerSliderTickHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled && state.hapticOnSliders) hapticManager.performSliderTick(true, state.hapticIntensity)
    }

    fun triggerVolumeKeyHoldEndHaptic() = triggerSliderTickHaptic()

    fun triggerTimelineScrubHaptic(isEndpoint: Boolean) {
        val state = _uiState.value
        if (!state.hapticEnabled || !state.hapticOnSliders) return
        if (isEndpoint) {
            hapticManager.performClick(true, state.hapticIntensity)
        } else {
            hapticManager.performSliderTick(true, state.hapticIntensity)
        }
    }

    fun triggerSuccessHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled) hapticManager.performSuccess(true, state.hapticIntensity)
    }

    fun triggerErrorHaptic() {
        val state = _uiState.value
        if (state.hapticEnabled) hapticManager.performError(true, state.hapticIntensity)
    }

    // --- SETTINGS DISPATCHERS ---

    private inline fun updatePrefWithClick(crossinline save: suspend () -> Unit, crossinline after: () -> Unit = {}) {
        viewModelScope.launch { save() }
        triggerClickHaptic()
        after()
    }

    fun setHapticEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHapticEnabled(enabled) }
        if (enabled) hapticManager.performClick(true, _uiState.value.hapticIntensity)
    }

    fun setHapticIntensity(intensity: HapticIntensity) {
        viewModelScope.launch { prefsRepo.setHapticIntensity(intensity) }
    }

    fun setHapticOnButtons(enabled: Boolean) = updatePrefWithClick({ prefsRepo.setHapticOnButtons(enabled) })

    fun setHapticOnSliders(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHapticOnSliders(enabled) }
        triggerSliderTickHaptic()
    }

    fun setHapticOnPowerActions(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHapticOnPowerActions(enabled) }
        triggerPowerHaptic()
    }

    fun testHapticFeedback(intensity: HapticIntensity) = hapticManager.performPowerAction(true, intensity)

    fun setAutoHeartbeatEnabled(enabled: Boolean) = updatePrefWithClick({ prefsRepo.setAutoHeartbeatEnabled(enabled) }) {
        if (enabled && _isAppInForeground.value) refreshConnectionStatus(isManual = false)
    }

    fun setHeartbeatInterval(seconds: Int) {
        val clamped = seconds.coerceIn(1, 120)
        updatePrefWithClick({ prefsRepo.setHeartbeatIntervalSeconds(clamped) }) {
            if (_isAppInForeground.value) connectionCoordinator.startHeartbeat()
        }
    }

    fun setVlcSeekSeconds(seconds: Int) = updatePrefWithClick({ prefsRepo.setVlcSeekSeconds(seconds.coerceIn(1, 300)) })
    fun setVolumeKeysControlRemote(enabled: Boolean) = updatePrefWithClick({ prefsRepo.setVolumeKeysControlRemote(enabled) })

    fun setDemoModeEnabled(enabled: Boolean) {
        demoSessionOverride = enabled
        _uiState.update { it.copy(isSimulatedMode = enabled, demoModeUserExplicitlyEnabled = enabled) }
        viewModelScope.launch {
            prefsRepo.setDemoModeExplicit(enabled)
            if (!enabled) {
                val realRole = _uiState.value.selectedProfile?.role ?: prefsRepo.getSettings().deviceRole
                _uiState.update { it.copy(deviceRole = realRole, guestVlcOnly = false) }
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
            if (powerScheduleRepo.scheduledState.value.isSimulated) powerScheduleRepo.clearLocalTimer()
            vlcPlaybackRepo.setActiveProfile(_uiState.value.selectedProfile, false)
            connectionCoordinator.clearDemoTelemetryIfNoProfile()
            if (_uiState.value.selectedProfile != null && _isAppInForeground.value) {
                refreshConnectionStatus(isManual = false)
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) = updatePrefWithClick({ prefsRepo.setThemeMode(mode) })
    fun setAmoledDark(enabled: Boolean) = updatePrefWithClick({ prefsRepo.setAmoledDark(enabled) })
    fun setDynamicColor(enabled: Boolean) = updatePrefWithClick({ prefsRepo.setDynamicColor(enabled) })
    fun setPortraitLocked(locked: Boolean) = updatePrefWithClick({ prefsRepo.setPortraitLocked(locked) })
    fun setQuickTilesRequireUnlock(require: Boolean) = updatePrefWithClick({ prefsRepo.setQuickTilesRequireUnlock(require) })
    fun setQuickTilesShutdownDelaySeconds(seconds: Int) = updatePrefWithClick({ prefsRepo.setQuickTilesShutdownDelaySeconds(seconds.coerceIn(0, 300)) })
    fun setQuickTilesRestartDelaySeconds(seconds: Int) = updatePrefWithClick({ prefsRepo.setQuickTilesRestartDelaySeconds(seconds.coerceIn(0, 300)) })

    // --- DASHBOARD REORDERING ---

    fun reorderControls(fromIndex: Int, toIndex: Int) {
        reorderControlOrder(_uiState.value.controlOrder, fromIndex, toIndex)?.let { updated ->
            updatePrefWithClick({ prefsRepo.setControlOrder(updated) })
        }
    }

    fun moveControl(element: DashboardControlElement, direction: Int) {
        moveControlOrderItem(_uiState.value.controlOrder, element, direction)?.let { updated ->
            updatePrefWithClick({ prefsRepo.setControlOrder(updated) })
        }
    }

    fun resetControlOrder() = updatePrefWithClick({ prefsRepo.setControlOrder(DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS) })

    // --- CONNECTION MONITORING, UPDATES & PAIRING DELEGATES ---

    fun selectProfile(profile: PcProfile) = connectionCoordinator.selectProfile(profile)

    fun toggleSimulatedMode() {
        triggerClickHaptic()
        setDemoModeEnabled(!_uiState.value.isSimulatedMode)
    }

    fun retrustCurrentHostCert() = connectionCoordinator.retrustCurrentHostCert()
    fun findMovedPc() = connectionCoordinator.findMovedPc()
    fun refreshConnectionStatus(isManual: Boolean = false) = connectionCoordinator.refreshConnectionStatus(isManual)
    fun checkForCompanionUpdate() = connectionCoordinator.checkForCompanionUpdate()
    fun checkForAppUpdate() = updateCoordinator.checkForAppUpdate(isManual = true)
    fun dismissUpdateBanner() = updateCoordinator.dismissUpdateBanner()
    fun startSystemEventStream(profile: PcProfile?, forceRestart: Boolean = false) = connectionCoordinator.startSystemEventStream(profile, forceRestart)
    fun pairDevice(pin: String, requestedRole: String = "", sig: String = "", ts: Long = 0L) = connectionCoordinator.pairDevice(pin, requestedRole, sig, ts)
    fun connectFromQrPayload(payload: QrConnectionPayload) = connectionCoordinator.connectFromQrPayload(payload)
    fun revokeClient(targetDeviceId: String) = connectionCoordinator.revokeClient(targetDeviceId)
    suspend fun fetchInviteQr(profile: PcProfile, role: String): Result<String> =
        systemRepo.fetchInviteQr(
            profile = profile,
            role = role,
            deviceId = prefsRepo.getDeviceId(),
            deviceName = prefsRepo.getDeviceName()
        )
    fun updateDeviceName(newName: String) = connectionCoordinator.updateDeviceName(newName)
    fun refreshConnectedClients() = connectionCoordinator.refreshConnectedClients()

    // --- INTERACTIVE DEMO SHOWCASE DELEGATES ---

    fun toggleDemoRole() = connectionCoordinator.toggleDemoRole()
    fun toggleDemoGuestPolicy() = connectionCoordinator.toggleDemoGuestPolicy()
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

    fun executePowerAction(action: PowerAction, delayMinutes: Int = 0) = systemControlCoordinator.executePowerAction(action, delayMinutes)
    fun replaceWithPowerAction(action: PowerAction, delayMinutes: Int = 0) = systemControlCoordinator.replaceWithPowerAction(action, delayMinutes)
    fun cancelScheduledShutdown() = systemControlCoordinator.cancelScheduledShutdown()
    fun setSystemVolume(newVolume: Int) = systemControlCoordinator.setSystemVolume(newVolume)
    fun stepSystemVolume(delta: Int, triggerHaptic: Boolean = true) = systemControlCoordinator.stepSystemVolume(delta, triggerHaptic)
    fun toggleSystemMute() = systemControlCoordinator.toggleSystemMute()
    fun selectBrightnessMonitor(monitorId: String?) = systemControlCoordinator.selectBrightnessMonitor(monitorId)
    fun setDisplayBrightness(newBrightness: Int) = systemControlCoordinator.setDisplayBrightness(newBrightness)
    fun stepDisplayBrightness(delta: Int) = systemControlCoordinator.stepDisplayBrightness(delta)
    fun sendWakeOnLan() = systemControlCoordinator.sendWakeOnLan()
    fun executeSystemMediaAction(action: SystemMediaAction) = systemControlCoordinator.executeSystemMediaAction(action)

    // --- VLC PLAYER DELEGATES ---

    fun vlcTogglePlayPause() = vlcControlCoordinator.togglePlayPause()
    fun vlcStop() = vlcControlCoordinator.stop()
    fun vlcNext() = vlcControlCoordinator.next()
    fun vlcPrevious() = vlcControlCoordinator.previous()
    fun vlcSeekDelta(deltaSeconds: Int) = vlcControlCoordinator.seekDelta(deltaSeconds)
    fun vlcSeekPosition(fraction: Float) = vlcControlCoordinator.seekPosition(fraction)
    fun vlcSetVolume(percent: Int) = vlcControlCoordinator.setVolume(percent)
    fun vlcStepVolume(deltaPercent: Int, triggerHaptic: Boolean = true) = vlcControlCoordinator.stepVolume(deltaPercent, triggerHaptic)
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
    fun removeVlcRecentMedia(target: String, mediaType: String) = vlcControlCoordinator.removeRecentMedia(target, mediaType)
    fun clearVlcRecentMedia() = vlcControlCoordinator.clearRecentMedia()
    fun openVlcMediaPath(path: String, enqueue: Boolean = false) = vlcControlCoordinator.openMediaPath(path, enqueue)
    fun queueVlcFolder(folderPath: String, mediaKind: String = "all") = vlcControlCoordinator.queueFolder(folderPath, mediaKind)
    fun clearVlcResumeMarker(target: String, filename: String, title: String) = vlcControlCoordinator.clearResumeMarker(target, filename, title)
    fun loadVlcSubtitlePath(path: String) = vlcControlCoordinator.loadSubtitlePath(path)
    fun openVlcStreamUrl(url: String, enqueue: Boolean = false) = vlcControlCoordinator.openStreamUrl(url, enqueue)
    fun resumeVlcPlayback() = vlcControlCoordinator.resumePlayback()
    fun dismissVlcResumePrompt() = vlcControlCoordinator.dismissResumePrompt()
    fun playNextVlcEpisode(path: String) = vlcControlCoordinator.playNextEpisode(path)
    fun armVlcEndAction(action: PowerAction, mode: VlcEndActionMode) = vlcControlCoordinator.armEndAction(action, mode)
    fun replaceWithVlcEndAction(action: PowerAction, mode: VlcEndActionMode) = vlcControlCoordinator.replaceWithVlcEndAction(action, mode)
    fun cancelVlcEndAction() = vlcControlCoordinator.cancelEndAction()

    // --- PROFILE CRUD & BACKUP DELEGATES ---

    fun exportProfilesJson(): String = profileCoordinator.exportProfilesJson()
    fun importProfiles(imported: List<PcProfile>, replaceExisting: Boolean) = profileCoordinator.importProfiles(imported, replaceExisting)
    fun saveProfile(profile: PcProfile) = profileCoordinator.saveProfile(profile)
    fun deleteProfile(profile: PcProfile) = profileCoordinator.deleteProfile(profile)
    fun setDefaultProfile(profile: PcProfile) = profileCoordinator.setDefaultProfile(profile)

    // --- NOTIFICATIONS, LOGGING & NAVIGATION ---

    fun clearNotification() = _uiState.update { it.copy(lastNotification = null) }

    private fun showNotification(message: String, isError: Boolean = false) {
        if (isError) AppLogger.e("Notification", message) else AppLogger.i("Notification", message)
        _uiState.update { it.copy(lastNotification = UiNotification(message = message, isError = isError)) }
    }

    fun setDebugMode(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDebugMode(enabled)
            AppLogger.setDebugMode(enabled)
            if (enabled) AppLogger.i("Settings", "Debug mode enabled")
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
        powerScheduleRepo.setForegroundUiActive(false)
        PowerSyncForegroundService.syncServiceState(getApplication())
        VlcMediaNotificationManager.cancelNotification(getApplication())
        vlcPlaybackRepo.stopStream()
        connectionCoordinator.onCleared()
        systemControlCoordinator.onCleared()
        updateCoordinator.onCleared()
    }
}
