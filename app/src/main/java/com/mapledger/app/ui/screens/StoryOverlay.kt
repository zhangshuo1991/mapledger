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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.StoryUiState
import com.mapledger.app.a2ui.A2uiAction
import com.mapledger.app.a2ui.A2uiSurfaceRenderer
import com.mapledger.app.a2ui.ReplayState
import com.mapledger.app.ui.components.formatMoney
import com.mapledger.app.ui.components.glassSurface
import com.mapledger.app.ui.components.hapticTick
import com.mapledger.app.ui.components.pressScale
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val hudTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

private fun formatElapsed(ms: Long): String = when {
    ms < 1000L -> "${ms}ms"
    else -> String.format(Locale.US, "%.1fs", ms / 1000.0)
}

/**
 * Unified zero-typing glassmorphic 「轨迹与报告」 A2UI drawer supporting:
 * - Half-screen (map + animated trajectory visible) & Full-screen (drag header or tap toggle)
 * - Live load timer + fingerprint cache indicator
 * - Floating live stop HUD pill in half-screen
 */
@Composable
fun StoryOverlay(
    state: StoryUiState,
    onClose: () -> Unit,
    onRefresh: () -> Unit,
    onAction: (A2uiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val haptics = LocalHapticsEnabled.current
    val view = LocalView.current
    val density = LocalDensity.current

    var fullScreen by remember { mutableStateOf(false) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    val sheetFraction by animateFloatAsState(
        targetValue = if (fullScreen) 0.90f else 0.45f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f),
        label = "story_height",
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Bottom,
    ) {
        val rs = state.replay
        AnimatedVisibility(
            visible = !fullScreen && rs != null && rs.stops.isNotEmpty(),
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
        ) {
            if (rs != null && rs.stops.isNotEmpty()) {
                LiveTrajectoryHudCard(
                    replay = rs,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(sheetFraction)
                .glassSurface(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), strong = true, elevation = 24.dp)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding(),
        ) {
            // Draggable header: swipe up -> full screen, swipe down -> half screen / close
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
                        Modifier.size(28.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = p.accent, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("轨迹与报告", style = Type.headline, color = p.text)
                    Spacer(Modifier.width(8.dp))

                    val timingText = when {
                        state.loading -> "加载中 ${String.format(Locale.US, "%.1fs", state.loadingElapsedMs / 1000.0)}"
                        state.fromCache -> "缓存 0ms"
                        state.sampleMode -> "示例 ${formatElapsed(state.lastLoadMs ?: 0L)}"
                        state.isRemote -> "云端 ${formatElapsed(state.lastLoadMs ?: 0L)}"
                        else -> "本地 ${formatElapsed(state.lastLoadMs ?: 0L)}"
                    }
                    Text(
                        timingText,
                        style = Type.caption.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                        color = p.accent,
                        modifier = Modifier.clip(CircleShape).background(p.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    SmallHeaderIcon(
                        icon = if (fullScreen) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                        desc = if (fullScreen) "半屏" else "全屏",
                    ) {
                        view.hapticTick(haptics)
                        fullScreen = !fullScreen
                    }
                    Spacer(Modifier.width(6.dp))
                    SmallHeaderIcon(Icons.Rounded.Refresh, "重新生成") {
                        view.hapticTick(haptics)
                        onRefresh()
                    }
                    Spacer(Modifier.width(6.dp))
                    SmallHeaderIcon(Icons.Rounded.Close, "关闭") {
                        view.hapticTick(haptics)
                        onClose()
                    }
                }
            }

            if (rs != null && rs.stops.isNotEmpty()) {
                PinnedReplayBar(
                    replay = rs,
                    onAction = onAction,
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                val scroll = rememberScrollState()
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    if (state.loading) {
                        Row(
                            Modifier.fillMaxWidth().padding(28.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = p.accent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "加载中 ${String.format(Locale.US, "%.1fs", state.loadingElapsedMs / 1000.0)}",
                                style = Type.body.copy(fontFeatureSettings = "tnum"),
                                color = p.text2,
                            )
                        }
                    } else {
                        state.surface?.let { surf ->
                            AnimatedContent(
                                targetState = surf,
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                label = "a2ui_surface",
                            ) { target ->
                                A2uiSurfaceRenderer(
                                    surface = target,
                                    replayState = state.replay,
                                    onAction = onAction,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}

@Composable
private fun SmallHeaderIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(p.surface2.copy(alpha = 0.72f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = p.text2, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun LiveTrajectoryHudCard(
    replay: ReplayState,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val stop = replay.stops.getOrNull(replay.currentIndex) ?: return
    val progressRatio = ((replay.currentIndex + 1f) / replay.stops.size.coerceAtLeast(1)).coerceIn(0f, 1f)

    AnimatedContent(
        targetState = replay.currentIndex to stop,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "hud_stop",
    ) { (idx, s) ->
        Column(
            modifier = modifier
                .glassSurface(RoundedCornerShape(22.dp), strong = true, elevation = 16.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(s.category.color),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${idx + 1}", style = Type.caption.copy(fontSize = 12.sp), color = Color.White)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.placeName, style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${hudTimeFmt.get()!!.format(Date(s.createdAt))} · ${s.category.label}",
                        style = Type.caption,
                        color = p.text2,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        "¥${formatMoney(s.amountCents, trimZeros = true)}",
                        style = Type.headline.copy(fontFeatureSettings = "tnum"),
                        color = p.accent,
                    )
                    Text(
                        "${idx + 1} / ${replay.stops.size}",
                        style = Type.caption.copy(fontSize = 11.sp),
                        color = p.text3,
                    )
                }
            }
            if (s.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "“${s.note}”",
                    style = Type.caption.copy(fontStyle = FontStyle.Italic),
                    color = p.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(p.surface2)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progressRatio).clip(CircleShape).background(p.accent))
            }
        }
    }
}

@Composable
private fun PinnedReplayBar(
    replay: ReplayState,
    onAction: (A2uiAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val playSrc = remember { MutableInteractionSource() }
        Row(
            Modifier.pressScale(playSrc, 0.94f)
                .clip(CircleShape)
                .background(p.accent)
                .clickable(playSrc, null) {
                    view.hapticTick(haptics)
                    onAction(A2uiAction(if (replay.playing) "replay.pause" else "replay.play"))
                }
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (replay.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                null,
                tint = p.onAccent,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(if (replay.playing) "暂停" else "播放轨迹", style = Type.caption.copy(fontSize = 13.sp), color = p.onAccent)
        }

        ReplayChipButton(Icons.Rounded.SkipPrevious, "上一站") {
            view.hapticTick(haptics)
            onAction(A2uiAction("replay.step", mapOf("delta" to -1)))
        }
        ReplayChipButton(Icons.Rounded.SkipNext, "下一站") {
            view.hapticTick(haptics)
            onAction(A2uiAction("replay.step", mapOf("delta" to 1)))
        }
        ReplayChipButton(Icons.Rounded.Replay, "重播") {
            view.hapticTick(haptics)
            onAction(A2uiAction("replay.restart"))
        }
        Spacer(Modifier.weight(1f))
        Text(
            "全景",
            style = Type.caption,
            color = p.text,
            modifier = Modifier.clip(CircleShape).background(p.surface2.copy(alpha = 0.85f))
                .clickable { view.hapticTick(haptics); onAction(A2uiAction("map.fitRoute")) }
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun ReplayChipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(p.surface2.copy(alpha = 0.85f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, desc, tint = p.text, modifier = Modifier.size(18.dp))
    }
}
