package satti.ibraheem.ui.components.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun SystemMediaCard(
    onAction: (SystemMediaAction) -> Unit,
    isCompanionOnline: Boolean = true
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isCompanionOnline) 1f else 0.6f)
            .testTag("system_media_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = Brush.verticalGradient(
                listOf(
                    PulseCyan.copy(alpha = 0.35f),
                    PulseBorder
                )
            )
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (!isCompanionOnline) {
                ControlCardOfflineBadge(
                    tag = "media_offline_badge",
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            // Header Row: Icon, Title, Supported services pill
            AdaptiveOverflowPair(
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 8.dp,
                verticalSpacing = 6.dp,
                stackEndAligned = true,
                minPrimaryWidth = 140.dp
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                            contentDescription = stringResource(R.string.media_cd),
                            tint = PulseCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Column {
                        Text(
                            text = stringResource(R.string.media_title),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.media_subtitle),
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                            maxLines = 2,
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
                        text = stringResource(R.string.media_global_badge),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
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
                    enabled = isCompanionOnline,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_prev_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = stringResource(R.string.media_prev_cd),
                        tint = if (isCompanionOnline) TextPrimaryDark else TextMutedDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Play / Pause (Hero button with both play and pause symbols)
                Button(
                    onClick = { onAction(SystemMediaAction.PLAY_PAUSE) },
                    enabled = isCompanionOnline,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = PulseOnCyan,
                        disabledContainerColor = PulseCardBgElevated,
                        disabledContentColor = TextMutedDark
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
                            contentDescription = stringResource(R.string.media_play_pause_cd),
                            modifier = Modifier.size(22.dp)
                        )
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .width(1.dp)
                                .height(14.dp)
                                .background(PulseOnCyan.copy(alpha = 0.35f))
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
                    enabled = isCompanionOnline,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_next_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.media_next_cd),
                        tint = if (isCompanionOnline) TextPrimaryDark else TextMutedDark,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Stop Playback
                IconButton(
                    onClick = { onAction(SystemMediaAction.STOP) },
                    enabled = isCompanionOnline,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(PulseCardBgElevated)
                        .testTag("system_media_stop_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = stringResource(R.string.media_stop_cd),
                        tint = if (isCompanionOnline) TextSecondaryDark else TextMutedDark,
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
                    text = stringResource(R.string.media_compat_hint),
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
