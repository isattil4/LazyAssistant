package satti.ibraheem.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.actions.LazyAssUiActionBundle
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

private fun LazyAssUiState.toProfilesScreenSlice(): LazyAssUiState = LazyAssUiState(
    profiles = profiles,
    selectedProfile = selectedProfile,
    deviceRole = deviceRole,
    isSimulatedMode = isSimulatedMode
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

private fun LazyAssUiState.toConnectionDialogSlice(): LazyAssUiState = LazyAssUiState(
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

private fun LazyAssUiState.toSettingsDialogSlice(): LazyAssUiState = LazyAssUiState(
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

private fun LazyAssUiState.sameProfilesSlice(other: LazyAssUiState): Boolean =
    profiles == other.profiles &&
        selectedProfile == other.selectedProfile &&
        deviceRole == other.deviceRole &&
        isSimulatedMode == other.isSimulatedMode

private fun LazyAssUiState.sameDashboardSlice(other: LazyAssUiState): Boolean =
    profiles == other.profiles &&
        selectedProfile == other.selectedProfile &&
        isCompanionOnline == other.isCompanionOnline &&
        companionLatencyMs == other.companionLatencyMs &&
        companionUpdateAvailable == other.companionUpdateAvailable &&
        appUpdateAvailable == other.appUpdateAvailable &&
        dismissedAppUpdateCode == other.dismissedAppUpdateCode &&
        dismissedCompanionUpdateVersion == other.dismissedCompanionUpdateVersion &&
        isVlcOnline == other.isVlcOnline &&
        vlcLatencyMs == other.vlcLatencyMs &&
        isCheckingConnection == other.isCheckingConnection &&
        isManualRefreshing == other.isManualRefreshing &&
        isSearchingMovedPc == other.isSearchingMovedPc &&
        modeMismatchWarning == other.modeMismatchWarning &&
        systemAudio == other.systemAudio &&
        displayBrightness == other.displayBrightness &&
        displayBrightnessState == other.displayBrightnessState &&
        vlcStatus == other.vlcStatus &&
        isSimulatedMode == other.isSimulatedMode &&
        scheduledShutdownSecondsRemaining == other.scheduledShutdownSecondsRemaining &&
        scheduledPowerAction == other.scheduledPowerAction &&
        vlcSeekSeconds == other.vlcSeekSeconds &&
        controlOrder == other.controlOrder &&
        deviceRole == other.deviceRole &&
        guestVlcOnly == other.guestVlcOnly

private fun LazyAssUiState.sameVlcSlice(other: LazyAssUiState): Boolean =
    selectedProfile == other.selectedProfile &&
        isCompanionOnline == other.isCompanionOnline &&
        isVlcOnline == other.isVlcOnline &&
        vlcLatencyMs == other.vlcLatencyMs &&
        isCheckingConnection == other.isCheckingConnection &&
        isManualRefreshing == other.isManualRefreshing &&
        isSearchingMovedPc == other.isSearchingMovedPc &&
        reconnectionState == other.reconnectionState &&
        vlcStatus == other.vlcStatus &&
        vlcPlaylist == other.vlcPlaylist &&
        isLoadingPlaylist == other.isLoadingPlaylist &&
        vlcMediaBrowse == other.vlcMediaBrowse &&
        isBrowsingVlcMedia == other.isBrowsingVlcMedia &&
        isLaunchingVlc == other.isLaunchingVlc &&
        isSimulatedMode == other.isSimulatedMode &&
        scheduledShutdownSecondsRemaining == other.scheduledShutdownSecondsRemaining &&
        scheduledPowerAction == other.scheduledPowerAction &&
        vlcSeekSeconds == other.vlcSeekSeconds &&
        deviceId == other.deviceId &&
        deviceName == other.deviceName &&
        deviceRole == other.deviceRole

private fun LazyAssUiState.sameConnectionDialogSlice(other: LazyAssUiState): Boolean =
    selectedProfile == other.selectedProfile &&
        isCompanionOnline == other.isCompanionOnline &&
        companionLatencyMs == other.companionLatencyMs &&
        companionServerVersion == other.companionServerVersion &&
        companionUpdateAvailable == other.companionUpdateAvailable &&
        isVlcOnline == other.isVlcOnline &&
        vlcLatencyMs == other.vlcLatencyMs &&
        isCheckingConnection == other.isCheckingConnection &&
        isSearchingMovedPc == other.isSearchingMovedPc &&
        lastCheckedTimestamp == other.lastCheckedTimestamp &&
        modeMismatchWarning == other.modeMismatchWarning &&
        isSimulatedMode == other.isSimulatedMode &&
        autoHeartbeatEnabled == other.autoHeartbeatEnabled &&
        heartbeatIntervalSeconds == other.heartbeatIntervalSeconds

private fun LazyAssUiState.sameSettingsDialogSlice(other: LazyAssUiState): Boolean =
    selectedProfile == other.selectedProfile &&
        isCompanionOnline == other.isCompanionOnline &&
        companionServerVersion == other.companionServerVersion &&
        companionApiVersion == other.companionApiVersion &&
        companionUpdateAvailable == other.companionUpdateAvailable &&
        isCheckingCompanionUpdate == other.isCheckingCompanionUpdate &&
        lastCompanionUpdateCheckStatus == other.lastCompanionUpdateCheckStatus &&
        appUpdateAvailable == other.appUpdateAvailable &&
        isCheckingAppUpdate == other.isCheckingAppUpdate &&
        lastAppUpdateCheckStatus == other.lastAppUpdateCheckStatus &&
        lastAppUpdateCheckMs == other.lastAppUpdateCheckMs &&
        isVlcOnline == other.isVlcOnline &&
        isSimulatedMode == other.isSimulatedMode &&
        hapticEnabled == other.hapticEnabled &&
        hapticIntensity == other.hapticIntensity &&
        hapticOnButtons == other.hapticOnButtons &&
        hapticOnSliders == other.hapticOnSliders &&
        hapticOnPowerActions == other.hapticOnPowerActions &&
        autoHeartbeatEnabled == other.autoHeartbeatEnabled &&
        heartbeatIntervalSeconds == other.heartbeatIntervalSeconds &&
        vlcSeekSeconds == other.vlcSeekSeconds &&
        themeMode == other.themeMode &&
        isAmoledDark == other.isAmoledDark &&
        isDynamicColor == other.isDynamicColor &&
        isPortraitLocked == other.isPortraitLocked &&
        quickTilesRequireUnlock == other.quickTilesRequireUnlock &&
        quickTilesShutdownDelaySeconds == other.quickTilesShutdownDelaySeconds &&
        quickTilesRestartDelaySeconds == other.quickTilesRestartDelaySeconds &&
        deviceId == other.deviceId &&
        deviceName == other.deviceName &&
        deviceRole == other.deviceRole &&
        connectedClients == other.connectedClients &&
        stateVersion == other.stateVersion &&
        isSseConnected == other.isSseConnected &&
        volumeKeysControlRemote == other.volumeKeysControlRemote &&
        isDebugMode == other.isDebugMode &&
        logLevel == other.logLevel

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
    onEditLayoutModeChange: (Boolean) -> Unit
) {
    val state by remember(viewModel) {
        viewModel.uiState
            .distinctUntilChanged { old, new -> old.sameDashboardSlice(new) }
            .map { it.toDashboardScreenSlice() }
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toDashboardScreenSlice())

    DashboardScreen(
        state = state,
        actions = actions,
        modifier = modifier,
        onEditLayoutModeChange = onEditLayoutModeChange
    )
}

@Composable
internal fun VlcPageHost(
    viewModel: LazyAssViewModel,
    actions: VlcActions,
    modifier: Modifier
) {
    val state by remember(viewModel) {
        viewModel.uiState
            .distinctUntilChanged { old, new -> old.sameVlcSlice(new) }
            .map { it.toVlcScreenSlice() }
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toVlcScreenSlice())

    VlcScreen(
        state = state,
        actions = actions,
        modifier = modifier
    )
}

@Composable
internal fun ProfilesPageHost(
    viewModel: LazyAssViewModel,
    actions: ProfileActions,
    modifier: Modifier,
    onOpenAddProfile: () -> Unit,
    onOpenEditProfile: (Long) -> Unit,
    onOpenQrScan: () -> Unit
) {
    val state by remember(viewModel) {
        viewModel.uiState
            .distinctUntilChanged { old, new -> old.sameProfilesSlice(new) }
            .map { it.toProfilesScreenSlice() }
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toProfilesScreenSlice())

    ProfilesScreen(
        state = state,
        actions = actions,
        modifier = modifier,
        onOpenAddProfile = onOpenAddProfile,
        onOpenEditProfile = { profile -> onOpenEditProfile(profile.id) },
        onOpenQrScan = onOpenQrScan
    )
}

@Composable
internal fun DialogOverlayHost(
    viewModel: LazyAssViewModel,
    uiActions: LazyAssUiActionBundle,
    isDarkTheme: Boolean,
    showConnectionDialog: Boolean,
    onDismissConnectionDialog: () -> Unit,
    showSettingsDialog: Boolean,
    onDismissSettingsDialog: () -> Unit,
    showProfileEditOverlay: Boolean,
    editingProfileId: Long?,
    onDismissProfileEditOverlay: () -> Unit,
    showDashboardQrScan: Boolean,
    onOpenDashboardQrScan: () -> Unit,
    onDismissDashboardQrScan: () -> Unit
) {
    if (showConnectionDialog) {
        val state by remember(viewModel) {
            viewModel.uiState
                .distinctUntilChanged { old, new -> old.sameConnectionDialogSlice(new) }
                .map { it.toConnectionDialogSlice() }
        }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toConnectionDialogSlice())

        ConnectionStatusDialog(
            state = state,
            onRefresh = { viewModel.refreshConnectionStatus(isManual = true) },
            onOpenGuide = {
                viewModel.setCurrentTabName(LazyAssNavTab.GUIDE.name)
                onDismissConnectionDialog()
            },
            onRetrustCert = { viewModel.retrustCurrentHostCert() },
            onFindMovedPc = { viewModel.findMovedPc() },
            onDismiss = onDismissConnectionDialog
        )
    }

    AnimatedVisibility(
        visible = showSettingsDialog,
        enter = fadeIn(tween(200)) + slideInVertically(
            animationSpec = tween(260, easing = FastOutSlowInEasing)
        ) { it / 10 },
        exit = fadeOut(tween(170)) + slideOutVertically(
            animationSpec = tween(200, easing = FastOutLinearInEasing)
        ) { it / 10 }
    ) {
        val state by remember(viewModel) {
            viewModel.uiState
                .distinctUntilChanged { old, new -> old.sameSettingsDialogSlice(new) }
                .map { it.toSettingsDialogSlice() }
        }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toSettingsDialogSlice())

        SettingsDialog(
            state = state,
            isDarkTheme = isDarkTheme,
            actions = uiActions.settings,
            onDismiss = onDismissSettingsDialog,
            onOpenQrScan = onOpenDashboardQrScan
        )
    }

    val profileState by remember(viewModel) {
        viewModel.uiState
            .distinctUntilChanged { old, new -> old.sameProfilesSlice(new) }
            .map { it.toProfilesScreenSlice() }
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toProfilesScreenSlice())

    val currentEditingProfile = remember(editingProfileId, profileState.profiles) {
        editingProfileId?.let { id -> profileState.profiles.find { it.id == id } }
    }
    val selectedIsNonAdmin = !profileState.deviceRole.equals("admin", ignoreCase = true)
    val canEditCurrentProfile = currentEditingProfile == null ||
        (!currentEditingProfile.isGuest && !(currentEditingProfile.id == profileState.selectedProfile?.id && selectedIsNonAdmin))

    androidx.compose.runtime.LaunchedEffect(showProfileEditOverlay, canEditCurrentProfile) {
        if (showProfileEditOverlay && !canEditCurrentProfile) {
            onDismissProfileEditOverlay()
        }
    }

    // Preserve the profile being edited during the exit animation so the header doesn't flash.
    val cachedProfileRef = remember { androidx.compose.runtime.mutableStateOf(currentEditingProfile) }
    if (showProfileEditOverlay && canEditCurrentProfile) {
        cachedProfileRef.value = currentEditingProfile
    }

    LazyAssOverlayVisibilityHost(
        visible = showProfileEditOverlay && canEditCurrentProfile,
        onDismissRequest = onDismissProfileEditOverlay
    ) { cardModifier ->
        ProfileEditDialog(
            initialProfile = cachedProfileRef.value,
            onSave = { savedProfile ->
                uiActions.profiles.onSaveProfile(savedProfile)
                onDismissProfileEditOverlay()
            },
            onDismiss = onDismissProfileEditOverlay,
            cardModifier = cardModifier,
            drawScrim = false
        )
    }

    LazyAssOverlayVisibilityHost(
        visible = showDashboardQrScan,
        onDismissRequest = onDismissDashboardQrScan
    ) { cardModifier ->
        QrScanDialog(
            onQrScanned = { payload ->
                onDismissDashboardQrScan()
                viewModel.connectFromQrPayload(payload)
            },
            onDismiss = onDismissDashboardQrScan,
            cardModifier = cardModifier,
            drawScrim = false
        )
    }
}
