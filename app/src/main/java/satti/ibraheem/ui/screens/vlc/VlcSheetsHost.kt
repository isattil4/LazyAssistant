package satti.ibraheem.ui.screens.vlc

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.components.ActionConflictDialog
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun VlcSheetsHost(
    state: LazyAssUiState,
    staticVlc: VlcStatus,
    isAdmin: Boolean,
    actions: VlcActions,
    showPlaylistSheet: Boolean,
    onDismissPlaylistSheet: () -> Unit,
    showTracksSheet: Boolean,
    onDismissTracksSheet: () -> Unit,
    showEndActionSheet: Boolean,
    onDismissEndActionSheet: () -> Unit,
    pendingConflictEndAction: PowerAction?,
    pendingConflictEndMode: VlcEndActionMode?,
    onRequestEndActionConflict: (PowerAction, VlcEndActionMode) -> Unit,
    onClearEndActionConflict: () -> Unit,
    showMediaBrowserSheet: Boolean,
    onDismissMediaBrowserSheet: () -> Unit,
    showToolsSheet: Boolean,
    onDismissToolsSheet: () -> Unit
) {
    if (showPlaylistSheet) {
        VlcPlaylistSheet(
            show = true,
            playlist = state.vlcPlaylist,
            isLoading = state.isLoadingPlaylist,
            onDismiss = onDismissPlaylistSheet,
            onRefresh = actions.onFetchPlaylist,
            onPlayItem = actions.onPlayPlaylistItem,
            onRemoveItem = actions.onRemovePlaylistItem,
            onClearPlaylist = actions.onClearPlaylist
        )
    }

    if (showTracksSheet) {
        VlcTrackSelectorSheet(
            show = true,
            vlc = staticVlc,
            onDismiss = onDismissTracksSheet,
            onSetAudioTrack = actions.onSetAudioTrack,
            onSetSubtitleTrack = actions.onSetSubtitleTrack,
            onSetSubtitleScale = actions.onSetSubtitleScale,
            onStepSubtitleScale = actions.onStepSubtitleScale,
            onResetSubtitleScale = actions.onResetSubtitleScale
        )
    }

    if (showEndActionSheet) {
        VlcEndActionSheet(
            show = true,
            vlc = staticVlc,
            isAdmin = isAdmin,
            isSimulatedMode = state.isSimulatedMode,
            onDismiss = onDismissEndActionSheet,
            onArmEndAction = { selectedAction, selectedMode ->
                if (state.scheduledShutdownSecondsRemaining != null) {
                    onRequestEndActionConflict(selectedAction, selectedMode)
                } else {
                    actions.onArmEndAction(selectedAction, selectedMode)
                }
            },
            onCancelEndAction = actions.onCancelEndAction
        )
    }

    if (pendingConflictEndAction != null && pendingConflictEndMode != null) {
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
                pendingConflictEndAction.title,
                pendingConflictEndMode.label
            ),
            onConfirm = {
                actions.onReplaceWithVlcEndAction(pendingConflictEndAction, pendingConflictEndMode)
                onClearEndActionConflict()
            },
            onDismiss = onClearEndActionConflict
        )
    }

    if (showMediaBrowserSheet) {
        VlcMediaBrowserSheet(
            show = true,
            browse = state.vlcMediaBrowse,
            vlc = staticVlc,
            isLoading = state.isBrowsingVlcMedia,
            onDismiss = onDismissMediaBrowserSheet,
            onBrowse = actions.onBrowseMedia,
            onOpenMediaPath = actions.onOpenMediaPath,
            onQueueFolder = actions.onQueueFolder,
            onClearResume = actions.onClearResume,
            onLoadSubtitlePath = actions.onLoadSubtitlePath,
            onOpenStreamUrl = actions.onOpenStreamUrl,
            onPlayNextEpisode = actions.onPlayNextEpisode,
            onRemoveRecent = actions.onRemoveRecentMedia,
            onClearRecent = actions.onClearRecentMedia
        )
    }

    if (showToolsSheet) {
        VlcToolsSheet(
            show = true,
            vlc = staticVlc,
            onDismiss = onDismissToolsSheet,
            onSetAspectRatio = actions.onSetAspectRatio,
            onCycleAspectRatio = actions.onCycleAspectRatio,
            onCycleCrop = actions.onCycleCrop,
            onResetCrop = actions.onResetCrop
        )
    }
}
