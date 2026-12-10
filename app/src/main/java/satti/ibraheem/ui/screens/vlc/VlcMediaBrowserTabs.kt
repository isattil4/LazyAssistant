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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.data.VlcEpisodeUtils
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaKind
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun FoldersTabContent(
    browse: VlcMediaBrowseResult,
    vlc: VlcStatus,
    isLoading: Boolean,
    onBrowse: (String?) -> Unit,
    onOpenMediaPath: (String, Boolean) -> Unit,
    onLoadSubtitlePath: (String) -> Unit,
    onPlayNextEpisode: (String) -> Unit = {},
    onSwitchToStreamTab: () -> Unit
) {
    if (browse.currentFolder != null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(PulseCardBgElevated)
                .border(1.dp, PulseBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = { onBrowse(browse.parentFolder) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("vlc_media_up_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.vlc_media_up_cd),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                    text = stringResource(
                        if (browse.parentFolder == null) R.string.vlc_media_tab_folders else R.string.vlc_media_up
                    ),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                )
            }
            Text(
                text = browse.currentFolder,
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
    }

    if (browse.currentFolder == null) {
        if (browse.folders.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PulseCardBgElevated)
                    .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                    .padding(16.dp)
                    .testTag("vlc_media_folders_empty")
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.vlc_media_no_folders_title),
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        text = stringResource(R.string.vlc_media_no_folders_body),
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                    FilledTonalButton(
                        onClick = onSwitchToStreamTab,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.vlc_media_paste_stream_cta))
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                browse.folders.forEach { folder ->
                    key(folder.path) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(PulseCardBgElevated)
                                .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                                .clickable { onBrowse(folder.path) }
                                .testTag("vlc_media_folder_${folder.name}")
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = PulseAmber,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = folder.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        color = TextPrimaryDark,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = folder.path,
                                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    } else if (browse.entries.isEmpty() && !isLoading) {
        Text(
            text = stringResource(R.string.vlc_media_entries_empty),
            style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark),
            modifier = Modifier
                .padding(vertical = 8.dp)
                .testTag("vlc_media_entries_empty")
        )
    } else {
        val activeSubDisplay = remember(
            vlc.hasActiveMedia,
            vlc.currentSubtitleTrackId,
            vlc.activeExternalSubtitle,
            vlc.subtitleTracks
        ) {
            vlc.activeSubtitleDisplayName
        }
        if (activeSubDisplay.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(PulseCyan.copy(alpha = 0.12f))
                    .border(1.dp, PulseCyan.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("vlc_media_active_subtitle_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Subtitles,
                    contentDescription = null,
                    tint = PulseCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = stringResource(R.string.vlc_media_active_subtitle_banner, activeSubDisplay),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.SemiBold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        val folderNext = remember(browse.nextEpisode, browse.entries, vlc.filename, vlc.title, vlc.nextEpisode) {
            browse.nextEpisode ?: vlc.nextEpisode?.takeIf { candidate ->
                browse.entries.any { !it.isDirectory && it.path.equals(candidate.path, ignoreCase = true) }
            } ?: run {
                val currentMediaHint = vlc.filename.ifBlank {
                    vlc.title.takeUnless {
                        it.isBlank() ||
                            it.equals("No media loaded", ignoreCase = true) ||
                            it.equals("No Media Playing", ignoreCase = true)
                    }.orEmpty()
                }
                if (currentMediaHint.isNotBlank()) {
                    VlcEpisodeUtils.findNextEpisodeInFolder(
                        currentNameOrPath = currentMediaHint,
                        entries = browse.entries
                    )
                } else {
                    null
                }
            }
        }
        if (folderNext != null) {
            VlcBrowserNextEpisodeCard(
                nextEpisode = folderNext,
                onPlayNext = { onPlayNextEpisode(folderNext.path) }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            browse.entries.forEach { entry ->
                key(entry.path) {
                    val isSubtitleActive = entry.resolvedMediaKind == VlcMediaKind.SUBTITLE &&
                        vlc.matchesActiveSubtitle(entry.name)
                    MediaEntryRow(
                        entry = entry,
                        isActiveSubtitle = isSubtitleActive,
                        onClick = {
                            when {
                                entry.isDirectory -> onBrowse(entry.path)
                                entry.resolvedMediaKind == VlcMediaKind.SUBTITLE -> onLoadSubtitlePath(entry.path)
                                else -> onOpenMediaPath(entry.path, false)
                            }
                        },
                        onEnqueue = { onOpenMediaPath(entry.path, true) }
                    )
                }
            }
        }
    }
}

@Composable
internal fun RecentTabContent(
    browse: VlcMediaBrowseResult,
    onPlayOrQueue: (String, String, Boolean) -> Unit,
    onRemoveRecent: (String, String) -> Unit,
    onClearRecent: () -> Unit
) {
    val recentItems = remember(browse.recent) { browse.recent.take(4) }
    if (recentItems.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PulseCardBgElevated)
                .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                .padding(16.dp)
                .testTag("vlc_recent_empty")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.History, contentDescription = null, tint = TextMutedDark)
                Text(
                    text = stringResource(R.string.vlc_media_recent_empty),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.vlc_media_recent_header, recentItems.size),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseAmber,
                    letterSpacing = 1.sp
                )
            )
            TextButton(
                onClick = onClearRecent,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("vlc_recent_clear_all")
            ) {
                Text(
                    text = stringResource(R.string.vlc_playlist_clear_all),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = TextSecondaryDark,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
        }

        recentItems.forEachIndexed { idx, item ->
            key(item.target, item.mediaType) {
                val isStream = item.mediaType.equals("stream", ignoreCase = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(PulseCardBgElevated)
                        .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                        .clickable { onPlayOrQueue(item.target, item.mediaType, false) }
                        .testTag("vlc_recent_item_$idx")
                        .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isStream) Icons.Default.Link else Icons.Default.Movie,
                        contentDescription = null,
                        tint = if (isStream) PulseCyan else PulseAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp)
                    ) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = TextPrimaryDark,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (item.formattedResumeTime.isNotBlank()) {
                                MediaTypeBadge(
                                    label = stringResource(R.string.vlc_browser_resume_badge, item.formattedResumeTime),
                                    color = PulseAmber,
                                    modifier = Modifier.testTag("vlc_recent_resume_badge_$idx")
                                )
                            }
                            Text(
                                text = if (isStream) item.target else stringResource(R.string.vlc_media_local_file),
                                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = { onPlayOrQueue(item.target, item.mediaType, true) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vlc_recent_enqueue_$idx")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                            contentDescription = stringResource(R.string.vlc_media_queue_cd, item.name),
                            tint = PulseAmber
                        )
                    }
                    IconButton(
                        onClick = { onRemoveRecent(item.target, item.mediaType) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vlc_recent_remove_$idx")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.vlc_media_recent_remove_cd, item.name),
                            tint = TextMutedDark
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VlcBrowserNextEpisodeCard(
    nextEpisode: VlcNextEpisodeInfo,
    onPlayNext: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PulseCyan.copy(alpha = 0.12f))
            .border(1.dp, PulseCyan.copy(alpha = 0.44f), RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("vlc_browser_next_episode_card"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = null,
                tint = PulseCyan,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.vlc_next_episode_browser_title),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = PulseCyan,
                    fontWeight = FontWeight.Bold
                )
            )
            if (nextEpisode.episodeLabel.isNotBlank()) {
                MediaTypeBadge(
                    label = nextEpisode.episodeLabel,
                    color = PulseCyan
                )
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
        FilledTonalButton(
            onClick = onPlayNext,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = PulseCyan.copy(alpha = 0.22f),
                contentColor = PulseCyan
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("vlc_browser_play_next_episode_button")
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

