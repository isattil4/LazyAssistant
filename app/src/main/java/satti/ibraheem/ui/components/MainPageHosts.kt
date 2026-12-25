package satti.ibraheem.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.actions.ProfileActions
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.screens.ProfilesScreen
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.LazyAssViewModel
import satti.ibraheem.viewmodel.OverallConnectionStatus

@Immutable
private data class TopBarUiSlice(
    val effectiveProfileName: String?,
    val profiles: List<PcProfile>,
    val overallStatus: OverallConnectionStatus,
    val primaryLatencyMs: Long?,
    val hasAvailableUpdateBadge: Boolean
)

private fun LazyAssUiState.toTopBarSlice(): TopBarUiSlice = TopBarUiSlice(
    effectiveProfileName = effectiveProfile?.name,
    profiles = profiles,
    overallStatus = overallStatus,
    primaryLatencyMs = primaryLatencyMs,
    hasAvailableUpdateBadge = hasAvailableUpdateBadge
)

internal fun LazyAssUiState.toProfilesScreenSlice(): LazyAssUiState = LazyAssUiState(
    profiles = profiles,
    selectedProfile = selectedProfile,
    deviceRole = deviceRole,
    isSimulatedMode = isSimulatedMode
)

@Immutable
internal data class PowerOverlayUiSlice(
    val effectiveProfileName: String?,
    val deviceRole: String,
    val endAction: VlcEndActionState,
    val scheduledShutdownSecondsRemaining: Int?,
    val scheduledPowerAction: PowerAction
)

internal fun LazyAssUiState.toPowerOverlaySlice(): PowerOverlayUiSlice = PowerOverlayUiSlice(
    effectiveProfileName = effectiveProfile?.name,
    deviceRole = deviceRole,
    endAction = vlcStatus.endAction,
    scheduledShutdownSecondsRemaining = scheduledShutdownSecondsRemaining,
    scheduledPowerAction = scheduledPowerAction
)

private fun LazyAssUiState.toDashboardScreenSlice(): LazyAssUiState = LazyAssUiState(
    profiles = profiles,
    selectedProfile = selectedProfile,
    isCompanionOnline = isCompanionOnline,
    companionLatencyMs = companionLatencyMs,
    companionUpdateAvailable = companionUpdateAvailable,
    appUpdateAvailable = appUpdateAvailable,
    dismissedAppUpdateCode = dismissedAppUpdateCode,
    dismissedCompanionUpdateVersion = dismissedCompanionUpdateVersion,
    isVlcOnline = isVlcOnline,
    vlcLatencyMs = vlcLatencyMs,
    isCheckingConnection = isCheckingConnection,
    isManualRefreshing = isManualRefreshing,
    isSearchingMovedPc = isSearchingMovedPc,
    modeMismatchWarning = modeMismatchWarning,
    systemAudio = systemAudio,
    displayBrightness = displayBrightness,
    displayBrightnessState = displayBrightnessState,
    vlcStatus = vlcStatus,
    isSimulatedMode = isSimulatedMode,
    scheduledShutdownSecondsRemaining = scheduledShutdownSecondsRemaining,
    scheduledPowerAction = scheduledPowerAction,
    vlcSeekSeconds = vlcSeekSeconds,
    controlOrder = controlOrder,
    deviceRole = deviceRole,
    guestVlcOnly = guestVlcOnly
)

private fun LazyAssUiState.toVlcScreenSlice(): LazyAssUiState = LazyAssUiState(
    selectedProfile = selectedProfile,
    isCompanionOnline = isCompanionOnline,
    isVlcOnline = isVlcOnline,
    vlcLatencyMs = vlcLatencyMs,
    isCheckingConnection = isCheckingConnection,
    isManualRefreshing = isManualRefreshing,
    isSearchingMovedPc = isSearchingMovedPc,
    reconnectionState = reconnectionState,
    vlcStatus = vlcStatus,
    vlcPlaylist = vlcPlaylist,
    isLoadingPlaylist = isLoadingPlaylist,
    vlcMediaBrowse = vlcMediaBrowse,
    isBrowsingVlcMedia = isBrowsingVlcMedia,
    isLaunchingVlc = isLaunchingVlc,
    isSimulatedMode = isSimulatedMode,
    scheduledShutdownSecondsRemaining = scheduledShutdownSecondsRemaining,
    scheduledPowerAction = scheduledPowerAction,
    vlcSeekSeconds = vlcSeekSeconds,
    deviceId = deviceId,
    deviceName = deviceName,
    deviceRole = deviceRole
)

internal fun LazyAssUiState.toConnectionDialogSlice(): LazyAssUiState = LazyAssUiState(
    selectedProfile = selectedProfile,
    isCompanionOnline = isCompanionOnline,
    companionLatencyMs = companionLatencyMs,
    companionServerVersion = companionServerVersion,
    companionUpdateAvailable = companionUpdateAvailable,
    isVlcOnline = isVlcOnline,
    vlcLatencyMs = vlcLatencyMs,
    isCheckingConnection = isCheckingConnection,
    isSearchingMovedPc = isSearchingMovedPc,
    lastCheckedTimestamp = lastCheckedTimestamp,
    modeMismatchWarning = modeMismatchWarning,
    isSimulatedMode = isSimulatedMode,
    autoHeartbeatEnabled = autoHeartbeatEnabled,
    heartbeatIntervalSeconds = heartbeatIntervalSeconds
)

