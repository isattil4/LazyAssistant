package satti.ibraheem

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import satti.ibraheem.model.AppThemeMode
import satti.ibraheem.network.NetworkClientProvider
import satti.ibraheem.ui.actions.rememberLazyAssUiActionBundle
import satti.ibraheem.ui.components.DashboardPageHost
import satti.ibraheem.ui.components.DialogOverlayHost
import satti.ibraheem.ui.components.LazyAssBottomNav
import satti.ibraheem.ui.components.LazyAssNavRail
import satti.ibraheem.ui.components.LazyAssNavTab
import satti.ibraheem.ui.components.ProfilesPageHost
import satti.ibraheem.ui.components.TopBarHost
import satti.ibraheem.ui.components.VlcPageHost
import satti.ibraheem.ui.screens.GuideScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.AppToast
import satti.ibraheem.util.RemoteVolumeKeyAction
import satti.ibraheem.util.RemoteVolumeKeySession
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.LazyAssViewModel
import satti.ibraheem.viewmodel.UiNotification
import kotlin.math.abs

@Immutable
private data class MainShellUiState(
    val themeMode: AppThemeMode,
    val isAmoledDark: Boolean,
    val isDynamicColor: Boolean,
    val isPortraitLocked: Boolean,
    val currentTabName: String,
    val showDevicesBadge: Boolean,
    val lastNotification: UiNotification?
)

