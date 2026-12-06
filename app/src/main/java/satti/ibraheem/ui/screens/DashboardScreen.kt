package satti.ibraheem.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import satti.ibraheem.R
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PowerAction
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.components.ActionConflictDialog
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.ui.components.dashboard.ConnectionStatusCard
import satti.ibraheem.ui.components.dashboard.DashboardControlCard
import satti.ibraheem.ui.components.dashboard.DashboardEmptyOnboardingCard
import satti.ibraheem.ui.components.dashboard.DemoShowcaseBanner
import satti.ibraheem.ui.components.dashboard.DropIndicatorLine
import satti.ibraheem.ui.components.dashboard.GuestVlcOnlyBannerCard
import satti.ibraheem.ui.components.dashboard.PowerControlGrid
import satti.ibraheem.ui.components.dashboard.ReorderDragHandle
import satti.ibraheem.ui.components.dashboard.SectionHeader
import satti.ibraheem.ui.components.dashboard.ShutdownTimerBanner
import satti.ibraheem.ui.components.dashboard.UpdateBannerCard
import satti.ibraheem.ui.components.dashboard.computeDropIndex
import satti.ibraheem.ui.theme.LocalLazyAssColors
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: LazyAssUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier,
    onEditLayoutModeChange: (Boolean) -> Unit = {}
) {
    var pendingPowerAction by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var pendingConflictPowerAction by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var pendingConflictPowerDelay by rememberSaveable { mutableIntStateOf(0) }
    var isEditLayoutMode by rememberSaveable { mutableStateOf(false) }
    var draggedElement by remember { mutableStateOf<DashboardControlElement?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var targetDropIndex by remember { mutableIntStateOf(-1) }
    val itemHeights = remember { mutableStateMapOf<DashboardControlElement, Int>() }
    val density = LocalDensity.current
    val isDark = LocalLazyAssColors.current.isDark
    val isGuest = !state.deviceRole.equals("admin", ignoreCase = true)
    val isGuestSystemControlsLocked = state.isGuestSystemControlsLocked

    LaunchedEffect(isGuest) {
        if (isGuest) {
            pendingPowerAction = null
            pendingConflictPowerAction = null
        }
    }
    LaunchedEffect(isGuestSystemControlsLocked) {
        if (isGuestSystemControlsLocked) {
            isEditLayoutMode = false
            draggedElement = null
            dragOffsetY = 0f
            targetDropIndex = -1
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
        val useTwoColumns = maxWidth >= 680.dp && !isEditLayoutMode && !isGuestSystemControlsLocked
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
                        onTryDemo = actions.onTryDemo
                    )
                }
            } else {
                // 0. Interactive Demo Showcase Control Deck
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

                // 1. Connection Header & Status Card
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

                // 2. Active Scheduled Shutdown Banner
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

                // 3. Remote Power Management Section (Static & locked, collapsible for Guest)
                item(key = "power_control_section") {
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
                        onActionSelected = { action ->
                            if (isGuest) return@PowerControlGrid
                            if (action.confirmationRequired) {
                                pendingPowerAction = action
                            } else {
                                actions.onExecutePowerAction(action, 0)
                            }
                        }
                    )
                }

                // 4. Controls Header with Edit Layout Toggle
                item(key = "dashboard_controls_toolbar") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.dashboard_quick_controls),
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = PulseCyan,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp
                            )
                        )
                        if (!isGuestSystemControlsLocked && controlList.size > 1) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isEditLayoutMode) {
                                    TextButton(
                                        onClick = actions.onResetControlOrder,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.RestartAlt,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = TextSecondaryDark
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.common_reset),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = TextSecondaryDark,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        )
                                    }
                                }

                                FilledTonalButton(
                                    onClick = {
                                        isEditLayoutMode = !isEditLayoutMode
                                        draggedElement = null
                                        dragOffsetY = 0f
                                        targetDropIndex = -1
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = if (isEditLayoutMode) PulseCyan else PulseCyan.copy(alpha = 0.14f),
                                        contentColor = if (isEditLayoutMode) PulseOnCyan else PulseCyan
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("toggle_edit_layout_button")
                                ) {
                                    Icon(
                                        imageVector = if (isEditLayoutMode) Icons.Default.Check else Icons.Default.Tune,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(
                                            if (isEditLayoutMode) R.string.common_done else R.string.dashboard_edit_layout
                                        ),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                if (isGuestSystemControlsLocked) {
                    item(key = "guest_vlc_only_banner") {
                        GuestVlcOnlyBannerCard(
                            onOpenVlc = actions.onNavigateToVlc,
                            modifier = Modifier.animateItem()
                        )
                    }
                }

                // 5. Control Elements (2-column adaptive grid on tablets when not editing; exact per-item height reorderable stack otherwise)
                if (useTwoColumns) {
                    controlRows.forEachIndexed { rowIndex, pair ->
                        item(key = "control_row_$rowIndex") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                pair.forEach { element ->
                                    Column(modifier = Modifier.weight(1f)) {
                                        SectionHeader(
                                            title = element.title,
                                            subtitle = element.subtitle
                                        )
                                        Spacer(modifier = Modifier.height(10.dp))
                                        DashboardControlCard(element = element, state = state, actions = actions)
                                    }
                                }
                                if (pair.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    val spacingPx = with(density) { 16.dp.toPx() }
                    val defaultSlotHeightPx = with(density) { 195.dp.toPx() }
                    val draggedHeightPx = if (draggedElement != null) {
                        (itemHeights[draggedElement] ?: defaultSlotHeightPx.toInt()).toFloat()
                    } else {
                        defaultSlotHeightPx
                    }
                    val draggedSlotDisplacement = draggedHeightPx + spacingPx

                    controlList.forEachIndexed { index, element ->
                        item(key = "control_item_${element.id}") {
                            val isBeingDragged = (draggedElement == element)

                            // Shift neighbors by the dragged item's exact height + item spacing so different-sized cards align cleanly
                            val targetShiftY = when {
                                draggedElement == null || isBeingDragged -> 0f
                                dragIndex != -1 && targetDropIndex > dragIndex && index > dragIndex && index <= targetDropIndex -> -draggedSlotDisplacement
                                dragIndex != -1 && targetDropIndex < dragIndex && index < dragIndex && index >= targetDropIndex -> draggedSlotDisplacement
                                else -> 0f
                            }

                            val animatedShiftYState = animateFloatAsState(
                                targetValue = targetShiftY,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "displacement_${element.id}"
                            )

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isBeingDragged) 10f else 1f)
                                    .graphicsLayer {
                                        if (isBeingDragged) {
                                            translationY = dragOffsetY
                                            scaleX = 1.025f
                                            scaleY = 1.025f
                                            shadowElevation = 16.dp.toPx()
                                            alpha = 0.94f
                                        } else {
                                            translationY = animatedShiftYState.value
                                        }
                                    }
                                    .onSizeChanged { size ->
                                        itemHeights[element] = size.height
                                    }
                                    .then(
                                        if (isBeingDragged) {
                                            Modifier
                                                .clip(RoundedCornerShape(16.dp))
                                                .border(2.dp, PulseCyan, RoundedCornerShape(16.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                                if (draggedElement != null && targetDropIndex == index && targetDropIndex < dragIndex) {
                                    DropIndicatorLine(
                                        label = stringResource(R.string.dashboard_drop_here, index + 1),
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                }

                                SectionHeader(
                                    title = element.title,
                                    subtitle = element.subtitle,
                                    dragHandle = if (isEditLayoutMode) {
                                        {
                                            ReorderDragHandle(
                                                element = element,
                                                isFirst = index == 0,
                                                isLast = index == controlList.size - 1,
                                                isBeingDragged = isBeingDragged,
                                                onStartDrag = {
                                                    draggedElement = element
                                                    dragOffsetY = 0f
                                                    targetDropIndex = index
                                                },
                                                onDragDelta = { delta ->
                                                    dragOffsetY += delta
                                                    val currentDragIdx = controlList.indexOf(draggedElement)
                                                    if (currentDragIdx != -1) {
                                                        targetDropIndex = computeDropIndex(
                                                            controlList = controlList,
                                                            fromIndex = currentDragIdx,
                                                            dragOffsetY = dragOffsetY,
                                                            itemHeights = itemHeights,
                                                            spacingPx = spacingPx,
                                                            defaultHeightPx = defaultSlotHeightPx
                                                        )
                                                    }
                                                },
                                                onEndDrag = {
                                                    val currentDragIdx = controlList.indexOf(draggedElement)
                                                    if (targetDropIndex != -1 && currentDragIdx != -1 && targetDropIndex != currentDragIdx) {
                                                        actions.onReorderControls(currentDragIdx, targetDropIndex)
                                                    }
                                                    draggedElement = null
                                                    dragOffsetY = 0f
                                                    targetDropIndex = -1
                                                },
                                                onCancelDrag = {
                                                    draggedElement = null
                                                    dragOffsetY = 0f
                                                    targetDropIndex = -1
                                                },
                                                onMoveUp = { actions.onMoveControl(element, -1) },
                                                onMoveDown = { actions.onMoveControl(element, 1) },
                                                onResetOrder = actions.onResetControlOrder
                                            )
                                        }
                                    } else {
                                        null
                                    }
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                DashboardControlCard(element = element, state = state, actions = actions)

                                if (draggedElement != null && targetDropIndex == index && targetDropIndex > dragIndex) {
                                    DropIndicatorLine(
                                        label = stringResource(R.string.dashboard_drop_here, index + 1),
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }

    pendingPowerAction?.let { action ->
        PowerConfirmationDialog(
            action = action,
            pcName = state.effectiveProfile?.name ?: stringResource(R.string.dashboard_target_pc_fallback),
            deviceRole = state.deviceRole,
            onConfirm = { delayMinutes ->
                val hasConflict = action != PowerAction.WAKE_ON_LAN &&
                    action != PowerAction.LOCK &&
                    (state.vlcStatus.endAction.armed || state.scheduledShutdownSecondsRemaining != null)
                if (hasConflict) {
                    pendingConflictPowerAction = action
                    pendingConflictPowerDelay = delayMinutes
                } else {
                    actions.onExecutePowerAction(action, delayMinutes)
                }
                pendingPowerAction = null
            },
            onDismiss = { pendingPowerAction = null }
        )
    }

    pendingConflictPowerAction?.let { newAction ->
        val activeLines = buildList {
            state.scheduledShutdownSecondsRemaining?.let { secs ->
                add(
                    stringResource(
                        R.string.action_conflict_sched_item,
                        state.scheduledPowerAction.title,
                        PowerScheduleNotificationManager.formatRemainingDuration(secs)
                    )
                )
            }
            if (state.vlcStatus.endAction.armed) {
                val endTitle = state.vlcStatus.endAction.action?.title
                    ?: stringResource(R.string.vlc_end_action_fallback)
                val endModeLabel = state.vlcStatus.endAction.mode?.label
                    ?: stringResource(R.string.vlc_end_mode_fallback)
                add(stringResource(R.string.action_conflict_vlc_item, endTitle, endModeLabel))
            }
        }
        val newDesc = if (pendingConflictPowerDelay > 0) {
            stringResource(R.string.action_conflict_new_power_delayed, newAction.title, pendingConflictPowerDelay)
        } else {
            stringResource(R.string.action_conflict_new_power_now, newAction.title)
        }
        ActionConflictDialog(
            activeActionDescriptions = activeLines,
            newActionDescription = newDesc,
            onConfirm = {
                actions.onReplaceWithPowerAction(newAction, pendingConflictPowerDelay)
                pendingConflictPowerAction = null
            },
            onDismiss = { pendingConflictPowerAction = null }
        )
    }
}
