package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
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
    SectionHeaderLabel(title = "HAPTIC FEEDBACK", icon = Icons.Default.Vibration)

    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Enable Haptics",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = "Vibrations on taps, volume sliders, and power actions",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.hapticEnabled,
                onCheckedChange = onSetHapticEnabled,
                colors = settingsSwitchColors(),
                modifier = Modifier.testTag("haptic_master_switch")
            )
        }

        if (state.hapticEnabled) {
            HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

            Text(
                text = "VIBRATION INTENSITY",
                style = MaterialTheme.typography.labelSmall.copy(
                    color = PulseCyan,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HapticIntensity.entries.forEach { intensity ->
                    val isSelected = state.hapticIntensity == intensity
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBg)
                            .clickable {
                                onSetHapticIntensity(intensity)
                                onTestHaptic(intensity)
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = intensity.displayName,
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
                title = "Buttons & Controls",
                subtitle = "Play/pause, next, mute, and steppers",
                isChecked = state.hapticOnButtons,
                onToggle = onSetHapticOnButtons
            )

            GranularToggleRow(
                title = "Volume & Timeline Sliders",
                subtitle = "Tactile tick during scrubbing",
                isChecked = state.hapticOnSliders,
                onToggle = onSetHapticOnSliders
            )

            GranularToggleRow(
                title = "Power Commands",
                subtitle = "Strong pulse for Shutdown, Sleep & WOL",
                isChecked = state.hapticOnPowerActions,
                onToggle = onSetHapticOnPowerActions
            )
        }
    }
}
