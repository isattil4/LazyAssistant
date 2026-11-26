package satti.ibraheem.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.ui.components.dashboard.ConnectionStatusCard
import satti.ibraheem.ui.components.dashboard.DisplayBrightnessCard
import satti.ibraheem.ui.components.dashboard.DropIndicatorLine
import satti.ibraheem.ui.components.dashboard.PowerControlGrid
import satti.ibraheem.ui.components.dashboard.ReorderDragHandle
import satti.ibraheem.ui.components.dashboard.SectionHeader
import satti.ibraheem.ui.components.dashboard.ShutdownTimerBanner
import satti.ibraheem.ui.components.dashboard.SystemMediaCard
import satti.ibraheem.ui.components.dashboard.SystemVolumeCard
import satti.ibraheem.ui.components.dashboard.VlcQuickPlayerCard
import satti.ibraheem.ui.theme.LocalLazyAssColors
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: LazyAssUiState,
    actions: DashboardActions,
    modifier: Modifier = Modifier
) {
    var pendingPowerAction by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var isEditLayoutMode by rememberSaveable { mutableStateOf(false) }
    var draggedElement by remember { mutableStateOf<DashboardControlElement?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var targetDropIndex by remember { mutableIntStateOf(-1) }
    val itemHeights = remember { mutableStateMapOf<DashboardControlElement, Int>() }
    val density = LocalDensity.current
    val isDark = LocalLazyAssColors.current.isDark

    val hasNoProfiles = state.profiles.isEmpty() && !state.isSimulatedMode

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val useTwoColumns = maxWidth >= 680.dp && !isEditLayoutMode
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
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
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
                        DemoShowcaseBanner(
                            state = state,
                            actions = actions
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
                        onOpenDetails = actions.onOpenConnectionDetails
                    )
                }

                // 2. Active Scheduled Shutdown Banner
                if (state.scheduledShutdownSecondsRemaining != null) {
                    item(key = "shutdown_timer_banner") {
                        ShutdownTimerBanner(
                            secondsRemaining = state.scheduledShutdownSecondsRemaining,
                            action = state.scheduledPowerAction,
                            onCancel = actions.onCancelShutdown
                        )
                    }
                }

                // 3. Remote Power Management Section (Static & locked, collapsible for Guest)
                item(key = "power_control_section") {
                    val isGuest = !state.deviceRole.equals("admin", ignoreCase = true)
                    SectionHeader(
                        title = "POWER CONTROL",
                        subtitle = if (isGuest) "Admin access required" else "Remote shutdown, hibernate, and session management",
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
                            text = "QUICK CONTROLS",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = PulseCyan,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.2.sp
                            )
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isEditLayoutMode) {
                                TextButton(
                                    onClick = actions.onResetControlOrder,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.heightIn(min = 40.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RestartAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = TextSecondaryDark
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Reset",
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
                                    contentColor = if (isEditLayoutMode) {
                                        if (isDark) Color.Black else Color.White
                                    } else {
                                        PulseCyan
                                    }
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("toggle_edit_layout_button")
                            ) {
                                Icon(
                                    imageVector = if (isEditLayoutMode) Icons.Default.Check else Icons.Default.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isEditLayoutMode) "Done" else "Edit Layout",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }
                }

                // 5. Control Elements (2-column adaptive grid on tablets when not editing; exact per-item height reorderable stack otherwise)
                val controlList = state.controlOrder
                if (useTwoColumns) {
                    val rows = controlList.chunked(2)
                    rows.forEachIndexed { rowIndex, pair ->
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
                            val dragIndex = if (draggedElement != null) controlList.indexOf(draggedElement) else -1

                            // Shift neighbors by the dragged item's exact height + item spacing so different-sized cards align cleanly
                            val targetShiftY = when {
                                draggedElement == null || isBeingDragged -> 0f
                                dragIndex != -1 && targetDropIndex > dragIndex && index > dragIndex && index <= targetDropIndex -> -draggedSlotDisplacement
                                dragIndex != -1 && targetDropIndex < dragIndex && index < dragIndex && index >= targetDropIndex -> draggedSlotDisplacement
                                else -> 0f
                            }

                            val animatedShiftY by animateFloatAsState(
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
                                            translationY = animatedShiftY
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
                                        label = "DROP HERE (POSITION ${index + 1})",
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
                                        label = "DROP HERE (POSITION ${index + 1})",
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
            pcName = state.effectiveProfile?.name ?: "Target PC",
            deviceRole = state.deviceRole,
            onConfirm = { delayMinutes ->
                actions.onExecutePowerAction(action, delayMinutes)
                pendingPowerAction = null
            },
            onDismiss = { pendingPowerAction = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DemoShowcaseBanner(
    state: LazyAssUiState,
    actions: DashboardActions
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    val isAdmin = state.deviceRole.equals("admin", ignoreCase = true)
    val vlcModeLabel = when {
        !state.vlcStatus.isConnected -> "Offline"
        state.vlcStatus.subtitleTracks.isEmpty() -> "Music"
        else -> "Video"
    }
    val hasMonitors = state.displayBrightnessState.isSupported && state.displayBrightnessState.monitors.isNotEmpty()

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("demo_showcase_banner"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = BorderStroke(1.dp, PulseAmber.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(PulseAmber.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Science,
                            contentDescription = null,
                            tint = PulseAmber,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "INTERACTIVE DEMO",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = PulseAmber,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.sp
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${if (isAdmin) "Admin" else "Guest"} • ${if (state.isCompanionOnline) "Online" else "Standby"} • VLC $vlcModeLabel",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = actions.onExitDemo,
                        colors = ButtonDefaults.textButtonColors(contentColor = PulseRose),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("demo_exit_button")
                    ) {
                        Text("Exit Demo", fontWeight = FontWeight.Bold, softWrap = false)
                    }
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("demo_showcase_toggle_expand")
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (expanded) "Collapse Demo Controls" else "Expand Demo Controls",
                            tint = TextSecondaryDark
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = actions.onToggleDemoRole,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = (if (isAdmin) PulseEmerald else PulseAmber).copy(alpha = 0.16f),
                                contentColor = if (isAdmin) PulseEmerald else PulseAmber
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_toggle_role_chip")
                        ) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isAdmin) "Role: Admin" else "Role: Guest",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = actions.onToggleDemoPcOnline,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = (if (state.isCompanionOnline) PulseCyan else PulseRose).copy(alpha = 0.16f),
                                contentColor = if (state.isCompanionOnline) PulseCyan else PulseRose
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_toggle_pc_standby_chip")
                        ) {
                            Icon(Icons.Default.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (state.isCompanionOnline) "PC: Online" else "PC: Standby",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = actions.onCycleDemoVlc,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = PulseAmber.copy(alpha = 0.16f),
                                contentColor = PulseAmber
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_cycle_vlc_state_chip")
                        ) {
                            Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "VLC: $vlcModeLabel",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = actions.onToggleDemoBrightnessSupported,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = PulseCyan.copy(alpha = 0.14f),
                                contentColor = PulseCyan
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_toggle_monitors_chip")
                        ) {
                            Icon(Icons.Default.DisplaySettings, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (hasMonitors) "Displays: 2x" else "Displays: N/A",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = actions.onTriggerDemoTimer,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = PulseAmber.copy(alpha = 0.16f),
                                contentColor = PulseAmber
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_trigger_timer_chip")
                        ) {
                            Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "65s Timer",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = actions.onResetDemoSession,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = PulseCardBg,
                                contentColor = TextSecondaryDark
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_reset_chip")
                        ) {
                            Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextSecondaryDark)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Reset Demo",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    color = TextSecondaryDark,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardEmptyOnboardingCard(
    isDark: Boolean,
    onScanQr: () -> Unit,
    onManageComputers: () -> Unit,
    onTryDemo: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_empty_onboarding_card"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = BorderStroke(1.dp, PulseBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(PulseCyan.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Computer,
                    contentDescription = null,
                    tint = PulseCyan,
                    modifier = Modifier.size(34.dp)
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Connect Your PC",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        color = TextPrimaryDark
                    ),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Launch Lazy Assistant Server on your computer, then scan its pairing QR code or search your local network to unlock power, audio, brightness, and VLC controls.",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = TextSecondaryDark,
                        textAlign = TextAlign.Center
                    )
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onScanQr,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = if (isDark) Color.Black else Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_scan_qr_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Scan Server QR Code", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onManageComputers,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                    border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_manage_computers_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Radar,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Scan LAN or Add Manually", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onTryDemo,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseAmber),
                    border = BorderStroke(1.dp, PulseAmber.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_try_demo_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Try Interactive Demo", fontWeight = FontWeight.SemiBold)
                }
            }

            Text(
                text = "Explore power timers, Wake-on-LAN, brightness, and VLC controls without a PC.",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextMutedDark,
                    textAlign = TextAlign.Center
                )
            )
        }
    }
}

