package satti.ibraheem.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark

private val POWER_TIMER_GRID_OPTIONS = listOf(
    15 to R.string.power_timer_15m,
    30 to R.string.power_timer_30m,
    60 to R.string.power_timer_1h
)

internal const val MAX_CUSTOM_TIMER_MINUTES = 1440
private const val CUSTOM_TIMER_ANIM_DURATION_MS = 220
private const val TIMER_CHIP_COLOR_ANIM_DURATION_MS = 180

@Composable
internal fun PowerTimerSelectorSection(
    selectedDelayMinutes: Int,
    isCustomSelected: Boolean,
    customMinutesText: String,
    parsedCustomMinutes: Int?,
    isCompactHeight: Boolean = false,
    onSelectPreset: (Int) -> Unit,
    onSelectCustom: () -> Unit,
    onCustomMinutesChange: (String) -> Unit
) {
    Spacer(modifier = Modifier.height(if (isCompactHeight) 10.dp else 16.dp))
    Text(
        text = stringResource(R.string.power_schedule_timer),
        style = MaterialTheme.typography.labelSmall.copy(
            color = PulseCyan,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp
        )
    )
    Spacer(modifier = Modifier.height(if (isCompactHeight) 6.dp else 8.dp))

    val immediateLabel = stringResource(R.string.power_timer_now)
    val customLabel = stringResource(R.string.power_timer_custom)
    val gridItems = listOf(
        Triple(POWER_TIMER_GRID_OPTIONS[0].first, stringResource(POWER_TIMER_GRID_OPTIONS[0].second), false),
        Triple(POWER_TIMER_GRID_OPTIONS[1].first, stringResource(POWER_TIMER_GRID_OPTIONS[1].second), false),
        Triple(POWER_TIMER_GRID_OPTIONS[2].first, stringResource(POWER_TIMER_GRID_OPTIONS[2].second), false),
        Triple(-1, customLabel, true)
    )
    val gridLabels = gridItems.map { it.second }
    val chipMeasureStyle = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val minGridChipWidth = remember(gridLabels, chipMeasureStyle, density) {
        with(density) {
            val widest = gridLabels.maxOfOrNull { label ->
                textMeasurer.measure(label, style = chipMeasureStyle).size.width.toDp()
            } ?: 0.dp
            widest + 32.dp
        }
    }

    val chipSpacing = if (isCompactHeight) 6.dp else 8.dp
    val chipHorizontalPadding = if (isCompactHeight) 8.dp else 12.dp
    val renderOptionChip: @Composable (Int, String, Boolean, Boolean, Modifier) -> Unit =
        { mins, label, isCustomItem, allowWrap, chipMod ->
            val isImmediate = !isCustomItem && mins == 0
            PowerTimerOptionChip(
                label = label,
                isSelected = if (isCustomItem) isCustomSelected else (!isCustomSelected && selectedDelayMinutes == mins),
                testTag = if (isCustomItem) "power_timer_option_custom" else "power_timer_option_$mins",
                allowWrap = allowWrap,
                horizontalPadding = chipHorizontalPadding,
                onClick = {
                    when {
                        isCustomItem -> onSelectCustom()
                        isImmediate -> onSelectPreset(0)
                        else -> onSelectPreset(mins)
                    }
                },
                modifier = chipMod
            )
        }

    if (isCompactHeight) {
        AdaptiveChipGrid(
            modifier = Modifier.fillMaxWidth(),
            horizontalSpacing = chipSpacing,
            verticalSpacing = chipSpacing
        ) {
            renderOptionChip(0, immediateLabel, false, false, Modifier)
            gridItems.forEach { (mins, label, isCustomItem) ->
                renderOptionChip(mins, label, isCustomItem, false, Modifier)
            }
        }
    } else {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useTwoColumns = density.fontScale < 1.35f && (maxWidth - chipSpacing) / 2 >= minGridChipWidth
            val allowWrap = !useTwoColumns

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(chipSpacing)
            ) {
                renderOptionChip(0, immediateLabel, false, allowWrap, Modifier.fillMaxWidth())

                if (useTwoColumns) {
                    gridItems.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(chipSpacing)
                        ) {
                            rowItems.forEach { (mins, label, isCustomItem) ->
                                renderOptionChip(mins, label, isCustomItem, allowWrap, Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    gridItems.forEach { (mins, label, isCustomItem) ->
                        renderOptionChip(mins, label, isCustomItem, allowWrap, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }

    val sizeSpec = tween<IntSize>(
        durationMillis = CUSTOM_TIMER_ANIM_DURATION_MS,
        easing = FastOutSlowInEasing
    )
    val fadeSpec = tween<Float>(
        durationMillis = CUSTOM_TIMER_ANIM_DURATION_MS,
        easing = FastOutSlowInEasing
    )
    AnimatedVisibility(
        visible = isCustomSelected,
        enter = expandVertically(animationSpec = sizeSpec, expandFrom = Alignment.Top) +
            fadeIn(animationSpec = fadeSpec),
        exit = shrinkVertically(animationSpec = sizeSpec, shrinkTowards = Alignment.Top) +
            fadeOut(animationSpec = fadeSpec)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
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
}

@Composable
private fun PowerTimerOptionChip(
    label: String,
    isSelected: Boolean,
    testTag: String,
    allowWrap: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 12.dp
) {
    val bgColor by animateColorAsState(
        targetValue = if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBgElevated,
        animationSpec = tween(durationMillis = TIMER_CHIP_COLOR_ANIM_DURATION_MS),
        label = "power_timer_chip_bg"
    )
    val textColor by animateColorAsState(
        targetValue = if (isSelected) PulseCyan else TextMutedDark,
        animationSpec = tween(durationMillis = TIMER_CHIP_COLOR_ANIM_DURATION_MS),
        label = "power_timer_chip_text"
    )

    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .semantics {
                role = Role.RadioButton
                selected = isSelected
            }
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = 12.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = textColor,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
            ),
            textAlign = TextAlign.Center,
            maxLines = if (allowWrap) 2 else 1,
            softWrap = allowWrap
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
