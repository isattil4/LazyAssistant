package satti.ibraheem

import android.content.res.Configuration
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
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
}
