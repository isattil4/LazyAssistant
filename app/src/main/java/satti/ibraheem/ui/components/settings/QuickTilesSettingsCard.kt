package satti.ibraheem.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
internal fun QuickTilesSettingsSection(
    state: LazyAssUiState,
    onSetQuickTilesRequireUnlock: (Boolean) -> Unit,
    onSetQuickTilesShutdownDelay: (Int) -> Unit,
    onSetQuickTilesRestartDelay: (Int) -> Unit
) {
    SectionHeaderLabel(title = "QUICK SETTINGS TILES", icon = Icons.Default.Tune)

    SettingsCard(modifier = Modifier.testTag("quick_settings_tiles_card")) {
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (state.quickTilesRequireUnlock) PulseCyan else TextSecondaryDark,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Require Device Unlock",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = TextPrimaryDark
                        )
                    )
                }
                Text(
                    text = if (state.quickTilesRequireUnlock) {
                        "Quick tiles will prompt to unlock phone before sending commands to PC"
                    } else {
                        "Quick tiles can be activated directly from phone lockscreen without unlocking"
                    },
                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                )
            }
            Switch(
                checked = state.quickTilesRequireUnlock,
                onCheckedChange = onSetQuickTilesRequireUnlock,
                colors = settingsSwitchColors(),
                modifier = Modifier.testTag("qs_require_unlock_switch")
            )
        }

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        TileDelayControl(
            title = "Quick Shutdown Delay",
            subtitle = "Delay countdown before PC powers off from notification shade tile",
            fineTuneLabel = "Fine Tune Shutdown Delay",
            currentSeconds = state.quickTilesShutdownDelaySeconds,
            accentColor = PulseRose,
            decreaseDesc = "Decrease shutdown delay",
            increaseDesc = "Increase shutdown delay",
            testTagPrefix = "qs_shutdown_delay",
            onChangeSeconds = onSetQuickTilesShutdownDelay
        )

        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

        TileDelayControl(
            title = "Quick Restart Delay",
            subtitle = "Delay countdown before PC restarts when triggered from Quick Settings tile",
            fineTuneLabel = "Fine Tune Restart Delay",
            currentSeconds = state.quickTilesRestartDelaySeconds,
            accentColor = PulseAmber,
            decreaseDesc = "Decrease restart delay",
            increaseDesc = "Increase restart delay",
            testTagPrefix = "qs_restart_delay",
            onChangeSeconds = onSetQuickTilesRestartDelay
        )
    }
}

@Composable
private fun TileDelayControl(
    title: String,
    subtitle: String,
    fineTuneLabel: String,
    currentSeconds: Int,
    accentColor: Color,
    decreaseDesc: String,
    increaseDesc: String,
    testTagPrefix: String,
    onChangeSeconds: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Bold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
            )
        }
        Text(
            text = if (currentSeconds > 0) "${currentSeconds}s" else "Immediate (0s)",
            style = MaterialTheme.typography.labelSmall.copy(
                color = accentColor,
                fontWeight = FontWeight.Bold
            )
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DELAY_PRESETS.forEach { (seconds, label) ->
            val isSelected = currentSeconds == seconds
            Box(
                modifier = Modifier
                    .weight(1f)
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
                        onClick = { onChangeSeconds(seconds) }
                    )
                    .testTag("${testTagPrefix}_chip_$seconds"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = if (isSelected) accentColor else TextMutedDark,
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
            text = fineTuneLabel,
            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = { onChangeSeconds((currentSeconds - 5).coerceAtLeast(0)) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.Remove, contentDescription = decreaseDesc, modifier = Modifier.size(16.dp))
            }
            Text(
                text = "${currentSeconds}s",
                style = MaterialTheme.typography.labelMedium.copy(
                    color = TextPrimaryDark,
                    fontWeight = FontWeight.Bold
                ),
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            OutlinedButton(
                onClick = { onChangeSeconds((currentSeconds + 5).coerceAtMost(300)) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = increaseDesc, modifier = Modifier.size(16.dp))
            }
        }
    }
}

private val DELAY_PRESETS = listOf(0 to "0s", 5 to "5s", 10 to "10s", 30 to "30s", 60 to "60s")
