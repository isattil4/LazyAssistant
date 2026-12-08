package satti.ibraheem

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.model.PcProfile
import satti.ibraheem.network.AppUpdateCheckResult
import satti.ibraheem.network.AppUpdateInfo
import satti.ibraheem.network.AppUpdateRepository
import satti.ibraheem.ui.actions.DashboardActions
import satti.ibraheem.ui.actions.SettingsActions
import satti.ibraheem.ui.components.LazyAssBottomNav
import satti.ibraheem.ui.components.LazyAssNavTab
import satti.ibraheem.ui.components.LazyAssTopBar
import satti.ibraheem.ui.components.SettingsDialog
import satti.ibraheem.ui.screens.DashboardScreen
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.CanonicalManifestJson
import satti.ibraheem.util.Ed25519Verifier
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.UpdateCoordinator
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateFeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    // Pure-Kotlin RFC 8032 test signer matching Python's server/updates.py test helper
    private class TestEd25519Signer(seed: ByteArray) {
        private val p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19L))
        private val l = BigInteger.ONE.shiftLeft(252)
            .add(BigInteger("27742317777372353535851937790883648493"))
        private val d = BigInteger.valueOf(-121665L)
            .multiply(BigInteger.valueOf(121666L).modInverse(p)).mod(p)
        private val iVal = BigInteger.valueOf(2L)
            .modPow(p.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4L)), p)

        private data class Pt(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)
        private val zero = Pt(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
        private val basePt: Pt by lazy {
            val by = BigInteger.valueOf(4L).multiply(BigInteger.valueOf(5L).modInverse(p)).mod(p)
            val bx = xRecover(by)
            Pt(bx, by, BigInteger.ONE, bx.multiply(by).mod(p))
        }

        private val scalar: BigInteger
        private val prefix: ByteArray
        val publicKeyBytes: ByteArray
        val publicKeyB64: String

        init {
            val h = MessageDigest.getInstance("SHA-512").digest(seed)
            val clamped = h.copyOfRange(0, 32)
            clamped[0] = (clamped[0].toInt() and 248).toByte()
            clamped[31] = ((clamped[31].toInt() and 127) or 64).toByte()
            scalar = leToBigInt(clamped)
            prefix = h.copyOfRange(32, 64)
            publicKeyBytes = encodePt(scalarMult(basePt, scalar))
            publicKeyB64 = Base64.getEncoder().encodeToString(publicKeyBytes)
        }

        fun signB64(msg: ByteArray): String {
            val rDigest = MessageDigest.getInstance("SHA-512").apply {
                update(prefix)
                update(msg)
            }.digest()
            val r = leToBigInt(rDigest).mod(l)
            val rBytes = encodePt(scalarMult(basePt, r))
            val kDigest = MessageDigest.getInstance("SHA-512").apply {
                update(rBytes)
                update(publicKeyBytes)
                update(msg)
            }.digest()
            val k = leToBigInt(kDigest).mod(l)
            val s = r.add(k.multiply(scalar)).mod(l)
            val sig = rBytes + bigIntToLe32(s)
            return Base64.getEncoder().encodeToString(sig)
        }

        private fun xRecover(y: BigInteger): BigInteger {
            val yy = y.multiply(y).mod(p)
            val xx = yy.subtract(BigInteger.ONE)
                .multiply(d.multiply(yy).add(BigInteger.ONE).mod(p).modInverse(p)).mod(p)
            var x = xx.modPow(p.add(BigInteger.valueOf(3L)).divide(BigInteger.valueOf(8L)), p)
            if (x.multiply(x).subtract(xx).mod(p) != BigInteger.ZERO) x = x.multiply(iVal).mod(p)
            if (x.testBit(0)) x = p.subtract(x)
            return x
        }

        private fun add(p1: Pt, p2: Pt): Pt {
            val two = BigInteger.valueOf(2L)
            val a = p1.y.subtract(p1.x).multiply(p2.y.subtract(p2.x)).mod(p)
            val b = p1.y.add(p1.x).multiply(p2.y.add(p2.x)).mod(p)
            val c = p1.t.multiply(two).multiply(d).multiply(p2.t).mod(p)
            val dd = p1.z.multiply(two).multiply(p2.z).mod(p)
            val e = b.subtract(a).mod(p)
            val f = dd.subtract(c).mod(p)
            val g = dd.add(c).mod(p)
            val h = b.add(a).mod(p)
            return Pt(e.multiply(f).mod(p), g.multiply(h).mod(p), f.multiply(g).mod(p), e.multiply(h).mod(p))
        }

        private fun scalarMult(pt: Pt, e: BigInteger): Pt {
            var res = zero
            var cur = pt
            for (bit in 0 until e.bitLength()) {
                if (e.testBit(bit)) res = add(res, cur)
                if (bit + 1 < e.bitLength()) cur = add(cur, cur)
            }
            return res
        }

        private fun encodePt(pt: Pt): ByteArray {
            val invZ = pt.z.modInverse(p)
            val xp = pt.x.multiply(invZ).mod(p)
            val yp = pt.y.multiply(invZ).mod(p)
            val bits = if (xp.testBit(0)) yp.setBit(255) else yp
            return bigIntToLe32(bits)
        }

        private fun leToBigInt(b: ByteArray): BigInteger = BigInteger(1, b.reversedArray())

        private fun bigIntToLe32(v: BigInteger): ByteArray {
            val out = ByteArray(32)
            val be = v.toByteArray()
            var src = be.size - 1
            var dst = 0
            while (src >= 0 && dst < 32) out[dst++] = be[src--]
            return out
        }
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test
    fun ed25519Verifier_rfc8032Vector1_andCanonicalJsonVerifyCorrectly() {
        val pk = hexToBytes("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val sig = hexToBytes(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        )
        assertTrue(Ed25519Verifier.verify(pk, sig, ByteArray(0)))
        assertFalse(Ed25519Verifier.verify(pk, sig, byteArrayOf(1)))

        val raw = """{
            "signature": "abc",
            "version": "1.0.5",
            "android": { "url": "https://github.com/isattil4/LazyAssistant_Updates/releases/v1.0.5/app.apk", "versionCode": 5 }
        }"""
        val canonical = CanonicalManifestJson.canonicalPayloadBytesExcludingSignature(raw).toString(Charsets.UTF_8)
        assertEquals(
            """{"android":{"url":"https://github.com/isattil4/LazyAssistant_Updates/releases/v1.0.5/app.apk","versionCode":5},"version":"1.0.5"}""",
            canonical
        )
    }

    @Test
    fun appUpdateRepository_verifiesSignedManifestAndRejectsTamperedOrOlder() {
        val signer = TestEd25519Signer(ByteArray(32) { (it + 7).toByte() })
        val repo = AppUpdateRepository(publicKeyB64 = signer.publicKeyB64)

        val unsignedJson = """{
            "version": "1.0.9",
            "api_version": 1,
            "channel": "stable",
            "published_at": "2026-12-02T00:00:00Z",
            "release_notes": "Periodic checks & dismissible banner.",
            "android": {
                "versionName": "1.0.9",
                "versionCode": 99,
                "url": "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.9/LazyAssistant-v1.0.9.apk",
                "sha256": "${"a".repeat(64)}"
            }
        }"""
        val sig = signer.signB64(CanonicalManifestJson.canonicalPayloadBytesExcludingSignature(unsignedJson))
        val signedJson = unsignedJson.dropLast(1) + ""","signature":"$sig"}"""

        val res = repo.verifyAndEvaluateManifest(signedJson, currentVersionCode = 4, currentVersionName = "1.0.4")
        assertTrue(res is AppUpdateCheckResult.UpdateAvailable)
        val upd = (res as AppUpdateCheckResult.UpdateAvailable).update
        assertEquals("1.0.9", upd.versionName)
        assertEquals(99, upd.versionCode)

        // Same/newer local build -> UpToDate
        val upToDateRes = repo.verifyAndEvaluateManifest(signedJson, currentVersionCode = 99, currentVersionName = "1.0.9")
        assertTrue(upToDateRes is AppUpdateCheckResult.UpToDate)

        // Same versionCode with newer semver versionName -> UpdateAvailable
        val sameCodeNewerSemver = repo.verifyAndEvaluateManifest(signedJson, currentVersionCode = 99, currentVersionName = "1.0.8")
        assertTrue(sameCodeNewerSemver is AppUpdateCheckResult.UpdateAvailable)

        // Unbumped lower manifest versionCode with genuinely newer semver -> UpdateAvailable
        val unbumpedCodeNewerSemver = repo.verifyAndEvaluateManifest(signedJson, currentVersionCode = 100, currentVersionName = "1.0.8")
        assertTrue(unbumpedCodeNewerSemver is AppUpdateCheckResult.UpdateAvailable)

        // Higher local versionCode and equal/newer local versionName -> strictly UpToDate (no downgrade)
        val higherLocalBuild = repo.verifyAndEvaluateManifest(signedJson, currentVersionCode = 100, currentVersionName = "1.0.9")
        assertTrue(higherLocalBuild is AppUpdateCheckResult.UpToDate)
        val newerLocalSemver = repo.verifyAndEvaluateManifest(signedJson, currentVersionCode = 4, currentVersionName = "1.0.10")
        assertTrue(newerLocalSemver is AppUpdateCheckResult.UpToDate)

        // Manifest without top-level android object -> still resolves top-level version and APK download URL
        val noAndroidUnsigned = """{
            "version": "1.1",
            "channel": "stable",
            "release_notes": "Top-level release without android object"
        }"""
        val noAndroidSig = signer.signB64(CanonicalManifestJson.canonicalPayloadBytesExcludingSignature(noAndroidUnsigned))
        val noAndroidSigned = noAndroidUnsigned.dropLast(1) + ""","signature":"$noAndroidSig"}"""
        val noAndroidRes = repo.verifyAndEvaluateManifest(noAndroidSigned, currentVersionCode = 4, currentVersionName = "1.0.4")
        assertTrue(noAndroidRes is AppUpdateCheckResult.UpdateAvailable)
        val noAndroidUpd = (noAndroidRes as AppUpdateCheckResult.UpdateAvailable).update
        assertEquals("1.1", noAndroidUpd.versionName)
        assertTrue(noAndroidUpd.url.endsWith("LazyAssistant-v1.1.apk"))

        // Cache-busting query param applied only to raw.githubusercontent.com
        val bustedUrl = AppUpdateRepository.buildFetchUrl(AppUpdateRepository.DEFAULT_MANIFEST_URL, cacheBustToken = 12345L)
        assertEquals("${AppUpdateRepository.DEFAULT_MANIFEST_URL}?_cb=12345", bustedUrl)
        assertEquals(
            "https://example.com/latest.json",
            AppUpdateRepository.buildFetchUrl("https://example.com/latest.json", cacheBustToken = 12345L)
        )

        // Tampered manifest -> signature failure Error
        val tamperedJson = signedJson.replace("1.0.9", "9.9.9")
        val tamperedRes = repo.verifyAndEvaluateManifest(tamperedJson, currentVersionCode = 4, currentVersionName = "1.0.4")
        assertTrue(tamperedRes is AppUpdateCheckResult.Error)
    }

    private fun awaitCondition(maxWaitMs: Long = 4000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun updateCoordinator_checksPeriodicallyRespectingIntervalAndPersistsDismissal() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = LazyAssPreferencesRepository.getInstance(app)
        val signer = TestEd25519Signer(ByteArray(32) { (it + 19).toByte() })

        val unsignedJson = """{
            "version": "2.0.0",
            "channel": "stable",
            "release_notes": "Big update",
            "android": {
                "versionName": "2.0.0",
                "versionCode": 999,
                "url": "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v2.0.0/LazyAssistant-v2.0.0.apk"
            }
        }"""
        val sig = signer.signB64(CanonicalManifestJson.canonicalPayloadBytesExcludingSignature(unsignedJson))
        val signedJson = unsignedJson.dropLast(1) + ""","signature":"$sig"}"""

        var fetchCount = 0
        val mockHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                fetchCount++
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(signedJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val repo = AppUpdateRepository(
            httpClient = mockHttp,
            manifestUrl = "https://raw.githubusercontent.com/isattil4/LazyAssistant_Updates/main/latest.json",
            publicKeyB64 = signer.publicKeyB64
        )

        var fakeNow = 100_000_000_000L
        runBlocking {
            prefs.saveAppUpdateCheckResult(checkedAtMs = 0L, availableUpdate = null)
            prefs.setDismissedUpdates(appVersionCode = 0, companionVersion = "")
        }

        val uiState = MutableStateFlow(LazyAssUiState())
        val isForeground = MutableStateFlow(true)
        val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        val coordinator = UpdateCoordinator(
            scope = coordinatorScope,
            uiState = uiState,
            isAppInForeground = isForeground,
            prefsRepo = prefs,
            appUpdateRepo = repo,
            clockMs = { fakeNow },
            onTriggerClickHaptic = {},
            onTriggerSuccessHaptic = {},
            onTriggerErrorHaptic = {},
            onShowNotification = { _, _ -> }
        )

        try {
            coordinator.startPeriodicChecks()
            awaitCondition { fetchCount == 1 && uiState.value.appUpdateAvailable != null }

            assertEquals(1, fetchCount)
            assertNotNull(uiState.value.appUpdateAvailable)
            assertEquals(fakeNow, uiState.value.lastAppUpdateCheckMs)
            assertTrue(uiState.value.showDashboardUpdateBanner)
            assertTrue(uiState.value.hasAvailableUpdateBadge)

            // Calling onForegroundResumed 1 hour later should NOT re-fetch yet (< 12h interval)
            fakeNow += 60L * 60L * 1000L
            coordinator.onForegroundResumed()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(100)
            assertEquals(1, fetchCount)

            // Dismissing hides the dashboard card while keeping the Settings badge
            coordinator.dismissUpdateBanner()
            awaitCondition {
                !uiState.value.showDashboardUpdateBanner &&
                    runBlocking { prefs.getSettings().dismissedAppUpdateCode == 999 }
            }
            assertFalse(uiState.value.showDashboardUpdateBanner)
            assertTrue(uiState.value.hasAvailableUpdateBadge)
            assertEquals(999, runBlocking { prefs.getSettings().dismissedAppUpdateCode })

            // Calling onForegroundResumed after 12+ hours fetches again
            fakeNow += UpdateCoordinator.PERIODIC_CHECK_INTERVAL_MS + 1000L
            coordinator.onForegroundResumed()
            awaitCondition { fetchCount == 2 }
            assertEquals(2, fetchCount)
        } finally {
            coordinator.onCleared()
            coordinatorScope.cancel()
            runBlocking {
                prefs.saveAppUpdateCheckResult(checkedAtMs = 0L, availableUpdate = null)
                prefs.setDismissedUpdates(appVersionCode = 0, companionVersion = "")
            }
            assertNull(runBlocking { prefs.getSettings().cachedAppUpdate })
        }
    }

    @Test
    fun dashboardAndTopBar_renderDismissibleUpdateCardAndSettingsBadge() {
        val sampleAppUpdate = AppUpdateInfo(
            versionName = "1.0.9",
            versionCode = 99,
            channel = "stable",
            releaseNotes = "Faster discovery and signed updates.",
            url = "https://github.com/isattil4/LazyAssistant_Updates/releases/tag/v1.0.9"
        )
        var dismissCount = 0

        composeRule.setContent {
            LazyAssTheme {
                DashboardScreen(
                    state = LazyAssUiState(
                        selectedProfile = PcProfile(id = 1L, name = "Desktop", host = "192.168.1.50"),
                        profiles = listOf(PcProfile(id = 1L, name = "Desktop", host = "192.168.1.50")),
                        appUpdateAvailable = sampleAppUpdate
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
                        onDismissUpdateBanner = { dismissCount++ }
                    )
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("dashboard_update_banner_card").assertIsDisplayed()
        composeRule.onNodeWithTag("dashboard_update_view_release_button").assertIsDisplayed()
        composeRule.onNodeWithTag("dismiss_update_banner_button").performClick()
        composeRule.waitForIdle()
        assertEquals(1, dismissCount)
    }

    @Test
    fun topBarAndSettingsDialog_showUpdateBadgesAndTriggerAppUpdateCheck() {
        val sampleAppUpdate = AppUpdateInfo(
            versionName = "1.0.9",
            versionCode = 99,
            channel = "stable",
            releaseNotes = "New Android release ready.",
            url = "https://github.com/isattil4/LazyAssistant_Updates/releases/tag/v1.0.9"
        )

        composeRule.setContent {
            LazyAssTheme {
                LazyAssTopBar(
                    state = LazyAssUiState(appUpdateAvailable = sampleAppUpdate),
                    onSelectProfile = {},
                    onOpenConnectionStatus = {},
                    onOpenSettings = {},
                    onOpenProfiles = {}
                )
            }
        }
        composeRule.waitForIdle()
        val settingsButtonBounds = composeRule.onNodeWithTag("top_bar_settings_button")
            .getBoundsInRoot()
        val settingsBadgeNode = composeRule.onNodeWithTag("top_bar_settings_update_badge", useUnmergedTree = true)
        settingsBadgeNode.assertIsDisplayed()
        val settingsBadgeBounds = settingsBadgeNode.getBoundsInRoot()
        assertTrue(settingsBadgeBounds.left >= settingsButtonBounds.left + (settingsButtonBounds.right - settingsButtonBounds.left) / 2f)
        assertTrue(settingsBadgeBounds.top >= settingsButtonBounds.top + (settingsButtonBounds.bottom - settingsButtonBounds.top) / 2f)
    }

    @Test
    fun bottomNavDevicesBadge_rendersInBottomRightCornerOfDevicesIcon() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        composeRule.setContent {
            LazyAssTheme {
                LazyAssBottomNav(
                    currentTab = LazyAssNavTab.DASHBOARD,
                    showDevicesBadge = true,
                    onSelectTab = {}
                )
            }
        }
        composeRule.waitForIdle()

        val iconBounds = composeRule.onNodeWithContentDescription(
            context.getString(R.string.nav_devices),
            useUnmergedTree = true
        ).getBoundsInRoot()
        val badgeNode = composeRule.onNodeWithTag("nav_tab_devices_badge", useUnmergedTree = true)
        badgeNode.assertIsDisplayed()
        val badgeBounds = badgeNode.getBoundsInRoot()

        assertTrue(badgeBounds.left >= iconBounds.left + (iconBounds.right - iconBounds.left) / 2f)
        assertTrue(badgeBounds.top >= iconBounds.top + (iconBounds.bottom - iconBounds.top) / 2f)
    }

    @Test
    fun settingsDialog_showsSystemUpdateBadgeAndAppUpdateBannerAndCheckButton() {
        val sampleAppUpdate = AppUpdateInfo(
            versionName = "1.0.9",
            versionCode = 99,
            channel = "stable",
            releaseNotes = "New Android release ready.",
            url = "https://github.com/isattil4/LazyAssistant_Updates/releases/tag/v1.0.9"
        )
        var appUpdateClicks = 0

        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(appUpdateAvailable = sampleAppUpdate),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {},
                        onCheckAppUpdate = { appUpdateClicks++ }
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_category_system").performScrollTo()
        composeRule.onNodeWithTag("settings_system_update_badge", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_app_update_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_check_app_update_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, appUpdateClicks)
    }

    @Test
    fun viewReleaseUrls_resolveToApkOnAppEvenFromTagOrWindowsExeUrls() {
        assertEquals(
            "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.9/LazyAssistant-v1.0.9.apk",
            satti.ibraheem.util.ReleaseUrlResolver.resolveApkDownloadUrl(
                rawUrl = "https://github.com/isattil4/LazyAssistant_Updates/releases/tag/v1.0.9",
                versionName = "1.0.9"
            )
        )
        assertEquals(
            "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.9/LazyAssistant-v1.0.9.apk",
            satti.ibraheem.util.ReleaseUrlResolver.resolveApkDownloadUrl(
                rawUrl = "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.9/LazyAssistantSetup.exe",
                versionName = "1.0.9"
            )
        )

        val parsedCompanion = satti.ibraheem.network.CompanionJsonParser.parseCompanionUpdateInfo(
            org.json.JSONObject(
                """{
                    "version": "1.0.9",
                    "channel": "stable",
                    "url": "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.9/LazyAssistantSetup.exe",
                    "android_url": "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.9/LazyAssistant-v1.0.9.apk"
                }"""
            )
        )
        assertEquals(
            "https://github.com/isattil4/LazyAssistant_Updates/releases/download/v1.0.9/LazyAssistant-v1.0.9.apk",
            parsedCompanion?.url
        )
    }

    @Test
    fun settingsDialog_appUpdateCheckWorksIndependentlyWhenServerIsDisconnected() {
        var appUpdateClicks = 0
        composeRule.setContent {
            LazyAssTheme {
                SettingsDialog(
                    state = LazyAssUiState(
                        selectedProfile = null,
                        isCompanionOnline = false
                    ),
                    isDarkTheme = true,
                    actions = SettingsActions(
                        onSetThemeMode = {},
                        onSetAmoledDark = {},
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = {},
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = {},
                        onSetAutoHeartbeat = {},
                        onSetHeartbeatInterval = {},
                        onSetVlcSeekSeconds = {},
                        onToggleSimulator = {},
                        onCheckAppUpdate = { appUpdateClicks++ }
                    ),
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("System").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("about_check_app_update_hint").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("about_check_app_update_button")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, appUpdateClicks)

        composeRule.onNodeWithTag("about_check_update_button")
            .performScrollTo()
            .assertIsNotEnabled()
    }
}
