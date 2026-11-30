package com.mapledger.app.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.SavedEvent
import com.mapledger.app.data.Category
import com.mapledger.app.place.GeoPoint
import com.mapledger.app.ui.components.formatMoney
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Bigger spend → bigger pin and ripple (log scale, ¥1 ≈ 0.85×, ¥10 000 ≈ 1.3×). */
fun spendScale(amountCents: Long): Float {
    val yuan = (amountCents / 100.0).coerceAtLeast(0.0)
    val t = (log10(yuan + 1.0) / 4.0).coerceIn(0.0, 1.0).toFloat()
    return 0.85f + 0.45f * t
}

@Stable
private class CeremonyAnim {
    // Pin
    var pinVisible by mutableStateOf(false)
    var pinY by mutableFloatStateOf(0f)        // px above the ground point (positive = up)
    var squash by mutableFloatStateOf(1f)      // scaleY (scaleX = 1/squash^0.5)
    var sink by mutableFloatStateOf(0f)        // px the tip has pushed into the ground
    var pinAlpha by mutableFloatStateOf(1f)
    var rippleT by mutableFloatStateOf(-1f)    // seconds, < 0 = off
    // Receipt
    var receiptVisible by mutableStateOf(false)
    var reveal by mutableFloatStateOf(0f)      // 0..1 printed fraction
    var fold by mutableFloatStateOf(0f)        // 0..1 → bottom half rotates 0..180°
    var fly by mutableFloatStateOf(0f)         // 0..1 along the arc
    var receiptAlpha by mutableFloatStateOf(1f)
    var slotFlash by mutableFloatStateOf(0f)
}

/**
 * The physical save ceremony played over the map after an expense is saved:
 * 1. (offline) a pin falls from the sky, bounces, sticks into the ground and sends out a ripple;
 * 2. a small receipt prints out of the pin head (escalating haptic ticks per printed line);
 * 3. it folds in half like paper (3D rotationX) and flies along an arc into the bottom ledger;
 * 4. [onLanded] fires so the month total can roll to its new value.
 */
