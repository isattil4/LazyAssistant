package satti.ibraheem.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Arranges equal-importance items (e.g. preset chips, steppers, tabs) in a single balanced row
 * whenever every item's intrinsic width fits inside its equal column slot. If any item overflows
 * (for example under Android Display Size scaling or elevated fontScale), it smoothly splits into
 * the fewest balanced rows (such as 3+3, 3+2, or 2+2) where every chip keeps its full text.
 */
@Composable
fun AdaptiveChipGrid(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 6.dp,
    verticalSpacing: Dp = 6.dp,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        if (measurables.isEmpty()) {
            return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        }

        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()

        if (!constraints.hasBoundedWidth) {
            val childConstraints = Constraints(minHeight = constraints.minHeight)
            val placeables = measurables.map { it.measure(childConstraints) }
            val totalWidth = placeables.sumOf { it.width } + hGap * (placeables.size - 1).coerceAtLeast(0)
            val totalHeight = placeables.maxOf { it.height }.coerceAtLeast(constraints.minHeight)
            return@Layout layout(
                width = totalWidth.coerceAtLeast(constraints.minWidth),
                height = totalHeight
            ) {
                var x = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(x, (totalHeight - placeable.height) / 2)
                    x += placeable.width + hGap
                }
            }
        }

        val maxWidth = constraints.maxWidth
        val n = measurables.size
        val intrinsicWidths = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }

        var chosenCols = 1
        for (rowCount in 1..n) {
            val candidateCols = (n + rowCount - 1) / rowCount
            var start = 0
            var allChunksFit = true
            while (start < n) {
                val end = (start + candidateCols).coerceAtMost(n)
                val count = end - start
                val available = (maxWidth - hGap * (count - 1)).coerceAtLeast(0)
                val baseWidth = available / count
                for (i in start until end) {
                    if (intrinsicWidths[i] > baseWidth) {
                        allChunksFit = false
                        break
                    }
                }
                if (!allChunksFit) break
                start = end
            }
            if (allChunksFit) {
                chosenCols = candidateCols
                break
            }
        }

        val rows = mutableListOf<List<Placeable>>()
        var start = 0
        while (start < n) {
            val end = (start + chosenCols).coerceAtMost(n)
            val count = end - start
            val available = (maxWidth - hGap * (count - 1)).coerceAtLeast(0)
            val baseWidth = available / count
            val remainder = available % count
            val itemWidths = IntArray(count) { idx ->
                baseWidth + if (idx < remainder) 1 else 0
            }
            val rowMinHeight = itemWidths.indices.maxOf { idx ->
                measurables[start + idx].minIntrinsicHeight(itemWidths[idx])
            }
            val rowPlaceables = itemWidths.indices.map { idx ->
                val w = itemWidths[idx]
                measurables[start + idx].measure(
                    Constraints(
                        minWidth = w,
                        maxWidth = w,
                        minHeight = rowMinHeight
                    )
                )
            }
            rows.add(rowPlaceables)
            start = end
        }

        val rowHeights = rows.map { row -> row.maxOf { it.height } }
        val totalHeight = (rowHeights.sum() + vGap * (rows.size - 1).coerceAtLeast(0))
            .coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(width = maxWidth, height = totalHeight) {
            var y = 0
            rows.forEachIndexed { rowIdx, row ->
                val rowHeight = rowHeights[rowIdx]
                var x = 0
                row.forEach { placeable ->
                    placeable.placeRelative(x, y + (rowHeight - placeable.height) / 2)
                    x += placeable.width + hGap
                }
                y += rowHeight + vGap
            }
        }
    }
}

/**
 * Places children in a weighted single-line row whenever each child's intrinsic width fits inside
 * its weighted slot; otherwise stacks children full-width vertically.
 */
