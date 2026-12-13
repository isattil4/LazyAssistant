package satti.ibraheem

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import org.junit.Assert.assertNotEquals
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
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.data.VlcSimulationController
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRepeatMode
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcArtworkRepository
import satti.ibraheem.network.VlcClient
import satti.ibraheem.service.VlcMediaNotificationManager
import satti.ibraheem.ui.actions.SettingsActions
import satti.ibraheem.ui.components.ProfileEditDialog
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.QrShareDialog
import satti.ibraheem.ui.components.SettingsDialog
import satti.ibraheem.ui.screens.GuideScreen
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcTrackArtworkCard
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.RemoteVolumeKeyAction
import satti.ibraheem.util.RemoteVolumeKeyHandler
import satti.ibraheem.viewmodel.LazyAssUiState
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaArtworkAndControlsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        VlcMediaNotificationManager.cancelNotification(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun awaitCondition(maxWaitMs: Long = 4000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun vlcClient_parsesRandomShuffle_artworkUrl_andComputesArtworkMediaKey() {
        val client = VlcClient(client = OkHttpClient(), sseClient = OkHttpClient())
        val raw = """
            {
              "state": "playing",
              "time": 12,
              "length": 300,
              "random": true,
              "repeat": false,
              "loop": true,
              "artwork_url": "file:///C:/Covers/interstellar.jpg",
              "information": {
                "category": {
                  "meta": {
                    "title": "Cornfield Chase",
                    "artist": "Hans Zimmer",
                    "album": "Interstellar",
                    "filename": "cornfield.flac"
                  }
                }
              }
            }
        """.trimIndent()

        val status = satti.ibraheem.network.VlcJsonParser.parseVlcStatusJson(raw)
        assertTrue(status.shuffleEnabled)
        assertFalse(status.repeatEnabled)
        assertTrue(status.loopEnabled)
        assertEquals("file:///C:/Covers/interstellar.jpg", status.artworkUrl)
        assertTrue(status.artworkMediaKey.contains("Cornfield Chase"))

        val stopped = status.copy(state = PlaybackState.STOPPED)
        assertEquals("", stopped.artworkMediaKey)
    }

    @Test
    fun vlcPlaybackRepository_cyclesRepeatModeAndShuffle_stepsVolume_andUpdatesWarnings() = runBlocking {
        val recordedCommands = CopyOnWriteArrayList<String>()
        var serverRandom = false
        var serverRepeat = false
        var serverLoop = false
        var serverVolume = 256
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/vlc/command") {
                    val cmd = req.url.queryParameter("command").orEmpty()
                    recordedCommands.add(cmd)
                    when (cmd) {
                        "pl_random" -> serverRandom = !serverRandom
                        "pl_repeat" -> serverRepeat = !serverRepeat
                        "pl_loop" -> serverLoop = !serverLoop
                        "volume" -> serverVolume = req.url.queryParameter("val")?.toIntOrNull() ?: serverVolume
                    }
                }
                val jsonBody = """
                    {
                      "state":"playing",
                      "volume":$serverVolume,
                      "random":$serverRandom,
                      "repeat":$serverRepeat,
                      "loop":$serverLoop
                    }
                """.trimIndent()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 42L,
            name = "HTPC",
            host = "192.168.1.42",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-42", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                volumePercent = 197,
                endAction = VlcEndActionState(
                    armed = true,
                    action = PowerAction.SLEEP,
                    mode = VlcEndActionMode.AFTER_TRACK
                )
            )
        )

        playbackRepo.stepVolume(5)
        assertEquals(200, playbackRepo.vlcStatus.value.volumePercent)
        playbackRepo.stepVolume(-5)
        assertEquals(195, playbackRepo.vlcStatus.value.volumePercent)

        playbackRepo.toggleShuffle()
        assertTrue(playbackRepo.vlcStatus.value.shuffleEnabled)

        // Cycle 1: Off -> Loop Queue
        assertEquals(VlcRepeatMode.OFF, playbackRepo.vlcStatus.value.repeatMode)
        playbackRepo.cycleRepeatMode()
        assertEquals(VlcRepeatMode.LOOP_QUEUE, playbackRepo.vlcStatus.value.repeatMode)
        assertTrue(playbackRepo.vlcStatus.value.loopEnabled)
        assertFalse(playbackRepo.vlcStatus.value.repeatEnabled)

        // Cycle 2: Loop Queue -> Loop One (turns off loop and enables repeat)
        playbackRepo.cycleRepeatMode()
        assertEquals(VlcRepeatMode.LOOP_ONE, playbackRepo.vlcStatus.value.repeatMode)
        assertFalse(playbackRepo.vlcStatus.value.loopEnabled)
        assertTrue(playbackRepo.vlcStatus.value.repeatEnabled)
        assertNotNull(playbackRepo.vlcStatus.value.endAction.warning)
        assertTrue(playbackRepo.vlcStatus.value.endAction.warning!!.contains("Repeat One"))

        // Cycle 3: Loop One -> Off
        playbackRepo.cycleRepeatMode()
        assertEquals(VlcRepeatMode.OFF, playbackRepo.vlcStatus.value.repeatMode)
        assertFalse(playbackRepo.vlcStatus.value.loopEnabled)
        assertFalse(playbackRepo.vlcStatus.value.repeatEnabled)
        assertNull(playbackRepo.vlcStatus.value.endAction.warning)

        awaitCondition {
            recordedCommands == listOf(
                "volume",
                "pl_random",
                "pl_loop",
                "pl_loop",
                "pl_repeat",
                "pl_repeat"
            )
        }
        assertEquals(195, playbackRepo.vlcStatus.value.volumePercent)
        assertTrue(serverRandom)
        assertFalse(serverLoop)
        assertFalse(serverRepeat)
    }

    @Test
    fun cycleRepeatMode_loopQueueToLoopOne_ignoresStaleIntermediateRepeatOffSnapshot() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val recordedCommands = CopyOnWriteArrayList<String>()
        var serverRepeat = false
        var serverLoop = true
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/vlc/command") {
                    val cmd = req.url.queryParameter("command").orEmpty()
                    recordedCommands.add(cmd)
                    when (cmd) {
                        "pl_repeat" -> serverRepeat = !serverRepeat
                        "pl_loop" -> serverLoop = !serverLoop
                    }
                }
                val jsonBody = """{"state":"playing","random":false,"repeat":$serverRepeat,"loop":$serverLoop}"""
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 43L,
            name = "HTPC",
            host = "192.168.1.43",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-43", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                loopEnabled = true,
                repeatEnabled = false
            )
        )
        assertEquals(VlcRepeatMode.LOOP_QUEUE, playbackRepo.vlcStatus.value.repeatMode)

        playbackRepo.cycleRepeatMode()
        assertEquals(VlcRepeatMode.LOOP_ONE, playbackRepo.vlcStatus.value.repeatMode)
        awaitCondition { recordedCommands == listOf("pl_loop", "pl_repeat") }

        // Simulate stale SSE snapshot emitted right after pl_loop (loop=false, repeat=false -> OFF)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                loopEnabled = false,
                repeatEnabled = false
            )
        )
        assertEquals(VlcRepeatMode.LOOP_ONE, playbackRepo.vlcStatus.value.repeatMode)
        assertTrue(playbackRepo.vlcStatus.value.repeatEnabled)
        assertFalse(playbackRepo.vlcStatus.value.loopEnabled)

        // Final SSE snapshot from pl_repeat arrives and settles cleanly
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                loopEnabled = false,
                repeatEnabled = true
            )
        )
        assertEquals(VlcRepeatMode.LOOP_ONE, playbackRepo.vlcStatus.value.repeatMode)
    }

    @Test
    fun startStream_loopQueueToLoopOne_neverEmitsUnmergedRepeatOffToOnStatusCallback() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val emittedModes = CopyOnWriteArrayList<VlcRepeatMode>()
        val ssePayload = buildString {
            append("""data: {"state":"playing","title":"Movie","random":false,"repeat":false,"loop":false}""").append("\n\n")
            append("""data: {"state":"playing","title":"Movie","random":false,"repeat":true,"loop":false}""").append("\n\n")
        }
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val (mediaType, bodyText) = when (req.url.encodedPath) {
                    "/vlc/events" -> "text/event-stream".toMediaType() to ssePayload
                    else -> "application/json".toMediaType() to """{"state":"playing","title":"Movie","random":false,"repeat":true,"loop":false}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(bodyText.toResponseBody(mediaType))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 44L,
            name = "HTPC",
            host = "192.168.1.44",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-44", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                loopEnabled = true,
                repeatEnabled = false
            )
        )

        playbackRepo.cycleRepeatMode()
        assertEquals(VlcRepeatMode.LOOP_ONE, playbackRepo.vlcStatus.value.repeatMode)

        playbackRepo.startStream(
            profile = profile,
            onStatus = { status -> emittedModes.add(status.repeatMode) },
            onError = {}
        )
        awaitCondition { emittedModes.size >= 2 }
        playbackRepo.stopStream()

        assertTrue(emittedModes.all { it == VlcRepeatMode.LOOP_ONE })
        assertEquals(VlcRepeatMode.LOOP_ONE, playbackRepo.vlcStatus.value.repeatMode)
    }

    @Test
    fun vlcVolume_roundTripsAllPercentages_withoutDrift_andCoalescesRapidSteps() = runBlocking {
        // Every integer 0..200 must survive percent -> raw(0..512) -> percent with zero 1% drift
        for (percent in 0..200) {
            val raw = VlcStatus.percentToRawVolume(percent)
            val parsedBack = VlcStatus.rawVolumeToPercent(raw)
            assertEquals("Round-trip mismatch at $percent% (raw=$raw)", percent, parsedBack)
        }

        val recordedVolumeVals = CopyOnWriteArrayList<Int>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val valInt = req.url.queryParameter("val")?.toIntOrNull() ?: 256
                if (req.url.encodedPath == "/vlc/command" && req.url.queryParameter("command") == "volume") {
                    recordedVolumeVals.add(valInt)
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"state":"playing","volume":$valInt}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 43L,
            name = "HTPC",
            host = "192.168.1.43",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-43", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                volume = 256,
                volumePercent = 100
            )
        )

        // Rapid +5%, +5%, -5% -> settles at 105% with only 1 coalesced HTTP call (raw 269 -> 105%)
        playbackRepo.stepVolume(5)
        playbackRepo.stepVolume(5)
        playbackRepo.stepVolume(-5)
        assertEquals(105, playbackRepo.vlcStatus.value.volumePercent)

        // Stale SSE snapshot while pending must NOT revert optimistic 105% back to 100%
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                volume = 256,
                volumePercent = 100
            )
        )
        assertEquals(105, playbackRepo.vlcStatus.value.volumePercent)

        awaitCondition { recordedVolumeVals.size == 1 }
        assertEquals(listOf(269), recordedVolumeVals.toList())
        assertEquals(105, playbackRepo.vlcStatus.value.volumePercent)

        // Step down -5% back to 100%, then -1% (99%) -> must stay 99% (never 98%)
        playbackRepo.stepVolume(-5)
        awaitCondition { recordedVolumeVals.size == 2 }
        assertEquals(100, playbackRepo.vlcStatus.value.volumePercent)

        playbackRepo.stepVolume(-1)
        awaitCondition { recordedVolumeVals.size == 3 }
        assertEquals(99, playbackRepo.vlcStatus.value.volumePercent)

        // Step up +10% from 100% -> 110% (never 109%)
        playbackRepo.setVolume(100)
        awaitCondition { recordedVolumeVals.size == 4 }
        playbackRepo.stepVolume(10)
        awaitCondition { recordedVolumeVals.size == 5 }
        assertEquals(110, playbackRepo.vlcStatus.value.volumePercent)
    }

    @Test
    fun vlcSimulationController_repeatsCurrentTrackOnFinish_andShufflesNextTrack() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            var status = DemoSimulationDefaults.videoDemoStatus().copy(
                shuffleEnabled = true,
                repeatEnabled = true,
                timeSeconds = 120,
                positionPercent = 0.5f
            )
            var playlist = listOf(
                VlcPlaylistItem(id = "1", name = "Track 1", durationSeconds = 200, isCurrent = true),
                VlcPlaylistItem(id = "2", name = "Track 2", durationSeconds = 240, isCurrent = false),
                VlcPlaylistItem(id = "3", name = "Track 3", durationSeconds = 180, isCurrent = false)
            )
            var browse = VlcMediaBrowseResult()

            val controller = VlcSimulationController(
                scope = scope,
                currentStatus = { status },
                currentPlaylist = { playlist },
                currentBrowse = { browse },
                applyStatus = { status = it },
                applyPlaylist = { playlist = it },
                applyBrowseResult = { browse = it },
                syncEndActionNotification = {},
                clearNotification = {},
                refreshTicker = {},
                refreshMediaNotification = {}
            )

            // Repeat One restarts track from 0s instead of advancing
            controller.onSimulatedPlaybackFinished()
            assertEquals(0L, status.timeSeconds)
            assertEquals(0f, status.positionPercent)
            assertEquals(PlaybackState.PLAYING, status.state)

            // Shuffle picks a track other than current ("1") while preserving shuffle/repeat flags
            controller.nextTrack()
            val newCurrent = playlist.first { it.isCurrent }
            assertNotEquals("1", newCurrent.id)
            assertTrue(status.shuffleEnabled)
            assertTrue(status.repeatEnabled)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun vlcArtworkRepository_downloadsDownsamplesCaches_handles404NegativeTtl_andDemoArt() = runBlocking {
        val sourceBitmap = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        val pngBytes = ByteArrayOutputStream().use { out ->
            sourceBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }

        val artRequests = AtomicInteger(0)
        var returnNotFound = false

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/vlc/art") {
                    artRequests.incrementAndGet()
                    if (returnNotFound) {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(404)
                            .message("Not Found")
                            .body("".toResponseBody("text/plain".toMediaType()))
                            .build()
                    } else {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(pngBytes.toResponseBody("image/png".toMediaType()))
                            .build()
                    }
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
            .build()

        val repo = VlcArtworkRepository(client)
        val profile = PcProfile(id = 1L, name = "PC", host = "192.168.1.10", agentPort = 5000, useHttps = false)
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "4K Artwork Track",
            artworkUrl = "file:///movie.png"
        )

        val loaded = repo.loadArtwork(profile, status, isSimulatedMode = false)
        assertNotNull(loaded)
        assertTrue(loaded!!.width <= VlcArtworkRepository.MAX_ARTWORK_DIM_PX)
        assertTrue(loaded.height <= VlcArtworkRepository.MAX_ARTWORK_DIM_PX)
        assertEquals(1, artRequests.get())

        // Second call hits LRU memory cache without another network request
        val cached = repo.loadArtwork(profile, status, isSimulatedMode = false)
        assertNotNull(cached)
        assertEquals(1, artRequests.get())

        // 404 negative cache suppresses immediate retries for same key
        returnNotFound = true
        val missingStatus = status.copy(title = "No Cover Track", artworkUrl = "")
        assertNull(repo.loadArtwork(profile, missingStatus, isSimulatedMode = false))
        assertEquals(2, artRequests.get())
        assertNull(repo.loadArtwork(profile, missingStatus, isSimulatedMode = false))
        assertEquals(2, artRequests.get())

        // Demo mode renders procedural artwork offline
        val demoStatus = DemoSimulationDefaults.videoDemoStatus()
        val demoArt = repo.loadArtwork(null, demoStatus, isSimulatedMode = true)
        assertNotNull(demoArt)
        assertEquals(256, demoArt!!.width)
    }

    @Test
    fun vlcMediaNotificationManager_attachesArtworkToNotification() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val artwork = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Interstellar",
            artist = "Hans Zimmer",
            album = "OST",
            lengthSeconds = 240,
            timeSeconds = 30
        )

        VlcMediaNotificationManager.updateNotification(
            context = app,
            vlcStatus = status,
            profile = PcProfile(id = 1L, name = "Home PC", host = "192.168.1.5"),
            seekSeconds = 10,
            artwork = artwork
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val posted = Shadows.shadowOf(nm).allNotifications
        assertTrue("Expected VLC media notification to be posted", posted.isNotEmpty())
        val notif = posted.last()
        assertEquals("Interstellar", notif.extras.getString(Notification.EXTRA_TITLE))
        assertNotNull(notif.getLargeIcon())
    }

    @Test
    fun remoteVolumeKeyHandler_andPreferences_routeDashboardAndVlcAndPersistSetting() = runBlocking {
        // Non-volume key passes through
        assertEquals(
            RemoteVolumeKeyAction.PASS_THROUGH,
            RemoteVolumeKeyHandler.evaluate(
                keyCode = KeyEvent.KEYCODE_BACK,
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                isEnabled = true,
                currentTabName = "DASHBOARD",
                hasBlockingOverlay = false,
                hasActiveTarget = true
            ).action
        )

        // Disabled setting passes through
        assertFalse(
            RemoteVolumeKeyHandler.evaluate(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                isEnabled = false,
                currentTabName = "DASHBOARD",
                hasBlockingOverlay = false,
                hasActiveTarget = true
            ).consumeEvent
        )

        // Dashboard routes +5/-5 to system master volume
        val sysUp = RemoteVolumeKeyHandler.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_UP,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "DASHBOARD",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertEquals(RemoteVolumeKeyAction.STEP_SYSTEM_UP, sysUp.action)
        assertEquals(5, sysUp.deltaPercent)
        assertTrue(sysUp.consumeEvent)

        // VLC tab routes -5 to VLC volume and throttles odd repeatCount
        val vlcDown = RemoteVolumeKeyHandler.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "VLC",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertEquals(RemoteVolumeKeyAction.STEP_VLC_DOWN, vlcDown.action)
        assertEquals(-5, vlcDown.deltaPercent)

        val oddRepeat = RemoteVolumeKeyHandler.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 1,
            isEnabled = true,
            currentTabName = "VLC",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertEquals(RemoteVolumeKeyAction.CONSUME_ONLY, oddRepeat.action)
        assertTrue(oddRepeat.consumeEvent)

        // ACTION_UP is consumed cleanly so Android doesn't beep
        assertEquals(
            RemoteVolumeKeyAction.CONSUME_ONLY,
            RemoteVolumeKeyHandler.evaluate(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_UP,
                repeatCount = 0,
                isEnabled = true,
                currentTabName = "VLC",
                hasBlockingOverlay = false,
                hasActiveTarget = true
            ).action
        )

        // Guide tab & modal overlays pass volume keys back to Android
        assertEquals(
            RemoteVolumeKeyAction.PASS_THROUGH,
            RemoteVolumeKeyHandler.evaluate(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                isEnabled = true,
                currentTabName = "GUIDE",
                hasBlockingOverlay = false,
                hasActiveTarget = true
            ).action
        )
        assertEquals(
            RemoteVolumeKeyAction.PASS_THROUGH,
            RemoteVolumeKeyHandler.evaluate(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_DOWN,
                repeatCount = 0,
                isEnabled = true,
                currentTabName = "VLC",
                hasBlockingOverlay = true,
                hasActiveTarget = true
            ).action
        )

        // Preference persistence
        val prefs = LazyAssPreferencesRepository.getInstance(app)
        prefs.setVolumeKeysControlRemote(true)
        assertTrue(prefs.getSettings().volumeKeysControlRemote)
        prefs.setVolumeKeysControlRemote(false)
        assertFalse(prefs.getSettings().volumeKeysControlRemote)
    }

    @Test
    fun remoteVolumeKeySession_vibratesOnlyAtStartAndEndOfHold_notDuringRepeats() {
        val session = satti.ibraheem.util.RemoteVolumeKeySession()

        // 1. Holding Volume Up on VLC tab: start vibrates, all repeats stay silent, release vibrates once
        val downStart = session.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_UP,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "VLC",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertEquals(RemoteVolumeKeyAction.STEP_VLC_UP, downStart.action)
        assertTrue(downStart.triggerHaptic)

        for (repeat in 1..6) {
            val repeatDecision = session.evaluate(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_DOWN,
                repeatCount = repeat,
                isEnabled = true,
                currentTabName = "VLC",
                hasBlockingOverlay = false,
                hasActiveTarget = true
            )
            assertFalse("Repeat $repeat must not vibrate", repeatDecision.triggerHaptic)
        }

        val releaseEnd = session.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_UP,
            action = KeyEvent.ACTION_UP,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "VLC",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertEquals(RemoteVolumeKeyAction.CONSUME_ONLY, releaseEnd.action)
        assertTrue(releaseEnd.triggerHaptic)

        // 2. Single short tap (no repeats): vibrates only at press start, not again on quick release
        val tapDown = session.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            action = KeyEvent.ACTION_DOWN,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "DASHBOARD",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertEquals(RemoteVolumeKeyAction.STEP_SYSTEM_DOWN, tapDown.action)
        assertTrue(tapDown.triggerHaptic)

        val tapUp = session.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
            action = KeyEvent.ACTION_UP,
            repeatCount = 0,
            isEnabled = true,
            currentTabName = "DASHBOARD",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertEquals(RemoteVolumeKeyAction.CONSUME_ONLY, tapUp.action)
        assertFalse(tapUp.triggerHaptic)

        // 3. Canceled key hold does not fire end vibration
        session.evaluate(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 0, 0, true, "VLC", false, true)
        session.evaluate(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.ACTION_DOWN, 2, 0, true, "VLC", false, true)
        val canceledUp = session.evaluate(
            keyCode = KeyEvent.KEYCODE_VOLUME_UP,
            action = KeyEvent.ACTION_UP,
            repeatCount = 0,
            flags = KeyEvent.FLAG_CANCELED,
            isEnabled = true,
            currentTabName = "VLC",
            hasBlockingOverlay = false,
            hasActiveTarget = true
        )
        assertFalse(canceledUp.triggerHaptic)
    }

    @Test
    fun settingsDialog_hardwareVolumeKeyToggle_meetsTouchTargetAndToggles() {
        var toggledTo: Boolean? = null
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(volumeKeysControlRemote = false),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetPortraitLocked = {},
                        onSetQuickTilesRequireUnlock = {},
                        onSetQuickTilesShutdownDelay = {},
                        onSetQuickTilesRestartDelay = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetVlcSeekSeconds = {},
                        onSetVolumeKeysControlRemote = { toggledTo = it },
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onToggleSimulator = {},
                        onToggleDebugMode = {},
                        onSetLogLevel = {},
                        onClearLogs = {},
                        onUpdateDeviceName = {},
                        onPairWithPin = {},
                        onScanQr = {},
                        onRefreshClients = {},
                        onRevokeClient = {}
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Controls").performClick()
        composeRule.waitForIdle()

        val toggle = composeRule.onNodeWithTag("volume_keys_control_toggle")
        toggle.performScrollTo()
        toggle.assertIsDisplayed()
        toggle.assertHeightIsAtLeast(48.dp)
        toggle.performClick()

        assertEquals(true, toggledTo)
    }

    @Test
    fun vlcControlsAndArtworkCard_renderModesAndArtwork_withAccessibleTargets() {
        var shuffleClicks = 0
        var repeatCycleClicks = 0
        val art = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)

        composeRule.setContent {
            LazyAssTheme {
                var status by remember {
                    mutableStateOf(
                        VlcStatus(
                            isConnected = true,
                            state = PlaybackState.PLAYING,
                            shuffleEnabled = true
                        )
                    )
                }
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    VlcTrackArtworkCard(
                        vlc = VlcStatus(
                            isConnected = true,
                            state = PlaybackState.PLAYING,
                            title = "Time",
                            artist = "Hans Zimmer",
                            artworkUrl = "demo://inception"
                        ),
                        isPlaying = true,
                        isVideoMedia = false,
                        isCompactHeight = true,
                        artworkSize = 100.dp,
                        artworkBitmap = art,
                        onOpenTracks = {},
                        onOpenPlaylist = {},
                        onOpenEndAction = {},
                        onOpenMediaBrowser = {},
                        onOpenTools = {}
                    )
                    VlcPlayerControls(
                        vlc = status,
                        vlcSeekSeconds = 10,
                        onTogglePlayPause = {},
                        onStop = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekDelta = {},
                        onSetVlcVolume = {},
                        onToggleFullscreen = {},
                        onToggleShuffle = {
                            shuffleClicks++
                            status = status.copy(shuffleEnabled = !status.shuffleEnabled)
                        },
                        onCycleRepeatMode = {
                            repeatCycleClicks++
                            status = when (status.repeatMode.next()) {
                                VlcRepeatMode.OFF -> status.copy(loopEnabled = false, repeatEnabled = false)
                                VlcRepeatMode.LOOP_QUEUE -> status.copy(loopEnabled = true, repeatEnabled = false)
                                VlcRepeatMode.LOOP_ONE -> status.copy(loopEnabled = false, repeatEnabled = true)
                            }
                        },
                        onSetPlaybackRate = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_artwork_image").assertIsDisplayed()

        val shuffleBtn = composeRule.onNodeWithTag("vlc_shuffle_button")
        shuffleBtn.performScrollTo()
        shuffleBtn.assertIsDisplayed()
        shuffleBtn.assertHeightIsAtLeast(48.dp)
        shuffleBtn.assertWidthIsAtLeast(48.dp)
        composeRule.onNodeWithText("Shuffle").assertIsDisplayed()
        shuffleBtn.performClick()

        val repeatBtn = composeRule.onNodeWithTag("vlc_repeat_mode_button")
        repeatBtn.performScrollTo()
        repeatBtn.assertIsDisplayed()
        repeatBtn.assertHeightIsAtLeast(48.dp)
        repeatBtn.assertWidthIsAtLeast(48.dp)

        // Verify Off -> Loop Queue -> Loop One -> Off labels and state descriptions
        composeRule.onNodeWithText("Repeat Off").assertIsDisplayed()
        repeatBtn.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off")
        )
        repeatBtn.performClick()
        composeRule.onNodeWithText("Loop Queue").assertIsDisplayed()
        repeatBtn.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Loop Queue")
        )
        repeatBtn.performClick()
        composeRule.onNodeWithText("Loop One").assertIsDisplayed()
        repeatBtn.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Loop One")
        )
        repeatBtn.performClick()
        composeRule.onNodeWithText("Repeat Off").assertIsDisplayed()
        repeatBtn.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off")
        )

        assertEquals(1, shuffleClicks)
        assertEquals(3, repeatCycleClicks)
    }

    @Test
    @Config(qualifiers = "w640dp-h800dp")
    fun vlcControls_wideContainer_placesModeIconsInlineNextToTransportControls() {
        composeRule.setContent {
            LazyAssTheme {
                VlcPlayerControls(
                    vlc = VlcStatus(
                        isConnected = true,
                        state = PlaybackState.PLAYING,
                        loopEnabled = true
                    ),
                    vlcSeekSeconds = 10,
                    onTogglePlayPause = {},
                    onStop = {},
                    onNext = {},
                    onPrevious = {},
                    onSeekDelta = {},
                    onSetVlcVolume = {},
                    onToggleFullscreen = {},
                    onSetPlaybackRate = {}
                )
            }
        }
        composeRule.waitForIdle()

        val shuffleNode = composeRule.onNodeWithTag("vlc_shuffle_button").assertIsDisplayed()
        val playNode = composeRule.onNodeWithTag("vlc_full_play_pause_button").assertIsDisplayed()
        val repeatNode = composeRule.onNodeWithTag("vlc_repeat_mode_button").assertIsDisplayed()

        shuffleNode.assertHeightIsAtLeast(48.dp)
        repeatNode.assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithText("Shuffle").assertIsDisplayed()
        composeRule.onNodeWithText("Loop Queue").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Repeat mode: Loop Queue. Tap for Loop One")
            .assertIsDisplayed()

        // Inline on the same row: vertical bounds overlap Play/Pause row center
        val playCenterY = playNode.fetchSemanticsNode().boundsInRoot.center.y
        val shuffleBounds = shuffleNode.fetchSemanticsNode().boundsInRoot
        val repeatBounds = repeatNode.fetchSemanticsNode().boundsInRoot
        assertTrue(playCenterY in shuffleBounds.top..shuffleBounds.bottom)
        assertTrue(playCenterY in repeatBounds.top..repeatBounds.bottom)
    }

    @Test
    fun qrShareDialog_meets48dpTouchTargets() {
        composeRule.setContent {
            LazyAssTheme {
                QrShareDialog(
                    profile = PcProfile(id = 1L, name = "Office", host = "192.168.1.20"),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        listOf(
            "role_select_guest_card",
            "role_select_admin_card",
            "copy_qr_payload_button",
            "qr_share_done_button"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun qrScanDialog_meets48dpTouchTargets() {
        composeRule.setContent {
            LazyAssTheme {
                QrScanDialog(onQrScanned = {}, onDismiss = {})
            }
        }
        composeRule.waitForIdle()
        listOf("pick_qr_from_gallery_button", "toggle_manual_paste_button").forEach { tag ->
            composeRule.onNodeWithTag(tag).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun guideScreenTabs_andProfileEditDialog_meet48dpTouchTargets() {
        composeRule.setContent {
            LazyAssTheme {
                GuideScreen()
            }
        }
        composeRule.waitForIdle()
        listOf(
            "guide_tab_start",
            "guide_tab_vlc",
            "guide_tab_shortcuts",
            "guide_tab_help"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun profileEditDialog_primaryAction_meets48dpTouchTarget() {
        composeRule.setContent {
            LazyAssTheme {
                ProfileEditDialog(onSave = {}, onDismiss = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("save_profile_button").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test
    fun cycleRepeatMode_usesAtomicCommand_whenCompanionAdvertisesSupport() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val recordedCommands = CopyOnWriteArrayList<Pair<String, String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/vlc/command") {
                    val cmd = req.url.queryParameter("command").orEmpty()
                    val v = req.url.queryParameter("val").orEmpty()
                    recordedCommands.add(cmd to v)
                }
                val jsonBody = """{"state":"playing","title":"Movie","random":false,"repeat":false,"loop":false}"""
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 51L,
            name = "HTPC",
            host = "192.168.1.51",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-51", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.setSupportsAtomicRepeatMode(true)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                loopEnabled = false,
                repeatEnabled = false
            )
        )

        playbackRepo.cycleRepeatMode()
        playbackRepo.cycleRepeatMode()
        playbackRepo.cycleRepeatMode()

        awaitCondition { recordedCommands.size == 3 }
        assertEquals(
            listOf("repeat_mode" to "queue", "repeat_mode" to "one", "repeat_mode" to "off"),
            recordedCommands.toList()
        )
    }

    @Test
    fun stepSubtitleScale_rapidTaps_coalesceToSingleSubtitleScaleCommandAndHonorCooldown() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val nowMs = java.util.concurrent.atomic.AtomicLong(10_000L)
        val recordedCommands = CopyOnWriteArrayList<Pair<String, String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/vlc/command") {
                    recordedCommands.add(
                        req.url.queryParameter("command").orEmpty() to req.url.queryParameter("val").orEmpty()
                    )
                }
                val jsonBody = """{"state":"playing","title":"Movie","sub_text_scale":140,"has_reported_sub_scale":true}"""
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(jsonBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo, clockMs = { nowMs.get() })
        val profile = PcProfile(
            id = 52L,
            name = "HTPC",
            host = "192.168.1.52",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-52", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                subtitleScalePercent = 100,
                hasReportedSubtitleScale = true
            )
        )

        repeat(4) { playbackRepo.stepSubtitleScale(10) }
        assertEquals(140, playbackRepo.vlcStatus.value.subtitleScalePercent)

        awaitCondition { recordedCommands.isNotEmpty() }
        assertEquals(listOf("subtitle_scale" to "140"), recordedCommands.toList())

        // Stale snapshot within cooldown keeps optimistic 140%
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                subtitleScalePercent = 100,
                hasReportedSubtitleScale = true
            )
        )
        assertEquals(140, playbackRepo.vlcStatus.value.subtitleScalePercent)

        // Past cooldown accepts server snapshot once in-flight HTTP coroutine completes
        nowMs.addAndGet(1500L)
        awaitCondition {
            playbackRepo.updateStatus(
                VlcStatus(
                    isConnected = true,
                    state = PlaybackState.PLAYING,
                    title = "Movie",
                    subtitleScalePercent = 120,
                    hasReportedSubtitleScale = true
                )
            )
            playbackRepo.vlcStatus.value.subtitleScalePercent == 120
        }
        assertEquals(120, playbackRepo.vlcStatus.value.subtitleScalePercent)
    }

    @Test
    fun videoToolsAndTransport_cooldownSuppressesStaleIncomingSnapshots_untilElapsed() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val nowMs = java.util.concurrent.atomic.AtomicLong(20_000L)
        val completedRequests = java.util.concurrent.atomic.AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.encodedPath == "/vlc/command") {
                    completedRequests.incrementAndGet()
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"state":"playing","length":200,"information":{"category":{"meta":{"title":"Movie"}}}}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo, clockMs = { nowMs.get() })
        val profile = PcProfile(
            id = 53L,
            name = "HTPC",
            host = "192.168.1.53",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-53", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                lengthSeconds = 200L,
                timeSeconds = 50L,
                isFullscreen = false,
                playbackRate = 1.0f,
                aspectRatio = "default",
                cropRatio = "Default"
            )
        )

        playbackRepo.togglePlayPause()
        playbackRepo.seekDelta(25)
        playbackRepo.toggleFullscreen()
        playbackRepo.setPlaybackRate(1.5f)
        playbackRepo.setAspectRatio("16:9")
        playbackRepo.cycleCrop()

        awaitCondition { completedRequests.get() >= 6 }

        // Stale incoming snapshot arrives right after optimistic actions (within 850ms)
        nowMs.addAndGet(100L)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                lengthSeconds = 200L,
                timeSeconds = 50L,
                isFullscreen = false,
                playbackRate = 1.0f,
                aspectRatio = "default",
                cropRatio = "Default"
            )
        )
        val duringCooldown = playbackRepo.vlcStatus.value
        assertEquals(PlaybackState.PAUSED, duringCooldown.state)
        assertEquals(75L, duringCooldown.timeSeconds)
        assertTrue(duringCooldown.isFullscreen)
        assertEquals(1.5f, duringCooldown.playbackRate)
        assertEquals("16:9", duringCooldown.aspectRatio)
        assertEquals("16:10", duringCooldown.cropRatio)

        // Once cooldown elapses, server values apply normally
        nowMs.addAndGet(1500L)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie",
                lengthSeconds = 200L,
                timeSeconds = 90L,
                isFullscreen = false,
                playbackRate = 1.25f,
                aspectRatio = "4:3",
                cropRatio = "16:9"
            )
        )
        val afterCooldown = playbackRepo.vlcStatus.value
        assertEquals(PlaybackState.PLAYING, afterCooldown.state)
        assertEquals(90L, afterCooldown.timeSeconds)
        assertFalse(afterCooldown.isFullscreen)
        assertEquals(1.25f, afterCooldown.playbackRate)
        assertEquals("4:3", afterCooldown.aspectRatio)
        assertEquals("16:9", afterCooldown.cropRatio)
    }
}
