package satti.ibraheem.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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

    val UnconstrainedWidthProperties = DialogProperties(
        usePlatformDefaultWidth = false
    )
}

internal fun Modifier.standardDialogWidth(): Modifier =
    this
        .padding(horizontal = DialogSizing.HorizontalMargin, vertical = 16.dp)
        .widthIn(max = DialogSizing.StandardMaxWidth)
        .fillMaxWidth()

internal fun Modifier.wideDialogWidth(): Modifier =
    this
        .widthIn(max = DialogSizing.WideMaxWidth)
        .fillMaxWidth()
