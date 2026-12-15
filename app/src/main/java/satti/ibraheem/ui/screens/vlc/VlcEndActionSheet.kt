package satti.ibraheem.ui.screens.vlc

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private data class EndPowerChoice(
    val action: PowerAction,
    @param:StringRes val labelRes: Int,
    val icon: ImageVector
)

private val END_POWER_CHOICES = listOf(
    EndPowerChoice(PowerAction.SLEEP, R.string.power_sleep, Icons.Default.Bedtime),
    EndPowerChoice(PowerAction.SHUTDOWN, R.string.power_shutdown, Icons.Default.PowerSettingsNew),
    EndPowerChoice(PowerAction.HIBERNATE, R.string.power_hibernate, Icons.Default.Save),
    EndPowerChoice(PowerAction.LOCK, R.string.power_lock_pc, Icons.Default.Lock)
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VlcEndActionSheet(
    show: Boolean,
    vlc: VlcStatus,
    isAdmin: Boolean,
    isSimulatedMode: Boolean,
    onDismiss: () -> Unit,
    onArmEndAction: (PowerAction, VlcEndActionMode) -> Unit,
    onCancelEndAction: () -> Unit
) {
    if (!show) return

    var selectedMode by remember(show, vlc.endAction.mode) {
        mutableStateOf(vlc.endAction.mode ?: VlcEndActionMode.AFTER_PLAYLIST)
    }
    var selectedAction by remember(show, vlc.endAction.action) {
        mutableStateOf(vlc.endAction.action ?: PowerAction.SLEEP)
    }

    @Suppress("UNUSED_VARIABLE")
    val simulatedUnused = isSimulatedMode
    val canSchedule = isAdmin
    val repeatOneWarn = stringResource(R.string.vlc_end_sheet_repeat_one_warn)
    val repeatLoopWarn = stringResource(R.string.vlc_end_sheet_repeat_loop_warn)
    val repeatLoopWarning = when {
        selectedMode == VlcEndActionMode.AFTER_TRACK && vlc.repeatEnabled -> repeatOneWarn
        selectedMode == VlcEndActionMode.AFTER_PLAYLIST && (vlc.repeatEnabled || vlc.loopEnabled) -> repeatLoopWarn
        !vlc.endAction.warning.isNullOrBlank() -> vlc.endAction.warning
        else -> null
    }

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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Timer,
                    contentDescription = null,
                    tint = PulseAmber,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = stringResource(R.string.vlc_end_sheet_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = stringResource(R.string.vlc_end_sheet_subtitle),
                        style = MaterialTheme.typography.bodySmall.copy(color = TextMutedDark)
                    )
                }
            }

            if (!canSchedule) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PulseRose.copy(alpha = 0.14f))
                        .border(1.dp, PulseRose.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("vlc_end_action_admin_notice"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = PulseRose,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.vlc_end_sheet_admin_req),
                        style = MaterialTheme.typography.bodySmall.copy(color = TextPrimaryDark)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = stringResource(R.string.vlc_end_sheet_when_header),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseCyan,
                    letterSpacing = 1.sp
                )
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VlcEndActionMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    val subtitle = when (mode) {
                        VlcEndActionMode.AFTER_TRACK ->
                            stringResource(R.string.vlc_end_sheet_after_track_sub)
                        VlcEndActionMode.AFTER_PLAYLIST ->
                            stringResource(R.string.vlc_end_sheet_after_playlist_sub)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.15f) else PulseCardBgElevated)
                            .border(
                                1.dp,
                                if (isSelected) PulseCyan else Color.Transparent,
                                RoundedCornerShape(12.dp)
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { selectedMode = mode }
                            )
                            .testTag("vlc_end_mode_${mode.wireValue}")
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    color = if (isSelected) PulseCyan else TextPrimaryDark,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall.copy(color = TextSecondaryDark)
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = stringResource(R.string.vlc_end_selected_mode_cd),
                                tint = PulseCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = repeatLoopWarning != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PulseAmber.copy(alpha = 0.14f))
                            .border(1.dp, PulseAmber.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .testTag("vlc_end_action_repeat_warning"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = PulseAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = repeatLoopWarning.orEmpty(),
                            style = MaterialTheme.typography.bodySmall.copy(color = PulseAmber)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider(color = PulseBorder)
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.vlc_end_sheet_power_header),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = PulseAmber,
                    letterSpacing = 1.sp
                )
            )
            Spacer(modifier = Modifier.height(10.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                END_POWER_CHOICES.forEach { choice ->
                    val isSelected = choice.action == selectedAction
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) PulseAmber.copy(alpha = 0.16f) else PulseCardBgElevated)
                            .border(
                                1.dp,
                                if (isSelected) PulseAmber else PulseBorder,
                                RoundedCornerShape(12.dp)
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = { selectedAction = choice.action }
                            )
                            .testTag("vlc_end_action_choice_${choice.action.name.lowercase()}")
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = choice.icon,
                            contentDescription = null,
                            tint = if (isSelected) PulseAmber else TextSecondaryDark,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(choice.labelRes),
                            style = MaterialTheme.typography.labelLarge.copy(
                                color = if (isSelected) PulseAmber else TextPrimaryDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.vlc_end_sheet_grace_note),
                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
            )

            Spacer(modifier = Modifier.height(18.dp))

            Button(
                onClick = {
                    onArmEndAction(selectedAction, selectedMode)
                    dismissAnimated()
                },
                enabled = canSchedule,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseAmber,
                    contentColor = Color(0xFF04101D)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("vlc_end_action_arm_button")
            ) {
                Text(
                    text = if (vlc.endAction.armed) {
                        stringResource(R.string.vlc_end_sheet_update_btn, selectedAction.title)
                    } else {
                        stringResource(R.string.vlc_end_sheet_arm_btn, selectedAction.title)
                    },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }

            if (vlc.endAction.armed && canSchedule) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        onCancelEndAction()
                        dismissAnimated()
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseRose),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("vlc_end_action_sheet_cancel_button")
                ) {
                    Text(
                        text = stringResource(R.string.vlc_end_sheet_cancel_btn),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}
