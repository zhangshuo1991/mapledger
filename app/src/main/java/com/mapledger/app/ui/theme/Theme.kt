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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.mapledger.app.data.AccentPreset
import com.mapledger.app.data.ThemeMode

/** Design tokens for Material 3 Expressive Glassmorphism. */
@Immutable
data class Palette(
    val accent: Color,
    val onAccent: Color,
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

fun paletteFor(dark: Boolean, accentPreset: AccentPreset = AccentPreset.BLUE): Palette {
    val accent = Color(if (dark) accentPreset.darkColor else accentPreset.lightColor)
    return if (dark) {
        Palette(
            accent = accent,
            onAccent = Color.White,
            bg = Color(0xFF0A0B0F),
            surface = Color(0xFF17181E),
            surface2 = Color(0xFF24262F),
            text = Color(0xFFF5F6FA),
            text2 = Color(0xFFA0A3B1),
            text3 = Color(0xFF6B6E7D),
            hairline = Color(0x22FFFFFF),
            scrim = Color(0x8C000000),
            danger = Color(0xFFFF6369),
            dark = true,
            glassBg = Color(0xB8181A22),
            glassBgStrong = Color(0xD6161820),
            glassBorderStart = Color(0x42FFFFFF),
            glassBorderEnd = Color(0x14FFFFFF),
            ambient1 = accent.copy(alpha = 0.24f),
            ambient2 = Color(0xFF7C3AED).copy(alpha = 0.16f),
            ambient3 = Color(0xFF0EA5E9).copy(alpha = 0.14f),
        )
    } else {
        Palette(
            accent = accent,
            onAccent = Color.White,
            bg = Color(0xFFF3F5FA),
            surface = Color(0xFFFFFFFF),
            surface2 = Color(0xFFEEF1F7),
            text = Color(0xFF101218),
            text2 = Color(0xFF5F6575),
            text3 = Color(0xFF989EAE),
            hairline = Color(0x16000000),
            scrim = Color(0x52000000),
            danger = Color(0xFFE5484D),
            dark = false,
            glassBg = Color(0xBDFFFFFF),
            glassBgStrong = Color(0xDCFFFFFF),
            glassBorderStart = Color(0xCCFFFFFF),
            glassBorderEnd = Color(0x3DFFFFFF),
            ambient1 = accent.copy(alpha = 0.18f),
            ambient2 = Color(0xFF8B5CF6).copy(alpha = 0.12f),
            ambient3 = Color(0xFF06B6D4).copy(alpha = 0.12f),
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
    val headline = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal)
    val bodyStrong = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Normal)
    val key = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Normal)
}

@Composable
fun MapLedgerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: AccentPreset = AccentPreset.BLUE,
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
    val scheme = if (dark) darkColorScheme(primary = p.accent, background = p.bg, surface = p.surface)
    else lightColorScheme(primary = p.accent, background = p.bg, surface = p.surface)
    CompositionLocalProvider(
        LocalPalette provides p,
        LocalBlurEnabled provides blurEnabled,
        LocalHapticsEnabled provides hapticsEnabled,
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

