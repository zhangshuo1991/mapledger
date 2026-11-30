package com.mapledger.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.data.Category
import com.mapledger.app.data.PlaceSummary
import com.mapledger.app.ui.components.formatMoney
import com.mapledger.app.ui.components.glassSurface
import com.mapledger.app.ui.components.hapticTick
import com.mapledger.app.ui.components.pressScale
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Brand tint per preset online channel, falling back to the expense category color. */
fun onlineChannelColor(placeId: String, category: Category): Color = when (placeId) {
    "online:taobao" -> Color(0xFFFF6A00)
    "online:jd" -> Color(0xFFE1251B)
    "online:pdd" -> Color(0xFFE02E24)
    "online:meituan" -> Color(0xFFF59E0B)
    "online:eleme" -> Color(0xFF0097FF)
    "online:douyin" -> Color(0xFF6366F1)
    "online:hema" -> Color(0xFF06B6D4)
    "online:didi" -> Color(0xFFF97316)
    "online:appstore" -> Color(0xFF2563EB)
    "online:utility" -> Color(0xFF10B981)
    else -> category.color
}

private class BubbleBody(
    val placeId: String,
    var name: String,
    var category: Category,
    var totalCents: Long,
    var visits: Int,
    var color: Color,
    var radius: Float,
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    val phase: Float,
)

/**
 * Interactive 2D-physics bubble cloud for online expenses:
 * proportional platform orbs with breathing float, hold-to-drag, flick momentum,
 * elastic circle-circle & wall collision with haptic ticks, and tap-to-open-detail.
 */
