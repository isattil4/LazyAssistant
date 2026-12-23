package satti.ibraheem

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.components.ActionConflictDialog
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.ProfileEditDialog
import satti.ibraheem.ui.components.QrScanDialog
import satti.ibraheem.ui.components.QrShareDialog
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h360dp-mdpi")
class DialogSafeBoundsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun qrScanDialog_landscape_placesScannerSideBySideAndFitsWithoutClipping() {
        composeRule.setContent {
            LazyAssTheme {
                QrScanDialog(
                    onQrScanned = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val dialogBounds = composeRule.onNodeWithTag("qr_scan_dialog")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val permBounds = composeRule.onNodeWithTag("qr_scan_permission_box")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val cancelBounds = composeRule.onNodeWithTag("qr_scan_cancel_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        assertTrue("Expected landscape QR dialog to widen past 440dp ($dialogBounds)", dialogBounds.width > 440f)
        assertTrue("Expected landscape QR dialog <= 560dp ($dialogBounds)", dialogBounds.width <= 561f)
        assertTrue("Expected landscape QR dialog within 360dp height ($dialogBounds)", dialogBounds.height <= 360f)
        assertTrue(
            "Expected scanner/permission box left of Cancel button ($permBounds vs $cancelBounds)",
            permBounds.right <= cancelBounds.left
        )
        assertTrue(
            "Expected Cancel button fully inside dialog bounds ($cancelBounds vs $dialogBounds)",
            cancelBounds.bottom <= dialogBounds.bottom + 1f
        )
        assertTrue(
            "Expected scanner/permission box fully inside dialog bounds ($permBounds vs $dialogBounds)",
            permBounds.top >= dialogBounds.top - 1f && permBounds.bottom <= dialogBounds.bottom + 1f
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
    fun profileEditDialog_portrait_pinsFooterWithinScreenHeight() {
        composeRule.setContent {
            LazyAssTheme {
                ProfileEditDialog(
                    initialProfile = null,
                    onSave = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val dialogBounds = composeRule.onNodeWithTag("profile_edit_dialog")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val saveBounds = composeRule.onNodeWithTag("save_profile_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val cancelBounds = composeRule.onNodeWithTag("cancel_profile_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        val maxHeightPx = with(composeRule.density) { 915.dp.toPx() }
        assertTrue("Expected portrait profile dialog within screen height ($dialogBounds vs $maxHeightPx)", dialogBounds.height <= maxHeightPx)
        assertTrue(
            "Expected Save and Cancel inside dialog bounds ($saveBounds, $cancelBounds vs $dialogBounds)",
            saveBounds.bottom <= dialogBounds.bottom + 1f && cancelBounds.bottom <= dialogBounds.bottom + 1f
        )
    }

    @Test
    fun profileEditDialog_landscape_widensAndPinsFooterWithinScreenHeight() {
        composeRule.setContent {
            LazyAssTheme {
                ProfileEditDialog(
                    initialProfile = null,
                    onSave = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val dialogBounds = composeRule.onNodeWithTag("profile_edit_dialog")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val saveBounds = composeRule.onNodeWithTag("save_profile_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val cancelBounds = composeRule.onNodeWithTag("cancel_profile_button")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        assertTrue("Expected landscape profile dialog to widen past 440dp ($dialogBounds)", dialogBounds.width > 440f)
        assertTrue("Expected landscape profile dialog <= 560dp ($dialogBounds)", dialogBounds.width <= 561f)
        assertTrue("Expected landscape profile dialog within 360dp height ($dialogBounds)", dialogBounds.height <= 360f)
        assertTrue(
            "Expected Save and Cancel inside dialog bounds ($saveBounds, $cancelBounds vs $dialogBounds)",
            saveBounds.bottom <= dialogBounds.bottom + 1f && cancelBounds.bottom <= dialogBounds.bottom + 1f
        )
    }

    @Test
    fun migratedDialogs_landscape_stayWithinScreenHeightWithPinnedButtons() {
        val profile = PcProfile(name = "Desktop", host = "192.168.1.10", agentPort = 5000, authToken = "tok_test")

        composeRule.setContent {
            LazyAssTheme {
                QrShareDialog(profile = profile, onDismiss = {})
            }
        }
        composeRule.waitForIdle()
        val qrShareDialog = composeRule.onNodeWithTag("qr_share_dialog").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val qrShareDone = composeRule.onNodeWithTag("qr_share_done_button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("QrShareDialog exceeded height ($qrShareDialog)", qrShareDialog.height <= 360f)
        assertTrue("QrShareDialog Done clipped ($qrShareDone vs $qrShareDialog)", qrShareDone.bottom <= qrShareDialog.bottom + 1f)
    }

    @Test
    fun connectionAndConflictDialogs_landscape_stayWithinScreenHeight() {
        composeRule.setContent {
            LazyAssTheme {
                ConnectionStatusDialog(
                    state = LazyAssUiState(selectedProfile = PcProfile(name = "Desktop", host = "192.168.1.10", agentPort = 5000)),
                    onRefresh = {},
                    onOpenGuide = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        val connDialog = composeRule.onNodeWithTag("connection_status_dialog").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val connTestBtn = composeRule.onNodeWithTag("test_connection_dialog_button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("ConnectionStatusDialog exceeded height ($connDialog)", connDialog.height <= 360f)
        assertTrue("ConnectionStatusDialog button clipped ($connTestBtn vs $connDialog)", connTestBtn.bottom <= connDialog.bottom + 1f)
    }

    @Test
    fun actionConflictDialog_landscape_staysWithinScreenHeight() {
        composeRule.setContent {
            LazyAssTheme {
                ActionConflictDialog(
                    activeActionDescriptions = listOf("Shutdown in 10 min"),
                    newActionDescription = "Restart now",
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()
        val conflictDialog = composeRule.onNodeWithTag("action_conflict_dialog").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val conflictConfirm = composeRule.onNodeWithTag("action_conflict_confirm_button").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("ActionConflictDialog exceeded height ($conflictDialog)", conflictDialog.height <= 360f)
        assertTrue("ActionConflictDialog button clipped ($conflictConfirm vs $conflictDialog)", conflictConfirm.bottom <= conflictDialog.bottom + 1f)
    }
}
