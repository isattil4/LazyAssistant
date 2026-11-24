package satti.ibraheem.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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

private val POWER_TIMER_OPTIONS = listOf(
    0 to "Immediately",
    15 to "in 15 min",
    30 to "in 30 min",
    60 to "in 1 hour"
)

private const val MAX_CUSTOM_TIMER_MINUTES = 1440

@OptIn(ExperimentalLayoutApi::class)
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

        PowerAction.SLEEP -> Pair(Color(0xFF818CF8), Icons.Default.NightlightRound)
        PowerAction.RESTART -> Pair(PulseCyan, Icons.Default.RestartAlt)
        PowerAction.LOCK -> Pair(Color(0xFF94A3B8), Icons.Default.Lock)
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
                        PowerAction.RESTART -> "Are you sure you want to restart this computer? Any unsaved work may be lost."
                        PowerAction.LOCK -> "Lock the user session on this computer?"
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

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        POWER_TIMER_OPTIONS.forEach { (mins, label) ->
                            val isSelected = !isCustomSelected && selectedDelayMinutes == mins
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                                    .semantics {
                                        role = Role.RadioButton
                                        selected = isSelected
                                    }
                                    .clickable {
                                        isCustomSelected = false
                                        selectedDelayMinutes = mins
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp)
                                    .testTag("power_timer_option_$mins"),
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

                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isCustomSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
                                .semantics {
                                    role = Role.RadioButton
                                    selected = isCustomSelected
                                }
                                .clickable {
                                    isCustomSelected = true
                                    if (parsedCustomMinutes == null) {
                                        customMinutesText = "10"
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("power_timer_option_custom"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Custom",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = if (isCustomSelected) PulseCyan else TextMutedDark,
                                    fontWeight = if (isCustomSelected) FontWeight.Bold else FontWeight.Normal
                                ),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (isCustomSelected) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val base = parsedCustomMinutes ?: 10
                                    customMinutesText = (base - 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString()
                                },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("power_timer_custom_minus_5")
                            ) {
                                Text("-5m", fontWeight = FontWeight.Bold)
                            }

                            OutlinedTextField(
                                value = customMinutesText,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }.take(4)
                                    customMinutesText = if (digits.isEmpty()) {
                                        ""
                                    } else {
                                        (digits.toIntOrNull() ?: MAX_CUSTOM_TIMER_MINUTES)
                                            .coerceAtMost(MAX_CUSTOM_TIMER_MINUTES)
                                            .toString()
                                    }
                                },
                                label = { Text("Minutes") },
                                singleLine = true,
                                isError = parsedCustomMinutes == null,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = PulseCyan,
                                    unfocusedBorderColor = Color(0xFF334155),
                                    focusedLabelColor = PulseCyan,
                                    unfocusedLabelColor = TextMutedDark,
                                    focusedTextColor = TextPrimaryDark,
                                    unfocusedTextColor = TextPrimaryDark
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("power_timer_custom_input")
                            )

                            OutlinedButton(
                                onClick = {
                                    val base = parsedCustomMinutes ?: 0
                                    customMinutesText = (base + 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString()
                                },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("power_timer_custom_plus_5")
                            ) {
                                Text("+5m", fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        val customHelper = if (parsedCustomMinutes != null) {
                            val hours = parsedCustomMinutes / 60
                            val mins = parsedCustomMinutes % 60
                            if (hours > 0) {
                                "Executes in ${hours}h ${mins}m ($parsedCustomMinutes min)"
                            } else {
                                "Executes in $parsedCustomMinutes min"
                            }
                        } else {
                            "Enter 1–1440 min (up to 24 hours)"
                        }
                        Text(
                            text = customHelper,
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = if (parsedCustomMinutes != null) PulseCyan else PulseRose
                            ),
                            modifier = Modifier.testTag("power_timer_custom_helper")
                        )
                    }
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
                    contentColor = Color.White,
                    disabledContainerColor = Color(0xFF334155),
                    disabledContentColor = Color(0xFF94A3B8)
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("confirm_power_action_button")
            ) {
                Text(
                    text = if (isRestrictedByRole) "Admin Privileges Required" else if (effectiveDelayMinutes > 0) "Schedule ${action.title}" else "Execute ${action.title}",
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
