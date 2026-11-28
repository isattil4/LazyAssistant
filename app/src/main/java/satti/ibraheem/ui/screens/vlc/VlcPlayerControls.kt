package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcRepeatMode
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.components.SeekJumpIcon
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val VLC_SEEK_INTERVAL_PRESETS = listOf(5, 10, 15, 30, 60)
private val INLINE_MODE_ICONS_MIN_WIDTH = 500.dp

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
    onToggleFullscreen: () -> Unit,
    onToggleShuffle: () -> Unit = {},
    onCycleRepeatMode: () -> Unit = {},
    onSetPlaybackRate: (Float) -> Unit,
    onSetSeekSeconds: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isPlaying = vlc.state == PlaybackState.PLAYING
    val repeatMode = vlc.repeatMode

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Main Transport Controls with adaptive icon-only Shuffle & Repeat/Loop placement
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val showModeIconsInline = maxWidth >= INLINE_MODE_ICONS_MIN_WIDTH

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showModeIconsInline) {
                        VlcShuffleIconButton(
                            isEnabled = vlc.shuffleEnabled,
                            onClick = onToggleShuffle
                        )
                    }

                    IconButton(
                        onClick = onStop,
                        modifier = Modifier.testTag("vlc_full_stop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = stringResource(R.string.vlc_ctrl_stop_cd),
                            tint = TextSecondaryDark,
                            modifier = Modifier.size(28.dp)
                        )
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
                            contentColor = Color.Black
                        ),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier
                            .size(68.dp)
                            .testTag("vlc_full_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.vlc_pause else R.string.vlc_play
                            ),
                            modifier = Modifier.size(38.dp)
                        )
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

                    IconButton(
                        onClick = onToggleFullscreen,
                        modifier = Modifier.testTag("vlc_fullscreen_button")
                    ) {
                        Icon(
                            imageVector = if (vlc.isFullscreen) {
                                Icons.Default.FullscreenExit
                            } else {
                                Icons.Default.Fullscreen
                            },
                            contentDescription = stringResource(R.string.vlc_ctrl_fullscreen_cd),
                            tint = if (vlc.isFullscreen) PulseAmber else TextSecondaryDark,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    if (showModeIconsInline) {
                        VlcRepeatModeIconButton(
                            repeatMode = repeatMode,
                            onClick = onCycleRepeatMode
                        )
                    }
                }

                if (!showModeIconsInline) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(
                            24.dp,
                            Alignment.CenterHorizontally
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VlcShuffleIconButton(
                            isEnabled = vlc.shuffleEnabled,
                            onClick = onToggleShuffle
                        )
                        VlcRepeatModeIconButton(
                            repeatMode = repeatMode,
                            onClick = onCycleRepeatMode
                        )
                    }
                }
            }
        }

        // Quick Seek Step Selector Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.vlc_ctrl_seek_interval),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = TextMutedDark,
                    fontWeight = FontWeight.SemiBold
                )
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VLC_SEEK_INTERVAL_PRESETS.forEach { sec ->
                    VlcControlChip(
                        label = stringResource(R.string.common_seconds_short, sec),
                        isSelected = vlcSeekSeconds == sec,
                        selectedContainerColor = PulseAmber.copy(alpha = 0.25f),
                        selectedContentColor = PulseAmber,
                        unselectedContentColor = TextSecondaryDark,
                        shape = RoundedCornerShape(6.dp),
                        showSelectedBorder = true,
                        horizontalPadding = 10.dp,
                        fontSize = 11.sp,
                        selectableRole = Role.Tab,
                        onClick = { onSetSeekSeconds?.invoke(sec) }
                    )
                }
            }
        }

        VlcVolumeControlCard(
            volumePercent = vlc.volumePercent,
            onSetVlcVolume = onSetVlcVolume
        )

        VlcPlaybackSpeedCard(
            playbackRate = vlc.playbackRate,
            onSetPlaybackRate = onSetPlaybackRate
        )
    }
}

@Composable
private fun VlcShuffleIconButton(
    isEnabled: Boolean,
    onClick: () -> Unit
) {
    val contentDesc = stringResource(
        if (isEnabled) R.string.vlc_mode_shuffle_on_cd else R.string.vlc_mode_shuffle_off_cd
    )
    VlcPlaybackModeIconButton(
        icon = Icons.Default.Shuffle,
        contentDescription = contentDesc,
        isActive = isEnabled,
        activeTint = PulseCyan,
        onClick = onClick,
        modifier = Modifier
            .semantics { toggleableState = ToggleableState(isEnabled) }
            .testTag("vlc_shuffle_button")
    )
}

@Composable
private fun VlcRepeatModeIconButton(
    repeatMode: VlcRepeatMode,
    onClick: () -> Unit
) {
    val (icon, isActive, activeTint, cdRes, stateRes) = when (repeatMode) {
        VlcRepeatMode.OFF -> RepeatVisualSpec(
            icon = Icons.Default.Repeat,
            isActive = false,
            activeTint = TextSecondaryDark,
            cdRes = R.string.vlc_mode_repeat_off_cd,
            stateRes = R.string.vlc_mode_state_off
        )
        VlcRepeatMode.LOOP_QUEUE -> RepeatVisualSpec(
            icon = Icons.Default.Repeat,
            isActive = true,
            activeTint = PulseCyan,
            cdRes = R.string.vlc_mode_repeat_queue_cd,
            stateRes = R.string.vlc_mode_state_loop_queue
        )
        VlcRepeatMode.LOOP_ONE -> RepeatVisualSpec(
            icon = Icons.Default.RepeatOne,
            isActive = true,
            activeTint = PulseAmber,
            cdRes = R.string.vlc_mode_repeat_one_cd,
            stateRes = R.string.vlc_mode_state_loop_one
        )
    }
    val contentDesc = stringResource(cdRes)
    val stateDesc = stringResource(stateRes)

    VlcPlaybackModeIconButton(
        icon = icon,
        contentDescription = contentDesc,
        isActive = isActive,
        activeTint = activeTint,
        onClick = onClick,
        modifier = Modifier
            .semantics { stateDescription = stateDesc }
            .testTag("vlc_repeat_mode_button")
    )
}

@Composable
private fun VlcPlaybackModeIconButton(
    icon: ImageVector,
    contentDescription: String,
    isActive: Boolean,
    activeTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val iconTint by animateColorAsState(
        targetValue = if (isActive) activeTint else TextSecondaryDark,
        animationSpec = tween(durationMillis = 180),
        label = "vlc_mode_icon_tint"
    )
    val haloColor by animateColorAsState(
        targetValue = if (isActive) activeTint.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "vlc_mode_halo_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isActive) activeTint.copy(alpha = 0.45f) else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "vlc_mode_halo_border"
    )

    IconButton(
        onClick = onClick,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .size(48.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(haloColor)
                .border(1.dp, borderColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

private data class RepeatVisualSpec(
    val icon: ImageVector,
    val isActive: Boolean,
    val activeTint: Color,
    val cdRes: Int,
    val stateRes: Int
)
