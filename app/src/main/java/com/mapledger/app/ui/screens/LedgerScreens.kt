package com.mapledger.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.data.*
import com.mapledger.app.ui.components.*
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import java.text.SimpleDateFormat
import java.util.*

private val dayFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 EEEE", Locale.CHINA) }
private val timeFmt = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", Locale.CHINA) }
private val dateFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }

private fun dayKey(t: Long): Long = Calendar.getInstance().run {
    timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0); timeInMillis
}

fun relativeDay(t: Long): String {
    val days = ((dayKey(System.currentTimeMillis()) - dayKey(t)) / 86_400_000L).toInt()
    return when (days) { 0 -> "今天"; 1 -> "昨天"; 2 -> "前天"; in 3..6 -> "${days}天前"; else -> dateFmt.get()!!.format(Date(t)) }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    expenses: List<Expense>,
    monthTotalCents: Long,
    dateFilter: DateFilter,
    billingStartDay: Int,
    monthlyBudgetCents: Long,
    onShiftMonth: (Int) -> Unit,
    onSetDateFilter: (DateFilter) -> Unit,
    onBack: () -> Unit,
    onOpenPlace: (String) -> Unit,
    onDelete: (Expense) -> Unit,
    undoGeneration: Int = 0,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    var showRangePicker by remember { mutableStateOf(false) }

    val groups = remember(expenses) { expenses.groupBy { dayKey(it.createdAt) }.toList() }
    val byCat = remember(expenses) {
        expenses.groupBy { Category.of(it.category) }
            .mapValues { (_, v) -> v.sumOf { it.amountCents } }
            .toList()
            .sortedByDescending { it.second }
    }

    AmbientGlassBackground {
        Column(Modifier.fillMaxSize()) {
            GlassTopBar("账本", onBack)
            DateFilterBar(
                dateFilter = dateFilter,
                billingStartDay = billingStartDay,
                onShiftMonth = { d -> view.hapticTick(haptics); onShiftMonth(d) },
                onPickRange = { view.hapticTick(haptics); showRangePicker = true },
                onToggleAll = {
                    view.hapticTick(haptics)
                    if (dateFilter is DateFilter.AllTime) onSetDateFilter(currentBillingMonth(billingStartDay))
                    else onSetDateFilter(DateFilter.AllTime)
                },
            )
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
                item(key = "summary") {
                    SummaryCard(
                        periodTitle = dateFilter.fullTitle(billingStartDay),
                        total = monthTotalCents,
                        monthlyBudgetCents = if (dateFilter is DateFilter.BillingMonth) monthlyBudgetCents else 0L,
                        byCat = byCat,
                    )
                }
                if (expenses.isEmpty()) item(key = "empty") { EmptyLedger(dateFilter) }
                groups.forEach { (day, list) ->
                    stickyHeader(key = "h$day") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(dayFmt.get()!!.format(Date(day)), style = Type.caption, color = p.text2, modifier = Modifier.weight(1f))
                            Text("¥" + formatMoney(list.sumOf { it.amountCents }), style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text2)
                        }
                    }
                    item(key = "g$day") {
                        Column(
                            Modifier.padding(horizontal = 16.dp)
                                .glassSurface(RoundedCornerShape(22.dp), elevation = 8.dp),
                        ) {
                            list.forEachIndexed { i, e ->
                                key(e.id) {
                                    SwipeRow(e, showDivider = i > 0, undoGeneration = undoGeneration, onClick = { onOpenPlace(e.placeId) }, onDelete = { onDelete(e) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRangePicker) {
        val rangeState = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showRangePicker = false },
            confirmButton = {
                TextButton(
                    enabled = rangeState.selectedStartDateMillis != null,
                    onClick = {
                        val sUtc = rangeState.selectedStartDateMillis ?: return@TextButton
                        val eUtc = rangeState.selectedEndDateMillis ?: sUtc
                        val sLocal = utcPickerMillisToLocalDayStart(minOf(sUtc, eUtc))
                        val eLocalExclusive = utcPickerMillisToLocalDayStart(maxOf(sUtc, eUtc)) + 86_400_000L
                        onSetDateFilter(DateFilter.CustomRange(sLocal, eLocalExclusive))
                        showRangePicker = false
                    },
                ) { Text("应用区间") }
            },
            dismissButton = {
                TextButton(onClick = { showRangePicker = false }) { Text("取消") }
            },
        ) {
            DateRangePicker(state = rangeState, modifier = Modifier.height(440.dp))
        }
    }
}

@Composable
private fun DateFilterBar(
    dateFilter: DateFilter,
    billingStartDay: Int,
    onShiftMonth: (Int) -> Unit,
    onPickRange: () -> Unit,
    onToggleAll: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f)
                .glassSurface(CircleShape, elevation = 6.dp)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable { onShiftMonth(-1) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ChevronLeft, "上个月", tint = p.text, modifier = Modifier.size(20.dp)) }
            Text(
                dateFilter.fullTitle(billingStartDay),
                style = Type.bodyStrong.copy(fontSize = 14.sp),
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).wrapContentWidth(Alignment.CenterHorizontally),
            )
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable { onShiftMonth(1) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ChevronRight, "下个月", tint = p.text, modifier = Modifier.size(20.dp)) }
        }

        val isRange = dateFilter is DateFilter.CustomRange
        Row(
            Modifier.glassSurface(
                CircleShape,
                tintOverride = if (isRange) p.accent.copy(alpha = 0.18f) else null,
                elevation = 6.dp,
            )
                .clickable(onClick = onPickRange)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.DateRange, null, tint = if (isRange) p.accent else p.text2, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("区间", style = Type.caption, color = if (isRange) p.accent else p.text)
        }

        val isAll = dateFilter is DateFilter.AllTime
        Text(
            "全部",
            style = Type.caption,
            color = if (isAll) p.onAccent else p.text,
            modifier = Modifier.then(
                if (isAll) Modifier.clip(CircleShape).background(p.accent)
                else Modifier.glassSurface(CircleShape, elevation = 6.dp)
            )
                .clickable(onClick = onToggleAll)
                .padding(horizontal = 13.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun SummaryCard(
    periodTitle: String,
    total: Long,
    monthlyBudgetCents: Long,
    byCat: List<Pair<Category, Long>>,
) {
    val p = LocalPalette.current
    Column(
        Modifier.padding(16.dp).fillMaxWidth()
            .glassSurface(RoundedCornerShape(26.dp), strong = true, elevation = 14.dp)
            .padding(20.dp),
    ) {
        Text("$periodTitle · 支出", style = Type.caption, color = p.text2)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("¥", style = Type.title, color = p.text, modifier = Modifier.padding(bottom = 6.dp, end = 4.dp))
            RollingText(formatMoney(total), Type.hero.copy(fontSize = 38.sp, fontFeatureSettings = "tnum"), p.text)
        }
        if (monthlyBudgetCents > 0) {
            Spacer(Modifier.height(10.dp))
            val ratio = (total.toFloat() / monthlyBudgetCents).coerceIn(0f, 1f)
            val remain = monthlyBudgetCents - total
            val barColor = when {
                remain < 0 -> p.danger
                ratio > 0.85f -> Color(0xFFF59E0B)
                else -> p.accent
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("预算 ¥${formatMoney(monthlyBudgetCents, trimZeros = true)}", style = Type.caption, color = p.text2)
                Text(
                    if (remain >= 0) "剩余 ¥${formatMoney(remain, trimZeros = true)}"
                    else "超支 ¥${formatMoney(-remain, trimZeros = true)}",
                    style = Type.caption,
                    color = barColor,
                )
            }
            Spacer(Modifier.height(5.dp))
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(p.surface2.copy(alpha = 0.8f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(ratio).clip(CircleShape).background(barColor))
            }
        }
        if (byCat.isNotEmpty() && total > 0) {
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                byCat.forEach { (c, v) ->
                    val w by animateFloatAsState(v.toFloat() / total, spring(dampingRatio = 0.8f, stiffness = 200f), label = "w")
                    if (w > 0.001f) Box(Modifier.weight(w).fillMaxHeight().background(c.color))
                }
            }
            Spacer(Modifier.height(12.dp))
            FlowRowLegend(byCat, total)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowLegend(byCat: List<Pair<Category, Long>>, total: Long) {
    val p = LocalPalette.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        byCat.forEach { (c, v) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c.color))
                Spacer(Modifier.width(5.dp))
                Text("${c.label} ${Math.round(v * 100.0 / total)}%", style = Type.caption, color = p.text2)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(e: Expense, showDivider: Boolean, undoGeneration: Int, onClick: () -> Unit, onDelete: () -> Unit) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    var fired by remember(e.id) { mutableStateOf(false) }
    val state = rememberSwipeToDismissBoxState(confirmValueChange = {
        if (it == SwipeToDismissBoxValue.EndToStart) {
            if (!fired) { fired = true; view.hapticConfirm(haptics); onDelete() }
            true
        } else false
    })
    LaunchedEffect(undoGeneration) {
        if (undoGeneration > 0 && state.currentValue != SwipeToDismissBoxValue.Settled) {
            fired = false
            state.reset()
        }
    }
    val isSwiping = state.dismissDirection == SwipeToDismissBoxValue.EndToStart ||
        state.targetValue == SwipeToDismissBoxValue.EndToStart ||
        state.currentValue == SwipeToDismissBoxValue.EndToStart
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            if (isSwiping) {
                Box(Modifier.fillMaxSize().background(p.danger).padding(end = 22.dp), contentAlignment = Alignment.CenterEnd) {
                    Icon(Icons.Rounded.DeleteOutline, "删除", tint = Color.White)
                }
            } else {
                Box(Modifier.fillMaxSize())
            }
        },
    ) {
        Column(Modifier.background(if (isSwiping) p.surface else Color.Transparent)) {
            if (showDivider) Box(Modifier.padding(start = 70.dp).fillMaxWidth().height(0.5.dp).background(p.hairline))
            ExpenseRow(e, onClick)
        }
    }
}

