package satti.ibraheem.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = RawPulseCyanDark,
    onPrimary = Color(0xFF03171E),
    primaryContainer = Color(0xFF083344),
    onPrimaryContainer = Color(0xFFCFFAFE),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF002D40),
    secondaryContainer = Color(0xFF0C4A6E),
    onSecondaryContainer = Color(0xFFE0F2FE),
    tertiary = RawPulseEmeraldDark,
    onTertiary = Color(0xFF003822),
    tertiaryContainer = Color(0xFF064E3B),
    onTertiaryContainer = Color(0xFFD1FAE5),
    error = RawPulseRoseDark,
    onError = Color(0xFF4C0519),
    errorContainer = Color(0xFF881337),
    onErrorContainer = Color(0xFFFFE4E6),
    background = RawDarkBg,
    onBackground = RawDarkTextPrimary,
    surface = RawDarkCardBg,
    onSurface = RawDarkTextPrimary,
    surfaceVariant = RawDarkCardBgElevated,
    onSurfaceVariant = RawDarkTextSecondary,
    outline = RawDarkBorder,
    outlineVariant = Color(0xFF1B2639),
    surfaceContainerLowest = Color(0xFF05080F),
    surfaceContainerLow = Color(0xFF0B111C),
    surfaceContainer = RawDarkCardBg,
    surfaceContainerHigh = RawDarkCardBgElevated,
    surfaceContainerHighest = Color(0xFF1D2940)
)

private fun ColorScheme.withAmoledSurfaces(): ColorScheme = copy(
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF0B0E14),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF121721),
    onSurfaceVariant = Color(0xFFA1A1AA),
    outline = Color(0xFF222A38),
    outlineVariant = Color(0xFF19202C),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF05070A),
    surfaceContainer = Color(0xFF0B0E14),
    surfaceContainerHigh = Color(0xFF121721),
    surfaceContainerHighest = Color(0xFF19202E)
)

private val AmoledDarkColorScheme = DarkColorScheme.withAmoledSurfaces()

private val LightColorScheme = lightColorScheme(
    primary = RawPulseCyanLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0369A1),
    secondary = Color(0xFF0EA5E9),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFBAE6FD),
    onSecondaryContainer = Color(0xFF075985),
    tertiary = RawPulseEmeraldLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF065F46),
    error = RawPulseRoseLight,
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF9F1239),
    background = RawLightBg,
    onBackground = RawLightTextPrimary,
    surface = RawLightCardBg,
    onSurface = RawLightTextPrimary,
    surfaceVariant = RawLightCardBgElevated,
    onSurfaceVariant = RawLightTextSecondary,
    outline = RawLightBorder,
    outlineVariant = Color(0xFFE5ECF4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9FBFD),
    surfaceContainer = RawLightBg,
    surfaceContainerHigh = RawLightCardBgElevated,
    surfaceContainerHighest = Color(0xFFE3EAF3)
)

@Composable
fun LazyAssTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoledDark: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val isAmoled = darkTheme && amoledDark
    val useDynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = when {
        useDynamic -> {
            val context = LocalContext.current
            val dynamicScheme = if (darkTheme) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
            if (isAmoled) dynamicScheme.withAmoledSurfaces() else dynamicScheme
        }

        isAmoled -> AmoledDarkColorScheme
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val baseCustomColors = when {
        isAmoled -> AmoledLazyAssColors
        darkTheme -> DarkLazyAssColors
        else -> LightLazyAssColors
    }
    val customColors = if (useDynamic) {
        if (isAmoled) {
            baseCustomColors.copy(
                cyan = colorScheme.primary,
                onCyan = colorScheme.onPrimary,
                cyanGlow = colorScheme.secondary,
                rose = colorScheme.error
            )
        } else {
            baseCustomColors.copy(
                background = colorScheme.background,
                cardBg = colorScheme.surfaceContainerLow,
                cardBgElevated = colorScheme.surfaceContainerHigh,
                border = colorScheme.outlineVariant,
                surfaceHighlight = if (darkTheme) Color(0x14FFFFFF) else Color(0xE6FFFFFF),
                textPrimary = colorScheme.onSurface,
                textSecondary = colorScheme.onSurfaceVariant,
                textMuted = colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                cyan = colorScheme.primary,
                onCyan = colorScheme.onPrimary,
                cyanGlow = colorScheme.secondary,
                rose = colorScheme.error
            )
        }
    } else {
        baseCustomColors
    }

    CompositionLocalProvider(LocalLazyAssColors provides customColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
