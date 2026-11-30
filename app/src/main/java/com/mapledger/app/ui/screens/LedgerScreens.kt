package com.mapledger.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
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

private enum class ChannelFilter(val label: String) {
    ALL("全部"),
    OFFLINE("线下"),
    ONLINE("线上"),
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    expenses: List<Expense>,
    monthTotalCents: Long,
    primaryCurrency: String = "CNY",
    dateFilter: DateFilter,
    billingStartDay: Int,
    monthlyBudgetCents: Long,
    onShiftMonth: (Int) -> Unit,
    onSetDateFilter: (DateFilter) -> Unit,
    onBack: () -> Unit,
    onOpenPlace: (String) -> Unit,
    onManageInstallment: (Expense) -> Unit = {},
    onDelete: (Expense) -> Unit,
    undoGeneration: Int = 0,
    onOpen3D: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    var showRangePicker by remember { mutableStateOf(false) }
    var channelFilter by remember { mutableStateOf(ChannelFilter.ALL) }
    var showCalendar by remember { mutableStateOf(false) }
    var selectedDayStart by remember(dateFilter, billingStartDay) { mutableStateOf<Long?>(null) }

    val channelExpenses = remember(expenses, channelFilter) {
        when (channelFilter) {
            ChannelFilter.ALL -> expenses
            ChannelFilter.OFFLINE -> expenses.filter { !it.isOnline }
            ChannelFilter.ONLINE -> expenses.filter { it.isOnline }
        }
    }
    val filteredExpenses = remember(channelExpenses, selectedDayStart) {
        val dk = selectedDayStart
        if (dk == null) channelExpenses else channelExpenses.filter { dayKey(it.createdAt) == dk }
    }
    val channelTotal = remember(channelExpenses, monthTotalCents, channelFilter) {
        if (channelFilter == ChannelFilter.ALL) monthTotalCents else channelExpenses.sumOf { it.amountCents }
    }
    val dailyTotals = remember(channelExpenses) {
        channelExpenses.groupBy { dayKey(it.createdAt) }.mapValues { (_, list) -> list.sumOf { it.amountCents } }
    }
    val onlineCents = remember(expenses) { expenses.filter { it.isOnline }.sumOf { it.amountCents } }
    val splitCaption = remember(channelFilter, onlineCents, monthTotalCents) {
        if (channelFilter == ChannelFilter.ALL && onlineCents > 0 && monthTotalCents > 0) {
            val onlinePct = Math.round(onlineCents * 100.0 / monthTotalCents).toInt().coerceIn(0, 100)
            "线下 ${100 - onlinePct}% · 线上 ${onlinePct}%"
        } else null
    }

