package satti.ibraheem.ui.screens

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

@Composable
private fun ConnectionStatusCard(
    state: DeskPulseUiState,
    onRefresh: () -> Unit,
    onWakeOnLan: () -> Unit,
    onChangeTarget: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val profile = state.selectedProfile

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onOpenDetails)
            .testTag("connection_status_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder.copy(alpha = 0.5f))))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                when (state.overallStatus) {
                                    satti.ibraheem.viewmodel.OverallConnectionStatus.ONLINE -> PulseEmerald.copy(alpha = 0.15f)
                                    satti.ibraheem.viewmodel.OverallConnectionStatus.PARTIAL -> PulseAmber.copy(alpha = 0.15f)
                                    satti.ibraheem.viewmodel.OverallConnectionStatus.OFFLINE -> PulseRose.copy(alpha = 0.15f)
                                    satti.ibraheem.viewmodel.OverallConnectionStatus.SIMULATED -> PulseCyan.copy(alpha = 0.15f)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = when (state.overallStatus) {
                                satti.ibraheem.viewmodel.OverallConnectionStatus.ONLINE -> PulseEmerald
                                satti.ibraheem.viewmodel.OverallConnectionStatus.PARTIAL -> PulseAmber
                                satti.ibraheem.viewmodel.OverallConnectionStatus.OFFLINE -> PulseRose
                                satti.ibraheem.viewmodel.OverallConnectionStatus.SIMULATED -> PulseCyan
                            },
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = profile?.name ?: "No Target Selected",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = if (profile != null) "${profile.host} : ${profile.agentPort} • Tap for details" else "Tap to add PC",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                IconButton(
                    onClick = onRefresh,
                    enabled = !state.isCheckingConnection,
                    modifier = Modifier.testTag("refresh_connection_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh connection status",
                        tint = if (state.isCheckingConnection) PulseCyan.copy(alpha = 0.5f) else PulseCyan
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Badges row (horizontal scrollable to avoid crushing)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Overall Status Pill
                val (statusColor, statusText) = when (state.overallStatus) {
                    satti.ibraheem.viewmodel.OverallConnectionStatus.SIMULATED -> Pair(PulseCyan, "Simulator (8ms)")
                    satti.ibraheem.viewmodel.OverallConnectionStatus.ONLINE -> Pair(PulseEmerald, "Connected (${state.primaryLatencyMs ?: 8}ms)")
                    satti.ibraheem.viewmodel.OverallConnectionStatus.PARTIAL -> Pair(PulseAmber, "Partial (${state.primaryLatencyMs ?: 0}ms)")
                    satti.ibraheem.viewmodel.OverallConnectionStatus.OFFLINE -> Pair(PulseRose, "Offline")
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(statusColor.copy(alpha = 0.18f))
                        .border(1.dp, statusColor.copy(alpha = 0.4f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = statusColor,
                                fontWeight = FontWeight.Bold
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Companion Pill
                val companionOnline = state.isCompanionOnline || state.isSimulatedMode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(PulseCardBgElevated)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (companionOnline) PulseEmerald else PulseRose)
                        )
                        Text(
                            text = "PC Agent",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (companionOnline) TextPrimaryDark else TextMutedDark,
                                fontSize = 10.sp
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // VLC Pill
                val vlcOnline = state.isVlcOnline || state.isSimulatedMode
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(PulseCardBgElevated)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (vlcOnline) PulseAmber else PulseRose)
                        )
                        Text(
                            text = "VLC",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (vlcOnline) TextPrimaryDark else TextMutedDark,
                                fontSize = 10.sp
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Security E2EE / Auth / Open LAN Badge
                if (profile?.isE2eeEnabled == true && profile.encryptionKey.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseEmerald.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = PulseEmerald, modifier = Modifier.size(10.dp))
                            Text("E2EE", color = PulseEmerald, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1, softWrap = false)
                        }
                    }
                } else if (profile?.authToken?.isNotBlank() == true) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseCyan.copy(alpha = 0.18f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text("AUTH", color = PulseCyan, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1, softWrap = false)
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(PulseEmerald.copy(alpha = 0.12f))
                            .padding(horizontal = 7.dp, vertical = 5.dp)
                    ) {
                        Text("OPEN LAN", color = PulseEmerald, fontWeight = FontWeight.Bold, fontSize = 9.sp, maxLines = 1, softWrap = false)
                    }
                }
            }

            // Wake-on-LAN quick action banner if target PC is offline and WOL is enabled for this profile
            if (!state.isCompanionOnline && !state.isSimulatedMode && profile?.isWolEnabled == true) {
                Spacer(modifier = Modifier.height(10.dp))
                FilledTonalButton(
                    onClick = onWakeOnLan,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseEmerald.copy(alpha = 0.2f),
                        contentColor = PulseEmerald
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth().testTag("wake_on_lan_button")
                ) {
                    Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Wake PC via Wake-on-LAN", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ShutdownTimerBanner(
    secondsRemaining: Int,
    onCancel: () -> Unit
) {
    val mins = secondsRemaining / 60
    val secs = secondsRemaining % 60
    val formattedTime = String.format("%02d:%02d", mins, secs)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shutdown_timer_banner"),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseRose.copy(alpha = 0.15f)),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseRose, PulseAmber)))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(PulseRose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "Shutdown Scheduled",
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = PulseRose
                        )
                    )
                    Text(
                        text = "Shutting down in $formattedTime",
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimaryDark
                        )
                    )
                }
            }

            Button(
                onClick = onCancel,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCardBgElevated,
                    contentColor = TextPrimaryDark
                ),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.testTag("cancel_shutdown_button")
            ) {
                Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Cancel", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun PowerControlGrid(
    onActionSelected: (PowerAction) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Big primary actions: Shutdown & Hibernate
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PowerActionButton(
                title = "Shutdown",
                subtitle = "Turn off PC safely",
                icon = Icons.Default.PowerSettingsNew,
                accentColor = PulseRose,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_shutdown_button"),
                onClick = { onActionSelected(PowerAction.SHUTDOWN) }
            )

            PowerActionButton(
                title = "Hibernate",
                subtitle = "Save session to disk",
                icon = Icons.Default.Bedtime,
                accentColor = PulseAmber,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_hibernate_button"),
                onClick = { onActionSelected(PowerAction.HIBERNATE) }
            )
        }

        // Secondary actions: Sleep, Restart, Lock
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CompactPowerButton(
                title = "Sleep",
                icon = Icons.Default.NightlightRound,
                accentColor = Color(0xFF818CF8),
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_sleep_button"),
                onClick = { onActionSelected(PowerAction.SLEEP) }
            )

            CompactPowerButton(
                title = "Restart",
                icon = Icons.Default.RestartAlt,
                accentColor = PulseCyan,
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_restart_button"),
                onClick = { onActionSelected(PowerAction.RESTART) }
            )

            CompactPowerButton(
                title = "Lock PC",
                icon = Icons.Default.Lock,
                accentColor = Color(0xFF94A3B8),
                modifier = Modifier
                    .weight(1f)
                    .testTag("power_lock_button"),
                onClick = { onActionSelected(PowerAction.LOCK) }
            )
        }
    }
}