@Composable
fun SaveCeremonyOverlay(
    event: SavedEvent?,
    currencySymbol: String,
    project: (GeoPoint) -> Offset?,
    ledgerTarget: Offset,
    lens: MapLensState?,
    onPinHidden: (placeId: String, hidden: Boolean) -> Unit,
    onLanded: (SavedEvent) -> Unit,
    onFinished: (SavedEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = LocalMotion.current
    val haptix = rememberHaptix(motion.hapticsEnabled)
    val density = LocalDensity.current
    val anim = remember { CeremonyAnim() }
    var ground by remember { mutableStateOf<Offset?>(null) }
    var current by remember { mutableStateOf<SavedEvent?>(null) }
    val landed by rememberUpdatedState(onLanded)
    val finished by rememberUpdatedState(onFinished)
    val hide by rememberUpdatedState(onPinHidden)
    val projectNow by rememberUpdatedState(project)

    LaunchedEffect(event?.nonce) {
        val ev = event ?: return@LaunchedEffect
        current = ev
        val scale = spendScale(ev.amountCents)
        val pxPerDp = density.density
        val usePin = !ev.isOnline && ev.point != null && !ev.isEdit
        anim.receiptVisible = false; anim.reveal = 0f; anim.fold = 0f; anim.fly = 0f; anim.receiptAlpha = 1f
        anim.rippleT = -1f; anim.sink = 0f; anim.squash = 1f; anim.pinAlpha = 1f; anim.slotFlash = 0f
        try {
            if (usePin) {
                // Let the camera settle on the place first.
                mDelay(380)
                val g = ev.point?.let { projectNow(it) }
                ground = g
                if (g != null) {
                    hide(ev.placeId, true)
                    anim.pinVisible = true
                    // --- physics drop: y'' = -g, restitution on impact ---
                    var y = g.y + 120f * pxPerDp            // start above the top edge
                    var v = 0f
                    val gravity = 5200f * pxPerDp
                    val restitution = 0.38f
                    var bounces = 0
                    val tScale = motionScale()
                    var last = withFrameNanos { it }
                    while (true) {
                        val now = withFrameNanos { it }
                        val dt = ((now - last) / 1e9f / tScale).coerceIn(0f, 1f / 30f)
                        last = now
                        v -= gravity * dt
                        y += v * dt
                        if (y <= 0f) {
                            y = 0f
                            val impactSpeed = abs(v)
                            val strength = (impactSpeed / (1600f * pxPerDp)).coerceIn(0.15f, 1f)
                            if (bounces == 0) {
                                anim.rippleT = 0f
                                lens?.startRipple(g, scale, now)
                            }
                            haptix.impact(strength * (if (bounces == 0) 1f else 0.6f))
                            launch {
                                val s = Animatable(1f - 0.32f * strength)
                                anim.squash = s.value
                                s.animateTo(1f, spring(dampingRatio = 0.32f, stiffness = 900f)) { anim.squash = value }
                            }
                            bounces++
                            v = impactSpeed * restitution
                            if (bounces >= 3 || v < 260f * pxPerDp) break
                        }
                        anim.pinY = y
                    }
                    anim.pinY = 0f
                    // stick in: the tip pushes into the ground
                    launch {
                        val sk = Animatable(0f)
                        sk.animateTo(3.5f * pxPerDp, tween(160, easing = FastOutSlowInEasing)) { anim.sink = value }
                    }
                    // ripple clock (canvas rings; the lens distortion runs on its own clock)
                    launch {
                        val start = withFrameNanos { it }
                        val rs = motionScale()
                        while (true) {
                            val now = withFrameNanos { it }
                            val t = (now - start) / 1e9f / rs
                            anim.rippleT = t
                            lens?.tick(start + (t * 1e9f).toLong())
                            if (t > MapLensState.RIPPLE_SECONDS) { anim.rippleT = -1f; break }
                        }
                    }
                    mDelay(420)
                }
            }

            // --- receipt prints out of the pin head (or out of a slot at the top for online / unmapped spends) ---
            anim.receiptVisible = true
            val lines = 6
            coroutineScope {
                launch { haptix.escalate(lines, startGapMs = 120L, endImpact = false) }
                val r = Animatable(0f)
                r.animateTo(1f, tween(760, easing = CubicBezierEasing(0.3f, 0f, 0.4f, 1f))) { anim.reveal = value }
            }
            mDelay(260)
            // --- fold in half ---
            val f = Animatable(0f)
            f.animateTo(1f, tween(420, easing = CubicBezierEasing(0.55f, 0f, 0.35f, 1f))) { anim.fold = value }
            haptix.fold()
            mDelay(120)
            // --- fly into the ledger ---
            if (usePin && ground != null) {
                anim.pinAlpha = 1f
                hide(ev.placeId, false)
                launch {
                    val pa = Animatable(1f)
                    pa.animateTo(0f, tween(260)) { anim.pinAlpha = value }
                    anim.pinVisible = false
                }
            }
            val fl = Animatable(0f)
            fl.animateTo(1f, tween(620, easing = CubicBezierEasing(0.45f, 0f, 0.2f, 1f))) { anim.fly = value }
            haptix.impact(0.9f)
            landed(ev)
            launch {
                val sf = Animatable(1f)
                sf.animateTo(0f, tween(520)) { anim.slotFlash = value }
            }
            val ra = Animatable(1f)
            ra.animateTo(0f, tween(140)) { anim.receiptAlpha = value }
            anim.receiptVisible = false
            mDelay(420)
        } finally {
            anim.pinVisible = false
            anim.receiptVisible = false
            if (usePin) hide(ev.placeId, false)
            landed(ev)
            finished(ev)
            current = null
        }
    }

    val ev = current ?: return
    val cat = ev.category
    val scale = spendScale(ev.amountCents)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val g = ground
        val pxPerDp = density.density
        val pinHead = if (g != null && !ev.isOnline) Offset(g.x, g.y - 46f * pxPerDp * scale) else Offset(w / 2f, h * 0.30f)

        // Ripple rings + ground shadow + pin.
        Canvas(Modifier.fillMaxSize()) {
            if (g != null) {
                val rt = anim.rippleT
                if (rt >= 0f) drawGroundRipple(g, rt, scale, cat.color)
                if (anim.pinVisible) {
                    val heightFactor = (anim.pinY / (300f * pxPerDp)).coerceIn(0f, 1f)
                    // contact shadow shrinks while the pin is high in the sky
                    drawOval(
                        Color.Black.copy(alpha = 0.28f * (1f - heightFactor) * anim.pinAlpha),
                        topLeft = Offset(g.x - 12f * pxPerDp * scale * (1f - heightFactor * 0.6f), g.y - 4f * pxPerDp),
                        size = Size(24f * pxPerDp * scale * (1f - heightFactor * 0.6f), 8f * pxPerDp),
                    )
                    drawPinGlyph(
                        tip = Offset(g.x, g.y - anim.pinY + anim.sink),
                        scale = scale,
                        squash = anim.squash,
                        color = cat.color,
                        alpha = anim.pinAlpha,
                    )
                }
            }
            // Ledger slot flash at the landing target.
            if (anim.slotFlash > 0f) {
                val sw = 120f * pxPerDp * (1.3f - 0.3f * anim.slotFlash)
                drawRoundRect(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, cat.color.copy(alpha = 0.85f * anim.slotFlash), Color.Transparent),
                        startX = ledgerTarget.x - sw, endX = ledgerTarget.x + sw,
                    ),
                    topLeft = Offset(ledgerTarget.x - sw, ledgerTarget.y - 3f * pxPerDp),
                    size = Size(sw * 2, 6f * pxPerDp),
                    cornerRadius = CornerRadius(3f * pxPerDp),
                )
            }
        }

        if (anim.receiptVisible) {
            val receiptW = 172.dp
            val receiptH = 214.dp
            val rwPx = receiptW.value * pxPerDp
            val rhPx = receiptH.value * pxPerDp
            // Pins near the top of the screen leave little head-room: shrink the paper so it never prints off-screen.
            val k = ((pinHead.y - 92f * pxPerDp) / rhPx).coerceIn(0.55f, 1f)
            // Printing: the paper rises out of a slot at the pin head; only what is above the slot is visible.
            val revealedPx = rhPx * k * anim.reveal
            val foldedH = rhPx * k / 2f
            val p0 = Offset(pinHead.x, pinHead.y - revealedPx)            // receipt top-left anchor (center x)
            val fly = anim.fly
            val ctrl = Offset((p0.x + ledgerTarget.x) / 2f + (if (p0.x < w / 2) 1f else -1f) * w * 0.22f, (minOf(p0.y, ledgerTarget.y) - 140f * pxPerDp).coerceAtLeast(64f * pxPerDp))
            val endTop = Offset(ledgerTarget.x, ledgerTarget.y - foldedH * 0.18f)
            val u = 1f - fly
            val topCenter = Offset(
                u * u * p0.x + 2 * u * fly * ctrl.x + fly * fly * endTop.x,
                u * u * p0.y + 2 * u * fly * ctrl.y + fly * fly * endTop.y,
            )
            val flyScale = 1f - 0.82f * FastOutSlowInEasing.transform(fly)
            val slotY = pinHead.y
            val clipBottom = if (anim.fold <= 0f && fly <= 0f) slotY else Float.MAX_VALUE

            Box(
                Modifier
                    .offset { IntOffset((topCenter.x - rwPx / 2f).roundToInt(), topCenter.y.roundToInt()) } // scaled about top-centre
                    .size(receiptW, receiptH)
                    .graphicsLayer {
                        alpha = anim.receiptAlpha
                        scaleX = flyScale * k; scaleY = flyScale * k
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        rotationZ = -8f * fly + 4f * anim.fold
                        // Clip to the part above the slot while printing.
                        if (clipBottom != Float.MAX_VALUE) {
                            clip = true
                            shape = SlotClipShape(visibleHeightPx = ((clipBottom - topCenter.y) / k).coerceAtLeast(0f))
                        }
                    }
            ) {
                // Top half (static).
                Box(Modifier.fillMaxWidth().height(receiptH / 2).clipToBounds()) {
                    ReceiptFace(ev, currencySymbol, receiptW, receiptH, cat)
                }
                // Bottom half rotates up around the fold line.
                Box(
                    Modifier
                        .offset(y = receiptH / 2)
                        .fillMaxWidth()
                        .height(receiptH / 2)
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            rotationX = 180f * anim.fold
                            cameraDistance = 14f * density.density
                        }
                        .clipToBounds()
                ) {
                    if (anim.fold < 0.5f) {
                        Box(Modifier.offset(y = -receiptH / 2)) { ReceiptFace(ev, currencySymbol, receiptW, receiptH, cat) }
                        // crease shading deepens as the half lifts
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f * (anim.fold * 2f))))
                    } else {
                        // paper back side (seen after 90°), flipped so it reads correctly
                        Box(
                            Modifier.fillMaxSize().graphicsLayer { rotationX = 180f }
                                .background(Brush.verticalGradient(listOf(Color(0xFFEDE6DA), Color(0xFFF8F4EC))))
                                .drawBehind {
                                    drawLine(cat.color.copy(alpha = 0.5f), Offset(16f, size.height * 0.5f), Offset(size.width - 16f, size.height * 0.5f), strokeWidth = 2f)
                                }
                        )
                    }
                }
            }
        }
    }
}

