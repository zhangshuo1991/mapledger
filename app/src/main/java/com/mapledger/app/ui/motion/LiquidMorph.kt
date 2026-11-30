package com.mapledger.app.ui.motion

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.sin

/** A running pin ⇄ detail-card morph. [opening] false plays it in reverse back into the pin. */
@Immutable
data class LiquidMorphSpec(
    val placeId: String,
    val origin: Offset,
    val color: Color,
    val opening: Boolean,
    val nonce: Long = System.nanoTime(),
)

private const val METABALL_AGSL = """
uniform float2 size;
uniform float2 center;
uniform float2 halfSize;
uniform float corner;
uniform float3 balls[4];
layout(color) uniform half4 liquid;
layout(color) uniform half4 rim;
uniform float time;

float sdRoundRect(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float smin(float a, float b, float k) {
    float h = clamp(0.5 + 0.5 * (b - a) / k, 0.0, 1.0);
    return mix(b, a, h) - k * h * (1.0 - h);
}

half4 main(float2 fc) {
    float2 p = fc - center;
    float r = min(corner, min(halfSize.x, halfSize.y));
    float d = sdRoundRect(p, halfSize, r);
    for (int i = 0; i < 4; i++) {
        float3 b = balls[i];
        if (b.z > 0.5) {
            // wobbling droplets fused with a smooth minimum = metaballs
            float wob = 1.0 + 0.06 * sin(time * 9.0 + float(i) * 1.7);
            d = smin(d, length(fc - b.xy) - b.z * wob, 34.0);
        }
    }
    float aa = 1.2;
    float a = clamp(0.5 - d / aa, 0.0, 1.0);
    if (a <= 0.0) return half4(0.0);
    // liquid shading: bright rim + soft inner gloss
    float edge = smoothstep(-16.0, 0.0, d);
    float2 g = normalize(fc - center + float2(0.001, 0.001));
    float gloss = pow(clamp(dot(g, float2(-0.6, -0.8)) * 0.5 + 0.5, 0.0, 1.0), 6.0) * edge;
    half4 col = liquid;
    col.rgb = mix(col.rgb, rim.rgb, half(edge * 0.35));
    col.rgb = clamp(col.rgb + half3(gloss * 0.35), 0.0, 1.0);
    // layout(color) uniforms arrive unpremultiplied; the shader output must be premultiplied.
    return half4(col.rgb * col.a, col.a) * half(a);
}
"""

/**
 * Pin melts into liquid and morphs into the full-screen place-detail card (and back when closing).
 * API 33+: AGSL metaballs (smooth-min fused rounded-rect + droplets). Below: Canvas shape morph.
 * [onCovered] fires when the liquid fully covers the screen (show the detail), [onDone] at the end.
 */
@Composable
fun LiquidMorphOverlay(
    spec: LiquidMorphSpec?,
    targetColor: Color,
    onCovered: (LiquidMorphSpec) -> Unit,
    onDone: (LiquidMorphSpec) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalMotion.current
    val haptix = rememberHaptix(motion.hapticsEnabled)
    var progress by remember { mutableFloatStateOf(0f) }
    var fade by remember { mutableFloatStateOf(1f) }
    var clock by remember { mutableFloatStateOf(0f) }
    val covered by rememberUpdatedState(onCovered)
    val done by rememberUpdatedState(onDone)

    LaunchedEffect(spec?.nonce) {
        val s = spec ?: return@LaunchedEffect
        fade = 1f
        val a = Animatable(if (s.opening) 0f else 1f)
        progress = a.value
        if (s.opening) {
            haptix.tick(0.4f)
            a.animateTo(1f, tween(640, easing = CubicBezierEasing(0.5f, 0f, 0.2f, 1f))) { progress = value; clock += 0.016f }
            covered(s)
            val f = Animatable(1f)
            f.animateTo(0f, tween(220)) { fade = value }
        } else {
            covered(s)
            a.animateTo(0f, tween(560, easing = CubicBezierEasing(0.55f, 0f, 0.25f, 1f))) { progress = value; clock += 0.016f }
            haptix.tick(0.7f)
        }
        done(s)
    }

    val s = spec ?: return
    val shaderOk = motion.shaders && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val shaderHolder = remember { arrayOfNulls<Any>(1) }
    Canvas(modifier.fillMaxSize()) {
        val geo = morphGeometry(s.origin, progress, size, 15.dp.toPx(), 28.dp.toPx())
        val liquid = lerp(s.color, targetColor, smooth(progress, 0.25f, 0.9f)).copy(alpha = fade)
        val rimC = lerp(Color.White, s.color, 0.4f).copy(alpha = fade)
        // A shader/uniform problem must never take the app down: fall back to the Canvas morph for good.
        val drewShader = shaderOk && !metaballShaderBroken && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            runCatching {
                val sh = (shaderHolder[0] as? RuntimeShader) ?: RuntimeShader(METABALL_AGSL).also { shaderHolder[0] = it }
                drawMetaballs33(sh, geo, liquid, rimC, clock)
            }.onFailure { metaballShaderBroken = true; android.util.Log.w("LiquidMorph", "metaball shader disabled", it) }.isSuccess
        if (!drewShader) {
            drawMorphFallback(geo, liquid)
        }
    }
}

