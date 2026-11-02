package satti.ibraheem.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.DeskPulsePreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.service.VlcMediaNotificationManager
import satti.ibraheem.util.CompanionScriptConstants
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.util.HapticIntensity

class DeskPulseViewModel @JvmOverloads constructor(
    application: Application,
    private val prefsRepo: DeskPulsePreferencesRepository = DeskPulsePreferencesRepository.getInstance(application),
    private val systemRepo: PcSystemRepository = PcSystemRepository(),
    private val vlcPlaybackRepo: VlcPlaybackRepository = VlcPlaybackRepository.getInstance(application),
    private val vlcMediaRepo: VlcMediaRepository = VlcMediaRepository(),
    private val hapticManager: HapticFeedbackManager = HapticFeedbackManager(application),
    private val dao: PcProfileDao = AppDatabase.getInstance(application).pcProfileDao()
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(DeskPulseUiState())
    val uiState: StateFlow<DeskPulseUiState> = _uiState.asStateFlow()

    private val _isVlcScreenActive = MutableStateFlow(false)

    private var pingJob: Job? = null
    private var timerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var volumeJob: Job? = null
    private var brightnessJob: Job? = null

    init {
        observeSettings()
        observeProfiles()
        observePlaybackState()
        startHeartbeat()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            prefsRepo.settingsFlow.collectLatest { settings ->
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
                        isPortraitLocked = settings.isPortraitLocked,
                        quickTilesRequireUnlock = settings.quickTilesRequireUnlock,
                        quickTilesShutdownDelaySeconds = settings.quickTilesShutdownDelaySeconds,
                        quickTilesRestartDelaySeconds = settings.quickTilesRestartDelaySeconds,
                        controlOrder = settings.controlOrder
                    )
                }
                vlcPlaybackRepo.setSeekSeconds(settings.vlcSeekSeconds)
            }
        }
    }

    private fun observeProfiles() {
        viewModelScope.launch {
            dao.getAllProfiles().collectLatest { entities ->
                if (entities.isEmpty()) {
                    val defaultProfile = PcProfileEntity(
                        name = "My Desktop PC",
                        host = "192.168.1.100",
                        agentPort = 5000,
                        vlcPort = 8080,
                        vlcPassword = "admin",
                        macAddress = "00:11:22:33:44:55",
                        osType = "WINDOWS",
                        isDefault = true
                    )
                    dao.insertProfile(defaultProfile)
                } else {
                    val domainProfiles = entities.map { it.toDomain() }
                    val currentSelectedId = _uiState.value.selectedProfile?.id
                    val selected = domainProfiles.find { it.id == currentSelectedId }
                        ?: domainProfiles.find { it.isDefault }
                        ?: domainProfiles.firstOrNull()

                    val isSimulated = _uiState.value.demoModeUserExplicitlyEnabled

                    _uiState.update {
                        it.copy(
                            profiles = domainProfiles,
                            selectedProfile = selected,
                            isSimulatedMode = isSimulated
                        )
                    }

                    vlcPlaybackRepo.setActiveProfile(selected, isSimulated)
                    refreshConnectionStatus(isManual = false)
                    startVlcEventStream(selected)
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
        if (enabled) {
            refreshConnectionStatus(isManual = false)
        }
    }

    fun setHeartbeatInterval(seconds: Int) {
        val clamped = seconds.coerceIn(1, 120)
        viewModelScope.launch { prefsRepo.setHeartbeatIntervalSeconds(clamped) }
        triggerClickHaptic()
        startHeartbeat()
        showNotification("Heartbeat check interval: ${clamped}s")
    }

    fun setVlcSeekSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 300)
        viewModelScope.launch { prefsRepo.setVlcSeekSeconds(clamped) }
        triggerClickHaptic()
        showNotification("VLC skip step: ${clamped}s")
    }

    fun setDemoModeEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDemoModeExplicit(enabled) }
        triggerClickHaptic()
        vlcPlaybackRepo.setActiveProfile(_uiState.value.selectedProfile, enabled)
        if (!enabled) {
            refreshConnectionStatus(isManual = true)
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
        triggerClickHaptic()
        showNotification("Theme set to ${mode.displayName}")
    }

    fun setAmoledDark(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAmoledDark(enabled) }
        triggerClickHaptic()
        showNotification(if (enabled) "AMOLED Pure Black enabled" else "Standard dark theme enabled")
    }

    fun toggleThemeMode(isCurrentlyDark: Boolean) {
        val nextMode = if (isCurrentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK
        setThemeMode(nextMode)
    }

    fun setPortraitLocked(locked: Boolean) {
        viewModelScope.launch { prefsRepo.setPortraitLocked(locked) }
        triggerClickHaptic()
        showNotification(if (locked) "App locked to Portrait mode" else "Auto-rotation enabled")
    }

    fun setQuickTilesRequireUnlock(require: Boolean) {
        viewModelScope.launch { prefsRepo.setQuickTilesRequireUnlock(require) }
        triggerClickHaptic()
        showNotification(if (require) "Quick Tiles require unlocked device" else "Quick Tiles usable on lock screen")
    }

    fun setQuickTilesShutdownDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 300)
        viewModelScope.launch { prefsRepo.setQuickTilesShutdownDelaySeconds(clamped) }
        triggerClickHaptic()
        showNotification(if (clamped > 0) "Quick Shutdown delay: ${clamped}s" else "Quick Shutdown: Immediate (0s)")
    }

    fun setQuickTilesRestartDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 300)
        viewModelScope.launch { prefsRepo.setQuickTilesRestartDelaySeconds(clamped) }
        triggerClickHaptic()
        showNotification(if (clamped > 0) "Quick Restart delay: ${clamped}s" else "Quick Restart: Immediate (0s)")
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
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                val interval = _uiState.value.heartbeatIntervalSeconds.coerceAtLeast(1)
                delay(interval * 1000L)
                if (_uiState.value.autoHeartbeatEnabled && !_uiState.value.isSimulatedMode) {
                    refreshConnectionStatus(isManual = false)
                }
            }
        }
    }

    fun selectProfile(profile: PcProfile) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedProfile = profile) }
        vlcPlaybackRepo.setActiveProfile(profile, _uiState.value.isSimulatedMode)
        refreshConnectionStatus(isManual = true)
        startVlcEventStream(profile)
    }

    fun toggleSimulatedMode() {
        triggerClickHaptic()
        val next = !_uiState.value.isSimulatedMode
        setDemoModeEnabled(next)
    }

    fun refreshConnectionStatus(isManual: Boolean = false) {
        val profile = _uiState.value.selectedProfile ?: return
        pingJob?.cancel()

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
                        connectionError = null
                    )
                }
                if (isManual) {
                    triggerSuccessHaptic()
                    showNotification("Connection active: 8ms latency [Simulator]")
                }
                return@launch
            }

            val statusResult = systemRepo.checkStatus(profile)
            val online = statusResult.isOnline
            val latency = statusResult.latencyMs
            val modeMismatch = statusResult.modeMismatchWarning
            val vlcRes = vlcMediaRepo.getStatus(profile)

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
                    connectionError = if (!online && !vlcRes.isConnected) {
                        modeMismatch ?: "Target ${profile.host} unreachable. Verify PC IP and server script."
                    } else modeMismatch
                )
            }

            vlcPlaybackRepo.updateStatus(vlcRes)

            if (modeMismatch != null) {
                triggerErrorHaptic()
                showNotification("⚠️ Server Rejection: $modeMismatch", isError = true)
            }

            if (online) {
                systemRepo.getSystemAudio(profile).onSuccess { audio ->
                    _uiState.update { it.copy(systemAudio = audio) }
                }.onFailure { err ->
                    handleRejectionError(err.message)
                }
                systemRepo.getDisplayBrightness(profile).onSuccess { brightness ->
                    _uiState.update { it.copy(displayBrightness = brightness) }
                }.onFailure { err ->
                    handleRejectionError(err.message)
                }
            }

            if (online || vlcRes.isConnected) {
                startVlcEventStream(profile)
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
        vlcPlaybackRepo.startStream(
            profile = profile,
            onStatus = { status ->
                _uiState.update { it.copy(isVlcOnline = true, vlcStatus = status) }
            },
            onError = { errMsg ->
                _uiState.update { it.copy(isVlcOnline = false, vlcStatus = it.vlcStatus.copy(isConnected = false)) }
                showNotification("VLC Events: $errMsg. Tap refresh to reconnect.", isError = true)
            }
        )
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
                showNotification("${action.title} failed: ${err.message ?: "Could not reach PC companion"}", isError = true)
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

    fun setDisplayBrightness(newBrightness: Int) {
        val clamped = newBrightness.coerceIn(0, 100)
        triggerSliderTickHaptic()
        _uiState.update { it.copy(displayBrightness = clamped) }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        brightnessJob?.cancel()
        brightnessJob = viewModelScope.launch {
            delay(50)
            systemRepo.setDisplayBrightness(profile, clamped).onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification("Display brightness error: ${err.message ?: "Could not reach PC"}", isError = true)
            }
        }
    }

    fun stepDisplayBrightness(delta: Int) {
        triggerClickHaptic()
        setDisplayBrightness(_uiState.value.displayBrightness + delta)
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

    fun setVlcScreenActive(active: Boolean) {
        _isVlcScreenActive.value = active
    }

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
        showNotification("Audio track changed")
    }

    fun setVlcSubtitleTrack(trackId: Int) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedSubtitleTrackId = trackId) }
        vlcPlaybackRepo.setSubtitleTrack(trackId)
        showNotification(if (trackId < 0) "Subtitles disabled" else "Subtitle track changed")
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
        if (msg.contains("Mismatch", ignoreCase = true) ||
            msg.contains("Forbidden", ignoreCase = true) ||
            msg.contains("Unauthorized", ignoreCase = true) ||
            msg.contains("Decryption failed", ignoreCase = true) ||
            msg.contains("E2EE", ignoreCase = true)
        ) {
            _uiState.update { it.copy(modeMismatchWarning = msg) }
            triggerErrorHaptic()
            showNotification("⚠️ Server Rejection: $msg", isError = true)
        }
    }

    fun dismissModeMismatchWarning() {
        _uiState.update { it.copy(modeMismatchWarning = null) }
    }

    fun clearNotification() {
        _uiState.update { it.copy(lastNotification = null) }
    }

    private fun showNotification(message: String, isError: Boolean = false) {
        _uiState.update {
            it.copy(lastNotification = UiNotification(message = message, isError = isError))
        }
    }

    override fun onCleared() {
        super.onCleared()
        VlcMediaNotificationManager.cancelNotification(getApplication())
        vlcPlaybackRepo.stopStream()
        pingJob?.cancel()
        timerJob?.cancel()
        heartbeatJob?.cancel()
        volumeJob?.cancel()
        brightnessJob?.cancel()
    }

    companion object {
        const val PYTHON_COMPANION_SCRIPT =
            CompanionScriptConstants.PYTHON_COMPANION_SCRIPT
    }
}
