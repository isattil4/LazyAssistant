package satti.ibraheem.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Raw Static Color Definitions — Refined Dark Studio Palette
val RawDarkBg = Color(0xFF080C14)
val RawDarkCardBg = Color(0xFF0F1623)
val RawDarkCardBgElevated = Color(0xFF162032)
val RawDarkBorder = Color(0xFF223047)
val RawDarkTextPrimary = Color(0xFFF8FAFC)
val RawDarkTextSecondary = Color(0xFF94A3B8)
val RawDarkTextMuted = Color(0xFF6B7A90)
val RawDarkSurfaceHighlight = Color(0x14FFFFFF)

// Raw Static Color Definitions — Light Palette (tightened muted contrast)
val RawLightBg = Color(0xFFF4F7FB)
val RawLightCardBg = Color(0xFFFFFFFF)
val RawLightCardBgElevated = Color(0xFFEDF2F7)
val RawLightBorder = Color(0xFFDCE4EE)
val RawLightTextPrimary = Color(0xFF0F172A)
val RawLightTextSecondary = Color(0xFF475569)
val RawLightTextMuted = Color(0xFF64748B)
val RawLightSurfaceHighlight = Color(0xE6FFFFFF)

// Unified Studio Accent Tokens
val RawPulseCyanDark = Color(0xFF22D3EE)
val RawPulseCyanLight = Color(0xFF0284C7)

val RawPulseAmberDark = Color(0xFFFBBF24)
val RawPulseAmberLight = Color(0xFFB45309)

val RawPulseEmeraldDark = Color(0xFF34D399)
val RawPulseEmeraldLight = Color(0xFF047857)

val RawPulseRoseDark = Color(0xFFFB7185)
val RawPulseRoseLight = Color(0xFFBE123C)

val RawPulsePurple = Color(0xFF8B5CF6)

// Theme Colors Container
data class LazyAssColors(
    val background: Color,
    val cardBg: Color,
    val cardBgElevated: Color,
    val border: Color,
    val surfaceHighlight: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val cyan: Color,
    val onCyan: Color,
    val cyanGlow: Color,
    val amber: Color,
    val onAmber: Color,
    val emerald: Color,
    val rose: Color,
    val indigo: Color,
    val guestPillText: Color,
    val skyAccent: Color,
    val guidePurple: Color,
    val guideBlue: Color,
    val isDark: Boolean
)

val DarkLazyAssColors = LazyAssColors(
    background = RawDarkBg,
    cardBg = RawDarkCardBg,
    cardBgElevated = RawDarkCardBgElevated,
    border = RawDarkBorder,
    surfaceHighlight = RawDarkSurfaceHighlight,
    textPrimary = RawDarkTextPrimary,
    textSecondary = RawDarkTextSecondary,
    textMuted = RawDarkTextMuted,
    cyan = RawPulseCyanDark,
    onCyan = Color(0xFF03171E),
    cyanGlow = Color(0xFF06B6D4),
    amber = RawPulseAmberDark,
    onAmber = Color(0xFF1F1300),
    emerald = RawPulseEmeraldDark,
    rose = RawPulseRoseDark,
    indigo = Color(0xFF818CF8),
    guestPillText = Color(0xFFFDE68A),
    skyAccent = Color(0xFF38BDF8),
    guidePurple = Color(0xFFA855F7),
    guideBlue = Color(0xFF3B82F6),
    isDark = true
)

// AMOLED Pitch Black (#000000) Palette for maximum OLED battery savings
val AmoledLazyAssColors = LazyAssColors(
    background = Color(0xFF000000),
    cardBg = Color(0xFF0B0E14),
    cardBgElevated = Color(0xFF121721),
    border = Color(0xFF222A38),
    surfaceHighlight = Color(0x12FFFFFF),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFA1A1AA),
    textMuted = Color(0xFF71717A),
    cyan = RawPulseCyanDark,
    onCyan = Color(0xFF03171E),
    cyanGlow = Color(0xFF06B6D4),
    amber = RawPulseAmberDark,
    onAmber = Color(0xFF1F1300),
    emerald = RawPulseEmeraldDark,
    rose = RawPulseRoseDark,
    indigo = Color(0xFF818CF8),
    guestPillText = Color(0xFFFDE68A),
    skyAccent = Color(0xFF38BDF8),
    guidePurple = Color(0xFFA855F7),
    guideBlue = Color(0xFF3B82F6),
    isDark = true
)

val LightLazyAssColors = LazyAssColors(
    background = RawLightBg,
    cardBg = RawLightCardBg,
    cardBgElevated = RawLightCardBgElevated,
    border = RawLightBorder,
    surfaceHighlight = RawLightSurfaceHighlight,
    textPrimary = RawLightTextPrimary,
    textSecondary = RawLightTextSecondary,
    textMuted = RawLightTextMuted,
    cyan = RawPulseCyanLight,
    onCyan = Color.White,
    cyanGlow = Color(0xFF0369A1),
    amber = RawPulseAmberLight,
    onAmber = Color.White,
    emerald = RawPulseEmeraldLight,
    rose = RawPulseRoseLight,
    indigo = Color(0xFF4F46E5),
    guestPillText = RawPulseAmberLight,
    skyAccent = Color(0xFF0284C7),
    guidePurple = Color(0xFF9333EA),
    guideBlue = Color(0xFF2563EB),
    isDark = false
)

val LocalLazyAssColors = staticCompositionLocalOf { DarkLazyAssColors }

// Dynamic theme-aware accessors so all existing components seamlessly adopt Light & Dark themes
val PulseDarkBg: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.background

val PulseCardBg: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.cardBg

val PulseCardBgElevated: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.cardBgElevated

val PulseBorder: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.border

val PulseSurfaceHighlight: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.surfaceHighlight

val TextPrimaryDark: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.textPrimary

val TextSecondaryDark: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.textSecondary

val TextMutedDark: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.textMuted

val PulseCyan: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.cyan

val PulseOnCyan: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.onCyan

val PulseCyanGlow: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.cyanGlow

val PulseEmerald: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.emerald

val PulseAmber: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.amber

val PulseOnAmber: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.onAmber

val PulseRose: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.rose

val PulseIndigo: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.indigo

val PulseGuestPillText: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.guestPillText

val PulseSkyAccent: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.skyAccent

val PulseGuidePurple: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.guidePurple

val PulseGuideBlue: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalLazyAssColors.current.guideBlue

val PulsePurple: Color = RawPulsePurple
