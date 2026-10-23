package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.PcProfileEntity
import com.example.model.OsType
import com.example.model.PcProfile
import com.example.model.PlaybackState
import com.example.model.PowerAction
import com.example.model.SystemAudioStatus
import com.example.model.VlcStatus
import com.example.network.PcCompanionClient
import com.example.network.VlcClient
import com.example.network.WakeOnLanUtil
import com.example.util.HapticFeedbackManager
import com.example.util.HapticIntensity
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
    val vlcStatus: VlcStatus = VlcStatus(),
    val isSimulatedMode: Boolean = true, // Defaults to simulated for instant interactive testing out-of-the-box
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
    val heartbeatIntervalSeconds: Int = 5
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

        _uiState.update {
            it.copy(
                hapticEnabled = hapticEnabled,
                hapticIntensity = intensity,
                hapticOnButtons = hapticButtons,
                hapticOnSliders = hapticSliders,
                hapticOnPowerActions = hapticPower,
                autoHeartbeatEnabled = heartbeatEnabled,
                heartbeatIntervalSeconds = heartbeatInterval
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
        prefs.edit().putInt("heartbeat_interval", seconds).apply()
        _uiState.update { it.copy(heartbeatIntervalSeconds = seconds) }
        triggerClickHaptic()
        startHeartbeat()
    }

    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val interval = state.heartbeatIntervalSeconds.coerceAtLeast(3)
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

                    _uiState.update {
                        it.copy(
                            profiles = domainProfiles,
                            selectedProfile = selected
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
        _uiState.update {
            val next = !it.isSimulatedMode
            val msg = if (next) "Simulator mode enabled (interactive mock data)" else "Real network mode enabled (connecting to PC IP)"
            it.copy(
                isSimulatedMode = next,
                lastNotification = UiNotification(message = msg)
            )
        }
        if (!_uiState.value.isSimulatedMode) {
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
            val (online, latency) = pcClient.ping(profile.host, profile.agentPort)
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
                pcClient.getSystemAudio(profile.host, profile.agentPort).onSuccess { audio ->
                    _uiState.update { it.copy(systemAudio = audio) }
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

            val result = pcClient.executePowerAction(profile.host, profile.agentPort, action, delaySec)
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

            val res = pcClient.cancelScheduledShutdown(profile.host, profile.agentPort)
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
            val result = pcClient.setSystemVolume(profile.host, profile.agentPort, clamped)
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
            val result = pcClient.toggleMute(profile.host, profile.agentPort, newMute)
            result.onFailure { err ->
                triggerErrorHaptic()
                showNotification("Mute toggle error: ${err.message ?: "Could not reach PC"}", isError = true)
            }
        }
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
# Requirements: pip install flask pycaw
# (Note: pycaw enables instant native Windows Core Audio volume control)
# Run: python deskpulse_server.py

import os
import sys
import platform
import subprocess
import shutil
from flask import Flask, request, jsonify

app = Flask(__name__)
OS_NAME = platform.system().lower()

HAS_PYCAW = False
if 'windows' in OS_NAME:
    try:
        from comtypes import CLSCTX_ALL
        from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
        from ctypes import cast, POINTER
        HAS_PYCAW = True
        print("[Audio] Pycaw loaded: Windows Core Audio enabled.")
    except Exception as e:
        print("[Audio] Pycaw not found. For instant Windows volume control: pip install pycaw")

def set_windows_volume(vol_percent):
    clamped = max(0, min(100, int(vol_percent)))
    if HAS_PYCAW:
        try:
            from comtypes import CLSCTX_ALL
            from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
            from ctypes import cast, POINTER
            devices = AudioUtilities.GetSpeakers()
            interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            volume = cast(interface, POINTER(IAudioEndpointVolume))
            volume.SetMasterVolumeLevelScalar(clamped / 100.0, None)
            return True
        except Exception as e:
            print(f"[Error] pycaw set volume failed: {e}")

    # Fallback 1: nircmd if present
    if shutil.which("nircmd"):
        try:
            raw_vol = int((clamped / 100.0) * 65535)
            subprocess.run(f"nircmd setsysvolume {raw_vol}", shell=True)
            return True
        except Exception:
            pass

    # Fallback 2: PowerShell Core Audio
    ps_code = f'''
Add-Type -TypeDefinition @'
using System.Runtime.InteropServices;
[Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
interface IAudioEndpointVolume {{
    int f(); int g(); int h(); int j();
    int SetMasterVolumeLevelScalar(float fLevel, System.Guid pguidEventContext);
    int k();
    int GetMasterVolumeLevelScalar(out float pfLevel);
    int SetMute([MarshalAs(UnmanagedType.Bool)] bool bMute, System.Guid pguidEventContext);
    int GetMute(out bool pbMute);
}}
[Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
interface IMMDevice {{ int Activate(ref System.Guid id, int clsCtx, int p, out IAudioEndpointVolume aev); }}
[Guid("A95664D0-3614-4AF4-4066-707A87E8B383"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
interface IMMDeviceEnumerator {{ int f(); int GetDefaultAudioEndpoint(int d, int r, out IMMDevice ep); }}
[ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")] class MMDevEnumComp {{}}
public class WinVol {{
    public static void SetVol(float v) {{
        var e = (IMMDeviceEnumerator)(new MMDevEnumComp());
        IMMDevice dev; e.GetDefaultAudioEndpoint(0, 1, out dev);
        IAudioEndpointVolume epv;
        var g = typeof(IAudioEndpointVolume).GUID;
        dev.Activate(ref g, 1, 0, out epv);
        epv.SetMasterVolumeLevelScalar(v, System.Guid.Empty);
    }}
}}
'@
[WinVol]::SetVol({clamped / 100.0}f)
'''
    try:
        subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ps_code], timeout=3, capture_output=True)
        return True
    except Exception as e:
        print(f"[Error] PowerShell set volume failed: {e}")
        return False

def set_windows_mute(mute_bool):
    if HAS_PYCAW:
        try:
            from comtypes import CLSCTX_ALL
            from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
            from ctypes import cast, POINTER
            devices = AudioUtilities.GetSpeakers()
            interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            volume = cast(interface, POINTER(IAudioEndpointVolume))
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
            from comtypes import CLSCTX_ALL
            from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
            from ctypes import cast, POINTER
            devices = AudioUtilities.GetSpeakers()
            interface = devices.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
            volume = cast(interface, POINTER(IAudioEndpointVolume))
            vol = int(round(volume.GetMasterVolumeLevelScalar() * 100))
            muted = bool(volume.GetMute())
            return vol, muted
        except Exception:
            pass
    return 50, False

@app.route('/status', methods=['GET'])
def status():
    return jsonify({
        "status": "online",
        "hostname": platform.node(),
        "os": OS_NAME,
        "platform": platform.platform()
    })

@app.route('/audio/status', methods=['GET'])
def audio_status():
    if 'windows' in OS_NAME:
        vol, muted = get_windows_audio()
        return jsonify({"volume": vol, "muted": muted})
    elif 'darwin' in OS_NAME:
        try:
            out = subprocess.check_output("osascript -e 'output volume of (get volume settings)'", shell=True).decode().strip()
            muted_out = subprocess.check_output("osascript -e 'output muted of (get volume settings)'", shell=True).decode().strip()
            return jsonify({"volume": int(out), "muted": muted_out == "true"})
        except Exception:
            return jsonify({"volume": 50, "muted": False})
    else:
        return jsonify({"volume": 50, "muted": False})

@app.route('/audio/volume', methods=['POST'])
def set_volume():
    data = request.get_json(silent=True) or {}
    vol = int(data.get('volume', 50))
    if 'windows' in OS_NAME:
        set_windows_volume(vol)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output volume {vol}'", shell=True)
    else:
        subprocess.run(f"amixer -D pulse sset Master {vol}%", shell=True)
    return jsonify({"volume": vol, "muted": False})

@app.route('/audio/mute', methods=['POST'])
def set_mute():
    data = request.get_json(silent=True) or {}
    muted = bool(data.get('muted', False))
    if 'windows' in OS_NAME:
        set_windows_mute(muted)
    elif 'darwin' in OS_NAME:
        subprocess.run(f"osascript -e 'set volume output muted {str(muted).lower()}'", shell=True)
    else:
        state = "mute" if muted else "unmute"
        subprocess.run(f"amixer -D pulse sset Master {state}", shell=True)
    return jsonify({"muted": muted})

@app.route('/power/shutdown', methods=['POST'])
def shutdown():
    delay = request.json.get('delay', 0) if request.is_json else 0
    if 'windows' in OS_NAME:
        subprocess.run(f"shutdown /s /t {delay}", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("sudo shutdown -h now", shell=True)
    else:
        subprocess.run("systemctl poweroff", shell=True)
    return jsonify({"result": "shutdown initiated", "delay": delay})

@app.route('/power/hibernate', methods=['POST'])
def hibernate():
    if 'windows' in OS_NAME:
        subprocess.run("shutdown /h", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("pmset sleepnow", shell=True)
    else:
        subprocess.run("systemctl hibernate", shell=True)
    return jsonify({"result": "hibernate initiated"})

@app.route('/power/sleep', methods=['POST'])
def sleep():
    if 'windows' in OS_NAME:
        subprocess.run("rundll32.exe powrprof.dll,SetSuspendState 0,1,0", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("pmset sleepnow", shell=True)
    else:
        subprocess.run("systemctl suspend", shell=True)
    return jsonify({"result": "sleep initiated"})

@app.route('/power/restart', methods=['POST'])
def restart():
    if 'windows' in OS_NAME:
        subprocess.run("shutdown /r /t 0", shell=True)
    elif 'darwin' in OS_NAME:
        subprocess.run("sudo shutdown -r now", shell=True)
    else:
        subprocess.run("systemctl reboot", shell=True)
    return jsonify({"result": "restart initiated"})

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

if __name__ == '__main__':
    print("==========================================")
    print(" DeskPulse Companion Server (Windows/Mac/Linux)")
    print(" Listening on http://0.0.0.0:5000")
    print("==========================================")
    app.run(host='0.0.0.0', port=5000)
"""
    }
}
