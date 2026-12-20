package satti.ibraheem.viewmodel

import androidx.compose.runtime.Immutable
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.SystemAudioStatus
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.AppUpdateInfo
import satti.ibraheem.network.CompanionUpdateInfo
import satti.ibraheem.util.HapticIntensity

@Immutable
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

@Immutable
data class LazyAssUiState(
    val profiles: List<PcProfile> = emptyList(),
    val selectedProfile: PcProfile? = null,
    val isCompanionOnline: Boolean = false,
    val companionLatencyMs: Long? = null,
    val companionServerVersion: String? = null,
    val companionApiVersion: Int? = null,
    val companionUpdateAvailable: CompanionUpdateInfo? = null,
    val isCheckingCompanionUpdate: Boolean = false,
    val lastCompanionUpdateCheckStatus: String? = null,
    val appUpdateAvailable: AppUpdateInfo? = null,
    val isCheckingAppUpdate: Boolean = false,
    val lastAppUpdateCheckStatus: String? = null,
    val lastAppUpdateCheckMs: Long = 0L,
    val dismissedAppUpdateCode: Int = 0,
    val dismissedCompanionUpdateVersion: String = "",
    val isVlcOnline: Boolean = false,
    val vlcLatencyMs: Long? = null,
    val isCheckingConnection: Boolean = false,
    val isManualRefreshing: Boolean = false,
    val isSearchingMovedPc: Boolean = false,
    val lastCheckedTimestamp: Long? = null,
    val connectionError: String? = null,
    val modeMismatchWarning: String? = null,
    val systemAudio: SystemAudioStatus = SystemAudioStatus(volume = 55, isMuted = false),
    val displayBrightness: Int = 80,
    val displayBrightnessState: DisplayBrightnessState = DisplayBrightnessState(),
    val reconnectionState: ReconnectionState = ReconnectionState(),
    val vlcStatus: VlcStatus = VlcStatus(),
    val vlcPlaylist: List<VlcPlaylistItem> = emptyList(),
    val isLoadingPlaylist: Boolean = false,
    val vlcMediaBrowse: VlcMediaBrowseResult = VlcMediaBrowseResult(),
    val isBrowsingVlcMedia: Boolean = false,
    val isLaunchingVlc: Boolean = false,
    val selectedAudioTrackId: Int? = null,
    val selectedSubtitleTrackId: Int? = null,
    val isSimulatedMode: Boolean = false, // Defaults to false once configurations exist, unless user explicitly enabled
    val demoModeUserExplicitlyEnabled: Boolean = false,
    val scheduledShutdownSecondsRemaining: Int? = null,
    val scheduledPowerAction: PowerAction = PowerAction.SHUTDOWN,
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
    // Theme Mode, AMOLED Pure Black & Material You Dynamic Color
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val isAmoledDark: Boolean = false,
    val isDynamicColor: Boolean = false,
    // Screen Orientation
    val isPortraitLocked: Boolean = false,
    // Quick Settings Tiles Preferences
    val quickTilesRequireUnlock: Boolean = true,
    val quickTilesShutdownDelaySeconds: Int = 0,
    val quickTilesRestartDelaySeconds: Int = 0,
    // Reorderable standard dashboard controls (Power Control is static and excluded)
    val controlOrder: List<DashboardControlElement> = DashboardControlElement.DEFAULT_REORDERABLE_CONTROLS,
    // Multi-Device & Pairing State
    val deviceId: String = "",
    val deviceName: String = "",
    val deviceRole: String = "admin", // "admin" or "guest"
    val guestVlcOnly: Boolean = false,
    val connectedClients: List<ConnectedClient> = emptyList(),
    val stateVersion: Long = 0L,
    val isSseConnected: Boolean = false,
    // Controls & Hardware Key Preferences
    val volumeKeysControlRemote: Boolean = false,
    // Debug Mode & Logging
    val isDebugMode: Boolean = false,
    val logLevel: satti.ibraheem.model.LogLevel = satti.ibraheem.model.LogLevel.DEBUG,
    // Active Navigation Tab
    val currentTabName: String = "DASHBOARD"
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

    val effectiveProfile: PcProfile?
        get() = selectedProfile ?: if (isSimulatedMode) DemoSimulationDefaults.demoProfile else null

    val activeCompanionUpdate: CompanionUpdateInfo?
        get() = if (isCompanionOnline) companionUpdateAvailable else null

    val hasAvailableUpdateBadge: Boolean
        get() = appUpdateAvailable != null || activeCompanionUpdate != null

    val isAppUpdateBannerVisible: Boolean
        get() = appUpdateAvailable != null && appUpdateAvailable.versionCode > dismissedAppUpdateCode

    val isCompanionUpdateBannerVisible: Boolean
        get() {
            val active = activeCompanionUpdate ?: return false
            return !active.version.equals(dismissedCompanionUpdateVersion, ignoreCase = true)
        }

    val showDashboardUpdateBanner: Boolean
        get() = isAppUpdateBannerVisible || isCompanionUpdateBannerVisible

    val isGuestSystemControlsLocked: Boolean
        get() = !deviceRole.equals("admin", ignoreCase = true) && guestVlcOnly
}
