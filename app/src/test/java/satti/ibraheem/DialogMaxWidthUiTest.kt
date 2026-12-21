package satti.ibraheem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import satti.ibraheem.model.PowerAction
import satti.ibraheem.ui.components.ActionConflictDialog
import satti.ibraheem.ui.components.ConnectionStatusDialog
import satti.ibraheem.ui.components.DialogSizing
import satti.ibraheem.ui.components.LazyAssModalBottomSheet
import satti.ibraheem.ui.components.LoggingDialog
import satti.ibraheem.ui.components.PowerConfirmationDialog
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1024dp-h800dp-mdpi")
class DialogMaxWidthUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun connectionStatusDialog_capsWidthAtStandardMaxOnTablet() {
        composeRule.setContent {
            LazyAssTheme {
                ConnectionStatusDialog(
                    state = LazyAssUiState(
                        selectedProfile = PcProfile(name = "Desktop", host = "192.168.1.10", agentPort = 5000)
                    ),
                    onRefresh = {},
                    onOpenGuide = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val bounds = composeRule.onNodeWithTag("connection_status_dialog").getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertTrue("Expected <= ${DialogSizing.StandardMaxWidth}, got $widthDp", widthDp <= DialogSizing.StandardMaxWidth + 1.dp)
    }

    @Test
    fun powerConfirmationDialog_capsWidthAtStandardMaxOnTablet() {
        composeRule.setContent {
            LazyAssTheme {
                PowerConfirmationDialog(
                    action = PowerAction.SHUTDOWN,
                    pcName = "Desktop",
                    deviceRole = "admin",
                    onConfirm = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val bounds = composeRule.onNodeWithTag("power_confirmation_dialog").getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertTrue("Expected <= ${DialogSizing.StandardMaxWidth}, got $widthDp", widthDp <= DialogSizing.StandardMaxWidth + 1.dp)
    }

    @Test
    fun actionConflictDialog_capsWidthAtStandardMaxOnTablet() {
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

        val bounds = composeRule.onNodeWithTag("action_conflict_dialog").getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertTrue("Expected <= ${DialogSizing.StandardMaxWidth}, got $widthDp", widthDp <= DialogSizing.StandardMaxWidth + 1.dp)
    }

    @Test
    fun loggingDialog_capsWidthAtWideMaxOnTablet() {
        composeRule.setContent {
            LazyAssTheme {
                LoggingDialog(
                    logs = emptyList(),
                    currentLogLevel = satti.ibraheem.model.LogLevel.INFO,
                    onClearLogs = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        val bounds = composeRule.onNodeWithTag("app_logging_dialog").getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertTrue("Expected <= ${DialogSizing.WideMaxWidth}, got $widthDp", widthDp <= DialogSizing.WideMaxWidth + 1.dp)
    }

    @Test
    fun modalBottomSheet_capsWidthAtSheetMaxOnTablet() {
        composeRule.setContent {
            LazyAssTheme {
                LazyAssModalBottomSheet(
                    show = true,
                    onDismiss = {}
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_sheet_content")
                    ) {
                        Text(text = "Bottom sheet content")
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val bounds = composeRule.onNodeWithTag("test_sheet_content").getUnclippedBoundsInRoot()
        val widthDp = bounds.right - bounds.left
        assertTrue("Expected <= ${DialogSizing.SheetMaxWidth}, got $widthDp", widthDp <= DialogSizing.SheetMaxWidth + 1.dp)
    }
}
