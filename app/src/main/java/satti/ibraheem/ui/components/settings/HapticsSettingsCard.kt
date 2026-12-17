package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveChipGrid
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun HapticsSettingsSection(
    state: LazyAssUiState,
    onSetHapticEnabled: (Boolean) -> Unit,
    onSetHapticIntensity: (HapticIntensity) -> Unit,
    onSetHapticOnButtons: (Boolean) -> Unit,
    onSetHapticOnSliders: (Boolean) -> Unit,
    onSetHapticOnPowerActions: (Boolean) -> Unit,
    onTestHaptic: (HapticIntensity) -> Unit
) {
    HapticsSettingsSection(
        hapticEnabled = state.hapticEnabled,
        hapticIntensity = state.hapticIntensity,
        hapticOnButtons = state.hapticOnButtons,
        hapticOnSliders = state.hapticOnSliders,
        hapticOnPowerActions = state.hapticOnPowerActions,
        onSetHapticEnabled = onSetHapticEnabled,
        onSetHapticIntensity = onSetHapticIntensity,
        onSetHapticOnButtons = onSetHapticOnButtons,
        onSetHapticOnSliders = onSetHapticOnSliders,
        onSetHapticOnPowerActions = onSetHapticOnPowerActions,
        onTestHaptic = onTestHaptic
    )
}

@Composable
internal fun HapticsSettingsSection(
    hapticEnabled: Boolean,
    hapticIntensity: HapticIntensity,
    hapticOnButtons: Boolean,
    hapticOnSliders: Boolean,
    hapticOnPowerActions: Boolean,
    onSetHapticEnabled: (Boolean) -> Unit,
    onSetHapticIntensity: (HapticIntensity) -> Unit,
    onSetHapticOnButtons: (Boolean) -> Unit,
    onSetHapticOnSliders: (Boolean) -> Unit,
    onSetHapticOnPowerActions: (Boolean) -> Unit,
    onTestHaptic: (HapticIntensity) -> Unit
) {
    SectionHeaderLabel(
        title = stringResource(R.string.haptics_section_title),
        icon = Icons.Default.Vibration
    )

    SettingsCard {
        GranularToggleRow(
            title = stringResource(R.string.haptics_enable_title),
            subtitle = stringResource(R.string.haptics_enable_desc),
            isChecked = hapticEnabled,
            onToggle = onSetHapticEnabled,
            titleBold = true,
            switchTestTag = "haptic_master_switch"
        )

        if (hapticEnabled) {
            HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

            Text(
                text = stringResource(R.string.haptics_intensity_header),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseCyan,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            )

            AdaptiveChipGrid(
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 8.dp,
                verticalSpacing = 8.dp
            ) {
                HapticIntensity.entries.forEach { intensity ->
                    val isSelected = hapticIntensity == intensity
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBg)
                            .border(
                                1.dp,
                                if (isSelected) PulseCyan else PulseBorder,
                                RoundedCornerShape(8.dp)
                            )
                            .selectable(
                                selected = isSelected,
                                role = Role.Tab,
                                onClick = {
                                    onSetHapticIntensity(intensity)
                                    onTestHaptic(intensity)
                                }
                            )
                            .testTag("haptic_intensity_${intensity.name.lowercase()}")
                            .padding(vertical = 8.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = intensity.displayName,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isSelected) PulseCyan else TextMutedDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            )
                        )
                    }
                }
            }

            HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

            GranularToggleRow(
                title = stringResource(R.string.haptics_buttons_title),
                subtitle = stringResource(R.string.haptics_buttons_desc),
                isChecked = hapticOnButtons,
                onToggle = onSetHapticOnButtons
            )

            GranularToggleRow(
                title = stringResource(R.string.haptics_sliders_title),
                subtitle = stringResource(R.string.haptics_sliders_desc),
                isChecked = hapticOnSliders,
                onToggle = onSetHapticOnSliders
            )

            GranularToggleRow(
                title = stringResource(R.string.haptics_power_title),
                subtitle = stringResource(R.string.haptics_power_desc),
                isChecked = hapticOnPowerActions,
                onToggle = onSetHapticOnPowerActions
            )
        }
    }
}
