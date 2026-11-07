package satti.ibraheem

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.OndemandVideo
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.SettingsDialog
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.screens.GuideScreen
import satti.ibraheem.ui.screens.ProfilesScreen
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.ui.theme.PulseAmber
import satti.ibraheem.ui.theme.PulseCardBg
import satti.ibraheem.ui.theme.PulseCardBgElevated
import satti.ibraheem.ui.theme.PulseCyan
import satti.ibraheem.ui.theme.PulseEmerald
import satti.ibraheem.ui.theme.PulseRose
import satti.ibraheem.ui.theme.TextMutedDark
import satti.ibraheem.ui.theme.TextPrimaryDark
import satti.ibraheem.ui.theme.TextSecondaryDark
import satti.ibraheem.viewmodel.LazyAssViewModel
import satti.ibraheem.viewmodel.OverallConnectionStatus

enum class LazyAssNavTab(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DASHBOARD("Dashboard", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    VLC("VLC Media", Icons.Filled.OndemandVideo, Icons.Outlined.OndemandVideo),
    PROFILES("Computers", Icons.Filled.Devices, Icons.Outlined.Devices),
    GUIDE(
        "Setup Guide",
        Icons.AutoMirrored.Filled.HelpOutline,
        Icons.AutoMirrored.Outlined.HelpOutline
    )
}

class MainActivity : ComponentActivity() {

    private val viewModel: LazyAssViewModel by viewModels()
    private val pendingNavigateToVlc = mutableStateOf(false)

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("navigate_to_vlc", false)) {
            pendingNavigateToVlc.value = true
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (intent?.getBooleanExtra("navigate_to_vlc", false) == true) {
            pendingNavigateToVlc.value = true
        }

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val systemInDark = isSystemInDarkTheme()
            val isDarkTheme = when (state.themeMode) {
                AppThemeMode.SYSTEM -> systemInDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            LazyAssTheme(darkTheme = isDarkTheme, amoledDark = state.isAmoledDark) {
                var currentTab by remember { mutableStateOf(LazyAssNavTab.DASHBOARD) }
                val snackbarHostState = remember { SnackbarHostState() }

                var showConnectionDialog by remember { mutableStateOf(false) }
                var showSettingsDialog by remember { mutableStateOf(false) }

                // Request POST_NOTIFICATIONS runtime permission on Android 13+ (API 33+)
                val context = androidx.compose.ui.platform.LocalContext.current
                val notificationPermissionLauncher =
                    androidx.activity.compose.rememberLauncherForActivityResult(
                        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
                    ) { /* Result handled */ }

                LaunchedEffect(Unit) {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        if (androidx.core.content.ContextCompat.checkSelfPermission(
                                context,
                                android.Manifest.permission.POST_NOTIFICATIONS
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                // Automatically switch to VLC tab when opened via VLC media notification
                LaunchedEffect(pendingNavigateToVlc.value) {
                    if (pendingNavigateToVlc.value) {
                        currentTab = LazyAssNavTab.VLC
                        pendingNavigateToVlc.value = false
                    }
                }

                // Handle back press if user is on sub-screens
                BackHandler(enabled = currentTab != LazyAssNavTab.DASHBOARD) {
                    currentTab = LazyAssNavTab.DASHBOARD
                }

                // Dynamically lock/unlock portrait orientation
                LaunchedEffect(state.isPortraitLocked) {
                    requestedOrientation = if (state.isPortraitLocked) {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }

                // Show snackbars when notifications arrive
                LaunchedEffect(state.lastNotification) {
                    state.lastNotification?.let { notif ->
                        snackbarHostState.showSnackbar(notif.message)
                        viewModel.clearNotification()
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = {
                        LazyAssTopBar(
                            state = state,
                            onSelectProfile = { viewModel.selectProfile(it) },
                            onToggleSimulator = { viewModel.toggleSimulatedMode() },
                            onOpenConnectionStatus = {
                                viewModel.triggerClickHaptic()
                                showConnectionDialog = true
                            },
                            onOpenSettings = {
                                viewModel.triggerClickHaptic()
                                showSettingsDialog = true
                            },
                            onOpenProfiles = {
                                viewModel.triggerClickHaptic()
                                currentTab = LazyAssNavTab.PROFILES
                            }
                        )
                    },
                    bottomBar = {
                        LazyAssBottomNav(
                            currentTab = currentTab,
                            isDarkTheme = isDarkTheme,
                            onSelectTab = {
                                viewModel.triggerClickHaptic()
                                currentTab = it
                            }
                        )
                    },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = MaterialTheme.colorScheme.background
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        when (currentTab) {
                            LazyAssNavTab.DASHBOARD -> DashboardScreen(
                                state = state,
                                onExecutePowerAction = { action, delayMins ->
                                    viewModel.executePowerAction(
                                        action,
                                        delayMins
                                    )
                                },
                                onCancelShutdown = { viewModel.cancelScheduledShutdown() },
                                onSetVolume = { viewModel.setSystemVolume(it) },
                                onStepVolume = { viewModel.stepSystemVolume(it) },
                                onToggleMute = { viewModel.toggleSystemMute() },
                                onSetBrightness = { viewModel.setDisplayBrightness(it) },
                                onStepBrightness = { viewModel.stepDisplayBrightness(it) },
                                onSelectBrightnessMonitor = { viewModel.selectBrightnessMonitor(it) },
                                onVlcTogglePlayPause = { viewModel.vlcTogglePlayPause() },
                                onVlcStop = { viewModel.vlcStop() },
                                onVlcNext = { viewModel.vlcNext() },
                                onVlcPrevious = { viewModel.vlcPrevious() },
                                onVlcSeekDelta = { viewModel.vlcSeekDelta(it) },
                                onSystemMediaAction = { viewModel.executeSystemMediaAction(it) },
                                onSendWakeOnLan = { viewModel.sendWakeOnLan() },
                                onRefreshConnection = { viewModel.refreshConnectionStatus(isManual = true) },
                                onOpenConnectionDetails = { showConnectionDialog = true },
                                onNavigateToVlc = { currentTab = LazyAssNavTab.VLC },
                                onNavigateToProfiles = { currentTab = LazyAssNavTab.PROFILES },
                                onReorderControls = { from, to ->
                                    viewModel.reorderControls(
                                        from,
                                        to
                                    )
                                },
                                onMoveControl = { element, direction ->
                                    viewModel.moveControl(
                                        element,
                                        direction
                                    )
                                },
                                onResetControlOrder = { viewModel.resetControlOrder() }
                            )

                            LazyAssNavTab.VLC -> VlcScreen(
                                state = state,
                                onTogglePlayPause = { viewModel.vlcTogglePlayPause() },
                                onStop = { viewModel.vlcStop() },
                                onNext = { viewModel.vlcNext() },
                                onPrevious = { viewModel.vlcPrevious() },
                                onSeekDelta = { viewModel.vlcSeekDelta(it) },
                                onSeekPosition = { viewModel.vlcSeekPosition(it) },
                                onSetVlcVolume = { viewModel.vlcSetVolume(it) },
                                onToggleFullscreen = { viewModel.vlcToggleFullscreen() },
                                onSetPlaybackRate = { viewModel.vlcSetPlaybackRate(it) },
                                onOpenConnectionDetails = { showConnectionDialog = true },
                                onSetSeekSeconds = { viewModel.setVlcSeekSeconds(it) },
                                onFetchPlaylist = { viewModel.fetchVlcPlaylist() },
                                onPlayPlaylistItem = { viewModel.playVlcPlaylistItem(it) },
                                onSetAudioTrack = { viewModel.setVlcAudioTrack(it) },
                                onSetSubtitleTrack = { viewModel.setVlcSubtitleTrack(it) },
                                onVlcScreenActive = { viewModel.setVlcScreenActive(it) },
                                onRefreshConnection = { viewModel.refreshConnectionStatus(isManual = true) }
                            )

                            LazyAssNavTab.PROFILES -> ProfilesScreen(
                                state = state,
                                onSelectProfile = { viewModel.selectProfile(it) },
                                onSaveProfile = { viewModel.saveProfile(it) },
                                onDeleteProfile = { viewModel.deleteProfile(it) },
                                onSetDefaultProfile = { viewModel.setDefaultProfile(it) },
                                onImportProfiles = { imported, replace -> viewModel.importProfiles(imported, replace) },
                                onScanQr = { viewModel.connectFromQrPayload(it) }
                            )

                            LazyAssNavTab.GUIDE -> GuideScreen()
                        }
                    }
                }

                // Connection Status Dialog
                if (showConnectionDialog) {
                    ConnectionStatusDialog(
                        state = state,
                        onRefresh = { viewModel.refreshConnectionStatus(isManual = true) },
                        onOpenGuide = {
                            currentTab = LazyAssNavTab.GUIDE
                            showConnectionDialog = false
                        },
                        onDismiss = { showConnectionDialog = false }
                    )
                }

                // Settings & Haptics Dialog
                if (showSettingsDialog) {
                    SettingsDialog(
                        state = state,
                        isSystemInDark = systemInDark,
                        isDarkTheme = isDarkTheme,
                        onSetThemeMode = { viewModel.setThemeMode(it) },
                        onSetAmoledDark = { viewModel.setAmoledDark(it) },
                        onSetPortraitLocked = { viewModel.setPortraitLocked(it) },
                        onSetHapticEnabled = { viewModel.setHapticEnabled(it) },
                        onSetHapticIntensity = { viewModel.setHapticIntensity(it) },
                        onSetHapticOnButtons = { viewModel.setHapticOnButtons(it) },
                        onSetHapticOnSliders = { viewModel.setHapticOnSliders(it) },
                        onSetHapticOnPowerActions = { viewModel.setHapticOnPowerActions(it) },
                        onTestHaptic = { viewModel.testHapticFeedback(it) },
                        onSetAutoHeartbeat = { viewModel.setAutoHeartbeatEnabled(it) },
                        onSetHeartbeatInterval = { viewModel.setHeartbeatInterval(it) },
                        onSetVlcSeekSeconds = { viewModel.setVlcSeekSeconds(it) },
                        onSetQuickTilesRequireUnlock = { viewModel.setQuickTilesRequireUnlock(it) },
                        onSetQuickTilesShutdownDelay = {
                            viewModel.setQuickTilesShutdownDelaySeconds(
                                it
                            )
                        },
                        onSetQuickTilesRestartDelay = {
                            viewModel.setQuickTilesRestartDelaySeconds(
                                it
                            )
                        },
                        onToggleSimulator = { viewModel.toggleSimulatedMode() },
                        onPairWithPin = { viewModel.pairDevice(it) },
                        onRevokeClient = { viewModel.revokeClient(it) },
                        onUpdateDeviceName = { viewModel.updateDeviceName(it) },
                        onRefreshClients = { viewModel.refreshConnectedClients() },
                        onScanQr = { viewModel.connectFromQrPayload(it) },
                        onToggleDebugMode = { viewModel.setDebugMode(it) },
                        onSetLogLevel = { viewModel.setLogLevel(it) },
                        onClearLogs = { viewModel.clearLogs() },
                        onDismiss = { showSettingsDialog = false }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LazyAssTopBar(
    state: satti.ibraheem.viewmodel.LazyAssUiState,
    onSelectProfile: (satti.ibraheem.model.PcProfile) -> Unit,
    onToggleSimulator: () -> Unit,
    onOpenConnectionStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfiles: () -> Unit
) {
    var expandedDropdown by remember { mutableStateOf(false) }

    TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Glowing Pulse Ring Logo
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PulseCyan.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = "Lazy Assistant Logo",
                        tint = PulseCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column {
                    Text(
                        text = "Lazy Assistant",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = TextPrimaryDark,
                            letterSpacing = 0.5.sp
                        )
                    )
                    // Quick target PC selector chip
                    Box(modifier = Modifier.clickable { expandedDropdown = true }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.selectedProfile?.name ?: "Select PC",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold
                                )
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Choose PC",
                                tint = PulseCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        DropdownMenu(
                            expanded = expandedDropdown,
                            onDismissRequest = { expandedDropdown = false },
                            modifier = Modifier.background(PulseCardBgElevated)
                        ) {
                            state.profiles.forEach { profile ->
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(
                                                profile.name,
                                                color = TextPrimaryDark,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                profile.host,
                                                color = TextSecondaryDark,
                                                fontSize = 11.sp
                                            )
                                        }
                                    },
                                    onClick = {
                                        onSelectProfile(profile)
                                        expandedDropdown = false
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "+ Manage Computers",
                                        color = PulseCyan,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                onClick = {
                                    expandedDropdown = false
                                    onOpenProfiles()
                                }
                            )
                        }
                    }
                }
            }
        },
        actions = {
            // Live Connection Status Pill (Tappable to see details)
            val (statusColor, statusText) = when (state.overallStatus) {
                OverallConnectionStatus.SIMULATED -> Pair(PulseCyan, "Demo")
                OverallConnectionStatus.ONLINE -> Pair(
                    PulseEmerald,
                    "${state.primaryLatencyMs ?: 8}ms"
                )

                OverallConnectionStatus.PARTIAL -> Pair(PulseAmber, "Partial")
                OverallConnectionStatus.OFFLINE -> Pair(PulseRose, "Offline")
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(statusColor.copy(alpha = 0.15f))
                    .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                    .clickable(onClick = onOpenConnectionStatus)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("top_bar_connection_pill"),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = statusColor,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Settings Button
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("top_bar_settings_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                    tint = TextSecondaryDark,
                    modifier = Modifier.size(22.dp)
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = PulseCardBg,
            titleContentColor = TextPrimaryDark
        )
    )
}

@Composable
private fun LazyAssBottomNav(
    currentTab: LazyAssNavTab,
    isDarkTheme: Boolean,
    onSelectTab: (LazyAssNavTab) -> Unit
) {
    NavigationBar(
        containerColor = PulseCardBg,
        contentColor = TextPrimaryDark,
        tonalElevation = 8.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .testTag("lazyass_bottom_navigation")
    ) {
        LazyAssNavTab.values().forEach { tab ->
            val isSelected = currentTab == tab

            NavigationBarItem(
                selected = isSelected,
                onClick = { onSelectTab(tab) },
                icon = {
                    Icon(
                        imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = tab.title,
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = {
                    Text(
                        text = tab.title,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = 11.sp
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = if (isDarkTheme) Color.Black else Color.White,
                    selectedTextColor = PulseCyan,
                    indicatorColor = PulseCyan,
                    unselectedIconColor = TextSecondaryDark,
                    unselectedTextColor = TextMutedDark
                ),
                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
            )
        }
    }
}
