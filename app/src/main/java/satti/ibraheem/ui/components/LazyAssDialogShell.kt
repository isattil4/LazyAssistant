package satti.ibraheem.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

/**
 * Shared edge-to-edge safe-area dialog frame that guarantees dialogs remain within status bar,
 * cutout, navigation bar, and IME bounds while preserving the caller's [LocalDensity].
 */
@Composable
internal fun LazyAssSafeDialogFrame(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 6.dp,
    expandInCompactHeight: Boolean = false,
    content: @Composable (isCompactHeight: Boolean, safeMaxHeight: Dp, contentPadding: Dp) -> Unit
) {
    val callerDensity = LocalDensity.current
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogSizing.UnconstrainedWidthProperties
    ) {
        CompositionLocalProvider(LocalDensity provides callerDensity) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = DialogSizing.HorizontalMargin, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                val safeMaxHeight = maxHeight
                val isCompactHeight = safeMaxHeight < DialogSizing.CompactHeightThreshold
                val dialogMaxWidth = if (expandInCompactHeight && isCompactHeight) {
                    DialogSizing.WideMaxWidth
                } else {
                    DialogSizing.StandardMaxWidth
                }
                val contentPadding = if (isCompactHeight) 16.dp else 24.dp

                Surface(
                    modifier = modifier
                        .widthIn(max = dialogMaxWidth)
                        .fillMaxWidth(),
                    shape = shape,
                    color = containerColor,
                    tonalElevation = tonalElevation
                ) {
                    content(isCompactHeight, safeMaxHeight, contentPadding)
                }
            }
        }
    }
}

/**
 * Reusable dialog shell with pinned header and footer slots surrounding a scrollable body so
 * tall forms and compact landscape screens never clip action buttons or titles off-screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LazyAssDialogShell(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 6.dp,
    expandInCompactHeight: Boolean = false,
    title: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    confirmButton: (@Composable () -> Unit)? = null,
    content: @Composable (isCompactHeight: Boolean, safeMaxHeight: Dp) -> Unit
) {
    LazyAssSafeDialogFrame(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        shape = shape,
        containerColor = containerColor,
        tonalElevation = tonalElevation,
        expandInCompactHeight = expandInCompactHeight
    ) { isCompactHeight, safeMaxHeight, contentPadding ->
        val sectionGap = if (isCompactHeight) 10.dp else 16.dp
        val footerGap = if (isCompactHeight) 12.dp else 20.dp

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding)
        ) {
            if (title != null) {
                title()
                Spacer(modifier = Modifier.height(sectionGap))
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                content(isCompactHeight, safeMaxHeight)
            }

            if (dismissButton != null || confirmButton != null) {
                Spacer(modifier = Modifier.height(footerGap))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    dismissButton?.invoke()
                    confirmButton?.invoke()
                }
            }
        }
    }
}
