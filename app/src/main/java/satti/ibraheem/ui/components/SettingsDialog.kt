package satti.ibraheem.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import satti.ibraheem.R
import satti.ibraheem.ui.actions.SettingsActions
import satti.ibraheem.ui.components.settings.AboutSettingsSection
import satti.ibraheem.ui.components.settings.AppearanceSettingsSection
import satti.ibraheem.ui.components.settings.DiagnosticsSettingsSection
import satti.ibraheem.ui.components.settings.HapticsSettingsSection
import satti.ibraheem.ui.components.settings.MonitoringSettingsSection
import satti.ibraheem.ui.components.settings.MultiDevicePairingSection
import satti.ibraheem.ui.components.settings.QuickTilesSettingsSection
import satti.ibraheem.ui.components.settings.RemoteControlsSettingsSection
import satti.ibraheem.ui.components.settings.VlcSettingsSection
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.util.AppLogger
import satti.ibraheem.viewmodel.LazyAssUiState

private enum class SettingsCategory(@param:StringRes val labelRes: Int) {
    ALL(R.string.settings_cat_all),
    THEME(R.string.settings_cat_theme),
    CONTROLS(R.string.settings_cat_controls),
    PAIRING(R.string.settings_cat_pairing),
    SYSTEM(R.string.settings_cat_system)
}

