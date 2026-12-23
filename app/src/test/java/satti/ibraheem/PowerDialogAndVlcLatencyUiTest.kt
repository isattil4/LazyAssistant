package satti.ibraheem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.ui.screens.VlcTargetHeader
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class PowerDialogAndVlcLatencyUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun connectionStatusDialog_vlcShowsOnlineWithoutLatency_companionKeepsMs() {
        val state = LazyAssUiState(
            selectedProfile = PcProfile(
                name = "IT09",
                host = "192.168.100.32",
                agentPort = 5000,
                useHttps = true,
                authToken = "tok_test"
            ),
            isCompanionOnline = true,
            companionLatencyMs = 61L,
            isVlcOnline = true,
            vlcLatencyMs = 211L,
            companionServerVersion = "1.3.0"
        )

        composeRule.setContent {
            LazyAssTheme {
                ConnectionStatusDialog(
                    state = state,
                    onRefresh = {},
                    onOpenGuide = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(
            hasParent(hasTestTag("conn_companion_status_badge")) and hasText("61 ms"),
            useUnmergedTree = true
        ).assertIsDisplayed()
        composeRule.onNode(
            hasParent(hasTestTag("conn_vlc_status_badge")) and hasText("Online"),
            useUnmergedTree = true
        ).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("211 ms", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun vlcTargetHeader_omitsLatencyText() {
        composeRule.setContent {
            LazyAssTheme {
                VlcTargetHeader(
                    profileLabel = "IT09",
                    isOnline = true,
                    isCheckingConnection = false,
                    onOpenDetails = {},
                    onRefresh = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Ready").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("ms", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun powerConfirmationDialog_normalFont_usesSymmetricalGridAndShortLabels() {
        var confirmedDelay: Int? = null
        composeRule.setContent {
            LazyAssTheme {
                PowerConfirmationDialog(
                    action = PowerAction.SHUTDOWN,
                    pcName = "IT09",
                    deviceRole = "admin",
                    onConfirm = { confirmedDelay = it },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Shut Down").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed()

        val bounds0 = composeRule.onNodeWithTag("power_timer_option_0").fetchSemanticsNode().boundsInRoot
        val bounds15 = composeRule.onNodeWithTag("power_timer_option_15").fetchSemanticsNode().boundsInRoot
        val bounds30 = composeRule.onNodeWithTag("power_timer_option_30").fetchSemanticsNode().boundsInRoot
        val bounds60 = composeRule.onNodeWithTag("power_timer_option_60").fetchSemanticsNode().boundsInRoot
        val boundsCustom = composeRule.onNodeWithTag("power_timer_option_custom").fetchSemanticsNode().boundsInRoot

        // Immediately spans full width above a symmetrical 2x2 grid
        assertTrue("Expected Immediately chip to span full width above 15m/30m", bounds0.width > bounds15.width * 1.5f)
        assertTrue("Expected 15m and 30m on the same row", abs(bounds15.top - bounds30.top) <= 2f)
        assertTrue("Expected 1h and Custom on the same row", abs(bounds60.top - boundsCustom.top) <= 2f)
        assertTrue("Expected equal widths in row 1", abs(bounds15.width - bounds30.width) <= 2f)
        assertTrue("Expected equal widths in row 2", abs(bounds60.width - boundsCustom.width) <= 2f)

        // Bottom buttons share one row at equal width
        val cancelBounds = composeRule.onNodeWithTag("cancel_power_action_button").fetchSemanticsNode().boundsInRoot
        val confirmBounds = composeRule.onNodeWithTag("confirm_power_action_button").fetchSemanticsNode().boundsInRoot
        assertTrue("Expected Cancel and Confirm on the same row", abs(cancelBounds.top - confirmBounds.top) <= 2f)
        assertTrue("Expected equal-width footer buttons", abs(cancelBounds.width - confirmBounds.width) <= 2f)

        // Selecting a preset switches confirm label to "Schedule"
        composeRule.onNodeWithTag("power_timer_option_30").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Schedule").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_power_action_button").performClick()
        composeRule.waitForIdle()
        assertEquals(30, confirmedDelay)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h640dp-mdpi")
    fun powerConfirmationDialog_largeFont_stacksTimerOptionsAndButtonsSymmetrically() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale = 2.0f)) {
                LazyAssTheme {
                    PowerConfirmationDialog(
                        action = PowerAction.RESTART,
                        pcName = "IT09",
                        deviceRole = "admin",
                        onConfirm = {},
                        onDismiss = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Restart").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed()

        val bounds15 = composeRule.onNodeWithTag("power_timer_option_15").fetchSemanticsNode().boundsInRoot
        val bounds30 = composeRule.onNodeWithTag("power_timer_option_30").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected 30m stacked below 15m at 2.0x font scale (b15=$bounds15, b30=$bounds30)",
            bounds30.top >= bounds15.bottom - 1f
        )
        assertTrue("Expected stacked timer chips to share equal full width", abs(bounds15.width - bounds30.width) <= 2f)

        val confirmBounds = composeRule.onNodeWithTag("confirm_power_action_button").fetchSemanticsNode().boundsInRoot
        val cancelBounds = composeRule.onNodeWithTag("cancel_power_action_button").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected Cancel stacked below Restart at 2.0x font scale (confirm=$confirmBounds, cancel=$cancelBounds)",
            cancelBounds.top >= confirmBounds.bottom - 1f
        )
        assertTrue(
            "Expected stacked footer buttons to share equal full width",
            abs(confirmBounds.width - cancelBounds.width) <= 2f
        )
    }

    @Test
    fun powerConfirmationDialog_customTimer_expandsAndRetractsWithAnimation() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            LazyAssTheme {
                PowerConfirmationDialog(
                    action = PowerAction.SHUTDOWN,
                    pcName = "Workstation",
                    deviceRole = "admin",
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        val collapsedHeight = composeRule.onNodeWithTag("power_confirmation_dialog")
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue(composeRule.onAllNodesWithTag("power_timer_custom_input").fetchSemanticsNodes().isEmpty())

        // Start expanding Custom
        composeRule.onNodeWithTag("power_timer_option_custom").performClick()
        composeRule.mainClock.advanceTimeBy(110L)
        val midExpandHeight = composeRule.onNodeWithTag("power_confirmation_dialog")
            .fetchSemanticsNode().boundsInRoot.height

        composeRule.mainClock.advanceTimeBy(250L)
        val expandedHeight = composeRule.onNodeWithTag("power_confirmation_dialog")
            .fetchSemanticsNode().boundsInRoot.height

        assertTrue(
            "Expected smooth intermediate expand height (collapsed=$collapsedHeight, mid=$midExpandHeight, expanded=$expandedHeight)",
            midExpandHeight > collapsedHeight && midExpandHeight < expandedHeight
        )
        composeRule.onNodeWithTag("power_timer_custom_input").assertIsDisplayed()
        composeRule.onNodeWithTag("power_timer_custom_helper").assertIsDisplayed()

        // Start retracting Custom
        composeRule.onNodeWithTag("power_timer_option_15").performClick()
        composeRule.mainClock.advanceTimeBy(110L)
        val midShrinkHeight = composeRule.onNodeWithTag("power_confirmation_dialog")
            .fetchSemanticsNode().boundsInRoot.height

        composeRule.mainClock.advanceTimeBy(250L)
        val finalCollapsedHeight = composeRule.onNodeWithTag("power_confirmation_dialog")
            .fetchSemanticsNode().boundsInRoot.height

        assertTrue(
            "Expected smooth intermediate shrink height (expanded=$expandedHeight, mid=$midShrinkHeight, final=$finalCollapsedHeight)",
            midShrinkHeight < expandedHeight && midShrinkHeight > finalCollapsedHeight
        )
        assertTrue(composeRule.onAllNodesWithTag("power_timer_custom_input").fetchSemanticsNodes().isEmpty())
        assertTrue(abs(finalCollapsedHeight - collapsedHeight) <= 1f)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w800dp-h360dp-mdpi")
    fun powerConfirmationDialog_phoneLandscape_widensAndFitsWithoutClipping() {
        composeRule.setContent {
            LazyAssTheme {
                PowerConfirmationDialog(
                    action = PowerAction.SHUTDOWN,
                    pcName = "Workstation",
                    deviceRole = "admin",
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val dialogBounds = composeRule.onNodeWithTag("power_confirmation_dialog")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected compact landscape dialog to widen past 440dp (got ${dialogBounds.width}px)",
            dialogBounds.width > 440f
        )
        assertTrue(
            "Expected compact landscape dialog to stay within 560dp (got ${dialogBounds.width}px)",
            dialogBounds.width <= 561f
        )
        assertTrue(
            "Expected compact landscape dialog to fit within 360dp height (bounds=$dialogBounds)",
            dialogBounds.height <= 360f
        )

        val b0 = composeRule.onNodeWithTag("power_timer_option_0").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val b15 = composeRule.onNodeWithTag("power_timer_option_15").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val b30 = composeRule.onNodeWithTag("power_timer_option_30").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val b60 = composeRule.onNodeWithTag("power_timer_option_60").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val bCustom = composeRule.onNodeWithTag("power_timer_option_custom").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Expected all 5 chips on one row in landscape ($b0, $b15, $b30, $b60, $bCustom)",
            abs(b0.top - b15.top) <= 2f &&
                abs(b15.top - b30.top) <= 2f &&
                abs(b30.top - b60.top) <= 2f &&
                abs(b60.top - bCustom.top) <= 2f
        )

        val cancelBounds = composeRule.onNodeWithTag("cancel_power_action_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val confirmBounds = composeRule.onNodeWithTag("confirm_power_action_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected footer buttons fully inside dialog bounds (cancel=$cancelBounds, confirm=$confirmBounds, dialog=$dialogBounds)",
            cancelBounds.bottom <= dialogBounds.bottom + 1f && confirmBounds.bottom <= dialogBounds.bottom + 1f
        )
    }
}

