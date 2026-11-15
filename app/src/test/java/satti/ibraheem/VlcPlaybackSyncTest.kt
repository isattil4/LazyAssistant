package satti.ibraheem

import android.app.Application
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcProfileDao
import satti.ibraheem.data.PcProfileEntity
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.VlcClient
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.util.QrConnectionPayload
import satti.ibraheem.viewmodel.LazyAssViewModel
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcPlaybackSyncTest {

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var dao: PcProfileDao
    private lateinit var prefsRepo: LazyAssPreferencesRepository
    private val recordedRequests = CopyOnWriteArrayList<Request>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.pcProfileDao()
        prefsRepo = LazyAssPreferencesRepository.getInstance(app)
        recordedRequests.clear()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun awaitCondition(maxWaitMs: Long = 5000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun fakeHttpClient(
        vlcResponseCode: Int = 200,
        vlcBody: String = """{"state":"playing","time":10,"length":100,"volume":256,"information":{"category":{"meta":{"title":"Test Media"}}}}""",
        pairToken: String = "paired_tok_999"
    ): OkHttpClient {
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val path = req.url.encodedPath
                val (code, body) = when {
                    path == "/pair" -> 200 to """{"device_id":"dev-1","device_name":"Pixel","role":"admin","token":"$pairToken"}"""
                    path == "/status" -> 200 to """{"status":"online","hostname":"TEST-PC","os":"windows","authenticated":true,"device_role":"admin","state_version":1}"""
                    path == "/clients" -> 200 to """{"clients":[]}"""
                    path == "/audio/status" -> 200 to """{"volume":50,"muted":false}"""
                    path == "/display/brightness" -> 200 to """{"supported":true,"brightness":80,"monitors":[]}"""
                    path.startsWith("/vlc/command") -> vlcResponseCode to vlcBody
                    path.startsWith("/vlc/status") -> vlcResponseCode to vlcBody
                    else -> 200 to "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
    }

    @Test
    fun vlcPlaybackRepository_emitsErrorOnFailure_andIncludesDeviceHeaders() = runBlocking {
        val client = fakeHttpClient(
            vlcResponseCode = 401,
            vlcBody = """{"error":"Unauthorized: stale token"}"""
        )
        val vlcRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, vlcRepo)
        playbackRepo.setDeviceIdentity("dev-abc", "Pixel Test")
        playbackRepo.setActiveProfile(
            PcProfile(
                id = 1L,
                name = "Office PC",
                host = "192.168.1.50",
                agentPort = 5000,
                vlcPort = 8080,
                authToken = "bad_token",
                useHttps = false
            ),
            simulated = false
        )

        val errorDeferred = async { playbackRepo.commandErrors.first() }
        playbackRepo.togglePlayPause()

        val errMsg = errorDeferred.await()
        assertTrue(errMsg.contains("Unauthorized", ignoreCase = true))

        val sent = recordedRequests.firstOrNull { it.url.encodedPath == "/vlc/command" }
        assertNotNull(sent)
        assertEquals("pl_pause", sent!!.url.queryParameter("command"))
        assertEquals("dev-abc", sent.header("X-Device-Id"))
        assertEquals("Pixel Test", sent.header("X-Device-Name"))
    }

    @Test
    fun qrOnboarding_andPairing_immediatelySyncVlcPlaybackRepository_withoutProfileSwitch() {
        runBlocking {
            val initialPc = PcProfile(
                id = 1L,
                name = "Old PC",
                host = "192.168.1.10",
                agentPort = 5000,
                vlcPort = 8080,
                authToken = "old_token",
                useHttps = false,
                isDefault = true
            )
            dao.insertProfile(PcProfileEntity.fromDomain(initialPc))
            prefsRepo.markProfilesInitialized()
            prefsRepo.setDemoModeExplicit(false)
        }

        val client = fakeHttpClient(pairToken = "fresh_paired_token")
        val vlcMediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, vlcMediaRepo)
        val systemRepo = PcSystemRepository(PcCompanionClient(client = client, sseClient = client))

        val viewModel = LazyAssViewModel(
            application = app,
            prefsRepo = prefsRepo,
            systemRepo = systemRepo,
            vlcPlaybackRepo = playbackRepo,
            vlcMediaRepo = vlcMediaRepo,
            hapticManager = HapticFeedbackManager(app),
            dao = dao
        )

        // Wait for initial DB load to bind Old PC
        awaitCondition { playbackRepo.activeProfile?.host == "192.168.1.10" }
        assertEquals("192.168.1.10", playbackRepo.activeProfile?.host)

        // Simulate user enabling demo mode first, then onboarding a second PC via QR scan with a PIN
        viewModel.setDemoModeEnabled(true)
        awaitCondition {
            playbackRepo.isSimulatedMode &&
                viewModel.uiState.value.isSimulatedMode &&
                runBlocking { prefsRepo.getSettings().demoModeUserExplicitlyEnabled }
        }
        assertTrue(playbackRepo.isSimulatedMode)

        val qrPayload = QrConnectionPayload(
            name = "Living Room PC",
            host = "192.168.1.99",
            port = 5000,
            vlcPort = 8081,
            useHttps = false,
            role = "admin",
            token = "",
            pin = "1234"
        )
        viewModel.connectFromQrPayload(qrPayload)

        // Wait for QR insert + pairing to complete without manually switching profiles
        awaitCondition {
            playbackRepo.activeProfile?.host == "192.168.1.99" &&
                playbackRepo.activeProfile?.authToken == "fresh_paired_token" &&
                !playbackRepo.isSimulatedMode
        }

        assertFalse("Simulated mode must be disabled after QR onboarding", playbackRepo.isSimulatedMode)
        assertEquals("192.168.1.99", playbackRepo.activeProfile?.host)
        assertEquals("fresh_paired_token", playbackRepo.activeProfile?.authToken)

        // Dispatch a VLC command right away without switching profiles between computers
        recordedRequests.clear()
        viewModel.vlcTogglePlayPause()

        awaitCondition { recordedRequests.any { it.url.encodedPath == "/vlc/command" } }

        val vlcCmdReq = recordedRequests.firstOrNull { it.url.encodedPath == "/vlc/command" }
        assertNotNull("VLC command must be dispatched to the newly onboarded PC immediately", vlcCmdReq)
        assertEquals("192.168.1.99", vlcCmdReq!!.url.host)
        assertEquals("Bearer fresh_paired_token", vlcCmdReq.header("Authorization"))
        assertEquals("pl_pause", vlcCmdReq.url.queryParameter("command"))
    }
}
