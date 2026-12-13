package satti.ibraheem

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcMediaFolder
import satti.ibraheem.model.VlcPlaylistItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.network.CompanionUpdateInfo
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.actions.SettingsActions
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.ui.components.SettingsDialog
import satti.ibraheem.ui.components.dashboard.PowerControlGrid
import satti.ibraheem.ui.components.dashboard.ShutdownTimerBanner
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.screens.GuideScreen
import satti.ibraheem.ui.screens.VlcEndActionBanner
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.screens.vlc.VlcEndActionSheet
import satti.ibraheem.ui.screens.vlc.VlcMediaBrowserSheet
import satti.ibraheem.ui.screens.vlc.VlcPlaylistSheet
import satti.ibraheem.ui.screens.vlc.VlcToolsSheet
import satti.ibraheem.ui.screens.vlc.VlcTrackSelectorSheet
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcTrackSelectorSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun unreportedSubtitleState_doesNotShowDisableSubtitlesAsSelected() {
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            subtitleTracks = listOf(
                VlcTrackInfo(id = 2, name = "English", isSelected = false),
                VlcTrackInfo(id = 3, name = "Arabic", isSelected = false)
            ),
            currentSubtitleTrackId = -1,
            hasReportedSubtitleTrack = false
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcTrackSelectorSheet(
                    show = true,
                    vlc = status,
                    onDismiss = {},
                    onSetAudioTrack = {},
                    onSetSubtitleTrack = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_subtitle_unreported_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_subtitle_disable").assertIsDisplayed()
        composeRule.onNodeWithText("English").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithContentDescription("Selected").fetchSemanticsNodes().size)
    }

    @Test
    fun explicitlyDisabledSubtitles_marksDisableSubtitlesAsSelected() {
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            subtitleTracks = listOf(
                VlcTrackInfo(id = 2, name = "English", isSelected = false)
            ),
            currentSubtitleTrackId = -1,
            hasReportedSubtitleTrack = true
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcTrackSelectorSheet(
                    show = true,
                    vlc = status,
                    onDismiss = {},
                    onSetAudioTrack = {},
                    onSetSubtitleTrack = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_subtitle_unreported_hint").assertDoesNotExist()
        assertEquals(1, composeRule.onAllNodesWithContentDescription("Selected").fetchSemanticsNodes().size)
    }

    @Test
    fun activeSubtitleTrack_marksOnlyMatchingTrackAsSelected() {
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            subtitleTracks = listOf(
                VlcTrackInfo(id = 2, name = "English", isSelected = true),
                VlcTrackInfo(id = 3, name = "Arabic", isSelected = false)
            ),
            currentSubtitleTrackId = 2,
            hasReportedSubtitleTrack = true
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcTrackSelectorSheet(
                    show = true,
                    vlc = status,
                    onDismiss = {},
                    onSetAudioTrack = {},
                    onSetSubtitleTrack = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_subtitle_unreported_hint").assertDoesNotExist()
        assertEquals(1, composeRule.onAllNodesWithContentDescription("Selected").fetchSemanticsNodes().size)
    }

    @Test
    fun vlcInstanceWarningBanner_displaysMultiWindowNoticeWhenReported() {
        composeRule.setContent {
            LazyAssTheme {
                satti.ibraheem.ui.screens.VlcInstanceWarningBanner(
                    instanceCount = 2,
                    isVlcHttpConnected = true,
                    message = "2 VLC windows detected — remote controls only apply to the first window on port 8080.",
                    onRefresh = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_instance_warning_banner").assertIsDisplayed()
        composeRule.onNodeWithText("2 VLC Windows Open").assertIsDisplayed()
        composeRule.onNodeWithText("2 VLC windows detected — remote controls only apply to the first window on port 8080.")
            .assertIsDisplayed()
    }

    @Test
    fun vlcEndActionBanner_displaysCountdownAndInvokesCancel() {
        var cancelled = false
        composeRule.setContent {
            LazyAssTheme {
                VlcEndActionBanner(
                    endAction = VlcEndActionState(
                        armed = true,
                        action = PowerAction.SLEEP,
                        mode = VlcEndActionMode.AFTER_PLAYLIST,
                        countdownSecondsRemaining = 18
                    ),
                    onOpenSheet = {},
                    onCancel = { cancelled = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Sleep in 18s").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_cancel_button").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun vlcEndActionSheet_blocksGuestAndShowsRepeatWarningForAdmin() {
        composeRule.setContent {
            LazyAssTheme {
                VlcEndActionSheet(
                    show = true,
                    vlc = VlcStatus(isConnected = true, repeatEnabled = true),
                    isAdmin = false,
                    isSimulatedMode = false,
                    onDismiss = {},
                    onArmEndAction = { _, _ -> },
                    onCancelEndAction = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_admin_notice").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_repeat_warning").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_arm_button").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun vlcEndActionSheet_adminCanSelectModeAndArmAction() {
        var armedAction: PowerAction? = null
        var armedMode: VlcEndActionMode? = null
        composeRule.setContent {
            LazyAssTheme {
                VlcEndActionSheet(
                    show = true,
                    vlc = VlcStatus(isConnected = true, loopEnabled = true),
                    isAdmin = true,
                    isSimulatedMode = false,
                    onDismiss = {},
                    onArmEndAction = { action, mode ->
                        armedAction = action
                        armedMode = mode
                    },
                    onCancelEndAction = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_admin_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_end_action_repeat_warning").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_mode_after_track").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_end_action_repeat_warning").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_end_action_choice_shutdown").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_end_action_arm_button")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        assertEquals(PowerAction.SHUTDOWN, armedAction)
        assertEquals(VlcEndActionMode.AFTER_TRACK, armedMode)
    }

    @Test
    fun vlcToolsSheet_invokesAspectRatioAndCropCallbacks_withoutSyncDelayControls() {
        val selectedAspects = mutableListOf<String>()
        var aspectCycled = false
        var cropCycled = false
        var cropReset = false

        composeRule.setContent {
            LazyAssTheme {
                VlcToolsSheet(
                    show = true,
                    vlc = VlcStatus(
                        isConnected = true,
                        aspectRatio = "16:9",
                        cropRatio = "4:3"
                    ),
                    onDismiss = {},
                    onSetAspectRatio = { selectedAspects.add(it) },
                    onCycleAspectRatio = { aspectCycled = true },
                    onCycleCrop = { cropCycled = true },
                    onResetCrop = { cropReset = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_audio_delay_value").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_subtitle_delay_value").assertDoesNotExist()

        composeRule.onNodeWithTag("vlc_aspect_ratio_4_3").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_aspect_ratio_default").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_aspect_ratio_cycle").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_crop_cycle_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_crop_reset_button").performScrollTo().performClick()

        assertEquals(listOf("4:3", "default"), selectedAspects)
        assertTrue(aspectCycled)
        assertTrue(cropCycled)
        assertTrue(cropReset)
    }

    @Test
    fun vlcMediaBrowserSheet_navigatesFoldersAndPlaysStreamUrl() {
        val browsedPaths = mutableListOf<String?>()
        val openedFiles = mutableListOf<Pair<String, Boolean>>()
        val openedStreams = mutableListOf<Pair<String, Boolean>>()

        composeRule.setContent {
            LazyAssTheme {
                VlcMediaBrowserSheet(
                    show = true,
                    browse = VlcMediaBrowseResult(
                        currentFolder = "D:/Movies",
                        rootFolder = "D:/Movies",
                        parentFolder = null,
                        folders = listOf(VlcMediaFolder("Movies", "D:/Movies")),
                        entries = listOf(
                            VlcMediaEntry("Action", "D:/Movies/Action", isDirectory = true),
                            VlcMediaEntry("Dune.mkv", "D:/Movies/Dune.mkv", isDirectory = false, sizeBytes = 2048L, extension = ".mkv")
                        )
                    ),
                    isLoading = false,
                    onDismiss = {},
                    onBrowse = { browsedPaths.add(it) },
                    onOpenMediaPath = { path, enqueue -> openedFiles.add(path to enqueue) },
                    onOpenStreamUrl = { url, enqueue -> openedStreams.add(url to enqueue) }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_media_enqueue_Dune.mkv").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_media_up_button").performScrollTo().performClick()

        composeRule.onNodeWithTag("vlc_media_tab_stream").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_stream_url_input").performScrollTo()
            .performTextInput("https://streams.videolan.org/streams/mp4/sample.mp4")
        composeRule.onNodeWithTag("vlc_stream_queue_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_stream_play_button").performScrollTo().performClick()

        assertTrue(openedFiles.contains("D:/Movies/Dune.mkv" to true))
        assertTrue(browsedPaths.contains(null))
        assertEquals(
            listOf(
                "https://streams.videolan.org/streams/mp4/sample.mp4" to true,
                "https://streams.videolan.org/streams/mp4/sample.mp4" to false
            ),
            openedStreams
        )
    }

    @Test
    fun vlcMediaBrowserSheet_displaysMediaTypeBadgesAndLoadsSubtitleOnTap() {
        val loadedSubtitles = mutableListOf<String>()
        val openedFiles = mutableListOf<Pair<String, Boolean>>()

        composeRule.setContent {
            LazyAssTheme {
                VlcMediaBrowserSheet(
                    show = true,
                    browse = VlcMediaBrowseResult(
                        currentFolder = "D:/Media",
                        rootFolder = "D:/Media",
                        parentFolder = null,
                        folders = listOf(VlcMediaFolder("Media", "D:/Media")),
                        entries = listOf(
                            VlcMediaEntry("Movie.mkv", "D:/Media/Movie.mkv", isDirectory = false, sizeBytes = 4096L, extension = "mkv", mediaKind = "video"),
                            VlcMediaEntry("Track.flac", "D:/Media/Track.flac", isDirectory = false, sizeBytes = 2048L, extension = "flac", mediaKind = "audio"),
                            VlcMediaEntry("Movie.en.srt", "D:/Media/Movie.en.srt", isDirectory = false, sizeBytes = 512L, extension = "srt", mediaKind = "subtitle"),
                            VlcMediaEntry("Queue.m3u8", "D:/Media/Queue.m3u8", isDirectory = false, sizeBytes = 256L, extension = "m3u8", mediaKind = "playlist")
                        )
                    ),
                    isLoading = false,
                    onDismiss = {},
                    onBrowse = {},
                    onOpenMediaPath = { path, enqueue -> openedFiles.add(path to enqueue) },
                    onOpenStreamUrl = { _, _ -> },
                    onLoadSubtitlePath = { loadedSubtitles.add(it) },
                    vlc = VlcStatus(
                        isConnected = true,
                        state = PlaybackState.PLAYING,
                        title = "Movie",
                        lengthSeconds = 120L,
                        subtitleTracks = listOf(VlcTrackInfo(id = 4, name = "Movie.en.srt", isSelected = true)),
                        currentSubtitleTrackId = 4,
                        hasReportedSubtitleTrack = true,
                        activeExternalSubtitle = "Movie.en.srt"
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_media_active_subtitle_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_Movie.mkv").performScrollTo()
        composeRule.onNodeWithTag("vlc_media_type_badge_Movie.mkv", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Video", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("vlc_media_entry_Track.flac").performScrollTo()
        composeRule.onNodeWithTag("vlc_media_type_badge_Track.flac", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Audio", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("vlc_media_entry_Movie.en.srt").performScrollTo()
        composeRule.onNodeWithTag("vlc_media_type_badge_Movie.en.srt", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_active_badge_Movie.en.srt", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Subtitle", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Active", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("vlc_media_entry_Queue.m3u8").performScrollTo()
        composeRule.onNodeWithTag("vlc_media_type_badge_Queue.m3u8", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Playlist", useUnmergedTree = true).assertIsDisplayed()

        // Subtitle entry should not show the queue button; tapping it invokes onLoadSubtitlePath
        composeRule.onNodeWithTag("vlc_media_enqueue_Movie.en.srt").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_media_entry_Movie.en.srt").performScrollTo().performClick()

        assertEquals(listOf("D:/Media/Movie.en.srt"), loadedSubtitles)
        assertTrue(openedFiles.isEmpty())
    }

    @Test
    fun vlcMediaBrowserSheet_limitsRecentTo4AndInvokesRemoveAndClearAll() {
        val removedItems = mutableListOf<Pair<String, String>>()
        var clearedAll = false
        val sixRecent = (1..6).map { idx ->
            satti.ibraheem.model.VlcRecentMediaItem(
                target = "D:/Movies/Movie$idx.mkv",
                name = "Movie$idx.mkv",
                mediaType = "file"
            )
        }

        composeRule.setContent {
            LazyAssTheme {
                VlcMediaBrowserSheet(
                    show = true,
                    browse = VlcMediaBrowseResult(recent = sixRecent),
                    isLoading = false,
                    onDismiss = {},
                    onBrowse = {},
                    onOpenMediaPath = { _, _ -> },
                    onOpenStreamUrl = { _, _ -> },
                    onRemoveRecent = { target, type -> removedItems.add(target to type) },
                    onClearRecent = { clearedAll = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_media_tab_recent").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_recent_item_0").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_recent_item_3").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_recent_item_4").assertDoesNotExist()

        composeRule.onNodeWithTag("vlc_recent_remove_1").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_recent_clear_all").performScrollTo().performClick()

        assertEquals(listOf("D:/Movies/Movie2.mkv" to "file"), removedItems)
        assertTrue(clearedAll)
    }

    @Test
    fun vlcScreen_showsOfflineLaunchCardAndTriggersLaunch() {
        var launched = false
        val profile = PcProfile(
            id = 1L,
            name = "Gaming PC",
            host = "192.168.1.50",
            agentPort = 5000,
            useHttps = false
        )
        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        isSimulatedMode = false,
                        vlcStatus = VlcStatus(isConnected = false, vlcInstalled = true)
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
                        onLaunchVlc = { launched = true },
                        onRefreshConnection = {}
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_offline_launch_card").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_launch_button").assertIsEnabled().performClick()
        assertTrue(launched)
    }

    @Test
    fun vlcPlaylistSheet_removesSingleItemAndClearsAllWithoutDismissingOnRemove() {
        val removedIds = mutableListOf<String>()
        var clearedAll = false
        var dismissed = false
        val items = listOf(
            VlcPlaylistItem(id = "1", name = "First Episode", durationSeconds = 1400, isCurrent = true),
            VlcPlaylistItem(id = "2", name = "Second Episode", durationSeconds = 1500, isCurrent = false)
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcPlaylistSheet(
                    show = true,
                    playlist = items,
                    isLoading = false,
                    onPlayItem = {},
                    onRemoveItem = { removedIds.add(it) },
                    onClearPlaylist = { clearedAll = true },
                    onRefresh = {},
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_playlist_item_1").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_playlist_item_2").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_playlist_remove_2").performClick()

        assertEquals(listOf("2"), removedIds)
        assertTrue(!dismissed)

        composeRule.onNodeWithTag("vlc_playlist_clear_all").assertIsDisplayed().performClick()
        assertTrue(clearedAll)
    }

    @Test
    fun vlcPlaylistSheet_hidesClearAllWhenPlaylistEmpty() {
        composeRule.setContent {
            LazyAssTheme {
                VlcPlaylistSheet(
                    show = true,
                    playlist = emptyList(),
                    isLoading = false,
                    onPlayItem = {},
                    onRemoveItem = {},
                    onClearPlaylist = {},
                    onRefresh = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_playlist_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_playlist_clear_all").assertDoesNotExist()
    }

    @Test
    fun guideScreen_rendersSimplifiedInstallerQuickStartAndAllTabs() {
        composeRule.setContent {
            LazyAssTheme {
                GuideScreen()
            }
        }
        composeRule.waitForIdle()

        // Quick Start is the default tab and avoids developer/CLI setup steps
        composeRule.onNodeWithTag("guide_tab_start").assertIsDisplayed()
        composeRule.onNodeWithTag("quick_start_guide_card").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("pip install", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("pyinstaller", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("guide_tab_vlc").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_web_setup_card").assertIsDisplayed()

        composeRule.onNodeWithTag("guide_tab_shortcuts").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("qs_tiles_guide_card").assertIsDisplayed()

        composeRule.onNodeWithTag("guide_tab_help").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("security_overview_card").assertIsDisplayed()
    }

    @Test
    fun powerControlGrid_rendersFiveActionsWithoutScreenToggle() {
        val selected = mutableListOf<PowerAction>()
        composeRule.setContent {
            LazyAssTheme {
                PowerControlGrid(
                    isGuest = false,
                    onActionSelected = { selected.add(it) }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("power_screen_off_button").assertDoesNotExist()
        composeRule.onNodeWithTag("power_shutdown_button").assertIsDisplayed()
        composeRule.onNodeWithTag("power_hibernate_button").assertIsDisplayed()
        composeRule.onNodeWithTag("power_sleep_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("power_restart_button").assertIsDisplayed()
        composeRule.onNodeWithTag("power_lock_button").assertIsDisplayed().performClick()

        assertEquals(listOf(PowerAction.SLEEP, PowerAction.LOCK), selected)
    }

    @Test
    fun pullToRefresh_dashboard_triggersOnRefreshViaSwipeDown() {
        var dashboardRefreshes = 0
        val profile = PcProfile(id = 1L, name = "Studio PC", host = "192.168.1.50")

        composeRule.setContent {
            LazyAssTheme {
                DashboardScreen(
                    state = LazyAssUiState(
                        selectedProfile = profile,
                        profiles = listOf(profile),
                        isCompanionOnline = true
                    ),
                    actions = DashboardActions(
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
                        onRefreshConnection = { dashboardRefreshes++ },
                        onOpenConnectionDetails = {},
                        onNavigateToVlc = {},
                        onNavigateToProfiles = {}
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dashboard_pull_to_refresh").performTouchInput {
            swipeDown(startY = height * 0.2f, endY = height * 0.9f)
        }
        composeRule.waitForIdle()
        assertEquals(1, dashboardRefreshes)
    }

    @Test
    fun pullToRefresh_vlc_triggersOnRefreshViaSwipeDown() {
        var vlcRefreshes = 0
        val profile = PcProfile(id = 1L, name = "Studio PC", host = "192.168.1.50")

        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        selectedProfile = profile,
                        profiles = listOf(profile),
                        isCompanionOnline = true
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
                        onRefreshConnection = { vlcRefreshes++ }
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_pull_to_refresh").performTouchInput {
            swipeDown(startY = height * 0.2f, endY = height * 0.9f)
        }
        composeRule.waitForIdle()
        assertEquals(1, vlcRefreshes)
    }

    @Test
    fun powerConfirmationDialog_restart_showsScheduleTimerAndPassesSelectedDelay() {
        var confirmedDelay: Int? = null
        composeRule.setContent {
            LazyAssTheme {
                PowerConfirmationDialog(
                    action = PowerAction.RESTART,
                    pcName = "Studio PC",
                    deviceRole = "admin",
                    onConfirm = { delay -> confirmedDelay = delay },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("SCHEDULE TIMER").assertIsDisplayed()
        composeRule.onNodeWithTag("power_timer_option_30").performClick()
        composeRule.onNodeWithText("Schedule Restart").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_power_action_button").performClick()
        composeRule.waitForIdle()

        assertEquals(30, confirmedDelay)
    }

    @Test
    fun shutdownTimerBanner_restart_displaysRestartScheduled() {
        var cancelled = false
        composeRule.setContent {
            LazyAssTheme {
                ShutdownTimerBanner(
                    secondsRemaining = 900,
                    action = PowerAction.RESTART,
                    onCancel = { cancelled = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shutdown_timer_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Restart Scheduled").assertIsDisplayed()
        composeRule.onNodeWithText("Executing in 15:00").assertIsDisplayed()
        composeRule.onNodeWithTag("cancel_shutdown_button").performClick()
        assertTrue(cancelled)
    }

    @Test
    fun shutdownTimerBanner_whenCanCancelFalse_hidesCancelButton() {
        composeRule.setContent {
            LazyAssTheme {
                ShutdownTimerBanner(
                    secondsRemaining = 300,
                    action = PowerAction.SHUTDOWN,
                    onCancel = {},
                    canCancel = false
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shutdown_timer_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Shutdown Scheduled").assertIsDisplayed()
        composeRule.onNodeWithText("Executing in 05:00").assertIsDisplayed()
        composeRule.onNodeWithTag("cancel_shutdown_button").assertDoesNotExist()
    }

    @Test
    fun dashboardScreen_guestModeShowsCountdownBannerWithoutCancelButton_forShutdownAndRestart() {
        val profile = PcProfile(
            id = 1L,
            name = "Media PC",
            host = "192.168.1.50",
            agentPort = 5000,
            role = "guest"
        )
        val actions = DashboardActions(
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
            onNavigateToProfiles = {}
        )

        composeRule.setContent {
            LazyAssTheme {
                DashboardScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        deviceRole = "guest",
                        isCompanionOnline = true,
                        scheduledShutdownSecondsRemaining = 420,
                        scheduledPowerAction = PowerAction.RESTART
                    ),
                    actions = actions
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("shutdown_timer_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Restart Scheduled").assertIsDisplayed()
        composeRule.onNodeWithText("Executing in 07:00").assertIsDisplayed()
        composeRule.onNodeWithTag("cancel_shutdown_button").assertDoesNotExist()
    }

    @Test
    fun powerConfirmationDialog_customTimer_acceptsCustomMinutesAndConfirms() {
        var confirmedDelay: Int? = null
        composeRule.setContent {
            LazyAssTheme {
                PowerConfirmationDialog(
                    action = PowerAction.SHUTDOWN,
                    pcName = "Studio PC",
                    deviceRole = "admin",
                    onConfirm = { delay -> confirmedDelay = delay },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("power_timer_option_custom").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("power_timer_custom_input").performScrollTo().performTextReplacement("45")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("power_timer_custom_plus_5").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Executes in 50 min").assertIsDisplayed()

        composeRule.onNodeWithTag("power_timer_custom_minus_5").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Executes in 45 min").assertIsDisplayed()

        composeRule.onNodeWithText("Schedule Shutdown").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_power_action_button").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertEquals(45, confirmedDelay)
    }

    @Test
    fun vlcTrackSelectorSheet_showsSubtitleScaleSyncHint() {
        val status = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            subtitleScalePercent = 125
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcTrackSelectorSheet(
                    show = true,
                    vlc = status,
                    onDismiss = {},
                    onSetAudioTrack = {},
                    onSetSubtitleTrack = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_subtitle_scale_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_subtitle_scale_sync_hint").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(
            "Tracked from app commands — value may differ if changed directly in VLC (uses 10% steps)."
        ).assertIsDisplayed()
    }

    @Test
    fun settingsDialog_systemCategoryShowsAboutSectionWithAppVersion() {
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {}
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_settings_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_app_version_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_app_version_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_companion_version_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("v${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        composeRule.onNodeWithText("${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Not connected").assertIsDisplayed()
        composeRule.onNodeWithTag("about_version_mismatch_hint").assertDoesNotExist()
    }

    @Test
    fun settingsDialog_aboutSectionShowsCompanionVersionAndMismatchHint() {
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        companionServerVersion = "1.0.2"
                    ),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {}
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_companion_version_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("v1.0.2").assertIsDisplayed()
        composeRule.onNodeWithTag("about_version_mismatch_hint").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_copy_diagnostics_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsDialog_aboutSectionShowsUpdateBannerAndCopiesDiagnostics() {
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        companionServerVersion = BuildConfig.VERSION_NAME,
                        companionApiVersion = 1,
                        companionUpdateAvailable = CompanionUpdateInfo(
                            version = "1.0.5",
                            channel = "stable",
                            releaseNotes = "Improved pairing stability",
                            minAndroidVersionCode = 5
                        )
                    ),
                    isDarkTheme = false,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {}
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_companion_update_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("PC Update Available: v1.0.5 (stable)").assertIsDisplayed()
        composeRule.onNodeWithTag("about_copy_diagnostics_button").performScrollTo().performClick()
    }

    @Test
    fun connectionStatusDialog_displaysCompanionVersionAndUpdateNotice() {
        val profile = PcProfile(id = 1L, name = "Studio PC", host = "192.168.1.50", agentPort = 5000)
        composeRule.setContent {
            LazyAssTheme(darkTheme = false) {
                ConnectionStatusDialog(
                    state = LazyAssUiState(
                        selectedProfile = profile,
                        profiles = listOf(profile),
                        isCompanionOnline = true,
                        companionLatencyMs = 12L,
                        companionServerVersion = "1.0.4",
                        companionUpdateAvailable = CompanionUpdateInfo(version = "1.0.5")
                    ),
                    onRefresh = {},
                    onOpenGuide = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("192.168.1.50:5000 • v1.0.4").assertIsDisplayed()
        composeRule.onNodeWithTag("connection_dialog_update_notice").assertIsDisplayed()
    }

    @Test
    fun settingsDialog_aboutSection_viewReleaseShownOnlyForValidHttpUrl() {
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        companionServerVersion = BuildConfig.VERSION_NAME,
                        companionUpdateAvailable = CompanionUpdateInfo(
                            version = "1.0.6",
                            channel = "stable",
                            url = "https://github.com/example/lazy-assistant/releases/tag/v1.0.6"
                        )
                    ),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {}
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_view_release_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
    }

    @Test
    fun settingsDialog_aboutSection_checkUpdateGatedForGuestAndTriggersForAdmin() {
        var checkCalls = 0
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        deviceRole = "guest",
                        companionServerVersion = BuildConfig.VERSION_NAME
                    ),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {},
                        onCheckCompanionUpdate = { checkCalls++ }
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_check_update_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag("about_check_update_hint").performScrollTo().assertIsDisplayed()
        assertEquals(0, checkCalls)
    }

    @Test
    fun settingsDialog_aboutSection_adminCanTriggerCompanionUpdateCheck() {
        var checkCalls = 0
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        deviceRole = "admin",
                        companionServerVersion = BuildConfig.VERSION_NAME
                    ),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {},
                        onCheckCompanionUpdate = { checkCalls++ }
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_check_update_button")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.waitForIdle()

        assertEquals(1, checkCalls)
    }

    @Test
    fun settingsDialog_refactoredPresetChipsAndSteppers_invokeCallbacks() {
        val shutdownDelays = mutableListOf<Int>()
        val restartDelays = mutableListOf<Int>()
        val seekSeconds = mutableListOf<Int>()
        val heartbeatIntervals = mutableListOf<Int>()

        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(
                        quickTilesShutdownDelaySeconds = 0,
                        quickTilesRestartDelaySeconds = 5,
                        vlcSeekSeconds = 10,
                        autoHeartbeatEnabled = true,
                        heartbeatIntervalSeconds = 3
                    ),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = { heartbeatIntervals.add(it) },
                        onSetVlcSeekSeconds = { seekSeconds.add(it) },
                        onSetQuickTilesShutdownDelay = { shutdownDelays.add(it) },
                        onSetQuickTilesRestartDelay = { restartDelays.add(it) },
                        onToggleSimulator = {}
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Controls").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("qs_shutdown_delay_chip_10").performScrollTo().performClick()
        composeRule.onNodeWithTag("qs_restart_delay_chip_30").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_seek_chip_30").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Increase seek time").performScrollTo().performClick()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("monitoring_interval_chip_10").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Increase interval").performScrollTo().performClick()

        assertEquals(listOf(10), shutdownDelays)
        assertEquals(listOf(30), restartDelays)
        assertEquals(listOf(30, 15), seekSeconds)
        assertEquals(listOf(10, 4), heartbeatIntervals)
    }

    @Test
    fun vlcEndActionBanner_whenCanCancelFalse_hidesCancelButtonAndDisablesSheetOpen() {
        var openCalls = 0
        composeRule.setContent {
            LazyAssTheme {
                VlcEndActionBanner(
                    endAction = VlcEndActionState(
                        armed = true,
                        action = PowerAction.SHUTDOWN,
                        mode = VlcEndActionMode.AFTER_TRACK,
                        countdownSecondsRemaining = 18
                    ),
                    onOpenSheet = { openCalls++ },
                    onCancel = {},
                    canCancel = false
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_banner").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Shutdown in 18s").assertIsDisplayed()
        composeRule.onNodeWithText("Playback finished (After Current Track).").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_cancel_button").assertDoesNotExist()
        assertEquals(0, openCalls)
    }

    @Test
    fun vlcScreen_guestMode_removesOnFinishChipAndShowsBannerWithoutCancel() {
        val profile = PcProfile(
            id = 1L,
            name = "Media PC",
            host = "192.168.1.50",
            agentPort = 5000,
            role = "guest"
        )
        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        deviceRole = "guest",
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        vlcStatus = VlcStatus(
                            isConnected = true,
                            state = PlaybackState.PLAYING,
                            title = "Sample Movie",
                            endAction = VlcEndActionState(
                                armed = true,
                                action = PowerAction.SHUTDOWN,
                                mode = VlcEndActionMode.AFTER_TRACK,
                                graceSeconds = 30
                            )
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
                        onRefreshConnection = {}
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_banner").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("On Finish: Shutdown Armed").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_cancel_button").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_end_action_admin_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_end_action_button").assertDoesNotExist()
    }

    @Test
    fun vlcScreen_adminMode_showsOnFinishChipAndBannerCancelButton() {
        val profile = PcProfile(
            id = 1L,
            name = "Media PC",
            host = "192.168.1.50",
            agentPort = 5000,
            role = "admin"
        )
        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        deviceRole = "admin",
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        vlcStatus = VlcStatus(
                            isConnected = true,
                            state = PlaybackState.PLAYING,
                            title = "Sample Movie",
                            endAction = VlcEndActionState(
                                armed = true,
                                action = PowerAction.SHUTDOWN,
                                mode = VlcEndActionMode.AFTER_TRACK,
                                graceSeconds = 30
                            )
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
                        onRefreshConnection = {}
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_cancel_button").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun vlcEndActionSheet_demoGuestMode_disablesArmAndHidesCancelButton() {
        composeRule.setContent {
            LazyAssTheme {
                VlcEndActionSheet(
                    show = true,
                    vlc = VlcStatus(
                        isConnected = true,
                        endAction = VlcEndActionState(
                            armed = true,
                            action = PowerAction.SHUTDOWN,
                            mode = VlcEndActionMode.AFTER_TRACK,
                            graceSeconds = 30
                        )
                    ),
                    isAdmin = false,
                    isSimulatedMode = true,
                    onDismiss = {},
                    onArmEndAction = { _, _ -> },
                    onCancelEndAction = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_admin_notice").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_end_action_arm_button").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("vlc_end_action_sheet_cancel_button").assertDoesNotExist()
    }

    @Test
    fun dashboardScreen_powerActionWhileVlcEndArmed_showsConflictDialogAndReplacesOnConfirm() {
        var executedNormal = false
        var replacedWith: Pair<PowerAction, Int>? = null
        val profile = PcProfile(
            id = 1L,
            name = "Media PC",
            host = "192.168.1.50",
            agentPort = 5000,
            role = "admin"
        )
        val actions = DashboardActions(
            onExecutePowerAction = { _, _ -> executedNormal = true },
            onReplaceWithPowerAction = { action, delay -> replacedWith = action to delay },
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
            onNavigateToProfiles = {}
        )

        composeRule.setContent {
            LazyAssTheme {
                DashboardScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        deviceRole = "admin",
                        isCompanionOnline = true,
                        vlcStatus = VlcStatus(
                            isConnected = true,
                            endAction = VlcEndActionState(
                                armed = true,
                                action = PowerAction.SLEEP,
                                mode = VlcEndActionMode.AFTER_PLAYLIST,
                                graceSeconds = 30
                            )
                        )
                    ),
                    actions = actions
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("power_shutdown_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("power_timer_option_15").performClick()
        composeRule.onNodeWithTag("confirm_power_action_button").performClick()
        composeRule.waitForIdle()

        // Conflict confirmation dialog must appear instead of running both actions
        composeRule.onNodeWithTag("action_conflict_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("VLC On Finish: Sleep (After Playlist Ends)").assertIsDisplayed()
        composeRule.onNodeWithText("Shutdown in 15 min").assertIsDisplayed()
        assertFalse(executedNormal)
        assertNull(replacedWith)

        // Dismiss preserves existing action
        composeRule.onNodeWithTag("action_conflict_dismiss_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_conflict_dialog").assertDoesNotExist()
        assertNull(replacedWith)

        // Trigger again and confirm replacement
        composeRule.onNodeWithTag("power_shutdown_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("power_timer_option_15").performClick()
        composeRule.onNodeWithTag("confirm_power_action_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("action_conflict_confirm_button").performClick()
        composeRule.waitForIdle()

        assertFalse(executedNormal)
        assertEquals(PowerAction.SHUTDOWN to 15, replacedWith)
    }

    @Test
    fun vlcScreen_armEndActionWhileShutdownScheduled_showsConflictDialogAndReplacesOnConfirm() {
        var armedNormal = false
        var replacedWith: Pair<PowerAction, VlcEndActionMode>? = null
        val profile = PcProfile(
            id = 1L,
            name = "Media PC",
            host = "192.168.1.50",
            agentPort = 5000,
            role = "admin"
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        profiles = listOf(profile),
                        selectedProfile = profile,
                        deviceRole = "admin",
                        isVlcOnline = true,
                        scheduledShutdownSecondsRemaining = 900,
                        scheduledPowerAction = PowerAction.SHUTDOWN,
                        vlcStatus = VlcStatus(
                            isConnected = true,
                            state = PlaybackState.PLAYING,
                            title = "Sample Movie"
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
                        onRefreshConnection = {},
                        onArmEndAction = { _, _ -> armedNormal = true },
                        onReplaceWithVlcEndAction = { action, mode -> replacedWith = action to mode }
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_end_action_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_end_action_arm_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Conflict dialog must prompt user before cancelling scheduled shutdown
        composeRule.onNodeWithTag("action_conflict_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("Scheduled Shutdown (15m 00s remaining)").assertIsDisplayed()
        assertFalse(armedNormal)
        assertNull(replacedWith)

        composeRule.onNodeWithTag("action_conflict_confirm_button").performClick()
        composeRule.waitForIdle()

        assertFalse(armedNormal)
        assertEquals(PowerAction.SLEEP to VlcEndActionMode.AFTER_PLAYLIST, replacedWith)
    }
}
