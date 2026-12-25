package satti.ibraheem.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.components.dashboard.ConnectionStatusCard
import satti.ibraheem.ui.components.dashboard.DashboardControlsToolbar
import satti.ibraheem.ui.components.dashboard.DashboardEmptyOnboardingCard
import satti.ibraheem.ui.components.dashboard.DashboardPowerActionDialogs
import satti.ibraheem.ui.components.dashboard.DemoShowcaseBanner
import satti.ibraheem.ui.components.dashboard.GuestVlcOnlyBannerCard
import satti.ibraheem.ui.components.dashboard.PowerControlGrid
import satti.ibraheem.ui.components.dashboard.SectionHeader
import satti.ibraheem.ui.components.dashboard.ShutdownTimerBanner
import satti.ibraheem.ui.components.dashboard.UpdateBannerCard
import satti.ibraheem.ui.components.dashboard.computeDropIndex
import satti.ibraheem.ui.components.dashboard.computeTwoColumnDropIndex
import satti.ibraheem.ui.components.dashboard.dashboardControlItems
import satti.ibraheem.ui.theme.LocalLazyAssColors
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.viewmodel.LazyAssUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: LazyAssUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
    onEditLayoutModeChange: (Boolean) -> Unit = {},
    onRequestPowerAction: ((PowerAction) -> Unit)? = null
) {
    var pendingPowerAction by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var pendingConflictPowerAction by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var pendingConflictPowerDelay by rememberSaveable { mutableIntStateOf(0) }
    var isEditLayoutMode by rememberSaveable { mutableStateOf(false) }
    var draggedElement by remember { mutableStateOf<DashboardControlElement?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var targetDropIndex by remember { mutableIntStateOf(-1) }
    val itemHeights = remember { mutableStateMapOf<DashboardControlElement, Int>() }
    val slotBounds = remember { mutableStateMapOf<DashboardControlElement, Rect>() }
    val density = LocalDensity.current
    val isDark = LocalLazyAssColors.current.isDark
    val isGuest = !state.deviceRole.equals("admin", ignoreCase = true)
    val isGuestSystemControlsLocked = state.isGuestSystemControlsLocked
    var guestPowerExpanded by rememberSaveable(isGuest) { mutableStateOf(false) }

    val clearDragState = {
        draggedElement = null
        dragOffset = Offset.Zero
        targetDropIndex = -1
    }

    LaunchedEffect(isGuest) {
        if (isGuest) {
            pendingPowerAction = null
            pendingConflictPowerAction = null
        }
    }
    LaunchedEffect(isGuestSystemControlsLocked) {
        if (isGuestSystemControlsLocked) {
            isEditLayoutMode = false
            clearDragState()
        }
    }

    val hasNoProfiles = state.profiles.isEmpty() && !state.isSimulatedMode

    LaunchedEffect(isEditLayoutMode, hasNoProfiles, isGuestSystemControlsLocked) {
        onEditLayoutModeChange(isEditLayoutMode && !hasNoProfiles && !isGuestSystemControlsLocked)
    }
    DisposableEffect(Unit) {
        onDispose { onEditLayoutModeChange(false) }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useTwoColumns = maxWidth >= 680.dp && !isGuestSystemControlsLocked
        val useSideBySideHero = maxWidth >= 680.dp && (!isGuest || guestPowerExpanded)
        LaunchedEffect(useTwoColumns) {
            clearDragState()
        }
        val pullToRefreshState = rememberPullToRefreshState()

        PullToRefreshBox(
            isRefreshing = state.isManualRefreshing,
            onRefresh = actions.onRefreshConnection,
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullToRefreshState,
                    isRefreshing = state.isManualRefreshing,
                    containerColor = PulseCardBgElevated,
                    color = PulseCyan,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("dashboard_pull_to_refresh")
        ) {
            val controlList = remember(state.controlOrder, isGuestSystemControlsLocked) {
                if (isGuestSystemControlsLocked) {
                    state.controlOrder.filter { it == DashboardControlElement.VLC_PLAYER }
                } else {
                    state.controlOrder
                }
            }
            val controlRows = remember(controlList) { controlList.chunked(2) }
            val dragIndex = remember(draggedElement, controlList) {
                if (draggedElement != null) controlList.indexOf(draggedElement) else -1
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
                    .testTag("dashboard_lazy_column"),
                contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (state.showDashboardUpdateBanner) {
                    item(key = "dashboard_update_banner") {
                        UpdateBannerCard(
                            appUpdate = if (state.isAppUpdateBannerVisible) state.appUpdateAvailable else null,
                            companionUpdate = if (state.isCompanionUpdateBannerVisible) state.activeCompanionUpdate else null,
                            onDismiss = actions.onDismissUpdateBanner,
                            modifier = Modifier.animateItem()
                        )
                    }
                }

                if (hasNoProfiles) {
                    item(key = "dashboard_onboarding_hero") {
                        DashboardEmptyOnboardingCard(
                            isDark = isDark,
                            onScanQr = actions.onOpenQrScan,
                            onManageComputers = actions.onNavigateToProfiles,
                            onTryDemo = actions.onTryDemo,
                            onOpenGuide = actions.onOpenGuide
                        )
                    }
                } else {
                    if (state.isSimulatedMode) {
                        item(key = "demo_showcase_banner") {
                            val isAdmin = state.deviceRole.equals("admin", ignoreCase = true)
                            val vlcModeLabel = stringResource(
                                when {
                                    !state.vlcStatus.isConnected -> R.string.common_offline
                                    state.vlcStatus.subtitleTracks.isEmpty() -> R.string.demo_vlc_music
                                    else -> R.string.demo_vlc_video
                                }
                            )
                            val hasMonitors = state.displayBrightnessState.isSupported &&
                                state.displayBrightnessState.monitors.isNotEmpty()
                            DemoShowcaseBanner(
                                isAdmin = isAdmin,
                                isCompanionOnline = state.isCompanionOnline,
                                vlcModeLabel = vlcModeLabel,
                                hasMonitors = hasMonitors,
                                onExitDemo = actions.onExitDemo,
                                onToggleDemoRole = actions.onToggleDemoRole,
                                onToggleDemoPcOnline = actions.onToggleDemoPcOnline,
                                onCycleDemoVlc = actions.onCycleDemoVlc,
                                onToggleDemoBrightnessSupported = actions.onToggleDemoBrightnessSupported,
                                onTriggerDemoTimer = actions.onTriggerDemoTimer,
                                onResetDemoSession = actions.onResetDemoSession,
                                guestVlcOnly = state.guestVlcOnly,
                                onToggleDemoGuestPolicy = actions.onToggleDemoGuestPolicy
                            )
                        }
                    }

                    val onPowerActionSelected: (PowerAction) -> Unit = { action ->
                        if (!isGuest) {
                            if (action.confirmationRequired) {
                                if (onRequestPowerAction != null) {
                                    onRequestPowerAction(action)
                                } else {
                                    pendingPowerAction = action
                                }
                            } else {
                                actions.onExecutePowerAction(action, 0)
                            }
                        }
                    }

                    if (useSideBySideHero) {
                        item(key = "dashboard_hero_row") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(0.45f)) {
                                    ConnectionStatusCard(
                                        state = state,
                                        onRefresh = actions.onRefreshConnection,
                                        onWakeOnLan = actions.onSendWakeOnLan,
                                        onChangeTarget = actions.onNavigateToProfiles,
                                        onOpenDetails = actions.onOpenConnectionDetails,
                                        onFindMovedPc = actions.onFindMovedPc
                                    )
                                    AnimatedHeroTimerBanner(
                                        secondsRemaining = state.scheduledShutdownSecondsRemaining,
                                        action = state.scheduledPowerAction,
                                        onCancel = actions.onCancelShutdown,
                                        canCancel = !isGuest
                                    )
                                }
                                PowerControlSection(
                                    isGuest = isGuest,
                                    isGuestExpanded = guestPowerExpanded,
                                    onGuestExpandedChange = { guestPowerExpanded = it },
                                    onActionSelected = onPowerActionSelected,
                                    modifier = Modifier.weight(0.55f)
                                )
                            }
                        }
                    } else {
                        item(key = "connection_status_card_section") {
                            ConnectionStatusCard(
                                state = state,
                                onRefresh = actions.onRefreshConnection,
                                onWakeOnLan = actions.onSendWakeOnLan,
                                onChangeTarget = actions.onNavigateToProfiles,
                                onOpenDetails = actions.onOpenConnectionDetails,
                                onFindMovedPc = actions.onFindMovedPc
                            )
                        }

                        if (state.scheduledShutdownSecondsRemaining != null) {
                            item(key = "shutdown_timer_banner") {
                                ShutdownTimerBanner(
                                    secondsRemaining = state.scheduledShutdownSecondsRemaining,
                                    action = state.scheduledPowerAction,
                                    onCancel = actions.onCancelShutdown,
                                    canCancel = !isGuest
                                )
                            }
                        }

                        item(key = "power_control_section") {
                            PowerControlSection(
                                isGuest = isGuest,
                                isGuestExpanded = guestPowerExpanded,
                                onGuestExpandedChange = { guestPowerExpanded = it },
                                onActionSelected = onPowerActionSelected,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    item(key = "dashboard_controls_toolbar") {
                        DashboardControlsToolbar(
                            canEditLayout = !isGuestSystemControlsLocked && controlList.size > 1,
                            isEditLayoutMode = isEditLayoutMode,
                            onResetOrder = actions.onResetControlOrder,
                            onToggleEditLayout = {
                                isEditLayoutMode = !isEditLayoutMode
                                clearDragState()
                            }
                        )
                    }

                    if (isGuestSystemControlsLocked) {
                        item(key = "guest_vlc_only_banner") {
                            GuestVlcOnlyBannerCard(
                                onOpenVlc = actions.onNavigateToVlc,
                                modifier = Modifier.animateItem()
                            )
                        }
                    }

                    val defaultSlotHeightPx = with(density) { 195.dp.toPx() }
                    val spacingPx = with(density) { 16.dp.toPx() }
                    dashboardControlItems(
                        useTwoColumns = useTwoColumns,
                        controlList = controlList,
                        controlRows = controlRows,
                        state = state,
                        actions = actions,
                        isEditLayoutMode = isEditLayoutMode,
                        draggedElement = draggedElement,
                        dragIndex = dragIndex,
                        dragOffset = dragOffset,
                        targetDropIndex = targetDropIndex,
                        itemHeights = itemHeights,
                        slotBounds = slotBounds,
                        density = density,
                        onStartDrag = { element, index ->
                            draggedElement = element
                            dragOffset = Offset.Zero
                            targetDropIndex = index
                        },
                        onDragOffset = { totalOffset ->
                            dragOffset = totalOffset
                            val currentDragIdx = controlList.indexOf(draggedElement)
                            if (currentDragIdx != -1) {
                                targetDropIndex = if (useTwoColumns) {
                                    computeTwoColumnDropIndex(
                                        controlList = controlList,
                                        fromIndex = currentDragIdx,
                                        dragOffset = dragOffset,
                                        slotBounds = slotBounds
                                    )
                                } else {
                                    computeDropIndex(
                                        controlList = controlList,
                                        fromIndex = currentDragIdx,
                                        dragOffsetY = dragOffset.y,
                                        itemHeights = itemHeights,
                                        spacingPx = spacingPx,
                                        defaultHeightPx = defaultSlotHeightPx
                                    )
                                }
                            }
                        },
                        onEndDrag = {
                            val currentDragIdx = controlList.indexOf(draggedElement)
                            if (targetDropIndex != -1 && currentDragIdx != -1 && targetDropIndex != currentDragIdx) {
                                actions.onReorderControls(currentDragIdx, targetDropIndex)
                            }
                            clearDragState()
                        },
                        onCancelDrag = clearDragState
                    )
                }
            }
        }
    }

    if (onRequestPowerAction == null) {
        DashboardPowerActionDialogs(
            state = state,
            actions = actions,
            pendingPowerAction = pendingPowerAction,
            pendingConflictPowerAction = pendingConflictPowerAction,
            pendingConflictPowerDelay = pendingConflictPowerDelay,
            onDismissPendingPower = { pendingPowerAction = null },
            onTriggerConflict = { action, delay ->
                pendingConflictPowerAction = action
                pendingConflictPowerDelay = delay
            },
            onDismissConflict = { pendingConflictPowerAction = null }
        )
    }
}

@Composable
private fun AnimatedHeroTimerBanner(
    secondsRemaining: Int?,
    action: PowerAction,
    onCancel: () -> Unit,
    canCancel: Boolean
) {
    var lastSeconds by remember { mutableStateOf(secondsRemaining) }
    LaunchedEffect(secondsRemaining) {
        if (secondsRemaining != null) {
            lastSeconds = secondsRemaining
        }
    }
    AnimatedVisibility(visible = secondsRemaining != null) {
        val displayedSeconds = secondsRemaining ?: lastSeconds
        if (displayedSeconds != null) {
            Column {
                Spacer(modifier = Modifier.height(12.dp))
                ShutdownTimerBanner(
                    secondsRemaining = displayedSeconds,
                    action = action,
                    onCancel = onCancel,
                    canCancel = canCancel
                )
            }
        }
    }
}

@Composable
private fun PowerControlSection(
    isGuest: Boolean,
    isGuestExpanded: Boolean,
    onGuestExpandedChange: (Boolean) -> Unit,
    onActionSelected: (PowerAction) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        SectionHeader(
            title = stringResource(R.string.dashboard_power_header),
            subtitle = stringResource(
                if (isGuest) R.string.dashboard_power_guest_sub else R.string.dashboard_power_admin_sub
            ),
            isLocked = true,
            dragHandle = null
        )
        Spacer(modifier = Modifier.height(10.dp))
        PowerControlGrid(
            isGuest = isGuest,
            isGuestExpanded = isGuestExpanded,
            onGuestExpandedChange = onGuestExpandedChange,
            onActionSelected = onActionSelected
        )
    }
}

