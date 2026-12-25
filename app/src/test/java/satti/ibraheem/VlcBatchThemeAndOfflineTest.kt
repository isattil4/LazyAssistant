package satti.ibraheem

import android.app.Application
import android.os.Build
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.DisplayBrightnessState
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.network.VlcClient
import satti.ibraheem.ui.components.dashboard.DisplayBrightnessCard
import satti.ibraheem.ui.components.dashboard.SystemMediaCard
import satti.ibraheem.ui.components.dashboard.SystemVolumeCard
import satti.ibraheem.ui.components.dashboard.VlcQuickPlayerCard
import satti.ibraheem.ui.screens.vlc.VlcMediaBrowserSheet
import satti.ibraheem.ui.screens.vlc.VlcPlaylistSheet
import satti.ibraheem.ui.theme.AmoledLazyAssColors
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.ui.theme.LocalLazyAssColors
import satti.ibraheem.ui.theme.PulseDarkBg
import satti.ibraheem.ui.theme.PulseOnAmber
import satti.ibraheem.ui.theme.RawDarkBg
import satti.ibraheem.viewmodel.LazyAssUiState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcBatchThemeAndOfflineTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun awaitCondition(maxWaitMs: Long = 4000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun lazyAssTheme_dynamicColorAndAmoledPreserveContrastAndTokens() {
        var amoledBg: Color? = null
        var amoledCard: Color? = null
        var darkOnAmber: Color? = null
        var nonDynamicBg: Color? = null

        composeRule.setContent {
            LazyAssTheme(darkTheme = true, amoledDark = true, dynamicColor = true) {
                val colors = LocalLazyAssColors.current
                amoledBg = colors.background
                amoledCard = colors.cardBg
                darkOnAmber = PulseOnAmber
            }
            LazyAssTheme(darkTheme = true, amoledDark = false, dynamicColor = false) {
                nonDynamicBg = PulseDarkBg
            }
        }
        composeRule.waitForIdle()

        assertTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        assertEquals(Color(0xFF000000), amoledBg)
        assertEquals(AmoledLazyAssColors.cardBg, amoledCard)
        assertNotNull(darkOnAmber)
        assertEquals(RawDarkBg, nonDynamicBg)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun dashboardCards_offlineStateShowsBadge_andDisablesInteractiveControls() {
        composeRule.setContent {
            LazyAssTheme {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    SystemVolumeCard(
                        volume = 50,
                        isMuted = false,
                        isCompanionOnline = false,
                        onVolumeChange = {},
                        onStepVolume = {},
                        onToggleMute = {}
                    )
                    SystemMediaCard(
                        isCompanionOnline = false,
                        onAction = {}
                    )
                    DisplayBrightnessCard(
                        brightnessState = DisplayBrightnessState(isSupported = true, currentBrightness = 70),
                        isCompanionOnline = false,
                        onBrightnessChange = {},
                        onStepBrightness = {},
                        onSelectMonitor = {}
                    )
                    VlcQuickPlayerCard(
                        state = LazyAssUiState(
                            isCompanionOnline = false,
                            isVlcOnline = false,
                            vlcStatus = VlcStatus(isConnected = false)
                        ),
                        onTogglePlayPause = {},
                        onStop = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekDelta = {},
                        onOpenFullVlc = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("volume_offline_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mute_toggle_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("media_offline_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("system_media_play_pause_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("brightness_offline_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("brightness_slider").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("vlc_offline_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_play_pause_button").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun playlistSheet_supportsLiveSearchAndEmptyState() {
        val samplePlaylist = listOf(
            VlcPlaylistItem(id = "1", name = "Interstellar - Stay", durationSeconds = 240, isCurrent = true),
            VlcPlaylistItem(id = "2", name = "Arrival - On the Nature of Daylight", durationSeconds = 300),
            VlcPlaylistItem(id = "3", name = "Blade Runner 2049", durationSeconds = 210)
        )
        composeRule.setContent {
            LazyAssTheme {
                VlcPlaylistSheet(
                    show = true,
                    playlist = samplePlaylist,
                    isLoading = false,
                    onDismiss = {},
                    onRefresh = {},
                    onPlayItem = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_playlist_search_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_playlist_search_input").performTextInput("Arrival")
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Showing 1 of 3 items").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_playlist_item_2").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_playlist_item_1").assertDoesNotExist()

        composeRule.onNodeWithTag("vlc_playlist_search_clear").performClick()
        composeRule.onNodeWithTag("vlc_playlist_search_input").performTextInput("zzz_none")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_playlist_search_empty").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun mediaBrowserSheet_queueFolderAdaptsToFilter_andClearsResumePoints() {
        var queuedArgs: Pair<String, String>? = null
        val clearedTargets = mutableListOf<String>()

        val browse = VlcMediaBrowseResult(
            currentFolder = "/Simulated/Mix",
            rootFolder = "/Simulated",
            entries = listOf(
                VlcMediaEntry("Movie1.mkv", "/Simulated/Mix/Movie1.mkv", false, 1024L, "mkv", "video", resumeTimeSeconds = 120L, lengthSeconds = 600L),
                VlcMediaEntry("Movie2.mp4", "/Simulated/Mix/Movie2.mp4", false, 1024L, "mp4", "video"),
                VlcMediaEntry("Track1.flac", "/Simulated/Mix/Track1.flac", false, 512L, "flac", "audio"),
                VlcMediaEntry("Movie1.srt", "/Simulated/Mix/Movie1.srt", false, 128L, "srt", "subtitle"),
                VlcMediaEntry("Movie3.mkv", "/Simulated/Mix/Movie3.mkv", false, 1024L, "mkv", "video"),
                VlcMediaEntry("Movie4.mkv", "/Simulated/Mix/Movie4.mkv", false, 1024L, "mkv", "video")
            ),
            recent = listOf(
                VlcRecentMediaItem(
                    target = "/Simulated/Mix/Movie1.mkv",
                    name = "Movie1.mkv",
                    mediaType = "file",
                    resumeTimeSeconds = 120L,
                    lengthSeconds = 600L
                )
            )
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcMediaBrowserSheet(
                    show = true,
                    browse = browse,
                    isLoading = false,
                    onDismiss = {},
                    onBrowse = {},
                    onOpenMediaPath = { _, _ -> },
                    onOpenStreamUrl = { _, _ -> },
                    onQueueFolder = { folder, kind -> queuedArgs = folder to kind },
                    onClearResume = { target, _, _ -> clearedTargets.add(target) }
                )
            }
        }
        composeRule.waitForIdle()

        // All filter counts 5 playable items (4 mkv/mp4 + 1 flac; excludes srt)
        composeRule.onNodeWithTag("vlc_media_queue_folder_button").performScrollTo().performClick()
        assertEquals("/Simulated/Mix" to "all", queuedArgs)
        composeRule.onNodeWithText("Queue Folder (5)").assertIsDisplayed()

        // Switching to Videos updates count to 4 and passes wire kind "video"
        composeRule.onNodeWithTag("vlc_media_filter_videos").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Queue Folder (4)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_queue_folder_button").performScrollTo().performClick()
        assertEquals("/Simulated/Mix" to "video", queuedArgs)

        // Switching to Subs hides the Queue Folder action bar
        composeRule.onNodeWithTag("vlc_media_filter_subs").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_queue_folder_button").assertDoesNotExist()

        // Clear Resume button in Folders tab
        composeRule.onNodeWithTag("vlc_media_filter_all").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_clear_resume_Movie1.mkv", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(listOf("/Simulated/Mix/Movie1.mkv"), clearedTargets)

        // Clear Resume button in Recent tab
        composeRule.onNodeWithTag("vlc_media_tab_recent").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_recent_clear_resume_0", useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(2, clearedTargets.size)
    }

    @Test
    fun repository_queueFolderAndClearResume_workInRealAndSimulatedModes() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val seenPaths = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                seenPaths.add(req.url.encodedPath)
                val body = when (req.url.encodedPath) {
                    "/vlc/media/queue-folder" -> """{"status":"ok","queued_count":4}"""
                    "/vlc/resume/clear" -> """{"status":"ok","cleared_count":1}"""
                    "/vlc/playlist" -> """{"children":[{"id":"1","name":"Ep1.mkv","duration":300}]}"""
                    "/vlc/media/browse" -> """{"current_folder":"D:/Series","entries":[{"name":"Ep1.mkv","path":"D:/Series/Ep1.mkv","is_dir":false,"media_kind":"video"}],"recent":[]}"""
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

        val mediaRepo = VlcMediaRepository(VlcClient(client = client, sseClient = client))
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo)
        val profile = PcProfile(id = 44L, name = "HTPC", host = "192.168.1.44", authToken = "tok", useHttps = false)
        playbackRepo.setDeviceIdentity("dev-44", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        val queuedCount = AtomicInteger(0)
        playbackRepo.queueFolderMedia("D:/Series", "video") { ok, _ ->
            if (ok) queuedCount.set(4)
        }
        awaitCondition { queuedCount.get() == 4 }
        assertTrue(seenPaths.contains("/vlc/media/queue-folder"))

        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Ep1",
                filename = "Ep1.mkv",
                resumeState = VlcResumeState(filename = "Ep1.mkv", title = "Ep1", timeSeconds = 120L, lengthSeconds = 600L)
            )
        )
        val clearedDone = AtomicInteger(0)
        playbackRepo.clearResumeMarker(target = "D:/Series/Ep1.mkv", filename = "Ep1.mkv", title = "Ep1") { ok, _ ->
            if (ok) clearedDone.incrementAndGet()
        }
        awaitCondition { clearedDone.get() == 1 }
        assertTrue(seenPaths.contains("/vlc/resume/clear"))
        assertNull(playbackRepo.vlcStatus.value.resumeState)

        // Simulated mode queueFolder adds items to demo playlist
        playbackRepo.setActiveProfile(profile, simulated = true)
        val initialSize = playbackRepo.playlist.value.size
        val simQueued = AtomicInteger(0)
        playbackRepo.queueFolderMedia("/Simulated/Series", "video") { ok, _ ->
            if (ok) simQueued.incrementAndGet()
        }
        awaitCondition { simQueued.get() == 1 }
        assertEquals(initialSize + 3, playbackRepo.playlist.value.size)
    }
}
