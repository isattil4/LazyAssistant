package satti.ibraheem

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.ui.actions.rememberLazyAssUiActionBundle
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.LazyAssBottomNav
import satti.ibraheem.ui.components.LazyAssNavRail
import satti.ibraheem.ui.components.LazyAssNavTab
import satti.ibraheem.ui.components.LazyAssTopBar
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.SettingsDialog
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.screens.GuideScreen
import satti.ibraheem.ui.screens.ProfilesScreen
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.AppToast
import satti.ibraheem.util.RemoteVolumeKeyAction
import satti.ibraheem.util.RemoteVolumeKeySession
import kotlin.math.abs
import satti.ibraheem.viewmodel.LazyAssViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: LazyAssViewModel by viewModels()
    private val pendingNavigateToVlc = mutableStateOf(false)
    private val pendingNavigateToDashboard = mutableStateOf(false)
    private var isModalOverlayOpen by mutableStateOf(false)
    private val volumeKeySession = RemoteVolumeKeySession()

    companion object {
        private const val KEY_CURRENT_TAB_NAME = "lazyass_current_tab_name"
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("navigate_to_vlc", false)) {
            pendingNavigateToVlc.value = true
        }
        if (intent.getBooleanExtra("navigate_to_dashboard", false)) {
            pendingNavigateToDashboard.value = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CURRENT_TAB_NAME, viewModel.uiState.value.currentTabName)
    }

    override fun onPause() {
        super.onPause()
        volumeKeySession.reset()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val state = viewModel.uiState.value
        val decision = volumeKeySession.evaluate(
            keyCode = event.keyCode,
            action = event.action,
            repeatCount = event.repeatCount,
            flags = event.flags,
            isEnabled = state.volumeKeysControlRemote,
            currentTabName = state.currentTabName,
            hasBlockingOverlay = isModalOverlayOpen,
            hasActiveTarget = state.effectiveProfile != null || state.isSimulatedMode,
            allowSystemVolume = !state.isGuestSystemControlsLocked
        )
        return when (decision.action) {
            RemoteVolumeKeyAction.STEP_SYSTEM_UP,
            RemoteVolumeKeyAction.STEP_SYSTEM_DOWN -> {
                viewModel.stepSystemVolume(decision.deltaPercent, triggerHaptic = decision.triggerHaptic)
                true
            }
            RemoteVolumeKeyAction.STEP_VLC_UP,
            RemoteVolumeKeyAction.STEP_VLC_DOWN -> {
                viewModel.vlcStepVolume(decision.deltaPercent, triggerHaptic = decision.triggerHaptic)
                true
            }
            RemoteVolumeKeyAction.CONSUME_ONLY -> {
                if (decision.triggerHaptic) {
                    viewModel.triggerVolumeKeyHoldEndHaptic()
                }
                true
            }
            RemoteVolumeKeyAction.PASS_THROUGH -> super.dispatchKeyEvent(event)
        }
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
        if (intent?.getBooleanExtra("navigate_to_dashboard", false) == true) {
            pendingNavigateToDashboard.value = true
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
                val tabs = LazyAssNavTab.entries
                val currentPageIndex = tabs.indexOf(currentTab).coerceAtLeast(0)
                val pagerState = rememberPagerState(
                    initialPage = currentPageIndex,
                    pageCount = { tabs.size }
                )

                // 1. Sync external tab changes -> Pager (jump directly across distant tabs, animate adjacent)
                LaunchedEffect(currentPageIndex) {
                    if (pagerState.currentPage != currentPageIndex) {
                        if (abs(pagerState.currentPage - currentPageIndex) > 1) {
                            pagerState.scrollToPage(currentPageIndex)
                        } else {
                            pagerState.animateScrollToPage(currentPageIndex)
                        }
                    }
                }

                // 2. Sync user swipes -> ViewModel state (use settledPage + live UI state to avoid mid-swipe loops)
                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.settledPage }
                        .distinctUntilChanged()
                        .collect { page ->
                            val settledTab = tabs[page]
                            if (viewModel.uiState.value.currentTabName != settledTab.name) {
                                //viewModel.triggerClickHaptic()
                                viewModel.setCurrentTabName(settledTab.name)
                            }
                        }
                }

                var isDashboardReorderActive by rememberSaveable { mutableStateOf(false) }
                var showConnectionDialog by rememberSaveable { mutableStateOf(false) }
                var showSettingsDialog by rememberSaveable { mutableStateOf(false) }
                var showDashboardQrScan by rememberSaveable { mutableStateOf(false) }

                val anyOverlayOpen = showConnectionDialog || showSettingsDialog || showDashboardQrScan
                LaunchedEffect(anyOverlayOpen) {
                    isModalOverlayOpen = anyOverlayOpen
                    if (anyOverlayOpen) {
                        volumeKeySession.reset()
                    }
                }

                val uiActions = rememberLazyAssUiActionBundle(
                    viewModel = viewModel,
                    onOpenConnectionDialog = { showConnectionDialog = true },
                    onOpenDashboardQrScan = { showDashboardQrScan = true }
                )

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

                // Automatically switch to VLC or Dashboard tab when opened via notification
                LaunchedEffect(pendingNavigateToVlc.value) {
                    if (pendingNavigateToVlc.value) {
                        viewModel.setCurrentTabName(LazyAssNavTab.VLC.name)
                        pendingNavigateToVlc.value = false
                    }
                }
                LaunchedEffect(pendingNavigateToDashboard.value) {
                    if (pendingNavigateToDashboard.value) {
                        viewModel.setCurrentTabName(LazyAssNavTab.DASHBOARD.name)
                        pendingNavigateToDashboard.value = false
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

                // Show toast notifications on top of any active activity, dialog, or overlay
                LaunchedEffect(state.lastNotification) {
                    state.lastNotification?.let { notif ->
                        AppToast.show(context, notif.message, isError = notif.isError)
                        viewModel.clearNotification()
                    }
                }

                val showDevicesBadge = state.profiles.isEmpty() && !state.isSimulatedMode
                val tabStateHolder = rememberSaveableStateHolder()

                Box(modifier = Modifier.fillMaxSize()) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useNavRail = maxWidth >= 600.dp

                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useNavRail) {
                            LazyAssNavRail(
                                currentTab = currentTab,
                                showDevicesBadge = showDevicesBadge,
                                onSelectTab = {
                                    //viewModel.triggerClickHaptic()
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
                                        //viewModel.triggerClickHaptic()
                                        showConnectionDialog = true
                                    },
                                    onOpenSettings = {
                                        //viewModel.triggerClickHaptic()
                                        showSettingsDialog = true
                                    },
                                    onOpenProfiles = {
                                        //viewModel.triggerClickHaptic()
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
                                            //viewModel.triggerClickHaptic()
                                            viewModel.setCurrentTabName(it.name)
                                        }
                                    )
                                }
                            },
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

                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier.fillMaxSize(),
                                    beyondViewportPageCount = 1,
                                    userScrollEnabled = !(isDashboardReorderActive && currentTab == LazyAssNavTab.DASHBOARD)
                                ) { page ->
                                    val tab = tabs[page]
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.TopCenter
                                    ) {
                                        tabStateHolder.SaveableStateProvider(key = tab.name) {
                                            when (tab) {
                                                LazyAssNavTab.DASHBOARD -> DashboardScreen(
                                                    state = state,
                                                    actions = uiActions.dashboard,
                                                    modifier = contentModifier,
                                                    onEditLayoutModeChange = { isDashboardReorderActive = it }
                                                )

                                                LazyAssNavTab.VLC -> VlcScreen(
                                                    state = state,
                                                    actions = uiActions.vlc,
                                                    modifier = contentModifier
                                                )

                                                LazyAssNavTab.PROFILES -> ProfilesScreen(
                                                    state = state,
                                                    actions = uiActions.profiles,
                                                    modifier = contentModifier
                                                )

                                                LazyAssNavTab.GUIDE -> GuideScreen(
                                                    modifier = contentModifier,
                                                    onOpenQrScan = {
                                                        viewModel.triggerClickHaptic()
                                                        showDashboardQrScan = true
                                                    },
                                                    onOpenDevices = {
                                                        //viewModel.triggerClickHaptic()
                                                        viewModel.setCurrentTabName(LazyAssNavTab.PROFILES.name)
                                                    },
                                                    onOpenSettings = {
                                                        //viewModel.triggerClickHaptic()
                                                        showSettingsDialog = true
                                                    }
                                                )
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
                        onFindMovedPc = { viewModel.findMovedPc() },
                        onDismiss = { showConnectionDialog = false }
                    )
                }

                // Settings & Haptics Dialog
                if (showSettingsDialog) {
                    SettingsDialog(
                        state = state,
                        isDarkTheme = isDarkTheme,
                        actions = uiActions.settings,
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
}
