package com.mapledger.app.a2ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.data.Category
import com.mapledger.app.ui.components.CategoryBadge
import com.mapledger.app.ui.components.formatMoney
import com.mapledger.app.ui.components.glassSurface
import com.mapledger.app.ui.components.hapticTick
import com.mapledger.app.ui.components.pressScale
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type

/**
 * Native Jetpack Compose Glassmorphic renderer for the A2UI `mapledger.spatial.v1` catalog.
 * Only registered component types are rendered (preserving A2UI's client trust boundary).
 */
@Composable
fun A2uiSurfaceRenderer(
    surface: A2uiSurfaceState,
    replayState: ReplayState?,
    onAction: (A2uiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        RenderComponent(
            componentId = surface.rootId,
            surface = surface,
            replayState = replayState,
            onAction = onAction,
            depth = 0,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RenderComponent(
    componentId: String,
    surface: A2uiSurfaceState,
    replayState: ReplayState?,
    onAction: (A2uiAction) -> Unit,
    depth: Int,
) {
    if (depth > 12) return
    val c = surface.components[componentId] ?: return
    val p = LocalPalette.current
    val haptics = LocalHapticsEnabled.current
    val dm = surface.dataModel

    when (c.type) {
        "Column" -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                c.children.forEach { childId ->
                    RenderComponent(childId, surface, replayState, onAction, depth + 1)
                }
            }
        }
        "Row" -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                c.children.forEach { childId ->
                    RenderComponent(childId, surface, replayState, onAction, depth + 1)
                }
            }
        }
        "ActionRow" -> {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                c.children.forEach { childId ->
                    RenderComponent(childId, surface, replayState, onAction, depth + 1)
                }
            }
        }
        "Card" -> {
            Column(
                Modifier.fillMaxWidth()
                    .glassSurface(RoundedCornerShape(22.dp), elevation = 8.dp)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                c.children.forEach { childId ->
                    RenderComponent(childId, surface, replayState, onAction, depth + 1)
                }
            }
        }
        "ReportHero" -> {
            val badge = A2uiParser.resolveString(c.props["badge"], dm)
            val title = A2uiParser.resolveString(c.props["title"], dm)
            val period = A2uiParser.resolveString(c.props["period"], dm)
            val narrative = A2uiParser.resolveString(c.props["narrative"], dm)
            Column(
                Modifier.fillMaxWidth()
                    .glassSurface(
                        RoundedCornerShape(24.dp),
                        tintOverride = p.accent.copy(alpha = if (p.dark) 0.16f else 0.08f),
                        elevation = 10.dp,
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (badge.isNotEmpty()) {
                        Text(
                            badge,
                            style = Type.caption.copy(fontSize = 11.sp),
                            color = p.onAccent,
                            modifier = Modifier.clip(CircleShape).background(p.accent).padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                    if (period.isNotEmpty()) {
                        Text(period, style = Type.caption, color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (title.isNotEmpty()) {
                    Text(title, style = Type.title.copy(fontSize = 20.sp), color = p.text)
                }
                if (narrative.isNotEmpty()) {
                    Text(
                        narrative,
                        style = Type.body.copy(fontSize = 14.sp, lineHeight = 21.sp),
                        color = p.text2,
                    )
                }
            }
        }
        "CategoryBar" -> {
            val rawItems = (c.props["items"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
            val parsed = rawItems.mapNotNull { m ->
                val catName = m["category"] as? String
                val cat = Category.entries.firstOrNull { it.name == catName || it.label == catName } ?: Category.OTHER
                val label = A2uiParser.resolveString(m["label"], dm).ifBlank { cat.label }
                val pct = (m["percent"] as? Number)?.toFloat() ?: 0f
                val amount = A2uiParser.resolveString(m["amount"], dm)
                if (pct <= 0f) null else Triple(cat, label, pct to amount)
            }
            if (parsed.isNotEmpty()) {
                val totalPct = parsed.sumOf { it.third.first.toDouble() }.toFloat().coerceAtLeast(1f)
                Column(
                    Modifier.fillMaxWidth()
                        .glassSurface(RoundedCornerShape(20.dp), elevation = 6.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("消费结构", style = Type.caption, color = p.text2)
                    Row(
                        Modifier.fillMaxWidth().height(10.dp).clip(CircleShape),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        parsed.forEach { (cat, _, pair) ->
                            val w by animateFloatAsState(
                                (pair.first / totalPct).coerceAtLeast(0.02f),
                                spring(dampingRatio = 0.8f, stiffness = 220f),
                                label = "catw",
                            )
                            Box(Modifier.weight(w).fillMaxHeight().background(cat.color))
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        parsed.forEach { (cat, label, pair) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(cat.color))
                                Spacer(Modifier.width(5.dp))
                                val amt = pair.second
                                val txt = if (amt.isNotBlank()) "$label ${pair.first.toInt()}% ($amt)" else "$label ${pair.first.toInt()}%"
                                Text(txt, style = Type.caption, color = p.text2)
                            }
                        }
                    }
                }
            }
        }
        "InsightCard" -> {
            val title = A2uiParser.resolveString(c.props["title"], dm)
            val body = A2uiParser.resolveString(c.props["body"], dm)
            val tone = c.props["tone"] as? String ?: "neutral"
            val accentBg = if (tone == "accent") p.accent.copy(alpha = if (p.dark) 0.14f else 0.08f) else null
            Row(
                Modifier.fillMaxWidth()
                    .glassSurface(RoundedCornerShape(18.dp), tintOverride = accentBg, elevation = 5.dp)
                    .padding(13.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier.size(30.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = p.accent, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (title.isNotEmpty()) Text(title, style = Type.bodyStrong.copy(fontSize = 14.sp), color = p.text)
                    if (body.isNotEmpty()) Text(body, style = Type.caption.copy(lineHeight = 18.sp), color = p.text2)
                }
            }
        }
        "Text" -> {
            val txt = A2uiParser.resolveString(c.props["text"], dm)
            val variant = c.props["variant"] as? String ?: "body"
            val style = when (variant) {
                "h1" -> Type.title
                "h2" -> Type.headline
                "h3" -> Type.bodyStrong
                "caption" -> Type.caption
                "quote" -> Type.caption.copy(fontStyle = FontStyle.Italic)
                else -> Type.body.copy(fontSize = 14.sp)
            }
            val color = when (variant) {
                "caption", "quote" -> p.text2
                else -> p.text
            }
            if (txt.isNotEmpty()) Text(txt, style = style, color = color)
        }
        "Chip", "Badge" -> {
            val label = A2uiParser.resolveString(c.props["label"] ?: c.props["text"], dm)
            val tone = c.props["tone"] as? String ?: "neutral"
            val bg = if (tone == "accent") p.accent.copy(alpha = 0.14f) else p.surface2.copy(alpha = 0.7f)
            val fg = if (tone == "accent") p.accent else p.text2
            if (label.isNotEmpty()) {
                Text(
                    label,
                    style = Type.caption,
                    color = fg,
                    modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        "Divider" -> {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.hairline))
        }
        "Button" -> {
            val label = A2uiParser.resolveString(c.props["label"] ?: c.props["text"], dm)
            val primary = c.props["primary"] as? Boolean ?: false
            val view = LocalView.current
            val src = remember(c.id) { MutableInteractionSource() }
            Row(
                Modifier.pressScale(src, 0.94f)
                    .clip(CircleShape)
                    .then(
                        if (primary) Modifier.background(p.accent)
                        else Modifier.glassSurface(CircleShape, elevation = 0.dp)
                    )
                    .clickable(src, null) {
                        view.hapticTick(haptics)
                        c.action?.let(onAction)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = Type.caption.copy(fontSize = 13.sp), color = if (primary) p.onAccent else p.text)
            }
        }
        "MetricRow" -> {
            val items = (c.props["items"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
            if (items.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.take(3).forEach { item ->
                        val label = A2uiParser.resolveString(item["label"], dm)
                        val value = A2uiParser.resolveString(item["value"], dm)
                        Column(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(p.surface2.copy(alpha = 0.60f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(label, style = Type.caption.copy(fontSize = 11.sp), color = p.text2, maxLines = 1)
                            Spacer(Modifier.height(2.dp))
                            Text(value, style = Type.bodyStrong.copy(fontSize = 14.sp, fontFeatureSettings = "tnum"), color = p.text, maxLines = 1)
                        }
                    }
                }
            }
        }
        "PlaceCard" -> {
            val placeId = c.props["placeId"] as? String ?: ""
            val title = A2uiParser.resolveString(c.props["title"], dm)
            val subtitle = A2uiParser.resolveString(c.props["subtitle"], dm)
            val note = A2uiParser.resolveString(c.props["note"], dm)
            val badge = A2uiParser.resolveString(c.props["badge"], dm)
            val catName = c.props["category"] as? String
            val cat = Category.entries.firstOrNull { it.name == catName || it.label == catName } ?: Category.OTHER
            val isActive = replayState?.stops?.getOrNull(replayState.currentIndex)?.placeId == placeId
            val view = LocalView.current
            val src = remember(c.id) { MutableInteractionSource() }
            Row(
                Modifier.fillMaxWidth()
                    .pressScale(src, 0.98f)
                    .glassSurface(
                        shape = RoundedCornerShape(18.dp),
                        tintOverride = if (isActive) p.accent.copy(alpha = if (p.dark) 0.22f else 0.14f) else null,
                        elevation = 4.dp,
                    )
                    .clickable(src, null) {
                        view.hapticTick(haptics)
                        c.action?.let(onAction)
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CategoryBadge(cat, size = 36.dp, iconSize = 18.dp, filled = isActive)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = Type.bodyStrong.copy(fontSize = 14.sp), color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotEmpty()) {
                        Text(subtitle, style = Type.caption, color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (note.isNotEmpty()) {
                        Text("“$note”", style = Type.caption.copy(fontStyle = FontStyle.Italic), color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (badge.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        badge,
                        style = Type.caption.copy(fontSize = 11.sp),
                        color = if (isActive) p.onAccent else p.accent,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (isActive) p.accent else p.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
        "ReplayControls" -> {
            val rs = replayState ?: return
            if (rs.stops.isEmpty()) return
            val active = rs.stops.getOrNull(rs.currentIndex)
            val view = LocalView.current
            Column(
                Modifier.fillMaxWidth()
                    .glassSurface(RoundedCornerShape(20.dp), tintOverride = p.accent.copy(alpha = if (p.dark) 0.18f else 0.10f), elevation = 6.dp)
                    .padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            active?.placeName ?: "准备漫游",
                            style = Type.bodyStrong,
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val info = active?.let {
                            "第 ${rs.currentIndex + 1}/${rs.stops.size} 站 · ¥${formatMoney(it.amountCents, trimZeros = true)}${if (it.note.isNotBlank()) " · ${it.note}" else ""}"
                        }.orEmpty()
                        Text(info, style = Type.caption, color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    SmallGlassIconButton(Icons.Rounded.SkipPrevious, "上一站") {
                        view.hapticTick(haptics)
                        onAction(A2uiAction("replay.step", mapOf("delta" to -1)))
                    }
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(p.accent).clickable {
                            view.hapticTick(haptics)
                            onAction(A2uiAction(if (rs.playing) "replay.pause" else "replay.play"))
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (rs.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            if (rs.playing) "暂停" else "播放",
                            tint = p.onAccent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    SmallGlassIconButton(Icons.Rounded.SkipNext, "下一站") {
                        view.hapticTick(haptics)
                        onAction(A2uiAction("replay.step", mapOf("delta" to 1)))
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallGlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(p.surface2.copy(alpha = 0.8f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = p.text, modifier = Modifier.size(18.dp))
    }
}
