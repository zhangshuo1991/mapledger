package com.mapledger.app.ui.screens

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
import com.mapledger.app.place.Place
import com.mapledger.app.place.formatDistance
import com.mapledger.app.ui.components.*
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Floating glassmorphic chrome over the map: top bar, center pin, locate button, and collapsible nearby/search sheet. */
@Composable
fun MapChrome(
    nearby: NearbyState,
    searchState: SearchState,
    periodLabel: String,
    monthTotalCents: Long,
    monthlyBudgetCents: Long,
    cameraMoving: Boolean,
    locating: Boolean,
    locationDenied: Boolean,
    storyActive: Boolean,
    visits: (String) -> Int,
    categoryOf: (Place) -> Category,
    pinBusy: Boolean,
    onPlaceClick: (Place) -> Unit,
    onSearchResultClick: (Place) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSearchClear: () -> Unit,
    onPinHere: () -> Unit,
    onLocate: () -> Unit,
    onRetry: () -> Unit,
    onOpenLedger: () -> Unit,
    onOpenStory: () -> Unit,
    onOpenSettings: () -> Unit,
    onPinAnchor: (x: Int, y: Int) -> Unit,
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
    val peekPx = with(density) { 286.dp.toPx() }

    val sheetHidden by remember {
        derivedStateOf {
            sheet.anchors.size >= 4 && sheet.offset >= sheet.anchors[2] + (sheet.anchors[3] - sheet.anchors[2]) * 0.5f
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
        if (size.height > 0) {
            val h = size.height.toFloat()
            LaunchedEffect(size) {
                val expanded = topInset + with(density) { 84.dp.toPx() }
                val hidden = h + with(density) { 48.dp.toPx() }
                sheet.updateAnchors(listOf(expanded, h * 0.40f, h - peekPx, hidden), initialIndex = 2)
                val ay = ((topInset + (h - peekPx)) / 2f).roundToInt()
                onPinAnchor(size.width / 2, ay)
            }
            if (!storyActive) {
                val anchorY = (topInset + (h - peekPx)) / 2f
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

        // Minimalist Glass Top Bar: Left Period/Total Pill, Right AI Story + Settings
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val src = remember { MutableInteractionSource() }
            Column(
                Modifier.pressScale(src, 0.96f)
                    .glassSurface(RoundedCornerShape(22.dp), elevation = 12.dp)
                    .clickable(src, null) { view.hapticTick(haptics); onOpenLedger() }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(periodLabel, style = Type.caption, color = p.text2)
                    Spacer(Modifier.width(8.dp))
                    Text("¥", style = Type.bodyStrong, color = p.text)
                    RollingText(formatMoney(monthTotalCents), Type.bodyStrong.copy(fontFeatureSettings = "tnum"), p.text)
                }
                if (monthlyBudgetCents > 0) {
                    val ratio = (monthTotalCents.toFloat() / monthlyBudgetCents).coerceIn(0f, 1f)
                    val barColor = when {
                        monthTotalCents > monthlyBudgetCents -> p.danger
                        ratio > 0.85f -> Color(0xFFF59E0B)
                        else -> p.accent
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(92.dp).height(3.dp).clip(CircleShape).background(p.surface2)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).clip(CircleShape).background(barColor))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            RoundButton(
                icon = Icons.Rounded.AutoAwesome,
                desc = "轨迹与报告",
                onClick = onOpenStory,
                tint = p.accent,
            )
            Spacer(Modifier.width(10.dp))
            RoundButton(
                icon = Icons.Rounded.Settings,
                desc = "设置",
                onClick = onOpenSettings,
            )
        }

        if (!storyActive) {
            // Locate button rides above the sheet and stays anchored cleanly at bottom-end when hidden.
            val maxLocateY = if (size.height > 0) (size.height - bottomInset - with(density) { 68.dp.toPx() }).roundToInt() else 10_000
            Box(
                Modifier.align(Alignment.TopEnd).padding(end = 16.dp)
                    .offset {
                        val o = sheet.offset
                        val y = if (sheet.anchors.isEmpty()) 10_000 else (o - 62.dp.toPx()).roundToInt().coerceIn(0, maxLocateY)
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
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.AddLocationAlt, null, tint = p.accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("记一笔 · 搜地点", style = Type.bodyStrong, color = p.text)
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
        Modifier.size(46.dp).pressScale(src, 0.9f)
            .glassSurface(CircleShape, elevation = 12.dp)
            .clickable(src, null) { view.hapticTick(haptics); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (spinning) CircularProgressIndicator(Modifier.size(20.dp), color = p.accent, strokeWidth = 2.dp)
        else Icon(icon, desc, tint = tint ?: p.text, modifier = Modifier.size(21.dp))
    }
}

/** The "where" pin. Lifts while the map moves, drops back with a bouncy spring when it settles. */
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
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 5.dp).clip(CircleShape).background(p.text3.copy(alpha = 0.45f)))
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f)
                        .clip(CircleShape)
                        .background(p.surface2.copy(alpha = 0.80f))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, tint = p.text3, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (searchState.query.isEmpty()) {
                            Text("搜地点…", style = Type.body.copy(fontSize = 14.sp), color = p.text3)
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
                        CircularProgressIndicator(Modifier.size(15.dp), color = p.accent, strokeWidth = 2.dp)
                    } else if (searchState.query.isNotEmpty()) {
                        Icon(
                            Icons.Rounded.Close,
                            "清空搜索",
                            tint = p.text2,
                            modifier = Modifier.size(18.dp).clickable {
                                focus.clearFocus()
                                onSearchClear()
                            },
                        )
                    }
                }

                // Compact Pin Here action button
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(p.accent).clickable {
                        view.hapticTick(haptics)
                        onPinHere()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    if (pinBusy) CircularProgressIndicator(Modifier.size(16.dp), color = p.onAccent, strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.AddLocationAlt, "记在图钉处", tint = p.onAccent, modifier = Modifier.size(18.dp))
                }

                // Compact Hide Sheet button
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(p.surface2.copy(alpha = 0.80f)).clickable {
                        view.hapticTick(haptics)
                        focus.clearFocus()
                        onHideSheet()
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起列表", tint = p.text2, modifier = Modifier.size(20.dp))
                }
            }

            val warnText = when {
                searching && searchState.error != null -> searchState.error
                !searching && nearby.error != null -> nearby.error
                !searching && locationDenied -> "未开启定位，可拖动地图或直接搜地点"
                else -> null
            }
            if (warnText != null) {
                Spacer(Modifier.height(6.dp))
                Text(warnText, style = Type.caption, color = p.text2, modifier = Modifier.padding(horizontal = 4.dp))
            }
            Spacer(Modifier.height(10.dp))
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(p.hairline))

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f).imePadding(),
            contentPadding = PaddingValues(bottom = 120.dp),
        ) {
            if (searching) {
                when {
                    searchState.loading && searchState.results.isEmpty() -> items(4, key = { "ssk$it" }) { SkeletonRow(it) }
                    searchState.error != null && searchState.results.isEmpty() -> item(key = "serr") {
                        ErrorRow(searchState.error) { onSearchQueryChange(searchState.query) }
                    }
                    !searchState.loading && searchState.results.isEmpty() -> item(key = "sempty") {
                        EmptySearchRow(searchState.query)
                    }
                    else -> items(searchState.results, key = { "s_${it.id}" }, contentType = { 0 }) { place ->
                        PlaceRow(place, categoryOf(place), visits(place.id), Modifier.animateItem()) {
                            focus.clearFocus()
                            onSearchResultClick(place)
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
            Text(place.name, style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        "来过 $visits 次", style = Type.caption, color = p.accent,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(p.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
        if (place.distanceM > 0) {
            Spacer(Modifier.width(10.dp))
            Text(formatDistance(place.distanceM), style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text3)
        }
    }
}

@Composable
private fun EmptySearchRow(query: String) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.SearchOff, null, tint = p.text3, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(10.dp))
        Text("没找到「${query.trim()}」", style = Type.body, color = p.text2)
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
