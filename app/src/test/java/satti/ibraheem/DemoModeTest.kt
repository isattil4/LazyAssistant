package satti.ibraheem

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.components.settings.MultiDevicePairingSection
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.LazyAssViewModel

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DemoModeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var dao: PcProfileDao
    private lateinit var prefsRepo: LazyAssPreferencesRepository
    private lateinit var powerScheduleRepo: PowerScheduleRepository
    private lateinit var vlcPlaybackRepo: VlcPlaybackRepository
    private lateinit var viewModelStore: ViewModelStore
    private lateinit var viewModel: LazyAssViewModel

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.pcProfileDao()
        prefsRepo = LazyAssPreferencesRepository.getInstance(app)
        powerScheduleRepo = PowerScheduleRepository.getInstance(app)
        vlcPlaybackRepo = VlcPlaybackRepository.getInstance(app)
        runBlocking {
            prefsRepo.setDemoModeExplicit(false)
        }
        viewModelStore = ViewModelStore()
        viewModel = ViewModelProvider(
            viewModelStore,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LazyAssViewModel(
                        application = app,
                        prefsRepo = prefsRepo,
                        systemRepo = PcSystemRepository(),
                        vlcPlaybackRepo = vlcPlaybackRepo,
                        vlcMediaRepo = VlcMediaRepository(),
                        hapticManager = HapticFeedbackManager(app),
                        dao = dao,
                        powerScheduleRepo = powerScheduleRepo
                    ) as T
                }
            }
        )[LazyAssViewModel::class.java]
    }

    @After
    fun tearDown() {
        if (::viewModelStore.isInitialized) {
            viewModelStore.clear()
        }
        powerScheduleRepo.clearLocalTimer()
        vlcPlaybackRepo.setActiveProfile(null, false)
        vlcPlaybackRepo.setCanCancelEndAction(true)
        runBlocking { prefsRepo.setDemoModeExplicit(false) }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        db.close()
    }

    private fun awaitCondition(maxWaitMs: Long = 5000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(25, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun enteringAndExitingDemoMode_populatesAndClearsFullTelemetry_withZeroProfiles() {
        awaitCondition { viewModel.uiState.value.deviceId.isNotBlank() }

        viewModel.setDemoModeEnabled(true)

        awaitCondition {
            val s = viewModel.uiState.value
            s.isSimulatedMode && s.isCompanionOnline && s.isVlcOnline && s.connectedClients.isNotEmpty()
        }

        val demoState = viewModel.uiState.value
        assertEquals("Demo Workstation", demoState.effectiveProfile?.name)
        assertTrue(demoState.isSseConnected)
        assertEquals(2, demoState.displayBrightnessState.monitors.size)
        assertEquals(3, demoState.vlcPlaylist.size)
        assertFalse(demoState.vlcMediaBrowse.folders.isEmpty())
        assertEquals("admin", demoState.deviceRole)

        viewModel.setDemoModeEnabled(false)

        awaitCondition { !viewModel.uiState.value.isSimulatedMode }
        val exitedState = viewModel.uiState.value
        assertNull(exitedState.effectiveProfile)
        assertFalse(exitedState.isCompanionOnline)
        assertFalse(exitedState.isVlcOnline)
        assertFalse(exitedState.isSseConnected)
        assertTrue(exitedState.connectedClients.isEmpty())
    }

    @Test
    fun demoShowcase_powerTimer_standbyWol_pinPairing_andClientRevoke_workEndToEnd() {
        awaitCondition { viewModel.uiState.value.deviceId.isNotBlank() }
        viewModel.setDemoModeEnabled(true)
        awaitCondition { viewModel.uiState.value.isCompanionOnline }

        // 1. Trigger 65s timer & cancel with 0 profiles
        viewModel.triggerDemoScheduledTimer()
        awaitCondition { viewModel.uiState.value.scheduledShutdownSecondsRemaining != null }
        assertEquals(PowerAction.SHUTDOWN, viewModel.uiState.value.scheduledPowerAction)

        viewModel.cancelScheduledShutdown()
        awaitCondition { viewModel.uiState.value.scheduledShutdownSecondsRemaining == null }

        // 2. Toggle PC Standby and wake back up with WoL
        viewModel.toggleDemoPcOnline()
        awaitCondition { !viewModel.uiState.value.isCompanionOnline }
        viewModel.sendWakeOnLan()
        awaitCondition(maxWaitMs = 3000L) { viewModel.uiState.value.isCompanionOnline }

        // 3. Pair with Guest code (G2U4E8), then Admin code (A7K9M2)
        viewModel.pairDevice(DemoSimulationDefaults.DEMO_GUEST_PIN)
        awaitCondition { viewModel.uiState.value.deviceRole == "guest" }

        viewModel.pairDevice(DemoSimulationDefaults.DEMO_ADMIN_PIN)
        awaitCondition { viewModel.uiState.value.deviceRole == "admin" }

        // 4. Revoke simulated tablet client
        val beforeCount = viewModel.uiState.value.connectedClients.size
        viewModel.revokeClient("demo-ipad-living-room")
        awaitCondition { viewModel.uiState.value.connectedClients.size == beforeCount - 1 }

        // 5. Guest role cannot cancel an active timer, while Admin can
        viewModel.triggerDemoScheduledTimer()
        awaitCondition { viewModel.uiState.value.scheduledShutdownSecondsRemaining != null }
        viewModel.toggleDemoRole()
        awaitCondition { viewModel.uiState.value.deviceRole == "guest" }
        assertFalse(powerScheduleRepo.scheduledState.value.canCancel)

        viewModel.cancelScheduledShutdown()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(viewModel.uiState.value.scheduledShutdownSecondsRemaining)

        viewModel.toggleDemoRole()
        awaitCondition { viewModel.uiState.value.deviceRole == "admin" }
        assertTrue(powerScheduleRepo.scheduledState.value.canCancel)

        viewModel.cancelScheduledShutdown()
        awaitCondition { viewModel.uiState.value.scheduledShutdownSecondsRemaining == null }
    }

    @Test
    fun demoShowcase_vlcCycling_andStatefulPlaylistMediaMutations_persist() {
        awaitCondition { viewModel.uiState.value.deviceId.isNotBlank() }
        viewModel.setDemoModeEnabled(true)
        awaitCondition { viewModel.uiState.value.vlcStatus.isConnected }

        // Video mode has subtitle tracks
        assertTrue(viewModel.uiState.value.vlcStatus.subtitleTracks.isNotEmpty())

        // Playlist mutation persists across fetchVlcPlaylist()
        val initialSize = viewModel.uiState.value.vlcPlaylist.size
        viewModel.removeVlcPlaylistItem("3")
        viewModel.fetchVlcPlaylist()
        awaitCondition { viewModel.uiState.value.vlcPlaylist.size == initialSize - 1 }

        // Enqueue media from browser persists to playlist and removes recent cleanly
        viewModel.openVlcMediaPath("/Simulated/Movies/Sci-Fi/Arrival.mkv", enqueue = true)
        awaitCondition { viewModel.uiState.value.vlcPlaylist.size == initialSize }

        viewModel.removeVlcRecentMedia("/Simulated/Movies/Interstellar.2014.1080p.mkv", "file")
        viewModel.browseVlcMedia(null)
        awaitCondition {
            viewModel.uiState.value.vlcMediaBrowse.recent.none {
                it.target == "/Simulated/Movies/Interstellar.2014.1080p.mkv"
            }
        }

        // Cycle Video -> Audio (.flac, no subtitles) -> Offline -> launchVlc back to Online
        viewModel.cycleDemoVlcShowcase()
        awaitCondition {
            viewModel.uiState.value.vlcStatus.isConnected &&
                viewModel.uiState.value.vlcStatus.subtitleTracks.isEmpty()
        }
        assertTrue(viewModel.uiState.value.vlcStatus.filename.endsWith(".flac"))

        viewModel.cycleDemoVlcShowcase()
        awaitCondition { !viewModel.uiState.value.vlcStatus.isConnected }

        viewModel.launchVlcOnPc()
        awaitCondition { viewModel.uiState.value.vlcStatus.isConnected }

        // Arm and cancel VLC On-Finish timer in Demo Mode
        viewModel.armVlcEndAction(PowerAction.SLEEP, VlcEndActionMode.AFTER_TRACK)
        awaitCondition { viewModel.uiState.value.vlcStatus.endAction.armed }
        viewModel.cancelVlcEndAction()
        awaitCondition { !viewModel.uiState.value.vlcStatus.endAction.armed }
    }

    @Test
    fun onboardingCard_rendersTryInteractiveDemo_andInvokesCallback() {
        var tryDemoClicked = false
        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                DashboardScreen(
                    state = LazyAssUiState(profiles = emptyList(), isSimulatedMode = false),
                    actions = dummyDashboardActions(onTryDemo = { tryDemoClicked = true })
                )
            }
        }

        composeRule.onNodeWithTag("onboarding_try_demo_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(tryDemoClicked)
    }

    @Test
    fun dashboardInDemoMode_showsShowcaseBanner_andStandbyShowsWakeOnLanButton() {
        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                DashboardScreen(
                    state = LazyAssUiState(
                        isSimulatedMode = true,
                        isCompanionOnline = false,
                        isVlcOnline = false,
                        deviceRole = "admin"
                    ),
                    actions = dummyDashboardActions()
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("demo_showcase_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("demo_toggle_role_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("demo_toggle_pc_standby_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("demo_trigger_timer_chip").assertIsDisplayed()
        composeRule.onNodeWithTag("demo_reset_chip").assertIsDisplayed()
        composeRule.onNodeWithText("PC: Standby").assertIsDisplayed()
        composeRule.onNodeWithText("Simulator (Standby)").assertIsDisplayed()
        composeRule.onNodeWithTag("wake_on_lan_button").assertIsDisplayed()
    }

    @Test
    fun vlcScreenInOfflineDemo_showsShowcaseStrip_andLaunchCard() {
        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                VlcScreen(
                    state = LazyAssUiState(
                        isSimulatedMode = true,
                        isVlcOnline = false,
                        vlcStatus = DemoSimulationDefaults.offlineDemoStatus()
                    ),
                    actions = dummyVlcActions()
                )
            }
        }

        composeRule.onNodeWithTag("vlc_demo_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_offline_launch_card").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_launch_button").assertIsDisplayed()
    }

    private fun dummyDashboardActions(onTryDemo: () -> Unit = {}) = DashboardActions(
        onExecutePowerAction = { _, _ -> },
        onCancelShutdown = {},
        onSetVolume = {},
        onStepVolume = {},
        onToggleMute = {},
        onSetBrightness = {},
        onStepBrightness = {},
        onVlcTogglePlayPause = {},
        onVlcStop = {},
        onVlcNext = {},
        onVlcPrevious = {},
        onVlcSeekDelta = {},
        onSendWakeOnLan = {},
        onRefreshConnection = {},
        onOpenConnectionDetails = {},
        onNavigateToVlc = {},
        onNavigateToProfiles = {},
        onTryDemo = onTryDemo
    )

    private fun dummyVlcActions() = VlcActions(
        onTogglePlayPause = {},
        onStop = {},
        onNext = {},
        onPrevious = {},
        onSeekDelta = {},
        onSeekPosition = {},
        onSetVlcVolume = {},
        onToggleFullscreen = {},
        onFetchPlaylist = {},
        onPlayPlaylistItem = {},
        onSetAudioTrack = {},
        onSetSubtitleTrack = {},
        onRefreshConnection = {}
    )

    @Test
    fun multiDevicePairingCard_inDemoMode_displaysDemoPinHint_andInviteViaQr() {
        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                MultiDevicePairingSection(
                    state = LazyAssUiState(
                        isSimulatedMode = true,
                        deviceId = "demo-id-1234",
                        deviceName = "Pixel Demo",
                        deviceRole = "admin"
                    ),
                    onEditDeviceName = {},
                    onPairWithPin = {},
                    onShowQrShare = {},
                    onShowQrScan = {},
                    onRefreshClients = {},
                    onRevokeClient = {}
                )
            }
        }

        composeRule.onNodeWithTag("demo_pin_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_share_qr_button").assertIsDisplayed()
        composeRule.onNodeWithText("Demo Codes: A7K9M2 (Admin) · G2U4E8 (Guest)").assertIsDisplayed()
    }

    @Test
    fun demoGuestRole_blocksAdminPowerVlcEndActionRevokeAndCompanionUpdateCheck() {
        awaitCondition { viewModel.uiState.value.deviceId.isNotBlank() }
        viewModel.setDemoModeEnabled(true)
        awaitCondition { viewModel.uiState.value.isCompanionOnline && viewModel.uiState.value.vlcStatus.isConnected }

        // Arm VLC end action as Admin first, then switch to Guest
        viewModel.armVlcEndAction(PowerAction.SHUTDOWN, VlcEndActionMode.AFTER_TRACK)
        awaitCondition { viewModel.uiState.value.vlcStatus.endAction.armed && vlcPlaybackRepo.canCancelEndAction }

        viewModel.toggleDemoRole()
        awaitCondition { viewModel.uiState.value.deviceRole == "guest" && !vlcPlaybackRepo.canCancelEndAction }

        // Guest cannot cancel existing VLC end action
        viewModel.cancelVlcEndAction()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue(viewModel.uiState.value.vlcStatus.endAction.armed)

        // Guest cannot execute power actions or schedule shutdown
        viewModel.executePowerAction(PowerAction.SHUTDOWN, delayMinutes = 15)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(viewModel.uiState.value.scheduledShutdownSecondsRemaining)

        // Guest cannot revoke clients
        val clientsBefore = viewModel.uiState.value.connectedClients.size
        viewModel.revokeClient("demo-ipad-living-room")
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(clientsBefore, viewModel.uiState.value.connectedClients.size)

        // Guest cannot trigger companion update check even in demo mode
        viewModel.checkForCompanionUpdate()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertNull(viewModel.uiState.value.lastCompanionUpdateCheckStatus)
        assertTrue(viewModel.uiState.value.lastNotification?.isError == true)

        // Admin can cancel again, then Guest cannot re-arm
        viewModel.toggleDemoRole()
        awaitCondition { viewModel.uiState.value.deviceRole == "admin" && vlcPlaybackRepo.canCancelEndAction }
        viewModel.cancelVlcEndAction()
        awaitCondition { !viewModel.uiState.value.vlcStatus.endAction.armed }

        viewModel.toggleDemoRole()
        awaitCondition { viewModel.uiState.value.deviceRole == "guest" }
        viewModel.armVlcEndAction(PowerAction.SLEEP, VlcEndActionMode.AFTER_PLAYLIST)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(viewModel.uiState.value.vlcStatus.endAction.armed)
    }

    @Test
    fun replaceWithPowerAction_andReplaceWithVlcEndAction_enforceSingleActiveAction() {
        awaitCondition { viewModel.uiState.value.deviceId.isNotBlank() }
        viewModel.setDemoModeEnabled(true)
        awaitCondition { viewModel.uiState.value.isCompanionOnline && viewModel.uiState.value.vlcStatus.isConnected }

        // 1. Schedule a shutdown first, then replace it with a VLC On-Finish action
        viewModel.executePowerAction(PowerAction.SHUTDOWN, delayMinutes = 15)
        awaitCondition { viewModel.uiState.value.scheduledShutdownSecondsRemaining != null }

        viewModel.replaceWithVlcEndAction(PowerAction.SLEEP, VlcEndActionMode.AFTER_TRACK)
        awaitCondition {
            viewModel.uiState.value.scheduledShutdownSecondsRemaining == null &&
                viewModel.uiState.value.vlcStatus.endAction.armed
        }
        assertNull(viewModel.uiState.value.scheduledShutdownSecondsRemaining)
        assertTrue(viewModel.uiState.value.vlcStatus.endAction.armed)
        assertEquals(PowerAction.SLEEP, viewModel.uiState.value.vlcStatus.endAction.action)

        // 2. Replace the armed VLC On-Finish action with a scheduled restart
        viewModel.replaceWithPowerAction(PowerAction.RESTART, delayMinutes = 30)
        awaitCondition {
            !viewModel.uiState.value.vlcStatus.endAction.armed &&
                viewModel.uiState.value.scheduledShutdownSecondsRemaining != null
        }
        assertFalse(viewModel.uiState.value.vlcStatus.endAction.armed)
        assertEquals(PowerAction.RESTART, viewModel.uiState.value.scheduledPowerAction)
        assertNotNull(viewModel.uiState.value.scheduledShutdownSecondsRemaining)
    }
}
