package satti.ibraheem.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import satti.ibraheem.R
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.network.VlcArtworkRepository
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.components.ActionConflictDialog
import satti.ibraheem.ui.screens.vlc.VLC_VIDEO_EXTENSIONS
import satti.ibraheem.ui.screens.vlc.VlcEndActionSheet
import satti.ibraheem.ui.screens.vlc.VlcMediaBrowserSheet
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcPlaylistSheet
import satti.ibraheem.ui.screens.vlc.VlcTimelineScrubber
import satti.ibraheem.ui.screens.vlc.VlcToolsSheet
import satti.ibraheem.ui.screens.vlc.VlcTrackArtworkCard
import satti.ibraheem.ui.screens.vlc.VlcTrackSelectorSheet
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.viewmodel.LazyAssUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VlcScreen(
    state: LazyAssUiState,
    actions: VlcActions,
    modifier: Modifier = Modifier
) {
    val vlc = state.vlcStatus
    val isPlaying = vlc.state == PlaybackState.PLAYING
    val isAdmin = state.deviceRole.equals("admin", ignoreCase = true)

    var showPlaylistSheet by rememberSaveable { mutableStateOf(false) }
    var showTracksSheet by rememberSaveable { mutableStateOf(false) }
    var showEndActionSheet by rememberSaveable { mutableStateOf(false) }
    var showMediaBrowserSheet by rememberSaveable { mutableStateOf(false) }
    var showToolsSheet by rememberSaveable { mutableStateOf(false) }
    var pendingConflictEndAction by rememberSaveable { mutableStateOf<PowerAction?>(null) }
    var pendingConflictEndMode by rememberSaveable { mutableStateOf<VlcEndActionMode?>(null) }

    LaunchedEffect(isAdmin) {
        if (!isAdmin) {
            showEndActionSheet = false
            pendingConflictEndAction = null
            pendingConflictEndMode = null
        }
    }

    val isVideoMedia = remember(vlc.filename, vlc.subtitleTracks, vlc.isFullscreen) {
        val lower = vlc.filename.lowercase()
        vlc.isFullscreen || vlc.subtitleTracks.isNotEmpty() || VLC_VIDEO_EXTENSIONS.any { lower.endsWith(it) }
    }

    val context = LocalContext.current
    val artworkRepository = remember(context) { VlcArtworkRepository.getInstance(context) }
    val artworkBitmap by produceState<Bitmap?>(
        initialValue = null,
        state.effectiveProfile?.id,
        vlc.artworkMediaKey,
        state.isSimulatedMode
    ) {
        value = if (vlc.artworkMediaKey.isBlank()) {
            null
        } else {
            artworkRepository.loadArtwork(
                profile = state.effectiveProfile,
                vlcStatus = vlc,
                isSimulatedMode = state.isSimulatedMode,
                deviceId = state.deviceId,
                deviceName = state.deviceName
            )
        }
    }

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
                contentPadding = PaddingValues(top = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 12.dp else 16.dp)
            ) {
        // Target Header Card
        item(key = "vlc_target_header") {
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
            item(key = "vlc_demo_strip") {
                VlcDemoShowcaseStrip(
                    vlc = vlc,
                    onCycleSample = actions.onCycleDemoVlc,
                    onExitDemo = actions.onExitDemo
                )
            }
        }

        // Controlled Exponential Backoff Reconnection Banner
        if (state.reconnectionState.isReconnecting || state.reconnectionState.hasExhaustedRetries) {
            item(key = "vlc_reconnection_banner") {
                VlcReconnectionBanner(
                    reconnectionState = state.reconnectionState,
                    onRefresh = actions.onRefreshConnection
                )
            }
        }

        // Multiple VLC Windows / Orphaned HTTP Diagnostic Banner
        if (!vlc.vlcInstanceWarning.isNullOrBlank() || vlc.vlcInstanceCount > 1) {
            item(key = "vlc_instance_warning") {
                val fallbackMsg = if (vlc.isConnected) {
                    stringResource(
                        R.string.vlc_fallback_multi_online,
                        vlc.vlcInstanceCount,
                        vlc.vlcPort ?: state.effectiveProfile?.vlcPort ?: 8080
                    )
                } else {
                    stringResource(R.string.vlc_fallback_multi_offline, vlc.vlcInstanceCount)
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
            item(key = "vlc_end_action_banner") {
                VlcEndActionBanner(
                    endAction = vlc.endAction,
                    onOpenSheet = { showEndActionSheet = true },
                    onCancel = actions.onCancelEndAction,
                    canCancel = isAdmin
                )
            }
        }

        // Launch VLC & Media Quick-Launch Card when VLC is Offline
        if (!vlc.isConnected) {
            item(key = "vlc_offline_launch") {
                VlcOfflineLaunchCard(
                    vlcInstalled = vlc.vlcInstalled,
                    isLaunching = state.isLaunchingVlc,
                    hasSelectedProfile = state.effectiveProfile != null,
                    onLaunchVlc = actions.onLaunchVlc,
                    onOpenMediaBrowser = {
                        actions.onBrowseMedia(null)
                        showMediaBrowserSheet = true
                    },
                    isCompanionOnline = state.isCompanionOnline || state.isSimulatedMode,
                    isSearchingMovedPc = state.isSearchingMovedPc,
                    onFindMovedPc = actions.onFindMovedPc
                )
            }
        }

        // Animated Media Artwork & Track Info Card
        item(key = "vlc_track_artwork") {
            VlcTrackArtworkCard(
                vlc = vlc,
                isPlaying = isPlaying,
                isVideoMedia = isVideoMedia,
                isCompactHeight = isCompactHeight,
                artworkSize = artworkSize,
                artworkBitmap = artworkBitmap,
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

        // Timeline Scrubber Component
        item(key = "vlc_timeline_scrubber") {
            VlcTimelineScrubber(
                vlc = vlc,
                onSeekPosition = actions.onSeekPosition
            )
        }

        // Transport Controls, Volume, Speed, and Seek Steps
        item(key = "vlc_player_controls") {
            VlcPlayerControls(
                vlc = vlc,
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
        isAdmin = isAdmin,
        isSimulatedMode = state.isSimulatedMode,
        onDismiss = { showEndActionSheet = false },
        onArmEndAction = { selectedAction, selectedMode ->
            if (state.scheduledShutdownSecondsRemaining != null) {
                pendingConflictEndAction = selectedAction
                pendingConflictEndMode = selectedMode
            } else {
                actions.onArmEndAction(selectedAction, selectedMode)
            }
        },
        onCancelEndAction = actions.onCancelEndAction
    )

    val conflictAction = pendingConflictEndAction
    val conflictMode = pendingConflictEndMode
    if (conflictAction != null && conflictMode != null) {
        val activeLines = buildList {
            state.scheduledShutdownSecondsRemaining?.let { secs ->
                add(
                    stringResource(
                        R.string.action_conflict_sched_item,
                        state.scheduledPowerAction.title,
                        PowerScheduleNotificationManager.formatRemainingDuration(secs)
                    )
                )
            }
        }
        ActionConflictDialog(
            activeActionDescriptions = activeLines,
            newActionDescription = stringResource(
                R.string.action_conflict_new_vlc,
                conflictAction.title,
                conflictMode.label
            ),
            onConfirm = {
                actions.onReplaceWithVlcEndAction(conflictAction, conflictMode)
                pendingConflictEndAction = null
                pendingConflictEndMode = null
            },
            onDismiss = {
                pendingConflictEndAction = null
                pendingConflictEndMode = null
            }
        )
    }

    // Media Folder, Recent & Stream Browser Bottom Sheet
    VlcMediaBrowserSheet(
        show = showMediaBrowserSheet,
        browse = state.vlcMediaBrowse,
        vlc = vlc,
        isLoading = state.isBrowsingVlcMedia,
        onDismiss = { showMediaBrowserSheet = false },
        onBrowse = actions.onBrowseMedia,
        onOpenMediaPath = actions.onOpenMediaPath,
        onLoadSubtitlePath = actions.onLoadSubtitlePath,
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


