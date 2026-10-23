package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.PulseAmber
import com.example.ui.theme.PulseBorder
import com.example.ui.theme.PulseCardBgElevated
import com.example.ui.theme.PulseCyan
import com.example.ui.theme.PulseEmerald
import com.example.ui.theme.TextMutedDark
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import com.example.util.HapticIntensity
import com.example.viewmodel.DeskPulseUiState

@Composable
fun SettingsDialog(
    state: DeskPulseUiState,
    onSetHapticEnabled: (Boolean) -> Unit,
    onSetHapticIntensity: (HapticIntensity) -> Unit,
    onSetHapticOnButtons: (Boolean) -> Unit,
    onSetHapticOnSliders: (Boolean) -> Unit,
    onSetHapticOnPowerActions: (Boolean) -> Unit,
    onTestHaptic: (HapticIntensity) -> Unit,
    onSetAutoHeartbeat: (Boolean) -> Unit,
    onSetHeartbeatInterval: (Int) -> Unit,
    onToggleSimulator: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("app_settings_dialog"),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(PulseCyan.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        tint = PulseCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column {
                    Text(
                        text = "App Settings",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                    Text(
                        text = "Haptic feedback & network preferences",
                        style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Section 1: Haptic Feedback
                SectionHeaderLabel(title = "HAPTIC FEEDBACK", icon = Icons.Default.Vibration)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Master Haptic Toggle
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
                                colors = switchColors(),
                                modifier = Modifier.testTag("haptic_master_switch")
                            )
                        }

                        if (state.hapticEnabled) {
                            HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                            // Vibration Intensity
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
                                HapticIntensity.values().forEach { intensity ->
                                    val isSelected = state.hapticIntensity == intensity
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else Color(0xFF0F172A))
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

                            // Granular toggles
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

                // Section 2: Connection & Heartbeat Monitoring
                SectionHeaderLabel(title = "CONNECTION MONITORING", icon = Icons.Default.Sensors)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder().copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Auto-Heartbeat Toggle
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Heartbeat Status",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = "Periodically ping PC to detect online/offline state",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Switch(
                                checked = state.autoHeartbeatEnabled,
                                onCheckedChange = onSetAutoHeartbeat,
                                colors = switchColors(),
                                modifier = Modifier.testTag("auto_heartbeat_switch")
                            )
                        }

                        if (state.autoHeartbeatEnabled) {
                            HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                            Text(
                                text = "CHECK INTERVAL",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(3 to "3s (Fast)", 5 to "5s (Balanced)", 15 to "15s (Power)").forEach { (interval, label) ->
                                    val isSelected = state.heartbeatIntervalSeconds == interval
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else Color(0xFF0F172A))
                                            .clickable { onSetHeartbeatInterval(interval) }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = if (isSelected) PulseCyan else TextMutedDark,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                fontSize = 10.sp
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // Simulator Mode Toggle Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Simulator Demo Mode",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = if (state.isSimulatedMode) "Interactive test mode active" else "Real local network communication",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Switch(
                                checked = state.isSimulatedMode,
                                onCheckedChange = { onToggleSimulator() },
                                colors = switchColors(),
                                modifier = Modifier.testTag("simulator_mode_switch")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = PulseCyan, contentColor = Color.Black),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("close_settings_button")
            ) {
                Text("Done", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun GranularToggleRow(
    title: String,
    subtitle: String,
    isChecked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(color = TextMutedDark)
            )
        }
        Switch(
            checked = isChecked,
            onCheckedChange = onToggle,
            colors = switchColors()
        )
    }
}

@Composable
private fun SectionHeaderLabel(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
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
private fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.Black,
    checkedTrackColor = PulseCyan,
    uncheckedThumbColor = TextMutedDark,
    uncheckedTrackColor = Color(0xFF0F172A)
)
