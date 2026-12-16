package satti.ibraheem.ui.components.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.components.SeekJumpIcon
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnAmber
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

private val QuickCardShape = RoundedCornerShape(16.dp)
private val QuickProgressClip = RoundedCornerShape(3.dp)

@Composable
fun VlcQuickPlayerCard(
    state: LazyAssUiState,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekDelta: (Int) -> Unit,
    onOpenFullVlc: () -> Unit,
    onResumePlayback: (() -> Unit)? = null,
    onDismissResumePrompt: (() -> Unit)? = null,
    onPlayNextEpisode: ((String) -> Unit)? = null
) {
    val vlc = state.vlcStatus
    val isCompanionOnline = state.isCompanionOnline
    val isPlaying = vlc.state == PlaybackState.PLAYING
    val amber = PulseAmber
    val borderColor = PulseBorder
    val cardBorderBrush = remember(amber, borderColor) {
        Brush.verticalGradient(listOf(amber.copy(alpha = 0.4f), borderColor))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isCompanionOnline) 1f else 0.65f)
            .testTag("vlc_quick_player_card"),
        shape = QuickCardShape,
        colors = CardDefaults.cardColors(containerColor = PulseCardBg),
        border = CardDefaults.outlinedCardBorder().copy(brush = cardBorderBrush)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (!isCompanionOnline) {
                ControlCardOfflineBadge(
                    tag = "vlc_offline_badge",
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }

            VlcQuickHeader(
                title = vlc.title,
                artist = vlc.artist,
                album = vlc.album,
                isPlaying = isPlaying,
                onOpenFullVlc = onOpenFullVlc
            )

            Spacer(modifier = Modifier.height(14.dp))

            VlcQuickProgressSection(
                positionPercent = vlc.positionPercent,
                formattedTime = vlc.formattedTime,
                formattedLength = vlc.formattedLength,
                volumePercent = vlc.volumePercent
            )

            val resumeState = vlc.resumeState
            if (resumeState != null && onResumePlayback != null) {
                Spacer(modifier = Modifier.height(10.dp))
                VlcQuickResumeRow(
                    resumeState = resumeState,
                    onResume = onResumePlayback,
                    onDismiss = onDismissResumePrompt ?: {}
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            VlcQuickTransportRow(
                isPlaying = isPlaying,
                seekSeconds = state.vlcSeekSeconds,
                enabled = isCompanionOnline,
                onPrevious = onPrevious,
                onSeekDelta = onSeekDelta,
                onTogglePlayPause = onTogglePlayPause,
                onNext = onNext
            )

            val nextEp = vlc.nextEpisode
            if (nextEp != null && onPlayNextEpisode != null) {
                Spacer(modifier = Modifier.height(10.dp))
                val label = if (nextEp.episodeLabel.isNotBlank()) {
                    "${stringResource(R.string.vlc_next_episode_chip)} • ${nextEp.episodeLabel}"
                } else {
                    "${stringResource(R.string.vlc_next_episode_chip)} • ${nextEp.name}"
                }
                FilledTonalButton(
                    onClick = { onPlayNextEpisode(nextEp.path) },
                    enabled = isCompanionOnline,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseCyan.copy(alpha = 0.18f),
                        contentColor = PulseCyan
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("vlc_quick_next_episode_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun VlcQuickResumeRow(
    resumeState: VlcResumeState,
    onResume: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = PulseAmber.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, PulseAmber.copy(alpha = 0.44f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vlc_quick_resume_banner")
    ) {
        AdaptiveOverflowPair(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            horizontalSpacing = 8.dp,
            verticalSpacing = 4.dp,
            stackEndAligned = true,
            minPrimaryWidth = 110.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = PulseAmber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.vlc_resume_title, resumeState.formattedResumeTime),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = PulseAmber,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = onResume,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = PulseAmber.copy(alpha = 0.24f),
                        contentColor = PulseAmber
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("vlc_quick_resume_button")
                ) {
                    Text(
                        text = stringResource(R.string.vlc_resume_cta),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("vlc_quick_resume_dismiss")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.vlc_resume_dismiss_cd),
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VlcQuickHeader(
    title: String,
    artist: String,
    album: String,
    isPlaying: Boolean,
    onOpenFullVlc: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val amber = PulseAmber
            val cardElevated = PulseCardBgElevated
            val discGradient = remember(amber, cardElevated) {
                Brush.radialGradient(listOf(amber, amber.copy(alpha = 0.72f), cardElevated))
            }
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(discGradient),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = null,
                    tint = PulseOnAmber,
                    modifier = Modifier.size(24.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title.ifBlank { stringResource(R.string.vlc_quick_no_media) },
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        artist.isNotBlank() -> artist
                        album.isNotBlank() -> album
                        else -> stringResource(R.string.vlc_player_name)
                    },
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        IconButton(
            onClick = onOpenFullVlc,
            modifier = Modifier.testTag("open_full_vlc_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = stringResource(R.string.vlc_quick_open_full_cd),
                tint = PulseAmber
            )
        }
    }
}

@Composable
private fun VlcQuickProgressSection(
    positionPercent: Float,
    formattedTime: String,
    formattedLength: String,
    volumePercent: Int
) {
    LinearProgressIndicator(
        progress = { positionPercent.coerceIn(0f, 1f) },
        modifier = Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(QuickProgressClip),
        color = PulseAmber,
        trackColor = PulseCardBgElevated
    )

    Spacer(modifier = Modifier.height(6.dp))

    AdaptiveOverflowPair(
        modifier = Modifier.fillMaxWidth(),
        horizontalSpacing = 8.dp,
        verticalSpacing = 2.dp,
        stackEndAligned = true
    ) {
        Text(
            text = "$formattedTime / $formattedLength",
            style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = stringResource(
                if (volumePercent > 100) R.string.vlc_quick_vol_boost else R.string.vlc_quick_vol,
                volumePercent
            ),
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (volumePercent > 100) PulseRose else PulseAmber,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun VlcQuickTransportRow(
    isPlaying: Boolean,
    seekSeconds: Int,
    enabled: Boolean = true,
    onPrevious: () -> Unit,
    onSeekDelta: (Int) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onPrevious,
            enabled = enabled,
            modifier = Modifier.testTag("vlc_previous_button")
        ) {
            Icon(
                Icons.Default.SkipPrevious,
                contentDescription = stringResource(R.string.media_prev_cd),
                tint = if (enabled) TextPrimaryDark else TextMutedDark
            )
        }

        IconButton(
            onClick = { onSeekDelta(-seekSeconds) },
            enabled = enabled,
            modifier = Modifier.testTag("vlc_jump_back_button")
        ) {
            SeekJumpIcon(
                seconds = seekSeconds,
                isForward = false,
                tint = if (enabled) TextSecondaryDark else TextMutedDark,
                size = 28.dp
            )
        }

        Button(
            onClick = onTogglePlayPause,
            enabled = enabled,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = PulseAmber,
                contentColor = PulseOnAmber,
                disabledContainerColor = PulseCardBgElevated,
                disabledContentColor = TextMutedDark
            ),
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier
                .size(54.dp)
                .testTag("vlc_play_pause_button")
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = stringResource(if (isPlaying) R.string.vlc_pause else R.string.vlc_play),
                modifier = Modifier.size(30.dp)
            )
        }

        IconButton(
            onClick = { onSeekDelta(seekSeconds) },
            enabled = enabled,
            modifier = Modifier.testTag("vlc_jump_forward_button")
        ) {
            SeekJumpIcon(
                seconds = seekSeconds,
                isForward = true,
                tint = if (enabled) TextSecondaryDark else TextMutedDark,
                size = 28.dp
            )
        }

        IconButton(
            onClick = onNext,
            enabled = enabled,
            modifier = Modifier.testTag("vlc_next_button")
        ) {
            Icon(
                Icons.Default.SkipNext,
                contentDescription = stringResource(R.string.media_next_cd),
                tint = if (enabled) TextPrimaryDark else TextMutedDark
            )
        }
    }
}
