package satti.ibraheem.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import satti.ibraheem.R
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.ui.actions.LazyAssUiActionBundle
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.LazyAssViewModel

@Composable
internal fun RootDialogOverlays(
    viewModel: LazyAssViewModel,
    uiActions: LazyAssUiActionBundle,
    isDarkTheme: Boolean,
    overlayState: RootOverlayState
) {
    // 1. Connection Status Dialog (fade + scale over full screen)
    var cachedConnState by remember { mutableStateOf<LazyAssUiState?>(null) }
    val activeConnState = if (overlayState.showConnectionDialog) {
        val state by remember(viewModel) {
            viewModel.uiState
                .distinctUntilChanged { old, new -> old.sameConnectionDialogSlice(new) }
                .map { it.toConnectionDialogSlice() }
        }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toConnectionDialogSlice())
        SideEffect { cachedConnState = state }
        state
    } else {
        cachedConnState
    }

    LazyAssOverlayVisibilityHost(
        visible = overlayState.showConnectionDialog && activeConnState != null,
        onDismissRequest = overlayState::dismissConnectionDialog
    ) { cardModifier ->
        activeConnState?.let { state ->
            ConnectionStatusDialog(
                state = state,
                onRefresh = { viewModel.refreshConnectionStatus(isManual = true) },
                onOpenGuide = {
                    viewModel.setCurrentTabName(LazyAssNavTab.GUIDE.name)
                    overlayState.dismissConnectionDialog()
                },
                onRetrustCert = { viewModel.retrustCurrentHostCert() },
                onFindMovedPc = { viewModel.findMovedPc() },
                onDismiss = overlayState::dismissConnectionDialog,
                cardModifier = cardModifier,
                drawScrim = false
            )
        }
    }

    // 2. Settings full-screen / wide card overlay
    AnimatedVisibility(
        visible = overlayState.showSettingsDialog,
        enter = fadeIn(tween(200)) + slideInVertically(
            animationSpec = tween(260, easing = FastOutSlowInEasing)
        ) { it / 10 },
        exit = fadeOut(tween(170)) + slideOutVertically(
            animationSpec = tween(200, easing = FastOutLinearInEasing)
        ) { it / 10 }
    ) {
        val state by remember(viewModel) {
            viewModel.uiState
                .distinctUntilChanged { old, new -> old.sameSettingsDialogSlice(new) }
                .map { it.toSettingsDialogSlice() }
        }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toSettingsDialogSlice())

        SettingsDialog(
            state = state,
            isDarkTheme = isDarkTheme,
            actions = uiActions.settings,
            onDismiss = overlayState::dismissSettingsDialog,
            onOpenQrScan = overlayState::openQrScan,
            onOpenQrShare = {
                val target = state.effectiveProfile
                if (target != null && !target.isGuest && state.deviceRole.equals("admin", ignoreCase = true)) {
                    overlayState.openQrShare(target.id)
                }
            }
        )
    }

    // 3. Profile-scoped overlays (Add/Edit, Backup/Restore, QR Share) — gated collection
    ProfileRootOverlays(
        viewModel = viewModel,
        uiActions = uiActions,
        overlayState = overlayState
    )

    // 4. Scan Connection QR overlay (rendered above Settings too)
    LazyAssOverlayVisibilityHost(
        visible = overlayState.showQrScanOverlay,
        onDismissRequest = overlayState::dismissQrScan
    ) { cardModifier ->
        QrScanDialog(
            onQrScanned = { payload ->
                overlayState.dismissQrScan()
                viewModel.connectFromQrPayload(payload)
            },
            onDismiss = overlayState::dismissQrScan,
            cardModifier = cardModifier,
            drawScrim = false
        )
    }

    // 5. Power confirmation & action conflict overlays (rendered above all screens & sheets)
    PowerAndConflictRootOverlays(
        viewModel = viewModel,
        uiActions = uiActions,
        overlayState = overlayState
    )
}