private class MorphGeo(val center: Offset, val half: Size, val corner: Float, val balls: FloatArray)

private fun smooth(t: Float, a: Float, b: Float): Float {
    val x = ((t - a) / (b - a)).coerceIn(0f, 1f)
    return x * x * (3 - 2 * x)
}

/** Shared timeline: 0–0.3 the pin head melts and drips; 0.3–1 the blob swells into the screen-sized card. */
private fun morphGeometry(origin: Offset, p: Float, size: Size, pinR: Float, cardCorner: Float): MorphGeo {
    val head = Offset(origin.x, origin.y - pinR * 2.1f)
    val grow = smooth(p, 0.22f, 1f)
    val target = Offset(size.width / 2f, size.height / 2f)
    val center = Offset(head.x + (target.x - head.x) * grow, head.y + (target.y - head.y) * grow)
    val melt = smooth(p, 0f, 0.3f)
    val baseR = pinR * (1f + 0.25f * melt)
    val hw = baseR + (size.width / 2f + 2f - baseR) * grow
    val hh = baseR * (1f - 0.18f * melt + 0.0f) + (size.height / 2f + 2f - baseR) * grow
    val corner = (baseR + (cardCorner - baseR) * smooth(p, 0.3f, 0.75f)) * (1f - smooth(p, 0.85f, 1f))
    // Droplets: drip down from the head, then get pulled into the swelling card.
    val balls = FloatArray(12)
    for (i in 0 until 4) {
        val k = i + 1f
        val drip = melt * (1f - grow)
        val angle = -1.2f + i * 0.8f
        val dist = pinR * (1.2f + 1.1f * k * drip) + 40f * grow * k
        val bx = center.x + sin(angle) * dist * (0.6f + 0.4f * (1f - grow))
        val by = center.y + pinR * (0.8f + 1.6f * k * drip) * (1f - grow) + dist * 0.2f * grow
        val r = pinR * (0.55f - 0.08f * i) * (if (p < 0.03f) p / 0.03f else 1f) * (1f - smooth(p, 0.7f, 0.95f))
        balls[i * 3] = bx; balls[i * 3 + 1] = by; balls[i * 3 + 2] = max(0f, r)
    }
    return MorphGeo(center, Size(hw, hh), corner, balls)
}

@Volatile private var metaballShaderBroken = false

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun DrawScope.drawMetaballs33(sh: RuntimeShader, g: MorphGeo, liquid: Color, rimC: Color, t: Float) {
    sh.setFloatUniform("size", size.width, size.height)
    sh.setFloatUniform("center", g.center.x, g.center.y)
    sh.setFloatUniform("halfSize", g.half.width, g.half.height)
    sh.setFloatUniform("corner", g.corner)
    sh.setFloatUniform("balls", g.balls)
    sh.setColorUniform("liquid", liquid.toArgb())
    sh.setColorUniform("rim", rimC.toArgb())
    sh.setFloatUniform("time", t)
    drawRect(ShaderBrush(sh))
}

private fun DrawScope.drawMorphFallback(g: MorphGeo, liquid: Color) {
    drawRoundRect(
        Brush.verticalGradient(listOf(lerp(liquid, Color.White, 0.12f), liquid)),
        topLeft = Offset(g.center.x - g.half.width, g.center.y - g.half.height),
        size = Size(g.half.width * 2, g.half.height * 2),
        cornerRadius = CornerRadius(g.corner),
        alpha = liquid.alpha,
    )
    for (i in 0 until 4) {
        val r = g.balls[i * 3 + 2]
        if (r > 0.5f) drawCircle(liquid, r, Offset(g.balls[i * 3], g.balls[i * 3 + 1]))
    }
}