@Composable
private fun ExpenseRow(e: Expense, onClick: () -> Unit, showTime: Boolean = true) {
    val p = LocalPalette.current
    val c = Category.of(e.category)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(c, 40.dp, 19.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val time = timeFmt.get()!!.format(Date(e.createdAt))
            Text(
                if (showTime) e.placeName else "${relativeDay(e.createdAt)} $time",
                style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(if (showTime) "${c.label} · $time" else c.label, style = Type.caption, color = p.text2)
            if (e.note.isNotBlank()) {
                Text(
                    "“${e.note}”",
                    style = Type.caption.copy(fontStyle = FontStyle.Italic),
                    color = p.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text("-" + formatMoney(e.amountCents), style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"), color = p.text)
    }
}

@Composable
private fun EmptyLedger(filter: DateFilter) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(72.dp).glassSurface(CircleShape, tintOverride = p.accent.copy(alpha = 0.14f), elevation = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Map, null, tint = p.accent, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(if (filter is DateFilter.AllTime) "还没有记录" else "这个时段暂无消费", style = Type.headline, color = p.text)
        Spacer(Modifier.height(6.dp))
        Text("回到地图选点记一笔，或切换其他月份", style = Type.caption, color = p.text2)
    }
}

@Composable
fun PlaceDetailScreen(
    summary: PlaceSummary?,
    visits: List<Expense>,
    onBack: () -> Unit,
    onRecord: () -> Unit,
    onShowOnMap: () -> Unit,
) {
    val p = LocalPalette.current
    AmbientGlassBackground {
        if (summary == null) {
            Column(Modifier.fillMaxSize()) { GlassTopBar("", onBack) }
            return@AmbientGlassBackground
        }
        val c = Category.of(summary.category)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item(key = "top") { GlassTopBar("", onBack) }
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                    CategoryBadge(c, 60.dp, 28.dp, filled = true)
                    Spacer(Modifier.height(16.dp))
                    Text(summary.placeName, style = Type.title.copy(fontSize = 26.sp), color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(listOf(c.label, summary.placeType).filter { it.isNotBlank() }.distinct().joinToString(" · "), style = Type.body, color = p.text2)
                }
            }
            item(key = "stats") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat("来过", "${summary.visits}", "次", Modifier.weight(1f))
                        Stat("累计", formatMoney(summary.totalCents, trimZeros = true), "元", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat("平均每次", formatMoney(summary.totalCents / summary.visits.coerceAtLeast(1), trimZeros = true), "元", Modifier.weight(1f))
                        Stat("上次", relativeDay(summary.lastAt), "", Modifier.weight(1f))
                    }
                }
            }
            item(key = "actions") {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("再记一笔", Icons.Rounded.Add, true, Modifier.weight(1f), onRecord)
                    ActionButton("在地图上看", Icons.Rounded.Map, false, Modifier.weight(1f), onShowOnMap)
                }
            }
            item(key = "vh") {
                Text("消费记录", style = Type.caption, color = p.text2, modifier = Modifier.padding(start = 22.dp, top = 24.dp, bottom = 8.dp))
            }
            item(key = "visits") {
                Column(
                    Modifier.padding(horizontal = 16.dp)
                        .glassSurface(RoundedCornerShape(22.dp), elevation = 8.dp),
                ) {
                    visits.forEachIndexed { i, e ->
                        key(e.id) {
                            if (i > 0) Box(Modifier.padding(start = 70.dp).fillMaxWidth().height(0.5.dp).background(p.hairline))
                            ExpenseRow(e, onClick = {}, showTime = false)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, unit: String, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier.glassSurface(RoundedCornerShape(20.dp), elevation = 8.dp).padding(16.dp)) {
        Text(label, style = Type.caption, color = p.text2)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = Type.title.copy(fontFeatureSettings = "tnum"), color = p.text, maxLines = 1)
            if (unit.isNotEmpty()) Text(unit, style = Type.caption, color = p.text2, modifier = Modifier.padding(start = 3.dp, bottom = 3.dp))
        }
    }
}

@Composable
private fun ActionButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Row(
        modifier.height(50.dp).pressScale(src, 0.96f)
            .then(
                if (primary) Modifier.clip(RoundedCornerShape(16.dp)).background(p.accent)
                else Modifier.glassSurface(RoundedCornerShape(16.dp), elevation = 8.dp)
            )
            .clickable(src, null) { view.hapticTick(haptics); onClick() },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (primary) p.onAccent else p.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = Type.bodyStrong, color = if (primary) p.onAccent else p.text)
    }
}
