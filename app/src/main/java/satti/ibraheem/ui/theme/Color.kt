package satti.ibraheem.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Raw Static Color Definitions for Dark Palette
val RawDarkBg = Color(0xFF0B0F17)
val RawDarkCardBg = Color(0xFF141C2B)
val RawDarkCardBgElevated = Color(0xFF1E293B)
val RawDarkBorder = Color(0xFF2D3C52)
val RawDarkTextPrimary = Color(0xFFF8FAFC)
val RawDarkTextSecondary = Color(0xFF94A3B8)
val RawDarkTextMuted = Color(0xFF64748B)

// Raw Static Color Definitions for Light Palette
val RawLightBg = Color(0xFFF8FAFC)               // Modern clean light background (Slate 50)
val RawLightCardBg = Color(0xFFFFFFFF)           // Pure white cards
val RawLightCardBgElevated = Color(0xFFF1F5F9)   // Slate 100 for chips and elevated panels
val RawLightBorder = Color(0xFFE2E8F0)           // Slate 200 crisp border
val RawLightTextPrimary = Color(0xFF0F172A)      // Slate 900 for high-contrast crisp text
val RawLightTextSecondary = Color(0xFF475569)    // Slate 600
val RawLightTextMuted = Color(0xFF94A3B8)        // Slate 400

val RawPulseCyanDark = Color(0xFF06B6D4)
val RawPulseCyanLight = Color(0xFF0284C7)        // Sky 600 for sharp contrast on light background

val RawPulseAmberDark = Color(0xFFF59E0B)
val RawPulseAmberLight = Color(0xFFD97706)

val RawPulseEmeraldDark = Color(0xFF10B981)
val RawPulseEmeraldLight = Color(0xFF059669)

val RawPulseRoseDark = Color(0xFFF43F5E)
val RawPulseRoseLight = Color(0xFFE11D48)

val RawPulsePurple = Color(0xFF8B5CF6)

// Theme Colors Container
data class LazyAssColors(
    val background: Color,
    val cardBg: Color,
    val cardBgElevated: Color,
    val border: Color,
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
    textPrimary = RawDarkTextPrimary,
    textSecondary = RawDarkTextSecondary,
    textMuted = RawDarkTextMuted,
    cyan = RawPulseCyanDark,
    onCyan = Color.Black,
    cyanGlow = Color(0xFF22D3EE),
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
    cardBg = Color(0xFF080A0F),
    cardBgElevated = Color(0xFF0E1116),
    border = Color(0xFF202632),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFA1A1AA),
    textMuted = Color(0xFF71717A),
    cyan = RawPulseCyanDark,
    onCyan = Color.Black,
    cyanGlow = Color(0xFF22D3EE),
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
