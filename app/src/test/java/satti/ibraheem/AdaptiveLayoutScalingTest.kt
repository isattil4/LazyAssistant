package satti.ibraheem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import satti.ibraheem.model.PcProfile
import satti.ibraheem.model.PlaybackState
import satti.ibraheem.model.VlcStatus
import satti.ibraheem.ui.actions.ProfileActions
import satti.ibraheem.ui.components.ExportBackupTab
import satti.ibraheem.ui.components.dashboard.SystemVolumeCard
import satti.ibraheem.ui.components.settings.MultiDevicePairingSection
import satti.ibraheem.ui.screens.GuideScreen
import satti.ibraheem.ui.screens.ProfilesScreen
import satti.ibraheem.ui.screens.vlc.VlcPlaybackTuningCard
import satti.ibraheem.ui.screens.vlc.VlcPlayerControls
import satti.ibraheem.ui.screens.vlc.VlcTrackSelectorSheet
import satti.ibraheem.ui.screens.vlc.VlcVolumeControlCard
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.viewmodel.LazyAssUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AdaptiveLayoutScalingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setScaledContent(
        width: Dp,
        fontScale: Float = 1.0f,
        height: Dp? = null,
        content: @Composable () -> Unit
    ) {
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density = baseDensity.density,
                    fontScale = fontScale
                )
            ) {
                LazyAssTheme {
                    val boxModifier = Modifier
                        .width(width)
                        .let { mod -> if (height != null) mod.height(height) else mod }
                        .testTag("test_root")
                    Box(modifier = boxModifier) {
                        content()
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    private fun assertInsideRootWithMinTouchTarget(
        node: SemanticsNodeInteraction,
        rootBounds: Rect,
        minWidthPx: Float,
        minHeightPx: Float
    ) {
        node.assertIsDisplayed()
        val b = node.bounds()
        assertTrue("Expected node left >= root left ($b vs $rootBounds)", b.left >= rootBounds.left - 1f)
        assertTrue("Expected node right <= root right ($b vs $rootBounds)", b.right <= rootBounds.right + 1f)
        assertTrue("Expected node width >= $minWidthPx px, was ${b.width}", b.width >= minWidthPx - 1f)
        assertTrue("Expected node height >= $minHeightPx px, was ${b.height}", b.height >= minHeightPx - 1f)
    }

    @Test
    @Config(qualifiers = "w450dp-h915dp")
    fun vlcPlayerControls_normalWidth_keepsStopAndFullscreenOnPlayRow_andPlayCentered() {
        setScaledContent(width = 412.dp, fontScale = 1.0f) {
            VlcPlayerControls(
                vlc = VlcStatus(isConnected = true, state = PlaybackState.PLAYING),
                vlcSeekSeconds = 15,
                onTogglePlayPause = {},
                onStop = {},
                onNext = {},
                onPrevious = {},
                onSeekDelta = {},
                onSetVlcVolume = {},
                onToggleFullscreen = {},
                onSetPlaybackRate = {},
                showSecondaryControls = false
            )
        }

        val root = composeRule.onNodeWithTag("test_root").bounds()
        val play = composeRule.onNodeWithTag("vlc_full_play_pause_button").bounds()
        val stop = composeRule.onNodeWithTag("vlc_full_stop_button").bounds()
        val fullscreen = composeRule.onNodeWithTag("vlc_fullscreen_button").bounds()
        val shuffle = composeRule.onNodeWithTag("vlc_shuffle_button").bounds()
        val repeat = composeRule.onNodeWithTag("vlc_repeat_mode_button").bounds()

        assertTrue("Stop should share row with Play at normal width", abs(play.center.y - stop.center.y) <= 4f)
        assertTrue("Fullscreen should share row with Play at normal width", abs(play.center.y - fullscreen.center.y) <= 4f)
        assertTrue("Play should remain horizontally centered", abs(play.center.x - root.center.x) <= 4f)
        assertTrue("Shuffle should sit in secondary row at 412dp", shuffle.top >= play.bottom - 1f)
        assertTrue("Repeat should sit in secondary row at 412dp", repeat.top >= play.bottom - 1f)
    }

    @Test
    @Config(qualifiers = "w720dp-h915dp")
    fun vlcPlayerControls_wideWidth_keepsShuffleAndRepeatInline() {
        setScaledContent(width = 640.dp, fontScale = 1.0f) {
            VlcPlayerControls(
                vlc = VlcStatus(isConnected = true, state = PlaybackState.PLAYING),
                vlcSeekSeconds = 15,
                onTogglePlayPause = {},
                onStop = {},
                onNext = {},
                onPrevious = {},
                onSeekDelta = {},
                onSetVlcVolume = {},
                onToggleFullscreen = {},
                onSetPlaybackRate = {},
                showSecondaryControls = false
            )
        }

        val play = composeRule.onNodeWithTag("vlc_full_play_pause_button").bounds()
        val shuffle = composeRule.onNodeWithTag("vlc_shuffle_button").bounds()
        val repeat = composeRule.onNodeWithTag("vlc_repeat_mode_button").bounds()

        assertTrue("Shuffle should stay inline at 640dp", shuffle.top < play.bottom && shuffle.bottom > play.top)
        assertTrue("Repeat should stay inline at 640dp", repeat.top < play.bottom && repeat.bottom > play.top)
    }

    @Test
    fun vlcPlayerControls_zoomedWidth_keepsPlayCentered_andMovesStopAndFullscreenWithoutClipping() {
        var minTouchPx = 0f
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(density = baseDensity.density, fontScale = 1.5f)
            minTouchPx = with(scaledDensity) { 48.dp.toPx() }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                LazyAssTheme {
                    Box(modifier = Modifier.width(320.dp).testTag("test_root")) {
                        VlcPlayerControls(
                            vlc = VlcStatus(isConnected = true, state = PlaybackState.PLAYING),
                            vlcSeekSeconds = 15,
                            onTogglePlayPause = {},
                            onStop = {},
                            onNext = {},
                            onPrevious = {},
                            onSeekDelta = {},
                            onSetVlcVolume = {},
                            onToggleFullscreen = {},
                            onSetPlaybackRate = {},
                            showSecondaryControls = false
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val root = composeRule.onNodeWithTag("test_root").bounds()
        val play = composeRule.onNodeWithTag("vlc_full_play_pause_button").bounds()
        val stopNode = composeRule.onNodeWithTag("vlc_full_stop_button")
        val fullscreenNode = composeRule.onNodeWithTag("vlc_fullscreen_button")

        stopNode.assertIsDisplayed()
        fullscreenNode.assertIsDisplayed()
        val stopBounds = stopNode.bounds()
        val fullscreenBounds = fullscreenNode.bounds()
        assertTrue("Stop clipped left/right ($stopBounds vs $root)", stopBounds.left >= root.left - 1f && stopBounds.right <= root.right + 1f)
        assertTrue("Fullscreen clipped left/right ($fullscreenBounds vs $root)", fullscreenBounds.left >= root.left - 1f && fullscreenBounds.right <= root.right + 1f)
        assertTrue("Stop layout width >= 40dp, was ${stopBounds.width} (minTouch=$minTouchPx)", stopBounds.width >= minTouchPx * (40f / 48f) - 1f)
        assertTrue("Fullscreen layout width >= 40dp, was ${fullscreenBounds.width}", fullscreenBounds.width >= minTouchPx * (40f / 48f) - 1f)
        assertTrue("Play must remain horizontally centered under zoom ($play vs $root)", abs(play.center.x - root.center.x) <= 4f)
        assertTrue("Stop should move below transport row when < 364dp ($stopBounds vs $play)", stopBounds.top >= play.bottom - 1f)
        assertTrue("Fullscreen should move below transport row when < 364dp ($fullscreenBounds vs $play)", fullscreenBounds.top >= play.bottom - 1f)
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun vlcTuningAndVolume_normalWidth_preserveSingleRow() {
        setScaledContent(width = 380.dp, fontScale = 1.0f) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                VlcVolumeControlCard(
                    volumePercent = 100,
                    onSetVlcVolume = {}
                )
                VlcPlaybackTuningCard(
                    vlcSeekSeconds = 15,
                    playbackRate = 1.0f,
                    onSetSeekSeconds = {},
                    onSetPlaybackRate = {},
                    collapsedByDefault = false
                )
            }
        }

        val speedFirst = composeRule.onNodeWithText("0.5x").bounds()
        val speedLast = composeRule.onNodeWithText("2.0x").bounds()
        assertTrue("Speed chips should stay on one row at 380dp", abs(speedFirst.top - speedLast.top) <= 2f)

        val volFirst = composeRule.onNodeWithText("Mute").bounds()
        val volLast = composeRule.onNodeWithText("200% Max").bounds()
        assertTrue("Volume preset chips should stay on one row at 380dp", abs(volFirst.top - volLast.top) <= 2f)
    }

    @Test
    fun vlcTuningAndVolume_scaledFontAndNarrow_wrapIntoMultipleRowsWithoutClipping() {
        var minTouchPx = 0f
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(density = baseDensity.density, fontScale = 1.6f)
            minTouchPx = with(scaledDensity) { 48.dp.toPx() }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                LazyAssTheme {
                    Box(modifier = Modifier.width(300.dp).testTag("test_root")) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            VlcVolumeControlCard(
                                volumePercent = 100,
                                onSetVlcVolume = {}
                            )
                            VlcPlaybackTuningCard(
                                vlcSeekSeconds = 15,
                                playbackRate = 1.0f,
                                onSetSeekSeconds = {},
                                onSetPlaybackRate = {},
                                collapsedByDefault = false
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val root = composeRule.onNodeWithTag("test_root").bounds()
        val volFirst = composeRule.onNodeWithText("Mute")
        val volLast = composeRule.onNodeWithText("200% Max")
        volLast.performScrollTo()
        composeRule.waitForIdle()
        assertInsideRootWithMinTouchTarget(volFirst, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(volLast, root, minTouchPx, minTouchPx)
        assertTrue("Volume presets should wrap when scaled (first=${volFirst.bounds()}, last=${volLast.bounds()}, root=$root)", volLast.bounds().top > volFirst.bounds().top)

        val speedFirst = composeRule.onNodeWithText("0.5x")
        val speedLast = composeRule.onNodeWithText("2.0x")
        speedLast.performScrollTo()
        composeRule.waitForIdle()
        assertInsideRootWithMinTouchTarget(speedFirst, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(speedLast, root, minTouchPx, minTouchPx)
        assertTrue("Speed chips should wrap when scaled (first=${speedFirst.bounds()}, last=${speedLast.bounds()}, root=$root)", speedLast.bounds().top > speedFirst.bounds().top)
    }

    @Test
    fun exportBackupTab_scaledAndNarrow_stacksModeAndActionButtons() {
        var minTouchPx = 0f
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(density = baseDensity.density, fontScale = 1.6f)
            minTouchPx = with(scaledDensity) { 48.dp.toPx() }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                LazyAssTheme {
                    Box(modifier = Modifier.width(280.dp).testTag("test_root")) {
                        ExportBackupTab(
                            profileCount = 2,
                            encryptBackup = true,
                            exportPassphrase = "secret-password",
                            confirmPassphrase = "secret-password",
                            showPassphrase = false,
                            passphrasesMatch = true,
                            exportJsonText = "{\"profiles\":[]}",
                            canExport = true,
                            copiedToClipboard = false,
                            onSetEncryptBackup = {},
                            onExportPassphraseChange = {},
                            onConfirmPassphraseChange = {},
                            onToggleShowPassphrase = {},
                            onCopy = {},
                            onShare = {}
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val root = composeRule.onNodeWithTag("test_root").bounds()
        val encrypted = composeRule.onNodeWithTag("export_mode_encrypted_button")
        val redacted = composeRule.onNodeWithTag("export_mode_redacted_button")
        val copy = composeRule.onNodeWithTag("copy_backup_json_button")
        val share = composeRule.onNodeWithTag("share_backup_json_button")

        assertInsideRootWithMinTouchTarget(encrypted, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(redacted, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(copy, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(share, root, minTouchPx, minTouchPx)

        assertTrue("Redacted button should stack below Encrypted button (enc=${encrypted.bounds()}, red=${redacted.bounds()}, root=$root)", redacted.bounds().top >= encrypted.bounds().bottom - 1f)
        assertTrue("Share button should stack below Copy button (copy=${copy.bounds()}, share=${share.bounds()}, root=$root)", share.bounds().top >= copy.bounds().bottom - 1f)
    }

    @Test
    fun guideScreen_scaledAndNarrow_wrapsTabsIntoTwoRows() {
        var minTouchPx = 0f
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(density = baseDensity.density, fontScale = 1.6f)
            minTouchPx = with(scaledDensity) { 48.dp.toPx() }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                LazyAssTheme {
                    Box(modifier = Modifier.width(280.dp).height(640.dp).testTag("test_root")) {
                        GuideScreen()
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val root = composeRule.onNodeWithTag("test_root").bounds()
        val startTab = composeRule.onNodeWithTag("guide_tab_start")
        val shortcutsTab = composeRule.onNodeWithTag("guide_tab_shortcuts")
        val helpTab = composeRule.onNodeWithTag("guide_tab_help")

        assertInsideRootWithMinTouchTarget(startTab, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(shortcutsTab, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(helpTab, root, minTouchPx, minTouchPx)
        assertTrue("Guide tabs should wrap cleanly when scaled (start=${startTab.bounds()}, shortcuts=${shortcutsTab.bounds()}, root=$root)", shortcutsTab.bounds().top > startTab.bounds().top)
    }

    @Test
    @Config(qualifiers = "w300dp-h640dp")
    fun vlcTrackSelectorSheet_scaledAndNarrow_keepsSubtitleSteppersReadable() {
        var minTouchPx = 0f
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(density = baseDensity.density, fontScale = 1.6f)
            minTouchPx = with(scaledDensity) { 48.dp.toPx() }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                LazyAssTheme {
                    VlcTrackSelectorSheet(
                        show = true,
                        vlc = VlcStatus(isConnected = true, state = PlaybackState.PLAYING),
                        onDismiss = {},
                        onSetAudioTrack = {},
                        onSetSubtitleTrack = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val down = composeRule.onNodeWithTag("vlc_subtitle_scale_down")
        val reset = composeRule.onNodeWithTag("vlc_subtitle_scale_reset")
        val up = composeRule.onNodeWithTag("vlc_subtitle_scale_up")

        down.performScrollTo()
        down.assertIsDisplayed()
        reset.performScrollTo()
        reset.assertIsDisplayed()
        up.performScrollTo()
        up.assertIsDisplayed()

        assertTrue(down.bounds().height >= minTouchPx - 1f)
        assertTrue(reset.bounds().height >= minTouchPx - 1f)
        assertTrue(up.bounds().height >= minTouchPx - 1f)
    }

    @Test
    fun systemVolumeCard_andProfilesScreen_andPairingCard_adaptCleanlyWhenScaled() {
        var minTouchPx = 0f
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val scaledDensity = Density(density = baseDensity.density, fontScale = 1.6f)
            minTouchPx = with(scaledDensity) { 48.dp.toPx() }
            CompositionLocalProvider(LocalDensity provides scaledDensity) {
                LazyAssTheme {
                    Box(modifier = Modifier.width(280.dp).testTag("test_root")) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            SystemVolumeCard(
                                volume = 50,
                                isMuted = false,
                                onVolumeChange = {},
                                onStepVolume = {},
                                onToggleMute = {}
                            )
                            Box(modifier = Modifier.height(420.dp)) {
                                ProfilesScreen(
                                    state = LazyAssUiState(
                                        profiles = listOf(
                                            PcProfile(
                                                id = 1L,
                                                name = "Desktop PC",
                                                host = "192.168.1.50",
                                                agentPort = 5000,
                                                macAddress = "AA:BB:CC:DD:EE:FF"
                                            )
                                        )
                                    ),
                                    actions = ProfileActions(
                                        onSelectProfile = {},
                                        onSaveProfile = {},
                                        onDeleteProfile = {},
                                        onSetDefaultProfile = {}
                                    )
                                )
                            }
                            MultiDevicePairingSection(
                                state = LazyAssUiState(
                                    deviceName = "Pixel Remote",
                                    deviceId = "1234567890",
                                    deviceRole = "admin"
                                ),
                                onEditDeviceName = {},
                                onPairWithPin = {},
                                onShowQrShare = {},
                                onShowQrScan = {},
                                onRefreshClients = {},
                                onRevokeClient = {}
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val root = composeRule.onNodeWithTag("test_root").bounds()
        val muteBtn = composeRule.onNodeWithTag("mute_toggle_button")
        muteBtn.performScrollTo()
        assertInsideRootWithMinTouchTarget(muteBtn, root, minTouchPx, minTouchPx)

        val scanQrBtn = composeRule.onNodeWithTag("scan_qr_button")
        val addPcBtn = composeRule.onNodeWithTag("add_pc_button")
        scanQrBtn.performScrollTo()
        addPcBtn.performScrollTo()
        assertInsideRootWithMinTouchTarget(scanQrBtn, root, minTouchPx, minTouchPx)
        assertInsideRootWithMinTouchTarget(addPcBtn, root, minTouchPx, minTouchPx)
        assertTrue("Add Manually should stack below Scan QR when scaled (scan=${scanQrBtn.bounds()}, add=${addPcBtn.bounds()}, root=$root)", addPcBtn.bounds().top >= scanQrBtn.bounds().bottom - 1f)

        val pairBtn = composeRule.onNodeWithTag("pair_pin_submit_button")
        pairBtn.performScrollTo()
        assertInsideRootWithMinTouchTarget(pairBtn, root, minTouchPx, minTouchPx)
    }
}
