package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.R
import satti.ibraheem.ui.components.AdaptiveOverflowPair
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

private val HEARTBEAT_INTERVAL_PRESETS = listOf(2, 3, 5, 10, 30)

@Composable
internal fun MonitoringSettingsSection(
    state: LazyAssUiState,
    onSetAutoHeartbeat: (Boolean) -> Unit,
    onSetHeartbeatInterval: (Int) -> Unit,
    onToggleSimulator: () -> Unit
) {
    SectionHeaderLabel(
        title = stringResource(R.string.monitoring_section_title),
        icon = Icons.Default.Sensors
    )

    SettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = stringResource(R.string.monitoring_auto_heartbeat_title),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = stringResource(R.string.monitoring_auto_heartbeat_desc),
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

            AdaptiveOverflowPair(
                modifier = Modifier.fillMaxWidth(),
                horizontalSpacing = 8.dp,
                verticalSpacing = 4.dp,
                stackEndAligned = true
            ) {
                Text(
                    text = stringResource(R.string.monitoring_polling_interval),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp
                    )
                )
                Text(
                    text = stringResource(R.string.common_seconds_short, state.heartbeatIntervalSeconds),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = PulseCyan,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            SettingsSecondsPresetChipsRow(
                presets = HEARTBEAT_INTERVAL_PRESETS,
                selectedSeconds = state.heartbeatIntervalSeconds,
                accentColor = PulseCyan,
                onSelectSeconds = onSetHeartbeatInterval,
                testTagPrefix = "monitoring_interval"
            )

            SettingsFineTuneStepperRow(
                label = stringResource(R.string.monitoring_fine_tune),
                currentSeconds = state.heartbeatIntervalSeconds,
                stepSeconds = 1,
                minSeconds = 1,
                maxSeconds = 120,
                decreaseDescription = stringResource(R.string.monitoring_decrease_cd),
                increaseDescription = stringResource(R.string.monitoring_increase_cd),
                onChangeSeconds = onSetHeartbeatInterval
            )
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
                    text = stringResource(R.string.monitoring_demo_title),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
                )
                Text(
                    text = stringResource(R.string.monitoring_demo_desc),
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
