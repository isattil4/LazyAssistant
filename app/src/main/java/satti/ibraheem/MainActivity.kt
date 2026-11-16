package satti.ibraheem

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.actions.ProfileActions
import satti.ibraheem.ui.actions.SettingsActions
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.SettingsDialog
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.screens.GuideScreen
import satti.ibraheem.ui.screens.ProfilesScreen
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.theme.LazyAssTheme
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
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.LazyAssViewModel
import satti.ibraheem.viewmodel.OverallConnectionStatus

enum class LazyAssNavTab(
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DASHBOARD("Control", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    VLC("VLC", Icons.Filled.OndemandVideo, Icons.Outlined.OndemandVideo),
    PROFILES("Devices", Icons.Filled.Devices, Icons.Outlined.Devices),
    GUIDE(
        "Guide",
        Icons.AutoMirrored.Filled.HelpOutline,
        Icons.AutoMirrored.Outlined.HelpOutline
    )
}

class MainActivity : ComponentActivity() {

    private val viewModel: LazyAssViewModel by viewModels()
    private val pendingNavigateToVlc = mutableStateOf(false)

    companion object {
        private const val KEY_CURRENT_TAB_NAME = "lazyass_current_tab_name"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("navigate_to_vlc", false)) {
            pendingNavigateToVlc.value = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CURRENT_TAB_NAME, viewModel.uiState.value.currentTabName)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NetworkClientProvider.init(applicationContext)

        savedInstanceState?.getString(KEY_CURRENT_TAB_NAME)?.let { savedTab ->
            viewModel.setCurrentTabName(savedTab)
        }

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

            // Keep system status bar & navigation bar icon colors synced with forced Light/Dark theme
            LaunchedEffect(isDarkTheme) {
                val barStyle = if (isDarkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    )
                }
                this@MainActivity.enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle
                )
            }

            // Pause heartbeat and SSE streams while app is backgrounded
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, viewModel) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> viewModel.setForegroundState(true)
                        Lifecycle.Event.ON_STOP -> viewModel.setForegroundState(false)
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            LazyAssTheme(
                darkTheme = isDarkTheme,
                amoledDark = state.isAmoledDark,
                dynamicColor = state.isDynamicColor
            ) {
                val currentTab = LazyAssNavTab.entries.find { it.name == state.currentTabName }
                    ?: LazyAssNavTab.DASHBOARD
                val snackbarHostState = remember { SnackbarHostState() }

                var showConnectionDialog by rememberSaveable { mutableStateOf(false) }
                var showSettingsDialog by rememberSaveable { mutableStateOf(false) }
                var showDashboardQrScan by rememberSaveable { mutableStateOf(false) }

                // Memoized UI action groups to avoid cascading lambda allocations across tabs
                val dashboardActions = remember(viewModel) {
                    DashboardActions(
                        onExecutePowerAction = { action, delayMins ->
                            viewModel.executePowerAction(action, delayMins)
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
                        onNavigateToVlc = { viewModel.setCurrentTabName(LazyAssNavTab.VLC.name) },
                        onNavigateToProfiles = { viewModel.setCurrentTabName(LazyAssNavTab.PROFILES.name) },
                        onOpenQrScan = { showDashboardQrScan = true },
                        onReorderControls = { from, to -> viewModel.reorderControls(from, to) },
                        onMoveControl = { element, direction -> viewModel.moveControl(element, direction) },
                        onResetControlOrder = { viewModel.resetControlOrder() }
                    )
                }

                val vlcActions = remember(viewModel) {
                    VlcActions(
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
                        onFetchPlaylist = { viewModel.fetchVlcPlaylist() },
                        onPlayPlaylistItem = { viewModel.playVlcPlaylistItem(it) },
                        onSetAudioTrack = { viewModel.setVlcAudioTrack(it) },
                        onSetSubtitleTrack = { viewModel.setVlcSubtitleTrack(it) },
                        onSetSubtitleScale = { viewModel.setVlcSubtitleScale(it) },
                        onStepSubtitleScale = { viewModel.stepVlcSubtitleScale(it) },
                        onResetSubtitleScale = { viewModel.resetVlcSubtitleScale() },
                        onRefreshConnection = { viewModel.refreshConnectionStatus(isManual = true) },
                        onSetSeekSeconds = { viewModel.setVlcSeekSeconds(it) }
                    )
                }

                val profileActions = remember(viewModel) {
                    ProfileActions(
                        onSelectProfile = { viewModel.selectProfile(it) },
                        onSaveProfile = { viewModel.saveProfile(it) },
                        onDeleteProfile = { viewModel.deleteProfile(it) },
                        onSetDefaultProfile = { viewModel.setDefaultProfile(it) },
                        onImportProfiles = { imported, replace ->
                            viewModel.importProfiles(imported, replace)
                        },
                        onScanQr = { viewModel.connectFromQrPayload(it) }
                    )
                }

                val settingsActions = remember(viewModel) {
                    SettingsActions(
                        onSetThemeMode = { viewModel.setThemeMode(it) },
                        onSetAmoledDark = { viewModel.setAmoledDark(it) },
                        onSetDynamicColor = { viewModel.setDynamicColor(it) },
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
                            viewModel.setQuickTilesShutdownDelaySeconds(it)
                        },
                        onSetQuickTilesRestartDelay = {
                            viewModel.setQuickTilesRestartDelaySeconds(it)
                        },
                        onToggleSimulator = { viewModel.toggleSimulatedMode() },
                        onPairWithPin = { viewModel.pairDevice(it) },
                        onRevokeClient = { viewModel.revokeClient(it) },
                        onUpdateDeviceName = { viewModel.updateDeviceName(it) },
                        onRefreshClients = { viewModel.refreshConnectedClients() },
                        onScanQr = { viewModel.connectFromQrPayload(it) },
                        onToggleDebugMode = { viewModel.setDebugMode(it) },
                        onSetLogLevel = { viewModel.setLogLevel(it) },
                        onClearLogs = { viewModel.clearLogs() }
                    )
                }

                // Request POST_NOTIFICATIONS runtime permission on Android 13+ (API 33+)
                val context = LocalContext.current
                val notificationPermissionLauncher =
                    rememberLauncherForActivityResult(
                        contract = ActivityResultContracts.RequestPermission()
                    ) { /* Result handled */ }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        if (ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                // Automatically switch to VLC tab when opened via VLC media notification
                LaunchedEffect(pendingNavigateToVlc.value) {
                    if (pendingNavigateToVlc.value) {
                        viewModel.setCurrentTabName(LazyAssNavTab.VLC.name)
                        pendingNavigateToVlc.value = false
                    }
                }

                // Handle back press if user is on sub-screens
                BackHandler(enabled = currentTab != LazyAssNavTab.DASHBOARD) {
                    viewModel.setCurrentTabName(LazyAssNavTab.DASHBOARD.name)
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

                val showDevicesBadge = state.profiles.isEmpty() && !state.isSimulatedMode
                val tabStateHolder = rememberSaveableStateHolder()

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useNavRail = maxWidth >= 600.dp

                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useNavRail) {
                            LazyAssNavRail(
                                currentTab = currentTab,
                                showDevicesBadge = showDevicesBadge,
                                onSelectTab = {
                                    viewModel.triggerClickHaptic()
                                    viewModel.setCurrentTabName(it.name)
                                }
                            )
                        }

                        Scaffold(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            topBar = {
                                LazyAssTopBar(
                                    state = state,
                                    onSelectProfile = { viewModel.selectProfile(it) },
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
                                        viewModel.setCurrentTabName(LazyAssNavTab.PROFILES.name)
                                    }
                                )
                            },
                            bottomBar = {
                                if (!useNavRail) {
                                    LazyAssBottomNav(
                                        currentTab = currentTab,
                                        showDevicesBadge = showDevicesBadge,
                                        onSelectTab = {
                                            viewModel.triggerClickHaptic()
                                            viewModel.setCurrentTabName(it.name)
                                        }
                                    )
                                }
                            },
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            containerColor = MaterialTheme.colorScheme.background
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                val contentModifier = Modifier
                                    .widthIn(max = 840.dp)
                                    .fillMaxSize()

                                Crossfade(
                                    targetState = currentTab,
                                    animationSpec = tween(durationMillis = 180),
                                    label = "nav_tab_crossfade"
                                ) { tab ->
                                    tabStateHolder.SaveableStateProvider(key = tab.name) {
                                        when (tab) {
                                            LazyAssNavTab.DASHBOARD -> DashboardScreen(
                                                state = state,
                                                actions = dashboardActions,
                                                modifier = contentModifier
                                            )

                                            LazyAssNavTab.VLC -> VlcScreen(
                                                state = state,
                                                actions = vlcActions,
                                                modifier = contentModifier
                                            )

                                            LazyAssNavTab.PROFILES -> ProfilesScreen(
                                                state = state,
                                                actions = profileActions,
                                                modifier = contentModifier
                                            )

                                            LazyAssNavTab.GUIDE -> Box(modifier = contentModifier) {
                                                GuideScreen()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Connection Status Dialog
                if (showConnectionDialog) {
                    ConnectionStatusDialog(
                        state = state,
                        onRefresh = { viewModel.refreshConnectionStatus(isManual = true) },
                        onOpenGuide = {
                            viewModel.setCurrentTabName(LazyAssNavTab.GUIDE.name)
                            showConnectionDialog = false
                        },
                        onRetrustCert = { viewModel.retrustCurrentHostCert() },
                        onDismiss = { showConnectionDialog = false }
                    )
                }

                // Settings & Haptics Dialog
                if (showSettingsDialog) {
                    SettingsDialog(
                        state = state,
                        isDarkTheme = isDarkTheme,
                        actions = settingsActions,
                        onDismiss = { showSettingsDialog = false }
                    )
                }

                // Quick QR Scan Dialog launched from Dashboard onboarding
                if (showDashboardQrScan) {
                    QrScanDialog(
                        onQrScanned = { payload ->
                            showDashboardQrScan = false
                            viewModel.connectFromQrPayload(payload)
                        },
                        onDismiss = { showDashboardQrScan = false }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LazyAssTopBar(
    state: LazyAssUiState,
    onSelectProfile: (PcProfile) -> Unit,
    onOpenConnectionStatus: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfiles: () -> Unit
) {
    var expandedDropdown by rememberSaveable { mutableStateOf(false) }

    TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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

                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expandedDropdown = true }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Lazy Assistant",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            color = TextPrimaryDark,
                            letterSpacing = 0.5.sp
                        ),
                        maxLines = 1
                    )
                    Box {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.selectedProfile?.name ?: "Select PC",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    color = PulseCyan,
                                    fontWeight = FontWeight.Bold
                                ),
                                maxLines = 1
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
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onOpenConnectionStatus)
                    .testTag("top_bar_connection_pill"),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(statusColor.copy(alpha = 0.15f))
                        .border(1.dp, statusColor.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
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
            }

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
private fun NavTabIconWithBadge(
    tab: LazyAssNavTab,
    isSelected: Boolean,
    showDevicesBadge: Boolean
) {
    val badgeColor = when (tab) {
        LazyAssNavTab.PROFILES -> if (showDevicesBadge) PulseCyan else null
        else -> null
    }
    val iconComposable: @Composable () -> Unit = {
        Icon(
            imageVector = if (isSelected) tab.selectedIcon else tab.unselectedIcon,
            contentDescription = tab.title,
            modifier = Modifier.size(22.dp)
        )
    }

    if (badgeColor != null) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = badgeColor,
                    modifier = Modifier.size(7.dp)
                )
            }
        ) {
            iconComposable()
        }
    } else {
        iconComposable()
    }
}

@Composable
private fun LazyAssNavRail(
    currentTab: LazyAssNavTab,
    showDevicesBadge: Boolean,
    onSelectTab: (LazyAssNavTab) -> Unit
) {
    Row(modifier = Modifier.fillMaxHeight()) {
        NavigationRail(
            containerColor = PulseCardBg,
            contentColor = TextPrimaryDark,
            windowInsets = NavigationRailDefaults.windowInsets,
            modifier = Modifier
                .fillMaxHeight()
                .testTag("lazyass_navigation_rail")
        ) {
            Spacer(modifier = Modifier.weight(1f))
            LazyAssNavTab.entries.forEach { tab ->
                val isSelected = currentTab == tab
                NavigationRailItem(
                    selected = isSelected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        NavTabIconWithBadge(
                            tab = tab,
                            isSelected = isSelected,
                            showDevicesBadge = showDevicesBadge
                        )
                    },
                    label = {
                        Text(
                            text = tab.title,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = PulseCyan,
                        selectedTextColor = PulseCyan,
                        indicatorColor = PulseCyan.copy(alpha = 0.16f),
                        unselectedIconColor = TextSecondaryDark,
                        unselectedTextColor = TextMutedDark
                    ),
                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                )
            }
            Spacer(modifier = Modifier.weight(1f))
        }
        VerticalDivider(color = PulseBorder, thickness = 1.dp)
    }
}

@Composable
private fun LazyAssBottomNav(
    currentTab: LazyAssNavTab,
    showDevicesBadge: Boolean,
    onSelectTab: (LazyAssNavTab) -> Unit
) {
    Column {
        HorizontalDivider(color = PulseBorder, thickness = 1.dp)
        NavigationBar(
            containerColor = PulseCardBg,
            contentColor = TextPrimaryDark,
            tonalElevation = 0.dp,
            modifier = Modifier.testTag("lazyass_bottom_navigation")
        ) {
            LazyAssNavTab.entries.forEach { tab ->
                val isSelected = currentTab == tab

                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onSelectTab(tab) },
                    icon = {
                        NavTabIconWithBadge(
                            tab = tab,
                            isSelected = isSelected,
                            showDevicesBadge = showDevicesBadge
                        )
                    },
                    label = {
                        Text(
                            text = tab.title,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = PulseCyan,
                        selectedTextColor = PulseCyan,
                        indicatorColor = PulseCyan.copy(alpha = 0.16f),
                        unselectedIconColor = TextSecondaryDark,
                        unselectedTextColor = TextMutedDark
                    ),
                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                )
            }
        }
    }
}
