package satti.ibraheem.ui.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import satti.ibraheem.ui.components.LazyAssNavTab
import satti.ibraheem.viewmodel.LazyAssViewModel

@Immutable
internal data class LazyAssUiActionBundle(
    val dashboard: DashboardActions,
    val vlc: VlcActions,
    val profiles: ProfileActions,
    val settings: SettingsActions
)

@Composable
internal fun rememberLazyAssUiActionBundle(
    viewModel: LazyAssViewModel,
    onOpenConnectionDialog: () -> Unit,
    onOpenDashboardQrScan: () -> Unit
): LazyAssUiActionBundle {
    return remember(viewModel) {
        val dashboard = DashboardActions(
            onExecutePowerAction = { action, delayMins ->
                viewModel.executePowerAction(action, delayMins)
            },
            onReplaceWithPowerAction = { action, delayMins ->
                viewModel.replaceWithPowerAction(action, delayMins)
            },
            onCancelShutdown = { viewModel.cancelScheduledShutdown() },
            onSetVolume = { viewModel.setSystemVolume(it) },
            onStepVolume = { viewModel.stepSystemVolume(it) },
            onToggleMute = { viewModel.toggleSystemMute() },
            onSetBrightness = { viewModel.setDisplayBrightness(it) },
            onStepBrightness = { viewModel.stepDisplayBrightness(it) },
            onSelectBrightnessMonitor = { viewModel.selectBrightnessMonitor(it) },
            onVlcTogglePlayPause = { viewModel.vlcTogglePlayPause() },
            onVlcStop = { viewModel.vlcStop() },
            onVlcNext = { viewModel.vlcNext() },
            onVlcPrevious = { viewModel.vlcPrevious() },
            onVlcSeekDelta = { viewModel.vlcSeekDelta(it) },
            onVlcResumePlayback = { viewModel.resumeVlcPlayback() },
            onVlcDismissResumePrompt = { viewModel.dismissVlcResumePrompt() },
            onVlcPlayNextEpisode = { viewModel.playNextVlcEpisode(it) },
            onSystemMediaAction = { viewModel.executeSystemMediaAction(it) },
            onSendWakeOnLan = { viewModel.sendWakeOnLan() },
            onRefreshConnection = { viewModel.refreshConnectionStatus(isManual = true) },
            onOpenConnectionDetails = onOpenConnectionDialog,
            onNavigateToVlc = { viewModel.setCurrentTabName(LazyAssNavTab.VLC.name) },
            onNavigateToProfiles = { viewModel.setCurrentTabName(LazyAssNavTab.PROFILES.name) },
            onOpenQrScan = onOpenDashboardQrScan,
            onOpenGuide = { viewModel.setCurrentTabName(LazyAssNavTab.GUIDE.name) },
            onReorderControls = { from, to -> viewModel.reorderControls(from, to) },
            onMoveControl = { element, direction -> viewModel.moveControl(element, direction) },
            onResetControlOrder = { viewModel.resetControlOrder() },
            onTryDemo = { viewModel.setDemoModeEnabled(true) },
            onExitDemo = { viewModel.setDemoModeEnabled(false) },
            onToggleDemoRole = { viewModel.toggleDemoRole() },
            onToggleDemoGuestPolicy = { viewModel.toggleDemoGuestPolicy() },
            onToggleDemoPcOnline = { viewModel.toggleDemoPcOnline() },
            onCycleDemoVlc = { viewModel.cycleDemoVlcShowcase() },
            onToggleDemoBrightnessSupported = { viewModel.toggleDemoBrightnessSupported() },
            onTriggerDemoTimer = { viewModel.triggerDemoScheduledTimer() },
            onResetDemoSession = { viewModel.resetDemoSession() },
            onFindMovedPc = { viewModel.findMovedPc() },
            onDismissUpdateBanner = { viewModel.dismissUpdateBanner() }
        )

        val vlc = VlcActions(
            onTogglePlayPause = { viewModel.vlcTogglePlayPause() },
            onStop = { viewModel.vlcStop() },
            onNext = { viewModel.vlcNext() },
            onPrevious = { viewModel.vlcPrevious() },
            onSeekDelta = { viewModel.vlcSeekDelta(it) },
            onSeekPosition = { viewModel.vlcSeekPosition(it) },
            onTimelineScrubHaptic = { isEndpoint -> viewModel.triggerTimelineScrubHaptic(isEndpoint) },
            onSetVlcVolume = { viewModel.vlcSetVolume(it) },
            onVlcVolumeSliderTick = { viewModel.triggerSliderTickHaptic() },
            onToggleFullscreen = { viewModel.vlcToggleFullscreen() },
            onToggleShuffle = { viewModel.vlcToggleShuffle() },
            onCycleRepeatMode = { viewModel.vlcCycleRepeatMode() },
            onSetPlaybackRate = { viewModel.vlcSetPlaybackRate(it) },
            onOpenConnectionDetails = onOpenConnectionDialog,
            onFetchPlaylist = { viewModel.fetchVlcPlaylist() },
            onPlayPlaylistItem = { viewModel.playVlcPlaylistItem(it) },
            onRemovePlaylistItem = { viewModel.removeVlcPlaylistItem(it) },
            onClearPlaylist = { viewModel.clearVlcPlaylist() },
            onSetAudioTrack = { viewModel.setVlcAudioTrack(it) },
            onSetSubtitleTrack = { viewModel.setVlcSubtitleTrack(it) },
            onSetSubtitleScale = { viewModel.setVlcSubtitleScale(it) },
            onStepSubtitleScale = { viewModel.stepVlcSubtitleScale(it) },
            onResetSubtitleScale = { viewModel.resetVlcSubtitleScale() },
            onSetAspectRatio = { viewModel.setVlcAspectRatio(it) },
            onCycleAspectRatio = { viewModel.cycleVlcAspectRatio() },
            onCycleCrop = { viewModel.cycleVlcCrop() },
            onResetCrop = { viewModel.resetVlcCrop() },
            onLaunchVlc = { viewModel.launchVlcOnPc() },
            onBrowseMedia = { viewModel.browseVlcMedia(it) },
            onRemoveRecentMedia = { target, mediaType ->
                viewModel.removeVlcRecentMedia(target, mediaType)
            },
            onClearRecentMedia = { viewModel.clearVlcRecentMedia() },
            onOpenMediaPath = { path, enqueue -> viewModel.openVlcMediaPath(path, enqueue) },
            onQueueFolder = { folderPath, mediaKind -> viewModel.queueVlcFolder(folderPath, mediaKind) },
            onClearResume = { target, filename, title ->
                viewModel.clearVlcResumeMarker(target, filename, title)
            },
            onLoadSubtitlePath = { path -> viewModel.loadVlcSubtitlePath(path) },
            onOpenStreamUrl = { url, enqueue -> viewModel.openVlcStreamUrl(url, enqueue) },
            onResumePlayback = { viewModel.resumeVlcPlayback() },
            onDismissResumePrompt = { viewModel.dismissVlcResumePrompt() },
            onPlayNextEpisode = { path -> viewModel.playNextVlcEpisode(path) },
            onRefreshConnection = { viewModel.refreshConnectionStatus(isManual = true) },
            onSetSeekSeconds = { viewModel.setVlcSeekSeconds(it) },
            onArmEndAction = { action, mode -> viewModel.armVlcEndAction(action, mode) },
            onReplaceWithVlcEndAction = { action, mode ->
                viewModel.replaceWithVlcEndAction(action, mode)
            },
            onCancelEndAction = { viewModel.cancelVlcEndAction() },
            onCycleDemoVlc = { viewModel.cycleDemoVlcShowcase() },
            onExitDemo = { viewModel.setDemoModeEnabled(false) },
            onFindMovedPc = { viewModel.findMovedPc() }
        )

        val profiles = ProfileActions(
            onSelectProfile = { viewModel.selectProfile(it) },
            onSaveProfile = { viewModel.saveProfile(it) },
            onDeleteProfile = { viewModel.deleteProfile(it) },
            onSetDefaultProfile = { viewModel.setDefaultProfile(it) },
            onImportProfiles = { imported, replace ->
                viewModel.importProfiles(imported, replace)
            },
            onScanQr = { viewModel.connectFromQrPayload(it) },
            onTryDemo = {
                viewModel.setDemoModeEnabled(true)
                viewModel.setCurrentTabName(LazyAssNavTab.DASHBOARD.name)
            },
            onExitDemo = { viewModel.setDemoModeEnabled(false) }
        )

        val settings = SettingsActions(
            onSetThemeMode = { viewModel.setThemeMode(it) },
            onSetAmoledDark = { viewModel.setAmoledDark(it) },
            onSetDynamicColor = { viewModel.setDynamicColor(it) },
            onSetPortraitLocked = { viewModel.setPortraitLocked(it) },
            onSetHapticEnabled = { viewModel.setHapticEnabled(it) },
            onSetHapticIntensity = { viewModel.setHapticIntensity(it) },
            onSetHapticOnButtons = { viewModel.setHapticOnButtons(it) },
            onSetHapticOnSliders = { viewModel.setHapticOnSliders(it) },
            onSetHapticOnPowerActions = { viewModel.setHapticOnPowerActions(it) },
            onTestHaptic = { viewModel.testHapticFeedback(it) },
            onSetAutoHeartbeat = { viewModel.setAutoHeartbeatEnabled(it) },
            onSetHeartbeatInterval = { viewModel.setHeartbeatInterval(it) },
            onSetVlcSeekSeconds = { viewModel.setVlcSeekSeconds(it) },
            onSetVolumeKeysControlRemote = { viewModel.setVolumeKeysControlRemote(it) },
            onSetQuickTilesRequireUnlock = { viewModel.setQuickTilesRequireUnlock(it) },
            onSetQuickTilesShutdownDelay = {
                viewModel.setQuickTilesShutdownDelaySeconds(it)
            },
            onSetQuickTilesRestartDelay = {
                viewModel.setQuickTilesRestartDelaySeconds(it)
            },
            onToggleSimulator = { viewModel.toggleSimulatedMode() },
            onPairWithPin = { viewModel.pairDevice(it) },
            onRevokeClient = { viewModel.revokeClient(it) },
            onUpdateDeviceName = { viewModel.updateDeviceName(it) },
            onRefreshClients = { viewModel.refreshConnectedClients() },
            onScanQr = { viewModel.connectFromQrPayload(it) },
            onToggleDebugMode = { viewModel.setDebugMode(it) },
            onSetLogLevel = { viewModel.setLogLevel(it) },
            onClearLogs = { viewModel.clearLogs() },
            onCheckCompanionUpdate = { viewModel.checkForCompanionUpdate() },
            onCheckAppUpdate = { viewModel.checkForAppUpdate() }
        )

        LazyAssUiActionBundle(
            dashboard = dashboard,
            vlc = vlc,
            profiles = profiles,
            settings = settings
        )
    }
}
