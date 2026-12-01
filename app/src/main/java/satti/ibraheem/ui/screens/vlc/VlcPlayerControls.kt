package satti.ibraheem.ui.screens.vlc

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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
private val INLINE_MODE_CHIPS_MIN_WIDTH = 620.dp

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
    modifier: Modifier = Modifier
) {
    val isPlaying = vlc.state == PlaybackState.PLAYING
    val repeatMode = vlc.repeatMode

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Main Transport Controls with adaptive labeled Shuffle & Repeat/Loop placement
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val showModeChipsInline = maxWidth >= INLINE_MODE_CHIPS_MIN_WIDTH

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

                    if (showModeChipsInline) {
                        VlcRepeatModeButton(
                            repeatMode = repeatMode,
                            onClick = onCycleRepeatMode
                        )
                    }
                }

                if (!showModeChipsInline) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
            onSetVlcVolume = onSetVlcVolume,
            onVolumeDragTick = onVlcVolumeSliderTick
        )

        VlcPlaybackSpeedCard(
            playbackRate = vlc.playbackRate,
            onSetPlaybackRate = onSetPlaybackRate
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
