package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveChipGrid
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseOnCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark

@Composable
internal fun SectionHeaderLabel(
    title: String,
    icon: ImageVector
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = null, tint = PulseCyan, modifier = Modifier.size(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(
                color = PulseCyan,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.sp
            )
        )
    }
}

@Composable
internal fun SettingsCard(
    modifier: Modifier = Modifier,
    verticalSpacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
        border = CardDefaults.outlinedCardBorder()
            .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing),
            content = content
        )
    }
}

@Composable
internal fun GranularToggleRow(
    title: String,
    subtitle: String,
    isChecked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = if (isChecked) PulseCyan else TextSecondaryDark,
    iconSize: Dp = 18.dp,
    titleBold: Boolean = false,
    enabled: Boolean = true,
    verticalSpacing: Dp = 0.dp,
    switchTestTag: String? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(verticalSpacing)
        ) {
            if (icon != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(iconSize)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (titleBold) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (enabled) TextPrimaryDark else TextMutedDark
                        )
                    )
                }
            } else {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (titleBold) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (enabled) TextPrimaryDark else TextMutedDark
                    )
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
            )
        }
        Switch(
            checked = isChecked,
            onCheckedChange = onToggle,
            enabled = enabled,
            colors = settingsSwitchColors(),
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier
        )
    }
}

@Composable
internal fun SettingsSecondsPresetChipsRow(
    presets: List<Int>,
    selectedSeconds: Int,
    accentColor: Color,
    onSelectSeconds: (Int) -> Unit,
    testTagPrefix: String? = null
) {
    AdaptiveChipGrid(
        modifier = Modifier.fillMaxWidth(),
        horizontalSpacing = 6.dp,
        verticalSpacing = 6.dp
    ) {
        presets.forEach { seconds ->
            val isSelected = selectedSeconds == seconds
            val chipModifier = Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isSelected) accentColor.copy(alpha = 0.25f) else PulseCardBg)
                .border(
                    1.dp,
                    if (isSelected) accentColor else PulseBorder,
                    RoundedCornerShape(8.dp)
                )
                .selectable(
                    selected = isSelected,
                    role = Role.Tab,
                    onClick = { onSelectSeconds(seconds) }
                )
                .let { mod ->
                    if (testTagPrefix != null) mod.testTag("${testTagPrefix}_chip_$seconds") else mod
                }
                .padding(horizontal = 6.dp)

            Box(
                modifier = chipModifier,
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.common_seconds_short, seconds),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (isSelected) accentColor else TextMutedDark,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 11.sp
                    )
                )
            }
        }
    }
}

@Composable
internal fun SettingsFineTuneStepperRow(
    label: String,
    currentSeconds: Int,
    stepSeconds: Int,
    minSeconds: Int,
    maxSeconds: Int,
    decreaseDescription: String,
    increaseDescription: String,
    onChangeSeconds: (Int) -> Unit
) {
    AdaptiveOverflowPair(
        modifier = Modifier.fillMaxWidth(),
        horizontalSpacing = 8.dp,
        verticalSpacing = 6.dp,
        stackEndAligned = true
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { onChangeSeconds((currentSeconds - stepSeconds).coerceAtLeast(minSeconds)) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.Remove, contentDescription = decreaseDescription, modifier = Modifier.size(16.dp))
            }
            Text(
                text = stringResource(R.string.common_seconds_short, currentSeconds),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.Bold
                ),
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            OutlinedButton(
                onClick = { onChangeSeconds((currentSeconds + stepSeconds).coerceAtMost(maxSeconds)) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = increaseDescription, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
internal fun settingsSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = PulseOnCyan,
    checkedTrackColor = PulseCyan,
    uncheckedThumbColor = TextMutedDark,
    uncheckedTrackColor = PulseCardBg
)