private fun LazyAssUiState.toMainShellUiState(): MainShellUiState = MainShellUiState(
    themeMode = themeMode,
    isAmoledDark = isAmoledDark,
    isDynamicColor = isDynamicColor,
    isPortraitLocked = isPortraitLocked,
    currentTabName = currentTabName,
    showDevicesBadge = profiles.isEmpty() && !isSimulatedMode,
    lastNotification = lastNotification
)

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
        val initialUiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val initialIsDark = when (viewModel.uiState.value.themeMode) {
            AppThemeMode.SYSTEM -> initialUiMode == Configuration.UI_MODE_NIGHT_YES
            AppThemeMode.LIGHT -> false
            AppThemeMode.DARK -> true
        }
        val initialBarStyle = if (initialIsDark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        }
        enableEdgeToEdge(
            statusBarStyle = initialBarStyle,
            navigationBarStyle = initialBarStyle
        )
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
            val shellState by remember(viewModel) {
                viewModel.uiState
                    .map { it.toMainShellUiState() }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = viewModel.uiState.value.toMainShellUiState())

            val systemInDark = isSystemInDarkTheme()
            val isDarkTheme = when (shellState.themeMode) {
                AppThemeMode.SYSTEM -> systemInDark
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }

            // Keep system status bar & navigation bar icon colors synced without re-running full edge-to-edge setup
            LaunchedEffect(isDarkTheme) {
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                val useLightIcons = !isDarkTheme
                if (insetsController.isAppearanceLightStatusBars != useLightIcons) {
                    insetsController.isAppearanceLightStatusBars = useLightIcons
                }
                if (insetsController.isAppearanceLightNavigationBars != useLightIcons) {
                    insetsController.isAppearanceLightNavigationBars = useLightIcons
                }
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
                amoledDark = shellState.isAmoledDark,
                dynamicColor = shellState.isDynamicColor
            ) {
                val tabs = LazyAssNavTab.entries
                val currentTab = tabs.find { it.name == shellState.currentTabName }
                    ?: LazyAssNavTab.DASHBOARD
                val currentPageIndex = tabs.indexOf(currentTab).coerceAtLeast(0)
                val pagerState = rememberPagerState(
                    initialPage = currentPageIndex,
                    pageCount = { tabs.size }
                )

                // 1. Sync external tab changes -> Pager with smooth, responsive animation
                LaunchedEffect(currentPageIndex) {
                    if (pagerState.currentPage != currentPageIndex) {
                        val isDistantJump = abs(pagerState.currentPage - currentPageIndex) > 1
                        pagerState.animateScrollToPage(
                            page = currentPageIndex,
                            animationSpec = tween(
                                durationMillis = if (isDistantJump) 260 else 300,
                                easing = FastOutSlowInEasing
                            )
                        )
                    }
                }

                // 2. Sync user swipes -> ViewModel state without tab-switch vibration
                LaunchedEffect(pagerState) {
                    snapshotFlow { pagerState.settledPage }
                        .distinctUntilChanged()
                        .collect { page ->
                            val settledTab = tabs[page]
                            if (viewModel.uiState.value.currentTabName != settledTab.name) {
                                viewModel.setCurrentTabName(settledTab.name)
                            }
                        }
                }

                var isDashboardReorderActive by rememberSaveable { mutableStateOf(false) }
                var showConnectionDialog by rememberSaveable { mutableStateOf(false) }
                var showSettingsDialog by rememberSaveable { mutableStateOf(false) }
                var showProfileEditOverlay by rememberSaveable { mutableStateOf(false) }
                var editingProfileId by rememberSaveable { mutableStateOf<Long?>(null) }
                var showDashboardQrScan by rememberSaveable { mutableStateOf(false) }

                val anyOverlayOpen = showConnectionDialog ||
                    showSettingsDialog ||
                    showProfileEditOverlay ||
                    showDashboardQrScan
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

                BackHandler(enabled = currentTab != LazyAssNavTab.DASHBOARD) {
                    viewModel.setCurrentTabName(LazyAssNavTab.DASHBOARD.name)
                }

                LaunchedEffect(shellState.isPortraitLocked) {
                    val targetOrientation = if (shellState.isPortraitLocked) {
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                    if (requestedOrientation != targetOrientation) {
                        requestedOrientation = targetOrientation
                    }
                }

                LaunchedEffect(shellState.lastNotification) {
                    shellState.lastNotification?.let { notif ->
                        AppToast.show(context, notif.message, isError = notif.isError)
                        viewModel.clearNotification()
                    }
                }

                val tabStateHolder = rememberSaveableStateHolder()

                Box(modifier = Modifier.fillMaxSize()) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useNavRail = maxWidth >= 600.dp

                        Row(modifier = Modifier.fillMaxSize()) {
                            if (useNavRail) {
                                LazyAssNavRail(
                                    currentTab = currentTab,
                                    showDevicesBadge = shellState.showDevicesBadge,
                                    onSelectTab = { viewModel.setCurrentTabName(it.name) }
                                )
                            }

                            Scaffold(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize(),
                                topBar = {
                                    TopBarHost(
                                        viewModel = viewModel,
                                        onOpenConnectionStatus = {
                                            viewModel.triggerClickHaptic()
                                            showConnectionDialog = true
                                        },
                                        onOpenSettings = {
                                            viewModel.triggerClickHaptic()
                                            showSettingsDialog = true
                                        },
                                        onOpenProfiles = {
                                            viewModel.setCurrentTabName(LazyAssNavTab.PROFILES.name)
                                        }
                                    )
                                },
                                bottomBar = {
                                    if (!useNavRail) {
                                        LazyAssBottomNav(
                                            currentTab = currentTab,
                                            showDevicesBadge = shellState.showDevicesBadge,
                                            onSelectTab = { viewModel.setCurrentTabName(it.name) }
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
                                                    LazyAssNavTab.DASHBOARD -> DashboardPageHost(
                                                        viewModel = viewModel,
                                                        actions = uiActions.dashboard,
                                                        modifier = contentModifier,
                                                        onEditLayoutModeChange = { isDashboardReorderActive = it }
                                                    )

                                                    LazyAssNavTab.VLC -> VlcPageHost(
                                                        viewModel = viewModel,
                                                        actions = uiActions.vlc,
                                                        modifier = contentModifier
                                                    )

                                                    LazyAssNavTab.PROFILES -> ProfilesPageHost(
                                                        viewModel = viewModel,
                                                        actions = uiActions.profiles,
                                                        modifier = contentModifier,
                                                        onOpenAddProfile = {
                                                            editingProfileId = null
                                                            showProfileEditOverlay = true
                                                        },
                                                        onOpenEditProfile = { profileId ->
                                                            editingProfileId = profileId
                                                            showProfileEditOverlay = true
                                                        },
                                                        onOpenQrScan = { showDashboardQrScan = true }
                                                    )

                                                    LazyAssNavTab.GUIDE -> GuideScreen(
                                                        modifier = contentModifier,
                                                        onOpenQrScan = {
                                                            viewModel.triggerClickHaptic()
                                                            showDashboardQrScan = true
                                                        },
                                                        onOpenDevices = {
                                                            viewModel.setCurrentTabName(LazyAssNavTab.PROFILES.name)
                                                        },
                                                        onOpenSettings = {
                                                            viewModel.triggerClickHaptic()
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

                    DialogOverlayHost(
                        viewModel = viewModel,
                        uiActions = uiActions,
                        isDarkTheme = isDarkTheme,
                        showConnectionDialog = showConnectionDialog,
                        onDismissConnectionDialog = { showConnectionDialog = false },
                        showSettingsDialog = showSettingsDialog,
                        onDismissSettingsDialog = { showSettingsDialog = false },
                        showProfileEditOverlay = showProfileEditOverlay,
                        editingProfileId = editingProfileId,
                        onDismissProfileEditOverlay = {
                            showProfileEditOverlay = false
                            editingProfileId = null
                        },
                        showDashboardQrScan = showDashboardQrScan,
                        onOpenDashboardQrScan = { showDashboardQrScan = true },
                        onDismissDashboardQrScan = { showDashboardQrScan = false }
                    )
                }
            }
        }
    }
}
