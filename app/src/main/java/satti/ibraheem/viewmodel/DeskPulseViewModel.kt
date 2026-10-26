package satti.ibraheem.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.VlcClient
import satti.ibraheem.network.WakeOnLanUtil
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.util.HapticIntensity
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class UiNotification(
    val id: Long = System.currentTimeMillis(),
    val message: String,
    val isError: Boolean = false
)

enum class OverallConnectionStatus {
    ONLINE,       // Companion and/or VLC online
    PARTIAL,      // One service online, other offline
    OFFLINE,      // Neither service reachable
    SIMULATED     // In interactive simulation demo mode
}

data class DeskPulseUiState(
    val profiles: List<PcProfile> = emptyList(),
    val selectedProfile: PcProfile? = null,
    val isCompanionOnline: Boolean = false,
    val companionLatencyMs: Long? = null,
    val isVlcOnline: Boolean = false,
    val vlcLatencyMs: Long? = null,
    val isCheckingConnection: Boolean = false,
    val lastCheckedTimestamp: Long? = null,
    val connectionError: String? = null,
    val systemAudio: SystemAudioStatus = SystemAudioStatus(volume = 55, isMuted = false),
    val displayBrightness: Int = 80,
    val vlcStatus: VlcStatus = VlcStatus(),
    val isSimulatedMode: Boolean = false, // Defaults to false once configurations exist, unless user explicitly enabled
    val demoModeUserExplicitlyEnabled: Boolean = false,
    val scheduledShutdownSecondsRemaining: Int? = null,
    val isExecutingAction: Boolean = false,
    val lastNotification: UiNotification? = null,
    // Haptic settings
    val hapticEnabled: Boolean = true,
    val hapticIntensity: HapticIntensity = HapticIntensity.MEDIUM,
    val hapticOnButtons: Boolean = true,
    val hapticOnSliders: Boolean = true,
    val hapticOnPowerActions: Boolean = true,
    // Connection Monitoring settings
    val autoHeartbeatEnabled: Boolean = true,
    val heartbeatIntervalSeconds: Int = 5,
    // VLC Settings
    val vlcSeekSeconds: Int = 10,
    // Theme Mode & AMOLED Pure Black
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val isAmoledDark: Boolean = false,
    // Screen Orientation
    val isPortraitLocked: Boolean = false,
    // Reorderable standard dashboard controls (Power Control is static and excluded)
    val controlOrder: List<DashboardControlElement> = DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
) {
    val overallStatus: OverallConnectionStatus
        get() = when {
            isSimulatedMode -> OverallConnectionStatus.SIMULATED
            isCompanionOnline && isVlcOnline -> OverallConnectionStatus.ONLINE
            isCompanionOnline || isVlcOnline -> OverallConnectionStatus.PARTIAL
            else -> OverallConnectionStatus.OFFLINE
        }

    val primaryLatencyMs: Long?
        get() = companionLatencyMs ?: vlcLatencyMs
}

class DeskPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val dao = db.pcProfileDao()
    private val vlcClient = VlcClient()
    private val pcClient = PcCompanionClient()
    private val hapticManager = HapticFeedbackManager(application)
    private val prefs = application.getSharedPreferences("deskpulse_settings", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(DeskPulseUiState())
    val uiState: StateFlow<DeskPulseUiState> = _uiState.asStateFlow()

    private var vlcPollingJob: Job? = null
    private var pingJob: Job? = null
    private var timerJob: Job? = null
    private var heartbeatJob: Job? = null

    init {
        loadSettings()
        observeProfiles()
        startVlcPolling()
        startHeartbeat()
    }

    private fun loadSettings() {
        val hapticEnabled = prefs.getBoolean("haptic_enabled", true)
        val intensityStr = prefs.getString("haptic_intensity", HapticIntensity.MEDIUM.name) ?: HapticIntensity.MEDIUM.name
        val intensity = try { HapticIntensity.valueOf(intensityStr) } catch (_: Exception) { HapticIntensity.MEDIUM }
        val hapticButtons = prefs.getBoolean("haptic_buttons", true)
        val hapticSliders = prefs.getBoolean("haptic_sliders", true)
        val hapticPower = prefs.getBoolean("haptic_power", true)
        val heartbeatEnabled = prefs.getBoolean("heartbeat_enabled", true)
        val heartbeatInterval = prefs.getInt("heartbeat_interval", 5)
        val vlcSeek = prefs.getInt("vlc_seek_seconds", 10)
        val demoExplicit = prefs.getBoolean("demo_mode_user_explicitly_enabled", false)
        val themeModeStr = prefs.getString("theme_mode", AppThemeMode.SYSTEM.name) ?: AppThemeMode.SYSTEM.name
        val themeMode = try { AppThemeMode.valueOf(themeModeStr) } catch (_: Exception) { AppThemeMode.SYSTEM }
        val amoledDark = prefs.getBoolean("amoled_dark", false)
        val portraitLocked = prefs.getBoolean("portrait_locked", false)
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

    // --- DASHBOARD REORDERABLE CONTROLS ---

    private fun loadControlOrder(): List<DashboardControlElement> {
        val saved = prefs.getString("reorderable_control_order", null) ?: return DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS
        val ids = saved.split(",").filter { it.isNotBlank() }
        val resolved = ids.mapNotNull { DashboardControlElement.fromId(it) }
        val missing = DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS.filterNot { resolved.contains(it) }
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
                    val userExplicitlyWantsDemo = prefs.getBoolean("demo_mode_user_explicitly_enabled", false)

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
                }
            }
        }
    }

    fun selectProfile(profile: PcProfile) {
        triggerClickHaptic()
        _uiState.update { it.copy(selectedProfile = profile) }
        refreshConnectionStatus(isManual = true)
    }

    fun toggleSimulatedMode() {
        triggerClickHaptic()
        val next = !_uiState.value.isSimulatedMode
        prefs.edit().putBoolean("demo_mode_user_explicitly_enabled", next).apply()
        _uiState.update {
            val msg = if (next) "Demo mode enabled (interactive mock data)" else "Real network mode enabled (connecting to PC IP)"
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
            val (online, latency) = pcClient.ping(profile)
            val vlcRes = vlcClient.getStatus(profile.host, profile.vlcPort, profile.vlcPassword)

            _uiState.update {
                it.copy(
                    isCompanionOnline = online,
                    companionLatencyMs = latency,
                    isVlcOnline = vlcRes.isConnected,
                    vlcLatencyMs = vlcRes.latencyMs,
                    vlcStatus = if (vlcRes.isConnected) vlcRes else it.vlcStatus,
                    isCheckingConnection = false,
                    lastCheckedTimestamp = System.currentTimeMillis(),
                    connectionError = if (!online && !vlcRes.isConnected) {
                        "Target ${profile.host} unreachable. Verify PC IP and server script."
                    } else null
                )
            }

            if (online) {
                pcClient.getSystemAudio(profile).onSuccess { audio ->
                    _uiState.update { it.copy(systemAudio = audio) }
                }
                pcClient.getDisplayBrightness(profile).onSuccess { brightness ->
                    _uiState.update { it.copy(displayBrightness = brightness) }
                }
            }

            if (isManual) {
                if (online || vlcRes.isConnected) {
                    triggerSuccessHaptic()
                    showNotification("Connected to ${profile.name} (${latency ?: vlcRes.latencyMs ?: 0}ms)")
                } else {
                    triggerErrorHaptic()
                    showNotification("Connection failed: PC is unreachable at ${profile.host}", isError = true)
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

            val res = pcClient.cancelScheduledShutdown(profile)
            res.onSuccess { msg ->
                triggerSuccessHaptic()
                showNotification(msg)
            }.onFailure { err ->
                triggerErrorHaptic()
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

        _uiState.update {
            it.copy(systemAudio = it.systemAudio.copy(volume = clamped, isMuted = false))
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            val result = pcClient.setSystemVolume(profile, clamped)
            result.onFailure { err ->
                triggerErrorHaptic()
                showNotification("System volume error: ${err.message ?: "Could not reach PC"}", isError = true)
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
                showNotification("Mute toggle error: ${err.message ?: "Could not reach PC"}", isError = true)
            }
        }
    }

    // --- DISPLAY BRIGHTNESS CONTROLS ---

    fun setDisplayBrightness(newBrightness: Int) {
        val clamped = newBrightness.coerceIn(0, 100)
        triggerSliderTickHaptic()

        _uiState.update {
            it.copy(displayBrightness = clamped)
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            val result = pcClient.setDisplayBrightness(profile, clamped)
            result.onFailure { err ->
                triggerErrorHaptic()
                showNotification("Display brightness error: ${err.message ?: "Could not reach PC"}", isError = true)
            }
        }
    }

    fun stepDisplayBrightness(delta: Int) {
        triggerClickHaptic()
        val current = _uiState.value.displayBrightness
        setDisplayBrightness(current + delta)
    }

    // --- VLC CONTROLS ---

    private fun startVlcPolling() {
        vlcPollingJob?.cancel()
        vlcPollingJob = viewModelScope.launch {
            // Seed sample media in simulated mode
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

            while (isActive) {
                delay(1500)
                val state = _uiState.value
                val profile = state.selectedProfile

                if (state.isSimulatedMode) {
                    // Simulate playback time progression
                    if (state.vlcStatus.state == PlaybackState.PLAYING && state.vlcStatus.lengthSeconds > 0) {
                        val newTime = (state.vlcStatus.timeSeconds + 1).coerceAtMost(state.vlcStatus.lengthSeconds)
                        _uiState.update {
                            it.copy(
                                vlcStatus = it.vlcStatus.copy(
                                    timeSeconds = newTime,
                                    positionPercent = newTime.toFloat() / it.vlcStatus.lengthSeconds
                                )
                            )
                        }
                    }
                } else if (profile != null) {
                    val status = vlcClient.getStatus(profile.host, profile.vlcPort, profile.vlcPassword)
                    _uiState.update {
                        it.copy(
                            isVlcOnline = status.isConnected,
                            vlcLatencyMs = status.latencyMs,
                            vlcStatus = status
                        )
                    }
                }
            }
        }
    }

    fun vlcTogglePlayPause() {
        triggerClickHaptic()
        val current = _uiState.value.vlcStatus.state
        val nextState = if (current == PlaybackState.PLAYING) PlaybackState.PAUSED else PlaybackState.PLAYING

        _uiState.update {
            it.copy(vlcStatus = it.vlcStatus.copy(state = nextState))
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            showNotification(if (nextState == PlaybackState.PLAYING) "VLC: Playing" else "VLC: Paused")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile.host, profile.vlcPort, profile.vlcPassword, "pl_pause")
        }
    }

    fun vlcStop() {
        triggerClickHaptic()
        _uiState.update {
            it.copy(vlcStatus = it.vlcStatus.copy(state = PlaybackState.STOPPED, timeSeconds = 0, positionPercent = 0f))
        }

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) {
            showNotification("VLC: Stopped")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile.host, profile.vlcPort, profile.vlcPassword, "pl_stop")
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
            showNotification("VLC: Next Track")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile.host, profile.vlcPort, profile.vlcPassword, "pl_next")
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
            showNotification("VLC: Previous Track")
            return
        }

        viewModelScope.launch {
            vlcClient.sendCommand(profile.host, profile.vlcPort, profile.vlcPassword, "pl_previous")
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

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            val param = if (deltaSeconds >= 0) "+${deltaSeconds}s" else "${deltaSeconds}s"
            vlcClient.sendCommand(
                profile.host,
                profile.vlcPort,
                profile.vlcPassword,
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

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            vlcClient.sendCommand(
                profile.host,
                profile.vlcPort,
                profile.vlcPassword,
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

        val profile = _uiState.value.selectedProfile ?: return
        if (_uiState.value.isSimulatedMode) return

        viewModelScope.launch {
            vlcClient.sendCommand(
                profile.host,
                profile.vlcPort,
                profile.vlcPassword,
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
            vlcClient.sendCommand(profile.host, profile.vlcPort, profile.vlcPassword, "fullscreen")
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
                profile.host,
                profile.vlcPort,
                profile.vlcPassword,
                "rate",
                mapOf("val" to rate.toString())
            )
        }
    }

    // --- WAKE ON LAN ---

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
            val userExplicitlyWantsDemo = prefs.getBoolean("demo_mode_user_explicitly_enabled", false)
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

    fun clearNotification() {
        _uiState.update { it.copy(lastNotification = null) }
    }

    private fun showNotification(message: String, isError: Boolean = false) {
        _uiState.update {
            it.copy(lastNotification = UiNotification(message = message, isError = isError))
        }
    }

    companion object {
        const val PYTHON_COMPANION_SCRIPT = """# DeskPulse Universal PC Companion Server
# Works on Windows, macOS, and Linux
# Requirements: pip install flask pycaw cryptography
# Run: python deskpulse_server.py
# (Optional) Run with Auth and E2EE:
#   DESKPULSE_AUTH_TOKEN="your-token" DESKPULSE_ENCRYPTION_KEY="your-passkey" python deskpulse_server.py

import os
import sys
import platform
import subprocess
import shutil
import base64
import hashlib
import hmac
import time
import socket
import json
import threading
import re
import ipaddress
from flask import Flask, request, jsonify

app = Flask(__name__)
OS_NAME = platform.system().lower()
DISCOVERY_PORT = 5001

# Security & Authentication Configuration (Can be set via env or edited here)
AUTH_TOKEN = os.environ.get("DESKPULSE_AUTH_TOKEN", "").strip()
ENCRYPTION_KEY = os.environ.get("DESKPULSE_ENCRYPTION_KEY", "").strip()

# Initialize AES-256-GCM if cryptography is installed
HAS_CRYPTO = False
aes_gcm_cipher = None
if ENCRYPTION_KEY:
    try:
        from cryptography.hazmat.primitives.ciphers.aead import AESGCM
        derived_key = hashlib.sha256(ENCRYPTION_KEY.encode('utf-8')).digest()
        aes_gcm_cipher = AESGCM(derived_key)
        HAS_CRYPTO = True
        print("[Security] E2EE AES-256-GCM initialized successfully.")
    except Exception as e:
        print(f"[Security Warning] Cryptography module not found. Run: pip install cryptography")

HAS_PYCAW = False
if 'windows' in OS_NAME:
    try:
        from comtypes import CLSCTX_ALL
        from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
        from ctypes import cast, POINTER
        HAS_PYCAW = True
        print("[Audio] Pycaw loaded: Windows Core Audio enabled.")
    except Exception:
        print("[Audio] Pycaw not found. For instant Windows volume control: pip install pycaw")

def _get_pycaw_volume():
    if not HAS_PYCAW:
        return None
    try:
        devices = AudioUtilities.GetSpeakers()
        if hasattr(devices, 'EndpointVolume'):
            return devices.EndpointVolume
        if hasattr(devices, 'Activate'):
            interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
        if hasattr(devices, '_dev') and hasattr(devices._dev, 'Activate'):
            interface = devices._dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            return cast(interface, POINTER(IAudioEndpointVolume))
    except Exception as e:
        print(f"[Error] pycaw get endpoint failed: {e}")
    return None

def set_windows_volume(vol_percent):
    clamped = max(0, min(100, int(vol_percent)))
    if HAS_PYCAW:
        try:
            volume = _get_pycaw_volume()
            if volume:
                volume.SetMasterVolumeLevelScalar(clamped / 100.0, None)
                return True
        except Exception as e:
            print(f"[Error] pycaw set volume failed: {e}")

    if shutil.which("nircmd"):
        try:
            raw_vol = int((clamped / 100.0) * 65535)
            subprocess.run(f"nircmd setsysvolume {raw_vol}", shell=True)
            return True
        except Exception:
            pass

    return False

def set_windows_mute(mute_bool):
    if HAS_PYCAW:
        try:
            volume = _get_pycaw_volume()
            if volume:
                volume.SetMute(1 if mute_bool else 0, None)
                return True
        except Exception as e:
            print(f"[Error] pycaw mute failed: {e}")

    if shutil.which("nircmd"):
        try:
            subprocess.run(f"nircmd mutesysvolume {1 if mute_bool else 0}", shell=True)
            return True
        except Exception:
            pass

    return False

def get_windows_audio():
    if HAS_PYCAW:
        try:
            volume = _get_pycaw_volume()
            if volume:
                vol = int(round(volume.GetMasterVolumeLevelScalar() * 100))
                muted = bool(volume.GetMute())
                return vol, muted
        except Exception as e:
            print(f"[Error] pycaw get audio failed: {e}")
    return 50, False

CURRENT_BRIGHTNESS = 80

def get_system_brightness():
    global CURRENT_BRIGHTNESS
    try:
        import screen_brightness_control as sbc
        b = sbc.get_brightness()
        if isinstance(b, list) and len(b) > 0:
            CURRENT_BRIGHTNESS = int(b[0])
            return CURRENT_BRIGHTNESS
        elif isinstance(b, (int, float)):
            CURRENT_BRIGHTNESS = int(b)
            return CURRENT_BRIGHTNESS
    except Exception:
        pass
    if 'windows' in OS_NAME:
        try:
            cmd = "powershell -Command \"(Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightness).CurrentBrightness\""
            out = subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL).decode().strip()
            if out.isdigit():
                CURRENT_BRIGHTNESS = int(out)
                return CURRENT_BRIGHTNESS
        except Exception:
            pass
    return CURRENT_BRIGHTNESS

def set_system_brightness(percent):
    global CURRENT_BRIGHTNESS
    clamped = max(0, min(100, int(percent)))
    CURRENT_BRIGHTNESS = clamped
    try:
        import screen_brightness_control as sbc
        sbc.set_brightness(clamped)
        return True
    except Exception:
        pass
    if 'windows' in OS_NAME:
        try:
            cmd = f"powershell -Command \"(Get-CimInstance -Namespace root/wmi -ClassName WmiMonitorBrightnessMethods).WmiSetBrightness(1, {clamped})\""
            subprocess.run(cmd, shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass
    elif 'darwin' in OS_NAME:
        try:
            subprocess.run(f"brightness {clamped / 100.0}", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass
    elif 'linux' in OS_NAME:
        try:
            subprocess.run(f"brightnessctl set {clamped}%", shell=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return True
        except Exception:
            pass
    return True

def decrypt_payload_if_needed(raw_data):
    if not isinstance(raw_data, dict) or not raw_data.get('encrypted'):
        return raw_data
    if not HAS_CRYPTO or not aes_gcm_cipher:
        return raw_data
    try:
        iv = base64.b64decode(raw_data['iv'])
        ciphertext = base64.b64decode(raw_data['ciphertext'])
        decrypted_bytes = aes_gcm_cipher.decrypt(iv, ciphertext, None)
        import json
        return json.loads(decrypted_bytes.decode('utf-8'))
    except Exception as e:
        print(f"[Security] E2EE Decryption error: {e}")
        return raw_data

def format_response(data_dict, request_was_encrypted=False):
    if request_was_encrypted and HAS_CRYPTO and aes_gcm_cipher:
        try:
            import json
            plain_bytes = json.dumps(data_dict).encode('utf-8')
            iv = os.urandom(12)
            ciphertext = aes_gcm_cipher.encrypt(iv, plain_bytes, None)
            return jsonify({
                "encrypted": True,
                "iv": base64.b64encode(iv).decode('utf-8'),
                "ciphertext": base64.b64encode(ciphertext).decode('utf-8')
            })
        except Exception as e:
            print(f"[Security] Response encryption error: {e}")
    return jsonify(data_dict)

# Connection tracking for Auto-Discovery Beacon:
# Stops broadcasting when connected, restarts if idle > 3 hours
LAST_CONNECTION_TIME = 0.0
IS_CONNECTED = False
IDLE_RESTART_THRESHOLD = int(os.environ.get("DESKPULSE_IDLE_RESTART_SEC", 3 * 3600))  # 3 hours (10,800s)

@app.before_request
def authenticate_request():
    global LAST_CONNECTION_TIME, IS_CONNECTED
    now = time.time()
    LAST_CONNECTION_TIME = now
    if not IS_CONNECTED:
        IS_CONNECTED = True
        print(f"\n[Auto-Discovery] Connection established with client {request.remote_addr} ({request.method} {request.path}).")
        print("  -> Stopping UDP broadcast beacon (device is now connected).")

    # Enforce Auth Token and HMAC signature if configured
    if AUTH_TOKEN:
        auth_header = request.headers.get("Authorization", "")
        custom_token = request.headers.get("X-DeskPulse-Token", "")
        token = ""
        if auth_header.startswith("Bearer "):
            token = auth_header[7:].strip()
        elif custom_token:
            token = custom_token.strip()

        if token != AUTH_TOKEN:
            return jsonify({"error": "Unauthorized: Invalid or missing DeskPulse Auth Token"}), 401

        # Check HMAC-SHA256 signature if present (prevents replay/tampering)
        sig = request.headers.get("X-DeskPulse-Signature", "")
        ts = request.headers.get("X-DeskPulse-Timestamp", "")
        if sig and ts:
            body_str = request.get_data(as_text=True)
            payload = f"{ts}\n{request.method.upper()}\n{request.path}\n{body_str}"
            expected = hmac.new(AUTH_TOKEN.encode('utf-8'), payload.encode('utf-8'), hashlib.sha256).hexdigest()
            if not hmac.compare_digest(sig, expected):
                return jsonify({"error": "Forbidden: HMAC signature mismatch"}), 403

@app.route('/status', methods=['GET'])
def status():
    return jsonify({
        "status": "online",
        "hostname": platform.node(),
        "os": OS_NAME,
        "platform": platform.platform(),
        "authenticated": bool(AUTH_TOKEN),
        "e2ee_enabled": bool(HAS_CRYPTO and ENCRYPTION_KEY)
    })

@app.route('/audio/status', methods=['GET'])
def audio_status():
    if 'windows' in OS_NAME:
        vol, muted = get_windows_audio()
        result = {"volume": vol, "muted": muted}
    elif 'darwin' in OS_NAME:
        try:
            out = subprocess.check_output("osascript -e 'output volume of (get volume settings)'", shell=True).decode().strip()
            muted_out = subprocess.check_output("osascript -e 'output muted of (get volume settings)'", shell=True).decode().strip()
            result = {"volume": int(out), "muted": muted_out == "true"}
        except Exception:
            result = {"volume": 50, "muted": False}
    else:
        result = {"volume": 50, "muted": False}

    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    return format_response(result, is_enc)

@app.route('/audio/volume', methods=['POST'])
def set_volume():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or request.headers.get("X-DeskPulse-Encrypted") == "true"
    data = decrypt_payload_if_needed(raw_data)
    vol = int(data.get('volume', 50))

    if 'windows' in OS_NAME:
        set_windows_volume(vol)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output volume {vol}'", shell=True)
    else:
        subprocess.run(f"amixer -D pulse sset Master {vol}%", shell=True)
    return format_response({"volume": vol, "muted": False}, is_enc)

@app.route('/audio/mute', methods=['POST'])
def set_mute():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or request.headers.get("X-DeskPulse-Encrypted") == "true"
    data = decrypt_payload_if_needed(raw_data)
    muted = bool(data.get('muted', False))

    if 'windows' in OS_NAME:
        set_windows_mute(muted)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output muted {str(muted).lower()}'", shell=True)
    else:
        state = "mute" if muted else "unmute"
        subprocess.run(f"amixer -D pulse sset Master {state}", shell=True)
    return format_response({"muted": muted}, is_enc)

@app.route('/display/brightness', methods=['GET'])
def get_brightness_route():
    b = get_system_brightness()
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    return format_response({"brightness": b}, is_enc)

@app.route('/display/brightness', methods=['POST'])
def set_brightness_route():
    raw_data = request.get_json(silent=True) or {}
    is_enc = raw_data.get('encrypted', False) or request.headers.get("X-DeskPulse-Encrypted") == "true"
    data = decrypt_payload_if_needed(raw_data)
    b = int(data.get('brightness', 80))
    set_system_brightness(b)
    return format_response({"brightness": max(0, min(100, b))}, is_enc)

def send_system_media_key(key_code_win, mac_cmd, linux_cmd):
    if 'windows' in OS_NAME:
        try:
            import ctypes
            KEYEVENTF_EXTENDEDKEY = 0x0001
            KEYEVENTF_KEYUP = 0x0002
            ctypes.windll.user32.keybd_event(key_code_win, 0, KEYEVENTF_EXTENDEDKEY, 0)
            time.sleep(0.05)
            ctypes.windll.user32.keybd_event(key_code_win, 0, KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP, 0)
            return True
        except Exception as e:
            print(f"[Media] Windows keybd_event error: {e}")
            return False
    elif 'darwin' in OS_NAME:
        try:
            subprocess.run(mac_cmd, shell=True, timeout=2)
            return True
        except Exception as e:
            print(f"[Media] macOS error: {e}")
            return False
    else:
        try:
            subprocess.run(linux_cmd, shell=True, timeout=2)
            return True
        except Exception as e:
            print(f"[Media] Linux error: {e}")
            return False

@app.route('/media/play_pause', methods=['POST'])
def media_play_pause():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB3, # VK_MEDIA_PLAY_PAUSE
        "osascript -e 'tell application \"System Events\" to key code 16'",
        "playerctl play-pause || xdotool key XF86AudioPlay"
    )
    return format_response({"action": "play_pause", "status": "ok"}, is_enc)

@app.route('/media/next', methods=['POST'])
def media_next():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB0, # VK_MEDIA_NEXT_TRACK
        "osascript -e 'tell application \"Spotify\" to next track' 2>/dev/null || osascript -e 'tell application \"Music\" to next track'",
        "playerctl next || xdotool key XF86AudioNext"
    )
    return format_response({"action": "next", "status": "ok"}, is_enc)

@app.route('/media/previous', methods=['POST'])
def media_previous():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB1, # VK_MEDIA_PREV_TRACK
        "osascript -e 'tell application \"Spotify\" to previous track' 2>/dev/null || osascript -e 'tell application \"Music\" to previous track'",
        "playerctl previous || xdotool key XF86AudioPrev"
    )
    return format_response({"action": "previous", "status": "ok"}, is_enc)

@app.route('/media/stop', methods=['POST'])
def media_stop():
    is_enc = request.headers.get("X-DeskPulse-Encrypted") == "true"
    send_system_media_key(
        0xB2, # VK_MEDIA_STOP
        "osascript -e 'tell application \"Spotify\" to pause' 2>/dev/null",
        "playerctl stop || xdotool key XF86AudioStop"
    )
    return format_response({"action": "stop", "status": "ok"}, is_enc)

def _delayed_exec(cmd, delay_sec=1.5):
    import threading
    def worker():
        try:
            time.sleep(delay_sec)
            subprocess.run(cmd, shell=True)
        except Exception as e:
            print(f"[Power Error] Delayed command execution failed: {e}")
    t = threading.Thread(target=worker, daemon=True)
    t.start()

@app.route('/power/shutdown', methods=['POST'])
def shutdown():
    raw_data = request.get_json(silent=True) or {}
    data = decrypt_payload_if_needed(raw_data)
    delay = int(data.get('delay', 0))

    if 'windows' in OS_NAME:
        if delay > 0:
            subprocess.run(f"shutdown /s /t {delay}", shell=True)
        else:
            _delayed_exec("shutdown /s /t 0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("sudo shutdown -h now", 1.5 if delay == 0 else delay)
    else:
        _delayed_exec("systemctl poweroff", 1.5 if delay == 0 else delay)
    return jsonify({"result": "shutdown initiated", "delay": delay, "status": "scheduled"})

@app.route('/power/hibernate', methods=['POST'])
def hibernate():
    if 'windows' in OS_NAME:
        _delayed_exec("shutdown /h", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl hibernate", 1.5)
    return jsonify({"result": "hibernate initiated", "status": "scheduled"})

@app.route('/power/sleep', methods=['POST'])
def sleep():
    if 'windows' in OS_NAME:
        _delayed_exec("rundll32.exe powrprof.dll,SetSuspendState 0,1,0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("pmset sleepnow", 1.5)
    else:
        _delayed_exec("systemctl suspend", 1.5)
    return jsonify({"result": "sleep initiated", "status": "scheduled"})

@app.route('/power/restart', methods=['POST'])
def restart():
    if 'windows' in OS_NAME:
        _delayed_exec("shutdown /r /t 0", 1.5)
    elif 'darwin' in OS_NAME:
        _delayed_exec("sudo shutdown -r now", 1.5)
    else:
        _delayed_exec("systemctl reboot", 1.5)
    return jsonify({"result": "restart initiated", "status": "scheduled"})

@app.route('/power/lock', methods=['POST'])
def lock():
    if 'windows' in OS_NAME:
        subprocess.run("rundll32.exe user32.dll,LockWorkStation", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("pmset displaysleepnow", shell=True)
    else:
        subprocess.run("loginctl lock-session", shell=True)
    return jsonify({"result": "lock initiated"})

@app.route('/power/cancel', methods=['POST'])
def cancel_shutdown():
    if 'windows' in OS_NAME:
        subprocess.run("shutdown /a", shell=True)
    return jsonify({"result": "cancelled"})

def detect_adapters():
    adapters = []
    try:
        import psutil
        for iface_name, addrs in psutil.net_if_addrs().items():
            for addr in addrs:
                if addr.family == socket.AF_INET and addr.address != '127.0.0.1':
                    bcast = addr.broadcast or '255.255.255.255'
                    adapters.append({'name': iface_name, 'ip': addr.address, 'broadcast': bcast})
        if adapters:
            return adapters
    except Exception:
        pass

    os_type = platform.system().lower()
    if 'windows' in os_type:
        try:
            cmd = 'powershell -NoProfile -Command "Get-NetIPAddress -AddressFamily IPv4 | Select-Object -Property InterfaceAlias, IPAddress, PrefixLength | ConvertTo-Json"'
            raw = subprocess.check_output(cmd, shell=True, stderr=subprocess.DEVNULL, text=True).strip()
            if raw:
                import json
                items = json.loads(raw)
                if isinstance(items, dict):
                    items = [items]
                for item in items:
                    ip = item.get('IPAddress')
                    alias = item.get('InterfaceAlias', 'Adapter')
                    prefix = item.get('PrefixLength', 24)
                    if ip and ip != '127.0.0.1' and 'loopback' not in alias.lower():
                        try:
                            net = ipaddress.IPv4Network(f'{ip}/{prefix}', strict=False)
                            bcast = str(net.broadcast_address)
                        except Exception:
                            bcast = '255.255.255.255'
                        adapters.append({'name': alias, 'ip': ip, 'broadcast': bcast})
        except Exception:
            pass

        if not adapters:
            try:
                out = subprocess.check_output('ipconfig /all', shell=True, text=True, stderr=subprocess.DEVNULL)
                current_adapter = 'Ethernet/Wi-Fi'
                current_ip = None
                current_mask = '255.255.255.0'
                for line in out.splitlines():
                    line_s = line.strip()
                    if line and not line.startswith(' ') and ':' in line:
                        current_adapter = line.split(':')[0].strip()
                        current_ip = None
                    elif 'IPv4 Address' in line_s or 'IP Address' in line_s:
                        m = re.search(r'(\d+\.\d+\.\d+\.\d+)', line_s)
                        if m:
                            current_ip = m.group(1)
                    elif 'Subnet Mask' in line_s:
                        m = re.search(r'(\d+\.\d+\.\d+\.\d+)', line_s)
                        if m:
                            current_mask = m.group(1)
                    if current_ip and current_ip != '127.0.0.1':
                        try:
                            net = ipaddress.IPv4Network(f'{current_ip}/{current_mask}', strict=False)
                            bcast = str(net.broadcast_address)
                        except Exception:
                            bcast = '255.255.255.255'
                        adapters.append({'name': current_adapter, 'ip': current_ip, 'broadcast': bcast})
                        current_ip = None
            except Exception:
                pass
    elif 'darwin' in os_type:
        try:
            out = subprocess.check_output('ifconfig', shell=True, text=True, stderr=subprocess.DEVNULL)
            current_iface = 'en0'
            for line in out.splitlines():
                if line and not line.startswith('\t') and not line.startswith(' '):
                    current_iface = line.split(':')[0]
                elif 'inet ' in line:
                    parts = line.strip().split()
                    ip = parts[1]
                    bcast = '255.255.255.255'
                    if 'broadcast' in parts:
                        bcast = parts[parts.index('broadcast') + 1]
                    if ip != '127.0.0.1':
                        adapters.append({'name': current_iface, 'ip': ip, 'broadcast': bcast})
        except Exception:
            pass
    else:
        try:
            out = subprocess.check_output(['ip', '-4', '-o', 'addr', 'show'], text=True, stderr=subprocess.DEVNULL)
            for line in out.splitlines():
                parts = line.strip().split()
                if len(parts) >= 4:
                    iface = parts[1]
                    ip = parts[3].split('/')[0]
                    bcast = '255.255.255.255'
                    if 'brd' in parts:
                        bcast = parts[parts.index('brd') + 1]
                    if iface != 'lo' and ip != '127.0.0.1':
                        adapters.append({'name': iface, 'ip': ip, 'broadcast': bcast})
        except Exception:
            pass

    if not adapters:
        try:
            host_ips = socket.gethostbyname_ex(socket.gethostname())[2]
            for i, ip in enumerate(host_ips):
                if ip != '127.0.0.1':
                    adapters.append({'name': f'Interface {i+1}', 'ip': ip, 'broadcast': '255.255.255.255'})
        except Exception:
            pass

    seen_ips = set()
    deduped = []
    for ad in adapters:
        if ad['ip'] not in seen_ips:
            seen_ips.add(ad['ip'])
            deduped.append(ad)
    return deduped

def select_network_adapter():
    adapters = detect_adapters()
    print("\n" + "=" * 60)
    print(" Network Adapter Selection for UDP Auto-Discovery Beacon")
    print("=" * 60)
    print("  [0] All Network Interfaces (Global Broadcast: 255.255.255.255) [Default]")
    for idx, ad in enumerate(adapters, 1):
        print(f"  [{idx}] {ad['name']} -> IP: {ad['ip']} (Broadcast: {ad['broadcast']})")
    print("=" * 60)

    env_choice = os.environ.get("DESKPULSE_BROADCAST_ADAPTER", "").strip()
    if env_choice:
        if env_choice.isdigit():
            c = int(env_choice)
            if 1 <= c <= len(adapters):
                chosen = adapters[c - 1]
                print(f"[Selection] Selected via DESKPULSE_BROADCAST_ADAPTER: [{c}] {chosen['name']} ({chosen['ip']})\n")
                return chosen
        elif env_choice.lower() in ("0", "all"):
            print("[Selection] Selected All Interfaces via DESKPULSE_BROADCAST_ADAPTER\n")
            return None
        for ad in adapters:
            if env_choice.lower() in ad['name'].lower() or env_choice == ad['ip']:
                print(f"[Selection] Selected via DESKPULSE_BROADCAST_ADAPTER: {ad['name']} ({ad['ip']})\n")
                return ad

    if not sys.stdin or not sys.stdin.isatty():
        print("[Selection] Non-interactive shell detected: Defaulting to [0] All Network Interfaces\n")
        return None

    try:
        user_input = input("Enter adapter number to broadcast on (or press Enter for [0] All): ").strip()
        if user_input.isdigit():
            c = int(user_input)
            if 1 <= c <= len(adapters):
                chosen = adapters[c - 1]
                print(f"[Selection] Active Broadcaster: [{c}] {chosen['name']} -> IP: {chosen['ip']} (Broadcast: {chosen['broadcast']})\n")
                return chosen
    except (EOFError, KeyboardInterrupt):
        print("\n[Selection] Defaulting to [0] All Network Interfaces\n")
    except Exception:
        pass

    print("[Selection] Active Broadcaster: [0] All Network Interfaces (255.255.255.255)\n")
    return None

def start_discovery_beacon(adapter=None):
    def beacon_worker():
        global IS_CONNECTED, LAST_CONNECTION_TIME
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        try:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        except Exception:
            pass
        try:
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        except Exception:
            pass
        bound = False
        try:
            sock.bind(('', DISCOVERY_PORT))
            bound = True
        except Exception as e:
            print(f"[Discovery Warning] Could not bind UDP socket: {e}")
        sock.settimeout(1.0)
        last_broadcast_time = 0

        if adapter and adapter.get('broadcast'):
            broadcast_targets = [adapter['broadcast']]
            if adapter['broadcast'] != '255.255.255.255':
                broadcast_targets.append('255.255.255.255')
            adapter_ip = adapter.get('ip', '')
        else:
            broadcast_targets = ['255.255.255.255', '<broadcast>']
            adapter_ip = ''

        while True:
            now = time.time()
            if IS_CONNECTED and LAST_CONNECTION_TIME > 0:
                idle_duration = now - LAST_CONNECTION_TIME
                if idle_duration >= IDLE_RESTART_THRESHOLD:
                    IS_CONNECTED = False
                    hours_idle = idle_duration / 3600.0
                    print(f"\n[Auto-Discovery] No connection activity for {hours_idle:.1f} hours (> 3h threshold).")
                    print("  -> Restarting UDP auto-discovery beacon.")

            payload_dict = {
                "service": "lazyass",
                "hostname": platform.node(),
                "os": OS_NAME,
                "port": 5000,
                "authenticated": bool(AUTH_TOKEN),
                "e2ee_enabled": bool(HAS_CRYPTO and ENCRYPTION_KEY),
                "version": "1.0"
            }
            if adapter_ip:
                payload_dict["ip"] = adapter_ip
            payload_bytes = json.dumps(payload_dict).encode('utf-8')

            if not IS_CONNECTED:
                if now - last_broadcast_time >= 3.0:
                    for target_ip in broadcast_targets:
                        try:
                            sock.sendto(payload_bytes, (target_ip, DISCOVERY_PORT))
                        except Exception:
                            pass
                    last_broadcast_time = now

            if bound:
                try:
                    data, addr = sock.recvfrom(2048)
                    if data:
                        sock.sendto(payload_bytes, addr)
                except socket.timeout:
                    pass
                except Exception:
                    time.sleep(0.2)
            else:
                time.sleep(1.0)

    t = threading.Thread(target=beacon_worker, daemon=True)
    t.start()
    target_desc = f"{adapter['name']} ({adapter['ip']}) -> {adapter['broadcast']}" if adapter else "All Interfaces (255.255.255.255)"
    print(f"[Discovery] UDP auto-discovery beacon running on port {DISCOVERY_PORT} [{target_desc}]")

if __name__ == '__main__':
    selected_adapter = select_network_adapter()
    print("======================================================")
    print(" Lazy Assistant (Lazy Ass) Universal PC Companion Server")
    print(f" OS: {OS_NAME.capitalize()} | Host: {platform.node()}")
    print(f" Authentication: {'[ENABLED]' if AUTH_TOKEN else '[DISABLED - Open LAN]'}")
    print(f" E2EE Encryption: {'[ENABLED AES-256-GCM]' if (HAS_CRYPTO and ENCRYPTION_KEY) else '[DISABLED - Plaintext]'}")
    print(f" Auto-Discovery: UDP beacon active on port {DISCOVERY_PORT}")
    print(f" Broadcast Policy: Stops when connected | Restarts after 3h idle")
    if selected_adapter:
        print(f" Selected Adapter: {selected_adapter['name']} ({selected_adapter['ip']}) -> {selected_adapter['broadcast']}")
    else:
        print(" Selected Adapter: All Network Interfaces (Global Broadcast)")
    print(" Listening on http://0.0.0.0:5000")
    print("======================================================")
    start_discovery_beacon(selected_adapter)
    app.run(host='0.0.0.0', port=5000)
"""
    }
}
