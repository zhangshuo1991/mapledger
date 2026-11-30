package com.mapledger.app.ui.components

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mapledger.app.ui.motion.liquidGlassHighlight
import com.mapledger.app.ui.theme.LocalBlurEnabled
import com.mapledger.app.ui.theme.LocalPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource

val LocalHazeState = staticCompositionLocalOf<HazeState?> { null }

/**
 * Material 3 Expressive glassmorphism surface:
 * - On Android 12+ (API 31+) with blur enabled & a parent [LocalHazeState], renders live RenderEffect backdrop blur.
 * - On API 26–30 or low-power blur-off mode, gracefully falls back to a crisp tonal frosted gradient.
 * - Always draws a 1dp specular bevel border and soft ambient shadow.
 */
fun Modifier.glassSurface(
    shape: Shape,
    strong: Boolean = false,
    tintOverride: Color? = null,
    blurRadius: Dp = 22.dp,
    elevation: Dp = 14.dp,
): Modifier = composed {
    val p = LocalPalette.current
    val hazeState = LocalHazeState.current
    val blurEnabled = LocalBlurEnabled.current
    val useLiveBlur = hazeState != null && blurEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val baseFill = tintOverride ?: if (strong) p.glassBgStrong else p.glassBg
    val shadowed = if (elevation > 0.dp) {
        this.shadow(
            elevation = elevation,
            shape = shape,
            ambientColor = p.accent.copy(alpha = if (p.dark) 0.18f else 0.10f),
            spotColor = Color.Black.copy(alpha = if (p.dark) 0.40f else 0.18f),
        )
    } else this

    val surfaceMod = if (useLiveBlur) {
        val liveTint = tintOverride ?: baseFill.copy(alpha = if (strong) 0.72f else if (p.dark) 0.56f else 0.62f)
        shadowed
            .clip(shape)
            .hazeEffect(
                state = hazeState!!,
                style = HazeStyle(
                    backgroundColor = p.surface,
                    tint = HazeTint(liveTint),
                    blurRadius = blurRadius,
                    noiseFactor = 0.04f,
                ),
            )
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (p.dark) 0.08f else 0.24f),
                        Color.Transparent,
                    )
                )
            )
    } else {
        val topAlpha = (baseFill.alpha + (if (strong) 0.12f else 0.06f)).coerceAtMost(0.95f)
        val botAlpha = baseFill.alpha.coerceAtLeast(0.72f)
        shadowed
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        baseFill.copy(alpha = topAlpha),
                        baseFill.copy(alpha = botAlpha),
                    )
                )
            )
    }

    surfaceMod.border(
        width = 1.dp,
        brush = Brush.linearGradient(
            listOf(
                p.glassBorderStart,
                Color.Transparent,
                p.glassBorderEnd,
            )
        ),
        shape = shape,
    ).liquidGlassHighlight(shape)
}

/**
 * Soft M3 Expressive ambient gradient canvas behind non-map screens (Ledger, PlaceDetail, Settings, Privacy)
 * so foreground glass cards refract subtle atmospheric light.
 */
@Composable
fun AmbientGlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = LocalPalette.current
    val hazeState = remember { HazeState() }
    Box(modifier.fillMaxSize().background(p.bg)) {
        Canvas(Modifier.fillMaxSize().hazeSource(hazeState)) {
            drawRect(p.bg)
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.ambient1, Color.Transparent),
                    center = Offset(w * 0.15f, h * 0.12f),
                    radius = w * 0.85f,
                ),
                center = Offset(w * 0.15f, h * 0.12f),
                radius = w * 0.85f,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.ambient2, Color.Transparent),
                    center = Offset(w * 0.92f, h * 0.38f),
                    radius = w * 0.78f,
                ),
                center = Offset(w * 0.92f, h * 0.38f),
                radius = w * 0.78f,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(p.ambient3, Color.Transparent),
                    center = Offset(w * 0.25f, h * 0.86f),
                    radius = w * 0.82f,
                ),
                center = Offset(w * 0.25f, h * 0.86f),
                radius = w * 0.82f,
            )
        }
        CompositionLocalProvider(LocalHazeState provides hazeState) {
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}
