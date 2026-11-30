package com.mapledger.app.ui.components

import java.util.Locale

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mapledger.app.data.DateFilter
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.abs

private val WEEKDAY_LABELS = listOf("一", "二", "三", "四", "五", "六", "日")

private fun localDayStartMillis(year: Int, month: Int, day: Int): Long =
    Calendar.getInstance().apply {
        set(year, month, day, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

private fun normalizeLocalDayStart(millis: Long): Long =
    Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

private fun addDaysLocal(dayStartMillis: Long, days: Int): Long =
    Calendar.getInstance().apply {
        timeInMillis = dayStartMillis
        add(Calendar.DAY_OF_MONTH, days)
    }.timeInMillis

private fun daysInMonthOf(year: Int, month: Int): Int =
    Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month)
        set(Calendar.DAY_OF_MONTH, 1)
    }.getActualMaximum(Calendar.DAY_OF_MONTH)

private fun firstDayMondayOffset(year: Int, month: Int): Int {
    val dow = Calendar.getInstance().apply {
        set(year, month, 1, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.get(Calendar.DAY_OF_WEEK)
    return (dow + 5) % 7
}

private fun stepMonth(year: Int, month: Int, delta: Int): Pair<Int, Int> {
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month)
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, delta)
    }
    return cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH)
}

