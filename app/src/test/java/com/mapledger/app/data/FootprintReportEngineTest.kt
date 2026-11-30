package com.mapledger.app.data

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class FootprintReportEngineTest {
    @Test
    fun emptyExpensesReturnsEmptyReportAndSampleWalkWorks() {
        val empty = FootprintReportEngine.build(
            allExpenses = emptyList(),
            scope = FootprintScope.MONTH,
            billingStartDay = 1,
            sampleMode = false,
        )
        assertTrue(empty.isEmpty)
        assertFalse(empty.hasOtherScopeData)

        val sample = FootprintReportEngine.build(
            allExpenses = emptyList(),
            scope = FootprintScope.ALL,
            billingStartDay = 1,
            sampleMode = true,
        )
        assertFalse(sample.isEmpty)
        assertEquals("上海示例足迹", sample.persona.badge)
        assertEquals(PersonaRarity.LEGENDARY, sample.persona.rarity)
        assertEquals(4, sample.stops.size)
    }

    @Test
    fun flightAndTrainExpensesUnlockSsrPersonasAndCalculateMileage() {
        val now = 1_764_384_000_000L
        val flight = Expense(
            id = 1L,
            amountCents = 128000L,
            category = Category.TRANSPORT.name,
            placeId = "transit:FLIGHT:上海虹桥->北京首都",
            placeName = "上海虹桥国际机场",
            placeType = "飞机",
            lat = 31.1979,
            lng = 121.3363,
            createdAt = now - 3600_000L,
            transitMode = TransitMode.FLIGHT.name,
            destPlaceName = "北京首都国际机场",
            destLat = 40.0799,
            destLng = 116.6031,
            tripCode = "MU5101",
            hasCoord = true,
        )
        val report = FootprintReportEngine.build(
            allExpenses = listOf(flight),
            scope = FootprintScope.ALL,
            billingStartDay = 1,
            sampleMode = false,
            nowMs = now,
        )
        assertEquals("云端常旅客", report.persona.badge)
        assertEquals(PersonaRarity.LEGENDARY, report.persona.rarity)
        assertTrue(report.totalDistanceMeters > 1_000_000.0)
        assertEquals("上海虹桥国际机场 → 北京首都国际机场", report.timeline.first().placeName)

        val train = Expense(
            id = 2L,
            amountCents = 55300L,
            category = Category.TRANSPORT.name,
            placeId = "transit:TRAIN:上海虹桥站->北京南站",
            placeName = "上海虹桥站",
            placeType = "火车/高铁",
            lat = 31.1940,
            lng = 121.3204,
            createdAt = now,
            transitMode = TransitMode.TRAIN.name,
            destPlaceName = "北京南站",
            destLat = 39.8650,
            destLng = 116.3788,
            tripCode = "G12",
            hasCoord = true,
        )
        val railReport = FootprintReportEngine.build(
            allExpenses = listOf(train),
            scope = FootprintScope.ALL,
            billingStartDay = 1,
            sampleMode = false,
            nowMs = now,
        )
        assertEquals("铁道漫游家", railReport.persona.badge)
    }

    @Test
    fun nightOwlAndUnmappedExpensesHandledCleanly() {
        // 22:30 in the device's own time zone: the engine buckets by local wall-clock time, so the test must too
        // (it previously hard-coded Asia/Shanghai and failed on machines in other zones).
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 28, 22, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val t1 = cal.timeInMillis
        val list = listOf(
            Expense(1L, 8800L, Category.FOOD.name, "p1", "夜宵烧烤摊", "烧烤", 31.22, 121.45, t1, hasCoord = true),
            Expense(2L, 3500L, Category.OTHER.name, "unmapped:巷口煎饼", "巷口煎饼", "我的标注", 0.0, 0.0, t1 + 60_000L, hasCoord = false),
        )
        val report = FootprintReportEngine.build(
            allExpenses = list,
            scope = FootprintScope.ALL,
            billingStartDay = 1,
            sampleMode = false,
            nowMs = t1 + 120_000L,
        )
        assertEquals("深夜放毒家", report.persona.badge)
        assertEquals(1, report.stops.size)
        assertEquals("未标坐标", report.timeline[1].badge)
    }
}
