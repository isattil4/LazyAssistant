package satti.ibraheem.ui.components.dashboard

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import satti.ibraheem.R
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun DashboardControlsToolbar(
    canEditLayout: Boolean,
    isEditLayoutMode: Boolean,
    onResetOrder: () -> Unit,
    onToggleEditLayout: () -> Unit
) {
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
        if (canEditLayout) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isEditLayoutMode) {
                    TextButton(
                        onClick = onResetOrder,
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
                    onClick = onToggleEditLayout,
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

internal fun LazyListScope.dashboardControlItems(
    useTwoColumns: Boolean,
    controlList: List<DashboardControlElement>,
    controlRows: List<List<DashboardControlElement>>,
    state: LazyAssUiState,
    actions: DashboardActions,
    isEditLayoutMode: Boolean,
    draggedElement: DashboardControlElement?,
    dragIndex: Int,
    dragOffsetY: Float,
    targetDropIndex: Int,
    itemHeights: MutableMap<DashboardControlElement, Int>,
    density: Density,
    onStartDrag: (DashboardControlElement, Int) -> Unit,
    onDragDelta: (Float) -> Unit,
    onEndDrag: () -> Unit,
    onCancelDrag: () -> Unit
) {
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
        return
    }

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
                                onStartDrag = { onStartDrag(element, index) },
                                onDragDelta = onDragDelta,
                                onEndDrag = onEndDrag,
                                onCancelDrag = onCancelDrag,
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
