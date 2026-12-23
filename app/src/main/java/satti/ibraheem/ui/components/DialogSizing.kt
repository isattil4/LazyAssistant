package satti.ibraheem.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

internal object DialogSizing {
    val StandardMaxWidth: Dp = 440.dp
    val WideMaxWidth: Dp = 560.dp
    val SheetMaxWidth: Dp = 640.dp
    val HorizontalMargin: Dp = 24.dp
    val VerticalMargin: Dp = 16.dp
    val CompactHeightThreshold: Dp = 480.dp

    val UnconstrainedWidthProperties = DialogProperties(
        usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false
    )
}

internal fun Modifier.standardDialogWidth(): Modifier =
    this
        .safeDrawingPadding()
        .padding(horizontal = DialogSizing.HorizontalMargin, vertical = DialogSizing.VerticalMargin)
        .widthIn(max = DialogSizing.StandardMaxWidth)
        .fillMaxWidth()

internal fun Modifier.wideDialogWidth(): Modifier =
    this
        .safeDrawingPadding()
        .widthIn(max = DialogSizing.WideMaxWidth)
        .fillMaxWidth()

