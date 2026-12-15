package com.yonsound.app.ui.theme

import com.yonsound.app.R
import com.yonsound.app.ui.player.areSystemAnimatorsEnabled
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal enum class ThemeMode(val label: String) {
    AUTO("Otomatis (Sistem)"),
    LIGHT("Terang"),
    DARK("Gelap")
}

internal enum class FontPreference(val label: String) {
    YONSOUND("YonSound Sans"),
    SYSTEM("Default Sistem")
}

internal object YonsoundBrandColors {
    // Official YonSound Blue Mist palette — refined for Solid Pastel Matte + Mist Texture
    val SlateDark = Color(0xFF47687C)
    val SlateDeep = Color(0xFF2E4959)
    val SteelMid = Color(0xFF6F8FA3)
    val MistLight = Color(0xFF9CB5C5)
    val IceTint = Color(0xFFC8DAE6)

    // Light Mode: Calm Porcelain & Powder Blue Mist Pastel
    val LightBgCenter = Color(0xFFF2F7FB)
    val LightBgEdge = Color(0xFFE5EFF7)
    val LightSurface = Color(0xFFFAFDFE)
    val LightSurfaceVariant = Color(0xFFE7F1F8)
    val LightOutline = Color(0xFFCBDBE7)
    val LightOnBg = Color(0xFF162633)
    val LightOnSurfaceMuted = Color(0xFF526B7C)

    // Dark Mode: Velvet Slate & Ice Mist Pastel
    val DarkBg = Color(0xFF0E1722)
    val DarkBgCenter = Color(0xFF142130)
    val DarkSurface = Color(0xFF162434)
    val DarkSurfaceVariant = Color(0xFF1D2F43)
    val DarkOutline = Color(0xFF2B4158)
    val DarkWordmark = Color(0xFFEEF5FA)
    val DarkWaveFront = Color(0xFF93BCD6)
    val DarkWaveMid = Color(0xFF587F9B)
    val DarkWaveBack = Color(0xFF2C485E)
    val DarkOnSurfaceMuted = Color(0xFF92ACBF)

    // Solid Pastel Matte Surface stops (replaces glossy translucent glassmorphism)
    val PastelLightCard = Color(0xFFFAFDFE)
    val PastelLightElevated = Color(0xFFFFFFFF)
    val PastelLightSubtle = Color(0xFFECF4FA)
    val PastelLightBorder = Color(0xFFD2E1EC)

    val PastelDarkCard = Color(0xFF162434)
    val PastelDarkElevated = Color(0xFF1C2D40)
    val PastelDarkSubtle = Color(0xFF1F3246)
    val PastelDarkBorder = Color(0xFF2A4056)

    // Legacy aliases preserved for compatibility with RewindScreen & splash constants
    val GlassLightTop = PastelLightElevated
    val GlassLightMid = PastelLightCard
    val GlassLightBottom = PastelLightSubtle
    val GlassDarkTop = PastelDarkElevated
    val GlassDarkBottom = PastelDarkCard
}

private val YonsoundLightColorScheme = lightColorScheme(
    primary = YonsoundBrandColors.SlateDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5E5F1),
    onPrimaryContainer = Color(0xFF1D3546),
    secondary = YonsoundBrandColors.SteelMid,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2EEF7),
    onSecondaryContainer = Color(0xFF233C4D),
    tertiary = YonsoundBrandColors.MistLight,
    onTertiary = YonsoundBrandColors.LightOnBg,
    background = YonsoundBrandColors.LightBgCenter,
    onBackground = YonsoundBrandColors.LightOnBg,
    surface = YonsoundBrandColors.LightSurface,
    onSurface = YonsoundBrandColors.LightOnBg,
    surfaceVariant = YonsoundBrandColors.LightSurfaceVariant,
    onSurfaceVariant = YonsoundBrandColors.LightOnSurfaceMuted,
    surfaceBright = Color(0xFFFCFDFE),
    surfaceDim = Color(0xFFE0ECF5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5FAFD),
    surfaceContainer = Color(0xFFECF4FA),
    surfaceContainerHigh = Color(0xFFE2EDF6),
    surfaceContainerHighest = Color(0xFFD8E6F1),
    surfaceTint = YonsoundBrandColors.SlateDark,
    outline = YonsoundBrandColors.LightOutline,
    outlineVariant = Color(0xFFD5E3EE),
    error = Color(0xFFB33939),
    onError = Color.White,
    errorContainer = Color(0xFFFCE8E8),
    onErrorContainer = Color(0xFF6E1E1E)
)

