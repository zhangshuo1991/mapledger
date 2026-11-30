package com.mapledger.app.ui.motion

import android.graphics.Bitmap
import android.graphics.Canvas as ACanvas
import android.graphics.Paint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.data.WeatherKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Weather ambience over the map (easter egg). Pure decoration: it never takes touches unless
 * the user deliberately enters wipe mode with the「擦一擦」button (auto-exits after 4s idle).
 * Simulation pauses while the map camera is moving.
 */
@Composable
fun BoxScope.WeatherAmbience(
    kind: WeatherKind,
    intensity: Float,
    paused: Boolean,
    lens: MapLensState?,
    modifier: Modifier = Modifier,
) {
    if (kind == WeatherKind.CLEAR) {
        DisposableEffect(Unit) { lens?.setDrops(FloatArray(0), 0); onDispose { } }
        return
    }
    val density = LocalDensity.current.density
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var wipe by remember(kind) { mutableStateOf(false) }
    var lastWipe by remember { mutableLongStateOf(0L) }
    val haptix = rememberHaptix(true)
    val fade = remember(kind) { Animatable(0f) }
    LaunchedEffect(kind) { fade.animateTo(1f, tween(1400)) }
    LaunchedEffect(wipe, lastWipe) {
        if (wipe) { delay(4000); if (System.currentTimeMillis() - lastWipe >= 3900) wipe = false }
    }

    val sim = remember(kind, boxSize) {
        val sw = boxSize.width.toFloat(); val sh = boxSize.height.toFloat()
        if (boxSize.width == 0) null else when (kind) {
            WeatherKind.RAIN -> RainSim(sw, sh, density)
            WeatherKind.FOG -> FogSim(sw, sh, density)
            WeatherKind.SNOW -> SnowSim(sw, sh, density)
            WeatherKind.CLEAR -> null
        }
    }
    LaunchedEffect(sim) { sim?.prepare() }
    DisposableEffect(sim, lens) { onDispose { lens?.setDrops(FloatArray(0), 0) } }
    val pausedNow by rememberUpdatedState(paused)
    val intensityNow by rememberUpdatedState(intensity)
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sim) {
        val s = sim ?: return@LaunchedEffect
        var last = 0L
        val ms = motionScale()
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f / ms).coerceIn(0f, 0.05f)
            last = now
            if (!pausedNow) {
                s.step(dt, intensityNow, System.currentTimeMillis())
                if (s is RainSim && lens != null) s.pushLens(lens)
                frame = now
            }
        }
    }
    val pauseDim = remember { Animatable(1f) }
    LaunchedEffect(paused) { pauseDim.animateTo(if (paused) 0.55f else 1f, tween(250)) }

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = it }
            .graphicsLayer { alpha = fade.value * pauseDim.value; compositingStrategy = CompositingStrategy.Offscreen }
            .then(
                if (wipe) Modifier.pointerInput(sim) {
                    var acc = 0f
                    detectDragGestures(
                        onDragStart = { p -> sim?.wipe(p.x, p.y, 0f, 0f); lastWipe = System.currentTimeMillis() },
                    ) { change, drag ->
                        change.consume()
                        sim?.wipe(change.position.x, change.position.y, drag.x, drag.y)
                        lastWipe = System.currentTimeMillis()
                        acc += abs(drag.x) + abs(drag.y)
                        if (acc > 90f * density) { acc = 0f; haptix.tick(0.18f) }
                        frame++
                    }
                } else Modifier
            ),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            frame
            sim?.draw(this)
            if (wipe) {
                drawRect(
                    Brush.radialGradient(listOf(Color.Transparent, Color(0x334FC3F7)), center, size.maxDimension * 0.75f),
                )
            }
        }
    }

    // 「擦一擦」 glass button (never covers the map otherwise)
    if (kind != WeatherKind.CLEAR) {
        val label = when {
            wipe -> when (kind) { WeatherKind.FOG -> "用手指擦掉雾气"; WeatherKind.SNOW -> "擦掉窗上的霜"; else -> "擦掉玻璃上的雨滴" }
            else -> when (kind) { WeatherKind.FOG -> "雾天 · 擦一擦"; WeatherKind.SNOW -> "大雪 · 擦一擦"; else -> "雨天 · 擦一擦" }
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .offset { IntOffset(0, (-70 * density).toInt()) }
                .padding(end = 12.dp)
                .clip(RoundedCornerShape(50))
                .background(if (wipe) Color(0xCC4FC3F7) else Color(0x66FFFFFF))
                .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(50))
                .clickable {
                    wipe = !wipe
                    lastWipe = System.currentTimeMillis()
                    haptix.tick(0.5f)
                }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        ) {
            Text(label, color = if (wipe) Color.White else Color(0xFF263238), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ---------------------------------------------------------------------------------------------

private abstract class WeatherSim(val w: Float, val h: Float, val d: Float) {
    open suspend fun prepare() {}
    abstract fun step(dt: Float, intensity: Float, nowMs: Long)
    abstract fun draw(scope: DrawScope)
    abstract fun wipe(x: Float, y: Float, dx: Float, dy: Float)
}

/** Low-res density mask (fog / frost) that the finger wipes and that slowly refogs. */
private class WipeMask(val cols: Int, val rows: Int, val w: Float, val h: Float, val target: FloatArray) {
    val dens = target.copyOf()
    private val wipedAt = LongArray(cols * rows)
    private val px = IntArray(cols * rows)
    val bitmap: Bitmap = Bitmap.createBitmap(cols, rows, Bitmap.Config.ARGB_8888)
    val image: ImageBitmap = bitmap.asImageBitmap()
    private var dirty = true

    fun wipe(x: Float, y: Float, radius: Float, nowMs: Long) {
        val cw = w / cols; val ch = h / rows
        val rc = (radius / cw).toInt() + 1
        val cx = (x / cw).toInt(); val cy = (y / ch).toInt()
        for (j in cy - rc..cy + rc) for (i in cx - rc..cx + rc) {
            if (i !in 0 until cols || j !in 0 until rows) continue
            val dist = hypot((i + 0.5f) * cw - x, (j + 0.5f) * ch - y)
            if (dist > radius) continue
            val k = 1f - dist / radius
            val idx = j * cols + i
            dens[idx] = max(0f, dens[idx] - k * 0.9f)
            wipedAt[idx] = nowMs
        }
        dirty = true
    }

    fun regrow(dt: Float, rate: Float, nowMs: Long, holdMs: Long) {
        for (i in dens.indices) {
            if (nowMs - wipedAt[i] < holdMs) continue
            val t = target[i]
            if (dens[i] < t) { dens[i] = min(t, dens[i] + rate * dt * (0.4f + t)); dirty = true }
        }
    }

    fun upload(rgb: Int, maxAlpha: Float) {
        if (!dirty) return
        for (i in dens.indices) {
            val a = (dens[i].coerceIn(0f, 1f) * maxAlpha * 255f).toInt()
            px[i] = (a shl 24) or (rgb and 0xFFFFFF)
        }
        bitmap.setPixels(px, 0, cols, 0, 0, cols, rows)
        dirty = false
    }
}

private fun valueNoise(w: Int, h: Int, seed: Int, octaves: Int = 4): FloatArray {
    val r = Random(seed)
    val g = 64
    val grid = FloatArray(g * g) { r.nextFloat() }
    fun at(x: Int, y: Int) = grid[((y % g + g) % g) * g + ((x % g + g) % g)]
    fun smooth(t: Float) = t * t * (3 - 2 * t)
    val out = FloatArray(w * h)
    for (y in 0 until h) for (x in 0 until w) {
        var amp = 1f; var freq = 1f / 32f; var sum = 0f; var norm = 0f
        for (o in 0 until octaves) {
            val fx = x * freq; val fy = y * freq
            val ix = floor(fx).toInt(); val iy = floor(fy).toInt()
            val tx = smooth(fx - ix); val ty = smooth(fy - iy)
            val a = at(ix, iy) + (at(ix + 1, iy) - at(ix, iy)) * tx
            val b = at(ix, iy + 1) + (at(ix + 1, iy + 1) - at(ix, iy + 1)) * tx
            sum += (a + (b - a) * ty) * amp; norm += amp
            amp *= 0.5f; freq *= 2f
        }
        out[y * w + x] = sum / norm
    }
    return out
}

// ---------------------------------------------------------------- FOG

private class FogSim(w: Float, h: Float, d: Float) : WeatherSim(w, h, d) {
    private val cols = 48
    private val rows = max(24, (48 * h / w).toInt())
    private val mask = WipeMask(cols, rows, w, h, FloatArray(cols * rows) { 1f })
    private var noise: ImageBitmap? = null
    private var t = 0f
    private var nowMs = 0L

    override suspend fun prepare() {
        noise = withContext(Dispatchers.Default) {
            val nw = 160; val nh = 320
            val n = valueNoise(nw, nh, 7)
            val px = IntArray(nw * nh) { i ->
                val v = n[i]
                val a = ((0.45f + 0.75f * v).coerceIn(0f, 1f) * 255).toInt()
                (a shl 24) or 0xEEF1F4
            }
            Bitmap.createBitmap(px, nw, nh, Bitmap.Config.ARGB_8888).asImageBitmap()
        }
    }

    override fun step(dt: Float, intensity: Float, nowMs: Long) {
        t += dt
        this.nowMs = nowMs
        mask.regrow(dt, 0.10f, nowMs, 1600)
    }

    override fun wipe(x: Float, y: Float, dx: Float, dy: Float) {
        val now = System.currentTimeMillis()
        val steps = max(1, (hypot(dx, dy) / (8 * d)).toInt())
        for (s in 0 until steps) {
            val f = s / steps.toFloat()
            mask.wipe(x - dx * (1 - f), y - dy * (1 - f), 34 * d, now)
        }
    }

    override fun draw(scope: DrawScope) = with(scope) {
        mask.upload(0xFFFFFF, 1f)
        val n = noise
        drawIntoCanvas { c ->
            val layer = c.nativeCanvas.saveLayer(null, null)
            if (n != null) {
                // two drifting noise sheets → slowly breathing fog
                val ox = (t * 9f) % size.width
                drawImage(n, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = IntSize(n.width, n.height),
                    dstOffset = IntOffset((-ox).toInt(), 0), dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    alpha = 0.82f, filterQuality = FilterQuality.Low)
                drawImage(n, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = IntSize(n.width, n.height),
                    dstOffset = IntOffset((size.width - ox).toInt(), 0), dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    alpha = 0.82f, filterQuality = FilterQuality.Low)
                val oy = (t * 5f) % size.height
                drawImage(n, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = IntSize(n.width, n.height),
                    dstOffset = IntOffset(0, (oy - size.height).toInt()), dstSize = IntSize(size.width.toInt(), (size.height * 2).toInt()),
                    alpha = 0.35f, filterQuality = FilterQuality.Low)
            } else {
                drawRect(Color(0xD9EEF1F4))
            }
            drawImage(mask.image, srcOffset = IntOffset.Zero, srcSize = IntSize(mask.cols, mask.rows),
                dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                blendMode = BlendMode.DstIn, filterQuality = FilterQuality.Low)
            c.nativeCanvas.restoreToCount(layer)
        }
    }
}

// ---------------------------------------------------------------- SNOW

private class SnowSim(w: Float, h: Float, d: Float) : WeatherSim(w, h, d) {
    private val cols = 48
    private val rows = max(24, (48 * h / w).toInt())
    private val frostTarget = FloatArray(cols * rows)
    private val mask: WipeMask
    private var crystals: ImageBitmap? = null
    private val n = 260
    private val fx = FloatArray(n); private val fy = FloatArray(n); private val fr = FloatArray(n)
    private val fv = FloatArray(n); private val fph = FloatArray(n); private val layer = IntArray(n)
    private var t = 0f
    private var visible = 0

    init {
        val noise = valueNoise(cols, rows, 3, 3)
        for (j in 0 until rows) for (i in 0 until cols) {
            val ex = min(i + 0.5f, cols - i - 0.5f) / cols
            val ey = min(j + 0.5f, rows - j - 0.5f) / rows * (h / w)
            val e = min(ex, ey * 1.0f)
            val nz = noise[j * cols + i]
            val edge = (1f - (e / (0.22f + 0.14f * nz))).coerceIn(0f, 1f)
            frostTarget[j * cols + i] = edge * edge * (3 - 2 * edge)
        }
        mask = WipeMask(cols, rows, w, h, frostTarget)
        val r = Random(11)
        for (i in 0 until n) {
            layer[i] = when { i < 110 -> 0; i < 200 -> 1; else -> 2 }
            fx[i] = r.nextFloat() * w; fy[i] = r.nextFloat() * h
            fr[i] = when (layer[i]) { 0 -> 1.2f; 1 -> 2.4f; else -> 4.6f } * d * (0.7f + 0.6f * r.nextFloat())
            fv[i] = when (layer[i]) { 0 -> 28f; 1 -> 55f; else -> 95f } * d * (0.8f + 0.4f * r.nextFloat())
            fph[i] = r.nextFloat() * 6.28f
        }
    }

    override suspend fun prepare() {
        crystals = withContext(Dispatchers.Default) { buildFrostCrystals((w / 2).toInt().coerceAtLeast(64), (h / 2).toInt().coerceAtLeast(64)) }
    }

    override fun step(dt: Float, intensity: Float, nowMs: Long) {
        t += dt
        visible = (n * (0.45f + 0.55f * intensity)).toInt().coerceIn(60, n)
        val wind = 14f * d * sin(t * 0.3f)
        for (i in 0 until visible) {
            fy[i] += fv[i] * dt
            fx[i] += (wind * (0.5f + layer[i] * 0.4f) + sin(t * 1.3f + fph[i]) * 12f * d) * dt
            if (fy[i] > h + 10) { fy[i] = -10f; fx[i] = Random.nextFloat() * w }
            if (fx[i] < -10) fx[i] += w + 20 else if (fx[i] > w + 10) fx[i] -= w + 20
        }
        mask.regrow(dt, 0.05f, nowMs, 2500)
    }

    override fun wipe(x: Float, y: Float, dx: Float, dy: Float) {
        val now = System.currentTimeMillis()
        val steps = max(1, (hypot(dx, dy) / (8 * d)).toInt())
        for (s in 0 until steps) {
            val f = s / steps.toFloat()
            mask.wipe(x - dx * (1 - f), y - dy * (1 - f), 30 * d, now)
        }
    }

    override fun draw(scope: DrawScope) = with(scope) {
        // frost on the glass, masked by the wipeable density
        mask.upload(0xFFFFFF, 1f)
        drawIntoCanvas { c ->
            val l = c.nativeCanvas.saveLayer(null, null)
            drawRect(Color(0x8CE8F4FF))
            crystals?.let {
                drawImage(it, srcOffset = IntOffset.Zero, srcSize = IntSize(it.width, it.height),
                    dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Low)
            }
            drawImage(mask.image, srcOffset = IntOffset.Zero, srcSize = IntSize(mask.cols, mask.rows),
                dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                blendMode = BlendMode.DstIn, filterQuality = FilterQuality.Low)
            c.nativeCanvas.restoreToCount(l)
        }
        // cold tint
        drawRect(Color(0x142A4A7A))
        // flakes (far → near)
        for (i in 0 until visible) {
            val o = Offset(fx[i], fy[i])
            when (layer[i]) {
                0 -> drawCircle(Color.White.copy(alpha = 0.55f), fr[i], o)
                1 -> drawCircle(Color.White.copy(alpha = 0.8f), fr[i], o)
                else -> drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0f)), o, fr[i] * 1.6f),
                    fr[i] * 1.6f, o,
                )
            }
        }
    }
}