/** Clips a layer to its top [visibleHeightPx] pixels (the paper above the printer slot). */
private class SlotClipShape(private val visibleHeightPx: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Rectangle(androidx.compose.ui.geometry.Rect(-200f, -2000f, size.width + 200f, visibleHeightPx.coerceAtMost(size.height)))
}

@Composable
private fun ReceiptFace(ev: SavedEvent, currencySymbol: String, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, cat: Category) {
    val ink = Color(0xFF2B2622)
    val time = remember(ev.nonce) { SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date()) }
    Box(
        // Unbounded + top-aligned: each fold half is only h/2 tall, but the face must keep its full size
        // (a plain size() was squeezed to h/2, cutting off the total, barcode and the whole bottom half).
        Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
            .size(w, h)
            .drawBehind { drawReceiptPaper(cat.color) }
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 18.dp)
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).background(cat.color.copy(alpha = 0.16f), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    Icon(cat.icon, null, tint = cat.color, modifier = Modifier.size(12.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("MAPLEDGER · 小票", fontSize = 9.sp, letterSpacing = 1.2.sp, color = ink.copy(alpha = 0.6f), fontFamily = FontFamily.Monospace)
            }
            Text(
                ev.placeName.ifBlank { cat.label }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("${cat.label} · $time", fontSize = 10.sp, color = ink.copy(alpha = 0.55f), fontFamily = FontFamily.Monospace)
            DashedRule(ink)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("合计", fontSize = 10.sp, color = ink.copy(alpha = 0.6f), fontFamily = FontFamily.Monospace)
                Spacer(Modifier.weight(1f))
                Text(currencySymbol, fontSize = 13.sp, color = ink, fontWeight = FontWeight.SemiBold)
                Text(formatMoney(ev.amountCents), fontSize = 24.sp, color = ink, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
            DashedRule(ink)
            Text(if (ev.isEdit) "已更新 · 谢谢惠顾" else "已入账 · 谢谢惠顾", fontSize = 9.sp, color = ink.copy(alpha = 0.5f), fontFamily = FontFamily.Monospace)
            // barcode
            Canvas(Modifier.fillMaxWidth().height(18.dp)) {
                var x = 0f
                var i = (ev.nonce % 997).toInt().let { abs(it) }
                while (x < size.width) {
                    val bw = (1 + (i * 7 + 3) % 3).toFloat() * 1.6f
                    drawRect(ink.copy(alpha = 0.85f), Offset(x, 0f), Size(bw, size.height))
                    x += bw + (1 + (i * 5) % 3) * 1.4f
                    i++
                }
            }
        }
    }
}

@Composable
private fun DashedRule(ink: Color) {
    Canvas(Modifier.fillMaxWidth().height(1.dp)) {
        drawLine(ink.copy(alpha = 0.35f), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
    }
}

private fun DrawScope.drawReceiptPaper(accent: Color) {
    val tooth = 7.dp.toPx()
    val path = Path().apply {
        moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height - tooth)
        var x = size.width; var up = false
        while (x > 0f) { x -= tooth; lineTo(x.coerceAtLeast(0f), if (up) size.height - tooth else size.height); up = !up }
        lineTo(0f, 0f); close()
    }
    // soft drop shadow
    translate(0f, 3.dp.toPx()) { drawPath(path, Color.Black.copy(alpha = 0.18f)) }
    drawPath(path, Brush.verticalGradient(listOf(Color(0xFFFFFDF8), Color(0xFFF4EEE3))))
    drawRect(accent.copy(alpha = 0.9f), size = Size(size.width, 3.dp.toPx()))
}

/** Teardrop map pin with the tip at [tip]. */
fun DrawScope.drawPinGlyph(tip: Offset, scale: Float, squash: Float, color: Color, alpha: Float) {
    val r = 15.dp.toPx() * scale
    val hgt = 46.dp.toPx() * scale
    val sx = 1f / sqrt(squash.coerceAtLeast(0.3f))
    scale(scaleX = sx, scaleY = squash, pivot = tip) {
        val cy = tip.y - hgt + r
        val path = Path().apply {
            moveTo(tip.x, tip.y)
            cubicTo(tip.x - r * 0.35f, tip.y - hgt * 0.35f, tip.x - r, cy + r * 0.55f, tip.x - r, cy)
            arcTo(androidx.compose.ui.geometry.Rect(tip.x - r, cy - r, tip.x + r, cy + r), 180f, 180f, false)
            cubicTo(tip.x + r, cy + r * 0.55f, tip.x + r * 0.35f, tip.y - hgt * 0.35f, tip.x, tip.y)
            close()
        }
        drawPath(path, Brush.verticalGradient(listOf(lerp(color, Color.White, 0.18f), color, lerp(color, Color.Black, 0.25f)), startY = cy - r, endY = tip.y), alpha = alpha)
        drawPath(path, Color.White.copy(alpha = 0.55f * alpha), style = Stroke(1.5.dp.toPx()))
        drawCircle(Color.White.copy(alpha = alpha), r * 0.38f, Offset(tip.x, cy))
        drawCircle(Color.White.copy(alpha = 0.45f * alpha), r * 0.22f, Offset(tip.x - r * 0.45f, cy - r * 0.45f))
    }
}

/** Canvas ripple on the ground plane (ellipses), used on every API level; on 33+ the map lens adds real distortion. */
private fun DrawScope.drawGroundRipple(c: Offset, t: Float, scale: Float, color: Color) {
    val maxR = 96.dp.toPx() * scale * scale
    for (k in 0 until 3) {
        val tt = t - k * 0.22f
        if (tt <= 0f) continue
        val p = (tt / 1.4f).coerceIn(0f, 1f)
        if (p >= 1f) continue
        val r = maxR * FastOutSlowInEasing.transform(p)
        val a = (1f - p) * 0.75f
        drawOval(
            color.copy(alpha = a * 0.55f),
            topLeft = Offset(c.x - r, c.y - r * 0.42f),
            size = Size(r * 2, r * 0.84f),
            style = Stroke(width = (3.5f - 2f * p).dp.toPx()),
        )
        drawOval(
            Color.White.copy(alpha = a * 0.6f),
            topLeft = Offset(c.x - r * 0.97f, c.y - r * 0.40f),
            size = Size(r * 1.94f, r * 0.80f),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}
