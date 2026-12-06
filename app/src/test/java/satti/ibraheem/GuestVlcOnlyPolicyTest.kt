package satti.ibraheem

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.SystemMediaAction
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.CompanionJsonParser
import satti.ibraheem.network.CompanionStatusResult
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.util.RemoteVolumeKeyAction
import satti.ibraheem.util.RemoteVolumeKeyHandler
import satti.ibraheem.util.RemoteVolumeKeySession
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.LazyAssViewModel
import satti.ibraheem.viewmodel.applyConnectionStatusResult
import satti.ibraheem.viewmodel.applyRejectionState
import satti.ibraheem.viewmodel.applySystemEventToState
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GuestVlcOnlyPolicyTest {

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

    private fun sampleProfile(role: String = "guest") = PcProfile(
        id = 10L,
        name = "Living Room PC",
        host = "192.168.1.55",
        agentPort = 8765,
        vlcPort = 8080,
        authToken = "tok-123",
        role = role
    )

    private fun dummyDashboardActions(onNavigateToVlc: () -> Unit = {}) = DashboardActions(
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
        onNavigateToVlc = onNavigateToVlc,
        onNavigateToProfiles = {}
    )

    @Test
    fun jsonParser_parsesGuestVlcOnlyInStatusAndSystemEvents() {
        val profile = sampleProfile()
        val statusResult = CompanionJsonParser.parseStatusResult(
            body = """{"hostname":"Desk","device_role":"guest","guest_vlc_only":true,"state_version":42}""",
            elapsed = 12L,
            profile = profile,
            peerFp = null
        )
        assertTrue(statusResult.guestVlcOnly)
        assertEquals("guest", statusResult.deviceRole)

        val defaultStatus = CompanionJsonParser.parseStatusResult(
            body = """{"hostname":"Desk"}""",
            elapsed = 10L,
            profile = profile,
            peerFp = null
        )
        assertFalse(defaultStatus.guestVlcOnly)

        val policyEvent = CompanionJsonParser.parseSystemBroadcastEvent(
            """{"event":"guest_policy_changed","version":45,"data":{"guest_vlc_only":true}}"""
        )
        assertEquals(true, policyEvent.guestVlcOnly)
        assertEquals(45L, policyEvent.version)

        val roleEvent = CompanionJsonParser.parseSystemBroadcastEvent(
            """{"event":"client_role_changed","version":46,"data":{"device_id":"dev-1","role":"admin"}}"""
        )
        assertEquals("dev-1", roleEvent.targetDeviceId)
        assertEquals("admin", roleEvent.targetRole)
    }

    @Test
    fun connectionSyncHelpers_updatesGuestVlcOnlyAndRolePromotionsLive() {
        val profile = sampleProfile(role = "guest")
        val initial = applyConnectionStatusResult(
            current = LazyAssUiState(selectedProfile = profile),
            targetProfile = profile,
            statusResult = CompanionStatusResult(
                isOnline = true,
                deviceRole = "guest",
                guestVlcOnly = true,
                stateVersion = 10L
            ),
            vlcRes = VlcStatus(isConnected = true),
            vlcStreamAlreadyActive = false
        )
        assertTrue(initial.guestVlcOnly)
        assertTrue(initial.isGuestSystemControlsLocked)

        val stateFlow = MutableStateFlow(initial)
        var refreshClientsCount = 0

        // Live toggle off via SSE guest_policy_changed
        val policyEvent = CompanionJsonParser.parseSystemBroadcastEvent(
            """{"event":"guest_policy_changed","version":11,"data":{"guest_vlc_only":false}}"""
        )
        val v11 = applySystemEventToState(
            event = policyEvent,
            lastKnownStateVersion = 10L,
            uiState = stateFlow,
            vlcPlaybackRepo = vlcPlaybackRepo,
            onPowerTimerScheduled = { _, _ -> },
            onPowerTimerCancelled = {},
            onRefreshConnectedClients = { refreshClientsCount++ },
            devId = "dev-1"
        )
        assertEquals(11L, v11)
        assertFalse(stateFlow.value.guestVlcOnly)
        assertFalse(stateFlow.value.isGuestSystemControlsLocked)

        // Lock again then promote current device to admin -> admin is never locked
        applySystemEventToState(
            event = CompanionJsonParser.parseSystemBroadcastEvent(
                """{"event":"guest_policy_changed","version":12,"data":{"guest_vlc_only":true}}"""
            ),
            lastKnownStateVersion = 11L,
            uiState = stateFlow,
            vlcPlaybackRepo = vlcPlaybackRepo,
            onPowerTimerScheduled = { _, _ -> },
            onPowerTimerCancelled = {},
            onRefreshConnectedClients = { refreshClientsCount++ },
            devId = "dev-1"
        )
        assertTrue(stateFlow.value.isGuestSystemControlsLocked)

        applySystemEventToState(
            event = CompanionJsonParser.parseSystemBroadcastEvent(
                """{"event":"client_role_changed","version":13,"data":{"device_id":"dev-1","role":"admin"}}"""
            ),
            lastKnownStateVersion = 12L,
            uiState = stateFlow,
            vlcPlaybackRepo = vlcPlaybackRepo,
            onPowerTimerScheduled = { _, _ -> },
            onPowerTimerCancelled = {},
            onRefreshConnectedClients = { refreshClientsCount++ },
            devId = "dev-1"
        )
        assertEquals("admin", stateFlow.value.deviceRole)
        assertFalse(stateFlow.value.isGuestSystemControlsLocked)
        assertEquals(1, refreshClientsCount)

        // Auth failure clears guestVlcOnly
        val rejected = applyRejectionState(stateFlow.value, "Unauthorized", isAuthFail = true)
        assertFalse(rejected.guestVlcOnly)
    }

    @Test
    fun hardwareVolumeKeys_passThroughOnDashboardWhenRestricted_butStillControlVlcTab() {
        val dashboardDecision = RemoteVolumeKeyHandler.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_UP,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "DASHBOARD",
            hasBlockingOverlay = false,
            hasActiveTarget = true,
            allowSystemVolume = false
        )
        assertEquals(RemoteVolumeKeyAction.PASS_THROUGH, dashboardDecision.action)
        assertFalse(dashboardDecision.consumeEvent)

        val session = RemoteVolumeKeySession()
        val vlcDecision = session.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "VLC",
            hasBlockingOverlay = false,
            hasActiveTarget = true,
            allowSystemVolume = false
        )
        assertEquals(RemoteVolumeKeyAction.STEP_VLC_DOWN, vlcDecision.action)
        assertTrue(vlcDecision.consumeEvent)
    }

    @Test
    fun demoGuestVlcOnly_blocksHostSystemControls_andResetClearsPolicy() {
        awaitCondition { viewModel.uiState.value.deviceId.isNotBlank() }
        viewModel.setDemoModeEnabled(true)
        awaitCondition { viewModel.uiState.value.isCompanionOnline }

        val initialVolume = viewModel.uiState.value.systemAudio.volume
        val initialMuted = viewModel.uiState.value.systemAudio.isMuted
        val initialBrightness = viewModel.uiState.value.displayBrightness

        viewModel.toggleDemoGuestPolicy()
        awaitCondition { viewModel.uiState.value.isGuestSystemControlsLocked }
        assertEquals("guest", viewModel.uiState.value.deviceRole)

        viewModel.setSystemVolume((initialVolume + 20) % 100)
        viewModel.stepSystemVolume(5)
        viewModel.toggleSystemMute()
        viewModel.setDisplayBrightness((initialBrightness + 15) % 100)
        viewModel.stepDisplayBrightness(-10)
        viewModel.executeSystemMediaAction(SystemMediaAction.PLAY_PAUSE)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(initialVolume, viewModel.uiState.value.systemAudio.volume)
        assertEquals(initialMuted, viewModel.uiState.value.systemAudio.isMuted)
        assertEquals(initialBrightness, viewModel.uiState.value.displayBrightness)
        assertTrue(viewModel.uiState.value.lastNotification?.isError == true)

        // Switching to Admin unlocks host controls even while guestVlcOnly policy remains enabled
        viewModel.toggleDemoRole()
        awaitCondition { viewModel.uiState.value.deviceRole == "admin" }
        assertTrue(viewModel.uiState.value.guestVlcOnly)
        assertFalse(viewModel.uiState.value.isGuestSystemControlsLocked)

        // Reset restores defaults cleanly
        viewModel.resetDemoSession()
        awaitCondition { !viewModel.uiState.value.guestVlcOnly }
        assertEquals("admin", viewModel.uiState.value.deviceRole)
    }

    @Test
    fun dashboardScreen_optionB_hidesHostCardsAndShowsOpenVlcBannerForRestrictedGuest() {
        var navigatedToVlc = false
        val profile = sampleProfile(role = "guest")

        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                DashboardScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        deviceRole = "guest",
                        guestVlcOnly = true,
                        vlcStatus = DemoSimulationDefaults.videoDemoStatus()
                    ),
                    actions = dummyDashboardActions(onNavigateToVlc = { navigatedToVlc = true })
                )
            }
        }

        composeRule.onNodeWithTag("guest_vlc_only_pill", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("GUEST • VLC ONLY", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_lazy_column").performScrollToNode(hasTestTag("guest_vlc_only_banner"))
        composeRule.onNodeWithTag("guest_vlc_only_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_lazy_column").performScrollToNode(hasTestTag("guest_vlc_only_open_vlc_button"))
        composeRule.onNodeWithTag("guest_vlc_only_open_vlc_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertTrue(navigatedToVlc)

        composeRule.onNodeWithTag("dashboard_lazy_column").performScrollToNode(hasTestTag("vlc_quick_player_card"))
        composeRule.onNodeWithTag("vlc_quick_player_card").assertIsDisplayed()
        composeRule.onNodeWithTag("system_volume_card").assertDoesNotExist()
        composeRule.onNodeWithTag("system_media_card").assertDoesNotExist()
        composeRule.onNodeWithTag("display_brightness_card").assertDoesNotExist()
        composeRule.onNodeWithTag("toggle_edit_layout_button").assertDoesNotExist()
    }

    @Test
    fun dashboardScreen_adminDevice_ignoresGuestVlcOnlyRestrictionAndShowsAllControls() {
        val profile = sampleProfile(role = "admin")

        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                DashboardScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        deviceRole = "admin",
                        guestVlcOnly = true,
                        vlcStatus = DemoSimulationDefaults.videoDemoStatus()
                    ),
                    actions = dummyDashboardActions()
                )
            }
        }

        composeRule.onNodeWithTag("guest_vlc_only_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("guest_vlc_only_pill", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("dashboard_lazy_column").performScrollToNode(hasTestTag("toggle_edit_layout_button"))
        composeRule.onNodeWithTag("toggle_edit_layout_button").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_lazy_column").performScrollToNode(hasTestTag("system_volume_card"))
        composeRule.onNodeWithTag("system_volume_card").assertIsDisplayed()
    }

    @Test
    fun demoShowcaseBanner_showsGuestPolicyChipOnlyWhenGuestRoleActive() {
        var policyToggled = false
        val guestProfile = sampleProfile(role = "guest")

        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                DashboardScreen(
                    state = LazyAssUiState(
                        isSimulatedMode = true,
                        profiles = listOf(guestProfile),
                        selectedProfile = guestProfile,
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        deviceRole = "guest",
                        guestVlcOnly = false,
                        vlcStatus = DemoSimulationDefaults.videoDemoStatus()
                    ),
                    actions = dummyDashboardActions().copy(onToggleDemoGuestPolicy = { policyToggled = true })
                )
            }
        }

        composeRule.onNodeWithTag("dashboard_lazy_column").performScrollToNode(hasTestTag("demo_toggle_guest_policy_chip"))
        composeRule.onNodeWithTag("demo_toggle_guest_policy_chip")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertTrue(policyToggled)
    }
}