/** Fern-like frost dendrites growing in from the edges, drawn once off the main thread. */
private fun buildFrostCrystals(w: Int, h: Int): ImageBitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = ACanvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
    val r = Random(5)
    fun branch(x: Float, y: Float, ang: Float, len: Float, depth: Int) {
        if (depth == 0 || len < 2f) return
        val x2 = x + cos(ang) * len; val y2 = y + sin(ang) * len
        p.strokeWidth = max(0.6f, depth * 0.45f)
        p.alpha = (60 + depth * 30).coerceAtMost(220)
        c.drawLine(x, y, x2, y2, p)
        val steps = 3
        for (s in 1..steps) {
            val f = s / (steps + 1f)
            val bx = x + (x2 - x) * f; val by = y + (y2 - y) * f
            branch(bx, by, ang + 1.05f + (r.nextFloat() - 0.5f) * 0.3f, len * 0.42f, depth - 1)
            branch(bx, by, ang - 1.05f + (r.nextFloat() - 0.5f) * 0.3f, len * 0.42f, depth - 1)
        }
        branch(x2, y2, ang + (r.nextFloat() - 0.5f) * 0.5f, len * 0.7f, depth - 1)
    }
    val seeds = 46
    for (k in 0 until seeds) {
        val side = k % 4
        val (sx, sy, a) = when (side) {
            0 -> Triple(r.nextFloat() * w, 0f, (PI / 2).toFloat())
            1 -> Triple(w.toFloat(), r.nextFloat() * h, PI.toFloat())
            2 -> Triple(r.nextFloat() * w, h.toFloat(), (-PI / 2).toFloat())
            else -> Triple(0f, r.nextFloat() * h, 0f)
        }
        branch(sx, sy, a + (r.nextFloat() - 0.5f) * 1.2f, min(w, h) * (0.08f + 0.1f * r.nextFloat()), 4)
    }
    return bmp.asImageBitmap()
}

