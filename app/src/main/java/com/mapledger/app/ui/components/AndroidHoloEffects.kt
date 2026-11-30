package com.mapledger.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.mapledger.app.data.FootprintReport
import com.mapledger.app.data.WalkerAvatar
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.sin

private const val AGSL_HOLO_FOIL = """
uniform float2 uSize;
uniform float2 uTilt;
uniform float uTime;
layout(color) uniform half4 uBase;
layout(color) uniform half4 uPrimary;
layout(color) uniform half4 uSecondary;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uSize, float2(1.0, 1.0));
    float angleShift = uv.x * 1.45 + uv.y * 0.95 + uTilt.x * 1.85 + uTilt.y * 1.35 + uTime * 0.14;
    half3 spectrum;
    spectrum.r = half(0.5 + 0.5 * cos(6.28318 * (angleShift + 0.00)));
    spectrum.g = half(0.5 + 0.5 * cos(6.28318 * (angleShift + 0.33)));
    spectrum.b = half(0.5 + 0.5 * cos(6.28318 * (angleShift + 0.67)));

    half personaMix = half(clamp(uv.x * 0.7 + uv.y * 0.3 + uTilt.x * 0.25, 0.0, 1.0));
    half3 personaWash = mix(uPrimary.rgb, uSecondary.rgb, personaMix);
    half3 blended = mix(spectrum, personaWash, 0.44);

    float2 glareCenter = float2(0.5 + uTilt.x * 0.38, 0.5 + uTilt.y * 0.38);
    float d = length((uv - glareCenter) * float2(1.0, 0.72));
    float spec = smoothstep(0.52, 0.0, d);

    float edgeX = min(uv.x, 1.0 - uv.x);
    float edgeY = min(uv.y, 1.0 - uv.y);
    float rim = smoothstep(0.14, 0.0, min(edgeX, edgeY));

    half strength = half(0.10 + spec * 0.14 + rim * 0.16);
    half3 lit = mix(uBase.rgb, uBase.rgb * 0.78 + blended * 0.42, strength);
    lit += half3(spec * 0.14);
    return half4(clamp(lit, 0.0, 1.0), uBase.a);
}
"""

@Composable
fun rememberGyroTilt(): State<Pair<Float, Float>> {
    val ctx = LocalContext.current
    val state = remember { mutableStateOf(0f to 0f) }

    DisposableEffect(ctx) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : SensorEventListener {
            private var sx = 0f
            private var sy = 0f
            override fun onSensorChanged(event: SensorEvent) {
                if (event.values.size < 2) return
                val tx = (event.values[0] / 4.5f).coerceIn(-1f, 1f)
                val ty = ((event.values[1] - 4.0f) / 4.5f).coerceIn(-1f, 1f)
                sx += (tx - sx) * 0.22f
                sy += (ty - sy) * 0.22f
                state.value = sx to sy
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        runCatching { sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI) }
        onDispose { runCatching { sm.unregisterListener(listener) } }
    }
    return state
}

