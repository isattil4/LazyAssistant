package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcRepeatMode
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.components.AdaptiveChipGrid
import satti.ibraheem.ui.components.SeekJumpIcon
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnAmber
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.ui.theme.TextPrimaryDark

private val INLINE_MODE_CHIPS_MIN_WIDTH = 620.dp
private val STANDARD_TRANSPORT_MIN_WIDTH = 364.dp

@Composable
fun VlcPlayerControls(
    vlc: VlcStatus,
    vlcSeekSeconds: Int,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekDelta: (Int) -> Unit,
    onSetVlcVolume: (Int) -> Unit,
    onVlcVolumeSliderTick: () -> Unit = {},
    onToggleFullscreen: () -> Unit,
    onToggleShuffle: () -> Unit = {},
    onCycleRepeatMode: () -> Unit = {},
    onSetPlaybackRate: (Float) -> Unit,
    onSetSeekSeconds: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
    showSecondaryControls: Boolean = true,
    compactTuningByDefault: Boolean = false
) {
    val isPlaying = vlc.state == PlaybackState.PLAYING
    val repeatMode = vlc.repeatMode
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val chipTextStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold
    )
    val shuffleLabel = stringResource(R.string.vlc_mode_shuffle)
    val repeatOffLabel = stringResource(R.string.vlc_mode_repeat_off)
    val repeatQueueLabel = stringResource(R.string.vlc_mode_repeat_queue)
    val repeatOneLabel = stringResource(R.string.vlc_mode_repeat_one)

    val shuffleChipWidth = remember(shuffleLabel, chipTextStyle, density) {
        with(density) {
            textMeasurer.measure(shuffleLabel, style = chipTextStyle).size.width.toDp()
        } + 46.dp
    }
    val repeatChipWidth = remember(repeatOffLabel, repeatQueueLabel, repeatOneLabel, chipTextStyle, density) {
        with(density) {
            maxOf(
                textMeasurer.measure(repeatOffLabel, style = chipTextStyle).size.width,
                textMeasurer.measure(repeatQueueLabel, style = chipTextStyle).size.width,
                textMeasurer.measure(repeatOneLabel, style = chipTextStyle).size.width
            ).toDp()
        } + 46.dp
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Main Transport Controls with adaptive labeled Shuffle & Repeat/Loop placement
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val availableWidth = maxWidth

            val showModeChipsInline = availableWidth >= INLINE_MODE_CHIPS_MIN_WIDTH &&
                availableWidth >= (STANDARD_TRANSPORT_MIN_WIDTH + shuffleChipWidth + repeatChipWidth + 16.dp)
            val moveEndActionsToModeRow = !showModeChipsInline && availableWidth < STANDARD_TRANSPORT_MIN_WIDTH

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showModeChipsInline) {
                        VlcShuffleModeButton(
                            isEnabled = vlc.shuffleEnabled,
                            onClick = onToggleShuffle
                        )
                    }

                    if (!moveEndActionsToModeRow) {
                        VlcStopIconButton(onClick = onStop)
                    }

                    IconButton(
                        onClick = onPrevious,
                        modifier = Modifier.testTag("vlc_full_previous_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = stringResource(R.string.media_prev_cd),
                            tint = TextPrimaryDark,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    IconButton(
                        onClick = { onSeekDelta(-vlcSeekSeconds) },
                        modifier = Modifier.testTag("vlc_full_rewind_10_button")
                    ) {
                        SeekJumpIcon(
                            seconds = vlcSeekSeconds,
                            isForward = false,
                            tint = PulseCyan,
                            size = 30.dp
                        )
                    }

                    Button(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PulseAmber,
                            contentColor = PulseOnAmber
                        ),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .size(68.dp)
                            .testTag("vlc_full_play_pause_button")
                    ) {
                        AnimatedContent(
                            targetState = isPlaying,
                            transitionSpec = {
                                (fadeIn(tween(150)) + scaleIn(
                                    initialScale = 0.78f,
                                    animationSpec = tween(180)
                                )) togetherWith (fadeOut(tween(120)) + scaleOut(
                                    targetScale = 0.78f,
                                    animationSpec = tween(140)
                                ))
                            },
                            label = "vlc_play_pause_morph"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = stringResource(
                                    if (playing) R.string.vlc_pause else R.string.vlc_play
                                ),
                                modifier = Modifier.size(38.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { onSeekDelta(vlcSeekSeconds) },
                        modifier = Modifier.testTag("vlc_full_forward_10_button")
                    ) {
                        SeekJumpIcon(
                            seconds = vlcSeekSeconds,
                            isForward = true,
                            tint = PulseCyan,
                            size = 30.dp
                        )
                    }

                    IconButton(
                        onClick = onNext,
                        modifier = Modifier.testTag("vlc_full_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = stringResource(R.string.media_next_cd),
                            tint = TextPrimaryDark,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    if (!moveEndActionsToModeRow) {
                        VlcFullscreenIconButton(
                            isFullscreen = vlc.isFullscreen,
                            onClick = onToggleFullscreen
                        )
                    }

                    if (showModeChipsInline) {
                        VlcRepeatModeButton(
                            repeatMode = repeatMode,
                            onClick = onCycleRepeatMode
                        )
                    }
                }

                if (!showModeChipsInline) {
                    if (moveEndActionsToModeRow) {
                        val fitBetweenEndActions = (availableWidth - 116.dp) >= (shuffleChipWidth + repeatChipWidth + 12.dp)
                        if (fitBetweenEndActions) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VlcStopIconButton(onClick = onStop)
                                VlcShuffleModeButton(
                                    isEnabled = vlc.shuffleEnabled,
                                    onClick = onToggleShuffle,
                                    modifier = Modifier.weight(1f)
                                )
                                VlcRepeatModeButton(
                                    repeatMode = repeatMode,
                                    onClick = onCycleRepeatMode,
                                    modifier = Modifier.weight(1f)
                                )
                                VlcFullscreenIconButton(
                                    isFullscreen = vlc.isFullscreen,
                                    onClick = onToggleFullscreen
                                )
                            }
                        } else {
                            AdaptiveChipGrid(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalSpacing = 8.dp,
                                verticalSpacing = 8.dp
                            ) {
                                VlcShuffleModeButton(
                                    isEnabled = vlc.shuffleEnabled,
                                    onClick = onToggleShuffle
                                )
                                VlcRepeatModeButton(
                                    repeatMode = repeatMode,
                                    onClick = onCycleRepeatMode
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                VlcStopIconButton(onClick = onStop)
                                VlcFullscreenIconButton(
                                    isFullscreen = vlc.isFullscreen,
                                    onClick = onToggleFullscreen
                                )
                            }
                        }
                    } else {
                        AdaptiveChipGrid(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalSpacing = 8.dp,
                            verticalSpacing = 8.dp
                        ) {
                            VlcShuffleModeButton(
                                isEnabled = vlc.shuffleEnabled,
                                onClick = onToggleShuffle
                            )
                            VlcRepeatModeButton(
                                repeatMode = repeatMode,
                                onClick = onCycleRepeatMode
                            )
                        }
                    }
                }
            }
        }

        if (showSecondaryControls) {
            VlcSecondaryControlsSection(
                vlc = vlc,
                vlcSeekSeconds = vlcSeekSeconds,
                onSetVlcVolume = onSetVlcVolume,
                onVlcVolumeSliderTick = onVlcVolumeSliderTick,
                onSetPlaybackRate = onSetPlaybackRate,
                onSetSeekSeconds = onSetSeekSeconds,
                compactTuningByDefault = compactTuningByDefault
            )
        }
    }
}

