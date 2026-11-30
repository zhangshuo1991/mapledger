package com.mapledger.app.ui.motion

import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/**
 * Global motion policy. [fx] is the master switch every effect checks:
 * user toggle on AND the system is not in "remove animations" (animator duration scale 0).
 * API tiers: [shaders] = AGSL RuntimeShader (33+), [blur] = RenderEffect blur (31+).
 */
@Immutable
data class MotionPolicy(
    val effectsEnabled: Boolean = true,
    val systemReduced: Boolean = false,
    val hapticsEnabled: Boolean = true,
) {
    val fx: Boolean get() = effectsEnabled && !systemReduced
    val shaders: Boolean get() = fx && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val blur: Boolean get() = fx && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
}

val LocalMotion = staticCompositionLocalOf { MotionPolicy() }

/** Animator duration scale == 0 means the user asked the system to remove animations. */
fun systemAnimationsRemoved(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/** Observes the system animator scale so toggling "remove animations" applies live. */
@Composable
fun rememberSystemReducedMotion(): Boolean {
    val ctx = LocalContext.current
    var reduced by remember { mutableStateOf(systemAnimationsRemoved(ctx)) }
    DisposableEffect(ctx) {
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduced = systemAnimationsRemoved(ctx) }
        }
        runCatching { ctx.contentResolver.registerContentObserver(uri, false, obs) }
        onDispose { runCatching { ctx.contentResolver.unregisterContentObserver(obs) } }
    }
    return reduced
}

/**
 * Rhythmic haptics. Uses VibrationEffect compositions (API 30+, when the primitives exist), amplitude waveforms
 * (API 26+ with amplitude control), and falls back to View haptic constants.
 */
class Haptix(private val context: Context, private val view: View?, private val enabled: Boolean) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    @android.annotation.SuppressLint("WrongConstant") // callers only pass Composition.PRIMITIVE_* constants
    private fun primitivesOk(vararg ids: Int): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && vibrator?.areAllPrimitivesSupported(*ids) == true

    /** One tick whose strength grows with [level] in 0..1 (used for escalating sequences). */
    fun tick(level: Float) {
        if (!enabled) return
        val v = vibrator
        val l = level.coerceIn(0f, 1f)
        when {
            primitivesOk(VibrationEffect.Composition.PRIMITIVE_TICK) && v != null ->
                v.vibrate(VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.25f + 0.75f * l).compose())
            v != null && v.hasAmplitudeControl() ->
                v.vibrate(VibrationEffect.createOneShot(8L + (10 * l).toLong(), (40 + 200 * l).toInt().coerceIn(1, 255)))
            else -> view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    /** Soft paper fold "thunk". */
    fun fold() {
        if (!enabled) return
        val v = vibrator
        when {
            primitivesOk(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL) && v != null ->
                v.vibrate(VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.7f).compose())
            v != null && v.hasAmplitudeControl() -> v.vibrate(VibrationEffect.createOneShot(22, 120))
            else -> view?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    /** Heavy landing / impact. */
    fun impact(strength: Float = 1f) {
        if (!enabled) return
        val v = vibrator
        val s = strength.coerceIn(0.1f, 1f)
        when {
            primitivesOk(VibrationEffect.Composition.PRIMITIVE_THUD) && v != null ->
                v.vibrate(VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, s).compose())
            primitivesOk(VibrationEffect.Composition.PRIMITIVE_CLICK) && v != null ->
                v.vibrate(VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, s).compose())
            v != null && v.hasAmplitudeControl() -> v.vibrate(VibrationEffect.createOneShot(30, (90 + 165 * s).toInt().coerceIn(1, 255)))
            else -> view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    /** Escalating rhythm: [count] ticks, accelerating and getting stronger, then an impact. */
    suspend fun escalate(count: Int, startGapMs: Long = 110L, endImpact: Boolean = true) {
        if (!enabled) return
        var gap = startGapMs.toFloat()
        for (i in 0 until count) {
            tick(i / (count - 1f).coerceAtLeast(1f))
            mDelay(gap.toLong())
            gap = (gap * 0.82f).coerceAtLeast(38f)
        }
        if (endImpact) impact(1f)
    }
}

@Composable
fun rememberHaptix(enabled: Boolean): Haptix {
    val ctx = LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    return remember(ctx, view, enabled) { Haptix(ctx, view, enabled) }
}


/**
 * System animator duration scale as seen by Compose (Developer options → 动画时长缩放).
 * Custom frame loops divide their dt by it, so the whole ceremony obeys the system setting
 * exactly like Compose tweens/springs do.
 */
suspend fun motionScale(): Float =
    kotlin.coroutines.coroutineContext[androidx.compose.ui.MotionDurationScale]?.scaleFactor?.takeIf { it > 0f } ?: 1f

/** [delay] that honours the system animation duration scale. */
suspend fun mDelay(ms: Long) = kotlinx.coroutines.delay((ms * motionScale()).toLong())