// ---------------------------------------------------------------- RAIN

private class RainSim(w: Float, h: Float, d: Float) : WeatherSim(w, h, d) {
    private class Drop(var x: Float, var y: Float, var r: Float, var vy: Float, var sliding: Boolean, var life: Float, var alpha: Float, var wob: Float)
    private class Bead(val x: Float, val y: Float, val r: Float, var life: Float)

    private val drops = ArrayList<Drop>()
    private val beads = ArrayList<Bead>()
    private val streakN = 90
    private val sx = FloatArray(streakN); private val sy = FloatArray(streakN); private val sl = FloatArray(streakN); private val sv = FloatArray(streakN)
    private var visibleStreaks = 0
    private var spawnAcc = 0f
    private val lensBuf = FloatArray(MapLensState.MAX_DROPS * 4)
    private var t = 0f

    init {
        val r = Random(2)
        for (i in 0 until streakN) {
            sx[i] = r.nextFloat() * w; sy[i] = r.nextFloat() * h
            sl[i] = (14 + r.nextFloat() * 26) * d; sv[i] = (900 + r.nextFloat() * 700) * d
        }
        repeat(14) { spawn(r) }
    }

    private fun spawn(r: Random = Random) {
        val rad = (2.5f + r.nextFloat() * r.nextFloat() * 9f) * d
        drops.add(Drop(r.nextFloat() * w, r.nextFloat() * h * 0.92f, rad, 0f, false, 8f + r.nextFloat() * 8f, 0f, r.nextFloat() * 6f))
    }

