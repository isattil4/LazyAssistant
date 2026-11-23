package satti.ibraheem.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.TvOff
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PowerConfirmationDialog(
    action: PowerAction,
    pcName: String,
    deviceRole: String = "guest",
    onConfirm: (delayMinutes: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedDelayMinutes by remember { mutableIntStateOf(0) }
    val isRestrictedPowerAction = action in listOf(
        PowerAction.SHUTDOWN,
        PowerAction.HIBERNATE,
        PowerAction.RESTART,
        PowerAction.SLEEP,
        PowerAction.LOCK,
        PowerAction.SCREEN_OFF,
        PowerAction.SCREEN_ON
    )
    val isRestrictedByRole = isRestrictedPowerAction && !deviceRole.equals("admin", ignoreCase = true)

    val (actionColor, actionIcon) = when (action) {
        PowerAction.SHUTDOWN -> Pair(PulseRose, Icons.Default.PowerSettingsNew)
        PowerAction.HIBERNATE -> Pair(
            PulseAmber,
            ImageVector.vectorResource(R.drawable.ic_qs_hibernate)
        )

        PowerAction.SLEEP -> Pair(Color(0xFF818CF8), Icons.Default.NightlightRound)
        PowerAction.RESTART -> Pair(PulseCyan, Icons.Default.RestartAlt)
        PowerAction.LOCK -> Pair(Color(0xFF94A3B8), Icons.Default.Lock)
        PowerAction.SCREEN_OFF -> Pair(Color(0xFF38BDF8), Icons.Default.TvOff)
        PowerAction.SCREEN_ON -> Pair(Color(0xFF10B981), Icons.Default.Tv)
        PowerAction.WAKE_ON_LAN -> Pair(Color(0xFF10B981), Icons.Default.PowerSettingsNew)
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
                        text = "Confirm ${action.title}",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = "Target: $pcName",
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
                                    text = "Admin Authorization Required",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = PulseRose
                                    )
                                )
                                Text(
                                    text = "This device is connected as Guest. Power operations (${action.title}) are restricted to Admin devices. Enter the PC's 4-digit PIN in App Settings to pair as Admin.",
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
                    text = when (action) {
                        PowerAction.SHUTDOWN -> "Are you sure you want to shut down this computer? Any unsaved files may be lost."
                        PowerAction.HIBERNATE -> "Are you sure you want to hibernate this computer? Current sessions and windows will be saved to disk before powering down."
                        PowerAction.SLEEP -> "Put this computer into sleep standby mode?"
                        PowerAction.RESTART -> "Restart the computer operating system now?"
                        PowerAction.LOCK -> "Lock the user session on this computer?"
                        PowerAction.SCREEN_OFF -> "Turn off the PC monitor while keeping the computer awake?"
                        PowerAction.SCREEN_ON -> "Wake the PC monitor display?"
                        PowerAction.WAKE_ON_LAN -> "Broadcast Wake-on-LAN magic packet to wake this computer?"
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = TextSecondaryDark,
                        lineHeight = 20.sp
                    )
                )

                if (action.supportsTimer && !isRestrictedByRole) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "SCHEDULE TIMER",
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = PulseCyan,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    val timerOptions = listOf(
                        0 to "Immediately",
                        15 to "in 15 min",
                        30 to "in 30 min",
                        60 to "in 1 hour"
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        timerOptions.forEach { (mins, label) ->
                            val isSelected = selectedDelayMinutes == mins
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                                    .clickable { selectedDelayMinutes = mins }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        color = if (isSelected) PulseCyan else TextMutedDark,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    ),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!isRestrictedByRole) {
                        onConfirm(selectedDelayMinutes)
                        onDismiss()
                    }
                },
                enabled = !isRestrictedByRole,
                colors = ButtonDefaults.buttonColors(
                    containerColor = actionColor,
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFF334155),
                    disabledContentColor = Color(0xFF94A3B8)
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("confirm_power_action_button")
            ) {
                Text(
                    text = if (isRestrictedByRole) "Admin Privileges Required" else if (selectedDelayMinutes > 0) "Schedule ${action.title}" else "Execute ${action.title}",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondaryDark)
            ) {
                Text("Cancel")
            }
        }
    )
}
