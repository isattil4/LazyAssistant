package satti.ibraheem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.data.DemoSimulationDefaults
import satti.ibraheem.model.DashboardControlElement
import satti.ibraheem.model.PcProfile
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.components.dashboard.computeTwoColumnDropIndex
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.moveControlOrderItem
import satti.ibraheem.viewmodel.reorderControlOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w840dp-h1100dp")
class DashboardTwoColumnEditTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val defaultOrder = listOf(
        DashboardControlElement.SYSTEM_VOLUME,
        DashboardControlElement.UNIVERSAL_MEDIA,
        DashboardControlElement.DISPLAY_BRIGHTNESS,
        DashboardControlElement.VLC_PLAYER
    )

    private val gridBounds = mapOf(
        DashboardControlElement.SYSTEM_VOLUME to Rect(0f, 0f, 300f, 240f),
        DashboardControlElement.UNIVERSAL_MEDIA to Rect(320f, 0f, 620f, 200f),
        DashboardControlElement.DISPLAY_BRIGHTNESS to Rect(0f, 260f, 300f, 500f),
        DashboardControlElement.VLC_PLAYER to Rect(320f, 260f, 620f, 440f)
    )

    @Test
    fun computeTwoColumnDropIndex_handlesDeadZoneHorizontalVerticalDiagonalAndGutter() {
        // Micro-jitter stays on original index
        assertEquals(0, computeTwoColumnDropIndex(defaultOrder, 0, Offset(6f, 6f), gridBounds))

        // Dragging top-left (0) right into top-right (1)
        assertEquals(1, computeTwoColumnDropIndex(defaultOrder, 0, Offset(320f, 0f), gridBounds))

        // Dragging top-right (1) down into bottom-right (3)
        assertEquals(3, computeTwoColumnDropIndex(defaultOrder, 1, Offset(0f, 250f), gridBounds))

        // Dragging top-left (0) diagonally into bottom-right (3)
        assertEquals(3, computeTwoColumnDropIndex(defaultOrder, 0, Offset(320f, 240f), gridBounds))

        // Dragging bottom-right (3) diagonally up-left into top-left (0)
        assertEquals(0, computeTwoColumnDropIndex(defaultOrder, 3, Offset(-320f, -240f), gridBounds))

        // Center lands in the vertical gutter below card 1 (above card 3): picks closer card (1)
        assertEquals(1, computeTwoColumnDropIndex(defaultOrder, 0, Offset(320f, 95f), gridBounds))
    }

    @Test
    fun wideScreen_editLayout_preservesTwoColumnsAndReordersInGrid() {
        val profile = PcProfile(id = 1L, name = "Workstation", host = "192.168.1.50", role = "admin")

        composeRule.setContent {
            var order by remember { mutableStateOf(defaultOrder) }
            LazyAssTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 840.dp, height = 1100.dp)) {
                    DashboardScreen(
                        state = LazyAssUiState(
                            profiles = listOf(profile),
                            selectedProfile = profile,
                            isCompanionOnline = true,
                            isVlcOnline = true,
                            deviceRole = "admin",
                            controlOrder = order,
                            vlcStatus = DemoSimulationDefaults.videoDemoStatus()
                        ),
                        actions = DashboardActions(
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
                            onNavigateToProfiles = {},
                            onMoveControl = { element, direction ->
                                moveControlOrderItem(order, element, direction)?.let { order = it }
                            },
                            onReorderControls = { from, to ->
                                reorderControlOrder(order, from, to)?.let { order = it }
                            },
                            onResetControlOrder = { order = defaultOrder }
                        )
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("system_volume_card"))
        composeRule.waitForIdle()

        val volBoundsBefore = composeRule.onNodeWithTag("system_volume_card")
            .fetchSemanticsNode().boundsInRoot
        val mediaBoundsBefore = composeRule.onNodeWithTag("system_media_card")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected System Volume left of Universal Media before edit mode ($volBoundsBefore vs $mediaBoundsBefore)",
            volBoundsBefore.right <= mediaBoundsBefore.left
        )

        // Enter Edit Layout
        composeRule.onNodeWithTag("dashboard_lazy_column")
            .performScrollToNode(hasTestTag("toggle_edit_layout_button"))
        composeRule.onNodeWithTag("toggle_edit_layout_button").performClick()
        composeRule.waitForIdle()

        // Both columns remain side-by-side in edit mode
        composeRule.onNodeWithTag("slot_badge_1").assertIsDisplayed()
        composeRule.onNodeWithTag("slot_badge_2").assertIsDisplayed()
        composeRule.onNodeWithTag("drag_handle_system_volume").assertIsDisplayed()

        val volBoundsEdit = composeRule.onNodeWithTag("system_volume_card")
            .fetchSemanticsNode().boundsInRoot
        val mediaBoundsEdit = composeRule.onNodeWithTag("system_media_card")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected 2-column layout to stay side-by-side during Edit Layout ($volBoundsEdit vs $mediaBoundsEdit)",
            volBoundsEdit.right <= mediaBoundsEdit.left
        )

        // Move System Volume later (slot 1 -> slot 2)
        composeRule.onNodeWithTag("move_down_system_volume").performClick()
        composeRule.waitForIdle()

        val volBoundsAfter = composeRule.onNodeWithTag("system_volume_card")
            .fetchSemanticsNode().boundsInRoot
        val mediaBoundsAfter = composeRule.onNodeWithTag("system_media_card")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Expected Universal Media to move to left column and System Volume to right column ($mediaBoundsAfter vs $volBoundsAfter)",
            mediaBoundsAfter.right <= volBoundsAfter.left
        )
    }
}
