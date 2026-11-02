package satti.ibraheem.viewmodel

import android.app.Application
import android.content.Context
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
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.VlcClient
import satti.ibraheem.network.WakeOnLanUtil
import satti.ibraheem.service.VlcMediaNotificationManager
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.util.HapticIntensity

class DeskPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val dao = db.pcProfileDao()
    private val vlcClient = VlcClient()
    private val pcClient = PcCompanionClient()
    private val hapticManager = HapticFeedbackManager(application)
    private val prefs = application.getSharedPreferences("deskpulse_settings", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(DeskPulseUiState())
    val uiState: StateFlow<DeskPulseUiState> = _uiState.asStateFlow()

    private val _isVlcScreenActive = MutableStateFlow(false)

    private var vlcPollingJob: Job? = null
    private var vlcStreamJob: Job? = null
    private var pingJob: Job? = null
    private var timerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var volumeJob: Job? = null
    private var brightnessJob: Job? = null

    init {
        activeInstance = this
        loadSettings()
        observeProfiles()
        startVlcPolling()
        startHeartbeat()
    }

    private fun loadSettings() {
        val hapticEnabled = prefs.getBoolean("haptic_enabled", true)
        val intensityStr = prefs.getString("haptic_intensity", HapticIntensity.MEDIUM.name)
            ?: HapticIntensity.MEDIUM.name
        val intensity = try {
            HapticIntensity.valueOf(intensityStr)
        } catch (_: Exception) {
            HapticIntensity.MEDIUM
        }
        val hapticButtons = prefs.getBoolean("haptic_buttons", true)
        val hapticSliders = prefs.getBoolean("haptic_sliders", true)
        val hapticPower = prefs.getBoolean("haptic_power", true)
        val heartbeatEnabled = prefs.getBoolean("heartbeat_enabled", true)
        val heartbeatInterval = prefs.getInt("heartbeat_interval", 5)
        val vlcSeek = prefs.getInt("vlc_seek_seconds", 10)
        val demoExplicit = prefs.getBoolean("demo_mode_user_explicitly_enabled", false)
        val themeModeStr =
            prefs.getString("theme_mode", AppThemeMode.SYSTEM.name) ?: AppThemeMode.SYSTEM.name
        val themeMode = try {
            AppThemeMode.valueOf(themeModeStr)
        } catch (_: Exception) {
            AppThemeMode.SYSTEM
        }
        val amoledDark = prefs.getBoolean("amoled_dark", false)
        val portraitLocked = prefs.getBoolean("portrait_locked", false)
        val quickTilesRequireUnlock = prefs.getBoolean("quick_tiles_require_unlock", false)
        val quickTilesShutdownDelay = prefs.getInt("quick_tiles_shutdown_delay", 0)
        val quickTilesRestartDelay = prefs.getInt("quick_tiles_restart_delay", 0)
        val savedControlOrder = loadControlOrder()

        _uiState.update {
            it.copy(
                hapticEnabled = hapticEnabled,
                hapticIntensity = intensity,
                hapticOnButtons = hapticButtons,
                hapticOnSliders = hapticSliders,
                hapticOnPowerActions = hapticPower,
                autoHeartbeatEnabled = heartbeatEnabled,
                heartbeatIntervalSeconds = heartbeatInterval,
                vlcSeekSeconds = vlcSeek,
                isSimulatedMode = demoExplicit,
                demoModeUserExplicitlyEnabled = demoExplicit,
                themeMode = themeMode,
                isAmoledDark = amoledDark,
                isPortraitLocked = portraitLocked,
                quickTilesRequireUnlock = quickTilesRequireUnlock,
                quickTilesShutdownDelaySeconds = quickTilesShutdownDelay,
                quickTilesRestartDelaySeconds = quickTilesRestartDelay,
                controlOrder = savedControlOrder
            )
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

    // --- HAPTIC SETTINGS ---

    fun setHapticEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("haptic_enabled", enabled).apply()
        _uiState.update { it.copy(hapticEnabled = enabled) }
        if (enabled) {
            hapticManager.performClick(true, _uiState.value.hapticIntensity)
        }
    }

    fun setHapticIntensity(intensity: HapticIntensity) {
        prefs.edit().putString("haptic_intensity", intensity.name).apply()
        _uiState.update { it.copy(hapticIntensity = intensity) }
        hapticManager.performPowerAction(true, intensity)
    }

    fun setHapticOnButtons(enabled: Boolean) {
        prefs.edit().putBoolean("haptic_buttons", enabled).apply()
        _uiState.update { it.copy(hapticOnButtons = enabled) }
        triggerClickHaptic()
    }

    fun setHapticOnSliders(enabled: Boolean) {
        prefs.edit().putBoolean("haptic_sliders", enabled).apply()
        _uiState.update { it.copy(hapticOnSliders = enabled) }
        triggerSliderTickHaptic()
    }

    fun setHapticOnPowerActions(enabled: Boolean) {
        prefs.edit().putBoolean("haptic_power", enabled).apply()
        _uiState.update { it.copy(hapticOnPowerActions = enabled) }
        triggerPowerHaptic()
    }

    fun testHapticFeedback(intensity: HapticIntensity) {
        hapticManager.performPowerAction(true, intensity)
    }

    // --- HEARTBEAT & CONNECTION SETTINGS ---

    fun setAutoHeartbeatEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("heartbeat_enabled", enabled).apply()
        _uiState.update { it.copy(autoHeartbeatEnabled = enabled) }
        triggerClickHaptic()
        if (enabled) {
            refreshConnectionStatus(isManual = false)
        }
    }

    fun setHeartbeatInterval(seconds: Int) {
        val clamped = seconds.coerceIn(1, 120)
        prefs.edit().putInt("heartbeat_interval", clamped).apply()
        _uiState.update { it.copy(heartbeatIntervalSeconds = clamped) }
        triggerClickHaptic()
        startHeartbeat()
        showNotification("Heartbeat check interval: ${clamped}s")
    }

    fun setVlcSeekSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 300)
        prefs.edit().putInt("vlc_seek_seconds", clamped).apply()
        _uiState.update { it.copy(vlcSeekSeconds = clamped) }
        triggerClickHaptic()
        showNotification("VLC skip step: ${clamped}s")
        syncVlcNotification()
    }

    fun setDemoModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("demo_mode_user_explicitly_enabled", enabled).apply()
        triggerClickHaptic()
        _uiState.update {
            it.copy(
                isSimulatedMode = enabled,
                demoModeUserExplicitlyEnabled = enabled,
                lastNotification = UiNotification(
                    message = if (enabled) "Demo mode enabled from settings" else "Real network mode enabled (connecting to PC IP)"
                )
            )
        }
        if (!enabled) {
            refreshConnectionStatus(isManual = true)
        }
    }

    // --- THEME SETTINGS ---

    fun setThemeMode(mode: AppThemeMode) {
        prefs.edit().putString("theme_mode", mode.name).apply()
        _uiState.update { it.copy(themeMode = mode) }
        triggerClickHaptic()
        showNotification("Theme set to ${mode.displayName}")
    }

    fun setAmoledDark(enabled: Boolean) {
        prefs.edit().putBoolean("amoled_dark", enabled).apply()
        _uiState.update { it.copy(isAmoledDark = enabled) }
        triggerClickHaptic()
        showNotification(if (enabled) "AMOLED Pure Black enabled" else "Standard dark theme enabled")
    }

    fun toggleThemeMode(isCurrentlyDark: Boolean) {
        val nextMode = if (isCurrentlyDark) AppThemeMode.LIGHT else AppThemeMode.DARK
        setThemeMode(nextMode)
    }

    fun setPortraitLocked(locked: Boolean) {
        prefs.edit().putBoolean("portrait_locked", locked).apply()
        _uiState.update { it.copy(isPortraitLocked = locked) }
        triggerClickHaptic()
        showNotification(if (locked) "App locked to Portrait mode" else "Auto-rotation enabled")
    }

    // --- QUICK SETTINGS TILES PREFERENCES ---

    fun setQuickTilesRequireUnlock(require: Boolean) {
        prefs.edit().putBoolean("quick_tiles_require_unlock", require).apply()
        _uiState.update { it.copy(quickTilesRequireUnlock = require) }
        triggerClickHaptic()
        showNotification(if (require) "Quick Tiles require unlocked device" else "Quick Tiles usable on lock screen")
    }

    fun setQuickTilesShutdownDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 300)
        prefs.edit().putInt("quick_tiles_shutdown_delay", clamped).apply()
        _uiState.update { it.copy(quickTilesShutdownDelaySeconds = clamped) }
        triggerClickHaptic()
        showNotification(if (clamped > 0) "Quick Shutdown delay: ${clamped}s" else "Quick Shutdown: Immediate (0s)")
    }

    fun setQuickTilesRestartDelaySeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 300)
        prefs.edit().putInt("quick_tiles_restart_delay", clamped).apply()
        _uiState.update { it.copy(quickTilesRestartDelaySeconds = clamped) }
        triggerClickHaptic()
        showNotification(if (clamped > 0) "Quick Restart delay: ${clamped}s" else "Quick Restart: Immediate (0s)")
    }

    // --- DASHBOARD REORDERABLE CONTROLS ---

    private fun loadControlOrder(): List<DashboardControlElement> {
        val saved = prefs.getString("reorderable_control_order", null)
            ?: return DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
        val ids = saved.split(",").filter { it.isNotBlank() }
        val resolved = ids.mapNotNull { DashboardControlElement.fromId(it) }
        val missing =
            DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS.filterNot { resolved.contains(it) }
        return if (resolved.isNotEmpty()) resolved + missing else DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
    }

    private fun saveControlOrder(list: List<DashboardControlElement>) {
        prefs.edit()
            .putString("reorderable_control_order", list.joinToString(",") { it.id })
            .apply()
    }

    fun reorderControls(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        val current = _uiState.value.controlOrder.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        _uiState.update { it.copy(controlOrder = current) }
        saveControlOrder(current)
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
            _uiState.update { it.copy(controlOrder = current) }
            saveControlOrder(current)
            triggerClickHaptic()
        }
    }

    fun resetControlOrder() {
        val defaultList = DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
        _uiState.update { it.copy(controlOrder = defaultList) }
        saveControlOrder(defaultList)
        triggerClickHaptic()
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val interval = state.heartbeatIntervalSeconds.coerceAtLeast(1)
                delay(interval * 1000L)
                if (_uiState.value.autoHeartbeatEnabled && !_uiState.value.isSimulatedMode) {
                    refreshConnectionStatus(isManual = false)
                }
            }
        }
    }

    private fun observeProfiles() {
        viewModelScope.launch {
            dao.getAllProfiles().collectLatest { entities ->
                if (entities.isEmpty()) {
                    // Seed initial default profile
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

                    // Ensure demo mode does not start unless user explicitly enabled it in settings
                    val userExplicitlyWantsDemo =
                        prefs.getBoolean("demo_mode_user_explicitly_enabled", false)

                    _uiState.update {
                        it.copy(
                            profiles = domainProfiles,
                            selectedProfile = selected,
                            isSimulatedMode = userExplicitlyWantsDemo,
                            demoModeUserExplicitlyEnabled = userExplicitlyWantsDemo
                        )
                    }

                    // Check live connectivity
                    refreshConnectionStatus(isManual = false)
                    startVlcEventStream(selected)
                }
            }
        }
    }

    fun selectProfile(profile: PcProfile) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedProfile = profile) }
        refreshConnectionStatus(isManual = true)
        startVlcEventStream(profile)
    }

    fun toggleSimulatedMode() {
        triggerClickHaptic()
        val next = !_uiState.value.isSimulatedMode
        prefs.edit().putBoolean("demo_mode_user_explicitly_enabled", next).apply()
        _uiState.update {
            val msg =
                if (next) "Demo mode enabled (interactive mock data)" else "Real network mode enabled (connecting to PC IP)"
            it.copy(
                isSimulatedMode = next,
                demoModeUserExplicitlyEnabled = next,
                lastNotification = UiNotification(message = msg)
            )
        }
        if (!next) {
            refreshConnectionStatus(isManual = true)
        }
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

            // Check Companion Server
            val statusResult = pcClient.checkStatus(profile)
            val online = statusResult.isOnline
            val latency = statusResult.latencyMs
            val modeMismatch = statusResult.modeMismatchWarning
            val vlcRes = vlcClient.getStatus(profile)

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
                        modeMismatch
                            ?: "Target ${profile.host} unreachable. Verify PC IP and server script."
                    } else modeMismatch
                )
            }

            if (!vlcRes.isConnected) {
                VlcMediaNotificationManager.cancelNotification(getApplication())
            }

            if (modeMismatch != null) {
                triggerErrorHaptic()
                showNotification("⚠️ Server Rejection: $modeMismatch", isError = true)
            }

            if (online) {
                pcClient.getSystemAudio(profile).onSuccess { audio ->
                    _uiState.update { it.copy(systemAudio = audio) }
                }.onFailure { err ->
                    handleRejectionError(err.message)
                }
                pcClient.getDisplayBrightness(profile).onSuccess { brightness ->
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
                    showNotification(
                        "Connection failed: PC is unreachable at ${profile.host}",
                        isError = true
                    )
                }
            }
        }
    }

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

            val result = pcClient.executePowerAction(profile, action, delaySec)
            _uiState.update { it.copy(isExecutingAction = false) }

            result.onSuccess { msg ->
                triggerSuccessHaptic()
                if (delaySec > 0) {
                    startShutdownTimer(delaySec)
                }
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

            val res = pcClient.cancelScheduledShutdown(profile)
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

        // Immediate UI state update for responsive 60/120fps slider motion
        _uiState.update {
            it.copy(systemAudio = it.systemAudio.copy(volume = clamped, isMuted = false))
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        // Cancel previous in-flight request and debounce network traffic
        volumeJob?.cancel()
        volumeJob = viewModelScope.launch {
            delay(50)
            val result = pcClient.setSystemVolume(profile, clamped)
            result.onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification(
                    "System volume error: ${err.message ?: "Could not reach PC"}",
                    isError = true
                )
            }
        }
    }

    fun stepSystemVolume(delta: Int) {
        triggerClickHaptic()
        val current = _uiState.value.systemAudio.volume
        setSystemVolume(current + delta)
    }

    fun toggleSystemMute() {
        triggerClickHaptic()
        val newMute = !_uiState.value.systemAudio.isMuted
        _uiState.update {
            it.copy(systemAudio = it.systemAudio.copy(isMuted = newMute))
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            val result = pcClient.toggleMute(profile, newMute)
            result.onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification(
                    "Mute toggle error: ${err.message ?: "Could not reach PC"}",
                    isError = true
                )
            }
        }
    }

    // --- DISPLAY BRIGHTNESS CONTROLS ---

    fun setDisplayBrightness(newBrightness: Int) {
        val clamped = newBrightness.coerceIn(0, 100)
        triggerSliderTickHaptic()

        // Immediate UI state update for responsive 60/120fps slider motion
        _uiState.update {
            it.copy(displayBrightness = clamped)
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        // Cancel previous in-flight request and debounce network traffic
        brightnessJob?.cancel()
        brightnessJob = viewModelScope.launch {
            delay(50)
            val result = pcClient.setDisplayBrightness(profile, clamped)
            result.onFailure { err ->
                triggerErrorHaptic()
                handleRejectionError(err.message)
                showNotification(
                    "Display brightness error: ${err.message ?: "Could not reach PC"}",
                    isError = true
                )
            }
        }
    }

    fun stepDisplayBrightness(delta: Int) {
        triggerClickHaptic()
        val current = _uiState.value.displayBrightness
        setDisplayBrightness(current + delta)
    }

    // --- VLC CONTROLS ---

    fun setVlcScreenActive(active: Boolean) {
        _isVlcScreenActive.value = active
    }

    fun syncVlcNotification() {
        val state = _uiState.value
        viewModelScope.launch(Dispatchers.Main) {
            try {
                VlcMediaNotificationManager.updateNotification(
                    getApplication(),
                    state.vlcStatus,
                    state.selectedProfile,
                    state.vlcSeekSeconds
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun startVlcEventStream(profile: PcProfile?) {
        vlcStreamJob?.cancel()
        if (profile == null) return

        vlcStreamJob = viewModelScope.launch(Dispatchers.IO) {
            if (_uiState.value.isSimulatedMode) return@launch

            try {
                vlcClient.streamVlcEvents(profile).collect { newStatus ->
                    if (!newStatus.isConnected && !newStatus.errorMessage.isNullOrBlank()) {
                        // Call once: if failed, update state, notify user on app side, and do not retry
                        _uiState.update { current ->
                            current.copy(
                                isVlcOnline = false,
                                vlcStatus = current.vlcStatus.copy(isConnected = false)
                            )
                        }
                        VlcMediaNotificationManager.cancelNotification(getApplication())
                        showNotification(
                            "VLC Events: ${newStatus.errorMessage}. Tap refresh to reconnect.",
                            isError = true
                        )
                    } else {
                        _uiState.update { current ->
                            current.copy(
                                isVlcOnline = newStatus.isConnected,
                                vlcLatencyMs = newStatus.latencyMs ?: current.vlcLatencyMs,
                                vlcStatus = if (newStatus.isConnected) newStatus else current.vlcStatus.copy(
                                    isConnected = false
                                )
                            )
                        }
                        if (newStatus.isConnected) {
                            syncVlcNotification()
                        } else {
                            VlcMediaNotificationManager.cancelNotification(getApplication())
                        }
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { current ->
                    current.copy(
                        isVlcOnline = false,
                        vlcStatus = current.vlcStatus.copy(isConnected = false)
                    )
                }
                VlcMediaNotificationManager.cancelNotification(getApplication())
                showNotification(
                    "VLC Events: ${e.localizedMessage ?: "Connection error"}. Tap refresh to reconnect.",
                    isError = true
                )
            }
        }
    }

    private fun startVlcPolling() {
        vlcPollingJob?.cancel()
        vlcPollingJob = viewModelScope.launch(Dispatchers.IO) {
            // Seed sample media in simulated mode
            if (_uiState.value.isSimulatedMode) {
                _uiState.update {
                    it.copy(
                        vlcStatus = VlcStatus(
                            isConnected = true,
                            latencyMs = 10L,
                            state = PlaybackState.PLAYING,
                            title = "Interstellar - Stay (Hans Zimmer)",
                            artist = "Hans Zimmer",
                            album = "Interstellar Soundtrack",
                            timeSeconds = 142,
                            lengthSeconds = 412,
                            positionPercent = 142f / 412f,
                            volumePercent = 90,
                            playbackRate = 1.0f
                        )
                    )
                }
            }

            var lastFallbackPollTime = 0L

            while (isActive) {
                val state = _uiState.value
                val profile = state.selectedProfile
                val isPlaying = state.vlcStatus.state == PlaybackState.PLAYING

                // 1. Client-Side Progress Interpolation (advances smoothly every second while playing)
                if (isPlaying && state.vlcStatus.lengthSeconds > 0) {
                    val newTime =
                        (state.vlcStatus.timeSeconds + 1).coerceAtMost(state.vlcStatus.lengthSeconds)
                    val isPlaybackFinished = newTime >= state.vlcStatus.lengthSeconds
                    _uiState.update {
                        it.copy(
                            vlcStatus = it.vlcStatus.copy(
                                timeSeconds = newTime,
                                positionPercent = newTime.toFloat() / it.vlcStatus.lengthSeconds,
                                state = if (isPlaybackFinished) PlaybackState.STOPPED else it.vlcStatus.state
                            )
                        )
                    }
                    if (isPlaybackFinished) {
                        VlcMediaNotificationManager.cancelNotification(getApplication())
                    } else {
                        syncVlcNotification()
                    }
                }

                // 2. Slow fallback heartbeat poll only when VLC is offline or event stream disconnected
                val now = System.currentTimeMillis()
                if (!state.isSimulatedMode && profile != null && !state.isVlcOnline && (now - lastFallbackPollTime >= 10000L)) {
                    lastFallbackPollTime = now
                    val status = vlcClient.getStatus(profile)
                    if (status.isConnected) {
                        _uiState.update {
                            it.copy(
                                isVlcOnline = true,
                                vlcLatencyMs = status.latencyMs,
                                vlcStatus = status
                            )
                        }
                        syncVlcNotification()
                    }
                }

                delay(1000L) // 1-second base ticker for smooth client-side interpolation
            }
        }
    }

    fun vlcTogglePlayPause() {
        triggerClickHaptic()
        val current = _uiState.value.vlcStatus.state
        val nextState =
            if (current == PlaybackState.PLAYING) PlaybackState.PAUSED else PlaybackState.PLAYING

        _uiState.update {
            it.copy(vlcStatus = it.vlcStatus.copy(state = nextState))
        }
        syncVlcNotification()

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            showNotification(if (nextState == PlaybackState.PLAYING) "VLC: Playing" else "VLC: Paused")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile, "pl_pause")
        }
    }

    fun vlcStop() {
        triggerClickHaptic()
        _uiState.update {
            it.copy(
                vlcStatus = it.vlcStatus.copy(
                    state = PlaybackState.STOPPED,
                    timeSeconds = 0,
                    positionPercent = 0f
                )
            )
        }
        VlcMediaNotificationManager.cancelNotification(getApplication())

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            showNotification("VLC: Stopped")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile, "pl_stop")
        }
    }

    fun vlcNext() {
        triggerClickHaptic()
        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            _uiState.update {
                it.copy(
                    vlcStatus = it.vlcStatus.copy(
                        title = "Blade Runner 2049 - Tears in the Rain",
                        artist = "Vangelis / Zimmer",
                        timeSeconds = 0,
                        lengthSeconds = 320,
                        positionPercent = 0f,
                        state = PlaybackState.PLAYING
                    )
                )
            }
            syncVlcNotification()
            showNotification("VLC: Next Track")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile, "pl_next")
        }
    }

    fun vlcPrevious() {
        triggerClickHaptic()
        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            _uiState.update {
                it.copy(
                    vlcStatus = it.vlcStatus.copy(
                        title = "Daft Punk - Tron: Solar Sailer",
                        artist = "Daft Punk",
                        timeSeconds = 0,
                        lengthSeconds = 162,
                        positionPercent = 0f,
                        state = PlaybackState.PLAYING
                    )
                )
            }
            syncVlcNotification()
            showNotification("VLC: Previous Track")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile, "pl_previous")
        }
    }

    fun vlcSeekDelta(deltaSeconds: Int) {
        triggerClickHaptic()
        val current = _uiState.value.vlcStatus.timeSeconds
        val total = _uiState.value.vlcStatus.lengthSeconds
        val target = (current + deltaSeconds).coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)

        _uiState.update {
            it.copy(
                vlcStatus = it.vlcStatus.copy(
                    timeSeconds = target,
                    positionPercent = if (total > 0) target.toFloat() / total else 0f
                )
            )
        }
        syncVlcNotification()

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            val param = if (deltaSeconds >= 0) "+${deltaSeconds}s" else "${deltaSeconds}s"
            vlcClient.sendCommand(
                profile,
                "seek",
                mapOf("val" to param)
            )
        }
    }

    fun vlcSeekPosition(fraction: Float) {
        triggerSliderTickHaptic()
        val total = _uiState.value.vlcStatus.lengthSeconds
        val target = (fraction * total).toLong().coerceIn(0L, total)

        _uiState.update {
            it.copy(
                vlcStatus = it.vlcStatus.copy(
                    timeSeconds = target,
                    positionPercent = fraction
                )
            )
        }
        syncVlcNotification()

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            vlcClient.sendCommand(
                profile,
                "seek",
                mapOf("val" to target.toString())
            )
        }
    }

    fun vlcSetVolume(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        triggerSliderTickHaptic()
        val rawVlcVolume = ((clamped / 100.0) * 256).toInt()

        _uiState.update {
            it.copy(
                vlcStatus = it.vlcStatus.copy(
                    volumePercent = clamped,
                    volume = rawVlcVolume
                )
            )
        }
        syncVlcNotification()

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            vlcClient.sendCommand(
                profile,
                "volume",
                mapOf("val" to rawVlcVolume.toString())
            )
        }
    }

    fun vlcToggleFullscreen() {
        triggerClickHaptic()
        val newFs = !_uiState.value.vlcStatus.isFullscreen
        _uiState.update {
            it.copy(vlcStatus = it.vlcStatus.copy(isFullscreen = newFs))
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            showNotification(if (newFs) "VLC: Fullscreen ON" else "VLC: Fullscreen OFF")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile, "fullscreen")
        }
    }

    fun vlcSetPlaybackRate(rate: Float) {
        triggerClickHaptic()
        _uiState.update {
            it.copy(vlcStatus = it.vlcStatus.copy(playbackRate = rate))
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            showNotification("VLC Speed: ${rate}x")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(
                profile,
                "rate",
                mapOf("val" to rate.toString())
            )
        }
    }

    fun fetchVlcPlaylist() {
        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            _uiState.update {
                it.copy(
                    vlcPlaylist = listOf(
                        VlcPlaylistItem(
                            "1",
                            "Hans Zimmer - Stay (Interstellar)",
                            412,
                            isCurrent = true
                        ),
                        VlcPlaylistItem(
                            "2",
                            "Blade Runner 2049 - Tears in the Rain",
                            320,
                            isCurrent = false
                        ),
                        VlcPlaylistItem("3", "Inception - Time", 275, isCurrent = false)
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPlaylist = true) }
            val result = vlcClient.getPlaylist(profile)
            result.onSuccess { playlist ->
                _uiState.update { it.copy(vlcPlaylist = playlist, isLoadingPlaylist = false) }
            }.onFailure {
                _uiState.update { it.copy(isLoadingPlaylist = false) }
            }
        }
    }

    fun playVlcPlaylistItem(itemId: String) {
        triggerClickHaptic()
        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            _uiState.update { state ->
                state.copy(
                    vlcPlaylist = state.vlcPlaylist.map { it.copy(isCurrent = it.id == itemId) },
                    vlcStatus = state.vlcStatus.copy(
                        title = state.vlcPlaylist.find { it.id == itemId }?.name
                            ?: state.vlcStatus.title,
                        state = PlaybackState.PLAYING,
                        timeSeconds = 0
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            vlcClient.sendCommand(profile, "pl_play", mapOf("id" to itemId))
            delay(400)
            val status = vlcClient.getStatus(profile)
            _uiState.update { it.copy(vlcStatus = status) }
            fetchVlcPlaylist()
        }
    }

    fun setVlcAudioTrack(trackId: Int) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedAudioTrackId = trackId) }
        val profile = _uiState.value.selectedProfile ?: return
        viewModelScope.launch {
            vlcClient.sendCommand(profile, "audio_track", mapOf("val" to trackId.toString()))
            showNotification("Audio track changed")
        }
    }

    fun setVlcSubtitleTrack(trackId: Int) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedSubtitleTrackId = trackId) }
        val profile = _uiState.value.selectedProfile ?: return
        viewModelScope.launch {
            vlcClient.sendCommand(profile, "subtitle_track", mapOf("val" to trackId.toString()))
            showNotification(if (trackId < 0) "Subtitles disabled" else "Subtitle track changed")
        }
    }

    // --- WAKE ON LAN ---

    fun sendWakeOnLan() {
        val profile = _uiState.value.selectedProfile ?: return
        triggerPowerHaptic()

        if (!profile.isWolEnabled) {
            triggerErrorHaptic()
            showNotification(
                "Wake-on-LAN is disabled for this PC in configurations",
                isError = true
            )
            return
        }

        if (profile.macAddress.isBlank()) {
            triggerErrorHaptic()
            showNotification(
                "Please set MAC address in Profile settings to use Wake-on-LAN",
                isError = true
            )
            return
        }

        viewModelScope.launch {
            if (_uiState.value.isSimulatedMode) {
                triggerSuccessHaptic()
                showNotification("Wake-on-LAN magic packet sent to ${profile.macAddress} [Simulated]")
                return@launch
            }

            val res = WakeOnLanUtil.sendWakeOnLan(profile.macAddress)
            res.onSuccess {
                triggerSuccessHaptic()
                showNotification(it)
            }.onFailure {
                triggerErrorHaptic()
                showNotification("WOL error: ${it.message}", isError = true)
            }
        }
    }

    // --- SYSTEM-WIDE WINDOWS MEDIA CONTROLS ---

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
            val result = pcClient.executeSystemMediaAction(profile, action)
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

    // --- PROFILE MANAGEMENT ---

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
            // Disable demo mode after PC configurations are saved, unless explicitly enabled by user
            val userExplicitlyWantsDemo =
                prefs.getBoolean("demo_mode_user_explicitly_enabled", false)
            if (!userExplicitlyWantsDemo) {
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
        vlcStreamJob?.cancel()
        vlcPollingJob?.cancel()
        pingJob?.cancel()
        timerJob?.cancel()
        heartbeatJob?.cancel()
        volumeJob?.cancel()
        brightnessJob?.cancel()
        if (activeInstance == this) {
            activeInstance = null
        }
    }

    companion object {
        const val PYTHON_COMPANION_SCRIPT =
            satti.ibraheem.util.CompanionScriptConstants.PYTHON_COMPANION_SCRIPT
        var activeInstance: DeskPulseViewModel? = null
            private set
    }
}
