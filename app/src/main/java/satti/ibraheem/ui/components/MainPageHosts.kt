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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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
    modifier: Modifier
) {
    val state by remember(viewModel) {
        viewModel.uiState
            .map { it.toProfilesScreenSlice() }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toProfilesScreenSlice())

    ProfilesScreen(
        state = state,
        actions = actions,
        modifier = modifier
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
    showDashboardQrScan: Boolean,
    onDismissDashboardQrScan: () -> Unit
) {
    if (showConnectionDialog) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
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
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        SettingsDialog(
            state = state,
            isDarkTheme = isDarkTheme,
            actions = uiActions.settings,
            onDismiss = onDismissSettingsDialog
        )
    }

    if (showDashboardQrScan) {
        QrScanDialog(
            onQrScanned = { payload ->
                onDismissDashboardQrScan()
                viewModel.connectFromQrPayload(payload)
            },
            onDismiss = onDismissDashboardQrScan
        )
    }
}
