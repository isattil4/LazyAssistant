package satti.ibraheem

import android.app.Application
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import okio.source
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcMediaKind
import satti.ibraheem.network.CompanionHttpHelper
import satti.ibraheem.network.PcCompanionClient
import satti.ibraheem.network.VlcClient
import satti.ibraheem.network.VlcJsonParser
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
        CompanionHttpHelper.clearDefaultDeviceIdentity()
        db.close()
    }

    private fun awaitCondition(maxWaitMs: Long = 5000L, condition: () -> Boolean) {
        val deadlineNs = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(maxWaitMs)
        while (!condition() && System.nanoTime() < deadlineNs) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(25)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Timed out waiting ${maxWaitMs}ms for condition", condition())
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

        val errorDeferred = async(start = CoroutineStart.UNDISPATCHED) { playbackRepo.commandErrors.first() }
        playbackRepo.togglePlayPause()

        val errMsg = withTimeout(5_000L) { errorDeferred.await() }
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
            dao = dao,
            enablePeriodicUpdateChecks = false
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
            pin = "A7K9M2"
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

    @Test
    fun vlcClient_parsesNumericStreamIds_activeTracks_andSubtitleScale() {
        val client = fakeHttpClient()
        val vlcClient = VlcClient(client = client, sseClient = client)
        val rawJson = """
            {
              "state": "playing",
              "time": 42,
              "length": 1800,
              "volume": 256,
              "audio_track": 2,
              "subtitle_track": 10,
              "sub_text_scale": 150,
              "information": {
                "category": {
                  "meta": {"title": "Sample Movie", "filename": "sample.mkv"},
                  "Stream 10": {"Type": "Subtitle", "Language": "Arabic", "Codec": "subt"},
                  "Stream 0": {"Type": "Video", "Codec": "h264"},
                  "Stream 2": {"Type": "Audio", "Language": "Japanese", "Codec": "aac"},
                  "Stream 1": {"Type": "Audio", "Language": "English", "Codec": "ac3"},
                  "Stream 3": {"Type": "Subtitle", "Language": "English", "Codec": "subt"}
                }
              }
            }
        """.trimIndent()

        val status = VlcJsonParser.parseVlcStatusJson(rawJson)
        assertEquals(listOf(1, 2), status.audioTracks.map { it.id })
        assertEquals(listOf(3, 10), status.subtitleTracks.map { it.id })
        assertEquals(2, status.currentAudioTrackId)
        assertEquals(10, status.currentSubtitleTrackId)
        assertEquals(150, status.subtitleScalePercent)
        assertTrue(status.hasReportedAudioTrack)
        assertTrue(status.hasReportedSubtitleTrack)
        assertTrue(status.hasReportedSubtitleScale)
        assertTrue(status.subtitleTracks.first { it.id == 10 }.isSelected)
        assertFalse(status.subtitleTracks.first { it.id == 3 }.isSelected)
    }

    @Test
    fun vlcClient_parsesCaseInsensitiveSelectedAndDecodedSubtitleFlags() {
        val client = fakeHttpClient()
        val vlcClient = VlcClient(client = client, sseClient = client)

        val selectedYesJson = """
            {
              "state": "playing",
              "information": {
                "category": {
                  "Stream 2": {"Type": "Subtitle", "Language": "English", "Selected": "Yes"},
                  "Stream 3": {"Type": "Subtitle", "Language": "French"}
                }
              }
            }
        """.trimIndent()
        val status1 = VlcJsonParser.parseVlcStatusJson(selectedYesJson)
        assertTrue(status1.hasReportedSubtitleTrack)
        assertEquals(2, status1.currentSubtitleTrackId)
        assertTrue(status1.subtitleTracks.first { it.id == 2 }.isSelected)

        val decodedJson = """
            {
              "state": "playing",
              "information": {
                "category": {
                  "Stream 2": {"Type": "Subtitle", "Language": "English"},
                  "Stream 3": {"Type": "Subtitle", "Language": "Spanish", "Decoded blocks": 14}
                }
              }
            }
        """.trimIndent()
        val status2 = VlcJsonParser.parseVlcStatusJson(decodedJson)
        assertTrue(status2.hasReportedSubtitleTrack)
        assertEquals(3, status2.currentSubtitleTrackId)
        assertTrue(status2.subtitleTracks.first { it.id == 3 }.isSelected)

        val explicitDisabledJson = """
            {
              "state": "playing",
              "subtitle_track": -1,
              "information": {
                "category": {
                  "Stream 2": {"Type": "Subtitle", "Language": "English"}
                }
              }
            }
        """.trimIndent()
        val status3 = VlcJsonParser.parseVlcStatusJson(explicitDisabledJson)
        assertTrue(status3.hasReportedSubtitleTrack)
        assertEquals(-1, status3.currentSubtitleTrackId)
        assertFalse(status3.subtitleTracks.first { it.id == 2 }.isSelected)
    }

    @Test
    fun vlcPlaybackRepository_preservesSelectedSubtitleTrack_andDispatchesScaleCommands() = runBlocking {
        // Server returns status.json WITHOUT subtitle_track key for same movie (simulating stock VLC 3.0 response)
        val partialVlcJson = """
            {
              "state": "playing",
              "time": 60,
              "length": 1200,
              "volume": 256,
              "information": {
                "category": {
                  "meta": {"title": "Inception", "filename": "inception.mkv"},
                  "Stream 0": {"Type": "Video", "Codec": "h264"},
                  "Stream 1": {"Type": "Audio", "Language": "English", "Decoded format": "f32l"},
                  "Stream 2": {"Type": "Subtitle", "Language": "English"},
                  "Stream 3": {"Type": "Subtitle", "Language": "Spanish"}
                }
              }
            }
        """.trimIndent()

        val client = fakeHttpClient(vlcResponseCode = 200, vlcBody = partialVlcJson)
        val vlcRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, vlcRepo)
        val profile = PcProfile(
            id = 1L,
            name = "Home PC",
            host = "192.168.1.40",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(vlcRepo.getStatus(profile))

        assertEquals(1, playbackRepo.vlcStatus.value.currentAudioTrackId)
        assertEquals(-1, playbackRepo.vlcStatus.value.currentSubtitleTrackId)

        // Select Stream 3 subtitle track
        recordedRequests.clear()
        playbackRepo.setSubtitleTrack(3)
        awaitCondition {
            recordedRequests.any {
                it.url.encodedPath == "/vlc/command" &&
                    it.url.queryParameter("command") == "subtitle_track"
            } &&
                recordedRequests.any { it.url.encodedPath == "/vlc/status" } &&
                playbackRepo.vlcStatus.value.currentSubtitleTrackId == 3
        }

        val subCmd = recordedRequests.first {
            it.url.encodedPath == "/vlc/command" && it.url.queryParameter("command") == "subtitle_track"
        }
        assertEquals("3", subCmd.url.queryParameter("val"))
        // Even after /vlc/status omitted subtitle_track for the same movie, selection must NOT revert to -1
        assertEquals(3, playbackRepo.vlcStatus.value.currentSubtitleTrackId)

        // Test subtitle scale preset, step, and reset
        recordedRequests.clear()
        playbackRepo.setSubtitleScale(150)
        awaitCondition {
            recordedRequests.any {
                it.url.encodedPath == "/vlc/command" && it.url.queryParameter("command") == "subtitle_scale"
            }
        }
        assertEquals(150, playbackRepo.vlcStatus.value.subtitleScalePercent)

        playbackRepo.stepSubtitleScale(10)
        awaitCondition {
            recordedRequests.any {
                it.url.encodedPath == "/vlc/command" &&
                    it.url.queryParameter("command") == "key" &&
                    it.url.queryParameter("val") == "subtitle-text-scale-up"
            }
        }
        assertEquals(160, playbackRepo.vlcStatus.value.subtitleScalePercent)

        playbackRepo.resetSubtitleScale()
        awaitCondition {
            recordedRequests.any {
                it.url.encodedPath == "/vlc/command" &&
                    it.url.queryParameter("command") == "key" &&
                    it.url.queryParameter("val") == "subtitle-text-scale-normal"
            }
        }
        assertEquals(100, playbackRepo.vlcStatus.value.subtitleScalePercent)
    }

    @Test
    fun companionRequests_omitVlcHeaders_andUseFallbackDeviceIdentity() = runBlocking {
        CompanionHttpHelper.setDefaultDeviceIdentity("dev-fallback-uuid", "Galaxy S24")
        val client = fakeHttpClient()
        val pcClient = PcCompanionClient(client = client, sseClient = client)
        val vlcClient = VlcClient(client = client, sseClient = client)

        val profile = PcProfile(
            id = 7L,
            name = "Media PC",
            host = "192.168.1.77",
            agentPort = 5000,
            vlcPort = 9090,
            vlcPassword = "secret-vlc-password",
            authToken = "agent-token",
            useHttps = false
        )

        pcClient.getSystemAudio(profile)
        pcClient.setSystemVolume(profile, 60)
        vlcClient.sendCommand(profile, "pl_pause")

        assertEquals(3, recordedRequests.size)
        recordedRequests.forEach { req ->
            assertNull("X-VLC-Port must not be sent from mobile", req.header("X-VLC-Port"))
            assertNull("X-VLC-Password must not be sent from mobile", req.header("X-VLC-Password"))
            assertEquals("dev-fallback-uuid", req.header("X-Device-Id"))
            assertEquals("Galaxy S24", req.header("X-Device-Name"))
        }

        val exportedQr = QrConnectionPayload.fromProfile(profile, role = "admin")
        assertEquals(0, exportedQr.vlcPort)
        assertFalse(exportedQr.toJson().contains("\"vlc_pwd\""))
        assertFalse(exportedQr.toJson().contains("\"token\""))
    }

    @Test
    fun heartbeat_skipsVlcStatusProbe_whenVlcEventStreamIsActive_andProbesOnManualRefresh() {
        runBlocking {
            val initialPc = PcProfile(
                id = 10L,
                name = "Cinema PC",
                host = "192.168.1.88",
                agentPort = 5000,
                vlcPort = 8080,
                authToken = "stream_tok",
                useHttps = false,
                isDefault = true
            )
            dao.insertProfile(PcProfileEntity.fromDomain(initialPc))
            prefsRepo.markProfilesInitialized()
            prefsRepo.setDemoModeExplicit(false)
        }

        val vlcPayload = """{"state":"playing","time":25,"length":200,"volume":256,"information":{"category":{"meta":{"title":"SSE Movie"}}}}"""
        val openStreams = CopyOnWriteArrayList<java.io.PipedOutputStream>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val path = req.url.encodedPath
                if (path == "/vlc/events" || path == "/events") {
                    val out = java.io.PipedOutputStream()
                    val inp = java.io.PipedInputStream(out)
                    openStreams.add(out)
                    val initialEvent = if (path == "/vlc/events") {
                        "data: $vlcPayload\n\n"
                    } else {
                        "data: {\"version\":1,\"event\":\"initial_state\",\"data\":{\"volume\":50,\"muted\":false}}\n\n"
                    }
                    out.write(initialEvent.toByteArray(Charsets.UTF_8))
                    out.flush()
                    val body = object : okhttp3.ResponseBody() {
                        override fun contentType() = "text/event-stream".toMediaType()
                        override fun contentLength() = -1L
                        override fun source() = inp.source().buffer()
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(body)
                        .build()
                } else {
                    val bodyStr = when {
                        path == "/status" -> """{"status":"online","hostname":"CINEMA","os":"windows","authenticated":true,"device_role":"admin","state_version":1}"""
                        path == "/clients" -> """{"clients":[]}"""
                        path == "/audio/status" -> """{"volume":50,"muted":false}"""
                        path == "/display/brightness" -> """{"supported":true,"brightness":70,"monitors":[]}"""
                        path.startsWith("/vlc/status") -> vlcPayload
                        else -> "{}"
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(bodyStr.toResponseBody("application/json".toMediaType()))
                        .build()
                }
            }
            .build()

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
            dao = dao,
            enablePeriodicUpdateChecks = false
        )

        try {
            awaitCondition {
                playbackRepo.isEventStreamActive() &&
                    viewModel.uiState.value.isCompanionOnline &&
                    viewModel.uiState.value.isVlcOnline
            }
            assertTrue("VLC SSE stream should be active", playbackRepo.isEventStreamActive())

            // Non-manual heartbeat refresh should probe /status but skip redundant /vlc/status
            recordedRequests.clear()
            viewModel.refreshConnectionStatus(isManual = false)
            awaitCondition { recordedRequests.any { it.url.encodedPath == "/status" } }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(100)
            assertFalse(
                "Heartbeat refresh must skip /vlc/status while VLC SSE stream is active",
                recordedRequests.any { it.url.encodedPath == "/vlc/status" }
            )

            // Manual refresh must still explicitly probe /vlc/status
            recordedRequests.clear()
            viewModel.refreshConnectionStatus(isManual = true)
            awaitCondition {
                recordedRequests.any { it.url.encodedPath == "/status" } &&
                    recordedRequests.any { it.url.encodedPath == "/vlc/status" }
            }
            assertTrue(recordedRequests.any { it.url.encodedPath == "/vlc/status" })
        } finally {
            openStreams.forEach { runCatching { it.close() } }
        }
    }

    @Test
    fun vlcClient_parsesMultiInstanceAndOrphanedHttpWarnings() {
        // 1. Live VLC 200 payload with multiple instances warning
        val client = VlcClient(
            client = OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val req = chain.request()
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(502)
                        .message("Bad Gateway")
                        .body(
                            """{"error":"2 VLC windows are open, but none is listening on HTTP port 8080.","vlc_instance_count":2,"vlc_port":8080,"vlc_instance_warning":"2 VLC windows are open, but none is listening on HTTP port 8080."}"""
                                .toResponseBody("application/json".toMediaType())
                        )
                        .build()
                }
                .build()
        )

        val liveMulti = VlcJsonParser.parseVlcStatusJson(
            """{"state":"playing","vlc_instance_count":2,"vlc_port":8080,"vlc_instance_warning":"2 VLC windows detected — controlling the first window."}"""
        )
        assertTrue(liveMulti.isConnected)
        assertEquals(2, liveMulti.vlcInstanceCount)
        assertEquals(8080, liveMulti.vlcPort)
        assertEquals("2 VLC windows detected — controlling the first window.", liveMulti.vlcInstanceWarning)
        assertFalse(liveMulti.isSseTransportError)

        // 2. SSE server-reported vlc_offline event preserves warning without flagging transport failure
        val offlineEvent = VlcJsonParser.parseVlcStatusJson(
            """{"state":"stopped","vlc_offline":true,"vlc_instance_count":2,"vlc_port":8080,"vlc_instance_warning":"2 VLC windows are open, but none is listening on HTTP port 8080."}"""
        )
        assertFalse(offlineEvent.isConnected)
        assertFalse(offlineEvent.isSseTransportError)
        assertEquals(2, offlineEvent.vlcInstanceCount)
        assertTrue(offlineEvent.vlcInstanceWarning!!.contains("2 VLC windows"))

        // 3. HTTP 502 /vlc/status extracts instance count and warning from JSON body
        val profile = PcProfile(id = 1L, name = "Desktop", host = "192.168.1.50", agentPort = 5000, useHttps = false)
        val polled = runBlocking { client.getStatus(profile) }
        assertFalse(polled.isConnected)
        assertEquals(2, polled.vlcInstanceCount)
        assertEquals(8080, polled.vlcPort)
        assertTrue(polled.vlcInstanceWarning!!.contains("none is listening on HTTP port 8080"))
    }

    @Test
    fun vlcClient_andRepository_handleEndActionRepeatLoopAndCancel() = runBlocking {
        val statusPayload = """
            {
              "state": "playing",
              "time": 120,
              "length": 600,
              "repeat": true,
              "loop": false,
              "end_action": {
                "armed": true,
                "action": "sleep",
                "mode": "after_track",
                "grace_seconds": 30,
                "countdown_remaining": 14,
                "warning": "Repeat One is enabled in VLC — the current track will loop instead of finishing."
              },
              "information": {"category": {"meta": {"title": "Night Movie"}}}
            }
        """.trimIndent()
        val armedResponse = """{"status":"armed","end_action":{"armed":true,"action":"sleep","mode":"after_track","grace_seconds":30,"countdown_remaining":null,"warning":"Repeat One warning"}}"""
        val cancelledResponse = """{"status":"cancelled","end_action":{"armed":false,"action":null,"mode":null,"grace_seconds":30,"countdown_remaining":null,"warning":""}}"""

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val body = when (req.url.encodedPath) {
                    "/vlc/status" -> statusPayload
                    "/vlc/end-action" -> armedResponse
                    "/vlc/end-action/cancel" -> cancelledResponse
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val vlcClient = VlcClient(client = client, sseClient = client)
        val parsed = VlcJsonParser.parseVlcStatusJson(statusPayload)
        assertTrue(parsed.repeatEnabled)
        assertFalse(parsed.loopEnabled)
        assertTrue(parsed.endAction.armed)
        assertEquals(PowerAction.SLEEP, parsed.endAction.action)
        assertEquals(VlcEndActionMode.AFTER_TRACK, parsed.endAction.mode)
        assertEquals(14, parsed.endAction.countdownSecondsRemaining)
        assertTrue(parsed.endAction.warning!!.contains("Repeat One"))

        val profile = PcProfile(
            id = 5L,
            name = "Bedroom PC",
            host = "192.168.1.90",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "admin_tok",
            useHttps = false
        )
        val mediaRepo = VlcMediaRepository(vlcClient)
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        playbackRepo.setDeviceIdentity("dev-99", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        recordedRequests.clear()
        playbackRepo.armEndAction(PowerAction.SLEEP, VlcEndActionMode.AFTER_TRACK)
        awaitCondition {
            recordedRequests.any { it.url.encodedPath == "/vlc/end-action" } &&
                playbackRepo.vlcStatus.value.endAction.armed
        }
        assertTrue(playbackRepo.vlcStatus.value.endAction.armed)
        assertEquals(PowerAction.SLEEP, playbackRepo.vlcStatus.value.endAction.action)
        assertEquals(VlcEndActionMode.AFTER_TRACK, playbackRepo.vlcStatus.value.endAction.mode)

        playbackRepo.cancelEndAction()
        awaitCondition {
            recordedRequests.any { it.url.encodedPath == "/vlc/end-action/cancel" } &&
                !playbackRepo.vlcStatus.value.endAction.armed
        }
        assertFalse(playbackRepo.vlcStatus.value.endAction.armed)
    }

    @Test
    fun vlcClient_parsesMediaBrowseJson_andVideoToolsStatusFields() {
        val client = fakeHttpClient()
        val vlcClient = VlcClient(client = client, sseClient = client)

        val statusJson = """
            {
              "state": "playing",
              "aspect_ratio": "16:9",
              "crop_ratio": "2.35:1",
              "vlc_installed": true
            }
        """.trimIndent()
        val parsed = VlcJsonParser.parseVlcStatusJson(statusJson)
        assertTrue(parsed.isConnected)
        assertEquals("16:9", parsed.aspectRatio)
        assertEquals("2.35:1", parsed.cropRatio)
        assertTrue(parsed.vlcInstalled)

        val offlineNotInstalled = VlcJsonParser.parseVlcStatusJson(
            """{"vlc_offline":true,"vlc_installed":false,"error":"VLC offline"}"""
        )
        assertFalse(offlineNotInstalled.isConnected)
        assertFalse(offlineNotInstalled.vlcInstalled)

        val browseJson = """
            {
              "current_folder": "D:/Movies",
              "root_folder": "D:/Movies",
              "parent_folder": null,
              "vlc_installed": true,
              "folders": [
                {"name": "Movies", "path": "D:/Movies"}
              ],
              "entries": [
                {"name": "Sci-Fi", "path": "D:/Movies/Sci-Fi", "entry_type": "dir", "media_kind": "dir", "size_bytes": 0, "extension": ""},
                {"name": "Interstellar.mkv", "path": "D:/Movies/Interstellar.mkv", "entry_type": "file", "media_kind": "video", "size_bytes": 4294967296, "extension": "mkv"},
                {"name": "Interstellar.srt", "path": "D:/Movies/Interstellar.srt", "entry_type": "file", "media_kind": "subtitle", "size_bytes": 4096, "extension": "srt"},
                {"name": "Soundtrack.flac", "path": "D:/Movies/Soundtrack.flac", "entry_type": "file", "media_kind": "audio", "size_bytes": 1048576, "extension": "flac"}
              ],
              "recent": [
                {"target": "https://streams.videolan.org/streams/mp4/sample.mp4", "name": "streams.videolan.org/streams/mp4/sample.mp4", "media_type": "stream", "played_at": 1700000.0},
                {"target": "D:/Movies/Interstellar.mkv", "name": "Interstellar.mkv", "media_type": "file", "played_at": 1699999.0}
              ]
            }
        """.trimIndent()
        val browse = VlcJsonParser.parseMediaBrowseJson(browseJson)
        assertEquals("D:/Movies", browse.currentFolder)
        assertNull(browse.parentFolder)
        assertEquals(1, browse.folders.size)
        assertEquals(4, browse.entries.size)
        assertTrue(browse.entries[0].isDirectory)
        assertEquals(VlcMediaKind.DIRECTORY, browse.entries[0].resolvedMediaKind)
        assertFalse(browse.entries[1].isDirectory)
        assertEquals(VlcMediaKind.VIDEO, browse.entries[1].resolvedMediaKind)
        assertEquals(VlcMediaKind.SUBTITLE, browse.entries[2].resolvedMediaKind)
        assertEquals(VlcMediaKind.AUDIO, browse.entries[3].resolvedMediaKind)
        assertEquals(4294967296L, browse.entries[1].sizeBytes)
        assertEquals(2, browse.recent.size)
        assertEquals("stream", browse.recent[0].mediaType)
    }

    @Test
    fun vlcPlaybackRepository_handlesLaunchBrowseStreamAspectAndCropCommands() = runBlocking {
        val openBodies = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val path = req.url.encodedPath
                if (path == "/vlc/open" && req.body != null) {
                    val buf = okio.Buffer()
                    req.body!!.writeTo(buf)
                    openBodies.add(buf.readUtf8())
                }
                val body = when (path) {
                    "/vlc/launch" -> """{"launched":true,"running":true,"vlc_installed":true,"vlc_port":8080}"""
                    "/vlc/media/browse" -> """{"current_folder":null,"folders":[{"name":"Videos","path":"C:/Videos"}],"entries":[],"recent":[],"vlc_installed":true}"""
                    "/vlc/open" -> """{"state":"playing","information":{"category":{"meta":{"title":"Opened Movie"}}}}"""
                    "/vlc/status" -> """{"state":"playing","vlc_installed":true,"aspect_ratio":"16:9","crop_ratio":"16:10"}"""
                    "/vlc/command" -> """{"state":"playing"}"""
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val vlcRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, vlcRepo)
        val profile = PcProfile(
            id = 21L,
            name = "HTPC",
            host = "192.168.1.44",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-21", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        var launchSuccess = false
        playbackRepo.launchVlc { ok, _ -> launchSuccess = ok }
        awaitCondition { launchSuccess && recordedRequests.any { it.url.encodedPath == "/vlc/launch" } }
        assertTrue(playbackRepo.vlcStatus.value.isConnected)

        playbackRepo.browseMedia(null)
        awaitCondition { playbackRepo.mediaBrowseResult.value.folders.isNotEmpty() }
        assertEquals("Videos", playbackRepo.mediaBrowseResult.value.folders.first().name)

        recordedRequests.clear()
        playbackRepo.setAspectRatio("16:9")
        awaitCondition { recordedRequests.any { it.url.queryParameter("command") == "aspectratio" } }
        playbackRepo.cycleCrop()
        awaitCondition {
            recordedRequests.any { it.url.queryParameter("command") == "key" && it.url.queryParameter("val") == "crop" }
        }
        var enqueued = false
        var openedStream = false
        playbackRepo.openMedia(path = "C:/Videos/movie.mkv", enqueue = true) { ok, _ -> enqueued = ok }
        awaitCondition { enqueued && openBodies.size == 1 }
        playbackRepo.openMedia(url = "rtsp://192.168.1.5:554/stream", enqueue = false) { ok, _ -> openedStream = ok }
        awaitCondition { openedStream && openBodies.size == 2 }

        val aspectCmd = recordedRequests.first { it.url.queryParameter("command") == "aspectratio" }
        assertEquals("16:9", aspectCmd.url.queryParameter("val"))
        val parsedOpenJsons = openBodies.map { JSONObject(it) }
        val openPathJson = parsedOpenJsons.first { it.has("path") }
        assertEquals("C:/Videos/movie.mkv", openPathJson.getString("path"))
        assertTrue(openPathJson.getBoolean("enqueue"))
        val openUrlJson = parsedOpenJsons.first { it.has("url") }
        assertEquals("rtsp://192.168.1.5:554/stream", openUrlJson.getString("url"))
        assertFalse(openUrlJson.getBoolean("enqueue"))
    }

    @Test
    fun vlcPlaybackRepository_loadSubtitleRequiresActiveMediaAndPostsSubtitleEndpoint() = runBlocking {
        val subtitleBodies = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val path = req.url.encodedPath
                if (path == "/vlc/subtitle/load" && req.body != null) {
                    val buf = okio.Buffer()
                    req.body!!.writeTo(buf)
                    subtitleBodies.add(buf.readUtf8())
                }
                val body = when (path) {
                    "/vlc/open" ->
                        """{"state":"playing","length":240,"subtitle_track":-1,"information":{"category":{"meta":{"title":"Dune","filename":"Dune.mkv"},"Stream 3":{"Type":"Subtitle","id":"3","Language":"English"}}}}"""
                    "/vlc/subtitle/load" ->
                        """{"state":"playing","length":240,"subtitle_track":4,"loaded_subtitle":"Dune.srt","loaded_subtitle_track_id":4,"information":{"category":{"meta":{"title":"Dune","filename":"Dune.mkv"},"Stream 3":{"Type":"Subtitle","id":"3","Language":"English","selected":"false"},"Stream 4":{"Type":"Subtitle","id":"4","Codec":"subt","selected":"true"}}}}"""
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val playbackRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client = client, sseClient = client)))
        val profile = PcProfile(id = 22L, name = "HTPC", host = "192.168.1.44", agentPort = 5000, authToken = "tok", useHttps = false)
        playbackRepo.setDeviceIdentity("dev-22", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        // With no media playing, loadSubtitle must fail immediately with an informative message and make no HTTP call
        var stoppedResult: Pair<Boolean, String>? = null
        playbackRepo.loadSubtitle("D:/Movies/Dune.srt") { ok, msg -> stoppedResult = ok to msg }
        assertEquals(false, stoppedResult?.first)
        assertTrue(stoppedResult?.second?.contains("no media playing", ignoreCase = true) == true)
        assertTrue(subtitleBodies.isEmpty())

        // Start playback (initially subtitle disabled), then load subtitle -> hits /vlc/subtitle/load and selects track 4 immediately
        playbackRepo.openMedia(path = "D:/Movies/Dune.mkv")
        awaitCondition { playbackRepo.vlcStatus.value.hasActiveMedia }
        assertEquals(-1, playbackRepo.vlcStatus.value.currentSubtitleTrackId)

        var loadedResult: Pair<Boolean, String>? = null
        playbackRepo.loadSubtitle("D:/Movies/Dune.srt") { ok, msg -> loadedResult = ok to msg }
        awaitCondition {
            loadedResult != null &&
                subtitleBodies.isNotEmpty() &&
                playbackRepo.vlcStatus.value.currentSubtitleTrackId == 4
        }
        assertEquals(true, loadedResult?.first)
        assertEquals("D:/Movies/Dune.srt", JSONObject(subtitleBodies.first()).getString("path"))
        val updated = playbackRepo.vlcStatus.value
        assertEquals("Dune.srt", updated.activeExternalSubtitle)
        assertEquals("Dune.srt", updated.activeSubtitleTrack?.name)
        assertTrue(updated.subtitleTracks.first { it.id == 4 }.isSelected)
        assertFalse(updated.subtitleTracks.first { it.id == 3 }.isSelected)

        // Subsequent SSE status with generic "subt" label keeps enriched "Dune.srt" track name while active
        val sseFollowUp = VlcJsonParser.parseVlcStatusJson(
            """{"state":"playing","length":240,"subtitle_track":4,"information":{"category":{"meta":{"title":"Dune","filename":"Dune.mkv"},"Stream 3":{"Type":"Subtitle","id":"3","Language":"English"},"Stream 4":{"Type":"Subtitle","id":"4","Codec":"subt"}}}}"""
        )
        playbackRepo.updateStatus(sseFollowUp)
        val merged = playbackRepo.vlcStatus.value
        assertEquals("Dune.srt", merged.activeExternalSubtitle)
        assertEquals("Dune.srt", merged.activeSubtitleTrack?.name)
        assertTrue(merged.matchesActiveSubtitle("Dune.srt"))

        // Switching subtitle track to -1 clears activeExternalSubtitle
        playbackRepo.setSubtitleTrack(-1)
        assertEquals("", playbackRepo.vlcStatus.value.activeExternalSubtitle)
        assertFalse(playbackRepo.vlcStatus.value.matchesActiveSubtitle("Dune.srt"))
    }

    @Test
    fun vlcClientAndRepository_resetAspectRatioAndCropAndCapRecentAtFour() = runBlocking {
        val removeBodies = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val path = req.url.encodedPath
                if (path == "/vlc/media/recent/remove" && req.body != null) {
                    val buf = okio.Buffer()
                    req.body!!.writeTo(buf)
                    removeBodies.add(buf.readUtf8())
                }
                val body = when (path) {
                    "/vlc/media/browse" -> """
                        {
                          "current_folder": null,
                          "folders": [],
                          "entries": [],
                          "recent": [
                            {"target": "https://ex.com/1.mp4", "name": "One", "media_type": "stream"},
                            {"target": "https://ex.com/2.mp4", "name": "Two", "media_type": "stream"},
                            {"target": "https://ex.com/3.mp4", "name": "Three", "media_type": "stream"},
                            {"target": "https://ex.com/4.mp4", "name": "Four", "media_type": "stream"},
                            {"target": "https://ex.com/5.mp4", "name": "Five", "media_type": "stream"}
                          ]
                        }
                    """.trimIndent()
                    "/vlc/media/recent/remove" -> if (removeBodies.lastOrNull()?.contains("\"clear_all\":true") == true) {
                        """{"status":"ok","recent":[]}"""
                    } else {
                        """{"status":"ok","recent":[{"target":"https://ex.com/1.mp4","name":"One","media_type":"stream"}]}"""
                    }
                    "/vlc/command" -> {
                        val cmd = req.url.queryParameter("command")
                        val value = req.url.queryParameter("val")
                        when (cmd) {
                            "aspectratio" -> """{"state":"playing","aspect_ratio":"${value ?: "default"}"}"""
                            "crop_reset" -> """{"state":"playing","crop_ratio":"Default"}"""
                            else -> """{"state":"playing"}"""
                        }
                    }
                    else -> """{"state":"playing"}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val vlcClient = VlcClient(client = client, sseClient = client)
        assertEquals("default", VlcJsonParser.parseVlcStatusJson("""{"state":"playing","aspect_ratio":""}""").aspectRatio)
        assertEquals("default", VlcJsonParser.parseVlcStatusJson("""{"state":"playing","aspect_ratio":"0:0"}""").aspectRatio)

        val mediaRepo = VlcMediaRepository(vlcClient)
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 31L,
            name = "DeskPC",
            host = "192.168.1.45",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-31", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        // Browse returns 5 items from server JSON, client caps at 4
        playbackRepo.browseMedia(null)
        awaitCondition { playbackRepo.mediaBrowseResult.value.recent.isNotEmpty() }
        assertEquals(4, playbackRepo.mediaBrowseResult.value.recent.size)
        assertEquals(listOf("One", "Two", "Three", "Four"), playbackRepo.mediaBrowseResult.value.recent.map { it.name })

        // Remove single recent item & clear all
        playbackRepo.removeRecentMedia("https://ex.com/2.mp4", "stream")
        awaitCondition { removeBodies.size == 1 && playbackRepo.mediaBrowseResult.value.recent.size == 1 }
        assertEquals("One", playbackRepo.mediaBrowseResult.value.recent.first().name)

        playbackRepo.clearRecentMedia()
        awaitCondition { removeBodies.size == 2 && playbackRepo.mediaBrowseResult.value.recent.isEmpty() }

        // Cycle aspect ratio from "1:1" wraps back to "default", and resetCrop sends command=crop_reset
        recordedRequests.clear()
        playbackRepo.setAspectRatio("1:1")
        awaitCondition { recordedRequests.any { it.url.queryParameter("command") == "aspectratio" && it.url.queryParameter("val") == "1:1" } }
        playbackRepo.cycleAspectRatio()
        awaitCondition { recordedRequests.any { it.url.queryParameter("command") == "aspectratio" && it.url.queryParameter("val") == "default" } }
        assertEquals("default", playbackRepo.vlcStatus.value.aspectRatio)

        playbackRepo.cycleCrop()
        awaitCondition { recordedRequests.any { it.url.queryParameter("command") == "key" && it.url.queryParameter("val") == "crop" } }
        playbackRepo.resetCrop()
        awaitCondition {
            recordedRequests.any { it.url.queryParameter("command") == "crop_reset" } &&
                playbackRepo.vlcStatus.value.cropRatio == "Default"
        }
        assertEquals("Default", playbackRepo.vlcStatus.value.cropRatio)

        val expectedCropCycle = listOf("16:10", "16:9", "4:3", "1.85:1", "2.21:1", "2.35:1", "2.39:1", "5:3", "5:4", "1:1", "Default")
        val observedCropCycle = expectedCropCycle.map {
            playbackRepo.cycleCrop()
            playbackRepo.vlcStatus.value.cropRatio
        }
        assertEquals(expectedCropCycle, observedCropCycle)
    }

    @Test
    fun vlcRepository_removePlaylistItemAndClearPlaylist_dispatchCommandsAndSyncState() = runBlocking {
        val currentItems = CopyOnWriteArrayList(
            listOf(
                """{"type":"leaf","id":"10","name":"Track One","duration":120,"uri":"file:///one.mkv","current":"current"}""",
                """{"type":"leaf","id":"20","name":"Track Two","duration":180,"uri":"file:///two.mkv"}"""
            )
        )
        var clearedOnServer = false
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val body = when (req.url.encodedPath) {
                    "/vlc/playlist" -> """{"type":"node","name":"Playlist","id":"1","children":[${currentItems.joinToString(",")}]}"""
                    "/vlc/command" -> {
                        val cmd = req.url.queryParameter("command")
                        if (cmd == "pl_delete") {
                            val id = req.url.queryParameter("id")
                            currentItems.removeIf { it.contains(""""id":"$id"""") }
                        } else if (cmd == "pl_empty") {
                            currentItems.clear()
                            clearedOnServer = true
                        }
                        if (clearedOnServer) {
                            """{"state":"stopped","title":"No Media Playing"}"""
                        } else {
                            """{"state":"playing","title":"Track One"}"""
                        }
                    }
                    else -> if (clearedOnServer) {
                        """{"state":"stopped","title":"No Media Playing"}"""
                    } else {
                        """{"state":"playing","title":"Track One"}"""
                    }
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val vlcClient = VlcClient(client = client, sseClient = client)
        val mediaRepo = VlcMediaRepository(vlcClient)
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 42L,
            name = "PlaylistPC",
            host = "192.168.1.46",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-42", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        playbackRepo.fetchPlaylist()
        awaitCondition { playbackRepo.playlist.value.size == 2 }

        playbackRepo.removePlaylistItem("20")
        awaitCondition {
            recordedRequests.any {
                it.url.queryParameter("command") == "pl_delete" &&
                    it.url.queryParameter("id") == "20"
            } && playbackRepo.playlist.value.size == 1
        }
        assertEquals(listOf("10"), playbackRepo.playlist.value.map { it.id })

        playbackRepo.clearPlaylist()
        awaitCondition {
            recordedRequests.any { it.url.queryParameter("command") == "pl_empty" } &&
                playbackRepo.playlist.value.isEmpty() &&
                playbackRepo.vlcStatus.value.state == PlaybackState.STOPPED
        }
    }

    @Test
    fun refreshConnectionStatus_manualTogglesIsManualRefreshing_whileBackgroundHeartbeatLeavesItFalse() = runBlocking {
        val initialPc = PcProfile(
            name = "RefreshPC",
            host = "192.168.1.55",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok_55",
            useHttps = false,
            isDefault = true
        )
        runBlocking {
            dao.insertProfile(PcProfileEntity.fromDomain(initialPc))
            prefsRepo.markProfilesInitialized()
            prefsRepo.setDemoModeExplicit(false)
        }

        val statusLatch = java.util.concurrent.CountDownLatch(1)
        var holdSecondStatus = false
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                if (path == "/status" && holdSecondStatus) {
                    statusLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)
                }
                val (contentType, body) = when (path) {
                    "/status" -> "application/json" to """{"status":"online","state_version":5,"device_role":"admin"}"""
                    "/vlc/status" -> "application/json" to """{"state":"stopped","title":"No Media Playing"}"""
                    "/events", "/vlc/events" -> "text/event-stream" to ""
                    else -> "application/json" to "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()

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
            dao = dao,
            enablePeriodicUpdateChecks = false
        )

        awaitCondition { viewModel.uiState.value.isCompanionOnline && !viewModel.uiState.value.isCheckingConnection }
        assertFalse(viewModel.uiState.value.isManualRefreshing)

        // Background heartbeat refresh must never trigger pull-to-refresh indicator
        holdSecondStatus = true
        try {
            viewModel.refreshConnectionStatus(isManual = false)
            assertFalse(viewModel.uiState.value.isManualRefreshing)
        } finally {
            statusLatch.countDown()
        }
        awaitCondition { !viewModel.uiState.value.isCheckingConnection }
        assertFalse(viewModel.uiState.value.isManualRefreshing)

        // Manual refresh toggles isManualRefreshing true while in-flight, then clears to false
        val manualLatch = java.util.concurrent.CountDownLatch(1)
        val manualClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/status") {
                    manualLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"status":"online","state_version":6,"device_role":"admin"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val manualMediaRepo = VlcMediaRepository(VlcClient(client = manualClient, sseClient = manualClient))
        val manualVm = LazyAssViewModel(
            application = app,
            prefsRepo = prefsRepo,
            systemRepo = PcSystemRepository(PcCompanionClient(client = manualClient, sseClient = manualClient)),
            vlcPlaybackRepo = VlcPlaybackRepository(app, manualMediaRepo),
            vlcMediaRepo = manualMediaRepo,
            hapticManager = HapticFeedbackManager(app),
            dao = dao,
            enablePeriodicUpdateChecks = false
        )
        try {
            awaitCondition { manualVm.uiState.value.selectedProfile != null }
            manualVm.refreshConnectionStatus(isManual = true)
            awaitCondition { manualVm.uiState.value.isManualRefreshing }
            assertTrue(manualVm.uiState.value.isManualRefreshing)
        } finally {
            manualLatch.countDown()
        }
        awaitCondition { !manualVm.uiState.value.isManualRefreshing }
        assertFalse(manualVm.uiState.value.isManualRefreshing)
    }

    @Test
    fun pcCompanionClient_parsesScheduledRestartFromStatusAndInitialSse_andCancelsCleanly() = runBlocking {
        val ssePayload = "data: {\"event\":\"initial_state\",\"version\":12,\"data\":{\"volume\":50,\"muted\":false,\"scheduled_power\":{\"action\":\"restart\",\"seconds_remaining\":885}}}\n\n"
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                val (contentType, body) = when (req.url.encodedPath) {
                    "/status" -> "application/json" to """{"status":"online","state_version":12,"device_role":"admin","scheduled_power":{"action":"restart","seconds_remaining":890}}"""
                    "/power/restart" -> "application/json" to """{"result":"restart initiated","delay":900,"status":"scheduled","state_version":13}"""
                    "/power/cancel" -> "application/json" to """{"result":"cancelled","state_version":14}"""
                    "/events" -> "text/event-stream" to ssePayload
                    else -> "application/json" to "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()

        val pcClient = PcCompanionClient(client = client, sseClient = client)
        val profile = PcProfile(id = 1L, name = "Studio PC", host = "192.168.1.50", agentPort = 5000)

        val status = pcClient.checkStatus(profile)
        assertTrue(status.isOnline)
        assertEquals(PowerAction.RESTART, status.scheduledPowerAction)
        assertEquals(890, status.scheduledPowerSecondsRemaining)

        val initialEvent = withTimeout(5_000L) { pcClient.streamSystemEvents(profile).first() }
        assertEquals("initial_state", initialEvent.event)
        assertEquals("restart", initialEvent.powerAction)
        assertEquals(885, initialEvent.powerDelaySeconds)

        val execResult = pcClient.executePowerAction(profile, PowerAction.RESTART, delaySeconds = 900)
        assertTrue(execResult.isSuccess)
        assertEquals("Restart scheduled in 15m", execResult.getOrNull())
        val restartReq = recordedRequests.last { it.url.encodedPath == "/power/restart" }
        val sink = okio.Buffer()
        restartReq.body!!.writeTo(sink)
        assertEquals(900, JSONObject(sink.readUtf8()).getInt("delay"))

        val cancelResult = pcClient.cancelScheduledShutdown(profile, PowerAction.RESTART)
        assertTrue(cancelResult.isSuccess)
        assertEquals("Scheduled restart cancelled", cancelResult.getOrNull())
    }

    @Test
    fun vlcPlaybackRepository_resetsSubtitleScaleTo100OnDisconnect() {
        val client = fakeHttpClient()
        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)

        playbackRepo.updateStatus(
            satti.ibraheem.model.VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                subtitleScalePercent = 175,
                hasReportedSubtitleScale = true
            )
        )
        assertEquals(175, playbackRepo.vlcStatus.value.subtitleScalePercent)
        assertTrue(playbackRepo.vlcStatus.value.hasReportedSubtitleScale)

        // Subsequent connected poll without reported scale keeps 175%
        playbackRepo.updateStatus(
            satti.ibraheem.model.VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                subtitleScalePercent = 100,
                hasReportedSubtitleScale = false
            )
        )
        assertEquals(175, playbackRepo.vlcStatus.value.subtitleScalePercent)

        // Disconnect resets tracked scale back to 100%
        playbackRepo.updateStatus(
            satti.ibraheem.model.VlcStatus(isConnected = false)
        )
        assertEquals(100, playbackRepo.vlcStatus.value.subtitleScalePercent)
        assertFalse(playbackRepo.vlcStatus.value.hasReportedSubtitleScale)

        // Reconnect without reported scale starts cleanly at 100%
        playbackRepo.updateStatus(
            satti.ibraheem.model.VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                hasReportedSubtitleScale = false
            )
        )
        assertEquals(100, playbackRepo.vlcStatus.value.subtitleScalePercent)
    }

    @Test
    fun pcCompanionClient_parsesServerVersionAndApiVersionFromStatus() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"status":"online","server_version":"1.0.4","api_version":1,"state_version":3,"update_available":{"version":"1.0.5","channel":"stable","release_notes":"Bug fixes","min_android_version_code":5,"url":"https://example.com/release"}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val pcClient = PcCompanionClient(client = client, sseClient = client)
        val status = pcClient.checkStatus(
            PcProfile(id = 1L, name = "Studio PC", host = "192.168.1.50", agentPort = 5000)
        )

        assertTrue(status.isOnline)
        assertEquals("1.0.4", status.serverVersion)
        assertEquals(1, status.apiVersion)
        assertNotNull(status.availableUpdate)
        assertEquals("1.0.5", status.availableUpdate!!.version)
        assertEquals("stable", status.availableUpdate!!.channel)
        assertEquals("Bug fixes", status.availableUpdate!!.releaseNotes)
        assertEquals(5, status.availableUpdate!!.minAndroidVersionCode)
    }

    @Test
    fun connectionCoordinator_refreshStatusWithoutScheduledPower_clearsStaleTimer() {
        val profile = PcProfile(
            id = 1L,
            name = "Theater PC",
            host = "192.168.1.99",
            agentPort = 5000,
            vlcPort = 8080,
            isDefault = true,
            useHttps = false
        )
        runBlocking { dao.insertProfile(satti.ibraheem.data.PcProfileEntity.fromDomainEncrypted(profile)) }

        val remoteHasTimer = java.util.concurrent.atomic.AtomicBoolean(true)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val path = req.url.encodedPath
                val body = when {
                    path == "/status" -> if (remoteHasTimer.get()) {
                        """{"status":"online","device_role":"admin","state_version":5,"scheduled_power":{"action":"shutdown","seconds_remaining":900}}"""
                    } else {
                        """{"status":"online","device_role":"admin","state_version":6}"""
                    }
                    path == "/clients" -> """{"clients":[]}"""
                    path == "/audio/status" -> """{"volume":50,"muted":false}"""
                    path == "/display/brightness" -> """{"supported":true,"brightness":80,"monitors":[]}"""
                    else -> "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val vlcMediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, vlcMediaRepo)
        val systemRepo = PcSystemRepository(PcCompanionClient(client = client, sseClient = client))
        val scheduleRepo = satti.ibraheem.data.PowerScheduleRepository(app, systemRepo)

        val viewModel = LazyAssViewModel(
            application = app,
            prefsRepo = prefsRepo,
            systemRepo = systemRepo,
            vlcPlaybackRepo = playbackRepo,
            vlcMediaRepo = vlcMediaRepo,
            hapticManager = HapticFeedbackManager(app),
            dao = dao,
            powerScheduleRepo = scheduleRepo,
            enablePeriodicUpdateChecks = false
        )

        awaitCondition { viewModel.uiState.value.scheduledShutdownSecondsRemaining != null }
        assertEquals(PowerAction.SHUTDOWN, viewModel.uiState.value.scheduledPowerAction)

        remoteHasTimer.set(false)
        viewModel.refreshConnectionStatus(isManual = true)
        awaitCondition { viewModel.uiState.value.scheduledShutdownSecondsRemaining == null }
        assertNull(viewModel.uiState.value.scheduledShutdownSecondsRemaining)
    }

    @Test
    fun vlcPlaybackRepository_openMediaAndPlayPlaylistItem_resetPlaybackRateTo1x() = runBlocking {
        // 1. Simulated mode: openMedia and playPlaylistItem reset custom/0.67x playbackRate to 1.0f
        val simRepo = VlcPlaybackRepository(app)
        simRepo.setActiveProfile(satti.ibraheem.data.DemoSimulationDefaults.demoProfile, simulated = true)
        simRepo.setPlaybackRate(0.67f)
        assertEquals(0.67f, simRepo.vlcStatus.value.playbackRate)

        simRepo.openMedia(path = "/Simulated/Series/Planet Earth II - S01E02.mp4", enqueue = false)
        assertEquals(1.0f, simRepo.vlcStatus.value.playbackRate)

        simRepo.setPlaybackRate(0.67f)
        assertEquals(0.67f, simRepo.vlcStatus.value.playbackRate)
        simRepo.playPlaylistItem("2")
        assertEquals(1.0f, simRepo.vlcStatus.value.playbackRate)

        // 2. Real mode: opening media clears rate cooldown AND discards a delayed stale /vlc/command rate=0.67 response
        val commandEntered = java.util.concurrent.CountDownLatch(1)
        val releaseCommand = java.util.concurrent.CountDownLatch(1)
        val commandFinished = java.util.concurrent.atomic.AtomicBoolean(false)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body = when (req.url.encodedPath) {
                    "/vlc/open" ->
                        """{"state":"playing","time":1,"length":600,"rate":1.0,"information":{"category":{"meta":{"filename":"NewEp.mkv"}}}}"""
                    "/vlc/command" -> {
                        commandEntered.countDown()
                        releaseCommand.await(5, java.util.concurrent.TimeUnit.SECONDS)
                        """{"state":"playing","time":1,"length":600,"rate":0.67,"information":{"category":{"meta":{"filename":"NewEp.mkv"}}}}"""
                    }
                    else -> "{}"
                }
                if (req.url.encodedPath == "/vlc/command") {
                    commandFinished.set(true)
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        val realRepo = VlcPlaybackRepository(app, VlcMediaRepository(VlcClient(client = client, sseClient = client)))
        val profile = PcProfile(id = 31L, name = "Living Room", host = "192.168.1.45", agentPort = 5000, authToken = "tok", useHttps = false)
        realRepo.setDeviceIdentity("dev-31", "Pixel")
        realRepo.setActiveProfile(profile, simulated = false)
        realRepo.updateStatus(
            satti.ibraheem.model.VlcStatus(
                isConnected = true,
                state = satti.ibraheem.model.PlaybackState.PLAYING,
                title = "NewEp.mkv",
                filename = "NewEp.mkv",
                lengthSeconds = 600L,
                playbackRate = 1.0f
            )
        )
        try {
            realRepo.setPlaybackRate(0.67f)
            assertEquals(0.67f, realRepo.vlcStatus.value.playbackRate)
            awaitCondition { commandEntered.count == 0L }

            var opened = false
            realRepo.openMedia(path = "D:/Shows/NewEp.mkv") { ok, _ -> opened = ok }
            awaitCondition { opened && realRepo.vlcStatus.value.playbackRate == 1.0f }

            // Release the older /vlc/command (rate=0.67) AFTER /vlc/open already reset rate to 1.0f
            releaseCommand.countDown()
            awaitCondition { commandFinished.get() }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(1.0f, realRepo.vlcStatus.value.playbackRate)
        } finally {
            releaseCommand.countDown()
        }
    }
}