@Composable
internal fun VlcSecondaryControlsSection(
    vlc: VlcStatus,
    vlcSeekSeconds: Int,
    onSetVlcVolume: (Int) -> Unit,
    onVlcVolumeSliderTick: () -> Unit = {},
    onSetPlaybackRate: (Float) -> Unit,
    onSetSeekSeconds: ((Int) -> Unit)? = null,
    compactTuningByDefault: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        VlcVolumeControlCard(
            volumePercent = vlc.volumePercent,
            onSetVlcVolume = onSetVlcVolume,
            onVolumeDragTick = onVlcVolumeSliderTick
        )

        VlcPlaybackTuningCard(
            vlcSeekSeconds = vlcSeekSeconds,
            playbackRate = vlc.playbackRate,
            onSetSeekSeconds = onSetSeekSeconds,
            onSetPlaybackRate = onSetPlaybackRate,
            collapsedByDefault = compactTuningByDefault
        )
    }
}

@Composable
private fun VlcShuffleModeButton(
    isEnabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentDesc = stringResource(
        if (isEnabled) R.string.vlc_mode_shuffle_on_cd else R.string.vlc_mode_shuffle_off_cd
    )
    VlcControlChip(
        label = stringResource(R.string.vlc_mode_shuffle),
        icon = Icons.Default.Shuffle,
        isSelected = isEnabled,
        selectedContainerColor = PulseCyan.copy(alpha = 0.22f),
        selectedContentColor = PulseCyan,
        unselectedContentColor = TextSecondaryDark,
        shape = RoundedCornerShape(10.dp),
        showSelectedBorder = true,
        horizontalPadding = 12.dp,
        fontSize = 11.sp,
        selectableRole = Role.Checkbox,
        useToggleSemantics = true,
        modifier = modifier
            .semantics { contentDescription = contentDesc }
            .testTag("vlc_shuffle_button"),
        onClick = onClick
    )
}