@Composable
fun HoloCardBackground(
    baseColor: Color,
    primaryColor: Color,
    secondaryColor: Color,
    tiltX: Float,
    tiltY: Float,
    modifier: Modifier = Modifier,
) {
    val inf = rememberInfiniteTransition(label = "holo")
    val timeSec by inf.animateFloat(
        initialValue = 0f,
        targetValue = 44f,
        animationSpec = infiniteRepeatable(tween(44_000, easing = LinearEasing)),
        label = "holo_t",
    )

    val shader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember { runCatching { RuntimeShader(AGSL_HOLO_FOIL) }.getOrNull() }
    } else null

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && shader != null) {
        Canvas(modifier) {
            val drawn = runCatching {
                shader.setFloatUniform("uSize", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
                shader.setFloatUniform("uTilt", tiltX, tiltY)
                shader.setFloatUniform("uTime", timeSec)
                shader.setColorUniform("uBase", android.graphics.Color.argb(baseColor.alpha, baseColor.red, baseColor.green, baseColor.blue))
                shader.setColorUniform("uPrimary", android.graphics.Color.argb(primaryColor.alpha, primaryColor.red, primaryColor.green, primaryColor.blue))
                shader.setColorUniform("uSecondary", android.graphics.Color.argb(secondaryColor.alpha, secondaryColor.red, secondaryColor.green, secondaryColor.blue))
                drawRect(brush = ShaderBrush(shader))
            }.isSuccess
            if (!drawn) {
                drawRect(color = baseColor)
            }
        }
    } else {
        Canvas(modifier) {
            drawRect(color = baseColor)
            val cx = (0.5f + tiltX * 0.35f + 0.1f * cos(timeSec.toDouble()).toFloat()) * size.width
            val cy = (0.5f + tiltY * 0.35f + 0.1f * sin(timeSec.toDouble()).toFloat()) * size.height
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.16f),
                        secondaryColor.copy(alpha = 0.22f),
                    ),
                    start = Offset(cx - size.width * 0.6f, cy - size.height * 0.6f),
                    end = Offset(cx + size.width * 0.6f, cy + size.height * 0.6f),
                ),
            )
        }
    }
}

