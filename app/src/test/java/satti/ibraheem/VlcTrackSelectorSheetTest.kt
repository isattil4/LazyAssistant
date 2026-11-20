package satti.ibraheem

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.PowerAction
import satti.ibraheem.model.VlcEndActionMode
import satti.ibraheem.model.VlcEndActionState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.model.VlcTrackInfo
import satti.ibraheem.ui.screens.VlcEndActionBanner
import satti.ibraheem.ui.screens.vlc.VlcEndActionSheet
import satti.ibraheem.ui.screens.vlc.VlcTrackSelectorSheet
import satti.ibraheem.ui.theme.LazyAssTheme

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
}
