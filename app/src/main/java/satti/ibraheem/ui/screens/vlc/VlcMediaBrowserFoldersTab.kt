package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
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
private const val AUTO_SHOW_FILTER_ENTRY_COUNT = 6

private enum class MediaFilterChip(val labelRes: Int, val tagSuffix: String) {
    ALL(R.string.vlc_media_filter_all, "all"),
    VIDEOS(R.string.vlc_media_filter_videos, "videos"),
    MUSIC(R.string.vlc_media_filter_music, "music"),
    SUBS(R.string.vlc_media_filter_subs, "subs")
}

private data class FolderCrumb(val label: String, val path: String)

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
    var searchQuery by rememberSaveable(browse.currentFolder) { mutableStateOf("") }
    var selectedFilterName by rememberSaveable(browse.currentFolder) { mutableStateOf(MediaFilterChip.ALL.name) }
    var searchToggleExpanded by rememberSaveable(browse.currentFolder) { mutableStateOf(false) }
    val selectedFilter = remember(selectedFilterName) {
        MediaFilterChip.entries.firstOrNull { it.name == selectedFilterName } ?: MediaFilterChip.ALL
    }
    val hasEntries = browse.currentFolder != null && browse.entries.isNotEmpty()
    val showSearchAndFilters = hasEntries && (
        searchToggleExpanded ||
            browse.entries.size >= AUTO_SHOW_FILTER_ENTRY_COUNT ||
            searchQuery.isNotEmpty() ||
            selectedFilter != MediaFilterChip.ALL
        )

    if (browse.currentFolder != null) {
        val breadcrumbs = remember(browse.rootFolder, browse.currentFolder) {
            buildFolderBreadcrumbs(browse.rootFolder, browse.currentFolder)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(PulseCardBgElevated)
                .border(1.dp, PulseBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                if (breadcrumbs.size > 1) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        breadcrumbs.forEachIndexed { idx, crumb ->
                            val isCurrent = idx == breadcrumbs.lastIndex
                            if (idx > 0) {
                                Text(
                                    text = "/",
                                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .then(
                                        if (!isCurrent) {
                                            Modifier.clickable { onBrowse(crumb.path) }
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = crumb.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        color = if (isCurrent) TextPrimaryDark else PulseCyan,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = browse.currentFolder,
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (hasEntries) {
                    IconButton(
                        onClick = { searchToggleExpanded = !searchToggleExpanded },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("vlc_media_search_toggle")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.vlc_media_search_toggle_cd),
                            tint = if (showSearchAndFilters) PulseCyan else TextSecondaryDark
                        )
                    }
                }
            }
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
        AnimatedVisibility(
            visible = showSearchAndFilters,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.vlc_media_search_placeholder),
                            style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = PulseCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.testTag("vlc_media_search_clear")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.vlc_media_search_clear_cd),
                                    tint = TextSecondaryDark,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PulseCyan,
                        unfocusedBorderColor = PulseBorder,
                        focusedContainerColor = PulseCardBgElevated,
                        unfocusedContainerColor = PulseCardBgElevated,
                        focusedTextColor = TextPrimaryDark,
                        unfocusedTextColor = TextPrimaryDark
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vlc_media_search_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MediaFilterChip.entries.forEach { chip ->
                        val isSelected = selectedFilter == chip
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) PulseCyan.copy(alpha = 0.2f) else PulseCardBgElevated)
                                .border(
                                    1.dp,
                                    if (isSelected) PulseCyan else PulseBorder,
                                    RoundedCornerShape(8.dp)
                                )
                                .selectable(
                                    selected = isSelected,
                                    role = Role.Tab,
                                    onClick = { selectedFilterName = chip.name }
                                )
                                .testTag("vlc_media_filter_${chip.tagSuffix}")
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(chip.labelRes),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isSelected) PulseCyan else TextSecondaryDark,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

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

        val filteredEntries = remember(browse.entries, searchQuery, selectedFilter) {
            val trimmedQuery = searchQuery.trim()
            browse.entries.filter { entry ->
                val matchesFilter = when (selectedFilter) {
                    MediaFilterChip.ALL -> true
                    MediaFilterChip.VIDEOS -> entry.isDirectory || entry.resolvedMediaKind == VlcMediaKind.VIDEO
                    MediaFilterChip.MUSIC -> entry.isDirectory || entry.resolvedMediaKind == VlcMediaKind.AUDIO
                    MediaFilterChip.SUBS -> entry.isDirectory || entry.resolvedMediaKind == VlcMediaKind.SUBTITLE
                }
                val matchesSearch = trimmedQuery.isEmpty() ||
                    entry.name.contains(trimmedQuery, ignoreCase = true)
                matchesFilter && matchesSearch
            }
        }

        if (filteredEntries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PulseCardBgElevated)
                    .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
                    .padding(14.dp)
                    .testTag("vlc_media_search_empty")
            ) {
                Text(
                    text = stringResource(R.string.vlc_media_search_empty),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                )
            }
            return
        }

        val renderEntryRow: @Composable (VlcMediaEntry) -> Unit = { entry ->
            val isSubtitleActive = entry.resolvedMediaKind == VlcMediaKind.SUBTITLE &&
                vlc.matchesActiveSubtitle(entry.name)
            val isPlaying = isCurrentlyPlayingEntry(entry, vlc)
            MediaEntryRow(
                entry = entry,
                isActiveSubtitle = isSubtitleActive,
                isCurrentlyPlaying = isPlaying,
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

        if (filteredEntries.size > VIRTUALIZE_ENTRY_THRESHOLD) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = filteredEntries,
                    key = { idx, entry -> "entry_${entry.path}_$idx" }
                ) { _, entry ->
                    renderEntryRow(entry)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filteredEntries.forEach { entry ->
                    key(entry.path) {
                        renderEntryRow(entry)
                    }
                }
            }
        }
    }
}

