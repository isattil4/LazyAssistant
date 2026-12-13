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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import satti.ibraheem.R
import satti.ibraheem.data.VlcEpisodeUtils
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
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

private const val VIRTUALIZE_ENTRY_THRESHOLD = 30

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
        val currentMediaHint = remember(vlc.filename, vlc.title) {
            vlc.filename.ifBlank {
                vlc.title.takeUnless {
                    it.isBlank() ||
                        it.equals("No media loaded", ignoreCase = true) ||
                        it.equals("No Media Playing", ignoreCase = true)
                }.orEmpty()
            }
        }
        val folderNext = remember(browse.nextEpisode, browse.entries, currentMediaHint, vlc.nextEpisode) {
            browse.nextEpisode ?: vlc.nextEpisode?.takeIf { candidate ->
                browse.entries.any { !it.isDirectory && it.path.equals(candidate.path, ignoreCase = true) }
            } ?: if (currentMediaHint.isNotBlank()) {
                VlcEpisodeUtils.findNextEpisodeInFolder(
                    currentNameOrPath = currentMediaHint,
                    entries = browse.entries
                )
            } else {
                null
            }
        }
        if (folderNext != null) {
            VlcBrowserNextEpisodeCard(
                nextEpisode = folderNext,
                onPlayNext = { onPlayNextEpisode(folderNext.path) }
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        val renderEntryRow: @Composable (VlcMediaEntry) -> Unit = { entry ->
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

        if (browse.entries.size > VIRTUALIZE_ENTRY_THRESHOLD) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = browse.entries,
                    key = { idx, entry -> "entry_${entry.path}_$idx" }
                ) { _, entry ->
                    renderEntryRow(entry)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                browse.entries.forEach { entry ->
                    key(entry.path) {
                        renderEntryRow(entry)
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