@Composable
private fun PowerActionButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.5f), PulseBorder)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accentColor,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactPowerButton(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                ),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SystemVolumeCard(
    volume: Int,
    isMuted: Boolean,
    onVolumeChange: (Int) -> Unit,
    onStepVolume: (Int) -> Unit,
    onToggleMute: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("system_volume_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Volume Header Row with Readout and Mute
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (isMuted) PulseRose.copy(alpha = 0.2f) else PulseCyan.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                isMuted -> Icons.Default.VolumeOff
                                volume == 0 -> Icons.Default.VolumeMute
                                volume < 40 -> Icons.Default.VolumeDown
                                else -> Icons.Default.VolumeUp
                            },
                            contentDescription = "System Volume Icon",
                            tint = if (isMuted) PulseRose else PulseCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = if (isMuted) "MUTED" else "$volume%",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isMuted) PulseRose else TextPrimaryDark
                            )
                        )
                        Text(
                            text = "PC Master Volume",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                // Mute toggle button
                FilledTonalButton(
                    onClick = onToggleMute,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isMuted) PulseRose else PulseCardBgElevated,
                        contentColor = if (isMuted) Color.White else TextPrimaryDark
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("mute_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isMuted) "Unmute" else "Mute",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Volume Slider
            Slider(
                value = if (isMuted) 0f else volume.toFloat(),
                onValueChange = { onVolumeChange(it.toInt()) },
                valueRange = 0f..100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("system_volume_slider"),
                colors = SliderDefaults.colors(
                    thumbColor = PulseCyan,
                    activeTrackColor = PulseCyan,
                    inactiveTrackColor = PulseCardBgElevated
                )
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Steppers & Presets Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Stepper -5%
                VolumeStepChip(label = "-10%", onClick = { onStepVolume(-10) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "-5%", onClick = { onStepVolume(-5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+5%", onClick = { onStepVolume(5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+10%", onClick = { onStepVolume(10) }, modifier = Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Preset percentages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(0 to "0%", 25 to "25%", 50 to "50%", 75 to "75%", 100 to "100%").forEach { (targetVol, label) ->
                    val isSelected = !isMuted && volume == targetVol
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .clickable { onVolumeChange(targetVol) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isSelected) PulseCyan else TextMutedDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeStepChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(PulseCardBgElevated)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = TextSecondaryDark,
                fontWeight = FontWeight.Bold
            )
        )
    }
}

@Composable
private fun SystemMediaCard(
    onAction: (SystemMediaAction) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("system_media_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.35f), PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row: Icon, Title, Supported services pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(PulseCyan.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = "System Media Controls",
                            tint = PulseCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "Universal Media Remote",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Windows System-Wide Media Keys",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(PulseCardBgElevated)
                        .border(1.dp, PulseCyan.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "GLOBAL",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Transport Control Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Previous Track
                IconButton(
                    onClick = { onAction(SystemMediaAction.PREV_TRACK) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Previous Track",
                        tint = TextPrimaryDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Play / Pause (Hero button with both play and pause symbols)
                Button(
                    onClick = { onAction(SystemMediaAction.PLAY_PAUSE) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = Color.Black
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(62.dp)
                        .testTag("system_media_play_pause_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Play or Pause Media",
                            modifier = Modifier.size(22.dp)
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .width(1.dp)
                                .height(14.dp)
                                .background(Color.Black.copy(alpha = 0.35f))
                        )
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Next Track
                IconButton(
                    onClick = { onAction(SystemMediaAction.NEXT_TRACK) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next Track",
                        tint = TextPrimaryDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Stop Playback
                IconButton(
                    onClick = { onAction(SystemMediaAction.STOP) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = "Stop Playback",
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Service Compatibility Hint Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PulseCardBgElevated.copy(alpha = 0.5f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Controls Spotify, YouTube, Chrome, Apple Music, Tidal & PC Players",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextMutedDark,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DisplayBrightnessCard(
    brightness: Int,
    onBrightnessChange: (Int) -> Unit,
    onStepBrightness: (Int) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("display_brightness_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row with glowing Amber Sun Icon, Title, and Value readout
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(PulseAmber.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                brightness < 30 -> Icons.Default.BrightnessLow
                                brightness < 70 -> Icons.Default.BrightnessMedium
                                else -> Icons.Default.BrightnessHigh
                            },
                            contentDescription = "Display Brightness Icon",
                            tint = PulseAmber,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "$brightness%",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                color = PulseAmber
                            )
                        )
                        Text(
                            text = "Monitor Brightness",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                        )
                    }
                }

                // Quick Mode Dim / Max Toggle Button
                FilledTonalButton(
                    onClick = {
                        val next = if (brightness > 50) 25 else 100
                        onBrightnessChange(next)
                    },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseCardBgElevated,
                        contentColor = PulseAmber
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag("brightness_quick_toggle_button")
                ) {
                    Icon(
                        imageVector = if (brightness > 50) Icons.Default.BrightnessLow else Icons.Default.BrightnessHigh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (brightness > 50) "Dim (25%)" else "Max (100%)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Brightness Slider with sun endpoint icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.BrightnessLow,
                    contentDescription = "Min Brightness",
                    tint = TextMutedDark,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Slider(
                    value = brightness.toFloat(),
                    onValueChange = { onBrightnessChange(it.toInt()) },
                    valueRange = 0f..100f,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("brightness_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = PulseAmber,
                        activeTrackColor = PulseAmber,
                        inactiveTrackColor = PulseCardBgElevated
                    )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.BrightnessHigh,
                    contentDescription = "Max Brightness",
                    tint = PulseAmber,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Steppers Row (-10%, -5%, +5%, +10%)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VolumeStepChip(label = "-10%", onClick = { onStepBrightness(-10) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "-5%", onClick = { onStepBrightness(-5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+5%", onClick = { onStepBrightness(5) }, modifier = Modifier.weight(1f))
                VolumeStepChip(label = "+10%", onClick = { onStepBrightness(10) }, modifier = Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Quick Preset percentages
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to "Off",
                    25 to "25%",
                    50 to "50%",
                    75 to "75%",
                    100 to "100%"
                ).forEach { (targetVal, label) ->
                    val isSelected = brightness == targetVal
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBgElevated)
                            .clickable { onBrightnessChange(targetVal) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isSelected) PulseAmber else TextMutedDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VlcQuickPlayerCard(
    state: DeskPulseUiState,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekDelta: (Int) -> Unit,
    onOpenFullVlc: () -> Unit
) {
    val vlc = state.vlcStatus
    val isPlaying = vlc.state == PlaybackState.PLAYING

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vlc_quick_player_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseAmber.copy(alpha = 0.4f), PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Track header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Animated spinning disk or orange VLC cone indicator
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(PulseAmber, Color(0xFFD97706), PulseCardBgElevated))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = vlc.title.ifBlank { "No media playing" },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (vlc.artist.isNotBlank()) vlc.artist else if (vlc.album.isNotBlank()) vlc.album else "VLC Media Player",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onOpenFullVlc,
                    modifier = Modifier.testTag("open_full_vlc_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = "Open Full VLC Remote",
                        tint = PulseAmber
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Progress bar
            LinearProgressIndicator(
                progress = { vlc.positionPercent.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = PulseAmber,
                trackColor = PulseCardBgElevated
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${vlc.formattedTime} / ${vlc.formattedLength}",
                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
                )
                Text(
                    text = if (vlc.volumePercent > 100) "VLC Vol: ${vlc.volumePercent}% (BOOST)" else "VLC Vol: ${vlc.volumePercent}%",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (vlc.volumePercent > 100) PulseRose else PulseAmber,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Media control buttons row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Previous
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.testTag("vlc_previous_button")
                ) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Previous Track", tint = TextPrimaryDark)
                }

                // Jump -vlcSeekSeconds
                IconButton(
                    onClick = { onSeekDelta(-state.vlcSeekSeconds) },
                    modifier = Modifier.testTag("vlc_jump_back_button")
                ) {
                    SeekJumpIcon(
                        seconds = state.vlcSeekSeconds,
                        isForward = false,
                        tint = TextSecondaryDark,
                        size = 28.dp
                    )
                }

                // Play / Pause Main Button
                Button(
                    onClick = onTogglePlayPause,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseAmber,
                        contentColor = Color.Black
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("vlc_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(30.dp)
                    )
                }

                // Jump +vlcSeekSeconds
                IconButton(
                    onClick = { onSeekDelta(state.vlcSeekSeconds) },
                    modifier = Modifier.testTag("vlc_jump_forward_button")
                ) {
                    SeekJumpIcon(
                        seconds = state.vlcSeekSeconds,
                        isForward = true,
                        tint = TextSecondaryDark,
                        size = 28.dp
                    )
                }

                // Next
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.testTag("vlc_next_button")
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next Track", tint = TextPrimaryDark)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String,
    isLocked: Boolean = false,
    dragHandle: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.2.sp
                    )
                )
                if (isLocked) {
                    // Explicit visual affordance reinforcing that power controls are locked in place
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = PulseCardBgElevated,
                        border = BorderStroke(1.dp, PulseBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "Locked section",
                                tint = TextMutedDark,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "LOCKED",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextMutedDark,
                                    letterSpacing = 0.5.sp
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
            )
        }

        if (dragHandle != null) {
            dragHandle()
        }
    }
}

@Composable
private fun ReorderDragHandle(
    element: DashboardControlElement,
    isFirst: Boolean,
    isLast: Boolean,
    isBeingDragged: Boolean,
    onStartDrag: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onEndDrag: () -> Unit,
    onCancelDrag: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onResetOrder: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    Box {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (isBeingDragged) PulseCyan else PulseCardBgElevated,
            border = BorderStroke(
                1.dp,
                if (isBeingDragged) PulseCyan else PulseBorder
            ),
            modifier = Modifier
                .size(36.dp)
                .pointerInput(element.id) {
                    detectDragGestures(
                        onDragStart = { onStartDrag() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.y)
                        },
                        onDragEnd = { onEndDrag() },
                        onDragCancel = { onCancelDrag() }
                    )
                }
                .clickable { showMenu = true }
                .testTag("drag_handle_${element.id}")
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            ) {
                Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = "Drag to reorder ${element.title}",
                    tint = if (isBeingDragged) Color.Black else PulseCyan,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            modifier = Modifier.background(PulseCardBgElevated)
        ) {
            if (!isFirst) {
                DropdownMenuItem(
                    text = { Text("Move Up", color = TextPrimaryDark) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowUp,
                            contentDescription = null,
                            tint = PulseCyan
                        )
                    },
                    onClick = {
                        onMoveUp()
                        showMenu = false
                    }
                )
            }
            if (!isLast) {
                DropdownMenuItem(
                    text = { Text("Move Down", color = TextPrimaryDark) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = null,
                            tint = PulseCyan
                        )
                    },
                    onClick = {
                        onMoveDown()
                        showMenu = false
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Reset Order", color = TextSecondaryDark) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = null,
                        tint = TextSecondaryDark
                    )
                },
                onClick = {
                    onResetOrder()
                    showMenu = false
                }
            )
        }
    }
}

@Composable
private fun DropIndicatorLine(
    label: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            PulseCyan.copy(alpha = 0.5f),
                            PulseCyan,
                            PulseCyan.copy(alpha = 0.5f),
                            Color.Transparent
                        )
                    )
                )
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = PulseCyan,
            shadowElevation = 6.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DragIndicator,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = Color.Black,
                        fontWeight = FontWeight.Black,
                        fontSize = 9.sp,
                        letterSpacing = 0.8.sp
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
