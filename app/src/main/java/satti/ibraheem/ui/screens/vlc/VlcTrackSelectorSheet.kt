package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val SUBTITLE_SCALE_PRESETS = listOf(75, 100, 125, 150, 200)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VlcTrackSelectorSheet(
    show: Boolean,
    vlc: VlcStatus,
    onDismiss: () -> Unit,
    onSetAudioTrack: (Int) -> Unit,
    onSetSubtitleTrack: (Int) -> Unit,
    onSetSubtitleScale: (Int) -> Unit = {},
    onStepSubtitleScale: (Int) -> Unit = {},
    onResetSubtitleScale: () -> Unit = {}
) {
    if (!show) return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PulseCardBg,
        contentColor = TextPrimaryDark,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Subtitles & Audio",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = "Switch subtitles, adjust subtitle text scale, or select an audio stream",
                style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Subtitle Tracks Section
            Text(
                text = "SUBTITLES",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseCyan,
                    letterSpacing = 1.sp
                )
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (vlc.subtitleTracks.isEmpty()) {
                Text(
                    text = "No subtitle streams detected for current media",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val isNoneSelected = vlc.hasReportedSubtitleTrack && vlc.currentSubtitleTrackId == -1
                    val isSubtitleStateUnreported = !vlc.hasReportedSubtitleTrack && vlc.currentSubtitleTrackId == -1
                    if (isSubtitleStateUnreported) {
                        Text(
                            text = "Active subtitle state is not reported by VLC — tap a track or Disable Subtitles to sync",
                            style = MaterialTheme.typography.bodySmall.copy(color = PulseAmber),
                            modifier = Modifier
                                .padding(bottom = 2.dp)
                                .testTag("vlc_subtitle_unreported_hint")
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isNoneSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated)
                            .border(
                                1.dp,
                                if (isNoneSelected) PulseCyan else Color.Transparent,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                onSetSubtitleTrack(-1)
                            }
                            .testTag("vlc_subtitle_disable")
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Disable Subtitles",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (isNoneSelected) PulseCyan else TextSecondaryDark,
                                fontWeight = if (isNoneSelected) FontWeight.Bold else FontWeight.Normal
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (isNoneSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = PulseCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    vlc.subtitleTracks.forEach { track ->
                        val isSelected = track.id == vlc.currentSubtitleTrackId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) PulseCyan else Color.Transparent,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    onSetSubtitleTrack(track.id)
                                }
                                .testTag("vlc_subtitle_track_${track.id}")
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = if (isSelected) PulseCyan else TextPrimaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = PulseCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = PulseBorder)
            Spacer(modifier = Modifier.height(16.dp))

            // Subtitle Text Scale Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FormatSize,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "SUBTITLE TEXT SCALE",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = PulseCyan,
                            letterSpacing = 1.sp
                        )
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(PulseCyan.copy(alpha = 0.14f))
                        .border(1.dp, PulseCyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${vlc.subtitleScalePercent}%",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.testTag("vlc_subtitle_scale_value")
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Stepper Row (-10% / Reset 100% / +10%)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onStepSubtitleScale(-10) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("vlc_subtitle_scale_down")
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = "Decrease subtitle text scale",
                        modifier = Modifier.size(18.dp),
                        tint = TextPrimaryDark
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = "Smaller",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1
                    )
                }

                FilledTonalButton(
                    onClick = onResetSubtitleScale,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (vlc.subtitleScalePercent == 100) {
                            PulseCyan.copy(alpha = 0.18f)
                        } else {
                            PulseCardBgElevated
                        },
                        contentColor = if (vlc.subtitleScalePercent == 100) PulseCyan else TextPrimaryDark
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("vlc_subtitle_scale_reset")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "Reset subtitle text scale to 100%",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = "100%",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = { onStepSubtitleScale(10) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("vlc_subtitle_scale_up")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Increase subtitle text scale",
                        modifier = Modifier.size(18.dp),
                        tint = TextPrimaryDark
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = "Larger",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Preset Scale Chips
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SUBTITLE_SCALE_PRESETS.forEach { preset ->
                    val isSelected = vlc.subtitleScalePercent == preset
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (isSelected) PulseCyan.copy(alpha = 0.16f)
                                else PulseCardBgElevated
                            )
                            .border(
                                1.dp,
                                if (isSelected) PulseCyan else PulseBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSetSubtitleScale(preset) }
                            .testTag("vlc_subtitle_scale_preset_$preset")
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$preset%",
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = if (isSelected) PulseCyan else TextSecondaryDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PulseCardBgElevated)
                    .border(0.8.dp, PulseBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
                    .testTag("vlc_subtitle_scale_sync_hint"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = TextMutedDark,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Tracked from app commands — value may differ if changed directly in VLC (uses 10% steps).",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextMutedDark,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = PulseBorder)
            Spacer(modifier = Modifier.height(16.dp))

            // Audio Streams Section
            Text(
                text = "AUDIO STREAMS",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseAmber,
                    letterSpacing = 1.sp
                )
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (vlc.audioTracks.isEmpty()) {
                Text(
                    text = "No audio streams detected for current media",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    vlc.audioTracks.forEach { track ->
                        val isSelected = track.id == vlc.currentAudioTrackId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelected) PulseAmber.copy(alpha = 0.15f) else PulseCardBgElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) PulseAmber else Color.Transparent,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    onSetAudioTrack(track.id)
                                }
                                .testTag("vlc_audio_track_${track.id}")
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = if (isSelected) PulseAmber else TextPrimaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = PulseAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