@Composable
private fun DashboardControlCard(
    element: DashboardControlElement,
    state: LazyAssUiState,
    actions: DashboardActions
) {
    when (element) {
        DashboardControlElement.SYSTEM_VOLUME -> {
            SystemVolumeCard(
                volume = state.systemAudio.volume,
                isMuted = state.systemAudio.isMuted,
                onVolumeChange = actions.onSetVolume,
                onStepVolume = actions.onStepVolume,
                onToggleMute = actions.onToggleMute
            )
        }

        DashboardControlElement.UNIVERSAL_MEDIA -> {
            SystemMediaCard(onAction = actions.onSystemMediaAction)
        }

        DashboardControlElement.DISPLAY_BRIGHTNESS -> {
            DisplayBrightnessCard(
                brightnessState = state.displayBrightnessState,
                onBrightnessChange = actions.onSetBrightness,
                onStepBrightness = actions.onStepBrightness,
                onSelectMonitor = actions.onSelectBrightnessMonitor
            )
        }

        DashboardControlElement.VLC_PLAYER -> {
            VlcQuickPlayerCard(
                state = state,
                onTogglePlayPause = actions.onVlcTogglePlayPause,
                onStop = actions.onVlcStop,
                onNext = actions.onVlcNext,
                onPrevious = actions.onVlcPrevious,
                onSeekDelta = actions.onVlcSeekDelta,
                onOpenFullVlc = actions.onNavigateToVlc
            )
        }
    }
}