@Composable
fun OnlineBubbleCloud(
    summaries: List<PlaceSummary>,
    periodLabel: String,
    onOpenPlace: (String) -> Unit,
    onAddOnline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val density = LocalDensity.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    val insets = WindowInsets.systemBars

    val onlineItems = remember(summaries) {
        summaries.filter { it.isOnline && it.totalCents > 0 }.sortedByDescending { it.totalCents }
    }
    val totalOnlineCents = remember(onlineItems) { onlineItems.sumOf { it.totalCents } }
    val totalOnlineVisits = remember(onlineItems) { onlineItems.sumOf { it.visits } }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val bodies = remember { mutableStateListOf<BubbleBody>() }
    var draggedId by remember { mutableStateOf<String?>(null) }
    var frameTick by remember { mutableIntStateOf(0) }

    val topSafePx = insets.getTop(density) + with(density) { 128.dp.toPx() }
    val bottomSafePx = insets.getBottom(density) + with(density) { 96.dp.toPx() }
    val wallPadPx = with(density) { 14.dp.toPx() }
    val minGapPx = with(density) { 8.dp.toPx() }

    // Synchronize physics bodies with online summaries while preserving live positions.
    LaunchedEffect(onlineItems, canvasSize) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0) return@LaunchedEffect
        val w = canvasSize.width.toFloat()
        val h = canvasSize.height.toFloat()
        val cx = w * 0.5f
        val cy = ((topSafePx + (h - bottomSafePx)) * 0.5f).coerceIn(topSafePx + 60f, (h - bottomSafePx - 60f).coerceAtLeast(topSafePx + 60f))
        val maxCents = onlineItems.maxOfOrNull { it.totalCents }?.coerceAtLeast(1L) ?: 1L
        val existingById = bodies.associateBy { it.placeId }

        val minR = with(density) { 46.dp.toPx() }
        val maxR = with(density) { 84.dp.toPx() }
        val singleR = with(density) { 78.dp.toPx() }

        val updated = onlineItems.mapIndexed { idx, s ->
            val cat = Category.of(s.category)
            val color = onlineChannelColor(s.placeId, cat)
            val ratio = sqrt(s.totalCents.toFloat() / maxCents.toFloat()).coerceIn(0f, 1f)
            val r = if (onlineItems.size == 1) singleR else minR + (maxR - minR) * ratio
            val prev = existingById[s.placeId]
            if (prev != null) {
                prev.name = s.placeName
                prev.category = cat
                prev.totalCents = s.totalCents
                prev.visits = s.visits
                prev.color = color
                prev.radius = r
                prev
            } else {
                val angle = idx * 2.39996f
                val ringDist = if (idx == 0) 0f else with(density) { (44f + idx * 22f).dp.toPx() }
                BubbleBody(
                    placeId = s.placeId,
                    name = s.placeName,
                    category = cat,
                    totalCents = s.totalCents,
                    visits = s.visits,
                    color = color,
                    radius = r,
                    x = (cx + cos(angle) * ringDist).coerceIn(wallPadPx + r, (w - wallPadPx - r).coerceAtLeast(wallPadPx + r)),
                    y = (cy + sin(angle) * ringDist).coerceIn(topSafePx + r, (h - bottomSafePx - r).coerceAtLeast(topSafePx + r)),
                    vx = cos(angle + 1.1f) * 28f,
                    vy = sin(angle + 1.1f) * 28f,
                    phase = idx * 1.17f,
                )
            }
        }
        bodies.clear()
        bodies.addAll(updated)
        frameTick++
    }

    // 60fps elastic collision & gentle breathing physics loop
    LaunchedEffect(canvasSize, onlineItems.size) {
        if (canvasSize.width <= 0 || canvasSize.height <= 0 || onlineItems.isEmpty()) return@LaunchedEffect
        var lastNs = 0L
        var elapsedSec = 0f
        var lastHapticNs = 0L

        while (true) {
            withFrameNanos { now ->
                if (lastNs == 0L) {
                    lastNs = now
                    return@withFrameNanos
                }
                val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                lastNs = now
                elapsedSec += dt

                val w = canvasSize.width.toFloat()
                val h = canvasSize.height.toFloat()
                val leftBound = wallPadPx
                val rightBound = (w - wallPadPx).coerceAtLeast(leftBound + 40f)
                val topBound = topSafePx
                val bottomBound = (h - bottomSafePx).coerceAtLeast(topBound + 80f)
                val cx = (leftBound + rightBound) * 0.5f
                val cy = (topBound + bottomBound) * 0.5f

                val damp = 0.965f.pow(dt * 60f)
                for (b in bodies) {
                    if (b.placeId == draggedId) continue
                    val pullX = (cx - b.x) * 1.15f
                    val pullY = (cy - b.y) * 1.15f
                    val floatX = cos(elapsedSec * 1.15f + b.phase) * 28f
                    val floatY = sin(elapsedSec * 0.92f + b.phase * 1.3f) * 28f
                    b.vx = (b.vx + (pullX + floatX) * dt) * damp
                    b.vy = (b.vy + (pullY + floatY) * dt) * damp
                    b.x += b.vx * dt
                    b.y += b.vy * dt
                }

                // Circle-circle elastic collision + positional separation
                for (i in 0 until bodies.size) {
                    val a = bodies[i]
                    for (j in i + 1 until bodies.size) {
                        val b = bodies[j]
                        var dx = b.x - a.x
                        var dy = b.y - a.y
                        var dist = hypot(dx, dy)
                        val minDist = a.radius + b.radius + minGapPx
                        if (dist < minDist) {
                            if (dist < 0.001f) {
                                dx = 1f
                                dy = 0f
                                dist = 1f
                            }
                            val nx = dx / dist
                            val ny = dy / dist
                            val overlap = minDist - dist

                            val aFixed = a.placeId == draggedId
                            val bFixed = b.placeId == draggedId
                            val invMassA = if (aFixed) 0f else 1f / (a.radius * a.radius)
                            val invMassB = if (bFixed) 0f else 1f / (b.radius * b.radius)
                            val invSum = invMassA + invMassB
                            if (invSum > 0f) {
                                a.x -= nx * overlap * (invMassA / invSum)
                                a.y -= ny * overlap * (invMassA / invSum)
                                b.x += nx * overlap * (invMassB / invSum)
                                b.y += ny * overlap * (invMassB / invSum)

                                val rvx = b.vx - a.vx
                                val rvy = b.vy - a.vy
                                val velAlongNormal = rvx * nx + rvy * ny
                                if (velAlongNormal < 0f) {
                                    val restitution = 0.78f
                                    val impulse = -(1f + restitution) * velAlongNormal / invSum
                                    if (!aFixed) {
                                        a.vx -= impulse * invMassA * nx
                                        a.vy -= impulse * invMassA * ny
                                    }
                                    if (!bFixed) {
                                        b.vx += impulse * invMassB * nx
                                        b.vy += impulse * invMassB * ny
                                    }
                                    if (-velAlongNormal > 240f && now - lastHapticNs > 75_000_000L) {
                                        lastHapticNs = now
                                        view.hapticTick(haptics)
                                    }
                                }
                            }
                        }
                    }
                }

                // Wall collisions
                for (b in bodies) {
                    val minX = leftBound + b.radius
                    val maxX = (rightBound - b.radius).coerceAtLeast(minX)
                    val minY = topBound + b.radius
                    val maxY = (bottomBound - b.radius).coerceAtLeast(minY)
                    if (b.x < minX) {
                        b.x = minX
                        if (b.vx < 0f) b.vx = -b.vx * 0.72f
                    } else if (b.x > maxX) {
                        b.x = maxX
                        if (b.vx > 0f) b.vx = -b.vx * 0.72f
                    }
                    if (b.y < minY) {
                        b.y = minY
                        if (b.vy < 0f) b.vy = -b.vy * 0.72f
                    } else if (b.y > maxY) {
                        b.y = maxY
                        if (b.vy > 0f) b.vy = -b.vy * 0.72f
                    }
                }

                frameTick++
            }
        }
    }

    val topColorA = onlineItems.getOrNull(0)?.let { onlineChannelColor(it.placeId, Category.of(it.category)) } ?: p.accent
    val topColorB = onlineItems.getOrNull(1)?.let { onlineChannelColor(it.placeId, Category.of(it.category)) } ?: Color(0xFF06B6D4)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(p.bg)
            .onSizeChanged { canvasSize = it },
    ) {
        // Atmospheric ambient radial backdrop
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(topColorA.copy(alpha = if (p.dark) 0.18f else 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.22f, size.height * 0.28f),
                    radius = size.width * 0.78f,
                ),
                radius = size.width * 0.78f,
                center = Offset(size.width * 0.22f, size.height * 0.28f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(topColorB.copy(alpha = if (p.dark) 0.16f else 0.11f), Color.Transparent),
                    center = Offset(size.width * 0.80f, size.height * 0.70f),
                    radius = size.width * 0.75f,
                ),
                radius = size.width * 0.75f,
                center = Offset(size.width * 0.80f, size.height * 0.70f),
            )
        }

        if (onlineItems.isEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(p.accent.copy(alpha = 0.26f), p.accent.copy(alpha = 0.08f)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.CloudQueue, null, tint = p.accent, modifier = Modifier.size(40.dp))
                }
                Text("还没有线上消费记录", style = Type.headline, color = p.text)
                Text(
                    "淘宝、京东、外卖与会员订阅会在这里聚成可以拨弄的漂浮泡泡",
                    style = Type.caption,
                    color = p.text2,
                    textAlign = TextAlign.Center,
                )
                val addEmptySrc = remember { MutableInteractionSource() }
                Row(
                    Modifier
                        .padding(top = 6.dp)
                        .pressScale(addEmptySrc, 0.95f)
                        .clip(CircleShape)
                        .background(p.accent)
                        .clickable(addEmptySrc, null) { view.hapticTick(haptics); onAddOnline() }
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Add, null, tint = p.onAccent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("记一笔线上消费", style = Type.bodyStrong, color = p.onAccent, maxLines = 1, softWrap = false)
                }
            }
        } else {
            // Subtle total summary pill directly beneath the top bar + world switch
            Text(
                "$periodLabel 线上 · ¥${formatMoney(totalOnlineCents, trimZeros = true)} · $totalOnlineVisits 笔",
                style = Type.caption.copy(fontFeatureSettings = "tnum"),
                color = p.text2,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 104.dp, start = 16.dp, end = 16.dp)
                    .clip(CircleShape)
                    .background(p.surface2.copy(alpha = 0.70f))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            )

            // Interactive physics touch field
            val itemKeys = remember(onlineItems) { onlineItems.map { it.placeId } }
            val tapThresholdPx = with(density) { 10.dp.toPx() }
            val minVelClamp = 1450f

            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(itemKeys) {
                        while (true) {
                            awaitPointerEventScope {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val hit = bodies.lastOrNull { b ->
                                    hypot(down.position.x - b.x, down.position.y - b.y) <= b.radius
                                }
                                if (hit == null) {
                                    do {
                                        val ev = awaitPointerEvent()
                                    } while (ev.changes.any { it.pressed })
                                    return@awaitPointerEventScope
                                }

                                draggedId = hit.placeId
                                view.hapticTick(haptics)
                                val startPos = down.position
                                var lastPos = down.position
                                var lastTimeMs = down.uptimeMillis
                                var trackedVx = 0f
                                var trackedVy = 0f
                                var movedFar = false
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                                    if (change == null || !change.pressed) {
                                        break
                                    }
                                    change.consume()
                                    val pos = change.position
                                    if (hypot(pos.x - startPos.x, pos.y - startPos.y) > tapThresholdPx) {
                                        movedFar = true
                                    }
                                    val minX = wallPadPx + hit.radius
                                    val maxX = (w - wallPadPx - hit.radius).coerceAtLeast(minX)
                                    val minY = topSafePx + hit.radius
                                    val maxY = (h - bottomSafePx - hit.radius).coerceAtLeast(minY)
                                    val clampedX = pos.x.coerceIn(minX, maxX)
                                    val clampedY = pos.y.coerceIn(minY, maxY)

                                    val dtSec = ((change.uptimeMillis - lastTimeMs) / 1000f).coerceAtLeast(0.008f)
                                    val instVx = ((clampedX - hit.x) / dtSec).coerceIn(-minVelClamp, minVelClamp)
                                    val instVy = ((clampedY - hit.y) / dtSec).coerceIn(-minVelClamp, minVelClamp)
                                    trackedVx = trackedVx * 0.45f + instVx * 0.55f
                                    trackedVy = trackedVy * 0.45f + instVy * 0.55f

                                    hit.x = clampedX
                                    hit.y = clampedY
                                    hit.vx = trackedVx * 0.55f
                                    hit.vy = trackedVy * 0.55f

                                    lastPos = pos
                                    lastTimeMs = change.uptimeMillis
                                    frameTick++
                                }

                                draggedId = null
                                if (!movedFar && hypot(lastPos.x - startPos.x, lastPos.y - startPos.y) <= tapThresholdPx) {
                                    view.hapticTick(haptics)
                                    onOpenPlace(hit.placeId)
                                } else {
                                    hit.vx = trackedVx
                                    hit.vy = trackedVy
                                }
                            }
                        }
                    },
            ) {
                for (b in bodies) {
                    val diameterDp = with(density) { (b.radius * 2f).toDp() }
                    val isDragging = draggedId == b.placeId
                    val showCount = b.radius >= with(density) { 60.dp.toPx() }
                    val showTiny = b.radius < with(density) { 52.dp.toPx() }

                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                // Read frameTick inside graphicsLayer so transforms update cleanly every frame.
                                @Suppress("UNUSED_VARIABLE")
                                val tick = frameTick
                                translationX = b.x - b.radius
                                translationY = b.y - b.radius
                                val s = if (isDragging) 1.07f else 1f
                                scaleX = s
                                scaleY = s
                            }
                            .size(diameterDp)
                            .drawBehind {
                                val r = size.minDimension * 0.5f
                                val center = Offset(r, r)
                                drawCircle(
                                    color = b.color.copy(alpha = if (isDragging) 0.24f else 0.14f),
                                    radius = r * 1.10f,
                                    center = Offset(r, r + 6f),
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            b.color.copy(alpha = if (p.dark) 0.78f else 0.80f),
                                            b.color.copy(alpha = if (p.dark) 0.94f else 0.95f),
                                        ),
                                        center = Offset(r * 0.68f, r * 0.62f),
                                        radius = r * 1.32f,
                                    ),
                                    radius = r,
                                    center = center,
                                )
                                // Specular glass sheen on upper-left quadrant
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(Color.White.copy(alpha = 0.24f), Color.Transparent),
                                        center = Offset(r * 0.64f, r * 0.54f),
                                        radius = r * 0.68f,
                                    ),
                                    radius = r * 0.94f,
                                    center = center,
                                )
                                drawCircle(
                                    brush = Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0.60f),
                                            b.color.copy(alpha = 0.45f),
                                        ),
                                    ),
                                    radius = r - 1f,
                                    center = center,
                                    style = Stroke(width = if (isDragging) 2.2.dp.toPx() else 1.2.dp.toPx()),
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val labelShadow = Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset(0f, 1.5f), blurRadius = 4f)
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                b.category.icon,
                                null,
                                tint = Color.White.copy(alpha = 0.95f),
                                modifier = Modifier.size(if (showTiny) 16.dp else 20.dp),
                            )
                            Text(
                                b.name,
                                style = Type.caption.copy(
                                    fontSize = if (showTiny) 11.sp else 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    shadow = labelShadow,
                                ),
                                color = Color.White,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "¥${formatMoney(b.totalCents, trimZeros = true)}",
                                style = Type.caption.copy(
                                    fontSize = if (showTiny) 11.sp else 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                    shadow = labelShadow,
                                ),
                                color = Color.White.copy(alpha = 0.96f),
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (showCount) {
                                Text(
                                    "${b.visits} 笔",
                                    style = Type.caption.copy(fontSize = 10.sp, fontFeatureSettings = "tnum", shadow = labelShadow),
                                    color = Color.White.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            // Bottom floating CTA
            val ctaSrc = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 22.dp)
                    .pressScale(ctaSrc, 0.95f)
                    .glassSurface(CircleShape, strong = true, elevation = 14.dp)
                    .clickable(ctaSrc, null) { view.hapticTick(haptics); onAddOnline() }
                    .padding(horizontal = 18.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Add, null, tint = p.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("记一笔线上", style = Type.bodyStrong, color = p.text, maxLines = 1, softWrap = false)
            }
        }
    }
}
