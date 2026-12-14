package satti.ibraheem.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.ui.components.horizontalSwipePagerGuard
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun VlcResumeBanner(
    resumeState: VlcResumeState,
    audioTracks: List<VlcTrackInfo>,
    subtitleTracks: List<VlcTrackInfo>,
    onResume: () -> Unit,
    onDismiss: () -> Unit
) {
    val audioLabel = resumeState.audioTrackId?.let { audioId ->
        audioTracks.firstOrNull { it.id == audioId }?.name?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.vlc_resume_track_audio, audioId)
    }
    val subtitleLabel = resumeState.subtitleTrackId?.let { subId ->
        if (subId == -1) {
            stringResource(R.string.vlc_resume_track_sub_off)
        } else {
            subtitleTracks.firstOrNull { it.id == subId }?.name?.takeIf { it.isNotBlank() }
                ?: stringResource(R.string.vlc_resume_track_sub_on, subId)
        }
    }
    val trackHint = listOfNotNull(audioLabel, subtitleLabel).joinToString(" • ")
    val subtitle = if (trackHint.isNotBlank()) {
        stringResource(R.string.vlc_resume_saved_tracks, trackHint)
    } else {
        stringResource(R.string.vlc_resume_saved_position)
    }

    VlcAlertBannerContainer(
        accentColor = PulseAmber,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        testTag = "vlc_resume_banner"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.History,
                contentDescription = null,
                tint = PulseAmber,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.vlc_resume_title, resumeState.formattedResumeTime),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = PulseAmber
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FilledTonalButton(
                onClick = onResume,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = PulseAmber.copy(alpha = 0.22f),
                    contentColor = PulseAmber
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("vlc_resume_play_button")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.vlc_resume_cta),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("vlc_resume_dismiss_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.vlc_resume_dismiss_cd),
                    tint = TextSecondaryDark,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun VlcNextEpisodeBanner(
    nextEpisode: VlcNextEpisodeInfo,
    onPlayNextEpisode: (String) -> Unit,
    onDismiss: (() -> Unit)? = null
) {
    val badgeTitle = stringResource(
        if (nextEpisode.isFinished) R.string.vlc_next_episode_finished else R.string.vlc_next_episode_up_next
    )
    val afterSubtitle = if (nextEpisode.afterName.isNotBlank()) {
        stringResource(R.string.vlc_next_episode_after, nextEpisode.afterName)
    } else {
        stringResource(R.string.vlc_next_episode_ready_sub)
    }

    VlcAlertBannerContainer(
        accentColor = PulseCyan,
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(14.dp),
        testTag = "vlc_next_episode_banner"
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = null,
                    tint = PulseCyan,
                    modifier = Modifier.size(20.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = badgeTitle,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = PulseCyan,
                                fontWeight = FontWeight.Bold
                            )
                        )
                        if (nextEpisode.episodeLabel.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(PulseCyan.copy(alpha = 0.2f))
                                    .border(1.dp, PulseCyan.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = nextEpisode.episodeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = PulseCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                )
                            }
                        }
                    }
                    Text(
                        text = nextEpisode.name,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = afterSubtitle,
                        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vlc_next_episode_dismiss_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.vlc_next_episode_dismiss_cd),
                            tint = TextSecondaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            FilledTonalButton(
                onClick = { onPlayNextEpisode(nextEpisode.path) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = PulseCyan.copy(alpha = 0.22f),
                    contentColor = PulseCyan
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("vlc_play_next_episode_button")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.vlc_next_episode_play_cta),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
fun VlcNextEpisodeCollapsedPill(
    nextEpisode: VlcNextEpisodeInfo,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = if (nextEpisode.episodeLabel.isNotBlank()) {
        stringResource(R.string.vlc_next_episode_pill_labeled, nextEpisode.episodeLabel)
    } else {
        stringResource(R.string.vlc_next_episode_pill_short)
    }
    val pillDescription = stringResource(R.string.vlc_next_episode_pill_expand_cd, nextEpisode.name)

    Surface(
        onClick = onExpand,
        shape = RoundedCornerShape(50),
        color = PulseCardBgElevated,
        border = BorderStroke(1.dp, PulseCyan.copy(alpha = 0.55f)),
        shadowElevation = 8.dp,
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics { contentDescription = pillDescription }
            .testTag("vlc_next_episode_collapsed_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = null,
                tint = PulseCyan,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = PulseCyan,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = null,
                tint = TextSecondaryDark,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SwipeDismissPromptContainer(
    dismissKey: Any,
    onDismissed: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    key(dismissKey) {
        val dismissState = rememberSwipeToDismissBoxState()
        LaunchedEffect(dismissState.currentValue) {
            if (dismissState.currentValue != SwipeToDismissBoxValue.Settled) {
                onDismissed()
            }
        }
        SwipeToDismissBox(
            state = dismissState,
            backgroundContent = {},
            modifier = modifier.horizontalSwipePagerGuard(),
            content = { content() }
        )
    }
}