    override fun step(dt: Float, intensity: Float, nowMs: Long) {
        t += dt
        visibleStreaks = (streakN * (0.35f + 0.65f * intensity)).toInt()
        val slant = 0.18f
        for (i in 0 until visibleStreaks) {
            sy[i] += sv[i] * dt; sx[i] += sv[i] * dt * slant
            if (sy[i] > h + sl[i]) { sy[i] = -sl[i] - Random.nextFloat() * 200; sx[i] = Random.nextFloat() * (w + 200) - 200 }
        }
        spawnAcc += dt * (2.5f + 6f * intensity)
        while (spawnAcc >= 1f && drops.size < 60) { spawnAcc -= 1f; spawn() }
        val it = drops.iterator()
        while (it.hasNext()) {
            val dr = it.next()
            dr.alpha = min(1f, dr.alpha + dt * 3f)
            dr.life -= dt
            if (!dr.sliding && dr.r > 6.5f * d && Random.nextFloat() < dt * 0.25f) dr.sliding = true
            if (dr.sliding) {
                // stick-slip: gravity vs. surface friction
                val target = (60f + dr.r * 18f) * (if (sin(t * 3f + dr.wob) > -0.3f) 1f else 0.1f)
                dr.vy += (target - dr.vy) * min(1f, dt * 4f)
                dr.y += dr.vy * dt
                dr.x += sin(t * 2f + dr.wob) * 6f * d * dt
                if (beads.size < 220 && Random.nextFloat() < dt * (dr.vy / (10f * d))) {
                    beads.add(Bead(dr.x + (Random.nextFloat() - 0.5f) * dr.r * 0.6f, dr.y - dr.r * 1.1f, (0.8f + Random.nextFloat() * 1.4f) * d, 2.5f + Random.nextFloat() * 2f))
                    dr.r = max(3f * d, dr.r - 0.02f * d)
                }
                // absorb static drops in the path
                for (o in drops) if (o !== dr && !o.sliding && o.alpha > 0f && hypot(o.x - dr.x, o.y - dr.y) < dr.r + o.r * 0.6f) {
                    dr.r = min(13f * d, sqrt(dr.r * dr.r + o.r * o.r)); o.alpha = -1f
                }
            }
            if (dr.alpha < 0f || dr.y - dr.r > h || dr.life < 0f && !dr.sliding) it.remove()
        }
        val bi = beads.iterator()
        while (bi.hasNext()) { val b = bi.next(); b.life -= dt; if (b.life <= 0f) bi.remove() }
    }

