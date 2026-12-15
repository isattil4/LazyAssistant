package satti.ibraheem

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.model.AppLogEntry
import satti.ibraheem.model.LogLevel
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.components.LoggingDialog
import satti.ibraheem.ui.components.ProfileExportImportDialog
import satti.ibraheem.ui.theme.LazyAssTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoggingDialogLayoutTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun loggingDialog_bottomActionButtonsAreUncroppedAndMeetTouchTarget() {
        val sampleLogs = (1..25).map { idx ->
            AppLogEntry(
                level = if (idx % 2 == 0) LogLevel.WARN else LogLevel.INFO,
                tag = "PcClient",
                message = "Sample diagnostic entry #$idx with long details to fill the scroll viewport cleanly"
            )
        }

        composeRule.setContent {
            LazyAssTheme {
                LoggingDialog(
                    logs = sampleLogs,
                    currentLogLevel = LogLevel.VERBOSE,
                    onClearLogs = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("app_logging_dialog").assertIsDisplayed()
        val dialogBounds = composeRule.onNodeWithTag("app_logging_dialog").getUnclippedBoundsInRoot()

        listOf("clear_logs_button", "logging_autoscroll_button", "logging_done_button").forEach { tag ->
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            node.assertHeightIsAtLeast(48.dp)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "Expected $tag bottom (${bounds.bottom}) to sit cleanly inside dialog bottom (${dialogBounds.bottom})",
                bounds.bottom <= dialogBounds.bottom
            )
            assertTrue(
                "Expected $tag right (${bounds.right}) to sit cleanly inside dialog right (${dialogBounds.right})",
                bounds.right <= dialogBounds.right
            )
        }
    }

    @Test
    fun profileExportImportDialog_buttonsStayInsideDialogBounds() {
        val profiles = listOf(
            PcProfile(id = 1L, name = "Desktop", host = "192.168.1.50", agentPort = 5000)
        )

        composeRule.setContent {
            LazyAssTheme {
                ProfileExportImportDialog(
                    profiles = profiles,
                    onImportProfiles = { _, _ -> },
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val dialogBounds = composeRule.onNodeWithTag("profile_backup_dialog").getUnclippedBoundsInRoot()
        val encryptedModeBounds = composeRule.onNodeWithTag("export_mode_encrypted_button").getUnclippedBoundsInRoot()
        listOf("copy_backup_json_button", "share_backup_json_button").forEach { tag ->
            val node = composeRule.onNodeWithTag(tag)
            node.assertIsDisplayed()
            node.assertHeightIsAtLeast(48.dp)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(
                "Expected $tag top (${bounds.top}) below encrypted mode button bottom (${encryptedModeBounds.bottom})",
                bounds.top >= encryptedModeBounds.bottom
            )
            assertTrue(
                "Expected $tag bottom (${bounds.bottom}) inside dialog bottom (${dialogBounds.bottom})",
                bounds.bottom <= dialogBounds.bottom
            )
        }

        composeRule.onNodeWithText("Import Backup").performClick()
        composeRule.waitForIdle()

        val importButton = composeRule.onNodeWithTag("confirm_import_profiles_button")
        importButton.assertIsDisplayed()
        importButton.assertHeightIsAtLeast(48.dp)
        val importBounds = importButton.getUnclippedBoundsInRoot()
        assertTrue(
            "Expected confirm_import_profiles_button bottom (${importBounds.bottom}) inside dialog bottom (${dialogBounds.bottom})",
            importBounds.bottom <= dialogBounds.bottom
        )
    }
}
