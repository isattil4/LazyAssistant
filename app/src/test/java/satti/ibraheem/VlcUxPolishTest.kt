package satti.ibraheem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcMediaBrowseResult
import satti.ibraheem.model.VlcMediaEntry
import satti.ibraheem.model.VlcRecentMediaItem
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.actions.VlcActions
import satti.ibraheem.ui.components.LazyAssTopBarContent
import satti.ibraheem.ui.components.dashboard.ReorderDragHandle
import satti.ibraheem.ui.screens.VlcScreen
import satti.ibraheem.ui.screens.vlc.VlcMediaBrowserSheet
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcTimelineScrubber
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.OverallConnectionStatus

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VlcUxPolishTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun timelineScrubber_togglesTotalAndRemainingDuration() {
        composeRule.setContent {
            LazyAssTheme {
                VlcTimelineScrubber(
                    vlc = VlcStatus(
                        isConnected = true,
                        state = PlaybackState.PLAYING,
                        timeSeconds = 600L,
                        lengthSeconds = 3600L,
                        positionPercent = 600f / 3600f
                    ),
                    onSeekPosition = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("10:00").assertIsDisplayed()
        composeRule.onNodeWithText("1:00:00").assertIsDisplayed()

        composeRule.onNodeWithTag("vlc_timeline_duration_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("-50:00").assertIsDisplayed()

        composeRule.onNodeWithTag("vlc_timeline_duration_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1:00:00").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun playbackTuningCard_collapsesOnCompactDefault_andExpandsOnTap() {
        composeRule.setContent {
            LazyAssTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    VlcPlayerControls(
                        vlc = VlcStatus(isConnected = true, state = PlaybackState.PLAYING, playbackRate = 1.0f),
                        vlcSeekSeconds = 15,
                        onTogglePlayPause = {},
                        onStop = {},
                        onNext = {},
                        onPrevious = {},
                        onSeekDelta = {},
                        onSetVlcVolume = {},
                        onToggleFullscreen = {},
                        onSetPlaybackRate = {},
                        onSetSeekSeconds = {},
                        compactTuningByDefault = true
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_tuning_toggle").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Playback Tuning").assertIsDisplayed()
        composeRule.onNodeWithText("Seek ±15s • Speed 1.0x").assertIsDisplayed()
        composeRule.onNodeWithText("Playback Speed").assertDoesNotExist()

        composeRule.onNodeWithTag("vlc_tuning_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Playback Speed").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("1.5x").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun mediaBrowser_supportsSearchFilters_playingBadge_andProgressBar() {
        val entries = listOf(
            VlcMediaEntry("Show.S01E01.mkv", "D:/Media/Show.S01E01.mkv", false, 4096L, "mkv", "video", resumeTimeSeconds = 900L, lengthSeconds = 3600L),
            VlcMediaEntry("Show.S01E02.mkv", "D:/Media/Show.S01E02.mkv", false, 4096L, "mkv", "video"),
            VlcMediaEntry("Theme.flac", "D:/Media/Theme.flac", false, 2048L, "flac", "audio"),
            VlcMediaEntry("Show.en.srt", "D:/Media/Show.en.srt", false, 512L, "srt", "subtitle"),
            VlcMediaEntry("Extra1.mkv", "D:/Media/Extra1.mkv", false, 1024L, "mkv", "video"),
            VlcMediaEntry("Extra2.mkv", "D:/Media/Extra2.mkv", false, 1024L, "mkv", "video")
        )
        val browse = VlcMediaBrowseResult(
            currentFolder = "D:/Media",
            rootFolder = "D:/Media",
            parentFolder = null,
            entries = entries,
            recent = listOf(
                VlcRecentMediaItem(
                    target = "D:/Media/Show.S01E01.mkv",
                    name = "Show.S01E01.mkv",
                    mediaType = "file",
                    resumeTimeSeconds = 900L,
                    lengthSeconds = 3600L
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
                    vlc = VlcStatus(
                        isConnected = true,
                        state = PlaybackState.PLAYING,
                        filename = "Show.S01E01.mkv",
                        lengthSeconds = 3600L
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_media_entry_Show.S01E01.mkv").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_playing_badge_Show.S01E01.mkv", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_progress_Show.S01E01.mkv", useUnmergedTree = true).assertIsDisplayed()

        // Filter to Music only
        composeRule.onNodeWithTag("vlc_media_filter_music").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_entry_Theme.flac").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_Show.S01E01.mkv").assertDoesNotExist()

        // Filter back to All and search by name
        composeRule.onNodeWithTag("vlc_media_filter_all").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_media_search_input").performScrollTo().performTextInput("S01E02")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_entry_Show.S01E02.mkv").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_Theme.flac").assertDoesNotExist()

        // Non-matching search shows clean empty state
        composeRule.onNodeWithTag("vlc_media_search_clear").performScrollTo().performClick()
        composeRule.onNodeWithTag("vlc_media_search_input").performScrollTo().performTextInput("zzz_missing")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_search_empty").performScrollTo().assertIsDisplayed()

        // Recent tab progress bar
        composeRule.onNodeWithTag("vlc_media_tab_recent").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_recent_item_0").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_recent_progress_0", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun mediaBrowser_preservesFilterAndSearchAcrossSubfolderLevels() {
        val level1Browse = VlcMediaBrowseResult(
            currentFolder = "D:/Media",
            rootFolder = "D:/Media",
            parentFolder = null,
            entries = listOf(
                VlcMediaEntry("Shows", "D:/Media/Shows", true, 0L, "", "dir"),
                VlcMediaEntry("Clip.mp4", "D:/Media/Clip.mp4", false, 1024L, "mp4", "video")
            )
        )
        val level2Browse = VlcMediaBrowseResult(
            currentFolder = "D:/Media/Shows",
            rootFolder = "D:/Media",
            parentFolder = "D:/Media",
            entries = listOf(
                VlcMediaEntry("Season 1", "D:/Media/Shows/Season 1", true, 0L, "", "dir"),
                VlcMediaEntry("Pilot.mkv", "D:/Media/Shows/Pilot.mkv", false, 2048L, "mkv", "video"),
                VlcMediaEntry("Pilot.en.srt", "D:/Media/Shows/Pilot.en.srt", false, 256L, "srt", "subtitle")
            )
        )
        val level3Browse = VlcMediaBrowseResult(
            currentFolder = "D:/Media/Shows/Season 1",
            rootFolder = "D:/Media",
            parentFolder = "D:/Media/Shows",
            entries = listOf(
                VlcMediaEntry("S01E01.mkv", "D:/Media/Shows/Season 1/S01E01.mkv", false, 2048L, "mkv", "video"),
                VlcMediaEntry("S01E02.mkv", "D:/Media/Shows/Season 1/S01E02.mkv", false, 2048L, "mkv", "video"),
                VlcMediaEntry("Soundtrack.mp3", "D:/Media/Shows/Season 1/Soundtrack.mp3", false, 512L, "mp3", "audio")
            )
        )

        composeRule.setContent {
            var currentBrowse by remember { mutableStateOf(level1Browse) }
            LazyAssTheme {
                VlcMediaBrowserSheet(
                    show = true,
                    browse = currentBrowse,
                    isLoading = false,
                    onDismiss = {},
                    onBrowse = { target ->
                        currentBrowse = when (target) {
                            "D:/Media/Shows" -> level2Browse
                            "D:/Media/Shows/Season 1" -> level3Browse
                            else -> level1Browse
                        }
                    },
                    onOpenMediaPath = { _, _ -> },
                    onOpenStreamUrl = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        // Level 1 (< 6 entries) shows filter bar & Videos chip right away
        composeRule.onNodeWithTag("vlc_media_search_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_filter_videos").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Navigate into Level 2 (< 6 entries): filter bar stays visible and Videos filter persists
        composeRule.onNodeWithTag("vlc_media_entry_Shows").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_search_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_Season 1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_Pilot.mkv").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_Pilot.en.srt").assertDoesNotExist()

        // Navigate into Level 3 (< 6 entries): Videos filter still active and search filters level 3 items
        composeRule.onNodeWithTag("vlc_media_entry_Season 1").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_entry_Soundtrack.mp3").assertDoesNotExist()
        composeRule.onNodeWithTag("vlc_media_search_input").performScrollTo().performTextInput("S01E02")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vlc_media_entry_S01E02.mkv").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_media_entry_S01E01.mkv").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp")
    fun vlcScreen_wideTablet_rendersSplitPaneLayout() {
        composeRule.setContent {
            LazyAssTheme {
                VlcScreen(
                    state = LazyAssUiState(
                        isCompanionOnline = true,
                        isVlcOnline = true,
                        isSimulatedMode = true,
                        vlcStatus = VlcStatus(
                            isConnected = true,
                            state = PlaybackState.PLAYING,
                            title = "Blade Runner 2049",
                            lengthSeconds = 3600L,
                            timeSeconds = 120L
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

        composeRule.onNodeWithTag("vlc_split_layout").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_track_info_card").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_volume_card").assertIsDisplayed()
    }

    @Test
    fun reorderDragHandle_exposesAccessibleInlineMoveButtons() {
        var movedUp = 0
        var movedDown = 0
        composeRule.setContent {
            LazyAssTheme {
                ReorderDragHandle(
                    element = DashboardControlElement.SYSTEM_VOLUME,
                    isFirst = false,
                    isLast = false,
                    isBeingDragged = false,
                    onStartDrag = {},
                    onDragDelta = {},
                    onEndDrag = {},
                    onCancelDrag = {},
                    onMoveUp = { movedUp++ },
                    onMoveDown = { movedDown++ },
                    onResetOrder = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("move_up_system_volume").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("move_down_system_volume").assertIsEnabled().performClick()
        assertEquals(1, movedUp)
        assertEquals(1, movedDown)
    }

    @Test
    fun reorderDragHandle_disablesBoundaryMoveButtons() {
        composeRule.setContent {
            LazyAssTheme {
                ReorderDragHandle(
                    element = DashboardControlElement.SYSTEM_VOLUME,
                    isFirst = true,
                    isLast = true,
                    isBeingDragged = false,
                    onStartDrag = {},
                    onDragDelta = {},
                    onEndDrag = {},
                    onCancelDrag = {},
                    onMoveUp = {},
                    onMoveDown = {},
                    onResetOrder = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("move_up_system_volume").assertIsNotEnabled()
        composeRule.onNodeWithTag("move_down_system_volume").assertIsNotEnabled()
    }

    @Test
    fun topBar_handlesVeryLongProfileNameWithoutDroppingStatusPill() {
        composeRule.setContent {
            LazyAssTheme {
                LazyAssTopBarContent(
                    effectiveProfileName = "Living Room Ultra-Long HTPC Workstation With Surround Sound",
                    profiles = listOf(PcProfile(id = 1L, name = "Living Room", host = "192.168.1.10")),
                    overallStatus = OverallConnectionStatus.ONLINE,
                    primaryLatencyMs = 12L,
                    hasAvailableUpdateBadge = false,
                    onSelectProfile = {},
                    onOpenConnectionStatus = {},
                    onOpenSettings = {},
                    onOpenProfiles = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("top_bar_connection_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("top_bar_settings_button").assertIsDisplayed()
    }
}
