package com.mapledger.app.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DateFilterAndExportTest {
    @Test
    fun billingMonthBoundsHandleMidMonthStartAndFebClamp() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        // Feb 2026 has 28 days; billing start day 28 -> [2026-02-28, 2026-03-28)
        val (from, to) = DateFilter.BillingMonth(2026, 2).bounds(billingStartDay = 28, timeZone = tz)
        val c1 = Calendar.getInstance(tz).apply { timeInMillis = from }
        val c2 = Calendar.getInstance(tz).apply { timeInMillis = to }
        assertEquals(2026, c1.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, c1.get(Calendar.MONTH))
        assertEquals(28, c1.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.MARCH, c2.get(Calendar.MONTH))
        assertEquals(28, c2.get(Calendar.DAY_OF_MONTH))

        // Dec -> Jan rollover with startDay = 15
        val (dFrom, dTo) = DateFilter.BillingMonth(2026, 12).bounds(billingStartDay = 15, timeZone = tz)
        val dc1 = Calendar.getInstance(tz).apply { timeInMillis = dFrom }
        val dc2 = Calendar.getInstance(tz).apply { timeInMillis = dTo }
        assertEquals(15, dc1.get(Calendar.DAY_OF_MONTH))
        assertEquals(2027, dc2.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, dc2.get(Calendar.MONTH))
        assertEquals(15, dc2.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun utcPickerConversionPreservesLocalCalendarDate() {
        val tz = TimeZone.getTimeZone("Asia/Shanghai")
        val utcMidnight = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 25, 0, 0, 0)
        }.timeInMillis
        val localDayStart = utcPickerMillisToLocalDayStart(utcMidnight, tz)
        val baseTime = Calendar.getInstance(tz).apply {
            clear()
            set(2026, Calendar.NOVEMBER, 27, 19, 45, 10)
        }.timeInMillis
        val merged = replaceLocalDatePreservingTime(baseTime, localDayStart, tz)
        val check = Calendar.getInstance(tz).apply { timeInMillis = merged }
        assertEquals(2026, check.get(Calendar.YEAR))
        assertEquals(Calendar.NOVEMBER, check.get(Calendar.MONTH))
        assertEquals(25, check.get(Calendar.DAY_OF_MONTH))
        assertEquals(19, check.get(Calendar.HOUR_OF_DAY))
        assertEquals(45, check.get(Calendar.MINUTE))
    }

    @Test
    fun exportersProduceValidCsvAndJson() {
        val list = listOf(
            Expense(1, 12850, Category.FOOD.name, "p1", "测试店,A\"B", "火锅", 31.23, 121.47, 1_700_000_000_000L, "备注,带\"引号\"", isOnline = false),
            Expense(2, 6900, Category.SHOPPING.name, "online:taobao", "淘宝", "线上渠道", 0.0, 0.0, 1_700_005_000_000L, "猫粮", isOnline = true),
        )
        val csv = LedgerExporter.exportToCsv(list)
        assertTrue(csv.startsWith("\uFEFFid,time,scene,"))
        assertTrue(csv.contains(",线下,p1,"))
        assertTrue(csv.contains(",线上,online:taobao,淘宝,"))
        assertTrue(csv.contains(",6900,,,猫粮"))
        assertTrue(csv.contains("\"测试店,A\"\"B\""))
        assertTrue(csv.contains("\"备注,带\"\"引号\"\"\""))

        val json = JSONObject(LedgerExporter.exportToJson(list))
        assertEquals(2, json.getInt("count"))
        val item0 = json.getJSONArray("expenses").getJSONObject(0)
        assertEquals(12850L, item0.getLong("amountCents"))
        assertEquals("线下", item0.getString("scene"))
        assertFalse(item0.getBoolean("isOnline"))
        assertEquals("备注,带\"引号\"", item0.getString("note"))

        val item1 = json.getJSONArray("expenses").getJSONObject(1)
        assertEquals("线上", item1.getString("scene"))
        assertTrue(item1.getBoolean("isOnline"))
    }
}
