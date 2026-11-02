package satti.ibraheem.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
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
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.viewmodel.DeskPulseUiState

@Composable
fun SettingsDialog(
    state: DeskPulseUiState,
    isSystemInDark: Boolean,
    isDarkTheme: Boolean,
    onSetThemeMode: (AppThemeMode) -> Unit,
    onSetAmoledDark: (Boolean) -> Unit,
    onSetPortraitLocked: (Boolean) -> Unit = {},
    onSetHapticEnabled: (Boolean) -> Unit,
    onSetHapticIntensity: (HapticIntensity) -> Unit,
    onSetHapticOnButtons: (Boolean) -> Unit,
    onSetHapticOnSliders: (Boolean) -> Unit,
    onSetHapticOnPowerActions: (Boolean) -> Unit,
    onTestHaptic: (HapticIntensity) -> Unit,
    onSetAutoHeartbeat: (Boolean) -> Unit,
    onSetHeartbeatInterval: (Int) -> Unit,
    onSetVlcSeekSeconds: (Int) -> Unit,
    onSetQuickTilesRequireUnlock: (Boolean) -> Unit = {},
    onSetQuickTilesShutdownDelay: (Int) -> Unit = {},
    onSetQuickTilesRestartDelay: (Int) -> Unit = {},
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
                        text = "Theme, quick tiles, haptics & network",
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
                // Section 0: Appearance & Theme
                SectionHeaderLabel(title = "APPEARANCE & THEME", icon = Icons.Default.Palette)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("theme_settings_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // AMOLED Pitch Black Mode Toggle Row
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
                                    text = "AMOLED Dark Mode",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = if (isDarkTheme) {
                                        "Pure black (#000000) surfaces for OLED battery savings"
                                    } else {
                                        "Applies pure black (#000000) whenever dark mode is active"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Switch(
                                checked = state.isAmoledDark,
                                onCheckedChange = { onSetAmoledDark(it) },
                                colors = switchColors(),
                                modifier = Modifier.testTag("amoled_dark_mode_switch")
                            )
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // 3-Way Mode Selection (System Auto, Light, Dark)
                        Text(
                            text = "THEME MODE PREFERENCE",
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
                            AppThemeMode.values().forEach { mode ->
                                val isSelected = state.themeMode == mode
                                val (icon, label) = when (mode) {
                                    AppThemeMode.SYSTEM -> Pair(
                                        Icons.Default.BrightnessAuto,
                                        "Auto"
                                    )

                                    AppThemeMode.LIGHT -> Pair(Icons.Default.LightMode, "Light")
                                    AppThemeMode.DARK -> Pair(Icons.Default.DarkMode, "Dark")
                                }

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) PulseCyan.copy(alpha = 0.2f) else PulseCardBg)
                                        .border(
                                            1.dp,
                                            if (isSelected) PulseCyan else PulseBorder,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { onSetThemeMode(mode) }
                                        .padding(vertical = 10.dp, horizontal = 4.dp)
                                        .testTag("theme_mode_button_${mode.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = if (isSelected) PulseCyan else TextSecondaryDark,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) PulseCyan else TextMutedDark
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // Lock App to Portrait Mode Toggle Row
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
                                        imageVector = Icons.Default.ScreenLockPortrait,
                                        contentDescription = null,
                                        tint = if (state.isPortraitLocked) PulseCyan else TextSecondaryDark,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Lock to Portrait Mode",
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimaryDark
                                        )
                                    )
                                }
                                Text(
                                    text = if (state.isPortraitLocked) {
                                        "Orientation is locked to portrait mode (auto-rotation disabled)"
                                    } else {
                                        "Lock display strictly to portrait orientation and prevent auto-rotation"
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Switch(
                                checked = state.isPortraitLocked,
                                onCheckedChange = { onSetPortraitLocked(it) },
                                colors = switchColors(),
                                modifier = Modifier.testTag("portrait_mode_lock_switch")
                            )
                        }
                    }
                }

                // Section 1: Quick Settings Tiles
                SectionHeaderLabel(title = "QUICK SETTINGS TILES", icon = Icons.Default.Tune)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_settings_tiles_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Gate tiles behind device unlock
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
                                onCheckedChange = { onSetQuickTilesRequireUnlock(it) },
                                colors = switchColors(),
                                modifier = Modifier.testTag("qs_require_unlock_switch")
                            )
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // Quick Shutdown Delay
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)) {
                                Text(
                                    text = "Quick Shutdown Delay",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = "Delay countdown before PC powers off from notification shade tile",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Text(
                                text = if (state.quickTilesShutdownDelaySeconds > 0) "${state.quickTilesShutdownDelaySeconds}s" else "Immediate (0s)",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseRose,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }

                        // Presets
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                0 to "0s",
                                5 to "5s",
                                10 to "10s",
                                30 to "30s",
                                60 to "60s"
                            ).forEach { (seconds, label) ->
                                val isSelected = state.quickTilesShutdownDelaySeconds == seconds
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) PulseRose.copy(alpha = 0.25f) else PulseCardBg)
                                        .border(
                                            1.dp,
                                            if (isSelected) PulseRose else PulseBorder,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { onSetQuickTilesShutdownDelay(seconds) }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (isSelected) PulseRose else TextMutedDark,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            }
                        }

                        // Stepper for custom seconds
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Fine Tune Shutdown Delay",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        onSetQuickTilesShutdownDelay(
                                            (state.quickTilesShutdownDelaySeconds - 5).coerceAtLeast(
                                                0
                                            )
                                        )
                                    },
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp,
                                        vertical = 2.dp
                                    ),
                                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Remove,
                                        contentDescription = "Decrease shutdown delay",
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = "${state.quickTilesShutdownDelaySeconds}s",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        color = TextPrimaryDark,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                OutlinedButton(
                                    onClick = {
                                        onSetQuickTilesShutdownDelay(
                                            (state.quickTilesShutdownDelaySeconds + 5).coerceAtMost(
                                                300
                                            )
                                        )
                                    },
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp,
                                        vertical = 2.dp
                                    ),
                                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Increase shutdown delay",
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // Quick Restart Delay
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)) {
                                Text(
                                    text = "Quick Restart Delay",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = "Delay countdown before PC restarts when triggered from Quick Settings tile",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Text(
                                text = if (state.quickTilesRestartDelaySeconds > 0) "${state.quickTilesRestartDelaySeconds}s" else "Immediate (0s)",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseAmber,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }

                        // Presets
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                0 to "0s",
                                5 to "5s",
                                10 to "10s",
                                30 to "30s",
                                60 to "60s"
                            ).forEach { (seconds, label) ->
                                val isSelected = state.quickTilesRestartDelaySeconds == seconds
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBg)
                                        .border(
                                            1.dp,
                                            if (isSelected) PulseAmber else PulseBorder,
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { onSetQuickTilesRestartDelay(seconds) }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (isSelected) PulseAmber else TextMutedDark,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            }
                        }

                        // Stepper for custom restart seconds
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Fine Tune Restart Delay",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        onSetQuickTilesRestartDelay(
                                            (state.quickTilesRestartDelaySeconds - 5).coerceAtLeast(
                                                0
                                            )
                                        )
                                    },
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp,
                                        vertical = 2.dp
                                    ),
                                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Remove,
                                        contentDescription = "Decrease restart delay",
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = "${state.quickTilesRestartDelaySeconds}s",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        color = TextPrimaryDark,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                OutlinedButton(
                                    onClick = {
                                        onSetQuickTilesRestartDelay(
                                            (state.quickTilesRestartDelaySeconds + 5).coerceAtMost(
                                                300
                                            )
                                        )
                                    },
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp,
                                        vertical = 2.dp
                                    ),
                                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Increase restart delay",
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Section 2: Haptic Feedback
                SectionHeaderLabel(title = "HAPTIC FEEDBACK", icon = Icons.Default.Vibration)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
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

                // Section 3: Connection & Heartbeat Monitoring
                SectionHeaderLabel(title = "CONNECTION MONITORING", icon = Icons.Default.Sensors)

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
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
                                listOf(
                                    2 to "2s",
                                    3 to "3s",
                                    5 to "5s",
                                    10 to "10s",
                                    30 to "30s"
                                ).forEach { (interval, label) ->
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

                            // Fine interval stepper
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
                                        onClick = {
                                            onSetHeartbeatInterval(
                                                (state.heartbeatIntervalSeconds - 1).coerceAtLeast(
                                                    1
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(
                                            horizontal = 8.dp,
                                            vertical = 2.dp
                                        ),
                                        modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Remove,
                                            contentDescription = "Decrease interval",
                                            modifier = Modifier.size(12.dp)
                                        )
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
                                        onClick = {
                                            onSetHeartbeatInterval(
                                                (state.heartbeatIntervalSeconds + 1).coerceAtMost(
                                                    120
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(
                                            horizontal = 8.dp,
                                            vertical = 2.dp
                                        ),
                                        modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = "Increase interval",
                                            modifier = Modifier.size(12.dp)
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
                                colors = switchColors(),
                                modifier = Modifier.testTag("simulator_mode_switch")
                            )
                        }
                    }
                }

                // Section 4: VLC Media Remote Controls & Seek Time Customization
                SectionHeaderLabel(
                    title = "VLC PLAYBACK CONTROLS",
                    icon = Icons.Default.OndemandVideo
                )

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vlc_settings_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Rewind / Fast-Forward Step",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = "Time skipped when tapping rewind or forward buttons in VLC remote",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Text(
                                text = "±${state.vlcSeekSeconds}s",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseAmber,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                        }

                        // Presets
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(5, 10, 15, 30, 60).forEach { seconds ->
                                val isSelected = state.vlcSeekSeconds == seconds
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) PulseAmber.copy(alpha = 0.25f) else PulseCardBg)
                                        .clickable { onSetVlcSeekSeconds(seconds) }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${seconds}s",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (isSelected) PulseAmber else TextMutedDark,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            }
                        }

                        // Stepper for custom seconds
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Custom Seek Interval",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        onSetVlcSeekSeconds(
                                            (state.vlcSeekSeconds - 5).coerceAtLeast(
                                                1
                                            )
                                        )
                                    },
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp,
                                        vertical = 2.dp
                                    ),
                                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Remove,
                                        contentDescription = "Decrease seek time",
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = "${state.vlcSeekSeconds}s",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        color = TextPrimaryDark,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                OutlinedButton(
                                    onClick = {
                                        onSetVlcSeekSeconds(
                                            (state.vlcSeekSeconds + 5).coerceAtMost(
                                                300
                                            )
                                        )
                                    },
                                    contentPadding = PaddingValues(
                                        horizontal = 8.dp,
                                        vertical = 2.dp
                                    ),
                                    modifier = Modifier.size(height = 28.dp, width = 36.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = "Increase seek time",
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(
                    containerColor = PulseCyan,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("settings_done_button")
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
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimaryDark
                )
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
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
private fun SectionHeaderLabel(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector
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
private fun switchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = PulseCyan,
    uncheckedThumbColor = TextMutedDark,
    uncheckedTrackColor = PulseCardBg
)
