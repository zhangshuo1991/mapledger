package com.mapledger.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.StoryUiState
import com.mapledger.app.data.*
import com.mapledger.app.ui.components.*
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val hudTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

/**
 * Pure-local 0ms Footprint Theater drawer & floating Liquid Glass Cinema Dock.
 * Supports AGSL RuntimeShader holographic persona card + gyroscope 3D tilt (API 33+, gradient fallback on 26-32),
 * scope switching (近7天 / 本月 / 全部), and PNG poster sharing.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StoryOverlay(
    state: StoryUiState,
    walkerAvatar: WalkerAvatar,
    onSwitchScope: (FootprintScope) -> Unit,
    onStartSampleWalk: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStep: (Int) -> Unit,
    onJumpToStop: (Int) -> Unit,
    onFitRoute: () -> Unit,
    onOpenPlace: (String) -> Unit,
    onSharePoster: () -> Unit,
    onOpen3D: (() -> Unit)? = null,
    onCycleWalker: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val haptics = LocalHapticsEnabled.current
    val view = LocalView.current
    val density = LocalDensity.current
    val ctx = LocalContext.current

    var fullScreen by remember { mutableStateOf(false) }
    var userExpanded by remember { mutableStateOf(false) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var narrativeRevealed by remember(state.report?.id) { mutableStateOf(false) }

    val rs = state.replay
    val playing = rs?.playing == true
    LaunchedEffect(playing) {
        if (playing) userExpanded = false
    }

    val isCinemaCollapsed = playing && !userExpanded && !fullScreen
    val sheetFraction by animateFloatAsState(
        targetValue = if (fullScreen) 0.90f else 0.54f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f),
        label = "story_height",
    )

    val cardFill = if (p.dark) p.surface.copy(alpha = 0.90f) else p.surface.copy(alpha = 0.92f)
    val cardBorder = if (p.dark) p.glassBorderStart else p.glassBorderEnd

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Bottom,
    ) {
        AnimatedVisibility(
            visible = !fullScreen && rs != null && rs.stops.isNotEmpty() && (rs.playing || rs.showHud),
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
        ) {
            if (rs != null && rs.stops.isNotEmpty()) {
                val stop = rs.stops[rs.currentIndex.coerceIn(rs.stops.indices)]
                LiveTrajectoryHudCard(
                    replay = rs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    onTap = { onOpenPlace(stop.placeId) },
                )
            }
        }

        AnimatedContent(
            targetState = isCinemaCollapsed,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "story_dock_swap",
        ) { collapsed ->
            if (collapsed) {
                CinemaControlDock(
                    walkerAvatar = walkerAvatar,
                    onStep = onStep,
                    onPause = onPause,
                    onCycleWalker = onCycleWalker,
                    onExpandReport = { userExpanded = true },
                    onClose = onClose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(sheetFraction)
                        .glassSurface(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), strong = true, elevation = 24.dp)
                        .clickable(remember { MutableInteractionSource() }, null) {}
                        .navigationBarsPadding(),
                ) {
                // Header
                Column(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { d -> dragDelta += d },
                            onDragStopped = { v ->
                                val threshold = with(density) { 44.dp.toPx() }
                                when {
                                    dragDelta < -threshold || v < -900f -> fullScreen = true
                                    (dragDelta > threshold || v > 900f) && fullScreen -> fullScreen = false
                                    (dragDelta > threshold * 1.6f || v > 1400f) && !fullScreen -> onClose()
                                }
                                dragDelta = 0f
                            },
                        ),
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp, 5.dp).clip(CircleShape).background(p.text3.copy(alpha = 0.45f)))
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Route, null, tint = p.accent, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("足迹剧场", style = Type.headline, color = p.text)
                        state.report?.takeIf { !it.isEmpty }?.let { rep ->
                            Spacer(Modifier.width(8.dp))
                            val p1 = Color(rep.persona.palette.primaryArgb)
                            val p2 = Color(rep.persona.palette.secondaryArgb)
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Brush.horizontalGradient(listOf(p1, p2)))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(rep.persona.rarity.code, style = Type.caption.copy(color = Color.White, fontWeight = FontWeight.Black), maxLines = 1, softWrap = false)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        HeaderRoundBtn(
                            icon = if (fullScreen) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                            desc = if (fullScreen) "半屏显示" else "全屏显示",
                        ) {
                            view.hapticTick(haptics)
                            fullScreen = !fullScreen
                        }
                        Spacer(Modifier.width(6.dp))
                        HeaderRoundBtn(icon = Icons.Rounded.Close, desc = "关闭") {
                            view.hapticTick(haptics)
                            onClose()
                        }
                    }
                }

                // Scope selector or sample exit bar
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    if (state.sampleMode) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.clip(CircleShape).background(p.accent.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Explore, null, tint = p.accent, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("上海示例漫游", style = Type.caption.copy(color = p.accent, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "返回我的足迹",
                                style = Type.caption.copy(color = p.text, fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(p.surface2)
                                    .clickable { view.hapticTick(haptics); onSwitchScope(FootprintScope.MONTH) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    } else {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(p.surface2)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FootprintScope.entries.forEach { sc ->
                                val active = state.scope == sc
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(30.dp)
                                        .clip(CircleShape)
                                        .background(if (active) cardFill else Color.Transparent)
                                        .clickable { view.hapticTick(haptics); onSwitchScope(sc) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        sc.label,
                                        style = Type.caption.copy(
                                            color = if (active) p.text else p.text2,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                if (rs != null && rs.stops.isNotEmpty()) {
                    PinnedReplayBar(
                        replay = rs,
                        walkerAvatar = walkerAvatar,
                        onPlay = { userExpanded = false; onPlay() },
                        onPause = onPause,
                        onStep = onStep,
                        onCycleWalker = onCycleWalker,
                        onFitRoute = onFitRoute,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }

                Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.hairline))

                val report = state.report
                if (report != null) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (report.isEmpty) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(cardFill)
                                    .border(0.85.dp, cardBorder, RoundedCornerShape(22.dp))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(report.persona.badge, style = Type.headline, color = p.text)
                                Text(report.persona.narrative, style = Type.body, color = p.text2)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(p.accent)
                                            .clickable { view.hapticTick(haptics); onStartSampleWalk() }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                    ) {
                                        Text("体验上海示例漫游", style = Type.caption.copy(color = p.onAccent, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                                    }
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(p.surface2)
                                            .clickable {
                                                view.hapticTick(haptics)
                                                if (report.hasOtherScopeData) onSwitchScope(FootprintScope.ALL) else onClose()
                                            }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                    ) {
                                        Text(
                                            if (report.hasOtherScopeData) "查看全部记录" else "去记一笔",
                                            style = Type.caption.copy(color = p.text, fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        } else {
                            HoloPersonaCard(
                                persona = report.persona,
                                periodText = report.periodText,
                                cardBorder = cardBorder,
                                alreadyRevealed = narrativeRevealed,
                                onRevealDone = { narrativeRevealed = true },
                            )

                            // 3-column metrics
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                report.metrics.take(3).forEach { m ->
                                    Column(
                                        Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(cardFill)
                                            .border(0.8.dp, cardBorder, RoundedCornerShape(14.dp))
                                            .padding(horizontal = 10.dp, vertical = 10.dp),
                                    ) {
                                        Text(
                                            m.label,
                                            style = Type.caption,
                                            color = p.text2,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            m.value,
                                            style = Type.bodyStrong.copy(fontSize = 14.sp, fontFeatureSettings = "tnum"),
                                            color = p.text,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }

                            // Category bar
                            if (report.categories.isNotEmpty()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(cardFill)
                                        .border(0.8.dp, cardBorder, RoundedCornerShape(18.dp))
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        report.categories.forEach { share ->
                                            Box(
                                                Modifier
                                                    .weight(share.percent.toFloat().coerceAtLeast(1f))
                                                    .fillMaxHeight()
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(share.category.color),
                                            )
                                        }
                                    }
                                    FlowRow(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        report.categories.take(4).forEach { share ->
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(7.dp).clip(CircleShape).background(share.category.color))
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    "${share.label} ${share.percent}%",
                                                    style = Type.caption.copy(fontFeatureSettings = "tnum"),
                                                    color = p.text2,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Text("消费时间轴", style = Type.caption.copy(fontWeight = FontWeight.SemiBold), color = p.text2)

                            report.timeline.forEach { entry ->
                                val isActive = rs != null && rs.stops.getOrNull(rs.currentIndex)?.placeId == entry.placeId
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(cardFill)
                                        .border(
                                            if (isActive) 1.4.dp else 0.8.dp,
                                            if (isActive) p.accent.copy(alpha = 0.72f) else cardBorder,
                                            RoundedCornerShape(16.dp),
                                        )
                                        .clickable {
                                            view.hapticTick(haptics)
                                            if (entry.replayStopIndex != null) onJumpToStop(entry.replayStopIndex)
                                            else onOpenPlace(entry.placeId)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CategoryBadge(entry.category, 36.dp, 18.dp, filled = isActive)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("${entry.index}. ${entry.placeName}", style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(entry.subtitle, style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (entry.note.isNotBlank()) {
                                            Text("“${entry.note}”", style = Type.editorialQuote, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        entry.badge,
                                        style = Type.caption.copy(color = if (isActive) p.onAccent else p.accent, fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isActive) p.accent else p.accent.copy(alpha = 0.14f))
                                            .padding(horizontal = 7.dp, vertical = 3.dp),
                                    )
                                }
                            }

                            // Share poster CTA
                            val p1 = Color(report.persona.palette.primaryArgb)
                            val p2 = Color(report.persona.palette.secondaryArgb)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clip(CircleShape)
                                    .background(Brush.horizontalGradient(listOf(p1, p2)))
                                    .clickable { view.hapticTick(haptics); onSharePoster() },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.IosShare, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("分享全息人格海报", style = Type.bodyStrong.copy(color = Color.White), maxLines = 1, softWrap = false)
                            }
                            if (onOpen3D != null) {
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(CircleShape)
                                        .background(Brush.horizontalGradient(listOf(Color(0xFF5B6CFF), Color(0xFFB45CFF))))
                                        .clickable { view.hapticTick(haptics); onOpen3D() },
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("查看 3D 足迹月报", style = Type.bodyStrong.copy(color = Color.White), maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun CinemaControlDock(
    walkerAvatar: WalkerAvatar,
    onStep: (Int) -> Unit,
    onPause: () -> Unit,
    onCycleWalker: () -> Unit,
    onExpandReport: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Row(
        modifier
            .glassSurface(CircleShape, strong = true, elevation = 18.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        HeaderRoundBtn(Icons.Rounded.SkipPrevious, "上一站") { view.hapticTick(haptics); onStep(-1) }
        Row(
            Modifier
                .clip(CircleShape)
                .background(p.accent)
                .clickable { view.hapticTick(haptics); onPause() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Pause, null, tint = p.onAccent, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(3.dp))
            Text("暂停", style = Type.caption.copy(color = p.onAccent, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
        HeaderRoundBtn(Icons.Rounded.SkipNext, "下一站") { view.hapticTick(haptics); onStep(1) }
        Spacer(Modifier.weight(1f))
        Text(
            "${walkerAvatar.emoji} ${walkerAvatar.label}",
            style = Type.caption.copy(color = p.text),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(CircleShape)
                .background(p.surface2)
                .clickable { view.hapticTick(haptics); onCycleWalker() }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
        Text(
            "报告",
            style = Type.caption.copy(color = p.accent, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(CircleShape)
                .background(p.accent.copy(alpha = 0.14f))
                .clickable { view.hapticTick(haptics); onExpandReport() }
                .padding(horizontal = 9.dp, vertical = 6.dp),
        )
        HeaderRoundBtn(Icons.Rounded.Close, "关闭") { view.hapticTick(haptics); onClose() }
    }
}

@Composable
private fun HoloPersonaCard(
    persona: ConsumptionPersona,
    periodText: String,
    cardBorder: Color,
    alreadyRevealed: Boolean,
    onRevealDone: () -> Unit,
) {
    val p = LocalPalette.current
    val gyroTilt by rememberGyroTilt()

    val tx = gyroTilt.first.coerceIn(-1f, 1f)
    val ty = gyroTilt.second.coerceIn(-1f, 1f)
    val baseColor = if (p.dark) Color(0xFF211C18) else p.surface.copy(alpha = 0.96f)
    val primary = Color(persona.palette.primaryArgb)
    val secondary = Color(persona.palette.secondaryArgb)
    val badgeTint = Color(persona.palette.badgeTintArgb)

    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                rotationY = tx * 5.5f
                rotationX = ty * -4.5f
                cameraDistance = 12f * density
            }
            .clip(RoundedCornerShape(22.dp))
            .border(1.2.dp, Brush.linearGradient(listOf(cardBorder, primary.copy(alpha = 0.55f), secondary.copy(alpha = 0.45f))), RoundedCornerShape(22.dp)),
    ) {
        HoloCardBackground(
            baseColor = baseColor,
            primaryColor = primary,
            secondaryColor = secondary,
            tiltX = tx,
            tiltY = ty,
            modifier = Modifier.matchParentSize(),
        )
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .weight(1f, fill = false)
                        .clip(CircleShape)
                        .background(badgeTint.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        persona.badge,
                        style = Type.caption.copy(color = badgeTint, fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.clip(CircleShape).background(Brush.horizontalGradient(listOf(primary, secondary))).padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(persona.rarity.code, style = Type.caption.copy(color = Color.White, fontWeight = FontWeight.Black), maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    periodText,
                    style = Type.caption.copy(fontFeatureSettings = "tnum"),
                    color = p.text2,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            Text(persona.tagline, style = Type.headline, color = p.text)
            TypewriterNarrative(persona.narrative, p.text, alreadyRevealed = alreadyRevealed, onDone = onRevealDone)
        }
    }
}

@Composable
private fun TypewriterNarrative(
    fullText: String,
    color: Color,
    alreadyRevealed: Boolean,
    onDone: () -> Unit,
) {
    var shown by remember(fullText) { mutableIntStateOf(if (alreadyRevealed) fullText.length else 0) }
    LaunchedEffect(fullText, alreadyRevealed) {
        if (alreadyRevealed) {
            shown = fullText.length
            return@LaunchedEffect
        }
        shown = 0
        for (i in 1..fullText.length) {
            shown = i
            delay(20)
        }
        onDone()
    }
    Text(
        text = if (shown >= fullText.length) fullText else fullText.take(shown),
        style = Type.body,
        color = color,
        modifier = Modifier.clickable {
            shown = fullText.length
            onDone()
        },
    )
}

@Composable
private fun HeaderRoundBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier.size(30.dp).pressScale(src, 0.9f).clip(CircleShape).background(p.surface2).clickable(src, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = p.text2, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun LiveTrajectoryHudCard(replay: ReplayState, modifier: Modifier, onTap: () -> Unit) {
    val p = LocalPalette.current
    val stop = replay.stops[replay.currentIndex.coerceIn(replay.stops.indices)]
    Row(
        modifier
            .glassSurface(RoundedCornerShape(20.dp), strong = true, elevation = 16.dp)
            .clickable(onClick = onTap)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(stop.category, 34.dp, 17.dp, filled = true)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(stop.displayTitle, style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val tripTag = stop.transitMode?.let { tm ->
                if (stop.tripCode.isBlank()) tm.shortLabel else "${tm.shortLabel} ${stop.tripCode}"
            }
            val subLine = if (tripTag != null) "$tripTag · ${hudTimeFmt.get()!!.format(Date(stop.createdAt))}"
            else "第 ${replay.currentIndex + 1}/${replay.stops.size} 站 · ${hudTimeFmt.get()!!.format(Date(stop.createdAt))}"
            Text(subLine, style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (stop.note.isNotBlank()) {
                Text("“${stop.note}”", style = Type.editorialQuote, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text("¥${formatMoney(stop.amountCents, trimZeros = true)}", style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"), color = p.accent, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun PinnedReplayBar(
    replay: ReplayState,
    walkerAvatar: WalkerAvatar,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStep: (Int) -> Unit,
    onCycleWalker: () -> Unit,
    onFitRoute: () -> Unit,
    modifier: Modifier,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HeaderRoundBtn(Icons.Rounded.SkipPrevious, "上一站") { view.hapticTick(haptics); onStep(-1) }
        Row(
            Modifier
                .weight(1f)
                .height(36.dp)
                .clip(CircleShape)
                .background(p.accent)
                .clickable {
                    view.hapticTick(haptics)
                    if (replay.playing) onPause() else onPlay()
                }
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (replay.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = p.onAccent, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (replay.playing) "暂停" else "播放轨迹", style = Type.caption.copy(color = p.onAccent, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
        HeaderRoundBtn(Icons.Rounded.SkipNext, "下一站") { view.hapticTick(haptics); onStep(1) }
        Text(
            "${walkerAvatar.emoji} ${walkerAvatar.label}",
            style = Type.caption.copy(color = p.text),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(CircleShape)
                .background(p.surface2)
                .clickable { view.hapticTick(haptics); onCycleWalker() }
                .padding(horizontal = 9.dp, vertical = 7.dp),
        )
        Text(
            "全览",
            style = Type.caption.copy(color = p.text, fontWeight = FontWeight.Medium),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(CircleShape)
                .background(p.surface2)
                .clickable { view.hapticTick(haptics); onFitRoute() }
                .padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}
