package com.mapledger.app.ui.motion

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One place in the 3D report; [u],[v] are 0..1 positions on the ground texture. */
data class Bar3D(
    val placeId: String,
    val name: String,
    val color: Color,
    val amountCents: Long,
    val visits: Int,
    val u: Float,
    val v: Float,
)

data class Report3DData(
    val title: String,
    val totalText: String,
    val bars: List<Bar3D>,
    val ground: Bitmap?,
    /** ground texture aspect (height / width). */
    val aspect: Float,
    val onlineText: String? = null,
)

private class V3(val x: Float, val y: Float, val z: Float)

/** Simple orbit camera: yaw around Y, pitch around X, perspective divide. */
private class Cam(val yaw: Float, val pitch: Float, val dist: Float, val cx: Float, val cy: Float, val f: Float) {
    private val cyw = cos(yaw); private val syw = sin(yaw)
    private val cp = cos(pitch); private val sp = sin(pitch)
    /** returns (screenX, screenY, depth) */
    fun project(x: Float, y: Float, z: Float, out: FloatArray) {
        val x1 = x * cyw - z * syw
        val z1 = x * syw + z * cyw
        // pitch: tilt the world so we look down on it
        // pitch = elevation of the camera: 0 → side view, π/2 → straight down
        val y2 = y * cp + z1 * sp
        val z2 = z1 * cp - y * sp
        val d = z2 + dist
        val k = f / max(d, 0.05f)
        out[0] = cx + x1 * k
        out[1] = cy - y2 * k
        out[2] = d
    }
}

/**
 * Full-screen 3D month report: every place of the month is an extruded, lit bar standing on a
 * snapshot of the real map. Drag to orbit, pinch to zoom, tap a bar for details; idle auto-orbits.
 * Pure Canvas — no 3D engine dependency, so the APK stays small.
 */
@Composable
fun Report3DScreen(
    data: Report3DData?,
    animate: Boolean,
    currencySymbol: String,
    onOpenPlace: (String) -> Unit,
    onClose: () -> Unit,
) {
    AnimatedVisibility(
        visible = data != null,
        enter = fadeIn(tween(260)) + slideInVertically(spring(dampingRatio = 0.85f, stiffness = 300f)) { it / 6 },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { it / 6 },
    ) {
        val d = remember { data } ?: return@AnimatedVisibility
        Report3DContent(d, animate, currencySymbol, onOpenPlace, onClose)
    }
}

