package satti.ibraheem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.components.dashboard.DashboardEmptyOnboardingCard
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcTimelineScrubber
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.DevicePairingCoordinator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class PlaybackPolishAndOnboardingTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun onboardingCard_showsThreeStepChecklistAndTriggersSetupGuide() {
        var guideOpened = false
        composeRule.setContent {
            LazyAssTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    DashboardEmptyOnboardingCard(
                        isDark = true,
                        onScanQr = {},
                        onManageComputers = {},
                        onTryDemo = {},
                        onOpenGuide = { guideOpened = true }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("onboarding_checklist").assertIsDisplayed()
        composeRule.onNodeWithText("Run PC Companion").assertIsDisplayed()
        composeRule.onNodeWithText("Join the same Wi-Fi").assertIsDisplayed()
        composeRule.onNodeWithText("Scan QR or enter Admin code").assertIsDisplayed()

        composeRule.onNodeWithTag("onboarding_setup_guide_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertTrue(guideOpened)
    }

    @Test
    fun pairingErrorFormatter_returnsActionableRecoveryHints() {
        val expired = DevicePairingCoordinator.formatPairingErrorMessage(
            "QR signature expired",
            "192.168.1.50"
        )
        assertTrue(expired.contains("Refresh QR"))

        val wrongPin = DevicePairingCoordinator.formatPairingErrorMessage(
            "Invalid PIN provided",
            "192.168.1.50"
        )
        assertTrue(wrongPin.contains("Show"))

        val unreachable = DevicePairingCoordinator.formatPairingErrorMessage(
            "Connection timed out",
            "192.168.1.50"
        )
        assertTrue(unreachable.contains("firewall", ignoreCase = true))

        val cert = DevicePairingCoordinator.formatPairingErrorMessage(
            "TLS certificate mismatch",
            "192.168.1.50"
        )
        assertTrue(cert.contains("re-trust", ignoreCase = true))
    }

    @Test
    fun timelineScrubber_triggersTicksAndEndpointHaptics() {
        val hapticEvents = mutableListOf<Boolean>()
        val soughtPositions = mutableListOf<Float>()
        val vlc = VlcStatus(
            isConnected = true,
            state = PlaybackState.PLAYING,
            title = "Sample Track",
            timeSeconds = 30L,
            lengthSeconds = 120L,
            positionPercent = 0.25f
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcTimelineScrubber(
                    vlc = vlc,
                    onSeekPosition = { soughtPositions += it },
                    onScrubHaptic = { isEndpoint -> hapticEvents += isEndpoint }
                )
            }
        }
        composeRule.waitForIdle()

        val scrubber = composeRule.onNodeWithTag("vlc_timeline_scrubber")
        scrubber.performTouchInput {
            val y = centerY
            val startX = left + width * 0.2f
            val midX = left + width * 0.55f
            val endX = right
            down(Offset(startX, y))
            moveTo(Offset(midX, y))
            moveTo(Offset(endX, y))
            moveTo(Offset(left, y))
            up()
        }
        composeRule.waitForIdle()

        assertTrue("Expected non-endpoint scrub tick haptic", hapticEvents.contains(false))
        assertTrue("Expected endpoint haptic at boundaries and release", hapticEvents.count { it } >= 2)
        assertTrue("Expected onSeekPosition on release", soughtPositions.isNotEmpty())
    }

    @Test
    fun playerControls_rendersPlayPauseMorphAndModeToggles() {
        var playPauseClicks = 0
        val pausedVlc = VlcStatus(
            isConnected = true,
            state = PlaybackState.PAUSED,
            title = "Paused Track",
            shuffleEnabled = true,
            loopEnabled = true
        )

        composeRule.setContent {
            LazyAssTheme {
                VlcPlayerControls(
                    vlc = pausedVlc,
                    vlcSeekSeconds = 10,
                    onTogglePlayPause = { playPauseClicks++ },
                    onStop = {},
                    onNext = {},
                    onPrevious = {},
                    onSeekDelta = {},
                    onSetVlcVolume = {},
                    onToggleFullscreen = {},
                    onToggleShuffle = {},
                    onCycleRepeatMode = {},
                    onSetPlaybackRate = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("vlc_full_play_pause_button")
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag("vlc_shuffle_button").assertIsDisplayed()
        composeRule.onNodeWithTag("vlc_repeat_mode_button").assertIsDisplayed()
        assertEquals(1, playPauseClicks)
    }
}
