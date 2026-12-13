package satti.ibraheem

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcClient
import satti.ibraheem.ui.screens.vlc.VlcVolumeControlCard
import satti.ibraheem.ui.theme.LazyAssTheme
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcVolumeBounceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private val recordedRequests = CopyOnWriteArrayList<Request>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        recordedRequests.clear()
    }

    private fun awaitCondition(maxWaitMs: Long = 3500L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun vlcVolumeSynchronizer_coalescesRapidTaps_andIgnoresStaleSnapshotsDuringCooldown() = runBlocking {
        val fakeNowMs = AtomicLong(10_000L)
        val serverVlcRaw = AtomicLong(256L) // 100%
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedRequests.add(req)
                if (req.url.encodedPath == "/vlc/command" && req.url.queryParameter("command") == "volume") {
                    val requestedRaw = req.url.queryParameter("val")?.toLongOrNull() ?: serverVlcRaw.get()
                    serverVlcRaw.set(requestedRaw)
                }
                val body = """{"state":"playing","time":20,"length":120,"volume":${serverVlcRaw.get()}}"""
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo, clockMs = { fakeNowMs.get() })
        val profile = PcProfile(
            id = 1L,
            name = "Desk PC",
            host = "192.168.1.40",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setActiveProfile(profile, simulated = false)
        playbackRepo.updateStatus(
            VlcStatus(isConnected = true, state = PlaybackState.PLAYING, volumePercent = 100)
        )

        // Rapid +5% taps coalesce over the 140ms debounce window into a single final volume command
        playbackRepo.setVolume(105)
        playbackRepo.setVolume(110)
        playbackRepo.setVolume(115)
        assertEquals(115, playbackRepo.vlcStatus.value.volumePercent)

        // Stale SSE snapshot (old 100%) arriving within cooldown must NOT bounce UI back to 100%
        playbackRepo.updateStatus(
            VlcStatus(isConnected = true, state = PlaybackState.PLAYING, volumePercent = 100)
        )
        assertEquals(115, playbackRepo.vlcStatus.value.volumePercent)

        // Wait for debounce dispatch to complete
        awaitCondition {
            recordedRequests.count {
                it.url.encodedPath == "/vlc/command" && it.url.queryParameter("command") == "volume"
            } == 1 && !playbackRepo.isVolumeDispatchPending()
        }
        val sentCmd = recordedRequests.single {
            it.url.encodedPath == "/vlc/command" && it.url.queryParameter("command") == "volume"
        }
        // 115% * 256 / 100 = 294 raw VLC value
        assertEquals("294", sentCmd.url.queryParameter("val"))

        // Still within 850ms settle cooldown: stale 114% snapshot must not snap back
        fakeNowMs.addAndGet(300L)
        playbackRepo.updateStatus(
            VlcStatus(isConnected = true, state = PlaybackState.PLAYING, volumePercent = 114)
        )
        assertEquals(115, playbackRepo.vlcStatus.value.volumePercent)

        // After cooldown elapses, external server volume change applies normally
        fakeNowMs.addAndGet(1000L)
        playbackRepo.updateStatus(
            VlcStatus(isConnected = true, state = PlaybackState.PLAYING, volumePercent = 82)
        )
        assertEquals(82, playbackRepo.vlcStatus.value.volumePercent)
    }

    @Test
    fun vlcVolumeControlCard_holdsOptimisticTargetAcrossRapidChipTapsAndStaleEmissions() {
        var externalVolume by mutableIntStateOf(100)
        val committedValues = mutableListOf<Int>()

        composeRule.setContent {
            LazyAssTheme {
                VlcVolumeControlCard(
                    volumePercent = externalVolume,
                    onSetVlcVolume = { committedValues.add(it) }
                )
            }
        }

        composeRule.onNodeWithTag("vlc_volume_card").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_volume_value_text").assertTextEquals("100%")

        // Tap +5% twice synchronously before ViewModel/SSE echoes back
        composeRule.onNodeWithText("+5%").performClick()
        composeRule.onNodeWithText("+5%").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(105, 110), committedValues)
        composeRule.onNodeWithTag("vlc_volume_value_text").assertTextEquals("110% BOOST")

        // Stale external emission (100% or 104%) must not make the slider label flicker back
        composeRule.runOnIdle { externalVolume = 104 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_volume_value_text").assertTextEquals("110% BOOST")

        // Once external value catches up to 110%, pending state clears cleanly
        composeRule.runOnIdle { externalVolume = 110 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_volume_value_text").assertTextEquals("110% BOOST")
    }

    @Test
    fun vlcVolumeControlCard_draggingSliderEmitsContinuousDragTicksWithoutPrematureCommit() {
        val committedValues = mutableListOf<Int>()
        var dragTickCount = 0

        composeRule.setContent {
            LazyAssTheme {
                VlcVolumeControlCard(
                    volumePercent = 20,
                    onSetVlcVolume = { committedValues.add(it) },
                    onVolumeDragTick = { dragTickCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("vlc_volume_slider")
            .assertIsDisplayed()
            .performTouchInput {
                swipeRight(
                    startX = left + width * 0.15f,
                    endX = left + width * 0.85f,
                    durationMillis = 300L
                )
            }
        composeRule.waitForIdle()

        assertTrue("Expected multiple drag ticks while sliding, got $dragTickCount", dragTickCount > 1)
        assertEquals(1, committedValues.size)
        assertTrue("Expected committed volume > 20, got ${committedValues.single()}", committedValues.single() > 20)
    }
}
