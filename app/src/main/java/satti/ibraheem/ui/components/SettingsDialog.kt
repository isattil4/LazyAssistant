package satti.ibraheem.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import satti.ibraheem.ui.actions.SettingsActions
import satti.ibraheem.ui.components.settings.AppearanceSettingsSection
import satti.ibraheem.ui.components.settings.DiagnosticsSettingsSection
import satti.ibraheem.ui.components.settings.HapticsSettingsSection
import satti.ibraheem.ui.components.settings.MonitoringSettingsSection
import satti.ibraheem.ui.components.settings.MultiDevicePairingSection
import satti.ibraheem.ui.components.settings.QuickTilesSettingsSection
import satti.ibraheem.ui.components.settings.VlcSettingsSection
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssUiState

@Composable
fun SettingsDialog(
    state: LazyAssUiState,
    isDarkTheme: Boolean,
    actions: SettingsActions,
    onDismiss: () -> Unit
) {
    var showEditNameDialog by remember { mutableStateOf(false) }
    var editedDeviceName by remember(state.deviceName) { mutableStateOf(state.deviceName) }
    var showQrShareDialog by remember { mutableStateOf(false) }
    var showQrScanDialog by remember { mutableStateOf(false) }
    var showLoggingDialog by remember { mutableStateOf(false) }
    val dialogSnackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.lastNotification) {
        state.lastNotification?.let { notif ->
            dialogSnackbarHostState.showSnackbar(notif.message)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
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
            Surface(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .testTag("app_settings_dialog"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
                border = BorderStroke(1.dp, PulseBorder)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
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
                        AppearanceSettingsSection(
                            state = state,
                            isDarkTheme = isDarkTheme,
                            onSetThemeMode = actions.onSetThemeMode,
                            onSetAmoledDark = actions.onSetAmoledDark,
                            onSetPortraitLocked = actions.onSetPortraitLocked
                        )

                        QuickTilesSettingsSection(
                            state = state,
                            onSetQuickTilesRequireUnlock = actions.onSetQuickTilesRequireUnlock,
                            onSetQuickTilesShutdownDelay = actions.onSetQuickTilesShutdownDelay,
                            onSetQuickTilesRestartDelay = actions.onSetQuickTilesRestartDelay
                        )

                        HapticsSettingsSection(
                            state = state,
                            onSetHapticEnabled = actions.onSetHapticEnabled,
                            onSetHapticIntensity = actions.onSetHapticIntensity,
                            onSetHapticOnButtons = actions.onSetHapticOnButtons,
                            onSetHapticOnSliders = actions.onSetHapticOnSliders,
                            onSetHapticOnPowerActions = actions.onSetHapticOnPowerActions,
                            onTestHaptic = actions.onTestHaptic
                        )

                        MonitoringSettingsSection(
                            state = state,
                            onSetAutoHeartbeat = actions.onSetAutoHeartbeat,
                            onSetHeartbeatInterval = actions.onSetHeartbeatInterval,
                            onToggleSimulator = actions.onToggleSimulator
                        )

                        MultiDevicePairingSection(
                            state = state,
                            onEditDeviceName = {
                                editedDeviceName = state.deviceName
                                showEditNameDialog = true
                            },
                            onPairWithPin = actions.onPairWithPin,
                            onShowQrShare = { showQrShareDialog = true },
                            onShowQrScan = { showQrScanDialog = true },
                            onRefreshClients = actions.onRefreshClients,
                            onRevokeClient = actions.onRevokeClient
                        )

                        VlcSettingsSection(
                            state = state,
                            onSetVlcSeekSeconds = actions.onSetVlcSeekSeconds
                        )

                        DiagnosticsSettingsSection(
                            state = state,
                            onToggleDebugMode = actions.onToggleDebugMode,
                            onSetLogLevel = actions.onSetLogLevel,
                            onViewLogs = { showLoggingDialog = true }
                        )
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
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = TextPrimaryDark
                    )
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
                            actions.onUpdateDeviceName(editedDeviceName.trim())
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

    if (showQrShareDialog && state.selectedProfile != null && !state.selectedProfile.isGuest && !state.deviceRole.equals("guest", ignoreCase = true)) {
        QrShareDialog(
            profile = state.selectedProfile,
            onDismiss = { showQrShareDialog = false }
        )
    }

    if (showQrScanDialog) {
        QrScanDialog(
            onQrScanned = { payload ->
                showQrScanDialog = false
                actions.onScanQr(payload)
            },
            onDismiss = { showQrScanDialog = false }
        )
    }

    if (showLoggingDialog) {
        LoggingDialog(
            logs = state.appLogs,
            currentLogLevel = state.logLevel,
            onSetLogLevel = actions.onSetLogLevel,
            onClearLogs = actions.onClearLogs,
            onDismiss = { showLoggingDialog = false }
        )
    }
}