@Composable
private fun Report3DContent(
    data: Report3DData,
    animate: Boolean,
    currencySymbol: String,
    onOpenPlace: (String) -> Unit,
    onClose: () -> Unit,
) {
    val haptix = rememberHaptix(true)
    var yaw by remember { mutableFloatStateOf(-0.55f) }
    var pitch by remember { mutableFloatStateOf(0.95f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    var selected by remember { mutableIntStateOf(-1) }
    val grow = remember { Animatable(if (animate) 0f else 1f) }
    val intro = remember { Animatable(if (animate) 0f else 1f) }
    var frame by remember { mutableLongStateOf(0L) }
    val maxAmount = remember(data) { max(1L, data.bars.maxOfOrNull { it.amountCents } ?: 1L) }
    val order = remember(data) { data.bars.indices.sortedByDescending { data.bars[it].amountCents } }
    val rank = remember(data) { IntArray(data.bars.size).also { r -> order.forEachIndexed { i, idx -> r[idx] = i } } }

    LaunchedEffect(Unit) {
        if (animate) {
            intro.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
            grow.animateTo(1f, tween(1500, easing = FastOutSlowInEasing))
        }
    }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var last = 0L
        val ms = motionScale()
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 0f else (now - last) / 1e9f / ms
            last = now
            if (System.currentTimeMillis() - lastTouch > 2600 && selected < 0) yaw += dt * 0.16f
            frame = now
        }
    }

    // screen-space top faces for hit testing, filled during draw
    val hit = remember { HashMap<Int, FloatArray>() }

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    }
    val groundPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0D1220), Color(0xFF1B2440), Color(0xFF0A0D16)))),
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        lastTouch = System.currentTimeMillis()
                        var moved = 0f
                        var multi = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            lastTouch = System.currentTimeMillis()
                            if (pressed.size >= 2) {
                                multi = true
                                val z = ev.calculateZoom()
                                zoom = (zoom * z).coerceIn(0.55f, 2.6f)
                            }
                            val pan = ev.calculatePan()
                            moved += abs(pan.x) + abs(pan.y)
                            if (!multi || pressed.size == 1) {
                                yaw -= pan.x / size.width * 3.2f
                                pitch = (pitch + pan.y / size.height * 2.2f).coerceIn(0.35f, 1.42f)
                            }
                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                        if (moved < 18f && !multi) {
                            // tap: pick the nearest top face containing the point
                            val p = down.position
                            var best = -1; var bestD = Float.MAX_VALUE
                            for ((i, quad) in hit) {
                                if (pointInQuad(p.x, p.y, quad)) {
                                    val depth = quad[8]
                                    if (depth < bestD) { bestD = depth; best = i }
                                }
                            }
                            selected = if (best == selected) -1 else best
                            if (best >= 0) haptix.tick(0.6f)
                        }
                    }
                },
        ) {
            frame
            val introT = intro.value
            val cam = Cam(
                yaw = yaw + (1f - introT) * 1.4f,
                pitch = pitch * (0.55f + 0.45f * introT),
                dist = 3.4f / zoom,
                cx = size.width / 2f,
                cy = size.height * 0.52f,
                f = size.width * 0.95f,
            )
            draw3D(data, cam, grow.value, maxAmount, rank, selected, hit, labelPaint, groundPaint, currencySymbol)
        }

        // header
        Column(Modifier.statusBarsPadding().padding(20.dp)) {
            Text(data.title, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            Text(data.totalText, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Text(
                "${data.bars.size} 个地点" + (data.onlineText?.let { " · $it" } ?: ""),
                color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp,
            )
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
                .clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, "关闭", tint = Color.White) }

        // bottom: selection card or hint
        val sel = data.bars.getOrNull(selected)
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).fillMaxWidth()) {
            if (sel != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable { onOpenPlace(sel.placeId) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(sel.color))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(sel.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("第 ${rank[selected] + 1} 名 · ${sel.visits} 次", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                    }
                    Text(currencySymbol + com.mapledger.app.ui.components.formatMoney(sel.amountCents, true), color = sel.color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Text(
                    if (data.bars.isEmpty()) "本期还没有线下地点" else "拖动旋转 · 双指缩放 · 点柱子看详情",
                    color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

private fun pointInQuad(x: Float, y: Float, q: FloatArray): Boolean {
    var inside = false
    var j = 3
    for (i in 0 until 4) {
        val xi = q[i * 2]; val yi = q[i * 2 + 1]; val xj = q[j * 2]; val yj = q[j * 2 + 1]
        if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-6f) + xi) inside = !inside
        j = i
    }
    return inside
}

private fun DrawScope.draw3D(
    data: Report3DData,
    cam: Cam,
    grow: Float,
    maxAmount: Long,
    rank: IntArray,
    selected: Int,
    hit: HashMap<Int, FloatArray>,
    labelPaint: Paint,
    groundPaint: Paint,
    currencySymbol: String,
) {
    val hw = 1f
    val hd = data.aspect.coerceIn(0.4f, 2.2f)
    val tmp = FloatArray(3)
    fun pt(x: Float, y: Float, z: Float): Offset { cam.project(x, y, z, tmp); return Offset(tmp[0], tmp[1]) }

    // ground plate thickness (sides)
    val thick = 0.06f
    val corners = listOf(V3(-hw, 0f, -hd), V3(hw, 0f, -hd), V3(hw, 0f, hd), V3(-hw, 0f, hd))
    for (i in 0 until 4) {
        val a = corners[i]; val b = corners[(i + 1) % 4]
        val path = Path().apply {
            val p1 = pt(a.x, 0f, a.z); val p2 = pt(b.x, 0f, b.z); val p3 = pt(b.x, -thick, b.z); val p4 = pt(a.x, -thick, a.z)
            moveTo(p1.x, p1.y); lineTo(p2.x, p2.y); lineTo(p3.x, p3.y); lineTo(p4.x, p4.y); close()
        }
        drawPath(path, Color(0xFF2A3350))
    }
    // soft glow under the plate
    val c0 = pt(0f, -thick, 0f)
    drawCircle(Brush.radialGradient(listOf(Color(0x553D7BFF), Color.Transparent), c0, size.width * 0.7f), size.width * 0.7f, c0)

    // ground texture with real perspective via setPolyToPoly
    val q = corners.map { pt(it.x, 0f, it.z) }
    val bmp = data.ground
    if (bmp != null && !bmp.isRecycled) {
        val src = floatArrayOf(0f, 0f, bmp.width.toFloat(), 0f, bmp.width.toFloat(), bmp.height.toFloat(), 0f, bmp.height.toFloat())
        val dst = floatArrayOf(q[0].x, q[0].y, q[1].x, q[1].y, q[2].x, q[2].y, q[3].x, q[3].y)
        val m = Matrix()
        if (m.setPolyToPoly(src, 0, dst, 0, 4)) {
            drawIntoCanvas { c ->
                c.nativeCanvas.save()
                c.nativeCanvas.concat(m)
                groundPaint.alpha = 235
                c.nativeCanvas.drawBitmap(bmp, 0f, 0f, groundPaint)
                c.nativeCanvas.restore()
            }
        }
        // darken a touch so bars pop
        val plate = Path().apply { moveTo(q[0].x, q[0].y); for (i in 1..3) lineTo(q[i].x, q[i].y); close() }
        drawPath(plate, Color(0x33101830))
    } else {
        val plate = Path().apply { moveTo(q[0].x, q[0].y); for (i in 1..3) lineTo(q[i].x, q[i].y); close() }
        drawPath(plate, Brush.linearGradient(listOf(Color(0xFF243052), Color(0xFF1A2340)), q[0], q[2]))
    }
    // grid
    val n = 8
    for (i in 0..n) {
        val t = -1f + 2f * i / n
        drawLine(Color.White.copy(alpha = 0.08f), pt(t * hw, 0.001f, -hd), pt(t * hw, 0.001f, hd), 1f)
        drawLine(Color.White.copy(alpha = 0.08f), pt(-hw, 0.001f, t * hd), pt(hw, 0.001f, t * hd), 1f)
    }
    val edge = Path().apply { moveTo(q[0].x, q[0].y); for (i in 1..3) lineTo(q[i].x, q[i].y); close() }
    drawPath(edge, Color.White.copy(alpha = 0.35f), style = Stroke(1.5f))

    // bars
    hit.clear()
    val bars = data.bars
    val depthOf = FloatArray(bars.size)
    val bx = FloatArray(bars.size); val bz = FloatArray(bars.size)
    for (i in bars.indices) {
        bx[i] = (bars[i].u * 2f - 1f) * hw
        bz[i] = (bars[i].v * 2f - 1f) * hd
        cam.project(bx[i], 0f, bz[i], tmp); depthOf[i] = tmp[2]
    }
    val drawOrder = bars.indices.sortedByDescending { depthOf[it] }
    val light = floatArrayOf(-0.45f, 0.8f, -0.4f).let { v -> val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]); floatArrayOf(v[0] / l, v[1] / l, v[2] / l) }
    val r = 0.045f
    // shadows first
    for (i in drawOrder) {
        val stagger = ((grow * (1f + bars.size * 0.08f)) - rank[i] * 0.08f).coerceIn(0f, 1f)
        val h = 0.06f + 1.1f * sqrt(bars[i].amountCents.toFloat() / maxAmount) * FastOutSlowInEasing.transform(stagger)
        val sx = -light[0] / light[1] * h; val sz = -light[2] / light[1] * h
        val s = Path().apply {
            val a = pt(bx[i] - r, 0.002f, bz[i] - r); val b = pt(bx[i] + r, 0.002f, bz[i] - r)
            val c = pt(bx[i] + r + sx, 0.002f, bz[i] + r + sz); val d = pt(bx[i] - r + sx, 0.002f, bz[i] + r + sz)
            moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(pt(bx[i] + r + sx, 0.002f, bz[i] - r + sz).x, pt(bx[i] + r + sx, 0.002f, bz[i] - r + sz).y)
            lineTo(c.x, c.y); lineTo(d.x, d.y); lineTo(pt(bx[i] - r, 0.002f, bz[i] + r).x, pt(bx[i] - r, 0.002f, bz[i] + r).y); close()
        }
        drawPath(s, Color.Black.copy(alpha = 0.35f))
    }
    val topLabels = ArrayList<Triple<Offset, String, Int>>()
    for (i in drawOrder) {
        val bar = bars[i]
        val stagger = ((grow * (1f + bars.size * 0.08f)) - rank[i] * 0.08f).coerceIn(0f, 1f)
        val h = 0.06f + 1.1f * sqrt(bar.amountCents.toFloat() / maxAmount) * FastOutSlowInEasing.transform(stagger)
        val isSel = i == selected
        val base = if (isSel) lighten(bar.color, 0.25f) else bar.color
        val x0 = bx[i] - r; val x1 = bx[i] + r; val z0 = bz[i] - r; val z1 = bz[i] + r
        // 4 sides with normals; draw back-facing culled by projected winding
        val faces = arrayOf(
            floatArrayOf(x0, z0, x1, z0, 0f, -1f), // -z
            floatArrayOf(x1, z0, x1, z1, 1f, 0f),  // +x
            floatArrayOf(x1, z1, x0, z1, 0f, 1f),  // +z
            floatArrayOf(x0, z1, x0, z0, -1f, 0f), // -x
        )
        val faceDepth = FloatArray(4) { k ->
            val fc = faces[k]; cam.project((fc[0] + fc[2]) / 2f, h / 2f, (fc[1] + fc[3]) / 2f, tmp); tmp[2]
        }
        for (k in (0 until 4).sortedByDescending { faceDepth[it] }.drop(2)) {
            val fc = faces[k]
            val a = pt(fc[0], 0f, fc[1]); val b = pt(fc[2], 0f, fc[3]); val c = pt(fc[2], h, fc[3]); val d = pt(fc[0], h, fc[1])
            val lambert = (fc[4] * light[0] + fc[5] * light[2]).coerceAtLeast(0f)
            val shade = 0.42f + 0.45f * lambert
            val path = Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); lineTo(d.x, d.y); close() }
            drawPath(path, Brush.verticalGradient(listOf(scale(base, shade * 1.1f), scale(base, shade * 0.75f)), startY = min(c.y, d.y), endY = max(a.y, b.y)))
        }
        // top face
        val t0 = pt(x0, h, z0); val t1 = pt(x1, h, z0); val t2 = pt(x1, h, z1); val t3 = pt(x0, h, z1)
        val top = Path().apply { moveTo(t0.x, t0.y); lineTo(t1.x, t1.y); lineTo(t2.x, t2.y); lineTo(t3.x, t3.y); close() }
        drawPath(top, lighten(base, 0.35f))
        drawPath(top, Color.White.copy(alpha = if (isSel) 0.9f else 0.45f), style = Stroke(if (isSel) 2.5f else 1f))
        // glow cap
        val capC = pt(bx[i], h, bz[i])
        drawCircle(Brush.radialGradient(listOf(base.copy(alpha = 0.55f), Color.Transparent), capC, 30.dp.toPx()), 30.dp.toPx(), capC)
        cam.project(bx[i], h, bz[i], tmp)
        // enlarged hit area: whole column outline approximated by top quad expanded to base
        val b0 = pt(x0, 0f, z0); val b2 = pt(x1, 0f, z1)
        hit[i] = floatArrayOf(
            min(t0.x, min(t3.x, b0.x)) - 8f, min(t0.y, t1.y) - 8f,
            max(t1.x, max(t2.x, b2.x)) + 8f, min(t0.y, t1.y) - 8f,
            max(t1.x, max(t2.x, b2.x)) + 8f, max(b0.y, b2.y) + 8f,
            min(t0.x, min(t3.x, b0.x)) - 8f, max(b0.y, b2.y) + 8f,
            tmp[2],
        )
        if (rank[i] < 5 || isSel) topLabels.add(Triple(pt(bx[i], h + 0.05f, bz[i]), bar.name, i))
    }
    // labels on top
    drawIntoCanvas { c ->
        for ((p, name, i) in topLabels) {
            val bar = bars[i]
            labelPaint.textSize = 12.dp.toPx()
            labelPaint.color = Color.White.toArgb()
            labelPaint.setShadowLayer(6f, 0f, 1f, Color.Black.toArgb())
            val label = if (name.length > 8) name.take(8) + "…" else name
            c.nativeCanvas.drawText(label, p.x, p.y - 16.dp.toPx(), labelPaint)
            labelPaint.textSize = 11.dp.toPx()
            labelPaint.color = lighten(bar.color, 0.4f).toArgb()
            c.nativeCanvas.drawText(currencySymbol + com.mapledger.app.ui.components.formatMoney(bar.amountCents, true), p.x, p.y - 3.dp.toPx(), labelPaint)
        }
    }
}

private fun scale(c: Color, k: Float) = Color((c.red * k).coerceIn(0f, 1f), (c.green * k).coerceIn(0f, 1f), (c.blue * k).coerceIn(0f, 1f), c.alpha)
private fun lighten(c: Color, k: Float) = Color(c.red + (1f - c.red) * k, c.green + (1f - c.green) * k, c.blue + (1f - c.blue) * k, c.alpha)
