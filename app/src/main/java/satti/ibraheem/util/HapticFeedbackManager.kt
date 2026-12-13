package satti.ibraheem.util

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

enum class HapticIntensity {
    LIGHT,
    MEDIUM,
    STRONG;

    val displayName: String
        get() = when (this) {
            LIGHT -> "Light"
            MEDIUM -> "Medium"
            STRONG -> "Strong"
        }
}

internal data class HapticPulseSpec(
    val durationMs: Long,
    val amplitude: Int
)

internal data class HapticWaveformSpec(
    val timingsMs: LongArray,
    val amplitudes: IntArray,
    val fallbackDurationMs: Long,
    val fallbackAmplitude: Int
)

class HapticFeedbackManager(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibratorManager =
            context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vibratorManager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val hasVibratorHardware: Boolean by lazy(LazyThreadSafetyMode.NONE) {
        vibrator?.hasVibrator() == true
    }

    private val supportsAmplitudeControl: Boolean by lazy(LazyThreadSafetyMode.NONE) {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && (vibrator?.hasAmplitudeControl() == true)
    }

    fun hasVibrator(): Boolean = hasVibratorHardware

    fun performClick(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || !hasVibratorHardware) return
        val spec = resolveClickSpec(intensity)
        vibrate(spec.durationMs, spec.amplitude)
    }

    fun performPowerAction(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || !hasVibratorHardware) return
        val spec = resolvePowerActionSpec(intensity)
        vibrate(spec.durationMs, spec.amplitude)
    }

    fun performSliderTick(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || !hasVibratorHardware) return
        val spec = resolveSliderTickSpec(intensity)
        vibrate(spec.durationMs, spec.amplitude)
    }

    fun performSuccess(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || !hasVibratorHardware) return
        vibrateWaveform(resolveSuccessWaveform(intensity))
    }

    fun performError(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || !hasVibratorHardware) return
        vibrateWaveform(resolveErrorWaveform(intensity))
    }

    private fun vibrateWaveform(spec: HapticWaveformSpec) {
        val activeVibrator = vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val effect = if (supportsAmplitudeControl) {
                    VibrationEffect.createWaveform(spec.timingsMs, spec.amplitudes, -1)
                } else {
                    VibrationEffect.createWaveform(spec.timingsMs, -1)
                }
                activeVibrator.vibrate(effect)
                return
            } catch (_: Exception) {
                vibrate(spec.fallbackDurationMs, spec.fallbackAmplitude)
                return
            }
        }
        @Suppress("DEPRECATION")
        activeVibrator.vibrate(spec.timingsMs, -1)
    }

    private fun vibrate(durationMs: Long, amplitude: Int) {
        val activeVibrator = vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val resolvedAmplitude = if (supportsAmplitudeControl) {
                    amplitude.coerceIn(1, 255)
                } else {
                    VibrationEffect.DEFAULT_AMPLITUDE
                }
                activeVibrator.vibrate(
                    VibrationEffect.createOneShot(durationMs, resolvedAmplitude)
                )
            } catch (_: Exception) {
                @Suppress("DEPRECATION")
                activeVibrator.vibrate(durationMs)
            }
        } else {
            @Suppress("DEPRECATION")
            activeVibrator.vibrate(durationMs)
        }
    }

    internal companion object {
        fun resolveClickSpec(intensity: HapticIntensity): HapticPulseSpec = when (intensity) {
            HapticIntensity.LIGHT -> HapticPulseSpec(durationMs = 10L, amplitude = 55)
            HapticIntensity.MEDIUM -> HapticPulseSpec(durationMs = 28L, amplitude = 150)
            HapticIntensity.STRONG -> HapticPulseSpec(durationMs = 55L, amplitude = 255)
        }

        fun resolvePowerActionSpec(intensity: HapticIntensity): HapticPulseSpec = when (intensity) {
            HapticIntensity.LIGHT -> HapticPulseSpec(durationMs = 25L, amplitude = 70)
            HapticIntensity.MEDIUM -> HapticPulseSpec(durationMs = 65L, amplitude = 170)
            HapticIntensity.STRONG -> HapticPulseSpec(durationMs = 130L, amplitude = 255)
        }

        fun resolveSliderTickSpec(intensity: HapticIntensity): HapticPulseSpec = when (intensity) {
            HapticIntensity.LIGHT -> HapticPulseSpec(durationMs = 6L, amplitude = 40)
            HapticIntensity.MEDIUM -> HapticPulseSpec(durationMs = 16L, amplitude = 125)
            HapticIntensity.STRONG -> HapticPulseSpec(durationMs = 34L, amplitude = 240)
        }

        fun resolveSuccessWaveform(intensity: HapticIntensity): HapticWaveformSpec = when (intensity) {
            HapticIntensity.LIGHT -> HapticWaveformSpec(
                timingsMs = longArrayOf(0, 18, 40, 26),
                amplitudes = intArrayOf(0, 75, 0, 115),
                fallbackDurationMs = 26L,
                fallbackAmplitude = 100
            )
            HapticIntensity.MEDIUM -> HapticWaveformSpec(
                timingsMs = longArrayOf(0, 30, 50, 42),
                amplitudes = intArrayOf(0, 145, 0, 200),
                fallbackDurationMs = 42L,
                fallbackAmplitude = 180
            )
            HapticIntensity.STRONG -> HapticWaveformSpec(
                timingsMs = longArrayOf(0, 48, 55, 68),
                amplitudes = intArrayOf(0, 210, 0, 255),
                fallbackDurationMs = 68L,
                fallbackAmplitude = 255
            )
        }

        fun resolveErrorWaveform(intensity: HapticIntensity): HapticWaveformSpec = when (intensity) {
            HapticIntensity.LIGHT -> HapticWaveformSpec(
                timingsMs = longArrayOf(0, 35, 35, 50),
                amplitudes = intArrayOf(0, 100, 0, 130),
                fallbackDurationMs = 50L,
                fallbackAmplitude = 120
            )
            HapticIntensity.MEDIUM -> HapticWaveformSpec(
                timingsMs = longArrayOf(0, 55, 40, 80),
                amplitudes = intArrayOf(0, 180, 0, 220),
                fallbackDurationMs = 80L,
                fallbackAmplitude = 200
            )
            HapticIntensity.STRONG -> HapticWaveformSpec(
                timingsMs = longArrayOf(0, 80, 45, 115),
                amplitudes = intArrayOf(0, 240, 0, 255),
                fallbackDurationMs = 115L,
                fallbackAmplitude = 255
            )
        }
    }
}