@Composable
private fun ProfileRootOverlays(
    viewModel: LazyAssViewModel,
    uiActions: LazyAssUiActionBundle,
    overlayState: RootOverlayState
) {
    val needsProfileState = overlayState.showProfileEditOverlay ||
        overlayState.showBackupRestoreOverlay ||
        overlayState.qrShareProfileId != null

    val profileState = if (needsProfileState) {
        val collected by remember(viewModel) {
            viewModel.uiState
                .distinctUntilChanged { old, new -> old.sameProfilesSlice(new) }
                .map { it.toProfilesScreenSlice() }
        }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toProfilesScreenSlice())
        collected
    } else {
        null
    }

    val selectedIsNonAdmin = profileState != null && !profileState.deviceRole.equals("admin", ignoreCase = true)

    val currentEditingProfile = if (profileState != null && overlayState.editingProfileId != null) {
        remember(overlayState.editingProfileId, profileState.profiles) {
            profileState.profiles.find { it.id == overlayState.editingProfileId }
        }
    } else {
        null
    }
    val canEditCurrentProfile = currentEditingProfile == null ||
        (!currentEditingProfile.isGuest && !(currentEditingProfile.id == profileState?.selectedProfile?.id && selectedIsNonAdmin))

    LaunchedEffect(overlayState.showProfileEditOverlay, canEditCurrentProfile) {
        if (overlayState.showProfileEditOverlay && !canEditCurrentProfile) {
            overlayState.dismissProfileEdit()
        }
    }

    var cachedEditingProfile by remember { mutableStateOf<PcProfile?>(null) }
    if (overlayState.showProfileEditOverlay && canEditCurrentProfile) {
        SideEffect { cachedEditingProfile = currentEditingProfile }
    }

    LazyAssOverlayVisibilityHost(
        visible = overlayState.showProfileEditOverlay && canEditCurrentProfile,
        onDismissRequest = overlayState::dismissProfileEdit
    ) { cardModifier ->
        ProfileEditDialog(
            initialProfile = if (overlayState.showProfileEditOverlay && canEditCurrentProfile) {
                currentEditingProfile
            } else {
                cachedEditingProfile
            },
            onSave = { savedProfile ->
                uiActions.profiles.onSaveProfile(savedProfile)
                overlayState.dismissProfileEdit()
            },
            onDismiss = overlayState::dismissProfileEdit,
            cardModifier = cardModifier,
            drawScrim = false
        )
    }

    var cachedBackupProfiles by remember { mutableStateOf<List<PcProfile>>(emptyList()) }
    if (overlayState.showBackupRestoreOverlay && profileState != null) {
        SideEffect { cachedBackupProfiles = profileState.profiles }
    }

    LazyAssOverlayVisibilityHost(
        visible = overlayState.showBackupRestoreOverlay,
        onDismissRequest = overlayState::dismissBackupRestore
    ) { cardModifier ->
        ProfileExportImportDialog(
            profiles = profileState?.profiles ?: cachedBackupProfiles,
            onImportProfiles = { imported, replace ->
                uiActions.profiles.onImportProfiles(imported, replace)
            },
            onDismiss = overlayState::dismissBackupRestore,
            cardModifier = cardModifier,
            drawScrim = false
        )
    }

    val qrShareProfile = if (profileState != null && overlayState.qrShareProfileId != null) {
        remember(overlayState.qrShareProfileId, profileState.profiles) {
            profileState.profiles.find { it.id == overlayState.qrShareProfileId }
        }
    } else {
        null
    }
    val canShareQrProfile = qrShareProfile != null &&
        !qrShareProfile.isGuest &&
        !(qrShareProfile.id == profileState?.selectedProfile?.id && selectedIsNonAdmin)

    LaunchedEffect(overlayState.qrShareProfileId, canShareQrProfile, profileState) {
        if (overlayState.qrShareProfileId != null && profileState != null && !canShareQrProfile) {
            overlayState.dismissQrShare()
        }
    }

    var cachedQrShareProfile by remember { mutableStateOf<PcProfile?>(null) }
    if (canShareQrProfile) {
        SideEffect { cachedQrShareProfile = qrShareProfile }
    }
    val displayedQrShareProfile = if (canShareQrProfile) qrShareProfile else cachedQrShareProfile

    LazyAssOverlayVisibilityHost(
        visible = overlayState.qrShareProfileId != null && canShareQrProfile && displayedQrShareProfile != null,
        onDismissRequest = overlayState::dismissQrShare
    ) { cardModifier ->
        displayedQrShareProfile?.let { profile ->
            QrShareDialog(
                profile = profile,
                onDismiss = overlayState::dismissQrShare,
                cardModifier = cardModifier,
                drawScrim = false
            )
        }
    }
}

