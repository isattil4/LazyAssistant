package satti.ibraheem.ui.screens

import satti.ibraheem.ui.components.dashboard.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeMute
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import kotlin.math.roundToInt
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.ui.components.SeekJumpIcon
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
import satti.ibraheem.viewmodel.DeskPulseUiState

@Composable
fun DashboardScreen(
    state: DeskPulseUiState,
    onExecutePowerAction: (PowerAction, Int) -> Unit,
    onCancelShutdown: () -> Unit,
    onSetVolume: (Int) -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onSetBrightness: (Int) -> Unit,
    onStepBrightness: (Int) -> Unit,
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
            SectionHeader(
                title = "POWER CONTROL",
                subtitle = "Remote shutdown, hibernate, and session management",
                isLocked = true,
                dragHandle = null
            )
            Spacer(modifier = Modifier.height(10.dp))
            PowerControlGrid(
                onActionSelected = { action ->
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
                val dragIndex = if (draggedElement != null) controlList.indexOf(draggedElement) else -1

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
                                        targetDropIndex = (currentDragIdx + rawDeltaSlots).coerceIn(0, controlList.size - 1)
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
                                brightness = state.displayBrightness,
                                onBrightnessChange = onSetBrightness,
                                onStepBrightness = onStepBrightness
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
            onConfirm = { delayMinutes ->
                onExecutePowerAction(action, delayMinutes)
                pendingPowerAction = null
            },
            onDismiss = { pendingPowerAction = null }
        )
    }
}

