package satti.ibraheem

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Looper
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowVibrator
import satti.ibraheem.data.AppDatabase
import satti.ibraheem.data.LazyAssPreferencesRepository
import satti.ibraheem.data.PcSystemRepository
import satti.ibraheem.data.PowerScheduleRepository
import satti.ibraheem.data.VlcMediaRepository
import satti.ibraheem.data.VlcPlaybackRepository
import satti.ibraheem.ui.components.settings.HapticsSettingsSection
import satti.ibraheem.ui.theme.LazyAssTheme
import satti.ibraheem.util.HapticFeedbackManager
import satti.ibraheem.util.HapticIntensity
import satti.ibraheem.viewmodel.LazyAssUiState
import satti.ibraheem.viewmodel.LazyAssViewModel
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HapticFeedbackManagerTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var vibrator: Vibrator
    private lateinit var shadowVibrator: ShadowVibrator

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        shadowVibrator = Shadows.shadowOf(vibrator)
        shadowVibrator.setHasVibrator(true)
        shadowVibrator.setHasAmplitudeControl(true)
        vibrator.cancel()
    }

    @After
    fun tearDown() {
        vibrator.cancel()
    }

    @Test
    fun pulseSpecs_strictlyIncreaseAcrossLightMediumAndStrong() {
        val clickLight = HapticFeedbackManager.resolveClickSpec(HapticIntensity.LIGHT)
        val clickMed = HapticFeedbackManager.resolveClickSpec(HapticIntensity.MEDIUM)
        val clickStrong = HapticFeedbackManager.resolveClickSpec(HapticIntensity.STRONG)
        assertTrue(clickLight.durationMs < clickMed.durationMs && clickMed.durationMs < clickStrong.durationMs)
        assertTrue(clickLight.amplitude < clickMed.amplitude && clickMed.amplitude < clickStrong.amplitude)

        val powerLight = HapticFeedbackManager.resolvePowerActionSpec(HapticIntensity.LIGHT)
        val powerMed = HapticFeedbackManager.resolvePowerActionSpec(HapticIntensity.MEDIUM)
        val powerStrong = HapticFeedbackManager.resolvePowerActionSpec(HapticIntensity.STRONG)
        assertTrue(powerLight.durationMs < powerMed.durationMs && powerMed.durationMs < powerStrong.durationMs)
        assertTrue(powerLight.amplitude < powerMed.amplitude && powerMed.amplitude < powerStrong.amplitude)

        val sliderLight = HapticFeedbackManager.resolveSliderTickSpec(HapticIntensity.LIGHT)
        val sliderMed = HapticFeedbackManager.resolveSliderTickSpec(HapticIntensity.MEDIUM)
        val sliderStrong = HapticFeedbackManager.resolveSliderTickSpec(HapticIntensity.STRONG)
        assertTrue(sliderLight.durationMs < sliderMed.durationMs && sliderMed.durationMs < sliderStrong.durationMs)
        assertTrue(sliderLight.amplitude < sliderMed.amplitude && sliderMed.amplitude < sliderStrong.amplitude)
    }

    @Test
    fun managerOnApi36_emitsDistinctDurationsPerIntensityForClickPowerAndSlider() {
        val manager = HapticFeedbackManager(app)

        val clickDurations = HapticIntensity.entries.map { intensity ->
            vibrator.cancel()
            manager.performClick(enabled = true, intensity = intensity)
            assertTrue(shadowVibrator.isVibrating)
            shadowVibrator.milliseconds
        }
        assertEquals(listOf(10L, 28L, 55L), clickDurations)

        val powerDurations = HapticIntensity.entries.map { intensity ->
            vibrator.cancel()
            manager.performPowerAction(enabled = true, intensity = intensity)
            assertTrue(shadowVibrator.isVibrating)
            shadowVibrator.milliseconds
        }
        assertEquals(listOf(25L, 65L, 130L), powerDurations)

        val sliderDurations = HapticIntensity.entries.map { intensity ->
            vibrator.cancel()
            manager.performSliderTick(enabled = true, intensity = intensity)
            assertTrue(shadowVibrator.isVibrating)
            shadowVibrator.milliseconds
        }
        assertEquals(listOf(6L, 16L, 34L), sliderDurations)
    }

    @Test
    fun managerWithoutAmplitudeControl_respectsDurationsAndWaveformsWithoutCrashing() {
        shadowVibrator.setHasAmplitudeControl(false)
        val manager = HapticFeedbackManager(app)

        HapticIntensity.entries.forEach { intensity ->
            vibrator.cancel()
            manager.performClick(enabled = true, intensity = intensity)
            assertTrue(shadowVibrator.isVibrating)

            vibrator.cancel()
            manager.performSuccess(enabled = true, intensity = intensity)
            assertTrue(shadowVibrator.isVibrating)

            vibrator.cancel()
            manager.performError(enabled = true, intensity = intensity)
            assertTrue(shadowVibrator.isVibrating)
        }

        vibrator.cancel()
        manager.performPowerAction(enabled = false, intensity = HapticIntensity.STRONG)
        assertFalse(shadowVibrator.isVibrating)
    }

    @Test
    fun viewModelSetHapticIntensity_persistsWithoutDuplicateVibration_andTestFeedbackVibratesOnce() {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefsRepo = LazyAssPreferencesRepository.getInstance(app)
        val store = ViewModelStore()
        try {
            val vm = ViewModelProvider(
                store,
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T {
                        return LazyAssViewModel(
                            application = app,
                            prefsRepo = prefsRepo,
                            systemRepo = PcSystemRepository(),
                            vlcPlaybackRepo = VlcPlaybackRepository.getInstance(app),
                            vlcMediaRepo = VlcMediaRepository(),
                            hapticManager = HapticFeedbackManager(app),
                            dao = db.pcProfileDao(),
                            powerScheduleRepo = PowerScheduleRepository.getInstance(app)
                        ) as T
                    }
                }
            )[LazyAssViewModel::class.java]

            vibrator.cancel()
            vm.setHapticIntensity(HapticIntensity.LIGHT)
            val deadline = System.currentTimeMillis() + 3000L
            while (vm.uiState.value.hapticIntensity != HapticIntensity.LIGHT && System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS)
                Thread.sleep(10)
            }
            assertEquals(HapticIntensity.LIGHT, vm.uiState.value.hapticIntensity)
            assertFalse(shadowVibrator.isVibrating)

            vm.testHapticFeedback(HapticIntensity.STRONG)
            assertTrue(shadowVibrator.isVibrating)
            assertEquals(130L, shadowVibrator.milliseconds)
        } finally {
            store.clear()
            runBlocking { prefsRepo.setHapticIntensity(HapticIntensity.MEDIUM) }
            db.close()
        }
    }

    @Test
    fun hapticsSettingsSection_selectsAndPreviewsEachIntensityWithAccessibleTouchTarget() {
        val setCalls = mutableListOf<HapticIntensity>()
        val testCalls = mutableListOf<HapticIntensity>()

        composeRule.setContent {
            LazyAssTheme(darkTheme = true) {
                androidx.compose.foundation.layout.Column {
                    HapticsSettingsSection(
                        state = LazyAssUiState(hapticEnabled = true, hapticIntensity = HapticIntensity.MEDIUM),
                        onSetHapticEnabled = {},
                        onSetHapticIntensity = { setCalls += it },
                        onSetHapticOnButtons = {},
                        onSetHapticOnSliders = {},
                        onSetHapticOnPowerActions = {},
                        onTestHaptic = { testCalls += it }
                    )
                }
            }
        }

        HapticIntensity.entries.forEach { level ->
            composeRule.onNodeWithTag("haptic_intensity_${level.name.lowercase()}")
                .assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp)
                .performClick()
        }

        assertEquals(HapticIntensity.entries, setCalls)
        assertEquals(HapticIntensity.entries, testCalls)
    }
}
