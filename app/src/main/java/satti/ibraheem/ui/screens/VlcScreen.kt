package satti.ibraheem.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.screens.vlc.VlcEndActionSheet
import satti.ibraheem.ui.screens.vlc.VlcMediaBrowserSheet
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcPlaylistSheet
import satti.ibraheem.ui.screens.vlc.VlcTimelineScrubber
import satti.ibraheem.ui.screens.vlc.VlcToolsSheet
import satti.ibraheem.ui.screens.vlc.VlcTrackSelectorSheet
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun VlcScreen(
    state: LazyAssUiState,
    actions: VlcActions,
    modifier: Modifier = Modifier
) {
    val vlc = state.vlcStatus
    val isPlaying = vlc.state == PlaybackState.PLAYING

    var showPlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var showTracksSheet by rememberSaveable { mutableStateOf(false) }
    var showEndActionSheet by rememberSaveable { mutableStateOf(false) }
    var showMediaBrowserSheet by rememberSaveable { mutableStateOf(false) }
    var showToolsSheet by rememberSaveable { mutableStateOf(false) }

    val isVideoMedia = remember(vlc.filename, vlc.subtitleTracks, vlc.isFullscreen) {
        val lower = vlc.filename.lowercase()
        vlc.isFullscreen || vlc.subtitleTracks.isNotEmpty() || VIDEO_EXTENSIONS.any { lower.endsWith(it) }
    }

    // Only tick frame animation while actively playing audio (zero frame overhead when paused/video)
    val shouldSpinVinyl = isPlaying && !isVideoMedia
    val vinylRotationState = rememberVinylRotationState(shouldSpin = shouldSpinVinyl)

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isCompactHeight = maxHeight < 680.dp
        val artworkSize = if (isCompactHeight) 112.dp else 142.dp
        val pullToRefreshState = rememberPullToRefreshState()

        PullToRefreshBox(
            isRefreshing = state.isManualRefreshing,
            onRefresh = actions.onRefreshConnection,
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullToRefreshState,
                    isRefreshing = state.isManualRefreshing,
                    containerColor = PulseCardBgElevated,
                    color = PulseAmber,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("vlc_pull_to_refresh")
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 12.dp else 16.dp)
            ) {
        // Target Header Card
        item {
            VlcTargetHeader(
                state = state,
                onOpenDetails = actions.onOpenConnectionDetails,
                onRefresh = actions.onRefreshConnection
            )
        }

        // Compact Interactive Demo Switcher Strip
        if (state.isSimulatedMode) {
            item {
                VlcDemoShowcaseStrip(
                    vlc = vlc,
                    onCycleSample = actions.onCycleDemoVlc,
                    onExitDemo = actions.onExitDemo
                )
            }
        }

        // Controlled Exponential Backoff Reconnection Banner
        if (state.reconnectionState.isReconnecting || state.reconnectionState.hasExhaustedRetries) {
            item {
                VlcReconnectionBanner(
                    reconnectionState = state.reconnectionState,
                    onRefresh = actions.onRefreshConnection
                )
            }
        }

        // Multiple VLC Windows / Orphaned HTTP Diagnostic Banner
        if (!vlc.vlcInstanceWarning.isNullOrBlank() || vlc.vlcInstanceCount > 1) {
            item {
                val fallbackMsg = if (vlc.isConnected) {
                    "${vlc.vlcInstanceCount} VLC windows open — controlling the first window (port ${vlc.vlcPort ?: state.effectiveProfile?.vlcPort ?: 8080})."
                } else {
                    "${vlc.vlcInstanceCount} VLC windows open without an active HTTP listener."
                }
                VlcInstanceWarningBanner(
                    instanceCount = vlc.vlcInstanceCount,
                    isVlcHttpConnected = vlc.isConnected,
                    message = vlc.vlcInstanceWarning ?: fallbackMsg,
                    onRefresh = actions.onRefreshConnection
                )
            }
        }

        // VLC End-of-Playback Sleep/Shutdown Banner
        if (vlc.endAction.armed) {
            item {
                VlcEndActionBanner(
                    endAction = vlc.endAction,
                    onOpenSheet = { showEndActionSheet = true },
                    onCancel = actions.onCancelEndAction
                )
            }
        }

        // Launch VLC & Media Quick-Launch Card when VLC is Offline
        if (!vlc.isConnected) {
            item {
                VlcOfflineLaunchCard(
                    vlcInstalled = vlc.vlcInstalled,
                    isLaunching = state.isLaunchingVlc,
                    hasSelectedProfile = state.effectiveProfile != null,
                    onLaunchVlc = actions.onLaunchVlc,
                    onOpenMediaBrowser = {
                        actions.onBrowseMedia(null)
                        showMediaBrowserSheet = true
                    }
                )
            }
        }

        // Animated Media Artwork & Track Info Card
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("vlc_track_info_card"),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = PulseCardBg),
                border = CardDefaults.outlinedCardBorder()
                    .copy(brush = Brush.verticalGradient(listOf(PulseBorder, PulseBorder)))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(if (isCompactHeight) 16.dp else 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Media Type Pill (Video vs Audio)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background((if (isVideoMedia) PulseCyan else PulseAmber).copy(alpha = 0.14f))
                            .border(
                                1.dp,
                                (if (isVideoMedia) PulseCyan else PulseAmber).copy(alpha = 0.35f),
                                RoundedCornerShape(20.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (isVideoMedia) "VIDEO STREAM" else "AUDIO TRACK",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isVideoMedia) PulseCyan else PulseAmber,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 0.8.sp
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(if (isCompactHeight) 10.dp else 14.dp))

                    // Artwork / Vinyl Graphic
                    Box(
                        modifier = Modifier
                            .size(artworkSize)
                            .clip(CircleShape)
                            .background(PulseCardBgElevated)
                            .border(
                                2.dp,
                                if (isPlaying) (if (isVideoMedia) PulseCyan else PulseAmber) else PulseBorder,
                                CircleShape
                            )
                            .graphicsLayer {
                                rotationZ = if (shouldSpinVinyl) vinylRotationState.value else 0f
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val centerAccent = if (isVideoMedia) PulseCyan else PulseAmber
                        Box(
                            modifier = Modifier
                                .size(if (isCompactHeight) 44.dp else 52.dp)
                                .clip(CircleShape)
                                .background(centerAccent.copy(alpha = 0.2f))
                                .border(1.dp, centerAccent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    isVideoMedia -> Icons.Default.Movie
                                    isPlaying -> Icons.Default.GraphicEq
                                    else -> Icons.Default.MusicNote
                                },
                                contentDescription = null,
                                tint = centerAccent,
                                modifier = Modifier.size(if (isCompactHeight) 22.dp else 26.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(if (isCompactHeight) 12.dp else 16.dp))

                    Text(
                        text = if (vlc.title.isNotBlank()) vlc.title else "No media loaded",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        ),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("vlc_track_title")
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (vlc.artist.isNotBlank()) vlc.artist else if (vlc.album.isNotBlank()) vlc.album else "VLC Media Player",
                        style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondaryDark),
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Media Action Chips: Subtitles / Playlist / On Finish (48dp touch height)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { showTracksSheet = true },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vlc_subtitles_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Subtitles,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = PulseCyan
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Subtitles",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                actions.onFetchPlaylist()
                                showPlaylistSheet = true
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = PulseAmber
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Playlist",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }

                        FilledTonalButton(
                            onClick = { showEndActionSheet = true },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = if (vlc.endAction.armed) {
                                ButtonDefaults.filledTonalButtonColors(
                                    containerColor = PulseAmber.copy(alpha = 0.22f),
                                    contentColor = PulseAmber
                                )
                            } else {
                                ButtonDefaults.filledTonalButtonColors()
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vlc_end_action_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = PulseAmber
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = if (vlc.endAction.armed) {
                                    "${vlc.endAction.action?.title ?: "Timer"} On"
                                } else {
                                    "On Finish"
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                actions.onBrowseMedia(null)
                                showMediaBrowserSheet = true
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vlc_media_browser_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = PulseCyan
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Browse & Stream",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }

                        FilledTonalButton(
                            onClick = { showToolsSheet = true },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("vlc_tools_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = PulseAmber
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = "Video Tools",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }

        // Timeline Scrubber Component
        item {
            VlcTimelineScrubber(
                vlc = vlc,
                onSeekPosition = actions.onSeekPosition
            )
        }

        // Transport Controls, Volume, Speed, and Seek Steps
        item {
            VlcPlayerControls(
                vlc = vlc,
                vlcSeekSeconds = state.vlcSeekSeconds,
                onTogglePlayPause = actions.onTogglePlayPause,
                onStop = actions.onStop,
                onNext = actions.onNext,
                onPrevious = actions.onPrevious,
                onSeekDelta = actions.onSeekDelta,
                onSetVlcVolume = actions.onSetVlcVolume,
                onToggleFullscreen = actions.onToggleFullscreen,
                onSetPlaybackRate = actions.onSetPlaybackRate,
                onSetSeekSeconds = actions.onSetSeekSeconds
            )
        }
    }
        }
    }

    // Playlist Bottom Sheet
    VlcPlaylistSheet(
        show = showPlaylistSheet,
        playlist = state.vlcPlaylist,
        isLoading = state.isLoadingPlaylist,
        onDismiss = { showPlaylistSheet = false },
        onRefresh = actions.onFetchPlaylist,
        onPlayItem = actions.onPlayPlaylistItem,
        onRemoveItem = actions.onRemovePlaylistItem,
        onClearPlaylist = actions.onClearPlaylist
    )

    // Subtitles & Audio Bottom Sheet
    VlcTrackSelectorSheet(
        show = showTracksSheet,
        vlc = vlc,
        onDismiss = { showTracksSheet = false },
        onSetAudioTrack = actions.onSetAudioTrack,
        onSetSubtitleTrack = actions.onSetSubtitleTrack,
        onSetSubtitleScale = actions.onSetSubtitleScale,
        onStepSubtitleScale = actions.onStepSubtitleScale,
        onResetSubtitleScale = actions.onResetSubtitleScale
    )

    // Sleep / Shutdown on VLC Finish Bottom Sheet
    VlcEndActionSheet(
        show = showEndActionSheet,
        vlc = vlc,
        isAdmin = state.deviceRole.equals("admin", ignoreCase = true),
        isSimulatedMode = state.isSimulatedMode,
        onDismiss = { showEndActionSheet = false },
        onArmEndAction = actions.onArmEndAction,
        onCancelEndAction = actions.onCancelEndAction
    )

    // Media Folder, Recent & Stream Browser Bottom Sheet
    VlcMediaBrowserSheet(
        show = showMediaBrowserSheet,
        browse = state.vlcMediaBrowse,
        isLoading = state.isBrowsingVlcMedia,
        onDismiss = { showMediaBrowserSheet = false },
        onBrowse = actions.onBrowseMedia,
        onOpenMediaPath = actions.onOpenMediaPath,
        onOpenStreamUrl = actions.onOpenStreamUrl,
        onRemoveRecent = actions.onRemoveRecentMedia,
        onClearRecent = actions.onClearRecentMedia
    )

    // Aspect Ratio & Crop Tools Bottom Sheet
    VlcToolsSheet(
        show = showToolsSheet,
        vlc = vlc,
        onDismiss = { showToolsSheet = false },
        onSetAspectRatio = actions.onSetAspectRatio,
        onCycleAspectRatio = actions.onCycleAspectRatio,
        onCycleCrop = actions.onCycleCrop,
        onResetCrop = actions.onResetCrop
    )
}

@Composable
private fun rememberVinylRotationState(shouldSpin: Boolean): State<Float> {
    if (!shouldSpin) {
        return remember { mutableFloatStateOf(0f) }
    }
    val infiniteTransition = rememberInfiniteTransition(label = "vinyl_spin")
    return infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "vinyl_angle"
    )
}

@Composable
private fun VlcTargetHeader(
    state: LazyAssUiState,
    onOpenDetails: () -> Unit,
    onRefresh: () -> Unit
) {
    val profile = state.effectiveProfile
    val isOnline = state.isVlcOnline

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
                text = "VLC • ${profile?.name ?: (profile?.host ?: "127.0.0.1")}",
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
            if (isOnline && state.vlcLatencyMs != null) {
                Text(
                    text = "${state.vlcLatencyMs}ms",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseAmber,
                        fontWeight = FontWeight.SemiBold
                    ),
                    modifier = Modifier.clickable(onClick = onOpenDetails)
                )
            }
            Text(
                text = if (isOnline) "Ready" else "Offline",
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
                if (state.isCheckingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = PulseAmber,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Refresh VLC Connection",
                        tint = PulseAmber,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VlcDemoShowcaseStrip(
    vlc: satti.ibraheem.model.VlcStatus,
    onCycleSample: () -> Unit,
    onExitDemo: () -> Unit
) {
    val sampleLabel = when {
        !vlc.isConnected -> "Offline"
        vlc.subtitleTracks.isEmpty() -> "Music (FLAC)"
        else -> "Video (MKV)"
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
                text = "Demo: $sampleLabel",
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
                    text = "Switch Sample",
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
                    contentDescription = "Exit Demo Mode",
                    tint = PulseRose,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun VlcReconnectionBanner(
    reconnectionState: satti.ibraheem.model.ReconnectionState,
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
                            "Reconnecting in ${reconnectionState.nextRetrySeconds}s..."
                        } else {
                            "Auto-reconnect exhausted (${reconnectionState.maxAttempts} attempts)"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (reconnectionState.isReconnecting) PulseAmber else PulseRose
                        )
                    )
                    Text(
                        text = if (reconnectionState.isReconnecting) {
                            "Attempt ${reconnectionState.attempt} of ${reconnectionState.maxAttempts} with exponential backoff"
                        } else {
                            "Connection lost after ${reconnectionState.maxAttempts} attempts. Tap Refresh."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                    )
                }
            }

            TextButton(
                onClick = onRefresh,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (reconnectionState.isReconnecting) PulseAmber else PulseRose
                )
            ) {
                Text("Refresh", fontWeight = FontWeight.Bold)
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
            "VLC HTTP Offline ($instanceCount Windows Open)"
        !isVlcHttpConnected && instanceCount == 1 ->
            "VLC HTTP Interface Disabled"
        instanceCount > 1 ->
            "$instanceCount VLC Windows Open"
        else ->
            "VLC Instance Notice"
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
                Text("Refresh", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun VlcEndActionBanner(
    endAction: VlcEndActionState,
    onOpenSheet: () -> Unit,
    onCancel: () -> Unit
) {
    val actionTitle = endAction.action?.title ?: "Power Action"
    val modeLabel = endAction.mode?.label ?: "When VLC finishes"
    val isCountingDown = endAction.countdownSecondsRemaining != null
    val accent = if (isCountingDown) PulseRose else PulseAmber

    val headline = if (isCountingDown) {
        "$actionTitle in ${endAction.countdownSecondsRemaining}s"
    } else {
        "On Finish: $actionTitle Armed"
    }
    val subtitle = when {
        isCountingDown -> "Playback finished ($modeLabel). Tap Cancel to abort."
        !endAction.warning.isNullOrBlank() -> "${endAction.warning}"
        else -> "$modeLabel • ${endAction.graceSeconds}s grace countdown"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.44f), RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenSheet)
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
            TextButton(
                onClick = onCancel,
                colors = ButtonDefaults.textButtonColors(contentColor = accent),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("vlc_end_action_cancel_button")
            ) {
                Text("Cancel", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun VlcOfflineLaunchCard(
    vlcInstalled: Boolean,
    isLaunching: Boolean,
    hasSelectedProfile: Boolean,
    onLaunchVlc: () -> Unit,
    onOpenMediaBrowser: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vlc_offline_launch_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.verticalGradient(listOf(PulseCyan.copy(alpha = 0.45f), PulseBorder)))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (vlcInstalled) "VLC is offline on your PC" else "VLC not detected on PC",
                style = MaterialTheme.typography.titleSmall.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = when {
                    !hasSelectedProfile -> "Add or select a PC in Devices to launch VLC or browse media."
                    vlcInstalled -> "Launch VLC remotely with HTTP control enabled, or open a file or stream URL straight into VLC."
                    else -> "Install VLC Media Player on your PC to enable remote launch and playback."
                },
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onLaunchVlc,
                    enabled = hasSelectedProfile && vlcInstalled && !isLaunching,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = Color(0xFF04101D)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("vlc_launch_button")
                ) {
                    if (isLaunching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color(0xFF04101D),
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = "Launching...",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = if (vlcInstalled) "Launch VLC" else "VLC Not Detected",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedButton(
                    onClick = onOpenMediaBrowser,
                    enabled = hasSelectedProfile && vlcInstalled,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseAmber),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("vlc_offline_browse_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = "Open Media",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private val VIDEO_EXTENSIONS = listOf(".mp4", ".mkv", ".avi", ".mov", ".webm", ".wmv", ".m4v", ".ts", ".flv")