fun renderPersonaPosterPng(context: Context, report: FootprintReport, walkerAvatar: WalkerAvatar): Uri? {
    val width = 1080
    val height = 1480
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val primary = report.persona.palette.primaryArgb.toInt()
    val secondary = report.persona.palette.secondaryArgb.toInt()

    // Warm editorial walnut/espresso backdrop
    p.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), 0xFF181411.toInt(), 0xFF241E19.toInt(), Shader.TileMode.CLAMP)
    c.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 64f, 64f, p)
    p.shader = null

    // Dual glow orbs
    p.color = (0x55 shl 24) or (primary and 0x00FFFFFF)
    c.drawCircle(180f, 220f, 440f, p)
    p.color = (0x44 shl 24) or (secondary and 0x00FFFFFF)
    c.drawCircle(920f, 1220f, 420f, p)

    // Glass inner card
    val cardRect = RectF(56f, 56f, width - 56f, height - 56f)
    p.color = 0x18F5EFE6
    c.drawRoundRect(cardRect, 52f, 52f, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = 3f
    p.shader = LinearGradient(cardRect.left, cardRect.top, cardRect.right, cardRect.bottom, primary, secondary, Shader.TileMode.CLAMP)
    c.drawRoundRect(cardRect, 52f, 52f, p)
    p.shader = null
    p.style = Paint.Style.FILL

    // Header row
    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    tp.color = 0xFFFFFFFF.toInt()
    tp.textSize = 32f
    tp.typeface = Typeface.DEFAULT_BOLD
    c.drawText("MapLedger · 足迹剧场", 112f, 148f, tp)

    // Rarity pill
    val rarityRect = RectF(112f, 182f, 228f, 232f)
    p.shader = LinearGradient(rarityRect.left, rarityRect.top, rarityRect.right, rarityRect.bottom, primary, secondary, Shader.TileMode.CLAMP)
    c.drawRoundRect(rarityRect, 25f, 25f, p)
    p.shader = null
    tp.textSize = 28f
    tp.textAlign = Paint.Align.CENTER
    c.drawText(report.persona.rarity.code, rarityRect.centerX(), rarityRect.centerY() + 10f, tp)
    tp.textAlign = Paint.Align.LEFT

    tp.color = 0xB8FFFFFF.toInt()
    tp.textSize = 26f
    tp.typeface = Typeface.DEFAULT
    c.drawText(report.periodText, 248f, 217f, tp)

    // Persona badge + tagline
    tp.color = 0xFFFFFFFF.toInt()
    tp.textSize = 72f
    tp.typeface = Typeface.DEFAULT_BOLD
    c.drawText(report.persona.badge, 112f, 345f, tp)

    tp.color = 0xCCFFFFFF.toInt()
    tp.textSize = 34f
    tp.typeface = Typeface.DEFAULT
    val tagLayout = StaticLayout.Builder.obtain(report.persona.tagline, 0, report.persona.tagline.length, tp, width - 224).build()
    c.save()
    c.translate(112f, 376f)
    tagLayout.draw(c)
    c.restore()

    // Narrative
    tp.color = 0xEEFFFFFF.toInt()
    tp.textSize = 36f
    val narLayout = StaticLayout.Builder.obtain(report.persona.narrative, 0, report.persona.narrative.length, tp, width - 224).build()
    c.save()
    c.translate(112f, 470f)
    narLayout.draw(c)
    c.restore()

    // 3 Metric boxes
    val boxTop = 640f
    val boxW = (width - 224f - 36f) / 3f
    report.metrics.take(3).forEachIndexed { idx, m ->
        val left = 112f + idx * (boxW + 18f)
        val rect = RectF(left, boxTop, left + boxW, boxTop + 132f)
        p.color = 0x1AFFFFFF
        c.drawRoundRect(rect, 28f, 28f, p)
        tp.color = 0xAAFFFFFF.toInt()
        tp.textSize = 26f
        tp.typeface = Typeface.DEFAULT
        c.drawText(m.label, left + 24f, boxTop + 48f, tp)
        tp.color = 0xFFFFFFFF.toInt()
        tp.textSize = 36f
        tp.typeface = Typeface.DEFAULT_BOLD
        c.drawText(m.value, left + 24f, boxTop + 100f, tp)
    }

    // Category bar
    val barTop = 824f
    var curX = 112f
    val totalBarW = width - 224f
    val totalPct = report.categories.sumOf { it.percent }.coerceAtLeast(1)
    report.categories.forEach { cat ->
        val segW = (totalBarW * cat.percent / totalPct).coerceAtLeast(14f)
        p.color = cat.category.color.toArgb()
        c.drawRoundRect(RectF(curX, barTop, curX + segW - 4f, barTop + 22f), 11f, 11f, p)
        curX += segW
    }

    // Top 3 highlights
    tp.color = 0xAAFFFFFF.toInt()
    tp.textSize = 26f
    tp.typeface = Typeface.DEFAULT_BOLD
    c.drawText("足迹高光", 112f, 920f, tp)
    report.timeline.takeLast(3).reversed().forEachIndexed { idx, item ->
        val rowTop = 948f + idx * 102f
        val rect = RectF(112f, rowTop, width - 112f, rowTop + 86f)
        p.color = 0x14FFFFFF
        c.drawRoundRect(rect, 24f, 24f, p)
        tp.color = 0xFFFFFFFF.toInt()
        tp.textSize = 30f
        tp.typeface = Typeface.DEFAULT_BOLD
        c.drawText(item.placeName.take(18), 144f, rowTop + 53f, tp)
        tp.color = 0xBBFFFFFF.toInt()
        tp.textSize = 24f
        tp.typeface = Typeface.DEFAULT
        tp.textAlign = Paint.Align.RIGHT
        c.drawText(item.subtitle, width - 144f, rowTop + 52f, tp)
        tp.textAlign = Paint.Align.LEFT
    }

    // Footer
    tp.color = 0xCCFFFFFF.toInt()
    tp.textSize = 26f
    c.drawText("${walkerAvatar.emoji} 漫游伙伴：${walkerAvatar.label}", 112f, height - 106f, tp)
    tp.textAlign = Paint.Align.RIGHT
    tp.color = 0x99FFFFFF.toInt()
    c.drawText("100% 本地离线生成 · MapLedger", width - 112f, height - 106f, tp)

    return runCatching {
        val dir = File(context.cacheDir, "posters").apply { mkdirs() }
        // Keep the share cache small: drop posters older than an hour.
        val cutoff = System.currentTimeMillis() - 3_600_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val file = File(dir, "mapledger_persona_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 95, it) }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull().also { bmp.recycle() }
}
