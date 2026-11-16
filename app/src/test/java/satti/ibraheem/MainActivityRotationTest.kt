package satti.ibraheem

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
    fun recreateActivity_retainsSelectedVlcTabAndDoesNotReturnToDashboard() {
        composeRule.onAllNodesWithTag("nav_tab_vlc").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("nav_tab_vlc").onFirst().assertIsSelected()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag("nav_tab_vlc").onFirst().assertIsSelected()
        composeRule.onAllNodesWithTag("vlc_track_info_card").onFirst().assertExists()
    }
}
