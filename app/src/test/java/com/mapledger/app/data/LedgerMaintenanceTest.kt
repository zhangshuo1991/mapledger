package com.mapledger.app.data

import org.junit.Assert.*
import org.junit.Test

class LedgerMaintenanceTest {
    private fun exp(
        id: Long, amount: Long, cur: String = "CNY", orig: Long = amount, createdAt: Long = 1_000L,
        group: String = "", idx: Int = 0, total: Int = 0, note: String = "",
    ) = Expense(
        id = id, amountCents = amount, category = Category.SHOPPING.name, placeId = "p", placeName = "店", placeType = "",
        lat = 31.2, lng = 121.4, createdAt = createdAt, note = note, currencyCode = cur, originalAmountCents = orig,
        installmentGroupId = group, installmentIndex = idx, installmentTotal = total,
    )

    private val rates = mapOf("USD" to 1.0, "CNY" to 7.0, "JPY" to 140.0)

    @Test
    fun rebaseRederivesEveryRowFromItsOriginalAmount() {
        val rows = listOf(exp(1, 7000, "CNY"), exp(2, 7000, "USD", orig = 1000), exp(3, 700, "JPY", orig = 14000))
        val out = CurrencyRebase.rebase(rows, "CNY", "USD", rates).associateBy { it.id }
        assertEquals(1000L, out.getValue(1).amountCents)    // ¥70 -> $10
        assertEquals(1000L, out.getValue(2).amountCents)    // already USD: exact original
        assertEquals(1.0, out.getValue(2).fxRateSnapshot, 1e-9)
        assertEquals(100L, out.getValue(3).amountCents)     // ¥14000 JPY -> $1
        assertTrue(CurrencyRebase.rebase(rows, "CNY", "cny", rates).isEmpty())
    }

    @Test
    fun repairFixesOnlyPrimaryRowsWhoseAmountDrifted() {
        val rows = listOf(exp(1, 7000, "CNY", orig = 1000), exp(2, 500, "CNY"), exp(3, 7000, "USD", orig = 1000))
        val fixed = CurrencyRebase.repairPrimaryRows(rows, "CNY")
        assertEquals(listOf(1L), fixed.map { it.id })
        assertEquals(1000L, fixed[0].amountCents)
    }

    private val now = 10_000L
    private fun group() = listOf(
        exp(11, 100, createdAt = 1_000, group = "g", idx = 1, total = 4),   // paid
        exp(12, 100, createdAt = 5_000, group = "g", idx = 2, total = 4),   // paid
        exp(13, 100, createdAt = 20_000, group = "g", idx = 3, total = 4),  // future
        exp(14, 100, createdAt = 30_000, group = "g", idx = 4, total = 4),  // future
    )

    @Test
    fun changeAmountForRemainingSkipsOtherPaidPeriods() {
        val g = group()
        val edit = InstallmentEdits.changeAmount(g, g[0], 250, applyToRemaining = true, primaryCur = "CNY", nowMs = now)
        assertEquals(listOf(11L, 13L, 14L), edit.updates.map { it.id })   // target + future, not paid #2
        assertTrue(edit.updates.all { it.amountCents == 250L })
    }

    @Test
    fun resizeKeepsPaidAmountsAndNeverDropsBelowPaidCount() {
        val g = group()
        val grow = InstallmentEdits.resize(g, 6, 80, "CNY", now) { base, m -> base + m * 10_000L }
        assertEquals(listOf(100L, 100L, 80L, 80L), grow.updates.map { it.amountCents })
        assertTrue(grow.updates.all { it.installmentTotal == 6 })
        assertEquals(2, grow.inserts.size)
        assertTrue(grow.inserts.all { it.installmentTotal == 6 && it.amountCents == 80L && it.id == 0L })

        val shrink = InstallmentEdits.resize(g, 1, 80, "CNY", now) { base, m -> base + m }
        assertEquals(2, shrink.updates.size)                 // clamped to the 2 paid periods
        assertEquals(listOf(13L, 14L), shrink.deleteIds)
        assertTrue(shrink.updates.all { it.installmentTotal == 2 && it.amountCents == 100L })
    }

    @Test
    fun settleMakesTotalsConsistentAcrossTheGroup() {
        val edit = InstallmentEdits.settle(group(), fromIndex = 2)
        val byId = edit.updates.associateBy { it.id }
        assertEquals(setOf(11L, 12L), byId.keys)
        assertEquals(300L, byId.getValue(12).amountCents)    // 100 + 100 + 100
        assertTrue(edit.updates.all { it.installmentTotal == 2 })
        assertEquals(listOf(13L, 14L), edit.deleteIds)
        assertTrue(byId.getValue(12).note.contains("提前结清"))
    }
}
