package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.ui.screens.VlcNextEpisodeBanner
import satti.ibraheem.ui.screens.VlcNextEpisodeCollapsedPill
import satti.ibraheem.ui.screens.VlcResumeBanner
import satti.ibraheem.ui.theme.PulseCardBgElevated

private val SWIPE_DOWN_BANNER_THRESHOLD_DP = 52.dp
private val SWIPE_DOWN_PILL_THRESHOLD_DP = 28.dp
private val SWIPE_DOWN_FLING_DP_PER_SEC = 420.dp

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun VlcFloatingPromptsOverlay(
    resumeState: VlcResumeState?,
    audioTracks: List<VlcTrackInfo>,
    subtitleTracks: List<VlcTrackInfo>,
    nextEpisode: VlcNextEpisodeInfo?,
    showNextEpisodeSection: Boolean,
    isNextEpisodeCollapsed: Boolean,
    onResumePlayback: () -> Unit,
    onDismissResumePrompt: () -> Unit,
    onPlayNextEpisode: (String) -> Unit,
    onCollapseNextEpisode: () -> Unit,
    onExpandNextEpisode: () -> Unit,
    onHideNextEpisode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showResume = resumeState != null
    val showNextEpisode = !showResume && showNextEpisodeSection && nextEpisode != null

    Box(
        modifier = modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.BottomEnd
    ) {
        AnimatedVisibility(
            visible = showResume,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vlc_floating_bottom_prompt")
        ) {
            if (resumeState != null) {
                SwipeDownPromptContainer(
                    gestureKey = "resume:${resumeState.filename}:${resumeState.timeSeconds}",
                    threshold = SWIPE_DOWN_BANNER_THRESHOLD_DP,
                    resetAfterTrigger = false,
                    translationScale = 0.72f,
                    shrinkScale = 0.02f,
                    fadeAmount = 0.16f,
                    onSwipedDown = onDismissResumePrompt
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = PulseCardBgElevated,
                        shadowElevation = 12.dp
                    ) {
                        VlcResumeBanner(
                            resumeState = resumeState,
                            audioTracks = audioTracks,
                            subtitleTracks = subtitleTracks,
                            onResume = onResumePlayback,
                            onDismiss = onDismissResumePrompt
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showNextEpisode,
            enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { it / 2 },
            exit = fadeOut(tween(160)) +
                slideOutVertically(tween(180)) { it / 2 } +
                scaleOut(
                    targetScale = 0.9f,
                    transformOrigin = TransformOrigin(1f, 1f),
                    animationSpec = tween(160)
                ),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (nextEpisode != null) {
                val boundsTransformSpec = remember {
                    spring<androidx.compose.ui.geometry.Rect>(
                        dampingRatio = 0.86f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                }

                SharedTransitionLayout(modifier = Modifier.fillMaxWidth()) {
                    AnimatedContent(
                        targetState = isNextEpisodeCollapsed,
                        contentAlignment = Alignment.BottomEnd,
                        transitionSpec = {
                            (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                                scaleIn(
                                    initialScale = if (targetState) 1.03f else 0.92f,
                                    transformOrigin = TransformOrigin(1f, 1f),
                                    animationSpec = tween(250, easing = FastOutSlowInEasing)
                                )) togetherWith
                                (fadeOut(tween(150, easing = FastOutLinearInEasing)) +
                                    scaleOut(
                                        targetScale = if (targetState) 0.9f else 1.03f,
                                        transformOrigin = TransformOrigin(1f, 1f),
                                        animationSpec = tween(180)
                                    )) using SizeTransform(clip = false) { _, _ ->
                                    spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                }
                        },
                        label = "next_episode_morph_transition",
                        modifier = Modifier.fillMaxWidth()
                    ) { collapsed ->
                        val sharedKey = rememberSharedContentState(
                            key = "next_episode_morph_${nextEpisode.path}"
                        )
                        if (collapsed) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("vlc_next_episode_pill_host"),
                                contentAlignment = Alignment.BottomEnd
                            ) {
                                SwipeDownPromptContainer(
                                    gestureKey = "next-pill:${nextEpisode.path}",
                                    threshold = SWIPE_DOWN_PILL_THRESHOLD_DP,
                                    resetAfterTrigger = false,
                                    translationScale = 0.75f,
                                    shrinkScale = 0.06f,
                                    fadeAmount = 0.18f,
                                    onSwipedDown = onHideNextEpisode
                                ) {
                                    VlcNextEpisodeCollapsedPill(
                                        nextEpisode = nextEpisode,
                                        onExpand = onExpandNextEpisode,
                                        modifier = Modifier.sharedBounds(
                                            sharedContentState = sharedKey,
                                            animatedVisibilityScope = this@AnimatedContent,
                                            boundsTransform = { _, _ -> boundsTransformSpec },
                                            resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(
                                                contentScale = ContentScale.Fit,
                                                alignment = Alignment.Center
                                            )
                                        )
                                    )
                                }
                            }
                        } else {
                            SwipeDownPromptContainer(
                                gestureKey = "next:${nextEpisode.path}",
                                threshold = SWIPE_DOWN_BANNER_THRESHOLD_DP,
                                resetAfterTrigger = true,
                                translationScale = 0.42f,
                                shrinkScale = 0.05f,
                                fadeAmount = 0.08f,
                                onSwipedDown = onCollapseNextEpisode,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("vlc_floating_bottom_prompt")
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = PulseCardBgElevated,
                                    shadowElevation = 12.dp,
                                    modifier = Modifier.sharedBounds(
                                        sharedContentState = sharedKey,
                                        animatedVisibilityScope = this@AnimatedContent,
                                        boundsTransform = { _, _ -> boundsTransformSpec },
                                        resizeMode = SharedTransitionScope.ResizeMode.ScaleToBounds(
                                            contentScale = ContentScale.Fit,
                                            alignment = Alignment.Center
                                        )
                                    )
                                ) {
                                    VlcNextEpisodeBanner(
                                        nextEpisode = nextEpisode,
                                        onPlayNextEpisode = onPlayNextEpisode,
                                        onDismiss = onCollapseNextEpisode
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeDownPromptContainer(
    gestureKey: Any,
    threshold: Dp,
    resetAfterTrigger: Boolean,
    translationScale: Float,
    shrinkScale: Float,
    fadeAmount: Float,
    onSwipedDown: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    key(gestureKey) {
        val density = LocalDensity.current
        val thresholdPx = remember(density, threshold) { with(density) { threshold.toPx() } }
        val maxDragPx = remember(thresholdPx) { thresholdPx * 2.4f }
        val flingVelocityPx = remember(density) {
            with(density) { SWIPE_DOWN_FLING_DP_PER_SEC.toPx() }
        }
        val offsetAnim = remember { Animatable(0f) }
        val coroutineScope = rememberCoroutineScope()
        val latestOnSwipedDown by rememberUpdatedState(onSwipedDown)

        Box(
            modifier = modifier
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta ->
                        coroutineScope.launch {
                            val clamped = (offsetAnim.value + delta).coerceIn(0f, maxDragPx)
                            offsetAnim.snapTo(clamped)
                        }
                    },
                    onDragStopped = { velocity ->
                        val dragDistance = offsetAnim.value
                        val triggered = dragDistance >= thresholdPx ||
                            (velocity >= flingVelocityPx && dragDistance >= thresholdPx * 0.25f)
                        if (triggered) {
                            latestOnSwipedDown()
                            if (resetAfterTrigger) {
                                coroutineScope.launch {
                                    offsetAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = tween(durationMillis = 200)
                                    )
                                }
                            }
                        } else {
                            coroutineScope.launch {
                                offsetAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        }
                    }
                )
                .graphicsLayer {
                    val progress = (offsetAnim.value / thresholdPx).coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(1f, 1f)
                    translationY = offsetAnim.value * translationScale
                    scaleX = 1f - shrinkScale * progress
                    scaleY = 1f - shrinkScale * progress
                    alpha = 1f - fadeAmount * progress
                }
        ) {
            content()
        }
    }
}
