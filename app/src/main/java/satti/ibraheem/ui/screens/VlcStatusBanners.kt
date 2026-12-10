package satti.ibraheem.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.ReconnectionState
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun VlcTargetHeader(
    profileLabel: String,
    isOnline: Boolean,
    latencyMs: Long?,
    isCheckingConnection: Boolean,
    onOpenDetails: () -> Unit,
    onRefresh: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PulseCardBgElevated)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenDetails)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isOnline) PulseAmber else PulseRose)
            )
            Text(
                text = stringResource(R.string.vlc_header_label, profileLabel),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondaryDark
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (isOnline && latencyMs != null) {
                Text(
                    text = stringResource(R.string.topbar_latency_ms, latencyMs),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseAmber,
                        fontWeight = FontWeight.SemiBold
                    ),
                    modifier = Modifier.clickable(onClick = onOpenDetails)
                )
            }
            Text(
                text = stringResource(if (isOnline) R.string.vlc_ready else R.string.common_offline),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    color = if (isOnline) PulseAmber else PulseRose
                ),
                modifier = Modifier.clickable(onClick = onOpenDetails)
            )

            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("vlc_refresh_button")
            ) {
                if (isCheckingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = PulseAmber,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.vlc_refresh_cd),
                        tint = PulseAmber,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun VlcDemoShowcaseStrip(
    vlc: VlcStatus,
    onCycleSample: () -> Unit,
    onExitDemo: () -> Unit
) {
    val sampleLabel = when {
        !vlc.isConnected -> stringResource(R.string.common_offline)
        vlc.subtitleTracks.isEmpty() -> stringResource(R.string.vlc_sample_music_flac)
        else -> stringResource(R.string.vlc_sample_video_mkv)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PulseAmber.copy(alpha = 0.12f))
            .border(1.dp, PulseAmber.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("vlc_demo_strip"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Science,
                contentDescription = null,
                tint = PulseAmber,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.vlc_demo_strip_label, sampleLabel),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = PulseAmber,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalButton(
                onClick = onCycleSample,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = PulseAmber.copy(alpha = 0.2f),
                    contentColor = PulseAmber
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("vlc_demo_cycle_chip")
            ) {
                Text(
                    text = stringResource(R.string.vlc_demo_switch_sample),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                )
            }
            IconButton(
                onClick = onExitDemo,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("vlc_demo_exit_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.vlc_demo_exit_cd),
                    tint = PulseRose,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun VlcReconnectionBanner(
    reconnectionState: ReconnectionState,
    onRefresh: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (reconnectionState.isReconnecting) PulseAmber.copy(alpha = 0.15f)
                else PulseRose.copy(alpha = 0.15f)
            )
            .border(
                1.dp,
                if (reconnectionState.isReconnecting) PulseAmber.copy(alpha = 0.4f)
                else PulseRose.copy(alpha = 0.4f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (reconnectionState.isReconnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = PulseAmber,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = PulseRose,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column {
                    Text(
                        text = if (reconnectionState.isReconnecting) {
                            stringResource(R.string.vlc_reconnecting_in, reconnectionState.nextRetrySeconds)
                        } else {
                            stringResource(R.string.vlc_reconnect_exhausted, reconnectionState.maxAttempts)
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (reconnectionState.isReconnecting) PulseAmber else PulseRose
                        )
                    )
                    Text(
                        text = if (reconnectionState.isReconnecting) {
                            stringResource(
                                R.string.vlc_reconnect_attempt,
                                reconnectionState.attempt,
                                reconnectionState.maxAttempts
                            )
                        } else {
                            stringResource(R.string.vlc_reconnect_lost, reconnectionState.maxAttempts)
                        },
                        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                    )
                }
            }

            TextButton(
                onClick = onRefresh,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (reconnectionState.isReconnecting) PulseAmber else PulseRose
                ),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text(stringResource(R.string.common_refresh), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun VlcInstanceWarningBanner(
    instanceCount: Int,
    isVlcHttpConnected: Boolean,
    message: String,
    onRefresh: () -> Unit
) {
    val accent = if (isVlcHttpConnected) PulseAmber else PulseRose
    val title = when {
        !isVlcHttpConnected && instanceCount > 1 ->
            stringResource(R.string.vlc_instances_offline_multi, instanceCount)
        !isVlcHttpConnected && instanceCount == 1 ->
            stringResource(R.string.vlc_instances_offline_single)
        instanceCount > 1 ->
            stringResource(R.string.vlc_instances_open_multi, instanceCount)
        else ->
            stringResource(R.string.vlc_instances_notice)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("vlc_instance_warning_banner")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                )
            }
            TextButton(
                onClick = onRefresh,
                colors = ButtonDefaults.textButtonColors(contentColor = accent),
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Text(stringResource(R.string.common_refresh), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun VlcEndActionBanner(
    endAction: VlcEndActionState,
    onOpenSheet: () -> Unit,
    onCancel: () -> Unit,
    canCancel: Boolean = true
) {
    val actionTitle = endAction.action?.title ?: stringResource(R.string.vlc_end_action_fallback)
    val modeLabel = endAction.mode?.label ?: stringResource(R.string.vlc_end_mode_fallback)
    val countdown = endAction.countdownSecondsRemaining
    val accent = if (countdown != null) PulseRose else PulseAmber

    val headline = if (countdown != null) {
        stringResource(R.string.vlc_end_action_countdown, actionTitle, countdown)
    } else {
        stringResource(R.string.vlc_end_action_armed, actionTitle)
    }
    val subtitle = when {
        countdown != null -> stringResource(
            if (canCancel) R.string.vlc_end_action_finished else R.string.vlc_end_action_finished_guest,
            modeLabel
        )
        !endAction.warning.isNullOrBlank() -> "${endAction.warning}"
        else -> stringResource(R.string.vlc_end_action_grace, modeLabel, endAction.graceSeconds)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.44f), RoundedCornerShape(12.dp))
            .then(if (canCancel) Modifier.clickable(onClick = onOpenSheet) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("vlc_end_action_banner")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Timer,
                contentDescription = headline,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                )
            }
            if (canCancel) {
                TextButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.textButtonColors(contentColor = accent),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("vlc_end_action_cancel_button")
                ) {
                    Text(stringResource(R.string.common_cancel), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PulseAmber.copy(alpha = 0.14f))
            .border(1.dp, PulseAmber.copy(alpha = 0.44f), RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
            .testTag("vlc_resume_banner")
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
    onPlayNextEpisode: (String) -> Unit
) {
    val badgeTitle = stringResource(
        if (nextEpisode.isFinished) R.string.vlc_next_episode_finished else R.string.vlc_next_episode_up_next
    )
    val afterSubtitle = if (nextEpisode.afterName.isNotBlank()) {
        stringResource(R.string.vlc_next_episode_after, nextEpisode.afterName)
    } else {
        stringResource(R.string.vlc_next_episode_ready_sub)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PulseCyan.copy(alpha = 0.14f))
            .border(1.dp, PulseCyan.copy(alpha = 0.44f), RoundedCornerShape(14.dp))
            .padding(14.dp)
            .testTag("vlc_next_episode_banner")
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