private fun computeDropIndex(
    controlList: List<DashboardControlElement>,
    fromIndex: Int,
    dragOffsetY: Float,
    itemHeights: Map<DashboardControlElement, Int>,
    spacingPx: Float,
    defaultHeightPx: Float
): Int {
    if (abs(dragOffsetY) < 12f) return fromIndex

    var target = fromIndex
    if (dragOffsetY > 0f) {
        var remaining = dragOffsetY
        for (i in (fromIndex + 1) until controlList.size) {
            val neighborHeight = (itemHeights[controlList[i]] ?: defaultHeightPx.toInt()).toFloat()
            val threshold = (neighborHeight + spacingPx) * 0.55f
            if (remaining >= threshold) {
                remaining -= (neighborHeight + spacingPx)
                target = i
            } else {
                break
            }
        }
    } else {
        var remaining = -dragOffsetY
        for (i in (fromIndex - 1) downTo 0) {
            val neighborHeight = (itemHeights[controlList[i]] ?: defaultHeightPx.toInt()).toFloat()
            val threshold = (neighborHeight + spacingPx) * 0.55f
            if (remaining >= threshold) {
                remaining -= (neighborHeight + spacingPx)
                target = i
            } else {
                break
            }
        }
    }
    return target.coerceIn(0, controlList.size - 1)
}
