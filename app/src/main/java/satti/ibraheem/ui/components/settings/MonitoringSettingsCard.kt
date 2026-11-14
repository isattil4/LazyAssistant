package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun MonitoringSettingsSection(
    state: LazyAssUiState,
    onSetAutoHeartbeat: (Boolean) -> Unit,
    onSetHeartbeatInterval: (Int) -> Unit,
    onToggleSimulator: () -> Unit
) {
    SectionHeaderLabel(title = "CONNECTION MONITORING", icon = Icons.Default.Sensors)

    SettingsCard {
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
                colors = settingsSwitchColors(),
                modifier = Modifier.testTag("auto_heartbeat_switch")
            )
        }

        if (state.autoHeartbeatEnabled) {
            HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "POLLING INTERVAL",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                )
                Text(
                    text = "${state.heartbeatIntervalSeconds}s",
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(2 to "2s", 3 to "3s", 5 to "5s", 10 to "10s", 30 to "30s").forEach { (interval, label) ->
                    val isSelected = state.heartbeatIntervalSeconds == interval
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSelected) PulseCyan.copy(alpha = 0.25f) else PulseCardBg)
                            .clickable { onSetHeartbeatInterval(interval) }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = if (isSelected) PulseCyan else TextMutedDark,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 11.sp
                            )
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Fine Tune Interval",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSetHeartbeatInterval((state.heartbeatIntervalSeconds - 1).coerceAtLeast(1)) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.size(height = 28.dp, width = 36.dp)
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease interval", modifier = Modifier.size(12.dp))
                    }
                    Text(
                        text = "${state.heartbeatIntervalSeconds}s",
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = TextPrimaryDark,
                            fontWeight = FontWeight.Bold
                        ),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    OutlinedButton(
                        onClick = { onSetHeartbeatInterval((state.heartbeatIntervalSeconds + 1).coerceAtMost(120)) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.size(height = 28.dp, width = 36.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Increase interval", modifier = Modifier.size(12.dp))
                    }
                }
            }
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Interactive Demo Mode",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = "Simulates PC and VLC responses when testing without a physical PC nearby",
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.isSimulatedMode,
                onCheckedChange = { onToggleSimulator() },
                colors = settingsSwitchColors(),
                modifier = Modifier.testTag("simulator_mode_switch")
            )
        }
    }
}