    fun pushLens(lens: MapLensState) {
        val sorted = drops.sortedByDescending { it.r }
        val k = min(MapLensState.MAX_DROPS, sorted.size)
        for (i in 0 until k) {
            val dr = sorted[i]
            lensBuf[i * 4] = dr.x; lensBuf[i * 4 + 1] = dr.y; lensBuf[i * 4 + 2] = dr.r; lensBuf[i * 4 + 3] = dr.alpha.coerceIn(0f, 1f)
        }
        lens.setDrops(lensBuf, k)
    }

    override fun wipe(x: Float, y: Float, dx: Float, dy: Float) {
        val rad = 34f * d
        drops.forEach { if (hypot(it.x - x, it.y - y) < rad + it.r) it.alpha = -1f }
        beads.removeAll { hypot(it.x - x, it.y - y) < rad }
    }

    override fun draw(scope: DrawScope) = with(scope) {
        drawRect(Color(0x1E0D1B2A))
        // falling rain behind the glass
        for (i in 0 until visibleStreaks) {
            val a = Offset(sx[i], sy[i])
            val b = Offset(sx[i] - sl[i] * 0.18f, sy[i] - sl[i])
            drawLine(Color(0x55DDE7EE), a, b, strokeWidth = 1.1f * density, cap = StrokeCap.Round)
        }
        // trails of tiny beads
        for (b in beads) {
            val a = (b.life / 2.5f).coerceIn(0f, 1f)
            drawCircle(Color(0x66FFFFFF).copy(alpha = 0.35f * a), b.r, Offset(b.x, b.y))
        }
        // drops on the glass: dark rim + bright refracted core + specular highlight
        for (dr in drops) {
            if (dr.alpha <= 0f) continue
            val o = Offset(dr.x, dr.y)
            val a = dr.alpha
            val rx = dr.r; val ry = if (dr.sliding) dr.r * 1.18f else dr.r
            drawOval(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.22f * a), Color.White.copy(alpha = 0.05f * a), Color(0xFF10202C).copy(alpha = 0.42f * a)),
                    center = o + Offset(0f, ry * 0.25f), radius = max(rx, ry),
                ),
                topLeft = Offset(o.x - rx, o.y - ry), size = androidx.compose.ui.geometry.Size(rx * 2, ry * 2),
            )
            drawCircle(Color.White.copy(alpha = 0.75f * a), dr.r * 0.22f, o + Offset(-rx * 0.35f, -ry * 0.4f))
        }
    }
}
