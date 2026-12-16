package satti.ibraheem

import android.content.res.Configuration
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MainActivityRotationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun recreateActivity_retainsSelectedVlcAndDevicesTabsAndDoesNotReturnToDashboard() {
        composeRule.onAllNodesWithTag("nav_tab_vlc").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("nav_tab_vlc").onFirst().assertIsSelected()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag("nav_tab_vlc").onFirst().assertIsSelected()
        composeRule.onAllNodesWithTag("vlc_track_info_card").onFirst().assertExists()

        composeRule.onAllNodesWithTag("nav_tab_profiles").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("nav_tab_profiles").onFirst().assertIsSelected()

        // Simulate runtime configuration change without activity destruction
        composeRule.activityRule.scenario.onActivity { activity ->
            val landscapeConfig = Configuration(activity.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 800
                screenHeightDp = 360
            }
            activity.onConfigurationChanged(landscapeConfig)
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("nav_tab_profiles").onFirst().assertIsSelected()

        // And simulate full Activity recreation (e.g. system resource change)
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("nav_tab_profiles").onFirst().assertIsSelected()
    }

    @Test
    fun settingsDialog_diagnosticsLabelsAreUncropped_andViewLogsButtonScrollsCompletelyIntoView() {
        composeRule.onNodeWithTag("top_bar_settings_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("app_settings_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_close_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_done_button").assertDoesNotExist()

        // Scroll to the very bottom button and verify it is completely visible & uncropped
        composeRule.onNodeWithTag("view_logs_button").performScrollTo()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("view_logs_button").assertIsDisplayed()
        composeRule.onNodeWithTag("view_logs_button").assertHeightIsAtLeast(48.dp)

        val dialogBounds = composeRule.onNodeWithTag("app_settings_dialog").getUnclippedBoundsInRoot()
        val buttonBounds = composeRule.onNodeWithTag("view_logs_button").getUnclippedBoundsInRoot()
        assertTrue(
            "Expected view_logs_button bottom (${buttonBounds.bottom}) to sit cleanly inside dialog bottom (${dialogBounds.bottom})",
            buttonBounds.bottom <= dialogBounds.bottom
        )

        // Verify verbosity labels are not truncated to 4 chars (VERB/DEBU/ERRO)
        listOf("VERBOSE", "DEBUG", "INFO", "WARN", "ERROR").forEach { label ->
            composeRule.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun firstLaunch_startsWithZeroComputerProfiles_andShowsOnboardingState() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_empty_onboarding_card").assertIsDisplayed()

        composeRule.onAllNodesWithTag("nav_tab_profiles").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("0 saved computer profiles").assertIsDisplayed()
    }
}
