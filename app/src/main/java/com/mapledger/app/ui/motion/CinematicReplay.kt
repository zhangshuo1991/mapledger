package com.mapledger.app.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.StopPop
import com.mapledger.app.data.FootprintReport
import com.mapledger.app.map.MoverState
import com.mapledger.app.place.GeoPoint
import com.mapledger.app.ui.components.formatMoney
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Cinematic replay layer drawn above the map while a footprint replay plays:
 *  - a glowing "pen nib" riding the head of the route, shedding sparks so the line reads as being inked;
 *  - a shop card that springs out of every stop as the camera arrives.
 * Positions are re-projected every frame because the camera tilts/rotates under us.
 */
@Composable
fun CinematicReplayLayer(
    active: Boolean,
    pops: SharedFlow<StopPop>,
    mover: StateFlow<MoverState?>,
    currencySymbol: String,
    project: (GeoPoint) -> Offset?,
    modifier: Modifier = Modifier,
) {
    if (!active) return
    val moverState by mover.collectAsState()
    val projectNow by rememberUpdatedState(project)
    val haptix = rememberHaptix(true)
    val live = remember { mutableStateListOf<StopPop>() }
    LaunchedEffect(pops) {
        pops.collect { p ->
            live.removeAll { it.index == p.index }
            live.add(p)
            haptix.tick(0.55f)
        }
    }
    // Frame clock so projections follow the moving camera.
    var frame by remember { mutableLongStateOf(0L) }
    val sparks = remember { SparkField() }
    LaunchedEffect(Unit) {
        var last = 0L
        val ms = motionScale()
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f / ms).coerceIn(0f, 0.05f)
                last = now
                val head = moverState?.point?.let { projectNow(it) }
                sparks.step(dt, head)
                frame = now
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            frame // read → redraw each frame
            val head = moverState?.point?.let { projectNow(it) } ?: return@Canvas
            val pulse = 0.5f + 0.5f * sin(frame / 1e9f * 9f)
            // Bloom
            drawCircle(
                // Warm, normally-blended halo: additive bloom saturated to a flat white disc on light basemaps.
                Brush.radialGradient(
                    0f to Color(0xFFFFE9A8).copy(alpha = 0.75f),
                    0.35f to Color(0xFFFFB74D).copy(alpha = 0.42f),
                    1f to Color(0x00FF8A3D),
                    center = head, radius = 30.dp.toPx() * (0.9f + 0.2f * pulse),
                ),
                radius = 30.dp.toPx() * (0.9f + 0.2f * pulse), center = head,
            )
            drawCircle(Color.White, radius = 4.5.dp.toPx(), center = head)
            // Star flare
            val arm = 18.dp.toPx() * (0.8f + 0.4f * pulse)
            for (k in 0 until 4) {
                val a = k * PI.toFloat() / 2f + frame / 1e9f * 0.8f
                drawLine(
                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.9f), Color.Transparent), head, head + Offset(cos(a), sin(a)) * arm),
                    head, head + Offset(cos(a), sin(a)) * arm, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                )
            }
            sparks.draw(this)
        }
        for (p in live.toList()) {
            key(p.nonce) {
                StopPopCard(
                    pop = p,
                    currencySymbol = currencySymbol,
                    anchor = { frame; projectNow(p.stop.point) },
                    onGone = { live.remove(p) },
                )
            }
        }
    }
}

