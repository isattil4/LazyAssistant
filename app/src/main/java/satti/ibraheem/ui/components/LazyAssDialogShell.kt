package satti.ibraheem.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val OverlayScrimColor = Color.Black.copy(alpha = 0.62f)

/**
 * Animated full-screen backdrop host for in-Activity overlays. Fades the dimmed scrim across the
 * entire Activity window while passing a subtle scale animation modifier to the card content.
 */
@Composable
internal fun LazyAssOverlayVisibilityHost(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable (cardModifier: Modifier) -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(140))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(OverlayScrimColor)
                    .pointerInput(onDismissRequest) {
                        detectTapGestures { onDismissRequest() }
                    }
                    .testTag("in_window_overlay_scrim")
            )
            val cardTransitionModifier = Modifier.animateEnterExit(
                enter = scaleIn(
                    initialScale = 0.95f,
                    animationSpec = tween(220, easing = FastOutSlowInEasing)
                ),
                exit = scaleOut(
                    targetScale = 0.96f,
                    animationSpec = tween(160, easing = FastOutLinearInEasing)
                )
            )
            content(cardTransitionModifier)
        }
    }
}

/**
 * True in-Activity overlay frame rendered inside the main window so `y = 0` and
 * [safeDrawingPadding] always match the real status bar, gesture bar, cutout, and IME bounds
 * on every Android version and OEM skin.
 */
@Composable
internal fun LazyAssInWindowOverlayFrame(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    drawScrim: Boolean = true,
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 6.dp,
    border: BorderStroke? = null,
    expandInCompactHeight: Boolean = false,
    alwaysWide: Boolean = false,
    content: @Composable (isCompactHeight: Boolean, safeMaxHeight: Dp, contentPadding: Dp) -> Unit
) {
    BackHandler(onBack = onDismissRequest)

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        if (drawScrim) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(OverlayScrimColor)
                    .pointerInput(onDismissRequest) {
                        detectTapGestures { onDismissRequest() }
                    }
                    .testTag("in_window_overlay_scrim")
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = DialogSizing.HorizontalMargin, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val safeMaxHeight = maxHeight
            val isCompactHeight = safeMaxHeight < DialogSizing.CompactHeightThreshold
            val dialogMaxWidth = if (alwaysWide || (expandInCompactHeight && isCompactHeight)) {
                DialogSizing.WideMaxWidth
            } else {
                DialogSizing.StandardMaxWidth
            }
            val contentPadding = if (isCompactHeight) 14.dp else 18.dp

            Surface(
                modifier = cardModifier
                    .then(modifier)
                    .widthIn(max = dialogMaxWidth)
                    .heightIn(max = safeMaxHeight)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures { /* Absorb taps inside card */ }
                    },
                shape = shape,
                color = containerColor,
                tonalElevation = tonalElevation,
                border = border
            ) {
                content(isCompactHeight, safeMaxHeight, contentPadding)
            }
        }
    }
}

/**
 * In-Activity overlay shell with pinned header and footer around a scrollable single-column body
 * and tighter vertical spacing.
 */
@Composable
internal fun LazyAssInWindowOverlayShell(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    cardModifier: Modifier = Modifier,
    drawScrim: Boolean = true,
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 6.dp,
    border: BorderStroke? = null,
    expandInCompactHeight: Boolean = false,
    alwaysWide: Boolean = false,
    title: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    confirmButton: (@Composable () -> Unit)? = null,
    content: @Composable (isCompactHeight: Boolean, safeMaxHeight: Dp) -> Unit
) {
    LazyAssInWindowOverlayFrame(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        cardModifier = cardModifier,
        drawScrim = drawScrim,
        shape = shape,
        containerColor = containerColor,
        tonalElevation = tonalElevation,
        border = border,
        expandInCompactHeight = expandInCompactHeight,
        alwaysWide = alwaysWide
    ) { isCompactHeight, safeMaxHeight, contentPadding ->
        LazyAssPinnedShellContent(
            isCompactHeight = isCompactHeight,
            safeMaxHeight = safeMaxHeight,
            contentPadding = contentPadding,
            tightSpacing = true,
            title = title,
            dismissButton = dismissButton,
            confirmButton = confirmButton,
            content = content
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LazyAssPinnedShellContent(
    isCompactHeight: Boolean,
    safeMaxHeight: Dp,
    contentPadding: Dp,
    tightSpacing: Boolean,
    title: (@Composable () -> Unit)?,
    dismissButton: (@Composable () -> Unit)?,
    confirmButton: (@Composable () -> Unit)?,
    content: @Composable (isCompactHeight: Boolean, safeMaxHeight: Dp) -> Unit
) {
    val sectionGap = if (tightSpacing) {
        if (isCompactHeight) 8.dp else 12.dp
    } else {
        if (isCompactHeight) 10.dp else 16.dp
    }
    val footerGap = if (tightSpacing) {
        if (isCompactHeight) 10.dp else 14.dp
    } else {
        if (isCompactHeight) 12.dp else 20.dp
    }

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
