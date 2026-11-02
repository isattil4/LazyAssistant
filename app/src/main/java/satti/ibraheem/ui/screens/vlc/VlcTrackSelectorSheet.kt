package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VlcTrackSelectorSheet(
    show: Boolean,
    vlc: VlcStatus,
    onDismiss: () -> Unit,
    onSetAudioTrack: (Int) -> Unit,
    onSetSubtitleTrack: (Int) -> Unit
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                text = "Audio & Subtitle Streams",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = "Switch active audio stream or subtitle track in VLC",
                style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Audio Tracks Section
            Text(
                text = "AUDIO TRACKS",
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
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) PulseAmber.copy(alpha = 0.15f) else PulseCardBgElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) PulseAmber else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onSetAudioTrack(track.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = if (isSelected) PulseAmber else TextPrimaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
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

            Spacer(modifier = Modifier.height(20.dp))
            HorizontalDivider(color = PulseBorder)
            Spacer(modifier = Modifier.height(16.dp))

            // Subtitle Tracks Section
            Text(
                text = "SUBTITLE TRACKS",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseCyan,
                    letterSpacing = 1.sp
                )
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (vlc.subtitleTracks.isEmpty()) {
                Text(
                    text = "No subtitle streams detected (or disabled)",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val isNoneSelected = vlc.currentSubtitleTrackId == -1
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isNoneSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated)
                            .border(
                                1.dp,
                                if (isNoneSelected) PulseCyan else Color.Transparent,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                onSetSubtitleTrack(-1)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Disable Subtitles",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (isNoneSelected) PulseCyan else TextSecondaryDark,
                                fontWeight = if (isNoneSelected) FontWeight.Bold else FontWeight.Normal
                            )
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
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) PulseCyan else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    onSetSubtitleTrack(track.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track.name,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = if (isSelected) PulseCyan else TextPrimaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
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
        }
    }
}
