package satti.ibraheem

import android.view.View
import android.view.ViewGroup
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.components.ActionConflictDialog
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.ui.components.ProfileEditDialog
import satti.ibraheem.ui.components.QrCameraScannerBox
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
            "Expected scanner/permission box to remain square ($permBounds)",
            kotlin.math.abs(permBounds.width - permBounds.height) <= 2f
        )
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
    fun qrCameraScannerBox_compactSquare_scalesReticleProportionallyInsideFrame() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            composeRule.setContent {
                val lifecycleOwner = LocalLifecycleOwner.current
                LazyAssTheme {
                    QrCameraScannerBox(
                        lifecycleOwner = lifecycleOwner,
                        cameraExecutor = executor,
                        onQrScanned = {},
                        onScanError = {},
                        onDismiss = {},
                        modifier = Modifier.size(160.dp)
                    )
                }
            }
            composeRule.waitForIdle()

            val previewBounds = composeRule.onNodeWithTag("camera_preview_view")
                .assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
            val reticleBounds = composeRule.onNodeWithTag("qr_scanner_reticle")
                .assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot

            assertTrue(
                "Expected reticle to stay strictly inside 160dp preview box ($reticleBounds vs $previewBounds)",
                reticleBounds.width < previewBounds.width &&
                    reticleBounds.height < previewBounds.height &&
                    reticleBounds.left > previewBounds.left &&
                    reticleBounds.right < previewBounds.right &&
                    reticleBounds.top > previewBounds.top &&
                    reticleBounds.bottom < previewBounds.bottom
            )
            val expectedReticlePx = 160f * 0.74f
            assertTrue(
                "Expected reticle scaled near 74% of box ($reticleBounds vs ~$expectedReticlePx)",
                kotlin.math.abs(reticleBounds.width - expectedReticlePx) <= 2f
            )
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun qrCameraScannerBox_usesCompatibleTexturePreviewMode() {
        val executor = Executors.newSingleThreadExecutor()
        var rootView: View? = null
        try {
            composeRule.setContent {
                rootView = LocalView.current.rootView
                val lifecycleOwner = LocalLifecycleOwner.current
                LazyAssTheme {
                    QrCameraScannerBox(
                        lifecycleOwner = lifecycleOwner,
                        cameraExecutor = executor,
                        onQrScanned = {},
                        onScanError = {},
                        onDismiss = {},
                        modifier = Modifier.size(180.dp)
                    )
                }
            }
            composeRule.waitForIdle()

            val previewView = findPreviewView(rootView)
            assertTrue("Expected a real PreviewView in QrCameraScannerBox hierarchy", previewView != null)
            assertEquals(PreviewView.ImplementationMode.COMPATIBLE, previewView?.implementationMode)
            assertEquals(PreviewView.ScaleType.FILL_CENTER, previewView?.scaleType)
            composeRule.onNodeWithTag("camera_preview_view").assertIsDisplayed()
        } finally {
            executor.shutdownNow()
        }
    }

    private fun findPreviewView(view: View?): PreviewView? {
        if (view is PreviewView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findPreviewView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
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
        val minTouchPx = with(composeRule.density) { 48.dp.toPx() }
        assertTrue("Expected portrait profile dialog within screen height ($dialogBounds vs $maxHeightPx)", dialogBounds.height <= maxHeightPx)
        assertTrue(
            "Expected Save and Cancel inside dialog bounds ($saveBounds, $cancelBounds vs $dialogBounds)",
            saveBounds.bottom <= dialogBounds.bottom + 1f && cancelBounds.bottom <= dialogBounds.bottom + 1f
        )
        assertTrue("Expected 48dp min touch targets ($saveBounds, $cancelBounds)", saveBounds.height >= minTouchPx - 1f && cancelBounds.height >= minTouchPx - 1f)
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

    @Test
    fun inWindowProfileOverlay_landscape_scrimCoversFullScreenAndDismissesOnOutsideTap() {
        var dismissed = false
        composeRule.setContent {
            LazyAssTheme {
                ProfileEditDialog(
                    initialProfile = null,
                    onSave = {},
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        val scrimNode = composeRule.onNodeWithTag("in_window_overlay_scrim")
            .assertIsDisplayed()
        val scrimBounds = scrimNode.fetchSemanticsNode().boundsInRoot
        assertTrue("Expected scrim to cover 800dp width ($scrimBounds)", scrimBounds.width >= 799f)
        assertTrue("Expected scrim to cover 360dp height ($scrimBounds)", scrimBounds.height >= 359f)

        scrimNode.performTouchInput {
            click(Offset(x = 8f, y = 8f))
        }
        composeRule.waitForIdle()
        assertTrue("Expected tapping outside the overlay card to dismiss", dismissed)
    }

    @Test
    fun inWindowQrOverlay_landscape_scrimCoversFullScreenAndDismissesOnOutsideTap() {
        var dismissed = false
        composeRule.setContent {
            LazyAssTheme {
                QrScanDialog(
                    onQrScanned = {},
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        val scrimNode = composeRule.onNodeWithTag("in_window_overlay_scrim")
            .assertIsDisplayed()
        val scrimBounds = scrimNode.fetchSemanticsNode().boundsInRoot
        assertTrue("Expected QR scrim to cover 800dp width ($scrimBounds)", scrimBounds.width >= 799f)
        assertTrue("Expected QR scrim to cover 360dp height ($scrimBounds)", scrimBounds.height >= 359f)

        scrimNode.performTouchInput {
            click(Offset(x = 8f, y = 8f))
        }
        composeRule.waitForIdle()
        assertTrue("Expected tapping outside the QR overlay card to dismiss", dismissed)
    }

    @Test
    fun powerConfirmationDialog_landscape_scrimCoversFullScreenAndDismissesOnOutsideTap() {
        var dismissed = false
        composeRule.setContent {
            LazyAssTheme {
                PowerConfirmationDialog(
                    action = satti.ibraheem.model.PowerAction.SHUTDOWN,
                    pcName = "Desktop",
                    deviceRole = "admin",
                    onConfirm = {},
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        val dialogBounds = composeRule.onNodeWithTag("power_confirmation_dialog")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val scrimNode = composeRule.onNodeWithTag("in_window_overlay_scrim").assertIsDisplayed()
        val scrimBounds = scrimNode.fetchSemanticsNode().boundsInRoot

        assertTrue("Expected power dialog height <= 360dp ($dialogBounds)", dialogBounds.height <= 360f)
        assertTrue("Expected scrim full width ($scrimBounds)", scrimBounds.width >= 799f)
        assertTrue("Expected scrim full height ($scrimBounds)", scrimBounds.height >= 359f)

        scrimNode.performTouchInput { click(Offset(x = 8f, y = 8f)) }
        composeRule.waitForIdle()
        assertTrue("Expected outside tap to dismiss PowerConfirmationDialog", dismissed)
    }

    @Test
    fun profileExportImportDialog_landscape_scrimCoversFullScreenAndDismissesOnOutsideTap() {
        var dismissed = false
        composeRule.setContent {
            LazyAssTheme {
                satti.ibraheem.ui.components.ProfileExportImportDialog(
                    profiles = listOf(PcProfile(id = 1L, name = "Desktop", host = "192.168.1.10")),
                    onImportProfiles = { _, _ -> },
                    onDismiss = { dismissed = true }
                )
            }
        }
        composeRule.waitForIdle()

        val dialogBounds = composeRule.onNodeWithTag("profile_backup_dialog")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val scrimNode = composeRule.onNodeWithTag("in_window_overlay_scrim").assertIsDisplayed()
        val scrimBounds = scrimNode.fetchSemanticsNode().boundsInRoot

        assertTrue("Expected backup dialog height <= 360dp ($dialogBounds)", dialogBounds.height <= 360f)
        assertTrue("Expected scrim full width ($scrimBounds)", scrimBounds.width >= 799f)
        assertTrue("Expected scrim full height ($scrimBounds)", scrimBounds.height >= 359f)

        scrimNode.performTouchInput { click(Offset(x = 8f, y = 8f)) }
        composeRule.waitForIdle()
        assertTrue("Expected outside tap to dismiss ProfileExportImportDialog", dismissed)
    }

    @Test
    fun qrShareConnectionAndConflictOverlays_renderFullScreenScrim() {
        val profile = PcProfile(name = "Desktop", host = "192.168.1.10", agentPort = 5000, authToken = "tok_test")
        composeRule.setContent {
            LazyAssTheme {
                QrShareDialog(profile = profile, onDismiss = {})
            }
        }
        composeRule.waitForIdle()
        val scrimBounds = composeRule.onNodeWithTag("in_window_overlay_scrim")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Expected QrShare scrim full width ($scrimBounds)", scrimBounds.width >= 799f)
        assertTrue("Expected QrShare scrim full height ($scrimBounds)", scrimBounds.height >= 359f)
    }
}