    val groups = remember(filteredExpenses) { filteredExpenses.groupBy { dayKey(it.createdAt) }.toList() }
    val byCat = remember(channelExpenses) {
        channelExpenses.groupBy { Category.of(it.category) }
            .mapValues { (_, v) -> v.sumOf { it.amountCents } }
            .toList()
            .sortedByDescending { it.second }
    }
    val curInfo = CurrencyCatalog.info(primaryCurrency)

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
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChannelFilter.entries.forEach { cf ->
                    val selected = channelFilter == cf
                    Text(
                        cf.label,
                        style = Type.caption,
                        color = if (selected) p.onAccent else p.text2,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .then(
                                if (selected) Modifier.clip(CircleShape).background(p.accent)
                                else Modifier.glassSurface(CircleShape, elevation = 4.dp)
                            )
                            .clickable { view.hapticTick(haptics); channelFilter = cf; selectedDayStart = null }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                if (onOpen3D != null) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        "3D 月报",
                        style = Type.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(Color(0xFF5B6CFF), Color(0xFFB45CFF))))
                            .clickable { view.hapticTick(haptics); onOpen3D() }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 40.dp,
                ),
            ) {
                item(key = "summary") {
                    SummaryCard(
                        periodTitle = dateFilter.fullTitle(billingStartDay),
                        total = channelTotal,
                        primaryCurrency = primaryCurrency,
                        monthlyBudgetCents = if (dateFilter is DateFilter.BillingMonth && channelFilter == ChannelFilter.ALL) monthlyBudgetCents else 0L,
                        splitCaption = splitCaption,
                        byCat = byCat,
                        dateFilter = dateFilter,
                        billingStartDay = billingStartDay,
                        dailyTotals = dailyTotals,
                        showCalendar = showCalendar,
                        selectedDayStart = selectedDayStart,
                        onToggleCalendar = { view.hapticTick(haptics); showCalendar = !showCalendar },
                        onSelectDay = { dk ->
                            view.hapticTick(haptics)
                            selectedDayStart = if (selectedDayStart == dk) null else dk
                        },
                    )
                }
                if (selectedDayStart != null) {
                    item(key = "day_reset") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "已筛选 ${dayFmt.get()!!.format(Date(selectedDayStart!!))}",
                                style = Type.caption,
                                color = p.accent,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "查看全月",
                                style = Type.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = p.accent,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(p.accent.copy(alpha = 0.14f))
                                    .clickable { view.hapticTick(haptics); selectedDayStart = null }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
                if (filteredExpenses.isEmpty()) item(key = "empty") { EmptyLedger(dateFilter, onlineOnly = channelFilter == ChannelFilter.ONLINE) }
                groups.forEach { (day, list) ->
                    stickyHeader(key = "h$day") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                dayFmt.get()!!.format(Date(day)),
                                style = Type.caption,
                                color = p.text2,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${curInfo.symbol}${formatMoney(list.sumOf { it.amountCents })}",
                                style = Type.caption.copy(fontFeatureSettings = "tnum"),
                                color = p.text2,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    item(key = "g$day") {
                        Column(
                            Modifier.padding(horizontal = 16.dp)
                                .glassSurface(RoundedCornerShape(22.dp), elevation = 8.dp),
                        ) {
                            list.forEachIndexed { i, e ->
                                key(e.id) {
                                    SwipeRow(
                                        e = e,
                                        primaryCurrency = primaryCurrency,
                                        showDivider = i > 0,
                                        undoGeneration = undoGeneration,
                                        onClick = { onOpenPlace(e.placeId) },
                                        onManageInstallment = { onManageInstallment(e) },
                                        onDelete = { onDelete(e) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRangePicker) {
        GlassDateRangePickerDialog(
            initialFilter = dateFilter,
            onDismiss = { showRangePicker = false },
            onConfirm = { range ->
                onSetDateFilter(range)
                showRangePicker = false
            },
        )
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
    val canShift = dateFilter !is DateFilter.AllTime
    val barTitle = if (dateFilter is DateFilter.CustomRange) {
        dateFilter.label(billingStartDay)
    } else {
        dateFilter.fullTitle(billingStartDay)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f)
                .glassSurface(CircleShape, elevation = 6.dp)
                .padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).clickable(enabled = canShift) { onShiftMonth(-1) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.ChevronLeft,
                    "上个月",
                    tint = if (canShift) p.text else p.text3.copy(alpha = 0.4f),
                    modifier = Modifier.size(19.dp),
                )
            }
            Text(
                barTitle,
                style = Type.bodyStrong.copy(fontSize = 13.5.sp, fontFeatureSettings = "tnum"),
                color = p.text,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).wrapContentWidth(Alignment.CenterHorizontally),
            )
            Box(
                Modifier.size(34.dp).clip(CircleShape).clickable(enabled = canShift) { onShiftMonth(1) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.ChevronRight,
                    "下个月",
                    tint = if (canShift) p.text else p.text3.copy(alpha = 0.4f),
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        val isRange = dateFilter is DateFilter.CustomRange
        Row(
            Modifier.glassSurface(
                CircleShape,
                tintOverride = if (isRange) p.accent.copy(alpha = 0.18f) else null,
                elevation = 6.dp,
            )
                .clickable(onClick = onPickRange)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.DateRange, null, tint = if (isRange) p.accent else p.text2, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("区间", style = Type.caption, color = if (isRange) p.accent else p.text, maxLines = 1, softWrap = false)
        }

        val isAll = dateFilter is DateFilter.AllTime
        Text(
            "全部",
            style = Type.caption,
            color = if (isAll) p.onAccent else p.text,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.then(
                if (isAll) Modifier.clip(CircleShape).background(p.accent)
                else Modifier.glassSurface(CircleShape, elevation = 6.dp)
            )
                .clickable(onClick = onToggleAll)
                .padding(horizontal = 11.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun SummaryCard(
    periodTitle: String,
    total: Long,
    primaryCurrency: String,
    monthlyBudgetCents: Long,
    splitCaption: String? = null,
    byCat: List<Pair<Category, Long>>,
    dateFilter: DateFilter,
    billingStartDay: Int,
    dailyTotals: Map<Long, Long>,
    showCalendar: Boolean,
    selectedDayStart: Long?,
    onToggleCalendar: () -> Unit,
    onSelectDay: (Long) -> Unit,
) {
    val p = LocalPalette.current
    val curInfo = CurrencyCatalog.info(primaryCurrency)
    Column(
        Modifier.padding(16.dp).fillMaxWidth()
            .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 14.dp)
            .padding(20.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    periodTitle,
                    style = Type.editorialTitle.copy(fontSize = 18.sp),
                    color = p.text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("总支出", style = Type.caption, color = p.text2, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(if (showCalendar) p.accent else p.surface2.copy(alpha = 0.8f))
                    .clickable(onClick = onToggleCalendar)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.CalendarMonth,
                    null,
                    tint = if (showCalendar) p.onAccent else p.text2,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    "消费日历",
                    style = Type.caption.copy(fontSize = 12.sp),
                    color = if (showCalendar) p.onAccent else p.text2,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        EditorialMoneyText(
            cents = total,
            currencySymbol = curInfo.symbol,
            integerStyle = Type.hero.copy(fontSize = 38.sp, fontWeight = FontWeight.Bold),
            color = p.text,
            zeroDecimals = curInfo.zeroDecimals,
        )
        if (splitCaption != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                splitCaption,
                style = Type.caption.copy(fontFeatureSettings = "tnum"),
                color = p.accent,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(p.accent.copy(alpha = 0.12f))
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
        if (monthlyBudgetCents > 0) {
            Spacer(Modifier.height(10.dp))
            val ratio = (total.toFloat() / monthlyBudgetCents).coerceIn(0f, 1f)
            val remain = monthlyBudgetCents - total
            val barColor = when {
                remain < 0 -> p.danger
                ratio > 0.85f -> p.warning
                else -> p.accent
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "预算 ${curInfo.symbol}${formatMoney(monthlyBudgetCents, trimZeros = true)}",
                    style = Type.caption.copy(fontFeatureSettings = "tnum"),
                    color = p.text2,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (remain >= 0) "剩余 ${curInfo.symbol}${formatMoney(remain, trimZeros = true)}"
                    else "超支 ${curInfo.symbol}${formatMoney(-remain, trimZeros = true)}",
                    style = Type.caption.copy(fontFeatureSettings = "tnum"),
                    color = barColor,
                    maxLines = 1,
                    softWrap = false,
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
        AnimatedVisibility(visible = showCalendar) {
            Column(Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(0.6.dp).background(p.hairline))
                Spacer(Modifier.height(12.dp))
                SpendingCalendarHeatmap(
                    dateFilter = dateFilter,
                    billingStartDay = billingStartDay,
                    dailyTotals = dailyTotals,
                    selectedDayStart = selectedDayStart,
                    onSelectDay = onSelectDay,
                )
            }
        }
    }
}

@Composable
private fun SpendingCalendarHeatmap(
    dateFilter: DateFilter,
    billingStartDay: Int,
    dailyTotals: Map<Long, Long>,
    selectedDayStart: Long?,
    onSelectDay: (Long) -> Unit,
) {
    val p = LocalPalette.current
    val resolvedFilter = remember(dateFilter, billingStartDay) {
        when (dateFilter) {
            is DateFilter.BillingMonth -> dateFilter
            else -> currentBillingMonth(billingStartDay)
        }
    }
    val (periodStart, periodEnd) = remember(resolvedFilter, billingStartDay) {
        resolvedFilter.bounds(billingStartDay)
    }
    val daySlots = remember(periodStart, periodEnd) {
        val list = mutableListOf<Pair<Long, Int>>()
        val cal = Calendar.getInstance().apply { timeInMillis = dayKey(periodStart) }
        val limit = dayKey(periodEnd - 1L)
        while (cal.timeInMillis <= limit && list.size < 35) {
            list += cal.timeInMillis to cal.get(Calendar.DAY_OF_MONTH)
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        list
    }
    val leadingBlanks = remember(periodStart) {
        val cal = Calendar.getInstance().apply { timeInMillis = periodStart }
        val dow = cal.get(Calendar.DAY_OF_WEEK) // Sun=1..Sat=7
        (dow + 5) % 7 // Mon=0..Sun=6
    }
    val maxDayCents = remember(dailyTotals) { dailyTotals.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L }
    val cells = remember(leadingBlanks, daySlots) {
        List<Pair<Long, Int>?>(leadingBlanks) { null } + daySlots
    }
    val rows = remember(cells) { cells.chunked(7) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (dateFilter !is DateFilter.BillingMonth) {
            Text(
                "${resolvedFilter.fullTitle(billingStartDay)}消费日历",
                style = Type.caption.copy(fontWeight = FontWeight.Medium),
                color = p.text2,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { wd ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(wd, style = Type.caption.copy(fontSize = 11.sp), color = p.text3)
                }
            }
        }
        rows.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (col in 0 until 7) {
                    val slot = week.getOrNull(col)
                    if (slot == null) {
                        Spacer(Modifier.weight(1f).height(34.dp))
                    } else {
                        val (dk, dayNum) = slot
                        val cents = dailyTotals[dk] ?: 0L
                        val selected = selectedDayStart == dk
                        val intensity = if (cents <= 0L) 0f else (cents.toFloat() / maxDayCents).coerceIn(0.18f, 1f)
                        val fill = when {
                            cents <= 0L -> Color.Transparent
                            intensity > 0.72f -> p.accent.copy(alpha = 0.88f)
                            intensity > 0.42f -> p.accent.copy(alpha = 0.56f)
                            intensity > 0.22f -> p.accent.copy(alpha = 0.34f)
                            else -> p.accent.copy(alpha = 0.18f)
                        }
                        val numColor = when {
                            intensity > 0.72f -> p.onAccent
                            cents > 0L -> p.text
                            else -> p.text3
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(fill)
                                .then(if (selected) Modifier.border(1.5.dp, p.text, RoundedCornerShape(8.dp)) else Modifier)
                                .clickable(enabled = cents > 0L) { onSelectDay(dk) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    dayNum.toString(),
                                    style = Type.caption.copy(fontSize = 11.5.sp, fontWeight = if (cents > 0L) FontWeight.SemiBold else FontWeight.Normal, fontFeatureSettings = "tnum"),
                                    color = numColor,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (cents <= 0L) {
                                    Box(Modifier.size(3.dp).clip(CircleShape).background(p.text3.copy(alpha = 0.25f)))
                                }
                            }
                        }
                    }
                }
            }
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
                Text(
                    "${c.label} ${Math.round(v * 100.0 / total)}%",
                    style = Type.caption.copy(fontFeatureSettings = "tnum"),
                    color = p.text2,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(
    e: Expense,
    primaryCurrency: String,
    showDivider: Boolean,
    undoGeneration: Int,
    onClick: () -> Unit,
    onManageInstallment: () -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    var fired by remember(e.id) { mutableStateOf(false) }
    // The dismiss state is remembered across recompositions, so read the latest callback
    // (and thus the latest Expense) instead of the one captured at first composition;
    // otherwise undo could restore a stale copy after an installment edit.
    val latestOnDelete by rememberUpdatedState(onDelete)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == SwipeToDismissBoxValue.EndToStart) {
                if (!fired) { fired = true; view.hapticConfirm(haptics); latestOnDelete() }
                true
            } else false
        },
        positionalThreshold = { totalDistance -> totalDistance * 0.48f },
    )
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
            ExpenseRow(e, primaryCurrency = primaryCurrency, onClick = onClick, onManageInstallment = onManageInstallment)
        }
    }
}

@Composable
private fun ExpenseRow(
    e: Expense,
    primaryCurrency: String = "CNY",
    onClick: () -> Unit,
    onManageInstallment: () -> Unit = {},
    showTime: Boolean = true,
) {
    val p = LocalPalette.current
    val c = Category.of(e.category)
    val primSym = CurrencyCatalog.symbolFor(primaryCurrency)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(c, 40.dp, 19.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val time = timeFmt.get()!!.format(Date(e.createdAt))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    if (showTime) e.displayPlaceTitle else "${relativeDay(e.createdAt)} $time",
                    style = Type.bodyStrong,
                    color = p.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showTime && e.isOnline) {
                    Text(
                        "线上",
                        style = Type.caption.copy(fontSize = 11.sp),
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
            Text(
                if (showTime) "${c.label} · $time" else c.label,
                style = Type.caption.copy(fontFeatureSettings = "tnum"),
                color = p.text2,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (e.note.isNotBlank()) {
                Text(
                    "“${e.note}”",
                    style = Type.editorialQuote,
                    color = p.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                "-$primSym${formatMoney(e.amountCents)}",
                style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"),
                color = p.text,
                maxLines = 1,
                softWrap = false,
            )
            if (e.isForeignCurrency(primaryCurrency)) {
                Text(
                    CurrencyCatalog.formatOriginal(e.effectiveOriginalCents, e.currencyCode),
                    style = Type.caption.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                    color = p.text3,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (e.isInstallment) {
                Box(
                    Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = 32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onManageInstallment)
                        .padding(top = 2.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Text(
                        "${e.installmentIndex}/${e.installmentTotal}期",
                        style = Type.caption.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                        color = p.accent,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(p.accent.copy(alpha = 0.14f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLedger(filter: DateFilter, onlineOnly: Boolean = false) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(72.dp).glassSurface(CircleShape, tintOverride = p.accent.copy(alpha = 0.14f), elevation = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(if (onlineOnly) Icons.Rounded.ShoppingBag else Icons.Rounded.Map, null, tint = p.accent, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(
            when {
                onlineOnly -> "这个时段暂无线上消费"
                filter is DateFilter.AllTime -> "还没有记录"
                else -> "这个时段暂无消费"
            },
            style = Type.headline,
            color = p.text,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (onlineOnly) "回到首页点「线上」或搜淘宝/京东即可记一笔" else "回到地图选点记一笔，或切换其他月份",
            style = Type.caption,
            color = p.text2,
        )
    }
}

@Composable
fun PlaceDetailScreen(
    summary: PlaceSummary?,
    visits: List<Expense>,
    primaryCurrency: String = "CNY",
    onBack: () -> Unit,
    onRecord: () -> Unit,
    onShowOnMap: () -> Unit,
    onManageInstallment: (Expense) -> Unit = {},
    onEditExpense: (Expense) -> Unit = {},
) {
    val p = LocalPalette.current
    AmbientGlassBackground {
        if (summary == null) {
            Column(Modifier.fillMaxSize()) {
                GlassTopBar("", onBack)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 48.dp)
                        .glassSurface(RoundedCornerShape(24.dp), elevation = 10.dp)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Place, null, tint = p.text3, modifier = Modifier.size(34.dp))
                    Text("暂无该地点记录", style = Type.headline, color = p.text)
                    Text("该地点的消费可能已被删除或尚未保存", style = Type.caption, color = p.text2)
                    Spacer(Modifier.height(4.dp))
                    ActionButton("返回上一页", Icons.AutoMirrored.Rounded.ArrowBack, true, Modifier.fillMaxWidth(), onBack)
                }
            }
            return@AmbientGlassBackground
        }
        val c = Category.of(summary.category)
        val isOnline = summary.isOnline
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 40.dp,
            ),
        ) {
            item(key = "top") { GlassTopBar("", onBack) }
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp)) {
                    CategoryBadge(c, 60.dp, 28.dp, filled = true)
                    Spacer(Modifier.height(16.dp))
                    Text(summary.placeName, style = Type.title.copy(fontSize = 26.sp), color = p.text)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOf(c.label, if (isOnline) OnlineChannels.TYPE_NAME else summary.placeType)
                            .filter { it.isNotBlank() }
                            .distinct()
                            .joinToString(" · "),
                        style = Type.body,
                        color = p.text2,
                    )
                }
            }
            item(key = "stats") {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val curUnit = if (primaryCurrency == "CNY") "元" else primaryCurrency
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat(if (isOnline) "下单" else "来过", "${summary.visits}", "次", Modifier.weight(1f))
                        Stat("累计", formatMoney(summary.totalCents, trimZeros = true), curUnit, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat("平均每次", formatMoney(summary.totalCents / summary.visits.coerceAtLeast(1), trimZeros = true), curUnit, Modifier.weight(1f))
                        Stat("上次", relativeDay(summary.lastAt), "", Modifier.weight(1f))
                    }
                }
            }
            item(key = "actions") {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isOnline) {
                        ActionButton("再记一笔", Icons.Rounded.Add, true, Modifier.fillMaxWidth(), onRecord)
                    } else {
                        ActionButton("再记一笔", Icons.Rounded.Add, true, Modifier.weight(1f), onRecord)
                        ActionButton("在地图上看", Icons.Rounded.Map, false, Modifier.weight(1f), onShowOnMap)
                    }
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
                            ExpenseRow(
                                e = e,
                                primaryCurrency = primaryCurrency,
                                onClick = { if (e.isInstallment) onManageInstallment(e) else onEditExpense(e) },
                                onManageInstallment = { onManageInstallment(e) },
                                showTime = false,
                            )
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
    val valStyle = when {
        value.length >= 10 -> Type.headline.copy(fontSize = 15.5.sp, fontFeatureSettings = "tnum")
        value.length >= 8 -> Type.headline.copy(fontSize = 18.sp, fontFeatureSettings = "tnum")
        else -> Type.title.copy(fontFeatureSettings = "tnum")
    }
    Column(modifier.glassSurface(RoundedCornerShape(20.dp), elevation = 8.dp).padding(16.dp)) {
        Text(label, style = Type.caption, color = p.text2, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = valStyle,
                color = p.text,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (unit.isNotEmpty()) {
                Text(
                    unit,
                    style = Type.caption,
                    color = p.text2,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 3.dp, bottom = 2.dp),
                )
            }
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
        modifier.height(44.dp).pressScale(src, 0.96f)
            .then(
                if (primary) Modifier.clip(RoundedCornerShape(14.dp)).background(p.accent)
                else Modifier.glassSurface(RoundedCornerShape(14.dp), elevation = 8.dp)
            )
            .clickable(src, null) { view.hapticTick(haptics); onClick() }
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (primary) p.onAccent else p.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = Type.bodyStrong, color = if (primary) p.onAccent else p.text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}
