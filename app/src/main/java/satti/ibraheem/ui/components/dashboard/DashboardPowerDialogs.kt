package satti.ibraheem.ui.components.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.service.PowerScheduleNotificationManager
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.components.ActionConflictDialog
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun DashboardPowerActionDialogs(
    state: LazyAssUiState,
    actions: DashboardActions,
    pendingPowerAction: PowerAction?,
    pendingConflictPowerAction: PowerAction?,
    pendingConflictPowerDelay: Int,
    onDismissPendingPower: () -> Unit,
    onTriggerConflict: (PowerAction, Int) -> Unit,
    onDismissConflict: () -> Unit
) {
    pendingPowerAction?.let { action ->
        PowerConfirmationDialog(
            action = action,
            pcName = state.effectiveProfile?.name ?: stringResource(R.string.dashboard_target_pc_fallback),
            deviceRole = state.deviceRole,
            onConfirm = { delayMinutes ->
                val hasConflict = action != PowerAction.WAKE_ON_LAN &&
                    action != PowerAction.LOCK &&
                    (state.vlcStatus.endAction.armed || state.scheduledShutdownSecondsRemaining != null)
                if (hasConflict) {
                    onTriggerConflict(action, delayMinutes)
                } else {
                    actions.onExecutePowerAction(action, delayMinutes)
                }
                onDismissPendingPower()
            },
            onDismiss = onDismissPendingPower
        )
    }

    pendingConflictPowerAction?.let { newAction ->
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
            if (state.vlcStatus.endAction.armed) {
                val endTitle = state.vlcStatus.endAction.action?.title
                    ?: stringResource(R.string.vlc_end_action_fallback)
                val endModeLabel = state.vlcStatus.endAction.mode?.label
                    ?: stringResource(R.string.vlc_end_mode_fallback)
                add(stringResource(R.string.action_conflict_vlc_item, endTitle, endModeLabel))
            }
        }
        val newDesc = if (pendingConflictPowerDelay > 0) {
            stringResource(R.string.action_conflict_new_power_delayed, newAction.title, pendingConflictPowerDelay)
        } else {
            stringResource(R.string.action_conflict_new_power_now, newAction.title)
        }
        ActionConflictDialog(
            activeActionDescriptions = activeLines,
            newActionDescription = newDesc,
            onConfirm = {
                actions.onReplaceWithPowerAction(newAction, pendingConflictPowerDelay)
                onDismissConflict()
            },
            onDismiss = onDismissConflict
        )
    }
}
