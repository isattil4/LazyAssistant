package satti.ibraheem.ui.components.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import satti.ibraheem.R
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun SectionHeader(
    title: String,
    subtitle: String,
    isLocked: Boolean = false,
    slotNumber: Int? = null,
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
                if (slotNumber != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = PulseCyan.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.45f)),
                        modifier = Modifier.testTag("slot_badge_$slotNumber")
                    ) {
                        Text(
                            text = stringResource(R.string.dashboard_slot_badge, slotNumber),
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseCyan,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 10.sp
                            ),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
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
fun ReorderDragHandle(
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
    onResetOrder: () -> Unit,
    isTwoColumnGrid: Boolean = false,
    onDragOffset: (Offset) -> Unit = {}
) {
    var showMenu by remember { mutableStateOf(false) }
    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val earlierIcon = if (isTwoColumnGrid) {
        Icons.AutoMirrored.Filled.KeyboardArrowLeft
    } else {
        Icons.Default.KeyboardArrowUp
    }
    val laterIcon = if (isTwoColumnGrid) {
        Icons.AutoMirrored.Filled.KeyboardArrowRight
    } else {
        Icons.Default.KeyboardArrowDown
    }
    val earlierCd = stringResource(
        if (isTwoColumnGrid) R.string.dashboard_move_earlier_cd else R.string.dashboard_move_up_cd,
        element.title
    )
    val laterCd = stringResource(
        if (isTwoColumnGrid) R.string.dashboard_move_later_cd else R.string.dashboard_move_down_cd,
        element.title
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IconButton(
            onClick = onMoveUp,
            enabled = !isFirst,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("move_up_${element.id}")
        ) {
            Icon(
                imageVector = earlierIcon,
                contentDescription = earlierCd,
                tint = if (!isFirst) PulseCyan else TextMutedDark.copy(alpha = 0.4f),
                modifier = Modifier.size(20.dp)
            )
        }
        IconButton(
            onClick = onMoveDown,
            enabled = !isLast,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("move_down_${element.id}")
        ) {
            Icon(
                imageVector = laterIcon,
                contentDescription = laterCd,
                tint = if (!isLast) PulseCyan else TextMutedDark.copy(alpha = 0.4f),
                modifier = Modifier.size(20.dp)
            )
        }
        Box {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isBeingDragged) PulseCyan else PulseCardBgElevated,
                border = BorderStroke(
                    1.dp,
                    if (isBeingDragged) PulseCyan else PulseBorder
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(40.dp)
                    .onGloballyPositioned { handleCoords = it }
                    .pointerInput(element.id) {
                        var dragStartRoot: Offset? = null
                        var fallbackOffset = Offset.Zero
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                val coords = handleCoords
                                dragStartRoot = if (coords != null && coords.isAttached) {
                                    coords.localToRoot(startOffset)
                                } else {
                                    null
                                }
                                fallbackOffset = Offset.Zero
                                onStartDrag()
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val coords = handleCoords
                                val startRoot = dragStartRoot
                                val totalOffset = if (coords != null && coords.isAttached && startRoot != null) {
                                    coords.localToRoot(change.position) - startRoot
                                } else {
                                    fallbackOffset += dragAmount
                                    fallbackOffset
                                }
                                onDragOffset(totalOffset)
                                onDragDelta(dragAmount.y)
                            },
                            onDragEnd = {
                                dragStartRoot = null
                                onEndDrag()
                            },
                            onDragCancel = {
                                dragStartRoot = null
                                onCancelDrag()
                            }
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
                        tint = if (isBeingDragged) PulseOnCyan else PulseCyan,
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
                        text = {
                            Text(
                                text = if (isTwoColumnGrid) stringResource(R.string.dashboard_move_earlier_menu) else "Move Up",
                                color = TextPrimaryDark
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = earlierIcon,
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
                        text = {
                            Text(
                                text = if (isTwoColumnGrid) stringResource(R.string.dashboard_move_later_menu) else "Move Down",
                                color = TextPrimaryDark
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = laterIcon,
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
}

@Composable
fun DropIndicatorLine(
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
            border = BorderStroke(1.dp, PulseOnCyan.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.DragIndicator,
                    contentDescription = null,
                    tint = PulseOnCyan,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseOnCyan,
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

@Composable
internal fun DashboardControlCard(
    element: DashboardControlElement,
    state: satti.ibraheem.viewmodel.LazyAssUiState,
    actions: satti.ibraheem.ui.actions.DashboardActions
) {
    when (element) {
        DashboardControlElement.SYSTEM_VOLUME -> {
            SystemVolumeCard(
                volume = state.systemAudio.volume,
                isMuted = state.systemAudio.isMuted,
                onVolumeChange = actions.onSetVolume,
                onStepVolume = actions.onStepVolume,
                onToggleMute = actions.onToggleMute,
                isCompanionOnline = state.isCompanionOnline
            )
        }

        DashboardControlElement.UNIVERSAL_MEDIA -> {
            SystemMediaCard(
                onAction = actions.onSystemMediaAction,
                isCompanionOnline = state.isCompanionOnline
            )
        }

        DashboardControlElement.DISPLAY_BRIGHTNESS -> {
            DisplayBrightnessCard(
                brightnessState = state.displayBrightnessState,
                onBrightnessChange = actions.onSetBrightness,
                onStepBrightness = actions.onStepBrightness,
                onSelectMonitor = actions.onSelectBrightnessMonitor,
                isCompanionOnline = state.isCompanionOnline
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
                onResumePlayback = actions.onVlcResumePlayback,
                onDismissResumePrompt = actions.onVlcDismissResumePrompt,
                onPlayNextEpisode = actions.onVlcPlayNextEpisode,
                onOpenFullVlc = actions.onNavigateToVlc
            )
        }
    }
}

internal fun computeDropIndex(
    controlList: List<DashboardControlElement>,
    fromIndex: Int,
    dragOffsetY: Float,
    itemHeights: Map<DashboardControlElement, Int>,
    spacingPx: Float,
    defaultHeightPx: Float
): Int {
    if (kotlin.math.abs(dragOffsetY) < 12f) return fromIndex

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

internal fun computeTwoColumnDropIndex(
    controlList: List<DashboardControlElement>,
    fromIndex: Int,
    dragOffset: Offset,
    slotBounds: Map<DashboardControlElement, Rect>
): Int {
    if (fromIndex !in controlList.indices) return fromIndex
    if (hypot(dragOffset.x, dragOffset.y) < 12f) return fromIndex

    val fromRect = slotBounds[controlList[fromIndex]] ?: return fromIndex
    val draggedCenter = fromRect.center + dragOffset

    controlList.forEachIndexed { index, element ->
        val bounds = slotBounds[element]
        if (bounds != null && bounds.contains(draggedCenter)) {
            return index
        }
    }

    var bestIndex = fromIndex
    var bestDistSq = Float.MAX_VALUE
    controlList.forEachIndexed { index, element ->
        val bounds = slotBounds[element] ?: return@forEachIndexed
        val dx = draggedCenter.x - bounds.center.x
        val dy = draggedCenter.y - bounds.center.y
        val distSq = dx * dx + dy * dy
        if (distSq < bestDistSq) {
            bestDistSq = distSq
            bestIndex = index
        }
    }
    return bestIndex.coerceIn(0, controlList.size - 1)
}
