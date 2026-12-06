package satti.ibraheem.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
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
    onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF083344),
    onPrimaryContainer = Color(0xFFCFFAFE),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF003548),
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
    outline = RawDarkBorder
)

private val AmoledDarkColorScheme = darkColorScheme(
    primary = RawPulseCyanDark,
    onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF083344),
    onPrimaryContainer = Color(0xFFCFFAFE),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF003548),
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
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFF0E1116),
    onSurfaceVariant = Color(0xFFA1A1AA),
    outline = Color(0xFF202632)
)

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
    outline = RawLightBorder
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
//    val colorScheme = when {
//        useDynamic -> {
//            val context = LocalContext.current
//            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
//        }
//
//        isAmoled -> AmoledDarkColorScheme
//        darkTheme -> DarkColorScheme
//        else -> LightColorScheme
//    }
    val colorScheme = when {
        useDynamic -> {
            val context = LocalContext.current
            val dynamicScheme = if (darkTheme) {
                dynamicDarkColorScheme(context)
            } else {
                dynamicLightColorScheme(context)
            }
            if (isAmoled) {
                dynamicScheme.copy(
                    background = Color(0xFF000000),
                    onBackground = Color(0xFFFFFFFF),
                    surface = Color(0xFF000000),
                    onSurface = Color(0xFFFFFFFF),
                    surfaceVariant = Color(0xFF0E1116),
                    onSurfaceVariant = Color(0xFFA1A1AA),
                    outline = Color(0xFF202632),
                    surfaceContainerLowest = Color(0xFF000000),
                    surfaceContainerLow = Color(0xFF000000),
                    surfaceContainer = Color(0xFF0A0C10),
                    surfaceContainerHigh = Color(0xFF0E1116),
                    surfaceContainerHighest = Color(0xFF141820)
                )
            } else {
                dynamicScheme
            }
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
        baseCustomColors.copy(
            cyan = colorScheme.primary,
            cyanGlow = colorScheme.secondary
        )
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

// Backwards-compatible alias if needed
@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoledDark: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    LazyAssTheme(
        darkTheme = darkTheme,
        amoledDark = amoledDark,
        dynamicColor = dynamicColor,
        content = content
    )
}
