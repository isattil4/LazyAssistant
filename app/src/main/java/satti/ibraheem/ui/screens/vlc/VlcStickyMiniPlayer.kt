package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.components.SeekJumpIcon
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnAmber
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark

@Composable
internal fun VlcStickyMiniPlayer(
    vlc: VlcStatus,
    vlcSeekSeconds: Int,
    onScrollToTop: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekDelta: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val isPlaying = vlc.state == PlaybackState.PLAYING
    val jumpTopCd = stringResource(R.string.vlc_mini_player_jump_top_cd)
    val rewindCd = stringResource(R.string.vlc_notif_rewind_seconds, vlcSeekSeconds)
    val forwardCd = stringResource(R.string.vlc_notif_forward_seconds, vlcSeekSeconds)
    val playPauseCd = stringResource(if (isPlaying) R.string.vlc_pause else R.string.vlc_play)
    val subtitleText = when {
        vlc.lengthSeconds > 0L -> "${vlc.formattedTime} / ${vlc.formattedLength}"
        vlc.artist.isNotBlank() -> vlc.artist
        else -> stringResource(R.string.vlc_player_name)
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val isCompact = maxWidth < 350.dp
        val outerHPad = if (isCompact) 8.dp else 16.dp
        val innerStart = if (isCompact) 10.dp else 14.dp
        val innerEnd = if (isCompact) 4.dp else 6.dp
        val rowGap = if (isCompact) 0.dp else 4.dp
        val titlePadH = if (isCompact) 2.dp else 4.dp
        val dotGap = if (isCompact) 8.dp else 10.dp

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = outerHPad, vertical = 8.dp)
                .testTag("vlc_sticky_mini_player"),
            shape = RoundedCornerShape(16.dp),
            color = PulseCardBgElevated,
            border = BorderStroke(1.dp, if (isPlaying) PulseAmber.copy(alpha = 0.45f) else PulseBorder),
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = innerStart, end = innerEnd, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(rowGap)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            role = Role.Button,
                            onClickLabel = jumpTopCd,
                            onClick = onScrollToTop
                        )
                        .padding(horizontal = titlePadH, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(dotGap)
                ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isPlaying) PulseAmber else TextMutedDark)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = vlc.title.ifBlank { stringResource(R.string.vlc_no_media_loaded) },
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = { onSeekDelta(-vlcSeekSeconds) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics { contentDescription = rewindCd }
                    .testTag("vlc_mini_rewind_button")
            ) {
                SeekJumpIcon(
                    seconds = vlcSeekSeconds,
                    isForward = false,
                    tint = PulseCyan,
                    size = 24.dp
                )
            }

            Surface(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                color = PulseAmber,
                contentColor = PulseOnAmber,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .testTag("vlc_mini_play_pause_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = playPauseCd,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            IconButton(
                onClick = { onSeekDelta(vlcSeekSeconds) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .semantics { contentDescription = forwardCd }
                    .testTag("vlc_mini_forward_button")
            ) {
                SeekJumpIcon(
                    seconds = vlcSeekSeconds,
                    isForward = true,
                    tint = PulseCyan,
                    size = 24.dp
                )
            }
        }
    }
    }
}