private fun isCurrentlyPlayingEntry(entry: VlcMediaEntry, vlc: VlcStatus): Boolean {
    if (entry.isDirectory || !vlc.hasActiveMedia) return false
    val activeName = vlc.filename.substringAfterLast('/').substringAfterLast('\\').trim()
    if (activeName.isNotBlank() && entry.name.equals(activeName, ignoreCase = true)) {
        return true
    }
    val activeTitle = vlc.title.trim()
    val entryStem = entry.name.substringBeforeLast('.')
    return activeName.isBlank() &&
        activeTitle.isNotBlank() &&
        (entry.name.equals(activeTitle, ignoreCase = true) || entryStem.equals(activeTitle, ignoreCase = true))
}

private fun buildFolderBreadcrumbs(rootFolder: String?, currentFolder: String): List<FolderCrumb> {
    val cleanCurrent = trimTrailingSeparator(currentFolder)
    if (cleanCurrent.isBlank()) return emptyList()
    val separator = if (cleanCurrent.contains('\\')) '\\' else '/'
    val cleanRoot = rootFolder?.let { trimTrailingSeparator(it) }.orEmpty()

    if (cleanRoot.isNotBlank()) {
        val normRoot = cleanRoot.replace('\\', '/').lowercase(Locale.US)
        val normCurrent = cleanCurrent.replace('\\', '/').lowercase(Locale.US)
        if (normCurrent == normRoot || normCurrent.startsWith("$normRoot/")) {
            val rootLabel = VlcStatus.filenameFromPath(cleanRoot, cleanRoot)
            val crumbs = mutableListOf(FolderCrumb(rootLabel, cleanRoot))
            val suffix = cleanCurrent.substring(cleanRoot.length).trimStart('/', '\\')
            if (suffix.isNotEmpty()) {
                var acc = cleanRoot
                suffix.split('/', '\\').filter { it.isNotEmpty() }.forEach { part ->
                    acc = if (acc.endsWith(separator)) "$acc$part" else "$acc$separator$part"
                    crumbs.add(FolderCrumb(part, acc))
                }
            }
            return crumbs
        }
    }

    val parts = cleanCurrent.split('/', '\\').filter { it.isNotEmpty() }
    if (parts.size <= 1) return listOf(FolderCrumb(cleanCurrent, cleanCurrent))
    val crumbs = mutableListOf<FolderCrumb>()
    var acc = if (cleanCurrent.startsWith("/")) "" else ""
    parts.forEachIndexed { idx, part ->
        acc = when {
            idx == 0 && cleanCurrent.startsWith("/") -> "/$part"
            idx == 0 -> part
            else -> "$acc$separator$part"
        }
        val pathForCrumb = if (idx == 0 && part.endsWith(":")) "$part$separator" else acc
        crumbs.add(FolderCrumb(part, pathForCrumb))
    }
    return if (crumbs.size > 4) crumbs.takeLast(4) else crumbs
}

private fun trimTrailingSeparator(path: String): String {
    val trimmed = path.trim()
    if (trimmed.length <= 1) return trimmed
    if (trimmed.length == 3 && trimmed[1] == ':' && (trimmed[2] == '\\' || trimmed[2] == '/')) {
        return trimmed
    }
    return trimmed.trimEnd('/', '\\')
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
