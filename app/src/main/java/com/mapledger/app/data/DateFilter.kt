package com.mapledger.app.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Time filter applied to the ledger, summary card, and map pins. */
sealed interface DateFilter {
    /** Billing cycle month: [month] is 1..12. */
    data class BillingMonth(val year: Int, val month: Int) : DateFilter
    /** Inclusive [startMillis] (local 00:00) to exclusive [endMillis] (next day 00:00). */
    data class CustomRange(val startMillis: Long, val endMillis: Long) : DateFilter
    data object AllTime : DateFilter
}

/** Computes [fromInclusive, toExclusive) epoch millis for [DateFilter]. */
fun DateFilter.bounds(billingStartDay: Int, timeZone: TimeZone = TimeZone.getDefault()): Pair<Long, Long> {
    val startDay = billingStartDay.coerceIn(1, 28)
    return when (this) {
        is DateFilter.AllTime -> 0L to Long.MAX_VALUE
        is DateFilter.CustomRange -> startMillis to endMillis
        is DateFilter.BillingMonth -> {
            val fromCal = Calendar.getInstance(timeZone).apply {
                clear()
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, minOf(startDay, getActualMaximum(Calendar.DAY_OF_MONTH)))
            }
            val toCal = (fromCal.clone() as Calendar).apply {
                add(Calendar.MONTH, 1)
                set(Calendar.DAY_OF_MONTH, minOf(startDay, getActualMaximum(Calendar.DAY_OF_MONTH)))
            }
            fromCal.timeInMillis to toCal.timeInMillis
        }
    }
}

/** Resolves the active billing month containing [nowMs]. */
fun currentBillingMonth(
    billingStartDay: Int,
    nowMs: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault(),
): DateFilter.BillingMonth {
    val startDay = billingStartDay.coerceIn(1, 28)
    val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
    if (cal.get(Calendar.DAY_OF_MONTH) < startDay) {
        cal.add(Calendar.MONTH, -1)
    }
    return DateFilter.BillingMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
}

fun DateFilter.BillingMonth.shift(delta: Int): DateFilter.BillingMonth {
    val cal = Calendar.getInstance().apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, delta)
    }
    return DateFilter.BillingMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
}

fun DateFilter.label(
    billingStartDay: Int,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val cur = currentBillingMonth(billingStartDay, nowMs)
    return when (this) {
        is DateFilter.AllTime -> "全部"
        is DateFilter.BillingMonth -> when {
            this == cur -> "本月"
            year == cur.year -> "${month}月"
            else -> "${year}年${month}月"
        }
        is DateFilter.CustomRange -> {
            val fmt = SimpleDateFormat("M/d", Locale.CHINA)
            val endDayInclusive = (endMillis - 1L).coerceAtLeast(startMillis)
            "${fmt.format(Date(startMillis))}–${fmt.format(Date(endDayInclusive))}"
        }
    }
}

fun DateFilter.fullTitle(billingStartDay: Int): String = when (this) {
    is DateFilter.AllTime -> "全部记录"
    is DateFilter.BillingMonth -> if (billingStartDay <= 1) "${year}年${month}月" else "${year}年${month}月账期"
    is DateFilter.CustomRange -> {
        val fmt = SimpleDateFormat("M月d日", Locale.CHINA)
        val endDayInclusive = (endMillis - 1L).coerceAtLeast(startMillis)
        "${fmt.format(Date(startMillis))} – ${fmt.format(Date(endDayInclusive))}"
    }
}

/** Converts UTC midnight millis from Material 3 DatePicker into local 00:00:00.000 millis. */
fun utcPickerMillisToLocalDayStart(utcMillis: Long, localTz: TimeZone = TimeZone.getDefault()): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance(localTz).apply {
        clear()
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
    }.timeInMillis
}

/** Converts local epoch millis to UTC midnight millis for initializing Material 3 DatePicker. */
fun localMillisToUtcPickerMillis(localMillis: Long, localTz: TimeZone = TimeZone.getDefault()): Long {
    val local = Calendar.getInstance(localTz).apply { timeInMillis = localMillis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
    }.timeInMillis
}

/** Replaces the year/month/day of [baseTimestampMs] while preserving its local time-of-day. */
fun replaceLocalDatePreservingTime(
    baseTimestampMs: Long,
    newDayStartLocalMs: Long,
    localTz: TimeZone = TimeZone.getDefault(),
): Long {
    val timeCal = Calendar.getInstance(localTz).apply { timeInMillis = baseTimestampMs }
    val dateCal = Calendar.getInstance(localTz).apply { timeInMillis = newDayStartLocalMs }
    dateCal.set(Calendar.HOUR_OF_DAY, timeCal.get(Calendar.HOUR_OF_DAY))
    dateCal.set(Calendar.MINUTE, timeCal.get(Calendar.MINUTE))
    dateCal.set(Calendar.SECOND, timeCal.get(Calendar.SECOND))
    dateCal.set(Calendar.MILLISECOND, timeCal.get(Calendar.MILLISECOND))
    return dateCal.timeInMillis
}