@Composable
fun AdaptiveWeightedRow(
    weights: List<Float>,
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 8.dp,
    verticalSpacing: Dp = 8.dp,
    useMinIntrinsic: Boolean = false,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        if (measurables.isEmpty()) {
            return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        }

        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()
        val n = measurables.size

        if (!constraints.hasBoundedWidth) {
            val placeables = measurables.map { it.measure(Constraints(minHeight = constraints.minHeight)) }
            val totalWidth = placeables.sumOf { it.width } + hGap * (n - 1).coerceAtLeast(0)
            val rowHeight = placeables.maxOf { it.height }.coerceAtLeast(constraints.minHeight)
            return@Layout layout(
                width = totalWidth.coerceAtLeast(constraints.minWidth),
                height = rowHeight
            ) {
                var x = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(x, (rowHeight - placeable.height) / 2)
                    x += placeable.width + hGap
                }
            }
        }

        val maxWidth = constraints.maxWidth
        if (n == 1) {
            val placeable = measurables[0].measure(
                Constraints(minWidth = maxWidth, maxWidth = maxWidth, minHeight = constraints.minHeight)
            )
            return@Layout layout(maxWidth, placeable.height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
                placeable.placeRelative(0, 0)
            }
        }

        val effectiveWeights = FloatArray(n) { idx ->
            weights.getOrElse(idx) { 1f }.coerceAtLeast(0.01f)
        }
        val totalWeight = effectiveWeights.sum()
        val available = (maxWidth - hGap * (n - 1)).coerceAtLeast(0)
        val slotWidths = IntArray(n)
        var allocated = 0
        for (i in 0 until n) {
            if (i == n - 1) {
                slotWidths[i] = (available - allocated).coerceAtLeast(0)
            } else {
                val w = (available * (effectiveWeights[i] / totalWeight)).toInt()
                slotWidths[i] = w
                allocated += w
            }
        }

        val intrinsicWidths = IntArray(n) { idx ->
            if (useMinIntrinsic) {
                measurables[idx].minIntrinsicWidth(Constraints.Infinity)
            } else {
                measurables[idx].maxIntrinsicWidth(Constraints.Infinity)
            }
        }

        val fitsSingleRow = available > 0 && (0 until n).all { idx ->
            intrinsicWidths[idx] <= slotWidths[idx]
        }

        if (fitsSingleRow) {
            val rowMinHeight = (0 until n).maxOf { idx ->
                measurables[idx].minIntrinsicHeight(slotWidths[idx])
            }
            val placeables = measurables.mapIndexed { idx, measurable ->
                val w = slotWidths[idx]
                measurable.measure(Constraints(minWidth = w, maxWidth = w, minHeight = rowMinHeight))
            }
            val rowHeight = placeables.maxOf { it.height }
                .coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(maxWidth, rowHeight) {
                var x = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(x, (rowHeight - placeable.height) / 2)
                    x += placeable.width + hGap
                }
            }
        } else {
            val placeables = measurables.map { measurable ->
                measurable.measure(Constraints(minWidth = maxWidth, maxWidth = maxWidth))
            }
            val totalHeight = (placeables.sumOf { it.height } + vGap * (n - 1))
                .coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(maxWidth, totalHeight) {
                var y = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + vGap
                }
            }
        }
    }
}

/**
 * Places a primary item and a trailing item on a single SpaceBetween row when they fit together,
 * or stacks the trailing item cleanly underneath if the container is too narrow or text scales up.
 * Pass [minPrimaryWidth] when the primary item is multi-line wrapping text so it only stacks
 * when the remaining space drops below [minPrimaryWidth].
 */
@Composable
fun AdaptiveOverflowPair(
    modifier: Modifier = Modifier,
    horizontalSpacing: Dp = 8.dp,
    verticalSpacing: Dp = 6.dp,
    stackEndAligned: Boolean = false,
    minPrimaryWidth: Dp? = null,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        if (measurables.isEmpty()) {
            return@Layout layout(constraints.minWidth, constraints.minHeight) {}
        }
        val hGap = horizontalSpacing.roundToPx()
        val vGap = verticalSpacing.roundToPx()

        if (measurables.size == 1) {
            val p = measurables[0].measure(constraints)
            return@Layout layout(p.width.coerceAtLeast(constraints.minWidth), p.height) {
                p.placeRelative(0, 0)
            }
        }

        if (!constraints.hasBoundedWidth) {
            val p0 = measurables[0].measure(Constraints(minHeight = constraints.minHeight))
            val p1 = measurables[1].measure(Constraints(minHeight = constraints.minHeight))
            val width = (p0.width + hGap + p1.width).coerceAtLeast(constraints.minWidth)
            val height = maxOf(p0.height, p1.height).coerceAtLeast(constraints.minHeight)
            return@Layout layout(width, height) {
                p0.placeRelative(0, (height - p0.height) / 2)
                p1.placeRelative(p0.width + hGap, (height - p1.height) / 2)
            }
        }

        val maxWidth = constraints.maxWidth
        val w0 = measurables[0].maxIntrinsicWidth(Constraints.Infinity)
        val w1 = measurables[1].maxIntrinsicWidth(Constraints.Infinity)
        val fitsInline = if (minPrimaryWidth != null) {
            maxWidth - hGap - w1 >= minPrimaryWidth.roundToPx()
        } else {
            w0 + hGap + w1 <= maxWidth
        }

        if (fitsInline) {
            val p1 = measurables[1].measure(Constraints(maxWidth = (maxWidth - hGap).coerceAtLeast(0)))
            val primaryMax = (maxWidth - hGap - p1.width).coerceAtLeast(0)
            val p0 = measurables[0].measure(Constraints(maxWidth = primaryMax))
            val height = maxOf(p0.height, p1.height).coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(maxWidth, height) {
                p0.placeRelative(0, (height - p0.height) / 2)
                p1.placeRelative((maxWidth - p1.width).coerceAtLeast(0), (height - p1.height) / 2)
            }
        } else {
            val p0 = measurables[0].measure(Constraints(minWidth = maxWidth, maxWidth = maxWidth))
            val p1 = measurables[1].measure(Constraints(maxWidth = maxWidth))
            val height = (p0.height + vGap + p1.height).coerceIn(constraints.minHeight, constraints.maxHeight)
            layout(maxWidth, height) {
                p0.placeRelative(0, 0)
                val x1 = if (stackEndAligned) (maxWidth - p1.width).coerceAtLeast(0) else 0
                p1.placeRelative(x1, p0.height + vGap)
            }
        }
    }
}
