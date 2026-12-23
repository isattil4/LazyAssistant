package satti.ibraheem.ui.components

import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

private fun readHostSafeDrawingInsetsPx(view: View): Insets {
    val rootInsets = ViewCompat.getRootWindowInsets(view) ?: return Insets.NONE
    return rootInsets.getInsets(
        WindowInsetsCompat.Type.systemBars() or
            WindowInsetsCompat.Type.displayCutout() or
            WindowInsetsCompat.Type.ime()
    )
}

internal fun mergeSafeDrawingPadding(
    hostPadding: PaddingValues,
    dialogPadding: PaddingValues,
    layoutDirection: LayoutDirection
): PaddingValues = PaddingValues(
    start = maxOf(
        hostPadding.calculateStartPadding(layoutDirection),
        dialogPadding.calculateStartPadding(layoutDirection)
    ),
    top = maxOf(
        hostPadding.calculateTopPadding(),
        dialogPadding.calculateTopPadding()
    ),
    end = maxOf(
        hostPadding.calculateEndPadding(layoutDirection),
        dialogPadding.calculateEndPadding(layoutDirection)
    ),
    bottom = maxOf(
        hostPadding.calculateBottomPadding(),
        dialogPadding.calculateBottomPadding()
    )
)

@Composable
private fun rememberHostSafeDrawingPadding(): PaddingValues {
    val hostView = LocalView.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var insetsPx by remember(hostView) { mutableStateOf(readHostSafeDrawingInsetsPx(hostView)) }

    DisposableEffect(hostView) {
        val rootView = hostView.rootView
        fun refreshInsets() {
            val latest = readHostSafeDrawingInsetsPx(hostView)
            if (latest != insetsPx) {
                insetsPx = latest
            }
        }
        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            refreshInsets()
        }
        rootView.addOnLayoutChangeListener(layoutListener)
        refreshInsets()
        onDispose {
            rootView.removeOnLayoutChangeListener(layoutListener)
        }
    }

    return remember(insetsPx, density, layoutDirection) {
        with(density) {
            val startPx = if (layoutDirection == LayoutDirection.Ltr) insetsPx.left else insetsPx.right
            val endPx = if (layoutDirection == LayoutDirection.Ltr) insetsPx.right else insetsPx.left
            PaddingValues(
                start = startPx.toDp(),
                top = insetsPx.top.toDp(),
                end = endPx.toDp(),
                bottom = insetsPx.bottom.toDp()
            )
        }
    }
}

/**
 * Shared edge-to-edge safe-area dialog frame that guarantees dialogs remain within status bar,
 * cutout, navigation bar, and IME bounds while preserving the caller's [LocalDensity].
 *
 * When [strictSafeBounds] is enabled, unconsumed safe-drawing insets are captured from the host
 * Activity's root window outside [Dialog] and merged with the dialog's own insets so nested
 * `Scaffold` hosts and OEM `Dialog` windows never drop status-bar or gesture-bar padding.
 */
@Composable
internal fun LazyAssSafeDialogFrame(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 6.dp,
    expandInCompactHeight: Boolean = false,
    strictSafeBounds: Boolean = false,
    content: @Composable (isCompactHeight: Boolean, safeMaxHeight: Dp, contentPadding: Dp) -> Unit
) {
    val callerDensity = LocalDensity.current
    val hostSafePadding = if (strictSafeBounds) rememberHostSafeDrawingPadding() else PaddingValues(0.dp)
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogSizing.UnconstrainedWidthProperties
    ) {
        if (strictSafeBounds) {
            val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
            LaunchedEffect(dialogWindow) {
                dialogWindow?.let { window ->
                    val attrs = window.attributes
                    var attrsChanged = false

                    if (attrs.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                        attrs.height != ViewGroup.LayoutParams.MATCH_PARENT
                    ) {
                        attrs.width = ViewGroup.LayoutParams.MATCH_PARENT
                        attrs.height = ViewGroup.LayoutParams.MATCH_PARENT
                        attrsChanged = true
                    }
                    if (attrs.gravity != Gravity.CENTER) {
                        attrs.gravity = Gravity.CENTER
                        attrsChanged = true
                    }
                    @Suppress("DEPRECATION")
                    val targetSoftInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    if (attrs.softInputMode != targetSoftInputMode) {
                        attrs.softInputMode = targetSoftInputMode
                        attrsChanged = true
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val targetCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        } else {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                        if (attrs.layoutInDisplayCutoutMode != targetCutoutMode) {
                            attrs.layoutInDisplayCutoutMode = targetCutoutMode
                            attrsChanged = true
                        }
                    }

                    if (attrsChanged) {
                        window.attributes = attrs
                    }
                }
            }
        }

        CompositionLocalProvider(LocalDensity provides callerDensity) {
            val frameContent: @Composable () -> Unit = {
                val safeAreaModifier = if (strictSafeBounds) {
                    val layoutDirection = LocalLayoutDirection.current
                    val dialogSafePadding = WindowInsets.safeDrawing.asPaddingValues()
                    Modifier
                        .fillMaxSize()
                        .padding(mergeSafeDrawingPadding(hostSafePadding, dialogSafePadding, layoutDirection))
                } else {
                    Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                }
                BoxWithConstraints(
                    modifier = safeAreaModifier,
                    contentAlignment = Alignment.Center
                ) {
                    val rawSafeMaxHeight = maxHeight
                    val isCompactHeight = rawSafeMaxHeight < DialogSizing.CompactHeightThreshold
                    val outerTopMargin = if (strictSafeBounds) {
                        if (isCompactHeight) 8.dp else 12.dp
                    } else {
                        12.dp
                    }
                    val outerBottomMargin = if (strictSafeBounds) {
                        if (isCompactHeight) 16.dp else 24.dp
                    } else {
                        12.dp
                    }
                    val safeMaxHeight = (rawSafeMaxHeight - outerTopMargin - outerBottomMargin).coerceAtLeast(0.dp)
                    val dialogMaxWidth = if (expandInCompactHeight && isCompactHeight) {
                        DialogSizing.WideMaxWidth
                    } else {
                        DialogSizing.StandardMaxWidth
                    }
                    val contentPadding = if (strictSafeBounds) {
                        if (isCompactHeight) 14.dp else 18.dp
                    } else {
                        if (isCompactHeight) 16.dp else 24.dp
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = DialogSizing.HorizontalMargin,
                                end = DialogSizing.HorizontalMargin,
                                top = outerTopMargin,
                                bottom = outerBottomMargin
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = modifier
                                .widthIn(max = dialogMaxWidth)
                                .then(
                                    if (strictSafeBounds) {
                                        Modifier
                                            .heightIn(max = safeMaxHeight)
                                            .pointerInput(Unit) {
                                                detectTapGestures { /* Absorb taps inside card */ }
                                            }
                                    } else {
                                        Modifier
                                    }
                                )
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

            if (strictSafeBounds) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .pointerInput(onDismissRequest) {
                                detectTapGestures { onDismissRequest() }
                            }
                    )
                    frameContent()
                }
            } else {
                frameContent()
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
    strictSafeBounds: Boolean = false,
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
        expandInCompactHeight = expandInCompactHeight,
        strictSafeBounds = strictSafeBounds
    ) { isCompactHeight, safeMaxHeight, contentPadding ->
        val sectionGap = if (strictSafeBounds) {
            if (isCompactHeight) 8.dp else 12.dp
        } else {
            if (isCompactHeight) 10.dp else 16.dp
        }
        val footerGap = if (strictSafeBounds) {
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
}
