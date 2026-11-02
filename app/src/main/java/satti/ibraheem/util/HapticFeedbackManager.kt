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

class HapticFeedbackManager(context: Context) {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibratorManager =
            context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        vibratorManager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun hasVibrator(): Boolean = vibrator?.hasVibrator() == true

    fun performClick(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || vibrator == null || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val effectId = if (intensity == HapticIntensity.LIGHT) {
                    VibrationEffect.EFFECT_TICK
                } else {
                    VibrationEffect.EFFECT_CLICK
                }
                vibrator.vibrate(VibrationEffect.createPredefined(effectId))
                return
            } catch (_: Exception) {
            }
        }
        val duration = when (intensity) {
            HapticIntensity.LIGHT -> 15L
            HapticIntensity.MEDIUM -> 30L
            HapticIntensity.STRONG -> 50L
        }
        val amplitude = when (intensity) {
            HapticIntensity.LIGHT -> 80
            HapticIntensity.MEDIUM -> 180
            HapticIntensity.STRONG -> 255
        }
        vibrate(duration, amplitude)
    }

    fun performPowerAction(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || vibrator == null || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK))
                return
            } catch (_: Exception) {
            }
        }
        val duration = when (intensity) {
            HapticIntensity.LIGHT -> 40L
            HapticIntensity.MEDIUM -> 75L
            HapticIntensity.STRONG -> 130L
        }
        val amplitude = when (intensity) {
            HapticIntensity.LIGHT -> 120
            HapticIntensity.MEDIUM -> 220
            HapticIntensity.STRONG -> 255
        }
        vibrate(duration, amplitude)
    }

    fun performSliderTick(enabled: Boolean, intensity: HapticIntensity = HapticIntensity.MEDIUM) {
        if (!enabled || vibrator == null || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
                return
            } catch (_: Exception) {
            }
        }
        val duration = when (intensity) {
            HapticIntensity.LIGHT -> 8L
            HapticIntensity.MEDIUM -> 14L
            HapticIntensity.STRONG -> 24L
        }
        val amplitude = when (intensity) {
            HapticIntensity.LIGHT -> 45
            HapticIntensity.MEDIUM -> 100
            HapticIntensity.STRONG -> 175
        }
        vibrate(duration, amplitude)
    }

    fun performSuccess(enabled: Boolean) {
        if (!enabled || vibrator == null || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(
                        longArrayOf(0, 30, 50, 40),
                        intArrayOf(0, 160, 0, 230),
                        -1
                    )
                )
            } catch (_: Exception) {
                vibrate(50L, 200)
            }
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(longArrayOf(0, 30, 50, 40), -1)
        }
    }

    fun performError(enabled: Boolean) {
        if (!enabled || vibrator == null || !vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(
                        longArrayOf(0, 60, 40, 90),
                        intArrayOf(0, 220, 0, 255),
                        -1
                    )
                )
            } catch (_: Exception) {
                vibrate(80L, 255)
            }
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(longArrayOf(0, 60, 40, 90), -1)
        }
    }

    private fun vibrate(durationMs: Long, amplitude: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(
                        durationMs,
                        amplitude.coerceIn(1, 255)
                    )
                )
            } catch (_: Exception) {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(durationMs)
            }
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(durationMs)
        }
    }
}