@Composable
fun SettingsDialog(
    state: LazyAssUiState,
    isDarkTheme: Boolean,
    actions: SettingsActions,
    onDismiss: () -> Unit
) {
    var showEditNameDialog by rememberSaveable { mutableStateOf(false) }
    var editedDeviceName by rememberSaveable(state.deviceName) { mutableStateOf(state.deviceName) }
    var showQrShareDialog by rememberSaveable { mutableStateOf(false) }
    var showQrScanDialog by rememberSaveable { mutableStateOf(false) }
    var showLoggingDialog by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsCategory.ALL) }
    val scrollState = rememberScrollState()

    BackHandler(enabled = !showLoggingDialog) {
        onDismiss()
    }

    LaunchedEffect(selectedCategory) {
        scrollState.scrollTo(0)
    }

    LaunchedEffect(state.deviceRole, state.effectiveProfile?.isGuest) {
        if (!state.deviceRole.equals("admin", ignoreCase = true) || state.effectiveProfile?.isGuest == true) {
            showQrShareDialog = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
        val isWideScreen = maxWidth >= 680.dp
        val wideMaxHeight = maxHeight * 0.9f
        if (isWideScreen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            val containerModifier = if (isWideScreen) {
                Modifier
                    .padding(horizontal = 24.dp, vertical = 24.dp)
                    .widthIn(max = 720.dp)
                    .heightIn(max = wideMaxHeight)
                    .fillMaxWidth()
            } else {
                Modifier.fillMaxSize()
            }

            Surface(
                modifier = containerModifier.testTag("app_settings_dialog"),
                shape = if (isWideScreen) RoundedCornerShape(20.dp) else RoundedCornerShape(0.dp),
                color = MaterialTheme.colorScheme.background,
                tonalElevation = if (isWideScreen) 6.dp else 0.dp,
                border = if (isWideScreen) BorderStroke(1.dp, PulseBorder) else null
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Sticky Top Header
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    IconButton(onClick = onDismiss) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = stringResource(R.string.settings_close_cd),
                                            tint = TextSecondaryDark
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(PulseCyan.copy(alpha = 0.18f)),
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
                                            text = stringResource(R.string.settings_title),
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimaryDark
                                            )
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_subtitle),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                color = TextSecondaryDark
                                            )
                                        )
                                    }
                                }

                                Button(
                                    onClick = onDismiss,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = PulseCyan,
                                        contentColor = if (isDarkTheme) Color.Black else Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("settings_done_button")
                                ) {
                                    Text(stringResource(R.string.common_done), fontWeight = FontWeight.Bold)
                                }
                            }

                            // Category Quick-Filter Chips
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SettingsCategory.entries.forEach { category ->
                                    val selected = selectedCategory == category
                                    val showUpdateDot = category == SettingsCategory.SYSTEM && state.hasAvailableUpdateBadge
                                    FilterChip(
                                        selected = selected,
                                        onClick = { selectedCategory = category },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("settings_category_${category.name.lowercase()}"),
                                        label = {
                                            Text(
                                                text = stringResource(category.labelRes),
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        trailingIcon = if (showUpdateDot) {
                                            {
                                                Box(
                                                    modifier = Modifier
                                                        .size(7.dp)
                                                        .clip(CircleShape)
                                                        .background(PulseEmerald)
                                                        .testTag("settings_system_update_badge")
                                                )
                                            }
                                        } else null,
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = PulseCyan.copy(alpha = 0.2f),
                                            selectedLabelColor = PulseCyan,
                                            containerColor = PulseCardBgElevated,
                                            labelColor = TextSecondaryDark
                                        ),
                                        border = FilterChipDefaults.filterChipBorder(
                                            enabled = true,
                                            selected = selected,
                                            borderColor = PulseBorder,
                                            selectedBorderColor = PulseCyan.copy(alpha = 0.6f)
                                        )
                                    )
                                }
                            }

                            HorizontalDivider(color = PulseBorder, thickness = 0.8.dp)
                        }
                    }

                    // Scrollable Settings Body
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(scrollState)
                            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        if (selectedCategory == SettingsCategory.ALL || selectedCategory == SettingsCategory.THEME) {
                            AppearanceSettingsSection(
                                state = state,
                                isDarkTheme = isDarkTheme,
                                onSetThemeMode = actions.onSetThemeMode,
                                onSetAmoledDark = actions.onSetAmoledDark,
                                onSetDynamicColor = actions.onSetDynamicColor,
                                onSetPortraitLocked = actions.onSetPortraitLocked
                            )
                        }

                        if (selectedCategory == SettingsCategory.ALL || selectedCategory == SettingsCategory.CONTROLS) {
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

                            VlcSettingsSection(
                                state = state,
                                onSetVlcSeekSeconds = actions.onSetVlcSeekSeconds
                            )

                            RemoteControlsSettingsSection(
                                state = state,
                                onSetVolumeKeysControlRemote = actions.onSetVolumeKeysControlRemote
                            )
                        }

                        if (selectedCategory == SettingsCategory.ALL || selectedCategory == SettingsCategory.PAIRING) {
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
                        }

                        if (selectedCategory == SettingsCategory.ALL || selectedCategory == SettingsCategory.SYSTEM) {
                            MonitoringSettingsSection(
                                state = state,
                                onSetAutoHeartbeat = actions.onSetAutoHeartbeat,
                                onSetHeartbeatInterval = actions.onSetHeartbeatInterval,
                                onToggleSimulator = actions.onToggleSimulator
                            )

                            DiagnosticsSettingsSection(
                                state = state,
                                onToggleDebugMode = actions.onToggleDebugMode,
                                onSetLogLevel = actions.onSetLogLevel,
                                onViewLogs = { showLoggingDialog = true }
                            )

                            AboutSettingsSection(
                                state = state,
                                onCheckCompanionUpdate = actions.onCheckCompanionUpdate,
                                onCheckAppUpdate = actions.onCheckAppUpdate
                            )
                        }
                    }
                }
            }

        }
    }

    if (showEditNameDialog) {
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.settings_edit_device_name_title),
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
                    label = { Text(stringResource(R.string.settings_device_friendly_name_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_device_name_input"),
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PulseCyan,
                        contentColor = if (isDarkTheme) Color.Black else Color.White
                    )
                ) {
                    Text(stringResource(R.string.common_save), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showEditNameDialog = false }) {
                    Text(stringResource(R.string.common_cancel), color = TextSecondaryDark)
                }
            }
        )
    }

    val shareProfile = state.effectiveProfile
    if (showQrShareDialog &&
        shareProfile != null &&
        !shareProfile.isGuest &&
        state.deviceRole.equals("admin", ignoreCase = true)
    ) {
        QrShareDialog(
            profile = shareProfile,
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
        val appLogs by AppLogger.logs.collectAsStateWithLifecycle()
        LoggingDialog(
            logs = appLogs,
            currentLogLevel = state.logLevel,
            onClearLogs = actions.onClearLogs,
            onDismiss = { showLoggingDialog = false }
        )
    }
    }
}
