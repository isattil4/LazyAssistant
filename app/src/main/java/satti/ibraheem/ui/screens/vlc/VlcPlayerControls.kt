package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.components.SeekJumpIcon
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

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
    onSetPlaybackRate: (Float) -> Unit,
    onSetSeekSeconds: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isPlaying = vlc.state == PlaybackState.PLAYING
    var localVolume by remember { mutableFloatStateOf(vlc.volumePercent.toFloat()) }
    var isUserDraggingVolume by remember { mutableStateOf(false) }

    LaunchedEffect(vlc.volumePercent) {
        if (!isUserDraggingVolume) {
            localVolume = vlc.volumePercent.toFloat()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Main Transport Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Stop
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

            // Previous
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

            // Jump -vlcSeekSeconds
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

            // Play / Pause (Hero Button)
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

            // Jump +vlcSeekSeconds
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

            // Next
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

            // Fullscreen
            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier.testTag("vlc_fullscreen_button")
            ) {
                Icon(
                    imageVector = if (vlc.isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    contentDescription = stringResource(R.string.vlc_ctrl_fullscreen_cd),
                    tint = if (vlc.isFullscreen) PulseAmber else TextSecondaryDark,
                    modifier = Modifier.size(28.dp)
                )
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
                    val isSelected = vlcSeekSeconds == sec
                    VlcControlChip(
                        label = stringResource(R.string.common_seconds_short, sec),
                        isSelected = isSelected,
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

        // VLC Dedicated Volume Card
        val displayVolume = if (isUserDraggingVolume) localVolume.toInt() else vlc.volumePercent

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vlc_volume_card"),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PulseCardBg),
            border = CardDefaults.outlinedCardBorder()
                .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (displayVolume == 0) Icons.AutoMirrored.Filled.VolumeMute else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = if (displayVolume > 100) PulseRose else PulseAmber,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.vlc_ctrl_volume_title),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimaryDark
                                )
                            )
                            Text(
                                text = stringResource(
                                    if (displayVolume > 100) {
                                        R.string.vlc_ctrl_volume_boost_sub
                                    } else {
                                        R.string.vlc_ctrl_volume_std_sub
                                    }
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (displayVolume > 100) PulseRose else TextMutedDark,
                                    fontSize = 10.sp
                                )
                            )
                        }
                    }

                    Text(
                        text = if (displayVolume > 100) {
                            stringResource(R.string.vlc_ctrl_volume_boost_val, displayVolume)
                        } else {
                            stringResource(R.string.common_percent, displayVolume)
                        },
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (displayVolume > 100) PulseRose else PulseAmber
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Slider(
                    value = localVolume,
                    onValueChange = {
                        isUserDraggingVolume = true
                        localVolume = it
                    },
                    onValueChangeFinished = {
                        isUserDraggingVolume = false
                        onSetVlcVolume(localVolume.toInt())
                    },
                    valueRange = 0f..200f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vlc_volume_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = if (displayVolume > 100) PulseRose else PulseAmber,
                        activeTrackColor = if (displayVolume > 100) PulseRose else PulseAmber,
                        inactiveTrackColor = PulseCardBgElevated
                    )
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Quick steppers
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VLC_VOLUME_STEP_DELTAS.forEach { (delta, label) ->
                        VlcControlChip(
                            label = label,
                            isSelected = false,
                            selectedContainerColor = PulseAmber.copy(alpha = 0.25f),
                            selectedContentColor = PulseAmber,
                            unselectedContentColor = TextSecondaryDark,
                            unselectedFontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val newVol = (vlc.volumePercent + delta).coerceIn(0, 200)
                                localVolume = newVol.toFloat()
                                onSetVlcVolume(newVol)
                            }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Preset chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VLC_VOLUME_PRESETS.forEach { vol ->
                        val isSelected = displayVolume == vol
                        val label = when (vol) {
                            0 -> stringResource(R.string.volume_mute)
                            200 -> stringResource(R.string.vlc_ctrl_volume_max)
                            else -> stringResource(R.string.common_percent, vol)
                        }
                        val accent = if (vol > 100) PulseRose else PulseAmber
                        VlcControlChip(
                            label = label,
                            isSelected = isSelected,
                            selectedContainerColor = accent.copy(alpha = 0.25f),
                            selectedContentColor = accent,
                            unselectedContentColor = TextMutedDark,
                            fontSize = 10.sp,
                            selectableRole = Role.Tab,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                localVolume = vol.toFloat()
                                onSetVlcVolume(vol)
                            }
                        )
                    }
                }
            }
        }

        // Playback Speed Selector
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = PulseCardBg),
            border = CardDefaults.outlinedCardBorder()
                .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.Speed,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.vlc_ctrl_speed_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VLC_PLAYBACK_SPEEDS.forEach { rate ->
                        val isSelected = kotlin.math.abs(vlc.playbackRate - rate) < 0.05f
                        VlcControlChip(
                            label = "${rate}x",
                            isSelected = isSelected,
                            selectedContainerColor = PulseCyan.copy(alpha = 0.25f),
                            selectedContentColor = PulseCyan,
                            unselectedContentColor = TextMutedDark,
                            selectableRole = Role.Tab,
                            modifier = Modifier.weight(1f),
                            onClick = { onSetPlaybackRate(rate) }
                        )
                    }
                }
            }
        }
    }
}

private val VLC_SEEK_INTERVAL_PRESETS = listOf(5, 10, 15, 30, 60)
private val VLC_VOLUME_STEP_DELTAS = listOf(
    -10 to "-10%",
    -5 to "-5%",
    5 to "+5%",
    10 to "+10%"
)
private val VLC_VOLUME_PRESETS = listOf(0, 50, 100, 150, 200)
private val VLC_PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@Composable
private fun VlcControlChip(
    label: String,
    isSelected: Boolean,
    selectedContainerColor: Color,
    selectedContentColor: Color,
    unselectedContentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    showSelectedBorder: Boolean = false,
    horizontalPadding: Dp = 6.dp,
    fontSize: TextUnit = TextUnit.Unspecified,
    unselectedFontWeight: FontWeight = FontWeight.Medium,
    selectableRole: Role? = null
) {
    val clickModifier = if (selectableRole != null) {
        Modifier.selectable(selected = isSelected, role = selectableRole, onClick = onClick)
    } else {
        Modifier.clickable(onClick = onClick)
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (isSelected) selectedContainerColor else PulseCardBgElevated)
            .then(
                if (showSelectedBorder) {
                    Modifier.border(
                        1.dp,
                        if (isSelected) selectedContentColor else Color.Transparent,
                        shape
                    )
                } else {
                    Modifier
                }
            )
            .then(clickModifier)
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (isSelected) selectedContentColor else unselectedContentColor,
                fontWeight = if (isSelected) FontWeight.Bold else unselectedFontWeight,
                fontSize = fontSize
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}