@Composable
fun GlassDateTimePickerDialog(
    initialMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val p = LocalPalette.current
    val haptics = LocalHapticsEnabled.current
    val view = LocalView.current

    val initCal = remember(initialMillis) {
        Calendar.getInstance().apply { timeInMillis = initialMillis }
    }
    var selYear by remember { mutableIntStateOf(initCal.get(Calendar.YEAR)) }
    var selMonth by remember { mutableIntStateOf(initCal.get(Calendar.MONTH)) }
    var selDay by remember { mutableIntStateOf(initCal.get(Calendar.DAY_OF_MONTH)) }
    var selHour by remember { mutableIntStateOf(initCal.get(Calendar.HOUR_OF_DAY)) }
    var selMinute by remember { mutableIntStateOf(initCal.get(Calendar.MINUTE)) }
    var selSecond by remember { mutableIntStateOf(initCal.get(Calendar.SECOND)) }

    var viewYear by remember { mutableIntStateOf(initCal.get(Calendar.YEAR)) }
    var viewMonth by remember { mutableIntStateOf(initCal.get(Calendar.MONTH)) }

    val todayMillis = remember { normalizeLocalDayStart(System.currentTimeMillis()) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 390.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 22.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("选择消费时间", style = Type.caption, color = p.text3)
                Text(
                    text = String.format(
                        Locale.US, "%d年%d月%d日  %02d:%02d:%02d",
                        selYear,
                        selMonth + 1,
                        selDay,
                        selHour,
                        selMinute,
                        selSecond,
                    ),
                    style = Type.headline.copy(fontFeatureSettings = "tnum"),
                    color = p.text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickPill("此刻") {
                    view.hapticTick(haptics)
                    val now = Calendar.getInstance()
                    selYear = now.get(Calendar.YEAR)
                    selMonth = now.get(Calendar.MONTH)
                    selDay = now.get(Calendar.DAY_OF_MONTH)
                    selHour = now.get(Calendar.HOUR_OF_DAY)
                    selMinute = now.get(Calendar.MINUTE)
                    selSecond = now.get(Calendar.SECOND)
                    viewYear = selYear
                    viewMonth = selMonth
                }
                listOf("今天" to 0, "昨天" to -1, "前天" to -2).forEach { (label, offset) ->
                    val targetDay = remember(todayMillis, offset) { addDaysLocal(todayMillis, offset) }
                    val selectedDayMillis = localDayStartMillis(selYear, selMonth, selDay)
                    QuickPill(label, selected = selectedDayMillis == targetDay) {
                        view.hapticTick(haptics)
                        val cal = Calendar.getInstance().apply { timeInMillis = targetDay }
                        selYear = cal.get(Calendar.YEAR)
                        selMonth = cal.get(Calendar.MONTH)
                        selDay = cal.get(Calendar.DAY_OF_MONTH)
                        viewYear = selYear
                        viewMonth = selMonth
                    }
                }
            }

            MonthHeader(
                year = viewYear,
                month = viewMonth,
                onPrev = {
                    view.hapticTick(haptics)
                    val (y, m) = stepMonth(viewYear, viewMonth, -1)
                    viewYear = y; viewMonth = m
                },
                onNext = {
                    view.hapticTick(haptics)
                    val (y, m) = stepMonth(viewYear, viewMonth, 1)
                    viewYear = y; viewMonth = m
                },
            )

            SingleDateGrid(
                viewYear = viewYear,
                viewMonth = viewMonth,
                selectedDayMillis = localDayStartMillis(selYear, selMonth, selDay),
                todayMillis = todayMillis,
                onSelectDay = { day ->
                    view.hapticTick(haptics)
                    selYear = viewYear
                    selMonth = viewMonth
                    selDay = day
                },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(p.surface2.copy(alpha = 0.65f))
                    .border(0.75.dp, p.hairline, RoundedCornerShape(18.dp))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WheelNumberPicker(
                    count = 24,
                    value = selHour,
                    unit = "时",
                    modifier = Modifier.weight(1f),
                    onValueChange = { selHour = it },
                )
                TimeColon()
                WheelNumberPicker(
                    count = 60,
                    value = selMinute,
                    unit = "分",
                    modifier = Modifier.weight(1f),
                    onValueChange = { selMinute = it },
                )
                TimeColon()
                WheelNumberPicker(
                    count = 60,
                    value = selSecond,
                    unit = "秒",
                    modifier = Modifier.weight(1f),
                    onValueChange = { selSecond = it },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("取消", color = p.text2, style = Type.bodyStrong)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(p.accent)
                        .clickable {
                            view.hapticTick(haptics)
                            val maxDay = daysInMonthOf(selYear, selMonth)
                            val clampedDay = selDay.coerceIn(1, maxDay)
                            val out = Calendar.getInstance().apply {
                                set(selYear, selMonth, clampedDay, selHour, selMinute, selSecond)
                                set(Calendar.MILLISECOND, 0)
                            }.timeInMillis
                            onConfirm(out)
                        }
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("确定", color = p.onAccent, style = Type.bodyStrong, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
fun GlassDateRangePickerDialog(
    initialFilter: DateFilter,
    onDismiss: () -> Unit,
    onConfirm: (DateFilter.CustomRange) -> Unit,
) {
    val p = LocalPalette.current
    val haptics = LocalHapticsEnabled.current
    val view = LocalView.current
    val todayMillis = remember { normalizeLocalDayStart(System.currentTimeMillis()) }

    val initialRange = remember(initialFilter) {
        if (initialFilter is DateFilter.CustomRange) {
            val s = normalizeLocalDayStart(initialFilter.startMillis)
            val e = normalizeLocalDayStart(initialFilter.endMillis - 1L).coerceAtLeast(s)
            s to e
        } else {
            null to null
        }
    }

    var startDay by remember { mutableStateOf(initialRange.first) }
    var endDay by remember { mutableStateOf(initialRange.second) }

    val anchorCal = remember(initialRange.second, initialRange.first) {
        Calendar.getInstance().apply {
            timeInMillis = initialRange.second ?: initialRange.first ?: todayMillis
        }
    }
    var viewYear by remember { mutableIntStateOf(anchorCal.get(Calendar.YEAR)) }
    var viewMonth by remember { mutableIntStateOf(anchorCal.get(Calendar.MONTH)) }

    val summaryText = remember(startDay, endDay) {
        val s = startDay
        val e = endDay
        when {
            s == null -> "点击选择开始与结束日期"
            e == null || e == s -> formatMonthDay(s) + "（单日）"
            else -> "${formatMonthDay(s)} — ${formatMonthDay(e)}"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = 390.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 22.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("选择日期范围", style = Type.caption, color = p.text3)
                Text(
                    summaryText,
                    style = Type.headline.copy(fontFeatureSettings = "tnum"),
                    color = p.text,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("近 7 天", "近 30 天", "本月", "上月").forEach { label ->
                    val (ps, pe) = remember(label, todayMillis) {
                        when (label) {
                            "近 7 天" -> addDaysLocal(todayMillis, -6) to todayMillis
                            "近 30 天" -> addDaysLocal(todayMillis, -29) to todayMillis
                            "本月" -> {
                                val cal = Calendar.getInstance().apply { timeInMillis = todayMillis }
                                localDayStartMillis(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), 1) to todayMillis
                            }
                            else -> {
                                val cal = Calendar.getInstance().apply {
                                    timeInMillis = todayMillis
                                    add(Calendar.MONTH, -1)
                                }
                                val y = cal.get(Calendar.YEAR)
                                val m = cal.get(Calendar.MONTH)
                                localDayStartMillis(y, m, 1) to localDayStartMillis(y, m, daysInMonthOf(y, m))
                            }
                        }
                    }
                    QuickPill(label, selected = startDay == ps && endDay == pe) {
                        view.hapticTick(haptics)
                        startDay = ps
                        endDay = pe
                        val c = Calendar.getInstance().apply { timeInMillis = pe }
                        viewYear = c.get(Calendar.YEAR)
                        viewMonth = c.get(Calendar.MONTH)
                    }
                }
            }

            MonthHeader(
                year = viewYear,
                month = viewMonth,
                onPrev = {
                    view.hapticTick(haptics)
                    val (y, m) = stepMonth(viewYear, viewMonth, -1)
                    viewYear = y; viewMonth = m
                },
                onNext = {
                    view.hapticTick(haptics)
                    val (y, m) = stepMonth(viewYear, viewMonth, 1)
                    viewYear = y; viewMonth = m
                },
            )

            RangeDateGrid(
                viewYear = viewYear,
                viewMonth = viewMonth,
                startDay = startDay,
                endDay = endDay,
                todayMillis = todayMillis,
                onTapDay = { tapped ->
                    view.hapticTick(haptics)
                    val s = startDay
                    val e = endDay
                    if (s == null || e != null) {
                        startDay = tapped
                        endDay = null
                    } else if (tapped < s) {
                        startDay = tapped
                        endDay = s
                    } else {
                        endDay = tapped
                    }
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("取消", color = p.text2, style = Type.bodyStrong)
                }
                Spacer(Modifier.width(8.dp))
                val canApply = startDay != null
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(if (canApply) p.accent else p.surface2)
                        .clickable(enabled = canApply) {
                            val s = startDay ?: return@clickable
                            val e = endDay ?: s
                            view.hapticTick(haptics)
                            onConfirm(DateFilter.CustomRange(minOf(s, e), addDaysLocal(maxOf(s, e), 1)))
                        }
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "应用区间",
                        color = if (canApply) p.onAccent else p.text3,
                        style = Type.bodyStrong,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

private fun formatMonthDay(dayMillis: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = dayMillis }
    return "${c.get(Calendar.MONTH) + 1}月${c.get(Calendar.DAY_OF_MONTH)}日"
}

@Composable
private fun QuickPill(
    label: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .pressScale(interaction, 0.94f)
            .clip(CircleShape)
            .background(if (selected) p.accent else p.surface2)
            .border(0.75.dp, if (selected) p.accent else p.hairline, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            style = Type.caption.copy(fontWeight = FontWeight.Medium),
            color = if (selected) p.onAccent else p.text2,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun MonthHeader(
    year: Int,
    month: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onPrev),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = "上月", tint = p.text2)
        }
        Text("${year}年 ${month + 1}月", style = Type.title.copy(fontFeatureSettings = "tnum"), color = p.text, maxLines = 1, softWrap = false)
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onNext),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "下月", tint = p.text2)
        }
    }
}

@Composable
private fun WeekdayRow() {
    val p = LocalPalette.current
    Row(modifier = Modifier.fillMaxWidth()) {
        WEEKDAY_LABELS.forEach { d ->
            Text(
                d,
                style = Type.caption,
                color = p.text3,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SingleDateGrid(
    viewYear: Int,
    viewMonth: Int,
    selectedDayMillis: Long,
    todayMillis: Long,
    onSelectDay: (Int) -> Unit,
) {
    val p = LocalPalette.current
    val offset = remember(viewYear, viewMonth) { firstDayMondayOffset(viewYear, viewMonth) }
    val days = remember(viewYear, viewMonth) { daysInMonthOf(viewYear, viewMonth) }
    val totalCells = ((offset + days + 6) / 7) * 7

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        WeekdayRow()
        for (rowStart in 0 until totalCells step 7) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val dayNum = rowStart + col - offset + 1
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (dayNum in 1..days) {
                            val millis = localDayStartMillis(viewYear, viewMonth, dayNum)
                            val isSelected = millis == selectedDayMillis
                            val isToday = millis == todayMillis
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) p.accent else Color.Transparent)
                                    .then(
                                        if (isToday && !isSelected) {
                                            Modifier.border(1.dp, p.accent.copy(alpha = 0.55f), CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { onSelectDay(dayNum) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    dayNum.toString(),
                                    style = Type.body.copy(
                                        fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = when {
                                        isSelected -> p.onAccent
                                        isToday -> p.accent
                                        else -> p.text
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RangeDateGrid(
    viewYear: Int,
    viewMonth: Int,
    startDay: Long?,
    endDay: Long?,
    todayMillis: Long,
    onTapDay: (Long) -> Unit,
) {
    val p = LocalPalette.current
    val offset = remember(viewYear, viewMonth) { firstDayMondayOffset(viewYear, viewMonth) }
    val days = remember(viewYear, viewMonth) { daysInMonthOf(viewYear, viewMonth) }
    val totalCells = ((offset + days + 6) / 7) * 7
    val bandColor = p.accent.copy(alpha = 0.16f)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        WeekdayRow()
        for (rowStart in 0 until totalCells step 7) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val dayNum = rowStart + col - offset + 1
                    if (dayNum !in 1..days) {
                        Spacer(Modifier.weight(1f).height(34.dp))
                    } else {
                        val millis = localDayStartMillis(viewYear, viewMonth, dayNum)
                        val isStart = millis == startDay
                        val isEnd = endDay != null && millis == endDay
                        val hasSpan = startDay != null && endDay != null && startDay != endDay
                        val inRange = hasSpan && millis in startDay!!..endDay!!
                        val isEndpoint = isStart || isEnd
                        val isToday = millis == todayMillis

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (inRange) {
                                Row(Modifier.fillMaxWidth().height(30.dp)) {
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(30.dp)
                                            .background(if (!isStart) bandColor else Color.Transparent),
                                    )
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(30.dp)
                                            .background(if (!isEnd) bandColor else Color.Transparent),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(if (isEndpoint) p.accent else Color.Transparent)
                                    .then(
                                        if (isToday && !isEndpoint) {
                                            Modifier.border(1.dp, p.accent.copy(alpha = 0.55f), CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { onTapDay(millis) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    dayNum.toString(),
                                    style = Type.body.copy(
                                        fontWeight = if (isEndpoint || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = when {
                                        isEndpoint -> p.onAccent
                                        isToday -> p.accent
                                        else -> p.text
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeColon() {
    val p = LocalPalette.current
    Text(":", style = Type.headline, color = p.text3)
}

@Composable
private fun WheelNumberPicker(
    count: Int,
    value: Int,
    unit: String,
    modifier: Modifier = Modifier,
    onValueChange: (Int) -> Unit,
) {
    val p = LocalPalette.current
    val haptics = LocalHapticsEnabled.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val clamped = value.coerceIn(0, count - 1)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = clamped)
    val fling = rememberSnapFlingBehavior(lazyListState = listState)

    LaunchedEffect(clamped) {
        if (!listState.isScrollInProgress && listState.firstVisibleItemIndex != clamped) {
            listState.animateScrollToItem(clamped)
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs((it.offset + it.size / 2) - center) }?.index
        }
            .mapNotNull { it?.coerceIn(0, count - 1) }
            .distinctUntilChanged()
            .collect { centered ->
                if (centered != clamped) {
                    view.hapticTick(haptics)
                    onValueChange(centered)
                }
            }
    }

    Box(
        modifier = modifier.height(108.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(p.accent.copy(alpha = 0.14f))
                .border(0.75.dp, p.accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
        )
        LazyColumn(
            state = listState,
            flingBehavior = fling,
            contentPadding = PaddingValues(vertical = 36.dp),
            modifier = Modifier.fillMaxWidth().height(108.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count, key = { it }) { idx ->
                val active = idx == clamped
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            scope.launch { listState.animateScrollToItem(idx) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = String.format(Locale.US, "%02d %s", idx, unit),
                        style = (if (active) Type.bodyStrong else Type.caption).copy(fontFeatureSettings = "tnum"),
                        color = if (active) p.text else p.text3,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
