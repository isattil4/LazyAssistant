package satti.ibraheem

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcClient
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.VlcControlCoordinator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcToastSuppressionAndMorphTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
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
    fun coordinator_suppressesSuccessToastOnImmediatePlayback_butKeepsErrorsAndQueueToasts() {
        val failNextOpen = AtomicBoolean(false)
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val shouldFail = req.url.encodedPath == "/vlc/open" && failNextOpen.get()
                val code = if (shouldFail) 500 else 200
                val body = when {
                    shouldFail -> """{"error":"Media file not found on PC"}"""
                    req.url.encodedPath == "/vlc/open" ->
                        """{"state":"playing","title":"Episode 02","filename":"Episode.02.mkv","time_seconds":0,"length_seconds":1200}"""
                    req.url.encodedPath == "/vlc/resume" ->
                        """{"status":"resumed","time_seconds":420}"""
                    req.url.encodedPath == "/vlc/media/browse" ->
                        """{"current_folder":"D:\\Videos","entries":[],"recent":[]}"""
                    else -> """{"state":"playing"}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (shouldFail) "Server Error" else "OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = okHttp, sseClient = okHttp))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(
            id = 505L,
            name = "DeskPC",
            host = "192.168.1.55",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok-505",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-505", "Pixel")
        val uiState = MutableStateFlow(
            LazyAssUiState(
                selectedProfile = profile,
                isSimulatedMode = false,
                vlcStatus = VlcStatus(
                    isConnected = true,
                    state = PlaybackState.PLAYING,
                    title = "Episode 01",
                    filename = "Episode.01.mkv",
                    resumeState = VlcResumeState(
                        filename = "Episode.01.mkv",
                        title = "Episode 01",
                        timeSeconds = 420L,
                        lengthSeconds = 1200L
                    )
                )
            )
        )
        val notifications = CopyOnWriteArrayList<Pair<String, Boolean>>()
        var successHaptics = 0
        var errorHaptics = 0
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        try {
            val coordinator = VlcControlCoordinator(
                scope = testScope,
                uiState = uiState,
                vlcPlaybackRepo = playbackRepo,
                powerScheduleRepo = PowerScheduleRepository.getInstance(app),
                onTriggerClickHaptic = {},
                onTriggerSliderTickHaptic = {},
                onTriggerPowerHaptic = {},
                onTriggerSuccessHaptic = { successHaptics++ },
                onTriggerErrorHaptic = { errorHaptics++ },
                onHandleRejectionError = {},
                onShowNotification = { msg, isError -> notifications.add(msg to isError) }
            )
            coordinator.startObserving()
            Shadows.shadowOf(Looper.getMainLooper()).idle()

            // Immediate playback starts should not show a success toast (to avoid covering overlays)
            coordinator.openMediaPath("D:\\Videos\\Movie.mkv", enqueue = false)
            awaitCondition { successHaptics >= 1 }
            assertTrue(notifications.isEmpty())

            coordinator.openStreamUrl("https://example.com/live.m3u8", enqueue = false)
            awaitCondition { successHaptics >= 2 }
            assertTrue(notifications.isEmpty())

            coordinator.playNextEpisode("D:\\Videos\\Episode.02.mkv")
            awaitCondition { successHaptics >= 3 }
            assertTrue(notifications.isEmpty())

            playbackRepo.updateStatus(
                VlcStatus(
                    isConnected = true,
                    state = PlaybackState.PLAYING,
                    title = "Episode 01",
                    filename = "Episode.01.mkv",
                    timeSeconds = 5L,
                    lengthSeconds = 1200L,
                    resumeState = VlcResumeState(
                        filename = "Episode.01.mkv",
                        title = "Episode 01",
                        timeSeconds = 420L,
                        lengthSeconds = 1200L
                    )
                )
            )
            coordinator.resumePlayback()
            awaitCondition { successHaptics >= 4 }
            assertTrue(notifications.isEmpty())

            // Enqueue actions should still confirm with a non-error toast
            coordinator.openMediaPath("D:\\Videos\\QueueItem.mkv", enqueue = true)
            awaitCondition { successHaptics >= 5 && notifications.isNotEmpty() }
            assertEquals(1, notifications.size)
            assertFalseNotificationList(notifications)

            // Failures must always emit an error notification + error haptic
            notifications.clear()
            failNextOpen.set(true)
            coordinator.openMediaPath("D:\\Videos\\Missing.mkv", enqueue = false)
            awaitCondition { errorHaptics >= 1 && notifications.any { it.second } }
            assertTrue(notifications.any { it.second })
        } finally {
            testScope.cancel()
        }
    }

    private fun assertFalseNotificationList(notifications: List<Pair<String, Boolean>>) {
        assertTrue(notifications.none { it.second })
        assertTrue(notifications.first().first.startsWith("Added to playlist:"))
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun ui_nextEpisodeOverlay_changingEpisodeOrStopping_resetsCollapsedAndHiddenState() {
        val ep1Finished = VlcStatus(
            isConnected = true,
            state = PlaybackState.STOPPED,
            title = "Cosmos S01E01",
            filename = "Cosmos.S01E01.mkv",
            nextEpisode = VlcNextEpisodeInfo(
                name = "Cosmos.S01E02.mkv",
                path = "/Simulated/Series/Cosmos.S01E02.mkv",
                episodeLabel = "S01E02",
                afterName = "Cosmos.S01E01.mkv",
                isFinished = true
            )
        )
        val ep2Finished = VlcStatus(
            isConnected = true,
            state = PlaybackState.STOPPED,
            title = "Cosmos S01E02",
            filename = "Cosmos.S01E02.mkv",
            nextEpisode = VlcNextEpisodeInfo(
                name = "Cosmos.S01E03.mkv",
                path = "/Simulated/Series/Cosmos.S01E03.mkv",
                episodeLabel = "S01E03",
                afterName = "Cosmos.S01E02.mkv",
                isFinished = true
            )
        )
        val idleStatus = VlcStatus(
            isConnected = true,
            state = PlaybackState.STOPPED,
            title = "",
            filename = "",
            nextEpisode = null
        )

        var currentStatus by mutableStateOf(ep1Finished)

        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        isSimulatedMode = true,
                        vlcStatus = currentStatus
                    ),
                    actions = VlcActions(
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
                        onPlayNextEpisode = {},
                        onRefreshConnection = {}
                    )
                )
            }
        }
        composeRule.waitForIdle()

        // Collapse S01E02 prompt to pill, then swipe pill down
        composeRule.onNodeWithTag("vlc_next_episode_dismiss_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertDoesNotExist()

        // Switching to S01E02 must show the new S01E03 banner cleanly
        composeRule.runOnUiThread { currentStatus = ep2Finished }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_next_episode_banner").assertIsDisplayed()

        // Collapse S01E03, stop/clear VLC, then reopen S01E02 -> banner starts expanded again
        composeRule.onNodeWithTag("vlc_next_episode_dismiss_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertIsDisplayed()

        composeRule.runOnUiThread { currentStatus = idleStatus }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { currentStatus = ep2Finished }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_next_episode_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertDoesNotExist()
    }
}
