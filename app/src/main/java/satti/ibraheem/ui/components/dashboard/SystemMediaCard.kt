package satti.ibraheem.ui.components.dashboard

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.*
import satti.ibraheem.ui.components.SeekJumpIcon
import satti.ibraheem.ui.theme.*
import satti.ibraheem.viewmodel.DeskPulseUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus
@Composable
fun SystemMediaCard(
    onAction: (SystemMediaAction) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("system_media_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.35f), PulseBorder)))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header Row: Icon, Title, Supported services pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(PulseCyan.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = "System Media Controls",
                            tint = PulseCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = "Universal Media Remote",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Windows System-Wide Media Keys",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(PulseCardBgElevated)
                        .border(1.dp, PulseCyan.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "GLOBAL",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Transport Control Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Previous Track
                IconButton(
                    onClick = { onAction(SystemMediaAction.PREV_TRACK) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Previous Track",
                        tint = TextPrimaryDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Play / Pause (Hero button with both play and pause symbols)
                Button(
                    onClick = { onAction(SystemMediaAction.PLAY_PAUSE) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = Color.Black
                    ),
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(62.dp)
                        .testTag("system_media_play_pause_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Play or Pause Media",
                            modifier = Modifier.size(22.dp)
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .width(1.dp)
                                .height(14.dp)
                                .background(Color.Black.copy(alpha = 0.35f))
                        )
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Next Track
                IconButton(
                    onClick = { onAction(SystemMediaAction.NEXT_TRACK) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next Track",
                        tint = TextPrimaryDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Stop Playback
                IconButton(
                    onClick = { onAction(SystemMediaAction.STOP) },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = "Stop Playback",
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Service Compatibility Hint Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(PulseCardBgElevated.copy(alpha = 0.5f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Controls Spotify, YouTube, Chrome, Apple Music, Tidal & PC Players",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = TextMutedDark,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
