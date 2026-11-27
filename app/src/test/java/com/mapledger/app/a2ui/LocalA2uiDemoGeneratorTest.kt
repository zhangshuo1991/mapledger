package com.mapledger.app.a2ui

import com.mapledger.app.data.A2uiMode
import com.mapledger.app.data.Category
import com.mapledger.app.data.Expense
import com.mapledger.app.data.PlaceSummary
import org.junit.Assert.*
import org.junit.Test

class LocalA2uiDemoGeneratorTest {
    private val sampleExpenses = listOf(
        Expense(1, 3800, Category.FOOD.name, "p1", "角落咖啡", "咖啡厅", 31.21, 121.43, 1_700_000_000_000L, "好喝"),
        Expense(2, 12800, Category.FUN.name, "p2", "小剧场", "影剧院", 31.22, 121.45, 1_700_010_000_000L, ""),
        Expense(3, 4500, Category.FOOD.name, "p1", "角落咖啡", "咖啡厅", 31.21, 121.43, 1_700_020_000_000L, "二刷"),
    )
    private val sampleSummaries = listOf(
        PlaceSummary("p1", "角落咖啡", "咖啡厅", Category.FOOD.name, 31.21, 121.43, 2, 8300, 1_700_020_000_000L),
        PlaceSummary("p2", "小剧场", "影剧院", Category.FUN.name, 31.22, 121.45, 1, 12800, 1_700_010_000_000L),
    )

    @Test
    fun emptyLedgerProducesCompactWelcomeAndSampleWalkWorks() {
        val welcome = LocalA2uiDemoGenerator.generateUnified(emptyList(), emptyList(), useSampleWalk = false)
        assertTrue(welcome.messages.isNotEmpty())
        var surfaces = emptyMap<String, A2uiSurfaceState>()
        welcome.messages.forEach { surfaces = A2uiParser.applyMessage(surfaces, it) }
        val s = surfaces.values.first()
        assertEquals("demo.seed_preview", s.components["btn_sample"]?.action?.name)

        val preview = LocalA2uiDemoGenerator.generateUnified(emptyList(), emptyList(), useSampleWalk = true)
        assertEquals(4, preview.stops.size)
        assertTrue(preview.rawLines.isNotEmpty())
    }

    @Test
    fun generatesUnifiedReportAndTrajectoryWithoutVerboseProse() {
        val unified = LocalA2uiDemoGenerator.generateUnified(sampleExpenses, sampleSummaries, includeNotes = true)
        assertEquals(3, unified.stops.size)
        assertEquals("好喝", unified.stops.first().note)

        var surfaces = emptyMap<String, A2uiSurfaceState>()
        unified.messages.forEach { surfaces = A2uiParser.applyMessage(surfaces, it) }
        val comps = surfaces.values.first().components
        assertTrue(comps.values.any { it.type == "Chip" })
        assertTrue(comps.values.any { it.type == "MetricRow" })
        assertTrue(comps.values.any { it.type == "CategoryBar" })
        assertTrue(comps.values.any { it.type == "PlaceCard" })
        assertFalse(comps.values.any { it.type == "InsightCard" || it.type == "ReportHero" })
        assertEquals("share.text", comps["u_share"]?.action?.name)
    }

    @Test
    fun ledgerFingerprintChangesWhenExpensesOrModeChange() {
        val url = "https://example.com/a2ui"
        val fp1 = computeLedgerFingerprint(sampleExpenses, A2uiMode.REMOTE_AGENT, url, shareNotes = true, sampleMode = false)
        val fp1Repeat = computeLedgerFingerprint(sampleExpenses, A2uiMode.REMOTE_AGENT, url, shareNotes = true, sampleMode = false)
        assertEquals(fp1, fp1Repeat)

        val fp2 = computeLedgerFingerprint(sampleExpenses.dropLast(1), A2uiMode.REMOTE_AGENT, url, shareNotes = true, sampleMode = false)
        val fp3 = computeLedgerFingerprint(sampleExpenses, A2uiMode.LOCAL_DEMO, url, shareNotes = true, sampleMode = false)
        assertNotEquals(fp1, fp2)
        assertNotEquals(fp1, fp3)
    }
}
