package satti.ibraheem.ui.screens.vlc

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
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
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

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
    onQueueFolder: (String, String) -> Unit = { _, _ -> },
    onClearResume: (String, String, String) -> Unit = { _, _, _ -> },
    onLoadSubtitlePath: (String) -> Unit = {},
    onPlayNextEpisode: (String) -> Unit = {},
    onRemoveRecent: (String, String) -> Unit = { _, _ -> },
    onClearRecent: () -> Unit = {},
    vlc: VlcStatus = VlcStatus()
) {
    if (!show) return

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var streamUrlInput by rememberSaveable { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    val currentShow by rememberUpdatedState(show)
    var isDismissing by remember(show) { mutableStateOf(false) }
    val dismissAnimated: () -> Unit = {
        if (!isDismissing) {
            isDismissing = true
            coroutineScope.launch {
                runCatching { sheetState.hide() }
                onDismiss()
                withFrameNanos { }
                if (currentShow) {
                    isDismissing = false
                    runCatching { sheetState.show() }
                }
            }
        }
    }

    LaunchedEffect(show) {
        if (show) {
            onBrowse(browse.currentFolder)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = PulseCardBg,
        contentColor = TextPrimaryDark,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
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

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val toRight = targetState > initialState
                    (slideInHorizontally(
                        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                    ) { width -> if (toRight) width / 8 else -width / 8 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(
                            animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing)
                        ) { width -> if (toRight) -width / 10 else width / 10 } + fadeOut(tween(130))) using
                        SizeTransform(clip = false)
                },
                label = "vlc_browser_tab_transition"
            ) { tab ->
                when (tab) {
                    0 -> FoldersTabContent(
                        browse = browse,
                        vlc = vlc,
                        isLoading = isLoading,
                        onBrowse = onBrowse,
                        onOpenMediaPath = { path, enqueue ->
                            onOpenMediaPath(path, enqueue)
                            if (!enqueue) dismissAnimated()
                        },
                        onQueueFolder = onQueueFolder,
                        onClearResume = onClearResume,
                        onLoadSubtitlePath = onLoadSubtitlePath,
                        onPlayNextEpisode = { path ->
                            onPlayNextEpisode(path)
                            dismissAnimated()
                        },
                        onSwitchToStreamTab = { selectedTab = 2 }
                    )

                    1 -> RecentTabContent(
                        browse = browse,
                        onPlayOrQueue = { target, mediaType, enqueue ->
                            if (mediaType.equals("stream", ignoreCase = true)) {
                                onOpenStreamUrl(target, enqueue)
                            } else {
                                onOpenMediaPath(target, enqueue)
                            }
                            if (!enqueue) dismissAnimated()
                        },
                        onClearResume = onClearResume,
                        onRemoveRecent = onRemoveRecent,
                        onClearRecent = onClearRecent
                    )

                    else -> StreamTabContent(
                        streamUrlInput = streamUrlInput,
                        onUrlChange = { streamUrlInput = it },
                        onPlayNow = {
                            val trimmed = streamUrlInput.trim()
                            if (trimmed.isNotEmpty()) {
                                onOpenStreamUrl(trimmed, false)
                                dismissAnimated()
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
internal fun MediaTypeBadge(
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
