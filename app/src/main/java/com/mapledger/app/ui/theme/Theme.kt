package com.mapledger.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.mapledger.app.data.AccentPreset
import com.mapledger.app.data.ThemeMode

/** Design tokens for Material 3 Expressive Glassmorphism. */
@Immutable
data class Palette(
    val accent: Color,
    val onAccent: Color,
    val warning: Color,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val hairline: Color,
    val scrim: Color,
    val danger: Color,
    val dark: Boolean,
    val glassBg: Color,
    val glassBgStrong: Color,
    val glassBorderStart: Color,
    val glassBorderEnd: Color,
    val ambient1: Color,
    val ambient2: Color,
    val ambient3: Color,
)

fun paletteFor(dark: Boolean, accentPreset: AccentPreset = AccentPreset.TERRACOTTA): Palette {
    val accent = Color(if (dark) accentPreset.darkColor else accentPreset.lightColor)
    return if (dark) {
        val darkOnAccent = when (accentPreset) {
            AccentPreset.TERRACOTTA,
            AccentPreset.MINT,
            AccentPreset.AMBER,
            AccentPreset.ROSE -> Color(0xFF1F1612)
            AccentPreset.BLUE -> Color.White
        }
        Palette(
            accent = accent,
            onAccent = darkOnAccent,
            warning = Color(0xFFE5A445),
            bg = Color(0xFF141311),
            surface = Color(0xFF1F1D1A),
            surface2 = Color(0xFF2B2824),
            text = Color(0xFFF4EFE6),
            text2 = Color(0xFFB3ABA0),
            text3 = Color(0xFF91897D),
            hairline = Color(0x20F4EFE6),
            scrim = Color(0x8C000000),
            danger = Color(0xFFE56B67),
            dark = true,
            glassBg = Color(0xC41C1A17),
            glassBgStrong = Color(0xE21A1815),
            glassBorderStart = Color(0x3DF4EFE6),
            glassBorderEnd = Color(0x14F4EFE6),
            ambient1 = accent.copy(alpha = 0.20f),
            ambient2 = Color(0xFF9C7B5C).copy(alpha = 0.14f),
            ambient3 = Color(0xFF5C8272).copy(alpha = 0.12f),
        )
    } else {
        Palette(
            accent = accent,
            onAccent = Color.White,
            warning = Color(0xFFD97706),
            bg = Color(0xFFF8F6F1),
            surface = Color(0xFFFFFDF9),
            surface2 = Color(0xFFEFECE4),
            text = Color(0xFF1E1C18),
            text2 = Color(0xFF686359),
            text3 = Color(0xFF7D776C),
            hairline = Color(0x162A241B),
            scrim = Color(0x52000000),
            danger = Color(0xFFC84B47),
            dark = false,
            glassBg = Color(0xD6FDFBF6),
            glassBgStrong = Color(0xEEFFFDF9),
            glassBorderStart = Color(0xE6FFFFFF),
            glassBorderEnd = Color(0x45D6CEBE),
            ambient1 = accent.copy(alpha = 0.15f),
            ambient2 = Color(0xFFD6A87C).copy(alpha = 0.14f),
            ambient3 = Color(0xFF7EA695).copy(alpha = 0.12f),
        )
    }
}

val LightPalette = paletteFor(dark = false)
val DarkPalette = paletteFor(dark = true)

val LocalPalette = staticCompositionLocalOf { LightPalette }
val LocalBlurEnabled = staticCompositionLocalOf { true }
val LocalHapticsEnabled = staticCompositionLocalOf { true }

object Type {
    val hero = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp)
    val title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
    val editorialTitle = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Serif, letterSpacing = (-0.2).sp)
    val editorialQuote = TextStyle(fontSize = 13.sp, fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)
    val headline = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal)
    val bodyStrong = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Normal)
    val key = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Normal)
}

@Composable
fun MapLedgerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: AccentPreset = AccentPreset.TERRACOTTA,
    blurEnabled: Boolean = true,
    hapticsEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val p = paletteFor(dark, accent)
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val scheme = if (dark) darkColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        background = p.bg,
        surface = p.surface,
        surfaceContainerHigh = p.surface2,
        onSurface = p.text,
        onSurfaceVariant = p.text2,
    ) else lightColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        background = p.bg,
        surface = p.surface,
        surfaceContainerHigh = p.surface2,
        onSurface = p.text,
        onSurfaceVariant = p.text2,
    )
    CompositionLocalProvider(
        LocalPalette provides p,
        LocalBlurEnabled provides blurEnabled,
        LocalHapticsEnabled provides hapticsEnabled,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

