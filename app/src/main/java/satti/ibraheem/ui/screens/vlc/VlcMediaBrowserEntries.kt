package satti.ibraheem.ui.screens.vlc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import satti.ibraheem.R
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaKind
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulsePurple
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MediaEntryRow(
    entry: VlcMediaEntry,
    isActiveSubtitle: Boolean = false,
    isCurrentlyPlaying: Boolean = false,
    onClick: () -> Unit,
    onEnqueue: () -> Unit,
    onClearResume: (() -> Unit)? = null
) {
    val extClean = entry.extension.trimStart('.').lowercase(Locale.US)
    val kind = entry.resolvedMediaKind
    val icon = when (kind) {
        VlcMediaKind.DIRECTORY -> Icons.Default.Folder
        VlcMediaKind.SUBTITLE -> Icons.Default.Subtitles
        VlcMediaKind.AUDIO -> Icons.Default.AudioFile
        VlcMediaKind.PLAYLIST -> Icons.AutoMirrored.Filled.QueueMusic
        VlcMediaKind.VIDEO, VlcMediaKind.OTHER -> Icons.Default.Movie
    }
    val accentColor = when (kind) {
        VlcMediaKind.DIRECTORY, VlcMediaKind.SUBTITLE -> PulseAmber
        VlcMediaKind.AUDIO -> PulseEmerald
        VlcMediaKind.PLAYLIST -> PulsePurple
        VlcMediaKind.VIDEO -> PulseCyan
        VlcMediaKind.OTHER -> TextSecondaryDark
    }
    val badgeLabel = when (kind) {
        VlcMediaKind.DIRECTORY -> null
        VlcMediaKind.VIDEO -> stringResource(R.string.vlc_media_badge_video)
        VlcMediaKind.AUDIO -> stringResource(R.string.vlc_media_badge_audio)
        VlcMediaKind.SUBTITLE -> stringResource(R.string.vlc_media_badge_subtitle)
        VlcMediaKind.PLAYLIST -> stringResource(R.string.vlc_media_badge_playlist)
        VlcMediaKind.OTHER -> stringResource(R.string.vlc_media_badge_file)
    }
    val showEnqueue = !entry.isDirectory && kind != VlcMediaKind.SUBTITLE
    val formattedSize = remember(entry.sizeBytes) {
        if (entry.sizeBytes > 0L) formatFileSize(entry.sizeBytes) else ""
    }
    val meta = when {
        entry.isDirectory -> stringResource(R.string.vlc_media_folder_type)
        formattedSize.isNotEmpty() && extClean.isNotEmpty() ->
            "${extClean.uppercase(Locale.US)} • $formattedSize"
        formattedSize.isNotEmpty() -> formattedSize
        extClean.isNotEmpty() -> extClean.uppercase(Locale.US)
        else -> stringResource(R.string.vlc_media_file_type)
    }
    val progressFraction = remember(entry.isDirectory, entry.resumeTimeSeconds, entry.lengthSeconds) {
        if (!entry.isDirectory && entry.resumeTimeSeconds >= 10L && entry.lengthSeconds > 0L) {
            (entry.resumeTimeSeconds.toFloat() / entry.lengthSeconds.toFloat()).coerceIn(0.02f, 1f)
        } else {
            null
        }
    }
    val showClearResume = !entry.isDirectory && entry.resumeTimeSeconds >= 10L && onClearResume != null
    val borderColor = when {
        isCurrentlyPlaying -> PulseAmber
        isActiveSubtitle -> PulseCyan
        else -> PulseBorder
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrentlyPlaying) PulseAmber.copy(alpha = 0.08f) else PulseCardBgElevated)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("vlc_media_entry_${entry.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = 14.dp,
                    end = if (showEnqueue || showClearResume) 4.dp else 14.dp,
                    top = 8.dp,
                    bottom = 8.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isCurrentlyPlaying) PulseAmber else accentColor,
                modifier = Modifier.size(22.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = TextPrimaryDark,
                        fontWeight = if (entry.isDirectory || isCurrentlyPlaying) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isCurrentlyPlaying) {
                        MediaTypeBadge(
                            label = stringResource(R.string.vlc_media_badge_playing),
                            color = PulseAmber,
                            modifier = Modifier.testTag("vlc_media_playing_badge_${entry.name}")
                        )
                    }
                    if (badgeLabel != null) {
                        MediaTypeBadge(
                            label = badgeLabel,
                            color = accentColor,
                            modifier = Modifier.testTag("vlc_media_type_badge_${entry.name}")
                        )
                    }
                    if (isActiveSubtitle) {
                        MediaTypeBadge(
                            label = stringResource(R.string.vlc_media_badge_active),
                            color = PulseCyan,
                            modifier = Modifier.testTag("vlc_media_active_badge_${entry.name}")
                        )
                    }
                    if (entry.formattedResumeTime.isNotBlank()) {
                        MediaTypeBadge(
                            label = stringResource(R.string.vlc_browser_resume_badge, entry.formattedResumeTime),
                            color = PulseAmber,
                            modifier = Modifier.testTag("vlc_media_resume_badge_${entry.name}")
                        )
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }
            if (showClearResume) {
                IconButton(
                    onClick = { onClearResume?.invoke() },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("vlc_media_clear_resume_${entry.name}")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = stringResource(R.string.vlc_resume_clear_cd, entry.name),
                        tint = PulseAmber
                    )
                }
            }
            if (showEnqueue) {
                IconButton(
                    onClick = onEnqueue,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("vlc_media_enqueue_${entry.name}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                        contentDescription = stringResource(R.string.vlc_media_queue_cd, entry.name),
                        tint = PulseAmber
                    )
                }
            }
        }
        if (progressFraction != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(PulseBorder.copy(alpha = 0.4f))
                    .testTag("vlc_media_progress_${entry.name}")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .background(PulseAmber)
                )
            }
        }
    }
}

internal fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
