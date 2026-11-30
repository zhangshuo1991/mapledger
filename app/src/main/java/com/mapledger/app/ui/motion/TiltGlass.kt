package com.mapledger.app.ui.motion

import android.content.Context
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.mapledger.app.ui.theme.LocalPalette
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Device tilt, low-pass filtered, in -1..1 on each axis (±25° from a slowly re-centring neutral pose).
 * Values are Compose state but are only read in draw scopes, so a tilt change redraws glass without recomposing.
 */
@Stable
class TiltState {
    var x by mutableFloatStateOf(0f)
        internal set
    var y by mutableFloatStateOf(0f)
        internal set
    /** True once a real sensor delivered data. */
    var live by androidx.compose.runtime.mutableStateOf(false)
        internal set
}

val LocalTilt = staticCompositionLocalOf<TiltState?> { null }

/** Registers the rotation-vector sensor (accelerometer fallback) while resumed and [enabled]. */
@Composable
fun ProvideTilt(enabled: Boolean, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val state = remember { TiltState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled, lifecycle) {
        if (!enabled) {
            state.x = 0f; state.y = 0f
            return@DisposableEffect onDispose { }
        }
        val tracker = TiltTracker(ctx, state)
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> tracker.start()
                Lifecycle.Event.ON_PAUSE -> tracker.stop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) tracker.start()
        onDispose { lifecycle.removeObserver(obs); tracker.stop() }
    }
    CompositionLocalProvider(LocalTilt provides state, content = content)
}

