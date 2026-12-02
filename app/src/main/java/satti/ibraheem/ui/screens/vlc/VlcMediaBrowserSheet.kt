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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaKind
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulsePurple
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VlcMediaBrowserSheet(
    show: Boolean,
    browse: VlcMediaBrowseResult,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onBrowse: (String?) -> Unit,
    onOpenMediaPath: (String, Boolean) -> Unit,
    onOpenStreamUrl: (String, Boolean) -> Unit,
    onLoadSubtitlePath: (String) -> Unit = {},
    onRemoveRecent: (String, String) -> Unit = { _, _ -> },
    onClearRecent: () -> Unit = {}
) {
    if (!show) return

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var streamUrlInput by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(show) {
        if (show) {
            onBrowse(browse.currentFolder)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PulseCardBg,
        contentColor = TextPrimaryDark,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.vlc_media_title),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                color = TextPrimaryDark
                            )
                        )
                        Text(
                            text = stringResource(R.string.vlc_media_subtitle),
                            style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                        )
                    }
                }

                IconButton(
                    onClick = { onBrowse(browse.currentFolder) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("vlc_media_refresh_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = PulseCyan,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.vlc_media_refresh_cd),
                            tint = PulseCyan
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Mode Tabs: Folders | Recent | Stream URL
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BrowserTabButton(
                    label = stringResource(R.string.vlc_media_tab_folders),
                    selected = selectedTab == 0,
                    accent = PulseCyan,
                    onClick = { selectedTab = 0 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vlc_media_tab_folders")
                )
                BrowserTabButton(
                    label = stringResource(R.string.vlc_media_tab_recent),
                    selected = selectedTab == 1,
                    accent = PulseAmber,
                    onClick = { selectedTab = 1 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vlc_media_tab_recent")
                )
                BrowserTabButton(
                    label = stringResource(R.string.vlc_media_tab_stream),
                    selected = selectedTab == 2,
                    accent = PulseCyan,
                    onClick = { selectedTab = 2 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vlc_media_tab_stream")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            when (selectedTab) {
                0 -> {
                    FoldersTabContent(
                        browse = browse,
                        isLoading = isLoading,
                        onBrowse = onBrowse,
                        onOpenMediaPath = { path, enqueue ->
                            onOpenMediaPath(path, enqueue)
                            if (!enqueue) onDismiss()
                        },
                        onLoadSubtitlePath = onLoadSubtitlePath,
                        onSwitchToStreamTab = { selectedTab = 2 }
                    )
                }

                1 -> {
                    RecentTabContent(
                        browse = browse,
                        onPlayOrQueue = { target, mediaType, enqueue ->
                            if (mediaType.equals("stream", ignoreCase = true)) {
                                onOpenStreamUrl(target, enqueue)
                            } else {
                                onOpenMediaPath(target, enqueue)
                            }
                            if (!enqueue) onDismiss()
                        },
                        onRemoveRecent = onRemoveRecent,
                        onClearRecent = onClearRecent
                    )
                }

                else -> {
                    StreamTabContent(
                        streamUrlInput = streamUrlInput,
                        onUrlChange = { streamUrlInput = it },
                        onPlayNow = {
                            val trimmed = streamUrlInput.trim()
                            if (trimmed.isNotEmpty()) {
                                onOpenStreamUrl(trimmed, false)
                                onDismiss()
                            }
                        },
                        onEnqueue = {
                            val trimmed = streamUrlInput.trim()
                            if (trimmed.isNotEmpty()) {
                                onOpenStreamUrl(trimmed, true)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowserTabButton(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) accent.copy(alpha = 0.16f) else PulseCardBgElevated)
            .border(
                1.dp,
                if (selected) accent else PulseBorder,
                RoundedCornerShape(10.dp)
            )
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                color = if (selected) accent else TextSecondaryDark,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FoldersTabContent(
    browse: VlcMediaBrowseResult,
    isLoading: Boolean,
    onBrowse: (String?) -> Unit,
    onOpenMediaPath: (String, Boolean) -> Unit,
    onLoadSubtitlePath: (String) -> Unit,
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
    } else if (browse.entries.isEmpty() && !isLoading) {
        Text(
            text = stringResource(R.string.vlc_media_entries_empty),
            style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark),
            modifier = Modifier
                .padding(vertical = 8.dp)
                .testTag("vlc_media_entries_empty")
        )
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            browse.entries.forEach { entry ->
                MediaEntryRow(
                    entry = entry,
                    onClick = {
                        when {
                            entry.isDirectory -> onBrowse(entry.path)
                            entry.resolvedMediaKind == VlcMediaKind.SUBTITLE -> onLoadSubtitlePath(entry.path)
                            else -> onOpenMediaPath(entry.path, false)
                        }
                    },
                    onEnqueue = {
                        onOpenMediaPath(entry.path, true)
                    }
                )
            }
        }
    }
}

@Composable
private fun MediaEntryRow(
    entry: VlcMediaEntry,
    onClick: () -> Unit,
    onEnqueue: () -> Unit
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PulseCardBgElevated)
            .border(1.dp, PulseBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("vlc_media_entry_${entry.name}")
            .padding(start = 14.dp, end = if (showEnqueue) 4.dp else 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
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
                    fontWeight = if (entry.isDirectory) FontWeight.SemiBold else FontWeight.Medium
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val meta = when {
                entry.isDirectory -> stringResource(R.string.vlc_media_folder_type)
                entry.sizeBytes > 0L && extClean.isNotEmpty() ->
                    "${extClean.uppercase(Locale.US)} • ${formatFileSize(entry.sizeBytes)}"
                entry.sizeBytes > 0L -> formatFileSize(entry.sizeBytes)
                extClean.isNotEmpty() -> extClean.uppercase(Locale.US)
                else -> stringResource(R.string.vlc_media_file_type)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (badgeLabel != null) {
                    MediaTypeBadge(
                        label = badgeLabel,
                        color = accentColor,
                        modifier = Modifier.testTag("vlc_media_type_badge_${entry.name}")
                    )
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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
}

@Composable
private fun MediaTypeBadge(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = color,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun RecentTabContent(
    browse: VlcMediaBrowseResult,
    onPlayOrQueue: (String, String, Boolean) -> Unit,
    onRemoveRecent: (String, String) -> Unit,
    onClearRecent: () -> Unit
) {
    val recentItems = browse.recent.take(4)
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
                Icon(
                    imageVector = Icons.Default.History,
                    contentDescription = null,
                    tint = TextMutedDark
                )
                Text(
                    text = stringResource(R.string.vlc_media_recent_empty),
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
        }
    } else {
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
                        Text(
                            text = if (isStream) item.target else stringResource(R.string.vlc_media_local_file),
                            style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
private fun StreamTabContent(
    streamUrlInput: String,
    onUrlChange: (String) -> Unit,
    onPlayNow: () -> Unit,
    onEnqueue: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.vlc_media_stream_header),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                color = PulseCyan,
                letterSpacing = 1.sp
            )
        )
        Text(
            text = stringResource(R.string.vlc_media_stream_desc),
            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
        )

        OutlinedTextField(
            value = streamUrlInput,
            onValueChange = onUrlChange,
            singleLine = true,
            label = { Text(stringResource(R.string.vlc_media_stream_label)) },
            placeholder = { Text(stringResource(R.string.vlc_media_stream_placeholder)) },
            trailingIcon = {
                if (streamUrlInput.isNotEmpty()) {
                    IconButton(
                        onClick = { onUrlChange("") },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = stringResource(R.string.vlc_media_clear_url_cd)
                        )
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = PulseCyan,
                unfocusedBorderColor = PulseBorder,
                focusedTextColor = TextPrimaryDark,
                unfocusedTextColor = TextPrimaryDark,
                focusedLabelColor = PulseCyan,
                unfocusedLabelColor = TextMutedDark
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("vlc_stream_url_input")
        )

        val isValidInput = streamUrlInput.trim().isNotEmpty()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onPlayNow,
                enabled = isValidInput,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = Color(0xFF04101D)
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("vlc_stream_play_button")
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(R.string.vlc_media_play_now),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }

            OutlinedButton(
                onClick = onEnqueue,
                enabled = isValidInput,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseAmber),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("vlc_stream_queue_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.PlaylistAdd,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = stringResource(R.string.vlc_media_queue),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}