@Composable
private inline fun key(k: Any, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

private class SparkField {
    private val n = 48
    private val x = FloatArray(n); private val y = FloatArray(n)
    private val vx = FloatArray(n); private val vy = FloatArray(n)
    private val life = FloatArray(n); private val hue = FloatArray(n)
    private var cursor = 0
    private var acc = 0f
    private var lastHead: Offset? = null

    fun step(dt: Float, head: Offset?) {
        for (i in 0 until n) if (life[i] > 0f) {
            life[i] -= dt / 0.9f
            x[i] += vx[i] * dt; y[i] += vy[i] * dt
            vy[i] += 140f * dt
            vx[i] *= 0.96f
        }
        if (head == null) { lastHead = null; return }
        val moved = lastHead?.let { (it - head).getDistance() } ?: 0f
        lastHead = head
        acc += dt * (40f + moved * 2f)
        while (acc >= 1f) {
            acc -= 1f
            val i = cursor; cursor = (cursor + 1) % n
            val a = Random.nextFloat() * 2f * PI.toFloat()
            val s = 30f + Random.nextFloat() * 90f
            x[i] = head.x; y[i] = head.y
            vx[i] = cos(a) * s; vy[i] = sin(a) * s - 40f
            life[i] = 1f; hue[i] = Random.nextFloat()
        }
    }

    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope) = with(scope) {
        for (i in 0 until n) if (life[i] > 0f) {
            val l = life[i]
            val c = if (hue[i] < 0.5f) Color(0xFFFFE082) else Color(0xFFFFFFFF)
            drawCircle(c.copy(alpha = l * 0.9f), radius = (1.2f + 2.4f * l) * density, center = Offset(x[i], y[i]), blendMode = BlendMode.Plus)
        }
    }
}

@Composable
private fun StopPopCard(pop: StopPop, currencySymbol: String, anchor: () -> Offset?, onGone: () -> Unit) {
    val scale = remember { Animatable(0f) }
    val flip = remember { Animatable(-75f) }
    val lift = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }
    val sparkle = remember { Animatable(0f) }
    LaunchedEffect(pop.nonce) {
        launch { sparkle.animateTo(1f, tween(900, easing = LinearEasing)) }
        launch { flip.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = 260f)) }
        scale.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 380f))
        mDelay(1900)
        launch { lift.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }
        alpha.animateTo(0f, tween(520))
        onGone()
    }
    val st = pop.stop
    val color = st.category.color
    val density = LocalDensity.current
    Box(
        Modifier
            .layout { measurable, constraints ->
                val pl = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val a = anchor() ?: return@layout
                    val dy = with(density) { (58.dp + 26.dp * lift.value).toPx() }
                    pl.placeRelative(IntOffset((a.x - pl.width / 2f).toInt(), (a.y - pl.height - dy).toInt()))
                }
            }
            .graphicsLayer {
                scaleX = scale.value; scaleY = scale.value
                rotationX = flip.value
                cameraDistance = 14f * density.density
                this.alpha = alpha.value
                transformOrigin = TransformOrigin(0.5f, 1.15f)
            },
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                // sparkle burst behind the card
                Canvas(Modifier.matchParentSizeCompat()) {
                    val t = sparkle.value
                    if (t in 0.001f..0.999f) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        for (k in 0 until 12) {
                            val a = k / 12f * 2f * PI.toFloat()
                            val r = size.width * 0.35f + t * size.width * 0.45f
                            drawCircle(color.copy(alpha = (1f - t) * 0.9f), radius = 3.dp.toPx() * (1f - t), center = c + Offset(cos(a) * r, sin(a) * r * 0.6f))
                        }
                    }
                }
                Row(
                    Modifier
                        .widthIn(max = 240.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xF2FFFFFF), Color(0xE6F4F1EA))))
                        .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(16.dp))
                        .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(30.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                        Icon(st.category.icon, null, tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            "No.${pop.index + 1} · ${st.placeName.ifBlank { st.displayTitle }}",
                            fontSize = 12.sp, color = Color(0xFF333333), fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "$currencySymbol${formatMoney(st.amountCents, trimZeros = true)}",
                            fontSize = 17.sp, color = color, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            // stem pointing down to the stop
            Canvas(Modifier.size(14.dp, 10.dp)) {
                val path = Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2f, size.height); close() }
                drawPath(path, Color(0xE6F4F1EA))
            }
        }
    }
}

/** Box-scope-free matchParentSize stand-in (we're inside a plain Box but outside BoxScope receiver). */
private fun Modifier.matchParentSizeCompat(): Modifier = this.then(
    Modifier.layout { m, c ->
        val pl = m.measure(c)
        layout(pl.width, pl.height) { pl.place(0, 0) }
    }
)

// ---------------------------------------------------------------------------------------------
// Poster morph: the whole route lifts off the map and becomes the share poster.
// ---------------------------------------------------------------------------------------------