internal fun LazyAssUiState.toSettingsDialogSlice(): LazyAssUiState = LazyAssUiState(
    selectedProfile = selectedProfile,
    isCompanionOnline = isCompanionOnline,
    companionServerVersion = companionServerVersion,
    companionApiVersion = companionApiVersion,
    companionUpdateAvailable = companionUpdateAvailable,
    isCheckingCompanionUpdate = isCheckingCompanionUpdate,
    lastCompanionUpdateCheckStatus = lastCompanionUpdateCheckStatus,
    appUpdateAvailable = appUpdateAvailable,
    isCheckingAppUpdate = isCheckingAppUpdate,
    lastAppUpdateCheckStatus = lastAppUpdateCheckStatus,
    lastAppUpdateCheckMs = lastAppUpdateCheckMs,
    isVlcOnline = isVlcOnline,
    isSimulatedMode = isSimulatedMode,
    hapticEnabled = hapticEnabled,
    hapticIntensity = hapticIntensity,
    hapticOnButtons = hapticOnButtons,
    hapticOnSliders = hapticOnSliders,
    hapticOnPowerActions = hapticOnPowerActions,
    autoHeartbeatEnabled = autoHeartbeatEnabled,
    heartbeatIntervalSeconds = heartbeatIntervalSeconds,
    vlcSeekSeconds = vlcSeekSeconds,
    themeMode = themeMode,
    isAmoledDark = isAmoledDark,
    isDynamicColor = isDynamicColor,
    isPortraitLocked = isPortraitLocked,
    quickTilesRequireUnlock = quickTilesRequireUnlock,
    quickTilesShutdownDelaySeconds = quickTilesShutdownDelaySeconds,
    quickTilesRestartDelaySeconds = quickTilesRestartDelaySeconds,
    deviceId = deviceId,
    deviceName = deviceName,
    deviceRole = deviceRole,
    connectedClients = connectedClients,
    stateVersion = stateVersion,
    isSseConnected = isSseConnected,
    volumeKeysControlRemote = volumeKeysControlRemote,
    isDebugMode = isDebugMode,
    logLevel = logLevel
)

@Composable
internal fun TopBarHost(
    viewModel: LazyAssViewModel,
    onOpenConnectionStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfiles: () -> Unit
) {
    val slice by remember(viewModel) {
        viewModel.uiState
            .map { it.toTopBarSlice() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toTopBarSlice())

    LazyAssTopBarContent(
        effectiveProfileName = slice.effectiveProfileName,
        profiles = slice.profiles,
        overallStatus = slice.overallStatus,
        primaryLatencyMs = slice.primaryLatencyMs,
        hasAvailableUpdateBadge = slice.hasAvailableUpdateBadge,
        onSelectProfile = { viewModel.selectProfile(it) },
        onOpenConnectionStatus = onOpenConnectionStatus,
        onOpenSettings = onOpenSettings,
        onOpenProfiles = onOpenProfiles
    )
}

@Composable
internal fun DashboardPageHost(
    viewModel: LazyAssViewModel,
    actions: DashboardActions,
    modifier: Modifier,
    onEditLayoutModeChange: (Boolean) -> Unit,
    onRequestPowerAction: (PowerAction) -> Unit
) {
    val state by remember(viewModel) {
        viewModel.uiState
            .map { it.toDashboardScreenSlice() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toDashboardScreenSlice())

    DashboardScreen(
        state = state,
        actions = actions,
        modifier = modifier,
        onEditLayoutModeChange = onEditLayoutModeChange,
        onRequestPowerAction = onRequestPowerAction
    )
}

@Composable
internal fun VlcPageHost(
    viewModel: LazyAssViewModel,
    actions: VlcActions,
    modifier: Modifier,
    onRequestEndActionConflict: (PowerAction, VlcEndActionMode) -> Unit
) {
    val state by remember(viewModel) {
        viewModel.uiState
            .map { it.toVlcScreenSlice() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toVlcScreenSlice())

    VlcScreen(
        state = state,
        actions = actions,
        modifier = modifier,
        onRequestEndActionConflict = onRequestEndActionConflict
    )
}

@Composable
internal fun ProfilesPageHost(
    viewModel: LazyAssViewModel,
    actions: ProfileActions,
    modifier: Modifier,
    onOpenAddProfile: () -> Unit,
    onOpenEditProfile: (Long) -> Unit,
    onOpenBackupRestore: () -> Unit,
    onOpenQrScan: () -> Unit,
    onOpenQrShare: (Long) -> Unit
) {
    val state by remember(viewModel) {
        viewModel.uiState
            .map { it.toProfilesScreenSlice() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toProfilesScreenSlice())

    ProfilesScreen(
        state = state,
        actions = actions,
        modifier = modifier,
        onOpenAddProfile = onOpenAddProfile,
        onOpenEditProfile = { profile -> onOpenEditProfile(profile.id) },
        onOpenBackupRestore = onOpenBackupRestore,
        onOpenQrScan = onOpenQrScan,
        onOpenQrShare = { profile -> onOpenQrShare(profile.id) }
    )
}
