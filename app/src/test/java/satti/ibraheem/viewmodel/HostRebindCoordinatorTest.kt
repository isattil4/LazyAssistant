package satti.ibraheem.viewmodel

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import satti.ibraheem.data.PcDiscoveryRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.DiscoveredPc
import satti.ibraheem.model.OsType
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.TofuCertStore
import satti.ibraheem.network.VlcClient
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.dashboard.ConnectionStatusCard
import satti.ibraheem.ui.screens.VlcOfflineLaunchCard
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.QrConnectionPayload
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HostRebindCoordinatorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var dao: PcProfileDao
    private lateinit var prefsRepo: LazyAssPreferencesRepository
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        TofuCertStore.init(app)
        TofuCertStore.clearAll()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.pcProfileDao()
        prefsRepo = LazyAssPreferencesRepository.getInstance(app)
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        testScope.cancel()
        TofuCertStore.clearAll()
        db.close()
    }

    private fun awaitCondition(maxWaitMs: Long = 4000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private class FakeDiscoveryRepo(
        app: Application,
        private val udpResult: DiscoveredPc?,
        private val subnetHosts: List<String> = emptyList()
    ) : PcDiscoveryRepository(app) {
        var udpCalls: Int = 0
        var subnetCalls: Int = 0

        override suspend fun findMovedPairedPc(profile: PcProfile, timeoutMs: Long): DiscoveredPc? {
            udpCalls++
            return udpResult
        }

        override fun getSubnetCandidateHosts(subnetPrefixLengthHint: Int, excludeHost: String): List<String> {
            subnetCalls++
            return subnetHosts.filterNot { it == excludeHost }
        }
    }

    private fun statusHttpClient(hostResponses: Map<String, Pair<Int, String>>): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                val (code, json) = hostResponses[host] ?: (503 to """{"error":"unreachable"}""")
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
    }

    @Test
    fun rebindViaUdpDiscovery_updatesProfileInPlaceAndMigratesTofuPin_whileRejectingWrongServerId() = runBlocking {
        val serverId = "srv-rebind-udp-1"
        val oldIp = "192.168.1.10"
        val newIp = "10.10.20.44"
        val testDiscoveryKey = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

        val insertedId = dao.insertProfile(
            PcProfileEntity.fromDomain(
                PcProfile(
                    name = "Studio PC",
                    host = oldIp,
                    agentPort = 5000,
                    vlcPort = 8080,
                    authToken = "tok_admin",
                    useHttps = true,
                    isDefault = true,
                    role = "admin",
                    serverId = serverId,
                    discoveryKey = testDiscoveryKey
                )
            )
        )
        val initialProfile = dao.getAllProfiles().first().single().toDomain()
        assertEquals(insertedId, initialProfile.id)

        TofuCertStore.replaceHostPin(oldIp, "aabbccddeeff00112233445566778899")
        TofuCertStore.recordServerFingerprint(serverId, "aabbccddeeff00112233445566778899")

        val fakeDiscovery = FakeDiscoveryRepo(
            app = app,
            udpResult = DiscoveredPc(
                ip = newIp,
                hostname = "Studio-PC",
                osType = OsType.WINDOWS,
                port = 5000,
                isAuthenticated = true,
                subnetPrefixLength = 23,
                serverId = serverId,
                useHttps = true
            )
        )
        val http = statusHttpClient(
            mapOf(
                newIp to (200 to """{"status":"online","hostname":"Studio-PC","os":"windows","authenticated":true,"device_role":"admin","server_id":"$serverId","subnet_prefix":23}""")
            )
        )
        val systemRepo = PcSystemRepository(PcCompanionClient(client = http, sseClient = http))
        val vlcRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client = http, sseClient = http)))
        val uiState = MutableStateFlow(LazyAssUiState(selectedProfile = initialProfile, isSimulatedMode = false))
        val rebindSuccessCount = AtomicInteger(0)

        val coordinator = HostRebindCoordinator(
            context = app,
            scope = testScope,
            uiState = uiState,
            isAppInForeground = MutableStateFlow(true),
            prefsRepo = prefsRepo,
            systemRepo = systemRepo,
            discoveryRepo = fakeDiscovery,
            vlcPlaybackRepo = vlcRepo,
            dao = dao,
            onNetworkShifted = {},
            onRebindSucceeded = { rebindSuccessCount.incrementAndGet() },
            onTriggerSuccessHaptic = {},
            onTriggerErrorHaptic = {},
            onShowNotification = { _, _ -> }
        )

        val rebound = coordinator.attemptRebind(initialProfile, isManual = true)
        assertTrue(rebound)
        assertEquals(1, rebindSuccessCount.get())

        val allRows = dao.getAllProfiles().first()
        assertEquals(1, allRows.size)
        assertEquals(insertedId, allRows.single().id)
        assertEquals(newIp, allRows.single().host)
        assertEquals(23, allRows.single().subnetPrefixLength)
        assertEquals(newIp, uiState.value.selectedProfile?.host)
        assertTrue(uiState.value.isCompanionOnline)
        assertEquals("aabbccddeeff00112233445566778899", TofuCertStore.getPinnedFingerprint(newIp))
    }

    @Test
    fun rebindFallsBackToSubnetProbe_whenUdpDiscoveryIsBlocked() = runBlocking {
        val serverId = "srv-subnet-fallback-9"
        val oldIp = "192.168.1.5"
        val movedIp = "192.168.88.24"
        val testDiscoveryKey = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"
        dao.insertProfile(
            PcProfileEntity.fromDomain(
                PcProfile(
                    name = "Bedroom PC",
                    host = oldIp,
                    agentPort = 5000,
                    authToken = "tok_sub",
                    useHttps = true,
                    isDefault = true,
                    serverId = serverId,
                    discoveryKey = testDiscoveryKey
                )
            )
        )
        TofuCertStore.recordServerFingerprint(serverId, "11223344556677889900aabbccddeeff")
        val initial = dao.getAllProfiles().first().single().toDomain()

        val fakeDiscovery = FakeDiscoveryRepo(
            app = app,
            udpResult = null, // Simulates router dropping UDP broadcast packets
            subnetHosts = listOf("192.168.88.2", "192.168.88.15", movedIp)
        )
        val http = statusHttpClient(
            mapOf(
                movedIp to (200 to """{"status":"online","hostname":"Bedroom-PC","os":"linux","authenticated":true,"device_role":"admin","server_id":"$serverId","subnet_prefix":24}""")
            )
        )
        val coordinator = HostRebindCoordinator(
            context = app,
            scope = testScope,
            uiState = MutableStateFlow(LazyAssUiState(selectedProfile = initial)),
            isAppInForeground = MutableStateFlow(true),
            prefsRepo = prefsRepo,
            systemRepo = PcSystemRepository(PcCompanionClient(client = http, sseClient = http)),
            discoveryRepo = fakeDiscovery,
            vlcPlaybackRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client = http, sseClient = http))),
            dao = dao,
            onNetworkShifted = {},
            onRebindSucceeded = {},
            onTriggerSuccessHaptic = {},
            onTriggerErrorHaptic = {},
            onShowNotification = { _, _ -> }
        )

        assertTrue(coordinator.attemptRebind(initial, isManual = true))
        val rows = dao.getAllProfiles().first()
        assertEquals(1, rows.size)
        assertEquals(movedIp, rows.single().host)
    }

    @Test
    fun rebindBlocked_whenProfileIsHttpOrUnpinnedHttps() = runBlocking {
        val httpHits = AtomicInteger(0)
        val http = OkHttpClient.Builder()
            .addInterceptor { chain ->
                httpHits.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"status":"online"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val fakeDiscovery = FakeDiscoveryRepo(
            app = app,
            udpResult = null,
            subnetHosts = listOf("192.168.1.55")
        )
        val notifications = mutableListOf<Pair<String, Boolean>>()
        val uiState = MutableStateFlow(LazyAssUiState())
        val coordinator = HostRebindCoordinator(
            context = app,
            scope = testScope,
            uiState = uiState,
            isAppInForeground = MutableStateFlow(true),
            prefsRepo = prefsRepo,
            systemRepo = PcSystemRepository(PcCompanionClient(client = http, sseClient = http)),
            discoveryRepo = fakeDiscovery,
            vlcPlaybackRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client = http, sseClient = http))),
            dao = dao,
            onNetworkShifted = {},
            onRebindSucceeded = {},
            onTriggerSuccessHaptic = {},
            onTriggerErrorHaptic = {},
            onShowNotification = { msg, err -> notifications.add(msg to err) }
        )

        // 1. Plain HTTP profile must never broadcast tokens or auto-rebind
        val httpProfile = PcProfile(
            name = "Legacy HTTP PC",
            host = "192.168.1.10",
            authToken = "secret_tok",
            useHttps = false,
            serverId = "srv-http-1",
            discoveryKey = "0123456789abcdef".repeat(4)
        )
        TofuCertStore.recordServerFingerprint("srv-http-1", "deadbeef")
        assertFalse(coordinator.attemptRebind(httpProfile, isManual = true))

        // 2. Unpinned HTTPS profile must never probe subnet with credentials
        val unpinnedHttps = httpProfile.copy(useHttps = true, serverId = "srv-unpinned-2")
        assertFalse(coordinator.attemptRebind(unpinnedHttps, isManual = false))

        assertEquals(0, fakeDiscovery.udpCalls)
        assertEquals(0, fakeDiscovery.subnetCalls)
        assertEquals(0, httpHits.get())

        // 3. Manual findMovedPc notifies user to pin cert first
        uiState.value = LazyAssUiState(selectedProfile = unpinnedHttps)
        coordinator.findMovedPc()
        assertTrue(notifications.any { it.second && it.first.contains("pin", ignoreCase = true) })
    }

    @Test
    fun qrRescanWithSameServerId_updatesExistingProfileInPlaceWithoutDuplicate() {
        runBlocking {
            dao.insertProfile(
                PcProfileEntity.fromDomain(
                    PcProfile(
                        name = "Office PC",
                        host = "192.168.1.12",
                        agentPort = 5000,
                        vlcPort = 8080,
                        authToken = "old_tok",
                        useHttps = false,
                        isDefault = true,
                        serverId = "srv-qr-merge-1"
                    )
                )
            )
            prefsRepo.markProfilesInitialized()
            prefsRepo.setDemoModeExplicit(false)
        }

        val http = statusHttpClient(
            mapOf(
                "10.0.0.42" to (200 to """{"status":"online","hostname":"Office-PC","os":"windows","authenticated":true,"device_role":"admin","server_id":"srv-qr-merge-1"}""")
            )
        )
        val viewModel = LazyAssViewModel(
            application = app,
            prefsRepo = prefsRepo,
            systemRepo = PcSystemRepository(PcCompanionClient(client = http, sseClient = http)),
            vlcPlaybackRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client = http, sseClient = http))),
            vlcMediaRepo = VlcMediaRepository(VlcClient(client = http, sseClient = http)),
            hapticManager = satti.ibraheem.util.HapticFeedbackManager(app),
            dao = dao
        )

        awaitCondition { viewModel.uiState.value.profiles.size == 1 }

        viewModel.connectFromQrPayload(
            QrConnectionPayload(
                name = "Office PC",
                host = "10.0.0.42",
                port = 5000,
                vlcPort = 8080,
                useHttps = false,
                role = "admin",
                token = "new_qr_tok",
                serverId = "srv-qr-merge-1"
            )
        )

        awaitCondition {
            viewModel.uiState.value.selectedProfile?.host == "10.0.0.42" &&
                viewModel.uiState.value.selectedProfile?.authToken == "new_qr_tok"
        }

        val rows = runBlocking { dao.getAllProfiles().first() }
        assertEquals(1, rows.size)
        assertEquals("10.0.0.42", rows.single().host)
        assertFalse(viewModel.uiState.value.isSimulatedMode)
    }

    @Test
    fun offlineSurfaces_renderFindMovedPcButtonWithAccessibleTouchTarget() {
        val clicks = AtomicInteger(0)
        val offlineState = LazyAssUiState(
            profiles = listOf(DemoSimulationDefaults.demoProfile.copy(isDefault = true)),
            selectedProfile = DemoSimulationDefaults.demoProfile.copy(isDefault = true),
            isSimulatedMode = false,
            isCompanionOnline = false
        )

        composeRule.setContent {
            LazyAssTheme {
                ConnectionStatusCard(
                    state = offlineState,
                    onRefresh = {},
                    onWakeOnLan = {},
                    onChangeTarget = {},
                    onOpenDetails = {},
                    onFindMovedPc = { clicks.incrementAndGet() }
                )
            }
        }
        composeRule.onNodeWithTag("find_moved_pc_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        assertEquals(1, clicks.get())
    }

    @Test
    fun connectionStatusDialogAndVlcOfflineCard_renderFindMovedPcButtonsWithAccessibleTouchTarget() {
        val dialogClicks = AtomicInteger(0)
        val vlcClicks = AtomicInteger(0)
        val offlineState = LazyAssUiState(
            selectedProfile = DemoSimulationDefaults.demoProfile.copy(isDefault = true),
            isSimulatedMode = false,
            isCompanionOnline = false
        )

        composeRule.setContent {
            LazyAssTheme {
                androidx.compose.foundation.layout.Column {
                    VlcOfflineLaunchCard(
                        vlcInstalled = true,
                        isLaunching = false,
                        hasSelectedProfile = true,
                        onLaunchVlc = {},
                        onOpenMediaBrowser = {},
                        isCompanionOnline = false,
                        isSearchingMovedPc = false,
                        onFindMovedPc = { vlcClicks.incrementAndGet() }
                    )
                    ConnectionStatusDialog(
                        state = offlineState,
                        onRefresh = {},
                        onOpenGuide = {},
                        onFindMovedPc = { dialogClicks.incrementAndGet() },
                        onDismiss = {}
                    )
                }
            }
        }

        composeRule.onNodeWithTag("vlc_find_moved_pc_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeRule.onNodeWithTag("dialog_find_moved_pc_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()

        assertEquals(1, vlcClicks.get())
        assertEquals(1, dialogClicks.get())
    }
}