private class TiltTracker(context: Context, private val state: TiltState) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotation = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accel = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val rot = FloatArray(9)
    private val ori = FloatArray(3)
    private var basePitch = Float.NaN
    private var baseRoll = Float.NaN
    private var fx = 0f
    private var fy = 0f

    fun start() {
        val s = rotation ?: accel ?: return
        sm?.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
        // Also listen to the accelerometer when available: emulators drive it from `adb emu sensor set acceleration`.
        if (s === rotation && accel != null) sm?.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() { sm?.unregisterListener(this) }

    private var lastAccelMs = 0L
    private var lastRotMs = 0L

    override fun onSensorChanged(e: SensorEvent) {
        val now = System.currentTimeMillis()
        val pitch: Float
        val roll: Float
        if (e.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            lastRotMs = now
            SensorManager.getRotationMatrixFromVector(rot, e.values)
            SensorManager.getOrientation(rot, ori)
            pitch = ori[1]; roll = ori[2]
        } else {
            lastAccelMs = now
            // Prefer the fused rotation vector when it is actually producing data.
            if (now - lastRotMs < 300) return
            val (ax, ay, az) = Triple(e.values[0], e.values[1], e.values[2])
            pitch = atan2(-ay, sqrt(ax * ax + az * az))
            roll = atan2(ax, az)
        }
        if (basePitch.isNaN()) { basePitch = pitch; baseRoll = roll }
        // Neutral pose drifts slowly toward the current one so holding the phone at any angle settles back to centre.
        basePitch += (pitch - basePitch) * 0.004f
        baseRoll += (roll - baseRoll) * 0.004f
        val range = (25.0 * PI / 180.0).toFloat()
        val tx = ((roll - baseRoll) / range).coerceIn(-1f, 1f)
        val ty = ((pitch - basePitch) / range).coerceIn(-1f, 1f)
        // Low-pass filter.
        fx += (tx - fx) * 0.22f
        fy += (ty - fy) * 0.22f
        if (abs(fx - state.x) > 0.004f || abs(fy - state.y) > 0.004f) {
            state.x = fx; state.y = fy
        }
        if (!state.live) state.live = true
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

private const val LIQUID_GLASS_AGSL = """
uniform float2 size;
uniform float2 tilt;
uniform float radius;
uniform float dark;

float sdRoundRect(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fc) {
    float2 c = size * 0.5;
    float2 p = fc - c;
    float r = min(radius, min(c.x, c.y));
    float d = sdRoundRect(p, c, r);
    if (d > 0.5) return half4(0.0);
    float e = 1.0;
    float2 g = float2(
        sdRoundRect(p + float2(e, 0.0), c, r) - sdRoundRect(p - float2(e, 0.0), c, r),
        sdRoundRect(p + float2(0.0, e), c, r) - sdRoundRect(p - float2(0.0, e), c, r));
    float2 n = normalize(g + float2(1e-5, 1e-5));
    // Light comes from the top-left and swings with the device tilt.
    float2 L = normalize(float2(-0.35 - tilt.x * 0.9, -0.85 - tilt.y * 0.9));
    float edgeBand = smoothstep(-14.0, 0.0, d);
    float facing = dot(n, L);
    float rim = edgeBand * pow(clamp(facing * 0.5 + 0.5, 0.0, 1.0), 4.0);
    float shade = edgeBand * pow(clamp(-facing * 0.5 + 0.5, 0.0, 1.0), 4.0);
    // Broad specular glare that slides across the card as the phone tilts.
    float2 gp = c + float2(tilt.x, tilt.y) * size * 0.42 - size * float2(0.18, 0.32);
    float2 q = (fc - gp) / max(size * float2(0.62, 0.55), float2(1.0, 1.0));
    float glare = exp(-dot(q, q) * 2.4);
    // Thin caustic streak (refraction line) that sweeps diagonally.
    float band = (fc.x + fc.y * 0.55) / max(size.x, 1.0) + tilt.x * 0.9 + tilt.y * 0.6;
    float caustic = pow(max(0.0, 1.0 - abs(fract(band * 0.85) - 0.5) * 2.0), 18.0);
    float k = dark > 0.5 ? 0.65 : 1.0;
    float aw = clamp((rim * 0.62 + glare * 0.20 + caustic * 0.12) * k, 0.0, 0.8);
    float ad = clamp(shade * (dark > 0.5 ? 0.30 : 0.14), 0.0, 0.4);
    float inside = smoothstep(0.5, -0.5, d);
    aw *= inside; ad *= inside;
    // Chromatic fringe: warm on one side, cool on the other (cheap dispersion look).
    float fr = edgeBand * 0.35;
    half3 col = half3(1.0 + fr * n.x, 1.0, 1.0 - fr * n.x);
    return half4(col * half(aw), half(aw + ad));
}
"""

/**
 * Tilt-reactive liquid-glass specular layer drawn over a glass surface.
 * API 33+: AGSL RuntimeShader (rim light, glare, caustic, dispersion). API 31–32: moving gradient highlight.
 * Below 31, or with effects off: nothing (the surface keeps its translucent fallback).
 */
fun Modifier.liquidGlassHighlight(shape: Shape): Modifier = composed {
    val motion = LocalMotion.current
    val tilt = LocalTilt.current
    val dark = LocalPalette.current.dark
    if (!motion.blur || tilt == null) return@composed this
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && motion.shaders) {
        agslHighlight(shape, tilt, dark)
    } else {
        gradientHighlight(tilt, dark)
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun Modifier.agslHighlight(shape: Shape, tilt: TiltState, dark: Boolean): Modifier = drawWithCache {
    val shader = RuntimeShader(LIQUID_GLASS_AGSL)
    val outline = shape.createOutline(size, layoutDirection, this)
    val radius = when (outline) {
        is Outline.Rounded -> outline.roundRect.topLeftCornerRadius.x
        is Outline.Rectangle -> 0f
        is Outline.Generic -> minOf(size.width, size.height) / 2f
    }
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("radius", radius)
    shader.setFloatUniform("dark", if (dark) 1f else 0f)
    val brush = ShaderBrush(shader)
    onDrawWithContent {
        drawContent()
        shader.setFloatUniform("tilt", tilt.x, tilt.y)
        drawRect(brush)
    }
}

private fun Modifier.gradientHighlight(tilt: TiltState, dark: Boolean): Modifier = drawWithCache {
    val a = if (dark) 0.12f else 0.22f
    onDrawWithContent {
        drawContent()
        val cx = size.width * (0.3f + tilt.x * 0.35f)
        val cy = size.height * (0.15f + tilt.y * 0.35f)
        drawRect(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = a), Color.Transparent),
                center = Offset(cx, cy),
                radius = maxOf(size.width, size.height) * 0.7f,
            ),
            blendMode = BlendMode.SrcOver,
        )
    }
}
