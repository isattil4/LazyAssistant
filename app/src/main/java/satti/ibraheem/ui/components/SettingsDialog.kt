package satti.ibraheem.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Security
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.ConnectedClient
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
fun SettingsDialog(
    state: LazyAssUiState,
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
    onPairWithPin: (String) -> Unit = {},
    onRevokeClient: (String) -> Unit = {},
    onUpdateDeviceName: (String) -> Unit = {},
    onRefreshClients: () -> Unit = {},
    onScanQr: (satti.ibraheem.util.QrConnectionPayload) -> Unit = {},
    onToggleDebugMode: (Boolean) -> Unit = {},
    onSetLogLevel: (satti.ibraheem.model.LogLevel) -> Unit = {},
    onClearLogs: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var showEditNameDialog by remember { mutableStateOf(false) }
    var editedDeviceName by remember(state.deviceName) { mutableStateOf(state.deviceName) }
    var pinInput by remember { mutableStateOf("") }
    var showQrShareDialog by remember { mutableStateOf(false) }
    var showQrScanDialog by remember { mutableStateOf(false) }
    var showLoggingDialog by remember { mutableStateOf(false) }
    val dialogSnackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.lastNotification) {
        state.lastNotification?.let { notif ->
            dialogSnackbarHostState.showSnackbar(notif.message)
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.material3.Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("app_settings_dialog"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                border = androidx.compose.foundation.BorderStroke(1.dp, PulseBorder)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Header Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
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

                // Section 3.5: Multi-Device Remote & Pairing
                SectionHeaderLabel(title = "MULTI-DEVICE & REMOTE PAIRING", icon = Icons.Default.Devices)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("multi_device_pairing_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Current Remote Identity Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "This Remote Device",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = "${state.deviceName} • ID: ${state.deviceId.take(8)}...",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }

                            // Role Chip Badge
                            val isAdmin = state.deviceRole.equals("admin", ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isAdmin) PulseEmerald.copy(alpha = 0.2f) else PulseAmber.copy(alpha = 0.2f))
                                    .border(
                                        1.dp,
                                        if (isAdmin) PulseEmerald else PulseAmber,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isAdmin) Icons.Default.Security else Icons.Default.Lock,
                                        contentDescription = null,
                                        tint = if (isAdmin) PulseEmerald else PulseAmber,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = if (isAdmin) "ADMIN" else "GUEST",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            color = if (isAdmin) PulseEmerald else PulseAmber,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                    )
                                }
                            }
                        }

                        // Pub/Sub SSE Sync Status indicator
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (state.isSseConnected) PulseEmerald else PulseAmber)
                            )
                            Text(
                                text = if (state.isSseConnected) {
                                    "Live Pub/Sub Stream Connected (v${state.stateVersion})"
                                } else {
                                    "Polling / Idle Standby Mode"
                                },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = if (state.isSseConnected) PulseEmerald else TextSecondaryDark,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                        }

                        // Edit Friendly Name Button
                        OutlinedButton(
                            onClick = {
                                editedDeviceName = state.deviceName
                                showEditNameDialog = true
                            },
                            modifier = Modifier.fillMaxWidth().testTag("edit_device_name_button"),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 12.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp), tint = PulseCyan)
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Change Remote Name", color = PulseCyan, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // 4-Digit PIN Pairing Input for Admin authorization
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "PAIR DEVICE (ADMIN PRIVILEGES)",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                            )
                            Text(
                                text = "Enter the 4-digit PIN displayed on the PC server terminal or logs to authorize administrative power controls.",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark, lineHeight = 16.sp)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = pinInput,
                                    onValueChange = { if (it.length <= 6) pinInput = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("4-digit PIN", fontSize = 12.sp) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("pin_pairing_input"),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = PulseCyan,
                                        unfocusedBorderColor = PulseBorder,
                                        focusedLabelColor = PulseCyan,
                                        unfocusedLabelColor = TextSecondaryDark,
                                        cursorColor = PulseCyan,
                                        focusedTextColor = TextPrimaryDark,
                                        unfocusedTextColor = TextPrimaryDark
                                    )
                                )

                                Button(
                                    onClick = {
                                        if (pinInput.isNotBlank()) {
                                            onPairWithPin(pinInput.trim())
                                            pinInput = ""
                                        }
                                    },
                                    enabled = pinInput.length >= 4,
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = PulseCyan,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier
                                        .size(height = 54.dp, width = 90.dp)
                                        .testTag("pair_pin_submit_button")
                                ) {
                                    Text("Pair", fontWeight = FontWeight.Bold)
                                }
                            }

                            // Quick QR Connect Buttons (Invite Guest/Admin or Scan Client QR)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isDeviceAdmin = state.deviceRole.equals("admin", ignoreCase = true) && state.selectedProfile?.isGuest != true
                                if (isDeviceAdmin) {
                                    Button(
                                        onClick = { showQrShareDialog = true },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("settings_share_qr_button"),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = PulseCyan.copy(alpha = 0.2f),
                                            contentColor = PulseCyan
                                        ),
                                        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 10.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.QrCode2,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = PulseCyan
                                        )
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text(
                                            "Invite via QR",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                    }
                                }

                                Button(
                                    onClick = { showQrScanDialog = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_scan_qr_button"),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = PulseCyan.copy(alpha = 0.2f),
                                        contentColor = PulseCyan
                                    ),
                                    contentPadding = PaddingValues(vertical = 8.dp, horizontal = 10.dp)
                                ) {
                                    Icon(
                                        Icons.Default.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = PulseCyan
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(
                                        "Scan QR Code",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // Active Connected Devices List
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "CONNECTED REMOTES (${state.connectedClients.size})",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                            )
                            IconButton(
                                onClick = onRefreshClients,
                                modifier = Modifier.size(24.dp).testTag("refresh_connected_clients_button")
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = "Refresh connected devices",
                                    tint = PulseCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        if (state.connectedClients.isEmpty()) {
                            Text(
                                text = "No other active remotes registered with PC server.",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = TextMutedDark,
                                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                                )
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.connectedClients.forEach { client ->
                                    val isCurrentDevice = client.deviceId == state.deviceId

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(PulseCardBg)
                                            .border(
                                                1.dp,
                                                if (isCurrentDevice) PulseCyan.copy(alpha = 0.4f) else PulseBorder,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .padding(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = client.name.ifBlank { "Remote Client" },
                                                        style = MaterialTheme.typography.bodySmall.copy(
                                                            fontWeight = FontWeight.Bold,
                                                            color = TextPrimaryDark
                                                        )
                                                    )
                                                    if (isCurrentDevice) {
                                                        Text(
                                                            text = "(You)",
                                                            style = MaterialTheme.typography.labelSmall.copy(
                                                                color = PulseCyan,
                                                                fontWeight = FontWeight.Bold,
                                                                fontSize = 10.sp
                                                            )
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = "${client.ip} • ${client.role.uppercase()} • ${if (client.isActive) "Active" else "Idle"}",
                                                    style = MaterialTheme.typography.bodySmall.copy(
                                                        color = TextMutedDark,
                                                        fontSize = 10.sp
                                                    )
                                                )
                                            }

                                            // Show Revoke button if current device is Admin and target is another device
                                            if (state.deviceRole.equals("admin", ignoreCase = true) && !isCurrentDevice) {
                                                OutlinedButton(
                                                    onClick = { onRevokeClient(client.deviceId) },
                                                    shape = RoundedCornerShape(6.dp),
                                                    colors = ButtonDefaults.outlinedButtonColors(
                                                        contentColor = PulseRose
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                                    modifier = Modifier.size(height = 28.dp, width = 72.dp)
                                                ) {
                                                    Text("Revoke", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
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

                // Section 5: Diagnostics, Debug Mode & Message Logs
                SectionHeaderLabel(
                    title = "DIAGNOSTICS & LOGGING",
                    icon = Icons.Default.BugReport
                )

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("diagnostics_settings_card"),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = PulseCardBgElevated),
                    border = CardDefaults.outlinedCardBorder()
                        .copy(brush = Brush.horizontalGradient(listOf(PulseBorder, PulseBorder)))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Debug Mode Toggle Row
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
                                    text = "Debug Mode",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimaryDark
                                    )
                                )
                                Text(
                                    text = "Capture detailed network requests, pairing events, and heartbeat telemetry",
                                    style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                                )
                            }
                            Switch(
                                checked = state.isDebugMode,
                                onCheckedChange = { onToggleDebugMode(it) },
                                colors = switchColors(),
                                modifier = Modifier.testTag("debug_mode_switch")
                            )
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // Logging Level Selection
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "LOGGING VERBOSITY LEVEL",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                )
                            )
                            Text(
                                text = "Filter messages displayed and stored in the application log buffer",
                                style = MaterialTheme.typography.bodySmall.copy(color = TextSecondaryDark)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                satti.ibraheem.model.LogLevel.entries.forEach { level ->
                                    val isSelected = state.logLevel == level
                                    val chipColor = when (level) {
                                        satti.ibraheem.model.LogLevel.VERBOSE -> Color.Gray
                                        satti.ibraheem.model.LogLevel.DEBUG -> PulseCyan
                                        satti.ibraheem.model.LogLevel.INFO -> PulseEmerald
                                        satti.ibraheem.model.LogLevel.WARN -> PulseAmber
                                        satti.ibraheem.model.LogLevel.ERROR -> PulseRose
                                    }

                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSelected) chipColor.copy(alpha = 0.25f) else PulseCardBg)
                                            .border(
                                                1.dp,
                                                if (isSelected) chipColor else PulseBorder,
                                                RoundedCornerShape(8.dp)
                                            )
                                            .clickable { onSetLogLevel(level) }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = level.label.take(4),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                color = if (isSelected) chipColor else TextSecondaryDark,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                fontSize = 10.sp
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)

                        // Open Logs Screen / Window Button
                        Button(
                            onClick = { showLoggingDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("view_logs_button"),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PulseCyan,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(
                                Icons.Default.History,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "View App & System Messages (${state.appLogs.size})",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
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
        }
    }

        // Overlayed SnackbarHost directly inside the Dialog window on top of settings surface
        SnackbarHost(
            hostState = dialogSnackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        )
    }
}

    if (showEditNameDialog) {
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = {
                Text(
                    text = "Edit Remote Device Name",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = TextPrimaryDark)
                )
            },
            text = {
                OutlinedTextField(
                    value = editedDeviceName,
                    onValueChange = { editedDeviceName = it },
                    label = { Text("Device Friendly Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_device_name_input"),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PulseCyan,
                        unfocusedBorderColor = PulseBorder,
                        focusedTextColor = TextPrimaryDark,
                        unfocusedTextColor = TextPrimaryDark
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editedDeviceName.isNotBlank()) {
                            onUpdateDeviceName(editedDeviceName.trim())
                        }
                        showEditNameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PulseCyan, contentColor = Color.White)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showEditNameDialog = false }) {
                    Text("Cancel", color = TextSecondaryDark)
                }
            }
        )
    }

    // QR Share Invitation Dialog (Guest vs Admin selection)
    if (showQrShareDialog && state.selectedProfile != null && !state.selectedProfile.isGuest && !state.deviceRole.equals("guest", ignoreCase = true)) {
        QrShareDialog(
            profile = state.selectedProfile,
            onDismiss = { showQrShareDialog = false }
        )
    }

    // QR Code Scanner Dialog
    if (showQrScanDialog) {
        QrScanDialog(
            onQrScanned = { payload ->
                showQrScanDialog = false
                onScanQr(payload)
            },
            onDismiss = { showQrScanDialog = false }
        )
    }

    // Diagnostics & App Logging Dialog
    if (showLoggingDialog) {
        LoggingDialog(
            logs = state.appLogs,
            currentLogLevel = state.logLevel,
            onSetLogLevel = onSetLogLevel,
            onClearLogs = onClearLogs,
            onDismiss = { showLoggingDialog = false }
        )
    }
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