@Composable
private fun VlcRepeatModeButton(
    repeatMode: VlcRepeatMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = when (repeatMode) {
        VlcRepeatMode.OFF -> RepeatVisualSpec(
            labelRes = R.string.vlc_mode_repeat_off,
            icon = Icons.Default.Repeat,
            isActive = false,
            activeColor = TextSecondaryDark,
            cdRes = R.string.vlc_mode_repeat_off_cd,
            stateRes = R.string.vlc_mode_state_off
        )
        VlcRepeatMode.LOOP_QUEUE -> RepeatVisualSpec(
            labelRes = R.string.vlc_mode_repeat_queue,
            icon = Icons.Default.Repeat,
            isActive = true,
            activeColor = PulseCyan,
            cdRes = R.string.vlc_mode_repeat_queue_cd,
            stateRes = R.string.vlc_mode_state_loop_queue
        )
        VlcRepeatMode.LOOP_ONE -> RepeatVisualSpec(
            labelRes = R.string.vlc_mode_repeat_one,
            icon = Icons.Default.RepeatOne,
            isActive = true,
            activeColor = PulseAmber,
            cdRes = R.string.vlc_mode_repeat_one_cd,
            stateRes = R.string.vlc_mode_state_loop_one
        )
    }
    val contentDesc = stringResource(spec.cdRes)
    val stateDesc = stringResource(spec.stateRes)

    VlcControlChip(
        label = stringResource(spec.labelRes),
        icon = spec.icon,
        isSelected = spec.isActive,
        selectedContainerColor = spec.activeColor.copy(alpha = 0.22f),
        selectedContentColor = spec.activeColor,
        unselectedContentColor = TextSecondaryDark,
        shape = RoundedCornerShape(10.dp),
        showSelectedBorder = true,
        horizontalPadding = 12.dp,
        fontSize = 11.sp,
        modifier = modifier
            .semantics {
                contentDescription = contentDesc
                stateDescription = stateDesc
            }
            .testTag("vlc_repeat_mode_button"),
        onClick = onClick
    )
}

private data class RepeatVisualSpec(
    val labelRes: Int,
    val icon: ImageVector,
    val isActive: Boolean,
    val activeColor: Color,
    val cdRes: Int,
    val stateRes: Int
)

@Composable
private fun VlcStopIconButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag("vlc_full_stop_button")
    ) {
        Icon(
            imageVector = Icons.Default.Stop,
            contentDescription = stringResource(R.string.vlc_ctrl_stop_cd),
            tint = TextSecondaryDark,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
private fun VlcFullscreenIconButton(
    isFullscreen: Boolean,
    onClick: () -> Unit
) {
    val iconTint by animateColorAsState(
        targetValue = if (isFullscreen) PulseAmber else TextSecondaryDark,
        animationSpec = tween(180),
        label = "vlc_fullscreen_tint"
    )
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag("vlc_fullscreen_button")
    ) {
        AnimatedContent(
            targetState = isFullscreen,
            transitionSpec = {
                (fadeIn(tween(140)) + scaleIn(initialScale = 0.85f, animationSpec = tween(160))) togetherWith
                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.85f, animationSpec = tween(120)))
            },
            label = "vlc_fullscreen_morph"
        ) { fullscreen ->
            Icon(
                imageVector = if (fullscreen) {
                    Icons.Default.FullscreenExit
                } else {
                    Icons.Default.Fullscreen
                },
                contentDescription = stringResource(R.string.vlc_ctrl_fullscreen_cd),
                tint = iconTint,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

