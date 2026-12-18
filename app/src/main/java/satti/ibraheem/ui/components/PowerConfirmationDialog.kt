package satti.ibraheem.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseIndigo
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
fun PowerConfirmationDialog(
    action: PowerAction,
    pcName: String,
    deviceRole: String = "guest",
    onConfirm: (delayMinutes: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedDelayMinutes by remember(action) { mutableIntStateOf(0) }
    var isCustomSelected by remember(action) { mutableStateOf(false) }
    var customMinutesText by remember(action) { mutableStateOf("10") }
    val parsedCustomMinutes = customMinutesText.toIntOrNull()?.takeIf { it in 1..MAX_CUSTOM_TIMER_MINUTES }
    val effectiveDelayMinutes = if (isCustomSelected) (parsedCustomMinutes ?: 0) else selectedDelayMinutes
    val isRestrictedPowerAction = action in listOf(
        PowerAction.SHUTDOWN,
        PowerAction.HIBERNATE,
        PowerAction.RESTART,
        PowerAction.SLEEP,
        PowerAction.LOCK
    )
    val isRestrictedByRole = isRestrictedPowerAction && !deviceRole.equals("admin", ignoreCase = true)

    val (actionColor, actionIcon) = when (action) {
        PowerAction.SHUTDOWN -> Pair(PulseRose, Icons.Default.PowerSettingsNew)
        PowerAction.HIBERNATE -> Pair(
            PulseAmber,
            ImageVector.vectorResource(R.drawable.ic_qs_hibernate)
        )

        PowerAction.SLEEP -> Pair(PulseIndigo, Icons.Default.NightlightRound)
        PowerAction.RESTART -> Pair(PulseCyan, Icons.Default.RestartAlt)
        PowerAction.LOCK -> Pair(TextSecondaryDark, Icons.Default.Lock)
        PowerAction.WAKE_ON_LAN -> Pair(PulseEmerald, Icons.Default.PowerSettingsNew)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("power_confirmation_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(actionColor.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = actionIcon,
                        contentDescription = null,
                        tint = actionColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.power_confirm_title, action.title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = stringResource(R.string.power_confirm_target, pcName),
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                if (isRestrictedByRole) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = PulseRose.copy(alpha = 0.12f)
                        ),
                        border = BorderStroke(1.dp, PulseRose.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = PulseRose,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = stringResource(R.string.power_admin_req_title),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = PulseRose
                                    )
                                )
                                Text(
                                    text = stringResource(R.string.power_admin_req_body, action.title),
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        color = TextSecondaryDark,
                                        lineHeight = 16.sp
                                    )
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(
                        when (action) {
                            PowerAction.SHUTDOWN -> R.string.power_confirm_shutdown
                            PowerAction.HIBERNATE -> R.string.power_confirm_hibernate
                            PowerAction.SLEEP -> R.string.power_confirm_sleep
                            PowerAction.RESTART -> R.string.power_confirm_restart
                            PowerAction.LOCK -> R.string.power_confirm_lock
                            PowerAction.WAKE_ON_LAN -> R.string.power_confirm_wol
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = TextSecondaryDark,
                        lineHeight = 20.sp
                    )
                )

                if (action.supportsTimer && !isRestrictedByRole) {
                    PowerTimerSelectorSection(
                        selectedDelayMinutes = selectedDelayMinutes,
                        isCustomSelected = isCustomSelected,
                        customMinutesText = customMinutesText,
                        parsedCustomMinutes = parsedCustomMinutes,
                        onSelectPreset = { mins ->
                            isCustomSelected = false
                            selectedDelayMinutes = mins
                        },
                        onSelectCustom = {
                            isCustomSelected = true
                            if (parsedCustomMinutes == null) {
                                customMinutesText = "10"
                            }
                        },
                        onCustomMinutesChange = { customMinutesText = it }
                    )
                }
            }
        },
        confirmButton = {
            val isConfirmEnabled = !isRestrictedByRole && (!isCustomSelected || parsedCustomMinutes != null)
            Button(
                onClick = {
                    if (isConfirmEnabled) {
                        onConfirm(effectiveDelayMinutes)
                        onDismiss()
                    }
                },
                enabled = isConfirmEnabled,
                colors = ButtonDefaults.buttonColors(
                    containerColor = actionColor,
                    contentColor = MaterialTheme.colorScheme.onError,
                    disabledContainerColor = PulseCardBgElevated,
                    disabledContentColor = TextMutedDark
                ),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_power_action_button")
            ) {
                Text(
                    text = when {
                        isRestrictedByRole -> stringResource(R.string.power_admin_privileges_required)
                        effectiveDelayMinutes > 0 -> stringResource(R.string.power_schedule_action, action.title)
                        else -> stringResource(R.string.power_execute_action, action.title)
                    },
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.common_cancel),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}
