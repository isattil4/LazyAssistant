package satti.ibraheem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1024dp-h800dp-mdpi")
class DashboardHeroLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val profile = PcProfile(id = 1L, name = "Workstation", host = "192.168.1.50", role = "admin")

    private fun noopActions() = DashboardActions(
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

    @Test
    fun tabletAdmin_placesStatusAndPowerSideBySideWith45To55SplitAndTimerUnderStatus() {
        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 1024.dp, height = 800.dp)) {
                    DashboardScreen(
                        state = LazyAssUiState(
                            profiles = listOf(profile),
                            selectedProfile = profile,
                            isCompanionOnline = true,
                            isVlcOnline = true,
                            deviceRole = "admin",
                            scheduledShutdownSecondsRemaining = 120,
                            scheduledPowerAction = PowerAction.SHUTDOWN
                        ),
                        actions = noopActions()
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val statusBounds = composeRule.onNodeWithTag("connection_status_card")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val timerBounds = composeRule.onNodeWithTag("shutdown_timer_banner")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val shutdownBounds = composeRule.onNodeWithTag("power_shutdown_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val hibernateBounds = composeRule.onNodeWithTag("power_hibernate_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        // Status left of Power controls
        assertTrue(
            "Expected ConnectionStatusCard left of Shutdown ($statusBounds vs $shutdownBounds)",
            statusBounds.right <= shutdownBounds.left
        )
        // Timer stacked under Status in left column (same left/right span)
        assertTrue(
            "Expected timer banner below ConnectionStatusCard ($timerBounds vs $statusBounds)",
            timerBounds.top >= statusBounds.bottom
        )
        assertTrue(
            "Expected timer banner contained within left column ($timerBounds vs $statusBounds)",
            kotlin.math.abs(timerBounds.right - statusBounds.right) <= 2f
        )
        // Right column (Shutdown + Hibernate) is wider than left column (~55% vs ~45%)
        val rightColumnWidth = hibernateBounds.right - shutdownBounds.left
        val leftColumnWidth = statusBounds.width
        assertTrue(
            "Expected 55% Power column ($rightColumnWidth) wider than 45% Status column ($leftColumnWidth)",
            rightColumnWidth > leftColumnWidth
        )
    }

    @Test
    fun tabletGuest_staysFullWidthWhenCollapsedAndPairsSideBySideWhenExpanded() {
        val guestProfile = profile.copy(role = "guest")
        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 1024.dp, height = 800.dp)) {
                    DashboardScreen(
                        state = LazyAssUiState(
                            profiles = listOf(guestProfile),
                            selectedProfile = guestProfile,
                            isCompanionOnline = true,
                            isVlcOnline = true,
                            deviceRole = "guest",
                            guestVlcOnly = false
                        ),
                        actions = noopActions()
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val statusCollapsed = composeRule.onNodeWithTag("connection_status_card")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val guestBannerCollapsed = composeRule.onNodeWithTag("power_restricted_guest_banner")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        // Collapsed: full-width Status above full-width locked banner
        assertTrue(
            "Expected guest banner below Status when collapsed ($guestBannerCollapsed vs $statusCollapsed)",
            guestBannerCollapsed.top >= statusCollapsed.bottom
        )
        assertTrue(
            "Expected Status and collapsed banner to share full width ($statusCollapsed vs $guestBannerCollapsed)",
            kotlin.math.abs(statusCollapsed.width - guestBannerCollapsed.width) <= 2f
        )

        // Expand guest banner -> switches to 45/55 side-by-side
        composeRule.onNodeWithTag("power_restricted_guest_banner").performClick()
        composeRule.waitForIdle()

        val statusExpanded = composeRule.onNodeWithTag("connection_status_card")
            .fetchSemanticsNode().boundsInRoot
        val guestBannerExpanded = composeRule.onNodeWithTag("power_restricted_guest_banner")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected Status left of expanded guest banner ($statusExpanded vs $guestBannerExpanded)",
            statusExpanded.right <= guestBannerExpanded.left
        )
    }

    @Test
    fun phoneAdmin_keepsStackedVerticalLayout() {
        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 411.dp, height = 915.dp)) {
                    DashboardScreen(
                        state = LazyAssUiState(
                            profiles = listOf(profile),
                            selectedProfile = profile,
                            isCompanionOnline = true,
                            isVlcOnline = true,
                            deviceRole = "admin",
                            scheduledShutdownSecondsRemaining = 120,
                            scheduledPowerAction = PowerAction.SHUTDOWN
                        ),
                        actions = noopActions()
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val statusBounds = composeRule.onNodeWithTag("connection_status_card")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val timerBounds = composeRule.onNodeWithTag("shutdown_timer_banner")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val shutdownBounds = composeRule.onNodeWithTag("power_shutdown_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Expected timer banner below Status on phone ($timerBounds vs $statusBounds)",
            timerBounds.top >= statusBounds.bottom
        )
        assertTrue(
            "Expected Shutdown below timer banner on phone ($shutdownBounds vs $timerBounds)",
            shutdownBounds.top >= timerBounds.bottom
        )
        assertTrue(
            "Expected Status and timer full width on phone ($statusBounds vs $timerBounds)",
            kotlin.math.abs(statusBounds.width - timerBounds.width) <= 2f
        )
    }
}
