package satti.ibraheem.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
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
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark

private val POWER_TIMER_OPTIONS = listOf(
    0 to R.string.power_timer_now,
    15 to R.string.power_timer_15m,
    30 to R.string.power_timer_30m,
    60 to R.string.power_timer_1h
)

internal const val MAX_CUSTOM_TIMER_MINUTES = 1440

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PowerTimerSelectorSection(
    selectedDelayMinutes: Int,
    isCustomSelected: Boolean,
    customMinutesText: String,
    parsedCustomMinutes: Int?,
    onSelectPreset: (Int) -> Unit,
    onSelectCustom: () -> Unit,
    onCustomMinutesChange: (String) -> Unit
) {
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
            PowerTimerOptionChip(
                label = stringResource(labelRes),
                isSelected = isSelected,
                testTag = "power_timer_option_$mins",
                onClick = { onSelectPreset(mins) }
            )
        }

        PowerTimerOptionChip(
            label = stringResource(R.string.power_timer_custom),
            isSelected = isCustomSelected,
            testTag = "power_timer_option_custom",
            onClick = onSelectCustom
        )
    }

    if (isCustomSelected) {
        Spacer(modifier = Modifier.height(12.dp))
        CustomTimerInputRow(
            customMinutesText = customMinutesText,
            parsedCustomMinutes = parsedCustomMinutes,
            onCustomMinutesChange = onCustomMinutesChange
        )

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

@Composable
private fun PowerTimerOptionChip(
    label: String,
    isSelected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated)
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag(testTag),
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

@Composable
private fun CustomTimerInputRow(
    customMinutesText: String,
    parsedCustomMinutes: Int?,
    onCustomMinutesChange: (String) -> Unit
) {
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

    val handleInputChange: (String) -> Unit = { raw ->
        val digits = raw.filter { it.isDigit() }.take(4)
        onCustomMinutesChange(
            if (digits.isEmpty()) {
                ""
            } else {
                (digits.toIntOrNull() ?: MAX_CUSTOM_TIMER_MINUTES)
                    .coerceAtMost(MAX_CUSTOM_TIMER_MINUTES)
                    .toString()
            }
        )
    }

    val stepMinus5 = {
        val base = parsedCustomMinutes ?: 10
        onCustomMinutesChange((base - 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString())
    }
    val stepPlus5 = {
        val base = parsedCustomMinutes ?: 0
        onCustomMinutesChange((base + 5).coerceIn(1, MAX_CUSTOM_TIMER_MINUTES).toString())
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
                    onClick = stepMinus5
                )
                CustomTimerMinutesField(
                    value = customMinutesText,
                    minutesLabel = minutesLabel,
                    isError = parsedCustomMinutes == null,
                    onValueChange = handleInputChange,
                    modifier = Modifier.weight(1f)
                )
                CustomTimerStepButton(
                    text = plus5Text,
                    testTag = "power_timer_custom_plus_5",
                    onClick = stepPlus5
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
                    onValueChange = handleInputChange,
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
                        onClick = stepMinus5
                    )
                    CustomTimerStepButton(
                        text = plus5Text,
                        testTag = "power_timer_custom_plus_5",
                        modifier = Modifier.weight(1f),
                        onClick = stepPlus5
                    )
                }
            }
        }
    }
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
