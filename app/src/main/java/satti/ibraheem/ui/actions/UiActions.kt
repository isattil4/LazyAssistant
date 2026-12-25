package satti.ibraheem.ui.actions

import androidx.compose.runtime.Immutable
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.LogLevel
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.util.QrConnectionPayload

@Immutable
data class DashboardActions(
    val onExecutePowerAction: (PowerAction, Int) -> Unit,
    val onReplaceWithPowerAction: (PowerAction, Int) -> Unit = onExecutePowerAction,
    val onCancelShutdown: () -> Unit,
    val onSetVolume: (Int) -> Unit,
    val onStepVolume: (Int) -> Unit,
    val onToggleMute: () -> Unit,
    val onSetBrightness: (Int) -> Unit,
    val onStepBrightness: (Int) -> Unit,
    val onSelectBrightnessMonitor: (String?) -> Unit = {},
    val onVlcTogglePlayPause: () -> Unit,
    val onVlcStop: () -> Unit,
    val onVlcNext: () -> Unit,
    val onVlcPrevious: () -> Unit,
    val onVlcSeekDelta: (Int) -> Unit,
    val onVlcResumePlayback: () -> Unit = {},
    val onVlcDismissResumePrompt: () -> Unit = {},
    val onVlcPlayNextEpisode: (String) -> Unit = {},
    val onSystemMediaAction: (SystemMediaAction) -> Unit = {},
    val onSendWakeOnLan: () -> Unit,
    val onRefreshConnection: () -> Unit,
    val onOpenConnectionDetails: () -> Unit,
    val onNavigateToVlc: () -> Unit,
    val onNavigateToProfiles: () -> Unit,
    val onOpenQrScan: () -> Unit = {},
    val onOpenGuide: () -> Unit = {},
    val onReorderControls: (Int, Int) -> Unit = { _, _ -> },
    val onMoveControl: (DashboardControlElement, Int) -> Unit = { _, _ -> },
    val onResetControlOrder: () -> Unit = {},
    val onTryDemo: () -> Unit = {},
    val onExitDemo: () -> Unit = {},
    val onToggleDemoRole: () -> Unit = {},
    val onToggleDemoGuestPolicy: () -> Unit = {},
    val onToggleDemoPcOnline: () -> Unit = {},
    val onCycleDemoVlc: () -> Unit = {},
    val onToggleDemoBrightnessSupported: () -> Unit = {},
    val onTriggerDemoTimer: () -> Unit = {},
    val onResetDemoSession: () -> Unit = {},
    val onFindMovedPc: () -> Unit = {},
    val onDismissUpdateBanner: () -> Unit = {}
)

