package satti.ibraheem.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.network.VlcArtworkRepository
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.screens.vlc.VLC_VIDEO_EXTENSIONS
import satti.ibraheem.ui.screens.vlc.VlcFloatingPromptsOverlay
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcSecondaryControlsSection
import satti.ibraheem.ui.screens.vlc.VlcSheetsHost
import satti.ibraheem.ui.screens.vlc.VlcStickyMiniPlayer
import satti.ibraheem.ui.screens.vlc.VlcTimelineScrubber
import satti.ibraheem.ui.screens.vlc.VlcTrackArtworkCard
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.viewmodel.LazyAssUiState

private val WIDE_SPLIT_MIN_WIDTH = 760.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VlcScreen(
    state: LazyAssUiState,
    actions: VlcActions,
    modifier: Modifier = Modifier,
    onRequestEndActionConflict: ((PowerAction, VlcEndActionMode) -> Unit)? = null
) {
    val vlc = state.vlcStatus
    // Strip 1s playback ticks so artwork card, controls, and sheets skip recomposing every second
    val staticVlcKey = vlc.copy(timeSeconds = 0L, positionPercent = 0f)
    val staticVlc = remember(staticVlcKey) { staticVlcKey }
    val isPlaying = staticVlc.state == PlaybackState.PLAYING
    val isAdmin = state.deviceRole.equals("admin", ignoreCase = true)

    var showPlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var showTracksSheet by rememberSaveable { mutableStateOf(false) }
    var showEndActionSheet by rememberSaveable { mutableStateOf(false) }
    var showMediaBrowserSheet by rememberSaveable { mutableStateOf(false) }
    var showToolsSheet by rememberSaveable { mutableStateOf(false) }
    var pendingConflictEndAction by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var pendingConflictEndMode by rememberSaveable { mutableStateOf<VlcEndActionMode?>(null) }
    var collapsedNextEpisodePath by rememberSaveable { mutableStateOf<String?>(null) }
    var hiddenNextEpisodePath by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(isAdmin) {
        if (!isAdmin) {
            showEndActionSheet = false
            pendingConflictEndAction = null
            pendingConflictEndMode = null
        }
    }

    LaunchedEffect(staticVlc.filename, staticVlc.nextEpisode?.path) {
        val activeNextPath = staticVlc.nextEpisode?.path
        if (collapsedNextEpisodePath != null && collapsedNextEpisodePath != activeNextPath) {
            collapsedNextEpisodePath = null
        }
        if (hiddenNextEpisodePath != null && hiddenNextEpisodePath != activeNextPath) {
            hiddenNextEpisodePath = null
        }
    }

    val isVideoMedia = remember(staticVlc.filename, staticVlc.subtitleTracks, staticVlc.isFullscreen) {
        val lower = staticVlc.filename.lowercase()
        staticVlc.isFullscreen ||
            staticVlc.subtitleTracks.isNotEmpty() ||
            VLC_VIDEO_EXTENSIONS.any { lower.endsWith(it) }
    }

    val context = LocalContext.current
    val artworkRepository = remember(context) { VlcArtworkRepository.getInstance(context) }
    val artworkBitmap by produceState<Bitmap?>(
        initialValue = null,
        state.effectiveProfile?.id,
        staticVlc.artworkMediaKey,
        state.isSimulatedMode
    ) {
        value = if (staticVlc.artworkMediaKey.isBlank()) {
            null
        } else {
            artworkRepository.loadArtwork(
                profile = state.effectiveProfile,
                vlcStatus = staticVlc,
                isSimulatedMode = state.isSimulatedMode,
                deviceId = state.deviceId,
                deviceName = state.deviceName
            )
        }
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isCompactHeight = maxHeight < 680.dp
        val isWideSplit = maxWidth >= WIDE_SPLIT_MIN_WIDTH
        val artworkSize = if (isCompactHeight && !isWideSplit) 112.dp else 142.dp
        val pullToRefreshState = rememberPullToRefreshState()
        val itemSpacing = if (isCompactHeight) 12.dp else 16.dp

        val resumeState = staticVlc.resumeState
        val nextEpisode = staticVlc.nextEpisode
        val currentVlc by rememberUpdatedState(vlc)
        val highlightNextEpisode by remember {
            derivedStateOf {
                currentVlc.resumeState == null && currentVlc.shouldHighlightNextEpisodeBanner
            }
        }
        val isNextEpisodeHidden = nextEpisode != null && hiddenNextEpisodePath == nextEpisode.path
        val isNextEpisodeCollapsed = nextEpisode != null && collapsedNextEpisodePath == nextEpisode.path
        val showFloatingResume = resumeState != null
        val showNextEpisodeSection = !showFloatingResume &&
            highlightNextEpisode &&
            nextEpisode != null &&
            !isNextEpisodeHidden
        val showFloatingNextExpanded = showNextEpisodeSection && !isNextEpisodeCollapsed
        val showFloatingNextPill = showNextEpisodeSection && isNextEpisodeCollapsed
        val floatingBottomListPadding by animateDpAsState(
            targetValue = when {
                showFloatingResume -> 108.dp
                showFloatingNextExpanded -> 152.dp
                showFloatingNextPill -> 72.dp
                else -> 12.dp
            },
            label = "vlc_floating_bottom_padding"
        )
        val hasExpandedBottomPrompt by rememberUpdatedState(showFloatingResume || showFloatingNextExpanded)
        val showMiniPlayer by remember(isWideSplit, isCompactHeight, staticVlc.isConnected) {
            derivedStateOf {
                if (isWideSplit || !staticVlc.isConnected || (isCompactHeight && hasExpandedBottomPrompt)) {
                    false
                } else {
                    val visibleInfo = listState.layoutInfo.visibleItemsInfo
                    if (visibleInfo.isEmpty() || listState.firstVisibleItemIndex == 0) {
                        false
                    } else {
                        visibleInfo.none { it.key == "vlc_track_artwork" || it.key == "vlc_target_header" }
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = state.isManualRefreshing,
            onRefresh = actions.onRefreshConnection,
            state = pullToRefreshState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullToRefreshState,
                    isRefreshing = state.isManualRefreshing,
                    containerColor = PulseCardBgElevated,
                    color = PulseCyan,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("vlc_pull_to_refresh")
        ) {
            if (isWideSplit) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .testTag("vlc_split_layout"),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1.05f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 10.dp, bottom = floatingBottomListPadding),
                        verticalArrangement = Arrangement.spacedBy(itemSpacing)
                    ) {
                        item(key = "vlc_target_header") {
                            val profile = state.effectiveProfile
                            VlcTargetHeader(
                                profileLabel = profile?.name ?: (profile?.host ?: "127.0.0.1"),
                                isOnline = state.isVlcOnline,
                                isCheckingConnection = state.isCheckingConnection,
                                onOpenDetails = actions.onOpenConnectionDetails,
                                onRefresh = actions.onRefreshConnection
                            )
                        }

                        item(key = "vlc_track_artwork") {
                            VlcTrackArtworkCard(
                                vlc = staticVlc,
                                isPlaying = isPlaying,
                                isVideoMedia = isVideoMedia,
                                isCompactHeight = false,
                                artworkSize = artworkSize,
                                artworkBitmap = artworkBitmap,
                                playlistCount = state.vlcPlaylist.size,
                                onOpenTracks = { showTracksSheet = true },
                                onOpenPlaylist = {
                                    actions.onFetchPlaylist()
                                    showPlaylistSheet = true
                                },
                                onOpenEndAction = { showEndActionSheet = true },
                                onOpenMediaBrowser = {
                                    actions.onBrowseMedia(null)
                                    showMediaBrowserSheet = true
                                },
                                onOpenTools = { showToolsSheet = true },
                                showEndAction = isAdmin
                            )
                        }

                        item(key = "vlc_timeline_scrubber") {
                            VlcTimelineScrubber(
                                vlc = vlc,
                                onSeekPosition = actions.onSeekPosition,
                                onScrubHaptic = actions.onTimelineScrubHaptic
                            )
                        }

                        item(key = "vlc_player_controls") {
                            VlcPlayerControls(
                                vlc = staticVlc,
                                vlcSeekSeconds = state.vlcSeekSeconds,
                                onTogglePlayPause = actions.onTogglePlayPause,
                                onStop = actions.onStop,
                                onNext = actions.onNext,
                                onPrevious = actions.onPrevious,
                                onSeekDelta = actions.onSeekDelta,
                                onSetVlcVolume = actions.onSetVlcVolume,
                                onVlcVolumeSliderTick = actions.onVlcVolumeSliderTick,
                                onToggleFullscreen = actions.onToggleFullscreen,
                                onToggleShuffle = actions.onToggleShuffle,
                                onCycleRepeatMode = actions.onCycleRepeatMode,
                                onSetPlaybackRate = actions.onSetPlaybackRate,
                                onSetSeekSeconds = actions.onSetSeekSeconds,
                                showSecondaryControls = false
                            )
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight(),
                        contentPadding = PaddingValues(top = 10.dp, bottom = floatingBottomListPadding),
                        verticalArrangement = Arrangement.spacedBy(itemSpacing)
                    ) {
                        vlcBannerItems(
                            state = state,
                            staticVlc = staticVlc,
                            isAdmin = isAdmin,
                            actions = actions,
                            onOpenEndActionSheet = { showEndActionSheet = true },
                            onOpenMediaBrowserSheet = {
                                actions.onBrowseMedia(null)
                                showMediaBrowserSheet = true
                            }
                        )

                        item(key = "vlc_secondary_controls") {
                            VlcSecondaryControlsSection(
                                vlc = staticVlc,
                                vlcSeekSeconds = state.vlcSeekSeconds,
                                onSetVlcVolume = actions.onSetVlcVolume,
                                onVlcVolumeSliderTick = actions.onVlcVolumeSliderTick,
                                onSetPlaybackRate = actions.onSetPlaybackRate,
                                onSetSeekSeconds = actions.onSetSeekSeconds,
                                compactTuningByDefault = false
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp)
                        .testTag("vlc_lazy_column"),
                    contentPadding = PaddingValues(top = 10.dp, bottom = floatingBottomListPadding),
                    verticalArrangement = Arrangement.spacedBy(itemSpacing)
                ) {
                    item(key = "vlc_target_header") {
                        val profile = state.effectiveProfile
                        VlcTargetHeader(
                            profileLabel = profile?.name ?: (profile?.host ?: "127.0.0.1"),
                            isOnline = state.isVlcOnline,
                            isCheckingConnection = state.isCheckingConnection,
                            onOpenDetails = actions.onOpenConnectionDetails,
                            onRefresh = actions.onRefreshConnection
                        )
                    }

                    vlcBannerItems(
                        state = state,
                        staticVlc = staticVlc,
                        isAdmin = isAdmin,
                        actions = actions,
                        onOpenEndActionSheet = { showEndActionSheet = true },
                        onOpenMediaBrowserSheet = {
                            actions.onBrowseMedia(null)
                            showMediaBrowserSheet = true
                        }
                    )

                    item(key = "vlc_track_artwork") {
                        VlcTrackArtworkCard(
                            vlc = staticVlc,
                            isPlaying = isPlaying,
                            isVideoMedia = isVideoMedia,
                            isCompactHeight = isCompactHeight,
                            artworkSize = artworkSize,
                            artworkBitmap = artworkBitmap,
                            playlistCount = state.vlcPlaylist.size,
                            onOpenTracks = { showTracksSheet = true },
                            onOpenPlaylist = {
                                actions.onFetchPlaylist()
                                showPlaylistSheet = true
                            },
                            onOpenEndAction = { showEndActionSheet = true },
                            onOpenMediaBrowser = {
                                actions.onBrowseMedia(null)
                                showMediaBrowserSheet = true
                            },
                            onOpenTools = { showToolsSheet = true },
                            showEndAction = isAdmin
                        )
                    }

                    item(key = "vlc_timeline_scrubber") {
                        VlcTimelineScrubber(
                            vlc = vlc,
                            onSeekPosition = actions.onSeekPosition,
                            onScrubHaptic = actions.onTimelineScrubHaptic
                        )
                    }

                    item(key = "vlc_player_controls") {
                        VlcPlayerControls(
                            vlc = staticVlc,
                            vlcSeekSeconds = state.vlcSeekSeconds,
                            onTogglePlayPause = actions.onTogglePlayPause,
                            onStop = actions.onStop,
                            onNext = actions.onNext,
                            onPrevious = actions.onPrevious,
                            onSeekDelta = actions.onSeekDelta,
                            onSetVlcVolume = actions.onSetVlcVolume,
                            onVlcVolumeSliderTick = actions.onVlcVolumeSliderTick,
                            onToggleFullscreen = actions.onToggleFullscreen,
                            onToggleShuffle = actions.onToggleShuffle,
                            onCycleRepeatMode = actions.onCycleRepeatMode,
                            onSetPlaybackRate = actions.onSetPlaybackRate,
                            onSetSeekSeconds = actions.onSetSeekSeconds,
                            compactTuningByDefault = isCompactHeight
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = showMiniPlayer,
                enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it },
                exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { -it },
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                VlcStickyMiniPlayer(
                    vlc = vlc,
                    vlcSeekSeconds = state.vlcSeekSeconds,
                    onScrollToTop = {
                        coroutineScope.launch { listState.animateScrollToItem(0) }
                    },
                    onTogglePlayPause = actions.onTogglePlayPause,
                    onSeekDelta = actions.onSeekDelta
                )
            }

            VlcFloatingPromptsOverlay(
                resumeState = resumeState,
                audioTracks = staticVlc.audioTracks,
                subtitleTracks = staticVlc.subtitleTracks,
                nextEpisode = nextEpisode,
                showNextEpisodeSection = showNextEpisodeSection,
                isNextEpisodeCollapsed = isNextEpisodeCollapsed,
                onResumePlayback = actions.onResumePlayback,
                onDismissResumePrompt = actions.onDismissResumePrompt,
                onPlayNextEpisode = { path ->
                    collapsedNextEpisodePath = null
                    hiddenNextEpisodePath = null
                    actions.onPlayNextEpisode(path)
                },
                onCollapseNextEpisode = {
                    nextEpisode?.let { collapsedNextEpisodePath = it.path }
                },
                onExpandNextEpisode = {
                    collapsedNextEpisodePath = null
                },
                onHideNextEpisode = {
                    nextEpisode?.let { hiddenNextEpisodePath = it.path }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    VlcSheetsHost(
        state = state,
        staticVlc = staticVlc,
        isAdmin = isAdmin,
        actions = actions,
        showPlaylistSheet = showPlaylistSheet,
        onDismissPlaylistSheet = { showPlaylistSheet = false },
        showTracksSheet = showTracksSheet,
        onDismissTracksSheet = { showTracksSheet = false },
        showEndActionSheet = showEndActionSheet,
        onDismissEndActionSheet = { showEndActionSheet = false },
        pendingConflictEndAction = pendingConflictEndAction,
        pendingConflictEndMode = pendingConflictEndMode,
        onRequestEndActionConflict = { act, mode ->
            if (onRequestEndActionConflict != null) {
                onRequestEndActionConflict(act, mode)
            } else {
                pendingConflictEndAction = act
                pendingConflictEndMode = mode
            }
        },
        onClearEndActionConflict = {
            pendingConflictEndAction = null
            pendingConflictEndMode = null
        },
        showMediaBrowserSheet = showMediaBrowserSheet,
        onDismissMediaBrowserSheet = { showMediaBrowserSheet = false },
        showToolsSheet = showToolsSheet,
        onDismissToolsSheet = { showToolsSheet = false }
    )
}
