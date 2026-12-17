package satti.ibraheem.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseIndigo
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

private val POWER_TIMER_OPTIONS = listOf(
    0 to R.string.power_timer_now,
    15 to R.string.power_timer_15m,
    30 to R.string.power_timer_30m,
    60 to R.string.power_timer_1h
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
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.power_schedule_timer),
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
                        POWER_TIMER_OPTIONS.forEach { (mins, labelRes) ->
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
                                    text = stringResource(labelRes),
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
                                text = stringResource(R.string.power_timer_custom),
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
                        val minus5Text = stringResource(R.string.power_timer_minus5)
                        val plus5Text = stringResource(R.string.power_timer_plus5)
                        val minutesLabel = stringResource(R.string.power_timer_minutes)
                        val stepTextStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                        val labelStyle = MaterialTheme.typography.bodySmall
                        val textMeasurer = rememberTextMeasurer()
                        val density = LocalDensity.current
                        val customRowMinWidths = remember(minus5Text, plus5Text, minutesLabel, stepTextStyle, labelStyle, density) {
                            with(density) {
                                Triple(
                                    textMeasurer.measure(minus5Text, style = stepTextStyle).size.width.toDp() + 24.dp,
                                    textMeasurer.measure(plus5Text, style = stepTextStyle).size.width.toDp() + 24.dp,
                                    textMeasurer.measure(minutesLabel, style = labelStyle).size.width.toDp() + 40.dp
                                )
                            }
                        }

                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val (minusNeeded, plusNeeded, fieldMin) = customRowMinWidths
                            val fitsOneRow = (maxWidth - 16.dp - minusNeeded - plusNeeded) >= maxOf(88.dp, fieldMin)

                            if (fitsOneRow) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CustomTimerStepButton(
                                        text = minus5Text,
                                        testTag = "power_timer_custom_minus_5",
                                        onClick = {
                                            val base = parsedCustomMinutes ?: 10
                                            customMinutesText = (base - 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString()
                                        }
                                    )
                                    CustomTimerMinutesField(
                                        value = customMinutesText,
                                        minutesLabel = minutesLabel,
                                        isError = parsedCustomMinutes == null,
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
                                        modifier = Modifier.weight(1f)
                                    )
                                    CustomTimerStepButton(
                                        text = plus5Text,
                                        testTag = "power_timer_custom_plus_5",
                                        onClick = {
                                            val base = parsedCustomMinutes ?: 0
                                            customMinutesText = (base + 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString()
                                        }
                                    )
                                }
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CustomTimerMinutesField(
                                        value = customMinutesText,
                                        minutesLabel = minutesLabel,
                                        isError = parsedCustomMinutes == null,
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
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CustomTimerStepButton(
                                            text = minus5Text,
                                            testTag = "power_timer_custom_minus_5",
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                val base = parsedCustomMinutes ?: 10
                                                customMinutesText = (base - 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString()
                                            }
                                        )
                                        CustomTimerStepButton(
                                            text = plus5Text,
                                            testTag = "power_timer_custom_plus_5",
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                val base = parsedCustomMinutes ?: 0
                                                customMinutesText = (base + 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        val customHelper = if (parsedCustomMinutes != null) {
                            val hours = parsedCustomMinutes / 60
                            val mins = parsedCustomMinutes % 60
                            if (hours > 0) {
                                stringResource(R.string.power_timer_exec_hm, hours, mins, parsedCustomMinutes)
                            } else {
                                stringResource(R.string.power_timer_exec_m, parsedCustomMinutes)
                            }
                        } else {
                            stringResource(R.string.power_timer_range_error)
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

@Composable
private fun CustomTimerStepButton(
    text: String,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PulseCyan),
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .testTag(testTag)
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CustomTimerMinutesField(
    value: String,
    minutesLabel: String,
    isError: Boolean,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = minutesLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        singleLine = true,
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PulseCyan,
            unfocusedBorderColor = PulseBorder,
            focusedLabelColor = PulseCyan,
            unfocusedLabelColor = TextMutedDark,
            focusedTextColor = TextPrimaryDark,
            unfocusedTextColor = TextPrimaryDark
        ),
        modifier = modifier.testTag("power_timer_custom_input")
    )
}
