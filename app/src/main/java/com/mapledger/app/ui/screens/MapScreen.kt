package com.mapledger.app.ui.screens

import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.NearbyState
import com.mapledger.app.SearchState
import com.mapledger.app.data.Category
import com.mapledger.app.data.CurrencyCatalog
import com.mapledger.app.place.Place
import com.mapledger.app.place.formatDistance
import com.mapledger.app.ui.components.*
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class HomeWorld { MAP, ONLINE }

/** Floating glassmorphic chrome over the map: top bar, world switcher, center pin, locate button, and collapsible nearby/search sheet. */
@Composable
fun MapChrome(
    nearby: NearbyState,
    searchState: SearchState,
    periodLabel: String,
    monthTotalCents: Long,
    monthlyBudgetCents: Long,
    primaryCurrency: String = "CNY",
    cameraMoving: Boolean,
    locating: Boolean,
    locationDenied: Boolean,
    storyActive: Boolean,
    homeWorld: HomeWorld,
    pureMapMode: Boolean,
    offlinePinCount: Int,
    visits: (String) -> Int,
    categoryOf: (Place) -> Category,
    pinBusy: Boolean,
    onPlaceClick: (Place) -> Unit,
    onSearchResultClick: (Place) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchClear: () -> Unit,
    onPinHere: () -> Unit,
    onOpenOnlinePicker: () -> Unit,
    onOpenTransitPicker: () -> Unit,
    onCreateCustomPlace: (String) -> Unit,
    onSwitchHomeWorld: (HomeWorld) -> Unit,
    onTogglePureMode: () -> Unit,
    onLocate: () -> Unit,
    onRetry: () -> Unit,
    onOpenLedger: () -> Unit,
    onOpenStory: () -> Unit,
    onOpenSettings: () -> Unit,
    onPinAnchor: (x: Int, y: Int) -> Unit,
    /** Window-space centre of the 本月 total pill (the ledger entry): the save ceremony flies receipts into it. */
    onLedgerAnchor: (androidx.compose.ui.geometry.Offset) -> Unit = {},
) {
    val p = LocalPalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    val sheet = rememberSheetState()
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val insets = WindowInsets.systemBars
    val topInset = insets.getTop(density)
    val bottomInset = insets.getBottom(density)
    val peekPx = with(density) { 218.dp.toPx() }
    val topChromePx = with(density) { 96.dp.toPx() }

    val sheetHidden by remember {
        derivedStateOf {
            sheet.anchors.size >= 4 && sheet.offset >= sheet.anchors[2] + (sheet.anchors[3] - sheet.anchors[2]) * 0.5f
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (size.height > 0) {
            val h = size.height.toFloat()
            LaunchedEffect(size) {
                val expanded = topInset + with(density) { 116.dp.toPx() }
                val hidden = h + with(density) { 48.dp.toPx() }
                sheet.updateAnchors(listOf(expanded, h * 0.42f, h - peekPx, hidden), initialIndex = 2)
                val visibleTop = topInset + topChromePx
                val ay = ((visibleTop + (h - peekPx)) / 2f).roundToInt()
                onPinAnchor(size.width / 2, ay)
            }
            if (!storyActive && homeWorld == HomeWorld.MAP && !pureMapMode) {
                val visibleTop = topInset + topChromePx
                val anchorY = (visibleTop + (h - peekPx)) / 2f
                CenterPin(
                    lifted = cameraMoving,
                    modifier = Modifier.offset { IntOffset(size.width / 2, anchorY.roundToInt()) },
                )
            }
        }

        // Soft top fade so status bar stays legible over map tiles.
        Box(
            Modifier.fillMaxWidth().height(with(density) { topInset.toDp() } + 28.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(p.bg.copy(alpha = 0.70f), p.bg.copy(alpha = 0f))
                    )
                ),
        )

        // Minimalist Glass Top Bar + Centered World Switcher (地图 | 线上)
        Column(
            Modifier.fillMaxWidth().statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    val src = remember { MutableInteractionSource() }
                    Column(
                        Modifier.pressScale(src, 0.96f)
                            .onGloballyPositioned { c ->
                                val tl = c.positionInRoot()
                                onLedgerAnchor(androidx.compose.ui.geometry.Offset(tl.x + c.size.width / 2f, tl.y + c.size.height / 2f))
                            }
                            .glassSurface(RoundedCornerShape(20.dp), elevation = 12.dp)
                            .clickable(src, null) { view.hapticTick(haptics); onOpenLedger() }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                periodLabel,
                                style = Type.caption,
                                color = p.text2,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                CurrencyCatalog.symbolFor(primaryCurrency),
                                style = Type.bodyStrong,
                                color = p.text,
                                maxLines = 1,
                                softWrap = false,
                            )
                            RollingText(formatMoney(monthTotalCents), Type.bodyStrong.copy(fontFeatureSettings = "tnum"), p.text)
                        }
                        if (monthlyBudgetCents > 0) {
                            val ratio = (monthTotalCents.toFloat() / monthlyBudgetCents).coerceIn(0f, 1f)
                            val barColor = when {
                                monthTotalCents > monthlyBudgetCents -> p.danger
                                ratio > 0.85f -> p.warning
                                else -> p.accent
                            }
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.width(84.dp).height(3.dp).clip(CircleShape).background(p.surface2)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).clip(CircleShape).background(barColor))
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                if (homeWorld == HomeWorld.MAP) {
                    val pureSrc = remember { MutableInteractionSource() }
                    Row(
                        Modifier.height(40.dp).pressScale(pureSrc, 0.92f)
                            .then(
                                if (pureMapMode) Modifier.clip(CircleShape).background(p.accent)
                                else Modifier.glassSurface(CircleShape, elevation = 12.dp)
                            )
                            .clickable(pureSrc, null) { view.hapticTick(haptics); onTogglePureMode() }
                            .padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (pureMapMode) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            "足迹模式",
                            tint = if (pureMapMode) p.onAccent else p.text,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "足迹",
                            style = Type.caption,
                            color = if (pureMapMode) p.onAccent else p.text,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                RoundButton(
                    icon = Icons.Rounded.Route,
                    desc = "足迹剧场",
                    onClick = onOpenStory,
                    tint = p.accent,
                )
                Spacer(Modifier.width(8.dp))
                RoundButton(
                    icon = Icons.Rounded.Settings,
                    desc = "设置",
                    onClick = onOpenSettings,
                )
            }

            if (!storyActive) {
                Row(
                    Modifier
                        .height(36.dp)
                        .glassSurface(CircleShape, elevation = 10.dp)
                        .padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    WorldSwitchSegment(
                        icon = Icons.Rounded.Map,
                        label = "地图",
                        active = homeWorld == HomeWorld.MAP,
                        onClick = { view.hapticTick(haptics); onSwitchHomeWorld(HomeWorld.MAP) },
                    )
                    WorldSwitchSegment(
                        icon = Icons.Rounded.Cloud,
                        label = "线上",
                        active = homeWorld == HomeWorld.ONLINE,
                        onClick = { view.hapticTick(haptics); onSwitchHomeWorld(HomeWorld.ONLINE) },
                    )
                }
            }
        }

        if (!storyActive && homeWorld == HomeWorld.MAP) {
            if (pureMapMode) {
                val exitSrc = remember { MutableInteractionSource() }
                Row(
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 22.dp)
                        .glassSurface(CircleShape, strong = true, elevation = 14.dp)
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Visibility, null, tint = p.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "我的足迹 · $offlinePinCount 处",
                        style = Type.bodyStrong,
                        color = p.text,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.heightIn(min = 44.dp)
                            .pressScale(exitSrc, 0.94f)
                            .clip(CircleShape)
                            .clickable(exitSrc, null) { view.hapticTick(haptics); onTogglePureMode() }
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "退出",
                            style = Type.caption,
                            color = p.accent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(p.accent.copy(alpha = 0.14f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            } else {
                // Locate button rides above the sheet and stays anchored cleanly at bottom-end when hidden.
                val maxLocateY = if (size.height > 0) (size.height - bottomInset - with(density) { 64.dp.toPx() }).roundToInt() else 10_000
                Box(
                    Modifier.align(Alignment.TopEnd).padding(end = 16.dp)
                        .offset {
                            val o = sheet.offset
                            val y = if (sheet.anchors.isEmpty()) 10_000 else (o - 54.dp.toPx()).roundToInt().coerceIn(0, maxLocateY)
                            IntOffset(0, y)
                        }
                        .graphicsLayer {
                            val a = sheet.anchors
                            alpha = if (a.size < 3) 1f else ((sheet.offset - a[1]) / (a[2] - a[1])).coerceIn(0f, 1f)
                        },
                ) {
                    RoundButton(
                        icon = if (locationDenied) Icons.Rounded.LocationDisabled else Icons.Rounded.MyLocation,
                        desc = "定位",
                        onClick = onLocate,
                        spinning = locating,
                    )
                }

                NearbySheet(
                    state = sheet,
                    nearby = nearby,
                    searchState = searchState,
                    visits = visits,
                    categoryOf = categoryOf,
                    pinBusy = pinBusy,
                    locationDenied = locationDenied,
                    onPlaceClick = onPlaceClick,
                    onSearchResultClick = onSearchResultClick,
                    onSearchQueryChange = onSearchQueryChange,
                    onSearchClear = onSearchClear,
                    onPinHere = onPinHere,
                    onOpenOnlinePicker = onOpenOnlinePicker,
                    onOpenTransitPicker = onOpenTransitPicker,
                    onCreateCustomPlace = onCreateCustomPlace,
                    onOpenLocationSettings = onLocate,
                    onHideSheet = { scope.launch { sheet.animateToIndex(3) } },
                    onRetry = onRetry,
                )

                // Re-open pill shown when the list is hidden
                AnimatedVisibility(
                    visible = sheetHidden,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp),
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    val reopenSrc = remember { MutableInteractionSource() }
                    Row(
                        Modifier.pressScale(reopenSrc, 0.95f)
                            .glassSurface(CircleShape, strong = true, elevation = 14.dp)
                            .clickable(reopenSrc, null) {
                                view.hapticTick(haptics)
                                scope.launch { sheet.animateToIndex(2) }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AddLocationAlt, null, tint = p.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("记一笔 · 搜地点", style = Type.bodyStrong, color = p.text, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    onClick: () -> Unit,
    spinning: Boolean = false,
    tint: Color? = null,
) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Box(
        Modifier.size(40.dp).pressScale(src, 0.9f)
            .glassSurface(CircleShape, elevation = 12.dp)
            .clickable(src, null) { view.hapticTick(haptics); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (spinning) CircularProgressIndicator(Modifier.size(18.dp), color = p.accent, strokeWidth = 2.dp)
        else Icon(icon, desc, tint = tint ?: p.text, modifier = Modifier.size(19.dp))
    }
}

/** The "where" pin. Lifts while the map moves, drops back with a bouncy spring when it settles. */
@Composable
private fun WorldSwitchSegment(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val bg by animateColorAsState(if (active) p.accent else Color.Transparent, tween(180), label = "worldBg")
    val fg by animateColorAsState(if (active) p.onAccent else p.text2, tween(180), label = "worldFg")
    Row(
        Modifier
            .fillMaxHeight()
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(14.dp))
        Text(label, style = Type.caption, color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun CenterPin(lifted: Boolean, modifier: Modifier) {
    val p = LocalPalette.current
    val lift by animateFloatAsState(
        if (lifted) 1f else 0f,
        if (lifted) spring(dampingRatio = 0.9f, stiffness = 900f) else spring(dampingRatio = 0.42f, stiffness = 520f),
        label = "lift",
    )
    Canvas(modifier.size(1.dp)) {
        val headR = 11.dp.toPx()
        val stem = 14.dp.toPx()
        val up = lift * 14.dp.toPx()
        val sw = (10.dp.toPx()) * (1f - 0.4f * lift)
        drawOval(Color.Black.copy(alpha = 0.22f - 0.1f * lift), topLeft = Offset(-sw / 2, -sw * 0.18f), size = Size(sw, sw * 0.36f))
        val headCy = -stem - headR - up
        drawLine(p.accent, Offset(0f, -up), Offset(0f, headCy), strokeWidth = 2.6.dp.toPx())
        drawCircle(Color.Black.copy(alpha = 0.12f), headR + 1.5.dp.toPx(), Offset(0f, headCy + 1.5.dp.toPx()))
        drawCircle(p.accent, headR, Offset(0f, headCy))
        drawCircle(Color.White, headR * 0.38f, Offset(0f, headCy))
    }
}

@Composable
private fun NearbySheet(
    state: SheetState,
    nearby: NearbyState,
    searchState: SearchState,
    visits: (String) -> Int,
    categoryOf: (Place) -> Category,
    pinBusy: Boolean,
    locationDenied: Boolean,
    onPlaceClick: (Place) -> Unit,
    onSearchResultClick: (Place) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchClear: () -> Unit,
    onPinHere: () -> Unit,
    onOpenOnlinePicker: () -> Unit,
    onOpenTransitPicker: () -> Unit,
    onCreateCustomPlace: (String) -> Unit,
    onOpenLocationSettings: () -> Unit,
    onHideSheet: () -> Unit,
    onRetry: () -> Unit,
) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    val listState = rememberLazyListState()
    LaunchedEffect(nearby.center) { if (searchState.query.isBlank()) listState.scrollToItem(0) }

    val searching = searchState.query.isNotBlank()

    Column(
        Modifier.fillMaxSize()
            .offset { val o = state.offset; IntOffset(0, if (state.anchors.isEmpty()) 10_000 else o.roundToInt()) }
            .glassSurface(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), strong = true, elevation = 24.dp)
            .nestedScroll(state.nestedScroll),
    ) {
        // Minimal header: drag handle + [search pill | pin button | hide button]
        Column(Modifier.fillMaxWidth().sheetDrag(state).padding(horizontal = 16.dp)) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 5.dp).clip(CircleShape).background(p.text3.copy(alpha = 0.45f)))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f)
                        .heightIn(min = 40.dp)
                        .clip(CircleShape)
                        .background(p.surface2.copy(alpha = 0.80f))
                        .padding(start = 12.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = p.text3, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        if (searchState.query.isEmpty()) {
                            Text(
                                "搜地点…",
                                style = Type.body.copy(fontSize = 14.sp),
                                color = p.text3,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchState.query,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = Type.body.copy(fontSize = 14.sp, color = p.text),
                            cursorBrush = SolidColor(p.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                            modifier = Modifier.fillMaxWidth().onFocusChanged { fs ->
                                if (fs.isFocused && state.currentIndex() >= 2) {
                                    scope.launch { state.animateToIndex(1) }
                                }
                            },
                        )
                    }
                    if (searchState.loading) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(15.dp), color = p.accent, strokeWidth = 2.dp)
                        }
                    } else if (searchState.query.isNotEmpty()) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).clickable {
                                focus.clearFocus()
                                onSearchClear()
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "清空搜索", tint = p.text2, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        Spacer(Modifier.width(10.dp))
                    }
                }

                // Pin Here action button (44dp touch target, 36dp visual circle)
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable {
                        view.hapticTick(haptics)
                        onPinHere()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(p.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (pinBusy) CircularProgressIndicator(Modifier.size(16.dp), color = p.onAccent, strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.AddLocationAlt, "记在图钉处", tint = p.onAccent, modifier = Modifier.size(18.dp))
                    }
                }

                // Hide Sheet button (44dp touch target, 36dp visual circle)
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable {
                        view.hapticTick(haptics)
                        focus.clearFocus()
                        onHideSheet()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(36.dp).clip(CircleShape).background(p.surface2.copy(alpha = 0.80f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "收起列表", tint = p.text2, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Online & Transit quick entry pills on dedicated compact row
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.clip(CircleShape)
                        .background(p.accent.copy(alpha = 0.14f))
                        .clickable {
                            view.hapticTick(haptics)
                            focus.clearFocus()
                            onOpenOnlinePicker()
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.ShoppingBag, "线上消费", tint = p.accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("线上", style = Type.caption, color = p.accent, maxLines = 1, softWrap = false)
                }

                Row(
                    Modifier.clip(CircleShape)
                        .background(p.accent.copy(alpha = 0.14f))
                        .clickable {
                            view.hapticTick(haptics)
                            focus.clearFocus()
                            onOpenTransitPicker()
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Flight, "出行票据", tint = p.accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("出行", style = Type.caption, color = p.accent, maxLines = 1, softWrap = false)
                }

                Spacer(Modifier.weight(1f))
                Text(
                    "长按地图可标点",
                    style = Type.caption,
                    color = p.text3,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val warnText = when {
                searching && searchState.error != null && searchState.results.isNotEmpty() -> searchState.error
                !searching && nearby.error != null && nearby.places.isNotEmpty() -> nearby.error
                else -> null
            }
            if (warnText != null) {
                Spacer(Modifier.height(6.dp))
                Text(warnText, style = Type.caption, color = p.text2, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
            } else if (!searching && locationDenied) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(p.accent.copy(alpha = 0.10f))
                        .clickable { view.hapticTick(haptics); onOpenLocationSettings() }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "未开启定位，可拖动地图或直接搜地点",
                        style = Type.caption,
                        color = p.text2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("去开启", style = Type.caption.copy(color = p.accent), maxLines = 1, softWrap = false)
                    Icon(Icons.Rounded.ChevronRight, null, tint = p.accent, modifier = Modifier.size(15.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.hairline))

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f).imePadding(),
            contentPadding = PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 96.dp,
            ),
        ) {
            if (searching) {
                val trimmed = searchState.query.trim()
                when {
                    searchState.loading && searchState.results.isEmpty() -> items(4, key = { "ssk$it" }) { SkeletonRow(it) }
                    searchState.error != null && searchState.results.isEmpty() -> item(key = "serr") {
                        ErrorRow(searchState.error) { onSearchQueryChange(searchState.query) }
                    }
                    else -> {
                        if (!searchState.loading && searchState.results.isEmpty()) {
                            item(key = "sempty") { EmptySearchRow(searchState.query) }
                        } else {
                            items(searchState.results, key = { "s_${it.id}" }, contentType = { 0 }) { place ->
                                PlaceRow(place, categoryOf(place), visits(place.id), Modifier.animateItem()) {
                                    focus.clearFocus()
                                    onSearchResultClick(place)
                                }
                            }
                        }
                        if (trimmed.isNotEmpty()) {
                            item(key = "scustom_create") {
                                CustomCreateRow(trimmed) {
                                    focus.clearFocus()
                                    onCreateCustomPlace(trimmed)
                                }
                            }
                        }
                    }
                }
            } else {
                when {
                    nearby.loading && nearby.places.isEmpty() -> items(6, key = { "sk$it" }) { SkeletonRow(it) }
                    nearby.error != null && nearby.places.isEmpty() -> item(key = "err") { ErrorRow(nearby.error, onRetry) }
                    else -> items(nearby.places, key = { it.id }, contentType = { 0 }) { place ->
                        PlaceRow(place, categoryOf(place), visits(place.id), Modifier.animateItem()) { onPlaceClick(place) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceRow(place: Place, category: Category, visits: Int, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Row(
        modifier.fillMaxWidth().pressScale(src, 0.98f)
            .clickable(src, null) { view.hapticTick(haptics); onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(category)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    place.name,
                    style = Type.bodyStrong,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (place.isOnline) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "线上",
                        style = Type.caption,
                        color = p.accent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                } else if (place.isCustom) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "我的标注",
                        style = Type.caption,
                        color = p.accent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val meta = listOf(category.label, place.typeName, place.address)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(2)
                    .joinToString(" · ")
                Text(
                    meta,
                    style = Type.caption, color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (visits > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (place.isOnline) "下单 $visits 次" else "来过 $visits 次",
                        style = Type.caption,
                        color = p.accent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(p.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
        if (!place.isOnline && place.distanceM > 0) {
            Spacer(Modifier.width(10.dp))
            Text(
                formatDistance(place.distanceM),
                style = Type.caption.copy(fontFeatureSettings = "tnum"),
                color = p.text3,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun CustomCreateRow(name: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { view.hapticTick(haptics); onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.AddLocationAlt, null, tint = p.accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("在地图中心标注「$name」", style = Type.bodyStrong, color = p.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("创建为私人地标，下次自动出现在列表顶部", style = Type.caption, color = p.text2, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = p.text3)
    }
}

@Composable
private fun EmptySearchRow(query: String) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.SearchOff, null, tint = p.text3, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(8.dp))
        Text("地图暂未收录「${query.trim()}」", style = Type.body, color = p.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SkeletonRow(i: Int) {
    val p = LocalPalette.current
    val t = rememberInfiniteTransition(label = "sk")
    val a by t.animateFloat(
        0.45f, 1f,
        infiniteRepeatable(tween(850, delayMillis = i * 60, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "a",
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp).graphicsLayer { alpha = a }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(p.surface2))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth(0.5f + (i % 3) * 0.12f).height(13.dp).clip(RoundedCornerShape(4.dp)).background(p.surface2))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.3f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(p.surface2))
        }
    }
}

@Composable
private fun ErrorRow(msg: String, onRetry: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.WifiOff, null, tint = p.text3, modifier = Modifier.size(32.dp))
        Spacer(Modifier.height(10.dp))
        Text(msg, style = Type.body, color = p.text2)
        Spacer(Modifier.height(14.dp))
        Text(
            "重试", style = Type.bodyStrong, color = p.accent,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(p.accent.copy(alpha = 0.12f))
                .clickable(onClick = onRetry).padding(horizontal = 22.dp, vertical = 9.dp),
        )
    }
}
