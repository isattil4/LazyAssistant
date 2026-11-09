package satti.ibraheem.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.SystemMediaAction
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
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.viewmodel.LazyAssUiState
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    state: LazyAssUiState,
    onExecutePowerAction: (PowerAction, Int) -> Unit,
    onCancelShutdown: () -> Unit,
    onSetVolume: (Int) -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    onStepBrightness: (Int) -> Unit,
    onSelectBrightnessMonitor: (String?) -> Unit = {},
    onVlcTogglePlayPause: () -> Unit,
    onVlcStop: () -> Unit,
    onVlcNext: () -> Unit,
    onVlcPrevious: () -> Unit,
    onVlcSeekDelta: (Int) -> Unit,
    onSystemMediaAction: (SystemMediaAction) -> Unit = {},
    onSendWakeOnLan: () -> Unit,
    onRefreshConnection: () -> Unit,
    onOpenConnectionDetails: () -> Unit,
    onNavigateToVlc: () -> Unit,
    onNavigateToProfiles: () -> Unit,
    onReorderControls: (Int, Int) -> Unit = { _, _ -> },
    onMoveControl: (DashboardControlElement, Int) -> Unit = { _, _ -> },
    onResetControlOrder: () -> Unit = {}
) {
    var pendingPowerAction by remember { mutableStateOf<PowerAction?>(null) }
    var draggedElement by remember { mutableStateOf<DashboardControlElement?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var targetDropIndex by remember { mutableIntStateOf(-1) }
    val itemHeights = remember { mutableStateMapOf<DashboardControlElement, Int>() }
    val density = LocalDensity.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Connection Header & Status Card
        item(key = "connection_status_card_section") {
            ConnectionStatusCard(
                state = state,
                onRefresh = onRefreshConnection,
                onWakeOnLan = onSendWakeOnLan,
                onChangeTarget = onNavigateToProfiles,
                onOpenDetails = onOpenConnectionDetails
            )
        }

        // 2. Active Scheduled Shutdown Banner
        if (state.scheduledShutdownSecondsRemaining != null) {
            item(key = "shutdown_timer_banner") {
                ShutdownTimerBanner(
                    secondsRemaining = state.scheduledShutdownSecondsRemaining,
                    onCancel = onCancelShutdown
                )
            }
        }

        // 3. Remote Power Management Section (Fixed Exception: completely static & locked, NOT draggable/reorderable)
        item(key = "power_control_section") {
            val isGuest = !state.deviceRole.equals("admin", ignoreCase = true)
            SectionHeader(
                title = "POWER CONTROL",
                subtitle = if (isGuest) "Remote power actions (Disabled for Guest devices)" else "Remote shutdown, hibernate, and session management",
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
                        onExecutePowerAction(action, 0)
                    }
                }
            )
        }

        // 4. Reorderable Standard Control Elements Stack
        val controlList = state.controlOrder
        val spacingPx = with(density) { 16.dp.toPx() }
        val defaultSlotHeightPx = with(density) { 195.dp.toPx() }
        val draggedHeightPx = if (draggedElement != null) {
            (itemHeights[draggedElement] ?: defaultSlotHeightPx.toInt()).toFloat()
        } else {
            defaultSlotHeightPx
        }
        val slotDisplacement = draggedHeightPx + spacingPx

        controlList.forEachIndexed { index, element ->
            item(key = "control_item_${element.id}") {
                val isBeingDragged = (draggedElement == element)
                val dragIndex =
                    if (draggedElement != null) controlList.indexOf(draggedElement) else -1

                // Dynamic Space Displacement:
                // Moving Up: If dragged element moves above a target element's midpoint, shift target element DOWN into empty space
                // Moving Down: If dragged element moves below a target element's midpoint, shift target element UP into empty space
                val targetShiftY = when {
                    draggedElement == null || isBeingDragged -> 0f
                    dragIndex != -1 && targetDropIndex > dragIndex && index > dragIndex && index <= targetDropIndex -> -slotDisplacement
                    dragIndex != -1 && targetDropIndex < dragIndex && index < dragIndex && index >= targetDropIndex -> slotDisplacement
                    else -> 0f
                }

                // Fluid Reflow: Ensure surrounding items smoothly shift in whichever direction creates or fills the open space as the user drags, avoiding abrupt snapping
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
                    // Open gap indicator when moving UP into this position (target element shifted down, opening gap above it)
                    if (draggedElement != null && targetDropIndex == index && targetDropIndex < dragIndex) {
                        DropIndicatorLine(
                            label = "DROP HERE (POSITION ${index + 1})",
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    SectionHeader(
                        title = element.title,
                        subtitle = element.subtitle,
                        dragHandle = {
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
                                        val step = slotDisplacement.coerceAtLeast(100f)
                                        val rawDeltaSlots = (dragOffsetY / step).roundToInt()
                                        targetDropIndex = (currentDragIdx + rawDeltaSlots).coerceIn(
                                            0,
                                            controlList.size - 1
                                        )
                                    }
                                },
                                onEndDrag = {
                                    val currentDragIdx = controlList.indexOf(draggedElement)
                                    if (targetDropIndex != -1 && currentDragIdx != -1 && targetDropIndex != currentDragIdx) {
                                        onReorderControls(currentDragIdx, targetDropIndex)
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
                                onMoveUp = { onMoveControl(element, -1) },
                                onMoveDown = { onMoveControl(element, 1) },
                                onResetOrder = onResetControlOrder
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    when (element) {
                        DashboardControlElement.SYSTEM_VOLUME -> {
                            SystemVolumeCard(
                                volume = state.systemAudio.volume,
                                isMuted = state.systemAudio.isMuted,
                                onVolumeChange = onSetVolume,
                                onStepVolume = onStepVolume,
                                onToggleMute = onToggleMute
                            )
                        }

                        DashboardControlElement.UNIVERSAL_MEDIA -> {
                            SystemMediaCard(onAction = onSystemMediaAction)
                        }

                        DashboardControlElement.DISPLAY_BRIGHTNESS -> {
                            DisplayBrightnessCard(
                                brightnessState = state.displayBrightnessState,
                                onBrightnessChange = onSetBrightness,
                                onStepBrightness = onStepBrightness,
                                onSelectMonitor = onSelectBrightnessMonitor
                            )
                        }

                        DashboardControlElement.VLC_PLAYER -> {
                            VlcQuickPlayerCard(
                                state = state,
                                onTogglePlayPause = onVlcTogglePlayPause,
                                onStop = onVlcStop,
                                onNext = onVlcNext,
                                onPrevious = onVlcPrevious,
                                onSeekDelta = onVlcSeekDelta,
                                onOpenFullVlc = onNavigateToVlc
                            )
                        }
                    }

                    // Open gap indicator when moving DOWN into this position (target element shifted up, opening gap below it)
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

    // Confirmation Modal for Shutdown / Hibernate / Sleep / Restart
    pendingPowerAction?.let { action ->
        PowerConfirmationDialog(
            action = action,
            pcName = state.selectedProfile?.name ?: "Target PC",
            deviceRole = state.deviceRole,
            onConfirm = { delayMinutes ->
                onExecutePowerAction(action, delayMinutes)
                pendingPowerAction = null
            },
            onDismiss = { pendingPowerAction = null }
        )
    }
}

