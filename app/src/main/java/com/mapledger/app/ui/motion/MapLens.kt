package com.mapledger.app.ui.motion

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Real-refraction lens applied to the map layer itself (API 33+ RuntimeShader RenderEffect):
 * a ground ripple wave after a pin drop, and rain drops on the "glass" that refract the map behind them.
 * Only attached while something is active, so the map pays nothing when idle.
 */
@Stable
class MapLensState {
    /** Bumped whenever uniforms change; read in the graphicsLayer block to re-apply the effect. */
    var frame by mutableIntStateOf(0)
        private set

    internal var rippleCenter = Offset.Zero
    internal var rippleStartNs = 0L
    internal var rippleActive = false
    internal var rippleStrength = 1f

    /** x, y, radius, alpha for up to [MAX_DROPS] drops. */
    internal val drops = FloatArray(MAX_DROPS * 4)
    internal var dropCount = 0

    var clockNs by mutableLongStateOf(0L)
        internal set

    fun startRipple(center: Offset, strength: Float, nowNs: Long) {
        rippleCenter = center
        rippleStrength = strength
        rippleStartNs = nowNs
        rippleActive = true
        frame++
    }

    fun tick(nowNs: Long) {
        clockNs = nowNs
        if (rippleActive && (nowNs - rippleStartNs) / 1e9f > RIPPLE_SECONDS) rippleActive = false
        frame++
    }

    fun setDrops(src: FloatArray, count: Int) {
        val n = count.coerceAtMost(MAX_DROPS)
        System.arraycopy(src, 0, drops, 0, n * 4)
        for (i in n * 4 until drops.size) drops[i] = 0f
        dropCount = n
        frame++
    }

    val active: Boolean get() = rippleActive || dropCount > 0

    companion object {
        const val MAX_DROPS = 16
        const val RIPPLE_SECONDS = 2.2f
    }
}

private const val MAP_LENS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float3 ripple;      // x, y, seconds since start (< 0 = off)
uniform float rippleStrength;
uniform float4 drops[16];   // x, y, radius, alpha
uniform float dropCount;

half4 main(float2 fc) {
    float2 uv = fc;
    float light = 0.0;
    float shade = 0.0;
    if (ripple.z >= 0.0) {
        float2 d = fc - ripple.xy;
        d.y *= 1.7;                       // the ripple lies on the (tilted) ground plane
        float dist = length(d);
        float front = ripple.z * 430.0;
        float k = dist - front;
        float env = exp(-k * k / (2.0 * 46.0 * 46.0)) * exp(-ripple.z * 1.5) * rippleStrength;
        float w = sin(k * 0.085) * env;
        uv += (d / max(dist, 1.0)) * w * 14.0;
        light += max(w, 0.0) * 0.22;
        shade += max(-w, 0.0) * 0.10;
    }
    for (int i = 0; i < 16; i++) {
        if (float(i) < dropCount) {
            float4 dr = drops[i];
            float2 v = fc - dr.xy;
            float r = dr.z;
            float dd = length(v);
            if (dd < r && r > 0.5) {
                float h = sqrt(max(0.0, 1.0 - (dd * dd) / (r * r)));
                // A water drop is a tiny fish-eye lens: the map behind it appears flipped and magnified.
                float2 refr = dr.xy - v * (0.35 + 0.35 * h) + float2(0.0, -r * 0.35);
                uv = mix(uv, refr, dr.w);
                float spec = pow(max(0.0, dot(normalize(float2(v.x, v.y) + 0.0001), float2(-0.6, -0.8))), 6.0) * (1.0 - h);
                light += (spec * 0.55 + h * 0.06) * dr.w;
                shade += smoothstep(0.75, 1.0, dd / r) * 0.22 * dr.w;
            }
        }
    }
    half4 c = content.eval(uv);
    c.rgb = c.rgb * half(1.0 - shade) + half3(light);
    return c;
}
"""

/** Attaches the lens RenderEffect to the map layer while [state] is active (API 33+, effects on). */
fun Modifier.mapLens(state: MapLensState, enabled: Boolean): Modifier =
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) this else mapLens33(state)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun Modifier.mapLens33(state: MapLensState): Modifier {
    val shader = RuntimeShader(MAP_LENS_AGSL)
    return this.graphicsLayer {
        @Suppress("UNUSED_VARIABLE") val f = state.frame // subscribe
        if (!state.active || size.width <= 0f) {
            renderEffect = null
            return@graphicsLayer
        }
        shader.setFloatUniform("size", size.width, size.height)
        val t = if (state.rippleActive) (state.clockNs - state.rippleStartNs) / 1e9f else -1f
        shader.setFloatUniform("ripple", state.rippleCenter.x, state.rippleCenter.y, t)
        shader.setFloatUniform("rippleStrength", state.rippleStrength)
        shader.setFloatUniform("drops", state.drops)
        shader.setFloatUniform("dropCount", state.dropCount.toFloat())
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
}
