package satti.ibraheem.ui.components

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import satti.ibraheem.ui.components.settings.SettingsModalHosts
import satti.ibraheem.ui.components.settings.VlcSettingsSection
import satti.ibraheem.ui.theme.PulseBorder
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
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
    onDismiss: () -> Unit,
    onOpenQrScan: (() -> Unit)? = null
) {
    var showEditNameDialog by rememberSaveable { mutableStateOf(false) }
    var editedDeviceName by rememberSaveable(state.deviceName) { mutableStateOf(state.deviceName) }
    var showQrShareDialog by rememberSaveable { mutableStateOf(false) }
    var showQrScanDialog by rememberSaveable { mutableStateOf(false) }
    var showLoggingDialog by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf(SettingsCategory.ALL) }

    BackHandler(enabled = !showLoggingDialog) {
        onDismiss()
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
                        .wideDialogWidth()
                        .heightIn(max = wideMaxHeight)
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
                        SettingsDialogHeader(
                            selectedCategory = selectedCategory,
                            hasUpdateBadge = state.hasAvailableUpdateBadge,
                            onSelectCategory = { selectedCategory = it },
                            onDismiss = onDismiss
                        )

                        AnimatedContent(
                            targetState = selectedCategory,
                            transitionSpec = {
                                val forward = targetState.ordinal >= initialState.ordinal
                                val slideEnter = slideInVertically(
                                    tween(220, easing = FastOutSlowInEasing)
                                ) { if (forward) it / 16 else -it / 16 }
                                val slideExit = slideOutVertically(
                                    tween(150, easing = FastOutLinearInEasing)
                                ) { if (forward) -it / 20 else it / 20 }
                                (fadeIn(tween(210)) + slideEnter) togetherWith
                                    (fadeOut(tween(140)) + slideExit) using
                                    SizeTransform(clip = false)
                            },
                            label = "settings_category_transition",
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) { category ->
                            val categoryScrollState = rememberScrollState()
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(categoryScrollState)
                                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                if (category == SettingsCategory.ALL || category == SettingsCategory.THEME) {
                                    AppearanceSettingsSection(
                                        themeMode = state.themeMode,
                                        isAmoledDark = state.isAmoledDark,
                                        isDynamicColor = state.isDynamicColor,
                                        isPortraitLocked = state.isPortraitLocked,
                                        isDarkTheme = isDarkTheme,
                                        onSetThemeMode = actions.onSetThemeMode,
                                        onSetAmoledDark = actions.onSetAmoledDark,
                                        onSetDynamicColor = actions.onSetDynamicColor,
                                        onSetPortraitLocked = actions.onSetPortraitLocked
                                    )
                                }

                                if (category == SettingsCategory.ALL || category == SettingsCategory.CONTROLS) {
                                    QuickTilesSettingsSection(
                                        requireUnlock = state.quickTilesRequireUnlock,
                                        shutdownDelaySeconds = state.quickTilesShutdownDelaySeconds,
                                        restartDelaySeconds = state.quickTilesRestartDelaySeconds,
                                        onSetQuickTilesRequireUnlock = actions.onSetQuickTilesRequireUnlock,
                                        onSetQuickTilesShutdownDelay = actions.onSetQuickTilesShutdownDelay,
                                        onSetQuickTilesRestartDelay = actions.onSetQuickTilesRestartDelay
                                    )

                                    HapticsSettingsSection(
                                        hapticEnabled = state.hapticEnabled,
                                        hapticIntensity = state.hapticIntensity,
                                        hapticOnButtons = state.hapticOnButtons,
                                        hapticOnSliders = state.hapticOnSliders,
                                        hapticOnPowerActions = state.hapticOnPowerActions,
                                        onSetHapticEnabled = actions.onSetHapticEnabled,
                                        onSetHapticIntensity = actions.onSetHapticIntensity,
                                        onSetHapticOnButtons = actions.onSetHapticOnButtons,
                                        onSetHapticOnSliders = actions.onSetHapticOnSliders,
                                        onSetHapticOnPowerActions = actions.onSetHapticOnPowerActions,
                                        onTestHaptic = actions.onTestHaptic
                                    )

                                    VlcSettingsSection(
                                        vlcSeekSeconds = state.vlcSeekSeconds,
                                        onSetVlcSeekSeconds = actions.onSetVlcSeekSeconds
                                    )

                                    RemoteControlsSettingsSection(
                                        volumeKeysControlRemote = state.volumeKeysControlRemote,
                                        onSetVolumeKeysControlRemote = actions.onSetVolumeKeysControlRemote
                                    )
                                }

                                if (category == SettingsCategory.ALL || category == SettingsCategory.PAIRING) {
                                    MultiDevicePairingSection(
                                        deviceName = state.deviceName,
                                        deviceId = state.deviceId,
                                        deviceRole = state.deviceRole,
                                        isGuestProfile = state.effectiveProfile?.isGuest == true,
                                        isSseConnected = state.isSseConnected,
                                        stateVersion = state.stateVersion,
                                        isSimulatedMode = state.isSimulatedMode,
                                        connectedClients = state.connectedClients,
                                        onEditDeviceName = {
                                            editedDeviceName = state.deviceName
                                            showEditNameDialog = true
                                        },
                                        onPairWithPin = actions.onPairWithPin,
                                        onShowQrShare = { showQrShareDialog = true },
                                        onShowQrScan = {
                                            if (onOpenQrScan != null) {
                                                onOpenQrScan()
                                            } else {
                                                showQrScanDialog = true
                                            }
                                        },
                                        onRefreshClients = actions.onRefreshClients,
                                        onRevokeClient = actions.onRevokeClient
                                    )
                                }

                                if (category == SettingsCategory.ALL || category == SettingsCategory.SYSTEM) {
                                    MonitoringSettingsSection(
                                        autoHeartbeatEnabled = state.autoHeartbeatEnabled,
                                        heartbeatIntervalSeconds = state.heartbeatIntervalSeconds,
                                        isSimulatedMode = state.isSimulatedMode,
                                        onSetAutoHeartbeat = actions.onSetAutoHeartbeat,
                                        onSetHeartbeatInterval = actions.onSetHeartbeatInterval,
                                        onToggleSimulator = actions.onToggleSimulator
                                    )

                                    DiagnosticsSettingsSection(
                                        isDebugMode = state.isDebugMode,
                                        logLevel = state.logLevel,
                                        onToggleDebugMode = actions.onToggleDebugMode,
                                        onSetLogLevel = actions.onSetLogLevel,
                                        onViewLogs = { showLoggingDialog = true }
                                    )

                                    AboutSettingsSection(
                                        effectiveProfile = state.effectiveProfile,
                                        isSimulatedMode = state.isSimulatedMode,
                                        isCompanionOnline = state.isCompanionOnline,
                                        isVlcOnline = state.isVlcOnline,
                                        companionServerVersion = state.companionServerVersion,
                                        companionApiVersion = state.companionApiVersion,
                                        companionUpdateAvailable = state.companionUpdateAvailable,
                                        isCheckingCompanionUpdate = state.isCheckingCompanionUpdate,
                                        lastCompanionUpdateCheckStatus = state.lastCompanionUpdateCheckStatus,
                                        appUpdateAvailable = state.appUpdateAvailable,
                                        isCheckingAppUpdate = state.isCheckingAppUpdate,
                                        lastAppUpdateCheckStatus = state.lastAppUpdateCheckStatus,
                                        lastAppUpdateCheckMs = state.lastAppUpdateCheckMs,
                                        deviceRole = state.deviceRole,
                                        onCheckCompanionUpdate = actions.onCheckCompanionUpdate,
                                        onCheckAppUpdate = actions.onCheckAppUpdate
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        SettingsModalHosts(
            effectiveProfile = state.effectiveProfile,
            deviceRole = state.deviceRole,
            logLevel = state.logLevel,
            actions = actions,
            showEditNameDialog = showEditNameDialog,
            editedDeviceName = editedDeviceName,
            onEditedDeviceNameChange = { editedDeviceName = it },
            onDismissEditNameDialog = { showEditNameDialog = false },
            showQrShareDialog = showQrShareDialog,
            onDismissQrShareDialog = { showQrShareDialog = false },
            showQrScanDialog = showQrScanDialog,
            onDismissQrScanDialog = { showQrScanDialog = false },
            showLoggingDialog = showLoggingDialog,
            onDismissLoggingDialog = { showLoggingDialog = false }
        )
    }
}

@Composable
private fun SettingsDialogHeader(
    selectedCategory: SettingsCategory,
    hasUpdateBadge: Boolean,
    onSelectCategory: (SettingsCategory) -> Unit,
    onDismiss: () -> Unit
) {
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

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.settings_close_cd),
                        tint = TextSecondaryDark
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsCategory.entries.forEach { category ->
                    val selected = selectedCategory == category
                    val showUpdateDot = category == SettingsCategory.SYSTEM && hasUpdateBadge
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectCategory(category) },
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
}
