package satti.ibraheem

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import satti.ibraheem.data.VlcEpisodeUtils
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcNextEpisodeInfo
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcResumeState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.network.VlcClient
import satti.ibraheem.network.VlcJsonParser
import satti.ibraheem.service.VlcMediaNotificationManager
import satti.ibraheem.service.VlcMediaReceiver
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.screens.vlc.VlcMediaBrowserSheet
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcResumeAndNextEpisodeTest {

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
    fun notificationManager_exposesConfiguredSeekIntervalActions_andCustomMediaSessionActions() {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Severance S01E01",
            artist = "Apple TV+",
            lengthSeconds = 2700,
            timeSeconds = 120
        )

        VlcMediaNotificationManager.updateNotification(
            context = app,
            vlcStatus = status,
            profile = PcProfile(id = 1L, name = "Living Room", host = "192.168.1.5"),
            seekSeconds = 30
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val notif = Shadows.shadowOf(nm).allNotifications.last()
        val actions = notif.actions
        assertEquals(5, actions.size)
        assertEquals("Rewind 30s", actions[0].title.toString())
        assertEquals("Previous", actions[1].title.toString())
        assertEquals("Pause", actions[2].title.toString())
        assertEquals("Next", actions[3].title.toString())
        assertEquals("Forward 30s", actions[4].title.toString())

        val rewindIntent = Shadows.shadowOf(actions[0].actionIntent).savedIntent
        val forwardIntent = Shadows.shadowOf(actions[4].actionIntent).savedIntent
        assertEquals(VlcMediaReceiver.ACTION_SEEK_BACK, rewindIntent.action)
        assertEquals(30, rewindIntent.getIntExtra(VlcMediaReceiver.EXTRA_SEEK_SECONDS, -1))
        assertEquals(VlcMediaReceiver.ACTION_SEEK_FWD, forwardIntent.action)
        assertEquals(30, forwardIntent.getIntExtra(VlcMediaReceiver.EXTRA_SEEK_SECONDS, -1))

        val compactIndices = notif.extras.getIntArray("android.compactActions")
        assertNotNull(compactIndices)
        assertEquals(listOf(0, 2, 4), compactIndices!!.toList())

        val playbackState = VlcMediaNotificationManager.currentPlaybackStateForTests()
        assertNotNull(playbackState)
        val customActions = playbackState!!.customActions
        assertTrue(customActions.any { it.action == VlcMediaNotificationManager.CUSTOM_ACTION_SEEK_BACK && it.name == "Rewind 30s" })
        assertTrue(customActions.any { it.action == VlcMediaNotificationManager.CUSTOM_ACTION_SEEK_FWD && it.name == "Forward 30s" })

        // Updating seekSeconds updates notification labels & MediaSession custom actions dynamically
        VlcMediaNotificationManager.updateNotification(
            context = app,
            vlcStatus = status,
            profile = PcProfile(id = 1L, name = "Living Room", host = "192.168.1.5"),
            seekSeconds = 15
        )
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val updatedNotif = Shadows.shadowOf(nm).allNotifications.last()
        assertEquals("Rewind 15s", updatedNotif.actions[0].title.toString())
        assertEquals("Forward 15s", updatedNotif.actions[4].title.toString())
        val updatedCustom = VlcMediaNotificationManager.currentPlaybackStateForTests()?.customActions.orEmpty()
        assertTrue(updatedCustom.any { it.action == VlcMediaNotificationManager.CUSTOM_ACTION_SEEK_BACK && it.name == "Rewind 15s" })
        assertTrue(updatedCustom.any { it.action == VlcMediaNotificationManager.CUSTOM_ACTION_SEEK_FWD && it.name == "Forward 15s" })

        val callback = VlcMediaNotificationManager.currentSessionCallbackForTests()
        assertNotNull(callback)
        callback!!.onCustomAction(VlcMediaNotificationManager.CUSTOM_ACTION_SEEK_FWD, null)
        callback.onCustomAction(VlcMediaNotificationManager.CUSTOM_ACTION_SEEK_BACK, null)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val broadcasts = Shadows.shadowOf(app).broadcastIntents
        assertTrue(
            broadcasts.any {
                it.action == VlcMediaReceiver.ACTION_SEEK_FWD &&
                    it.getIntExtra(VlcMediaReceiver.EXTRA_SEEK_SECONDS, -1) == 15
            }
        )
        assertTrue(
            broadcasts.any {
                it.action == VlcMediaReceiver.ACTION_SEEK_BACK &&
                    it.getIntExtra(VlcMediaReceiver.EXTRA_SEEK_SECONDS, -1) == 15
            }
        )
    }

    @Test
    fun parsers_decodeResumeState_nextEpisode_andBrowseAnnotations() {
        val statusJson = """
            {
              "state": "playing",
              "time": 12,
              "length": 3600,
              "information": {
                "category": {
                  "meta": {
                    "title": "Show.S01E01.mkv",
                    "filename": "Show.S01E01.mkv"
                  }
                }
              },
              "resume_state": {
                "filename": "Show.S01E01.mkv",
                "title": "Show.S01E01.mkv",
                "time_seconds": 1245,
                "length_seconds": 3600,
                "audio_track_id": 2,
                "subtitle_track_id": 4,
                "updated_at": 1700000100.0
              },
              "next_episode": {
                "name": "Show.S01E02.mkv",
                "path": "D:/Shows/Show.S01E02.mkv",
                "episode_label": "S01E02",
                "after_name": "Show.S01E01.mkv",
                "is_finished": false
              }
            }
        """.trimIndent()

        val parsed = VlcJsonParser.parseVlcStatusJson(statusJson)
        assertNotNull(parsed.resumeState)
        assertEquals(1245L, parsed.resumeState!!.timeSeconds)
        assertEquals("00:20:45", parsed.resumeState!!.formattedResumeTime)
        assertEquals(2, parsed.resumeState!!.audioTrackId)
        assertEquals(4, parsed.resumeState!!.subtitleTrackId)
        assertNotNull(parsed.nextEpisode)
        assertEquals("Show.S01E02.mkv", parsed.nextEpisode!!.name)
        assertEquals("S01E02", parsed.nextEpisode!!.episodeLabel)
        assertFalse(parsed.nextEpisode!!.isFinished)

        // Offline EOF retention should still preserve next_episode
        val offlineJson = """
            {
              "vlc_offline": true,
              "vlc_installed": true,
              "next_episode": {
                "name": "Show.S01E02.mkv",
                "path": "D:/Shows/Show.S01E02.mkv",
                "episode_label": "S01E02",
                "after_name": "Show.S01E01.mkv",
                "is_finished": true
              }
            }
        """.trimIndent()
        val parsedOffline = VlcJsonParser.parseVlcStatusJson(offlineJson)
        assertFalse(parsedOffline.isConnected)
        assertNotNull(parsedOffline.nextEpisode)
        assertTrue(parsedOffline.nextEpisode!!.isFinished)
        assertTrue(parsedOffline.shouldHighlightNextEpisodeBanner)

        // Browse JSON annotations
        val browseJson = """
            {
              "current_folder": "D:/Shows",
              "entries": [
                {
                  "name": "Show.S01E01.mkv",
                  "path": "D:/Shows/Show.S01E01.mkv",
                  "is_dir": false,
                  "size": 1024000,
                  "extension": ".mkv",
                  "media_kind": "video",
                  "resume_time_seconds": 750,
                  "length_seconds": 3600
                }
              ],
              "recent": [
                {
                  "target": "D:/Shows/Show.S01E01.mkv",
                  "name": "Show.S01E01.mkv",
                  "type": "file",
                  "played_at": 100.0,
                  "resume_time_seconds": 750,
                  "length_seconds": 3600
                }
              ],
              "next_episode": {
                "name": "Show.S01E02.mkv",
                "path": "D:/Shows/Show.S01E02.mkv",
                "episode_label": "S01E02",
                "after_name": "Show.S01E01.mkv"
              }
            }
        """.trimIndent()
        val parsedBrowse = VlcJsonParser.parseMediaBrowseJson(browseJson)
        assertEquals(750L, parsedBrowse.entries.first().resumeTimeSeconds)
        assertEquals("00:12:30", parsedBrowse.entries.first().formattedResumeTime)
        assertEquals("00:12:30", parsedBrowse.recent.first().formattedResumeTime)
        assertEquals("Show.S01E02.mkv", parsedBrowse.nextEpisode?.name)
    }

    @Test
    fun repository_resumeAndDismiss_updateOptimisticState_andSuppressStaleSseBounce() = runBlocking {
        val nowMs = AtomicLong(10_000L)
        val recordedPaths = CopyOnWriteArrayList<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                recordedPaths.add(req.url.encodedPath)
                val body = when (req.url.encodedPath) {
                    "/vlc/resume" -> """{"status":"resumed","time_seconds":1245,"audio_track_id":2,"subtitle_track_id":4}"""
                    "/vlc/resume/dismiss" -> """{"status":"dismissed"}"""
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
        val playbackRepo = VlcPlaybackRepository(app, mediaRepo, clockMs = { nowMs.get() })
        val profile = PcProfile(
            id = 77L,
            name = "MediaPC",
            host = "192.168.1.77",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-77", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        val initialResume = VlcResumeState(
            filename = "Movie.mkv",
            title = "Movie.mkv",
            timeSeconds = 1245L,
            lengthSeconds = 3600L,
            audioTrackId = 2,
            subtitleTrackId = 4,
            updatedAt = 1.0
        )
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie.mkv",
                filename = "Movie.mkv",
                timeSeconds = 8L,
                lengthSeconds = 3600L,
                currentAudioTrackId = 1,
                currentSubtitleTrackId = -1,
                audioTracks = listOf(VlcTrackInfo(1, "English"), VlcTrackInfo(2, "Japanese")),
                subtitleTracks = listOf(VlcTrackInfo(4, "English (SRT)")),
                resumeState = initialResume
            )
        )

        val resumeSuccess = AtomicBoolean(false)
        playbackRepo.resumeSavedPlayback { ok, _ ->
            resumeSuccess.set(ok)
        }
        awaitCondition { resumeSuccess.get() }

        assertTrue(recordedPaths.contains("/vlc/resume"))
        val afterResume = playbackRepo.vlcStatus.value
        assertEquals(1245L, afterResume.timeSeconds)
        assertEquals(2, afterResume.currentAudioTrackId)
        assertEquals(4, afterResume.currentSubtitleTrackId)
        assertNull(afterResume.resumeState)

        // Stale SSE tick carrying the same old resume_state is suppressed client-side
        nowMs.addAndGet(1500L)
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Movie.mkv",
                filename = "Movie.mkv",
                timeSeconds = 1246L,
                lengthSeconds = 3600L,
                currentAudioTrackId = 2,
                currentSubtitleTrackId = 4,
                resumeState = initialResume
            )
        )
        assertNull(playbackRepo.vlcStatus.value.resumeState)

        // Dismiss flow for a new media item clears prompt & suppresses repeat
        val secondResume = VlcResumeState(
            filename = "Other.mkv",
            title = "Other.mkv",
            timeSeconds = 600L,
            lengthSeconds = 1800L
        )
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Other.mkv",
                filename = "Other.mkv",
                timeSeconds = 5L,
                lengthSeconds = 1800L,
                resumeState = secondResume
            )
        )
        assertNotNull(playbackRepo.vlcStatus.value.resumeState)

        playbackRepo.dismissResumePrompt()
        awaitCondition { recordedPaths.contains("/vlc/resume/dismiss") }
        assertNull(playbackRepo.vlcStatus.value.resumeState)

        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Other.mkv",
                filename = "Other.mkv",
                timeSeconds = 6L,
                lengthSeconds = 1800L,
                resumeState = secondResume
            )
        )
        assertNull(playbackRepo.vlcStatus.value.resumeState)
    }

    @Test
    fun episodeUtils_naturalSortAndNextUpDetection_handleSeriesAndNumericOrdering() {
        val rawNames = listOf(
            "Show.S01E10.mkv",
            "Show.S01E02.mkv",
            "Show.S01E01.srt",
            "Show.S01E01.mkv",
            "Show.S01E03.mkv"
        )
        val entries = rawNames.map { name ->
            VlcMediaEntry(
                name = name,
                path = "D:/Series/$name",
                isDirectory = false,
                extension = "." + name.substringAfterLast('.')
            )
        }
        val next = VlcEpisodeUtils.findNextEpisodeInFolder("Show.S01E02.mkv", entries)
        assertNotNull(next)
        assertEquals("Show.S01E03.mkv", next!!.name)
        assertEquals("S01E03", next.episodeLabel)

        val nextTen = VlcEpisodeUtils.findNextEpisodeInFolder("Show.S01E03.mkv", entries)
        assertEquals("Show.S01E10.mkv", nextTen?.name)

        // Numeric ordering: 2 precedes 10
        assertTrue(VlcEpisodeUtils.compareNatural("2.mp4", "10.mp4") < 0)

        // Unrelated standalone movies in same folder should not prompt Play Next Episode
        val movies = listOf(
            VlcMediaEntry("Inception.mkv", "D:/Movies/Inception.mkv", isDirectory = false, extension = ".mkv"),
            VlcMediaEntry("Interstellar.mkv", "D:/Movies/Interstellar.mkv", isDirectory = false, extension = ".mkv")
        )
        assertNull(VlcEpisodeUtils.findNextEpisodeInFolder("Inception.mkv", movies))
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun ui_resumeBannerFloatsAtBottom_suppressesNextBanner_andStaysInteractiveWhenScrolled() {
        var resumedTapped = 0
        var dismissedTapped = 0

        val statusMidEpisode = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Cosmos S01E01",
            filename = "Cosmos.S01E01.mkv",
            timeSeconds = 15L,
            lengthSeconds = 2700L,
            audioTracks = listOf(VlcTrackInfo(1, "English"), VlcTrackInfo(2, "Japanese (AAC)")),
            subtitleTracks = listOf(VlcTrackInfo(4, "English (SRT)")),
            resumeState = VlcResumeState(
                filename = "Cosmos.S01E01.mkv",
                title = "Cosmos S01E01",
                timeSeconds = 1245L,
                lengthSeconds = 2700L,
                audioTrackId = 2,
                subtitleTrackId = 4
            ),
            nextEpisode = VlcNextEpisodeInfo(
                name = "Cosmos.S01E02.mkv",
                path = "/Simulated/Series/Cosmos.S01E02.mkv",
                episodeLabel = "S01E02",
                afterName = "Cosmos.S01E01.mkv",
                isFinished = true
            )
        )

        val actions = VlcActions(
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
            onResumePlayback = { resumedTapped++ },
            onDismissResumePrompt = { dismissedTapped++ },
            onPlayNextEpisode = {},
            onRefreshConnection = {}
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        isSimulatedMode = true,
                        vlcStatus = statusMidEpisode
                    ),
                    actions = actions
                )
            }
        }
        composeRule.waitForIdle()

        val resumeBounds = composeRule.onNodeWithTag("vlc_resume_banner")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        composeRule.onNodeWithText("Resume from 00:20:45").assertIsDisplayed()
        composeRule.onNodeWithText("Restores Japanese (AAC) • English (SRT)").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_next_episode_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_next_episode_chip").assertDoesNotExist()

        val cardBounds = composeRule.onNodeWithTag("vlc_track_info_card")
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        assertTrue(
            "Expected floating resume banner ($resumeBounds) below track artwork card ($cardBounds)",
            resumeBounds.top >= cardBounds.top
        )

        // Scroll down to bottom tuning card and confirm resume prompt stays visible and clickable without scrolling back up
        composeRule.onNodeWithTag("vlc_lazy_column")
            .performScrollToNode(hasTestTag("vlc_tuning_card"))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_resume_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_resume_play_button").performClick()
        composeRule.onNodeWithTag("vlc_resume_dismiss_button").performClick()
        assertEquals(1, resumedTapped)
        assertEquals(1, dismissedTapped)
    }

    @Test
    fun ui_stoppedAtZeroNotFinished_hidesBothNextEpisodeBannerAndRemovedCornerButton() {
        val stoppedAtStartStatus = VlcStatus(
            isConnected = true,
            state = PlaybackState.STOPPED,
            title = "Regular Show S01E03",
            filename = "Regular Show S01E03 Caffeinated Concert Tickets.mkv",
            timeSeconds = 0L,
            lengthSeconds = 683L,
            nextEpisode = VlcNextEpisodeInfo(
                name = "Regular Show S01E04 Death Punchies.mkv",
                path = "D:/Shows/Regular Show/Regular Show S01E04 Death Punchies.mkv",
                episodeLabel = "S01E04",
                afterName = "Regular Show S01E03 Caffeinated Concert Tickets.mkv",
                isFinished = false
            )
        )
        assertFalse(stoppedAtStartStatus.shouldHighlightNextEpisodeBanner)
        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        isSimulatedMode = true,
                        vlcStatus = stoppedAtStartStatus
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
        composeRule.onNodeWithTag("vlc_track_info_card").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_next_episode_chip").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_next_episode_banner").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun ui_trackArtworkCard_omitsCornerNextEpisodeChip() {
        val regularShowPlaying = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Regular Show S01E01",
            filename = "Regular Show S01E01 The Power.mkv",
            timeSeconds = 7L,
            lengthSeconds = 682L,
            nextEpisode = VlcNextEpisodeInfo(
                name = "Regular Show S01E02 Just Set Up The Chairs.mkv",
                path = "D:/Shows/Regular Show/Regular Show S01E02 Just Set Up The Chairs.mkv",
                episodeLabel = "S01E02",
                afterName = "Regular Show S01E01 The Power.mkv",
                isFinished = false
            )
        )
        composeRule.setContent {
            LazyAssTheme {
                satti.ibraheem.ui.screens.vlc.VlcTrackArtworkCard(
                    vlc = regularShowPlaying,
                    isPlaying = true,
                    isVideoMedia = true,
                    isCompactHeight = false,
                    artworkSize = androidx.compose.ui.unit.Dp(142f),
                    onOpenTracks = {},
                    onOpenPlaylist = {},
                    onOpenEndAction = {},
                    onOpenMediaBrowser = {},
                    onOpenTools = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_track_info_card").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_type_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_next_episode_chip").assertDoesNotExist()
    }

    @Test
    fun ui_nextEpisodeBanner_highlightsAtEof_andMediaBrowserShowsResumeBadgeAndNextCard() {
        var nextEpisodePath: String? = null
        val finishedStatus = VlcStatus(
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

        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        isSimulatedMode = true,
                        vlcStatus = finishedStatus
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
                        onPlayNextEpisode = { nextEpisodePath = it },
                        onRefreshConnection = {}
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_lazy_column")
            .performScrollToNode(hasTestTag("vlc_tuning_card"))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_next_episode_banner").assertIsDisplayed()
        composeRule.onNodeWithText("EPISODE FINISHED").assertIsDisplayed()
        composeRule.onNodeWithText("Cosmos.S01E02.mkv").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_play_next_episode_button").performClick()
        assertEquals("/Simulated/Series/Cosmos.S01E02.mkv", nextEpisodePath)
    }

    @Test
    fun mediaBrowserSheet_rendersResumeBadgeAndPlayNextEpisodeCard() {
        var browserPlayedNext: String? = null
        val browse = VlcMediaBrowseResult(
            currentFolder = "/Simulated/Series",
            entries = listOf(
                VlcMediaEntry(
                    name = "Cosmos.S01E01.mkv",
                    path = "/Simulated/Series/Cosmos.S01E01.mkv",
                    isDirectory = false,
                    extension = ".mkv",
                    mediaKind = "video",
                    resumeTimeSeconds = 750L,
                    lengthSeconds = 2700L
                ),
                VlcMediaEntry(
                    name = "Cosmos.S01E02.mkv",
                    path = "/Simulated/Series/Cosmos.S01E02.mkv",
                    isDirectory = false,
                    extension = ".mkv",
                    mediaKind = "video"
                )
            ),
            recent = listOf(
                VlcRecentMediaItem(
                    target = "/Simulated/Series/Cosmos.S01E01.mkv",
                    name = "Cosmos.S01E01.mkv",
                    mediaType = "file",
                    resumeTimeSeconds = 750L,
                    lengthSeconds = 2700L
                )
            ),
            nextEpisode = VlcNextEpisodeInfo(
                name = "Cosmos.S01E02.mkv",
                path = "/Simulated/Series/Cosmos.S01E02.mkv",
                episodeLabel = "S01E02",
                afterName = "Cosmos.S01E01.mkv"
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
                    onPlayNextEpisode = { browserPlayedNext = it },
                    vlc = VlcStatus(isConnected = true, state = PlaybackState.PLAYING, filename = "Cosmos.S01E01.mkv")
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_browser_next_episode_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_Cosmos.S01E01.mkv").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_resume_badge_Cosmos.S01E01.mkv", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Resume 00:12:30").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_browser_play_next_episode_button").performScrollTo().performClick()
        assertEquals("/Simulated/Series/Cosmos.S01E02.mkv", browserPlayedNext)

        composeRule.onNodeWithTag("vlc_media_tab_recent").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_recent_item_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_recent_resume_badge_0", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun regularShow_episodes_and_quickPlayerCard_exposeNextEpisodeAtPlaybackStart() {
        val regularShowFiles = listOf(
            "Regular Show S01E01 The Power.mkv",
            "Regular Show S01E02 Just Set Up The Chairs.mkv",
            "Regular Show S01E03 Caffeinated Concert Tickets.mkv",
            "Regular Show S01E04 Death Punchies.mkv",
            "Regular Show S01E05 Free Cake.mkv",
            "Regular Show S01E06 Meat Your Maker.mkv",
            "Regular Show S01E07 Grilled Cheese Deluxe.mkv",
            "Regular Show S01E08 The Unicorns Have Got to Go.mkv",
            "Regular Show S01E09 Prank Callers.mkv",
            "Regular Show S01E10 Don.mkv",
            "Regular Show S01E11 Rigby's Body.mkv",
            "Regular Show S01E12 Mordecai and the Rigbys.mkv"
        )
        val entries = regularShowFiles.map { name ->
            VlcMediaEntry(name = name, path = "D:/Shows/Regular Show/$name", isDirectory = false, extension = ".mkv")
        }
        val nextAfterFirst = VlcEpisodeUtils.findNextEpisodeInFolder(regularShowFiles.first(), entries)
        assertNotNull(nextAfterFirst)
        assertEquals("Regular Show S01E02 Just Set Up The Chairs.mkv", nextAfterFirst!!.name)
        assertEquals("S01E02", nextAfterFirst.episodeLabel)

        val nextAfterNine = VlcEpisodeUtils.findNextEpisodeInFolder("Regular Show S01E09 Prank Callers.mkv", entries)
        assertEquals("Regular Show S01E10 Don.mkv", nextAfterNine?.name)

        // VlcStatusMerger keeps nextEpisode across transient updates while same episode title plays
        val currentStatus = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "The Power",
            filename = "Regular Show S01E01 The Power.mkv",
            timeSeconds = 5L,
            lengthSeconds = 680L,
            nextEpisode = nextAfterFirst
        )
        val transientWithoutNext = currentStatus.copy(filename = "", timeSeconds = 6L, nextEpisode = null)
        val merged = satti.ibraheem.data.VlcStatusMerger.merge(
            current = currentStatus,
            incoming = transientWithoutNext,
            keepPendingVideoTools = false
        )
        assertEquals("Regular Show S01E02 Just Set Up The Chairs.mkv", merged.nextEpisode?.name)

        var quickCardTappedPath: String? = null
        composeRule.setContent {
            LazyAssTheme {
                satti.ibraheem.ui.components.dashboard.VlcQuickPlayerCard(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        vlcStatus = currentStatus
                    ),
                    onTogglePlayPause = {},
                    onStop = {},
                    onNext = {},
                    onPrevious = {},
                    onSeekDelta = {},
                    onOpenFullVlc = {},
                    onPlayNextEpisode = { quickCardTappedPath = it }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_quick_next_episode_button").assertIsDisplayed()
        composeRule.onNodeWithText("Next Episode • S01E02").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_quick_next_episode_button").performClick()
        assertEquals("D:/Shows/Regular Show/Regular Show S01E02 Just Set Up The Chairs.mkv", quickCardTappedPath)
    }

    @Test
    fun episodeUtils_strippedTitleMatchesFullEpisodeFile_andRejectsUnrelatedMovie() {
        val regFolder = "C:\\Users\\iabdelrahim\\Videos\\Regular Show 2010 Season 1 Complete 720p WEBRip x264 [i_c]"
        val regFiles = listOf(
            "Regular Show S01E01 The Power.mkv",
            "Regular Show S01E02 Just Set Up The Chairs.mkv",
            "Regular Show S01E03 Caffeinated Concert Tickets.mkv"
        )
        val entries = regFiles.map { name ->
            VlcMediaEntry(name = name, path = "$regFolder\\$name", isDirectory = false, extension = ".mkv")
        }

        // Stripped title without .mkv or episode subtitle still matches S01E01 -> returns S01E02
        val nextFromStrippedTitle = VlcEpisodeUtils.findNextEpisodeInFolder("Regular Show S01E01", entries)
        assertNotNull(nextFromStrippedTitle)
        assertEquals("Regular Show S01E02 Just Set Up The Chairs.mkv", nextFromStrippedTitle!!.name)
        assertEquals("S01E02", nextFromStrippedTitle.episodeLabel)

        val browseWithEntries = VlcMediaBrowseResult(
            currentFolder = regFolder,
            entries = entries,
            nextEpisode = nextFromStrippedTitle
        )
        val playingStripped = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Regular Show S01E01",
            filename = "",
            timeSeconds = 7L,
            lengthSeconds = 682L
        )
        val resolvedFromBrowse = VlcEpisodeUtils.resolveNextEpisodeFromBrowse(playingStripped, browseWithEntries)
        assertEquals("Regular Show S01E02 Just Set Up The Chairs.mkv", resolvedFromBrowse?.name)

        // Playing an unrelated standalone movie must NOT pick up Regular Show's browse.nextEpisode
        val playingMovie = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Inception",
            filename = "Inception.mkv",
            timeSeconds = 30L,
            lengthSeconds = 7200L
        )
        assertNull(VlcEpisodeUtils.resolveNextEpisodeFromBrowse(playingMovie, browseWithEntries))
    }

    @Test
    fun repository_nextEpisodeFallback_syncsFromAllowedFoldersOnce_andSkipsWhenServerProvidesNext() = runBlocking {
        val regFolder = "C:\\Users\\iabdelrahim\\Videos\\Regular Show 2010 Season 1 Complete 720p WEBRip x264 [i_c]"
        val videosRoot = "C:\\Users\\iabdelrahim\\Videos"
        val browseCalls = CopyOnWriteArrayList<String>()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val folderParam = req.url.queryParameter("folder").orEmpty()
                if (req.url.encodedPath == "/vlc/media/browse") {
                    browseCalls.add(folderParam)
                }
                val body = when {
                    req.url.encodedPath == "/vlc/media/browse" && folderParam.isBlank() -> """
                        {
                          "current_folder": null,
                          "folders": [
                            {"name": "Videos", "path": "C:\\Users\\iabdelrahim\\Videos"}
                          ],
                          "entries": [],
                          "recent": []
                        }
                    """.trimIndent()
                    req.url.encodedPath == "/vlc/media/browse" &&
                        folderParam.replace('/', '\\').equals(videosRoot, ignoreCase = true) -> """
                        {
                          "current_folder": "C:\\Users\\iabdelrahim\\Videos",
                          "folders": [],
                          "entries": [
                            {
                              "name": "Regular Show 2010 Season 1 Complete 720p WEBRip x264 [i_c]",
                              "path": "C:\\Users\\iabdelrahim\\Videos\\Regular Show 2010 Season 1 Complete 720p WEBRip x264 [i_c]",
                              "entry_type": "dir",
                              "media_kind": "dir"
                            }
                          ],
                          "recent": []
                        }
                    """.trimIndent()
                    req.url.encodedPath == "/vlc/media/browse" &&
                        folderParam.replace('/', '\\').equals(regFolder, ignoreCase = true) -> """
                        {
                          "current_folder": "C:\\Users\\iabdelrahim\\Videos\\Regular Show 2010 Season 1 Complete 720p WEBRip x264 [i_c]",
                          "folders": [],
                          "entries": [
                            {
                              "name": "Regular Show S01E01 The Power.mkv",
                              "path": "C:\\Users\\iabdelrahim\\Videos\\Regular Show 2010 Season 1 Complete 720p WEBRip x264 [i_c]\\Regular Show S01E01 The Power.mkv",
                              "entry_type": "file",
                              "media_kind": "video",
                              "extension": "mkv"
                            },
                            {
                              "name": "Regular Show S01E02 Just Set Up The Chairs.mkv",
                              "path": "C:\\Users\\iabdelrahim\\Videos\\Regular Show 2010 Season 1 Complete 720p WEBRip x264 [i_c]\\Regular Show S01E02 Just Set Up The Chairs.mkv",
                              "entry_type": "file",
                              "media_kind": "video",
                              "extension": "mkv"
                            }
                          ],
                          "recent": []
                        }
                    """.trimIndent()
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
        val profile = PcProfile(
            id = 88L,
            name = "IT09",
            host = "192.168.1.88",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-88", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        // When server status omits next_episode, client resolves it via Shared Media Folders once
        val statusWithoutNext = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Regular Show S01E01",
            filename = "",
            timeSeconds = 7L,
            lengthSeconds = 682L,
            nextEpisode = null
        )
        playbackRepo.updateStatus(statusWithoutNext)
        awaitCondition { playbackRepo.vlcStatus.value.nextEpisode != null }

        assertEquals("Regular Show S01E02 Just Set Up The Chairs.mkv", playbackRepo.vlcStatus.value.nextEpisode?.name)
        assertEquals("S01E02", playbackRepo.vlcStatus.value.nextEpisode?.episodeLabel)
        val callsAfterFirstResolve = browseCalls.size
        assertTrue(callsAfterFirstResolve in 1..3)

        // Subsequent status ticks keep nextEpisode without issuing any additional browse requests
        playbackRepo.updateStatus(statusWithoutNext.copy(timeSeconds = 8L))
        playbackRepo.updateStatus(statusWithoutNext.copy(timeSeconds = 9L))
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(callsAfterFirstResolve, browseCalls.size)

        // Reset to stopped, then play an episode where server ALREADY includes next_episode -> 0 browse requests
        browseCalls.clear()
        playbackRepo.updateStatus(VlcStatus(isConnected = true, state = PlaybackState.STOPPED))
        val directNext = VlcNextEpisodeInfo(
            name = "Regular Show S01E04 Death Punchies.mkv",
            path = "$regFolder\\Regular Show S01E04 Death Punchies.mkv",
            episodeLabel = "S01E04",
            afterName = "Regular Show S01E03 Caffeinated Concert Tickets.mkv"
        )
        playbackRepo.updateStatus(
            VlcStatus(
                isConnected = true,
                state = PlaybackState.PLAYING,
                title = "Regular Show S01E03",
                filename = "Regular Show S01E03 Caffeinated Concert Tickets.mkv",
                timeSeconds = 5L,
                lengthSeconds = 680L,
                nextEpisode = directNext
            )
        )
        Thread.sleep(450L)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, browseCalls.size)
        assertEquals("S01E04", playbackRepo.vlcStatus.value.nextEpisode?.episodeLabel)
    }

    @Test
    fun repository_stopOrOffline_clearsDismissedResume_soSameFileOffersResumeAgain() = runBlocking {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val body = when (req.url.encodedPath) {
                    "/vlc/resume/dismiss" -> """{"status":"dismissed"}"""
                    "/vlc/resume" -> """{"status":"resumed","time_seconds":1245}"""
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
        val profile = PcProfile(
            id = 91L,
            name = "LivingRoom",
            host = "192.168.1.91",
            agentPort = 5000,
            vlcPort = 8080,
            authToken = "tok",
            useHttps = false
        )
        playbackRepo.setDeviceIdentity("dev-91", "Pixel")
        playbackRepo.setActiveProfile(profile, simulated = false)

        val savedResume = VlcResumeState(
            filename = "Regular Show S01E01 The Power.mkv",
            title = "Regular Show S01E01",
            timeSeconds = 420L,
            lengthSeconds = 682L
        )
        val activePlaying = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Regular Show S01E01",
            filename = "Regular Show S01E01 The Power.mkv",
            timeSeconds = 5L,
            lengthSeconds = 682L,
            resumeState = savedResume
        )
        playbackRepo.updateStatus(activePlaying)
        assertNotNull(playbackRepo.vlcStatus.value.resumeState)

        // Dismiss while playing suppresses repeat SSE ticks for the current playback session
        playbackRepo.dismissResumePrompt()
        awaitCondition { playbackRepo.vlcStatus.value.resumeState == null }
        playbackRepo.updateStatus(activePlaying.copy(timeSeconds = 6L))
        assertNull(playbackRepo.vlcStatus.value.resumeState)

        // Transition to STOPPED (or offline) must reset client suppression so reopening the exact same file works
        playbackRepo.updateStatus(VlcStatus(isConnected = true, state = PlaybackState.STOPPED))
        playbackRepo.updateStatus(activePlaying.copy(timeSeconds = 4L))
        assertNotNull(playbackRepo.vlcStatus.value.resumeState)
        assertEquals(420L, playbackRepo.vlcStatus.value.resumeState?.timeSeconds)

        // Single-instance restart without STOPPED gap: dismiss at t=180s, then restart to t=2s -> suppression clears
        playbackRepo.dismissResumePrompt()
        awaitCondition { playbackRepo.vlcStatus.value.resumeState == null }
        playbackRepo.updateStatus(activePlaying.copy(timeSeconds = 180L, resumeState = null))
        playbackRepo.updateStatus(activePlaying.copy(timeSeconds = 2L, resumeState = savedResume))
        assertNotNull(playbackRepo.vlcStatus.value.resumeState)
        assertEquals(420L, playbackRepo.vlcStatus.value.resumeState?.timeSeconds)
    }

    @Test
    fun quickPlayerCard_displaysResumeBanner_andTriggersResumeAndDismissCallbacks() {
        var resumeTapped = 0
        var dismissTapped = 0
        val statusWithResume = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Regular Show S01E01",
            filename = "Regular Show S01E01 The Power.mkv",
            timeSeconds = 10L,
            lengthSeconds = 2700L,
            resumeState = VlcResumeState(
                filename = "Regular Show S01E01 The Power.mkv",
                title = "Regular Show S01E01",
                timeSeconds = 1245L,
                lengthSeconds = 2700L
            )
        )

        composeRule.setContent {
            LazyAssTheme {
                satti.ibraheem.ui.components.dashboard.VlcQuickPlayerCard(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        vlcStatus = statusWithResume
                    ),
                    onTogglePlayPause = {},
                    onStop = {},
                    onNext = {},
                    onPrevious = {},
                    onSeekDelta = {},
                    onOpenFullVlc = {},
                    onResumePlayback = { resumeTapped++ },
                    onDismissResumePrompt = { dismissTapped++ }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_quick_resume_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Resume from 00:20:45").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_quick_resume_button").performClick()
        composeRule.onNodeWithTag("vlc_quick_resume_dismiss").performClick()
        assertEquals(1, resumeTapped)
        assertEquals(1, dismissTapped)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun ui_resumeOverlay_swipeToDismiss_removesBannerCompletely() {
        var resumeState by mutableStateOf<VlcResumeState?>(
            VlcResumeState(
                filename = "Show.S01E01.mkv",
                title = "Show S01E01",
                timeSeconds = 900L,
                lengthSeconds = 2700L
            )
        )
        var dismissCount = 0

        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        vlcStatus = VlcStatus(
                            isConnected = true,
                            state = PlaybackState.PLAYING,
                            title = "Show S01E01",
                            filename = "Show.S01E01.mkv",
                            timeSeconds = 8L,
                            lengthSeconds = 2700L,
                            resumeState = resumeState
                        )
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
                        onDismissResumePrompt = {
                            dismissCount++
                            resumeState = null
                        },
                        onRefreshConnection = {}
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_resume_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_resume_banner").performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        assertEquals(1, dismissCount)
        composeRule.onNodeWithTag("vlc_resume_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun ui_nextEpisodeOverlay_dismissButtonAndSwipeCollapseToPill_tapExpandsAndSwipeHidesPill() {
        val finishedStatus = VlcStatus(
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

        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        isSimulatedMode = true,
                        vlcStatus = finishedStatus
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

        // Pressing X collapses Next Episode banner into the compact floating pill
        composeRule.onNodeWithTag("vlc_next_episode_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_next_episode_dismiss_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_next_episode_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertIsDisplayed()
        composeRule.onNodeWithText("Up Next • S01E02").assertIsDisplayed()

        // Tapping the pill re-expands the full Next Episode banner
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_next_episode_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertDoesNotExist()

        // Horizontal swipe must NOT collapse the banner (keeps HorizontalPager free for tab switching)
        composeRule.onNodeWithTag("vlc_next_episode_banner").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_next_episode_banner").assertIsDisplayed()

        // Swiping down on the banner collapses it into the pill
        composeRule.onNodeWithTag("vlc_next_episode_banner").performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_next_episode_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertIsDisplayed()

        // Swiping down on the pill hides it completely for this episode
        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_next_episode_collapsed_pill").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_next_episode_banner").assertDoesNotExist()
    }
}
