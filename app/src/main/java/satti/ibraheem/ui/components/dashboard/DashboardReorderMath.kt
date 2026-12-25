package satti.ibraheem.ui.components.dashboard

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.abs
import kotlin.math.hypot
import satti.ibraheem.model.DashboardControlElement

internal fun computeDropIndex(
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