@Composable
private fun PowerAndConflictRootOverlays(
    viewModel: LazyAssViewModel,
    uiActions: LazyAssUiActionBundle,
    overlayState: RootOverlayState
) {
    val activePowerAction = overlayState.pendingPowerAction
    val activePowerConflict = overlayState.pendingConflictPowerAction
    val activeVlcConflictAction = overlayState.pendingConflictEndAction
    val activeVlcConflictMode = overlayState.pendingConflictEndMode
    val hasActiveVlcConflict = activeVlcConflictAction != null && activeVlcConflictMode != null

    val needsPowerState = activePowerAction != null || activePowerConflict != null || hasActiveVlcConflict
    val powerState = if (needsPowerState) {
        val collected by remember(viewModel) {
            viewModel.uiState
                .distinctUntilChanged { old, new -> old.samePowerOverlaySlice(new) }
                .map { it.toPowerOverlaySlice() }
        }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toPowerOverlaySlice())
        collected
    } else {
        null
    }

    val isGuest = powerState != null && !powerState.deviceRole.equals("admin", ignoreCase = true)
    LaunchedEffect(isGuest) {
        if (isGuest) {
            overlayState.clearPowerOverlays()
        }
    }

    var cachedPowerAction by remember { mutableStateOf<PowerAction?>(null) }
    if (activePowerAction != null) {
        SideEffect { cachedPowerAction = activePowerAction }
    }
    val displayedPowerAction = activePowerAction ?: cachedPowerAction

    LazyAssOverlayVisibilityHost(
        visible = activePowerAction != null && displayedPowerAction != null,
        onDismissRequest = overlayState::dismissPowerAction
    ) { cardModifier ->
        displayedPowerAction?.let { action ->
            val current = powerState ?: viewModel.uiState.value
            PowerConfirmationDialog(
                action = action,
                pcName = current.effectiveProfile?.name
                    ?: stringResource(R.string.dashboard_target_pc_fallback),
                deviceRole = current.deviceRole,
                onConfirm = { delayMinutes ->
                    val latest = viewModel.uiState.value
                    val hasConflict = action != PowerAction.WAKE_ON_LAN &&
                        action != PowerAction.LOCK &&
                        (latest.vlcStatus.endAction.armed || latest.scheduledShutdownSecondsRemaining != null)
                    if (hasConflict) {
                        overlayState.requestPowerConflict(action, delayMinutes)
                    } else {
                        uiActions.dashboard.onExecutePowerAction(action, delayMinutes)
                    }
                    overlayState.dismissPowerAction()
                },
                onDismiss = overlayState::dismissPowerAction,
                cardModifier = cardModifier,
                drawScrim = false
            )
        }
    }

    var cachedPowerConflict by remember { mutableStateOf<Pair<PowerAction, Int>?>(null) }
    if (activePowerConflict != null) {
        SideEffect { cachedPowerConflict = activePowerConflict to overlayState.pendingConflictPowerDelay }
    }
    val displayedPowerConflict = activePowerConflict?.let { it to overlayState.pendingConflictPowerDelay }
        ?: cachedPowerConflict

    LazyAssOverlayVisibilityHost(
        visible = activePowerConflict != null && displayedPowerConflict != null,
        onDismissRequest = overlayState::dismissPowerConflict
    ) { cardModifier ->
        displayedPowerConflict?.let { (newAction, delayMinutes) ->
            val current = powerState ?: viewModel.uiState.value
            val activeLines = buildList {
                current.scheduledShutdownSecondsRemaining?.let { secs ->
                    add(
                        stringResource(
                            R.string.action_conflict_sched_item,
                            current.scheduledPowerAction.title,
                            PowerScheduleNotificationManager.formatRemainingDuration(secs)
                        )
                    )
                }
                if (current.vlcStatus.endAction.armed) {
                    val endTitle = current.vlcStatus.endAction.action?.title
                        ?: stringResource(R.string.vlc_end_action_fallback)
                    val endModeLabel = current.vlcStatus.endAction.mode?.label
                        ?: stringResource(R.string.vlc_end_mode_fallback)
                    add(stringResource(R.string.action_conflict_vlc_item, endTitle, endModeLabel))
                }
            }
            val newDesc = if (delayMinutes > 0) {
                stringResource(R.string.action_conflict_new_power_delayed, newAction.title, delayMinutes)
            } else {
                stringResource(R.string.action_conflict_new_power_now, newAction.title)
            }
            ActionConflictDialog(
                activeActionDescriptions = activeLines,
                newActionDescription = newDesc,
                onConfirm = {
                    uiActions.dashboard.onReplaceWithPowerAction(newAction, delayMinutes)
                    overlayState.dismissPowerConflict()
                },
                onDismiss = overlayState::dismissPowerConflict,
                cardModifier = cardModifier,
                drawScrim = false
            )
        }
    }

    var cachedVlcConflict by remember { mutableStateOf<Pair<PowerAction, VlcEndActionMode>?>(null) }
    if (hasActiveVlcConflict) {
        SideEffect { cachedVlcConflict = activeVlcConflictAction to activeVlcConflictMode }
    }
    val displayedVlcConflict = if (hasActiveVlcConflict) {
        activeVlcConflictAction to activeVlcConflictMode
    } else {
        cachedVlcConflict
    }

    LazyAssOverlayVisibilityHost(
        visible = hasActiveVlcConflict && displayedVlcConflict != null,
        onDismissRequest = overlayState::dismissVlcEndActionConflict
    ) { cardModifier ->
        displayedVlcConflict?.let { (endAction, endMode) ->
            val current = powerState ?: viewModel.uiState.value
            val activeLines = buildList {
                current.scheduledShutdownSecondsRemaining?.let { secs ->
                    add(
                        stringResource(
                            R.string.action_conflict_sched_item,
                            current.scheduledPowerAction.title,
                            PowerScheduleNotificationManager.formatRemainingDuration(secs)
                        )
                    )
                }
            }
            ActionConflictDialog(
                activeActionDescriptions = activeLines,
                newActionDescription = stringResource(
                    R.string.action_conflict_new_vlc,
                    endAction.title,
                    endMode.label
                ),
                onConfirm = {
                    uiActions.vlc.onReplaceWithVlcEndAction(endAction, endMode)
                    overlayState.dismissVlcEndActionConflict()
                },
                onDismiss = overlayState::dismissVlcEndActionConflict,
                cardModifier = cardModifier,
                drawScrim = false
            )
        }
    }
}