@Immutable
data class VlcActions(
    val onTogglePlayPause: () -> Unit,
    val onStop: () -> Unit,
    val onNext: () -> Unit,
    val onPrevious: () -> Unit,
    val onSeekDelta: (Int) -> Unit,
    val onSeekPosition: (Float) -> Unit,
    val onTimelineScrubHaptic: (Boolean) -> Unit = {},
    val onSetVlcVolume: (Int) -> Unit,
    val onVlcVolumeSliderTick: () -> Unit = {},
    val onToggleFullscreen: () -> Unit,
    val onToggleShuffle: () -> Unit = {},
    val onCycleRepeatMode: () -> Unit = {},
    val onSetPlaybackRate: (Float) -> Unit = {},
    val onOpenConnectionDetails: () -> Unit = {},
    val onFetchPlaylist: () -> Unit,
    val onPlayPlaylistItem: (String) -> Unit,
    val onRemovePlaylistItem: (String) -> Unit = {},
    val onClearPlaylist: () -> Unit = {},
    val onSetAudioTrack: (Int) -> Unit,
    val onSetSubtitleTrack: (Int) -> Unit,
    val onSetSubtitleScale: (Int) -> Unit = {},
    val onStepSubtitleScale: (Int) -> Unit = {},
    val onResetSubtitleScale: () -> Unit = {},
    val onSetAspectRatio: (String) -> Unit = {},
    val onCycleAspectRatio: () -> Unit = {},
    val onCycleCrop: () -> Unit = {},
    val onResetCrop: () -> Unit = {},
    val onLaunchVlc: () -> Unit = {},
    val onBrowseMedia: (String?) -> Unit = {},
    val onRemoveRecentMedia: (String, String) -> Unit = { _, _ -> },
    val onClearRecentMedia: () -> Unit = {},
    val onOpenMediaPath: (String, Boolean) -> Unit = { _, _ -> },
    val onQueueFolder: (String, String) -> Unit = { _, _ -> },
    val onClearResume: (String, String, String) -> Unit = { _, _, _ -> },
    val onLoadSubtitlePath: (String) -> Unit = {},
    val onOpenStreamUrl: (String, Boolean) -> Unit = { _, _ -> },
    val onResumePlayback: () -> Unit = {},
    val onDismissResumePrompt: () -> Unit = {},
    val onPlayNextEpisode: (String) -> Unit = {},
    val onRefreshConnection: () -> Unit,
    val onSetSeekSeconds: ((Int) -> Unit)? = null,
    val onArmEndAction: (PowerAction, VlcEndActionMode) -> Unit = { _, _ -> },
    val onReplaceWithVlcEndAction: (PowerAction, VlcEndActionMode) -> Unit = onArmEndAction,
    val onCancelEndAction: () -> Unit = {},
    val onCycleDemoVlc: () -> Unit = {},
    val onExitDemo: () -> Unit = {},
    val onFindMovedPc: () -> Unit = {}
)

@Immutable
data class ProfileActions(
    val onSelectProfile: (PcProfile) -> Unit,
    val onSaveProfile: (PcProfile) -> Unit,
    val onDeleteProfile: (PcProfile) -> Unit,
    val onSetDefaultProfile: (PcProfile) -> Unit,
    val onImportProfiles: (List<PcProfile>, Boolean) -> Unit = { _, _ -> },
    val onScanQr: (QrConnectionPayload) -> Unit = {},
    val onTryDemo: () -> Unit = {},
    val onExitDemo: () -> Unit = {}
)

@Immutable
data class SettingsActions(
    val onSetThemeMode: (AppThemeMode) -> Unit,
    val onSetAmoledDark: (Boolean) -> Unit,
    val onSetDynamicColor: (Boolean) -> Unit = {},
    val onSetPortraitLocked: (Boolean) -> Unit = {},
    val onSetHapticEnabled: (Boolean) -> Unit,
    val onSetHapticIntensity: (HapticIntensity) -> Unit,
    val onSetHapticOnButtons: (Boolean) -> Unit,
    val onSetHapticOnSliders: (Boolean) -> Unit,
    val onSetHapticOnPowerActions: (Boolean) -> Unit,
    val onTestHaptic: (HapticIntensity) -> Unit,
    val onSetAutoHeartbeat: (Boolean) -> Unit,
    val onSetHeartbeatInterval: (Int) -> Unit,
    val onSetVlcSeekSeconds: (Int) -> Unit,
    val onSetVolumeKeysControlRemote: (Boolean) -> Unit = {},
    val onSetQuickTilesRequireUnlock: (Boolean) -> Unit = {},
    val onSetQuickTilesShutdownDelay: (Int) -> Unit = {},
    val onSetQuickTilesRestartDelay: (Int) -> Unit = {},
    val onToggleSimulator: () -> Unit,
    val onPairWithPin: (String) -> Unit = {},
    val onRevokeClient: (String) -> Unit = {},
    val onUpdateDeviceName: (String) -> Unit = {},
    val onRefreshClients: () -> Unit = {},
    val onScanQr: (QrConnectionPayload) -> Unit = {},
    val onToggleDebugMode: (Boolean) -> Unit = {},
    val onSetLogLevel: (LogLevel) -> Unit = {},
    val onClearLogs: () -> Unit = {},
    val onCheckCompanionUpdate: () -> Unit = {},
    val onCheckAppUpdate: () -> Unit = {}
)