private val YonsoundDarkColorScheme = darkColorScheme(
    primary = YonsoundBrandColors.DarkWaveFront,
    onPrimary = Color(0xFF0C1824),
    primaryContainer = Color(0xFF233B52),
    onPrimaryContainer = YonsoundBrandColors.DarkWordmark,
    secondary = YonsoundBrandColors.DarkWaveMid,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF1B2E42),
    onSecondaryContainer = YonsoundBrandColors.DarkWordmark,
    tertiary = YonsoundBrandColors.DarkWaveBack,
    onTertiary = YonsoundBrandColors.DarkWordmark,
    background = YonsoundBrandColors.DarkBg,
    onBackground = YonsoundBrandColors.DarkWordmark,
    surface = YonsoundBrandColors.DarkSurface,
    onSurface = YonsoundBrandColors.DarkWordmark,
    surfaceVariant = YonsoundBrandColors.DarkSurfaceVariant,
    onSurfaceVariant = YonsoundBrandColors.DarkOnSurfaceMuted,
    surfaceBright = Color(0xFF213449),
    surfaceDim = Color(0xFF0A111A),
    surfaceContainerLowest = Color(0xFF0C141E),
    surfaceContainerLow = Color(0xFF142130),
    surfaceContainer = Color(0xFF19283A),
    surfaceContainerHigh = Color(0xFF203247),
    surfaceContainerHighest = Color(0xFF273C54),
    surfaceTint = YonsoundBrandColors.DarkWaveFront,
    outline = YonsoundBrandColors.DarkOutline,
    outlineVariant = Color(0xFF213448),
    error = Color(0xFFF28B82),
    onError = Color(0xFF421010),
    errorContainer = Color(0xFF5C1E22),
    onErrorContainer = Color(0xFFFFDAD6)
)

@Composable
internal fun isYonsoundDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.AUTO -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
private fun animateThemeColor(target: Color, animEnabled: Boolean): Color {
    if (!animEnabled) return target
    val color by animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 280, easing = YonsoundMotion.EmphasizedDecelerate),
        label = "theme_col"
    )
    return color
}

@Composable
private fun rememberAnimatedColorScheme(target: ColorScheme): ColorScheme {
    val animEnabled = remember { areSystemAnimatorsEnabled() }
    if (!animEnabled) return target
    return target.copy(
        primary = animateThemeColor(target.primary, true),
        onPrimary = animateThemeColor(target.onPrimary, true),
        primaryContainer = animateThemeColor(target.primaryContainer, true),
        onPrimaryContainer = animateThemeColor(target.onPrimaryContainer, true),
        secondary = animateThemeColor(target.secondary, true),
        secondaryContainer = animateThemeColor(target.secondaryContainer, true),
        background = animateThemeColor(target.background, true),
        onBackground = animateThemeColor(target.onBackground, true),
        surface = animateThemeColor(target.surface, true),
        onSurface = animateThemeColor(target.onSurface, true),
        surfaceVariant = animateThemeColor(target.surfaceVariant, true),
        onSurfaceVariant = animateThemeColor(target.onSurfaceVariant, true),
        surfaceContainerLow = animateThemeColor(target.surfaceContainerLow, true),
        surfaceContainer = animateThemeColor(target.surfaceContainer, true),
        surfaceContainerHigh = animateThemeColor(target.surfaceContainerHigh, true),
        outline = animateThemeColor(target.outline, true),
        outlineVariant = animateThemeColor(target.outlineVariant, true)
    )
}

internal val YonsoundSansFontFamily = FontFamily(
    Font(resId = R.font.yonsound_sans_regular, weight = FontWeight.Normal),
    Font(resId = R.font.yonsound_sans_medium, weight = FontWeight.Medium),
    Font(resId = R.font.yonsound_sans_semibold, weight = FontWeight.SemiBold),
    Font(resId = R.font.yonsound_sans_bold, weight = FontWeight.Bold),
)

internal val YonsoundTypography = buildYonsoundTypography(YonsoundSansFontFamily)

internal val SystemDefaultTypography = buildYonsoundTypography(FontFamily.Default)

internal fun yonsoundTypographyFor(fontPreference: FontPreference): Typography = when (fontPreference) {
    FontPreference.YONSOUND -> YonsoundTypography
    FontPreference.SYSTEM -> SystemDefaultTypography
}

private fun buildYonsoundTypography(family: FontFamily): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        fontSize = 48.sp,
        lineHeight = 54.sp,
        letterSpacing = (-0.6).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.5).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.05.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.15.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.2.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.25.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = family,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.3.sp,
    ),
)

@Composable
internal fun YonsoundTheme(
    themeMode: ThemeMode = ThemeMode.AUTO,
    fontPreference: FontPreference = FontPreference.YONSOUND,
    content: @Composable () -> Unit
) {
    val dark = isYonsoundDarkTheme(themeMode)
    val scheme = rememberAnimatedColorScheme(
        if (dark) YonsoundDarkColorScheme else YonsoundLightColorScheme
    )
    val typography = remember(fontPreference) { yonsoundTypographyFor(fontPreference) }
    MaterialTheme(
        colorScheme = scheme,
        typography = typography
    ) {
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground) {
            content()
        }
    }
}