@Composable
fun PosterMorphOverlay(
    report: FootprintReport?,
    project: (GeoPoint) -> Offset?,
    currencySymbol: String,
    onShare: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (report == null) return
    val density = LocalDensity.current
    val haptix = rememberHaptix(true)
    val tilt = LocalTilt.current
    val pts = remember(report.id) {
        report.stops.flatMap { st -> listOfNotNull(st.point, st.destPoint) }
            .mapNotNull { project(it) }
    }
    val stopColors = remember(report.id) { report.stops.map { it.category.color } }
    val progress = remember(report.id) { Animatable(0f) }
    val content = remember(report.id) { Animatable(0f) }
    var closing by remember(report.id) { mutableStateOf(false) }
    LaunchedEffect(report.id) {
        haptix.tick(0.4f)
        progress.animateTo(1f, tween(1700, easing = LinearEasing))
        haptix.impact(0.7f)
        content.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow))
    }
    LaunchedEffect(closing) {
        if (closing) {
            launch { content.animateTo(0f, tween(180)) }
            progress.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
            onClose()
        }
    }
    val sheen = rememberInfiniteTransition(label = "sheen").animateFloat(
        -0.6f, 1.6f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "s",
    )
    val primary = Color(report.persona.palette.primaryArgb)
    val secondary = Color(report.persona.palette.secondaryArgb)

    var boxSize by remember { mutableStateOf(Size.Zero) }
    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { boxSize = Size(it.width.toFloat(), it.height.toFloat()) }
            .clickable(remember { MutableInteractionSource() }, indication = null) { if (content.value > 0.9f) closing = true },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val p = progress.value
            val poster = posterRect(size, density.density)
            // Between the header (period may wrap to 2 lines + title + tagline ≈ 140dp) and the stats row (≈ 77% down).
            val routeArea = Rect(poster.left + 26.dp.toPx(), poster.top + 150.dp.toPx(), poster.right - 26.dp.toPx(), poster.top + poster.height * 0.72f)
            // scrim
            drawRect(Color(0xFF0B0E14).copy(alpha = 0.62f * ease(((p - 0.25f) / 0.5f).coerceIn(0f, 1f))))
            if (pts.size < 1) return@Canvas
            // fit route into area, preserving aspect
            val minX = pts.minOf { it.x }; val maxX = pts.maxOf { it.x }
            val minY = pts.minOf { it.y }; val maxY = pts.maxOf { it.y }
            val bw = max(maxX - minX, 1f); val bh = max(maxY - minY, 1f)
            val k = min(routeArea.width / bw, routeArea.height / bh) * 0.9f
            val ox = routeArea.center.x - (minX + bw / 2f) * k
            val oy = routeArea.center.y - (minY + bh / 2f) * k
            val m = ease(((p - 0.3f) / 0.45f).coerceIn(0f, 1f))
            val cur = pts.map { s -> Offset(lerp(s.x, s.x * k + ox, m), lerp(s.y, s.y * k + oy, m)) }

            // card body grows out of the route's bounding box
            val src = Rect(minX - 40f, minY - 40f, maxX + 40f, maxY + 40f)
            val cardR = Rect(lerp(src.left, poster.left, m), lerp(src.top, poster.top, m), lerp(src.right, poster.right, m), lerp(src.bottom, poster.bottom, m))
            val cardA = ((p - 0.3f) / 0.3f).coerceIn(0f, 1f)
            val tx = (tilt?.x ?: 0f); val ty = (tilt?.y ?: 0f)
            if (cardA > 0f) {
                drawRoundRect(
                    Brush.linearGradient(listOf(primary, secondary), Offset(cardR.left + tx * 40f, cardR.top), Offset(cardR.right, cardR.bottom + ty * 40f)),
                    topLeft = cardR.topLeft, size = cardR.size, cornerRadius = CornerRadius(28.dp.toPx() * m), alpha = cardA,
                )
                // holographic sheen band
                val sx = cardR.left + cardR.width * (sheen.value + tx * 0.15f)
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.22f * cardA), Color(0x55B3E5FC), Color.Transparent),
                        Offset(sx - 120f, cardR.top), Offset(sx + 120f, cardR.top + 240f),
                    ),
                    topLeft = cardR.topLeft, size = cardR.size, cornerRadius = CornerRadius(28.dp.toPx() * m), blendMode = BlendMode.Plus,
                )
                drawRoundRect(Color.White.copy(alpha = 0.35f * cardA), cardR.topLeft, cardR.size, CornerRadius(28.dp.toPx() * m), style = Stroke(1.2.dp.toPx()))
            }
            // the route itself — re-inked brighter in phase A, then flown into the poster
            val path = Path().apply { cur.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            val reveal = ((p) / 0.3f).coerceIn(0f, 1f)
            val pm = PathMeasure().apply { setPath(path, false) }
            val seg = Path(); pm.getSegment(0f, pm.length * reveal, seg, true)
            val glowW = 14.dp.toPx() * (1f - 0.4f * m)
            drawPath(seg, Color(0xFFFFE9A8).copy(alpha = 0.35f), style = Stroke(glowW, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
            drawPath(seg, Color.White, style = Stroke(3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            // stop dots
            var si = 0
            report.stops.forEachIndexed { i, st ->
                val o = cur.getOrNull(si) ?: return@forEachIndexed
                si += if (st.destPoint != null) 2 else 1
                val c = stopColors.getOrElse(i) { primary }
                drawCircle(Color.White, 7.dp.toPx(), o)
                drawCircle(c, 5.dp.toPx(), o)
            }
            if (reveal < 1f) {
                pm.getPosition(pm.length * reveal).let { h ->
                    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0x00FFFFFF)), h, 26.dp.toPx()), 26.dp.toPx(), h, blendMode = BlendMode.Plus)
                }
            }
        }

        // poster text content
        val c = content.value
        if (c > 0.01f) {
            val pr = with(density) { posterRectDp(this, boxSize) }
            Box(
                Modifier
                    .offset { IntOffset(pr.left.roundToPx(), pr.top.roundToPx()) }
                    .size(pr.width, pr.height)
                    .graphicsLayer {
                        alpha = c
                        translationY = (1f - c) * 24.dp.toPx()
                        rotationY = (tilt?.x ?: 0f) * 6f
                        rotationX = -(tilt?.y ?: 0f) * 6f
                        cameraDistance = 18f * density.density
                    }
                    .padding(22.dp),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text("MapLedger · ${report.periodText}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("${report.persona.badge}", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(report.persona.tagline, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        report.metrics.take(3).forEach { m ->
                            Column {
                                Text(m.value, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(m.label, color = Color.White.copy(alpha = 0.75f), fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "${report.stops.size} 个足迹点 · ${report.categories.firstOrNull()?.label ?: ""}",
                        color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp,
                    )
                }
            }
            // actions
            Row(
                Modifier
                    .offset { IntOffset(0, (pr.bottom + 18.dp).roundToPx()) }
                    .fillMaxWidth()
                    .graphicsLayer { alpha = c },
                horizontalArrangement = Arrangement.Center,
            ) {
                PillButton("分享海报", filled = true) { onShare() }
                Spacer(Modifier.width(14.dp))
                PillButton("收起", filled = false) { closing = true }
            }
        }
    }
}

@Composable
private fun PillButton(text: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (filled) Color.White else Color.White.copy(alpha = 0.16f))
            .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 11.dp),
    ) {
        Text(text, color = if (filled) Color(0xFF111111) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

private data class DpRect(val left: androidx.compose.ui.unit.Dp, val top: androidx.compose.ui.unit.Dp, val width: androidx.compose.ui.unit.Dp, val height: androidx.compose.ui.unit.Dp) {
    val bottom get() = top + height
}

private fun posterRect(size: Size, density: Float): Rect {
    val w = size.width * 0.84f
    val h = min(w * 1.42f, size.height * 0.68f)
    val left = (size.width - w) / 2f
    val top = (size.height - h) / 2f - 30f * density
    return Rect(left, top, left + w, top + h)
}

private fun posterRectDp(d: androidx.compose.ui.unit.Density, size: Size): DpRect = with(d) {
    val r = posterRect(size, density)
    DpRect(r.left.toDp(), r.top.toDp(), r.width.toDp(), r.height.toDp())
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun ease(t: Float) = FastOutSlowInEasing.transform(t)
