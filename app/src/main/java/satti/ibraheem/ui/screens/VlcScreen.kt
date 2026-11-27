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
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.PlaybackState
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
                contentPadding = PaddingValues(top = 10.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 12.dp else 16.dp)
            ) {
        // Target Header Card
        item {
            val profile = state.effectiveProfile
            VlcTargetHeader(
                profileLabel = profile?.name ?: (profile?.host ?: "127.0.0.1"),
                isOnline = state.isVlcOnline,
                latencyMs = state.vlcLatencyMs,
                isCheckingConnection = state.isCheckingConnection,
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
                        VlcQuickActionChip(
                            icon = Icons.Default.Subtitles,
                            label = "Subtitles",
                            iconTint = PulseCyan,
                            onClick = { showTracksSheet = true },
                            modifier = Modifier.testTag("vlc_subtitles_button")
                        )

                        VlcQuickActionChip(
                            icon = Icons.AutoMirrored.Filled.QueueMusic,
                            label = "Playlist",
                            iconTint = PulseAmber,
                            onClick = {
                                actions.onFetchPlaylist()
                                showPlaylistSheet = true
                            }
                        )

                        VlcQuickActionChip(
                            icon = Icons.Default.Timer,
                            label = if (vlc.endAction.armed) {
                                "${vlc.endAction.action?.title ?: "Timer"} On"
                            } else {
                                "On Finish"
                            },
                            iconTint = PulseAmber,
                            highlighted = vlc.endAction.armed,
                            onClick = { showEndActionSheet = true },
                            modifier = Modifier.testTag("vlc_end_action_button")
                        )

                        VlcQuickActionChip(
                            icon = Icons.Default.FolderOpen,
                            label = "Browse & Stream",
                            iconTint = PulseCyan,
                            onClick = {
                                actions.onBrowseMedia(null)
                                showMediaBrowserSheet = true
                            },
                            modifier = Modifier.testTag("vlc_media_browser_button")
                        )

                        VlcQuickActionChip(
                            icon = Icons.Default.Tune,
                            label = "Video Tools",
                            iconTint = PulseAmber,
                            onClick = { showToolsSheet = true },
                            modifier = Modifier.testTag("vlc_tools_button")
                        )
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
private fun VlcQuickActionChip(
    icon: ImageVector,
    label: String,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        shape = RoundedCornerShape(10.dp),
        colors = if (highlighted) {
            ButtonDefaults.filledTonalButtonColors(
                containerColor = PulseAmber.copy(alpha = 0.22f),
                contentColor = PulseAmber
            )
        } else {
            ButtonDefaults.filledTonalButtonColors()
        },
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = iconTint
        )
        Spacer(modifier = Modifier.size(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
        )
    }
}

private val VIDEO_EXTENSIONS = listOf(".mp4", ".mkv", ".avi", ".mov", ".webm", ".wmv", ".m4v", ".ts", ".flv")


