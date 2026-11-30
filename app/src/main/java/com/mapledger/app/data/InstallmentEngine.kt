package com.mapledger.app.data

import java.util.Calendar
import kotlin.math.roundToLong

data class InstallmentPlan(
    val count: Int,
    val perPeriodAmounts: List<Long>,
    val totalRepayCents: Long,
    val feeCents: Long,
    val feePercent: Double,
)

/**
 * Pure deterministic installment math without requiring bank feeds or APR formulas:
 * defaults to 0% interest (remainder cents placed on period 1) and derives total fee/rate
 * directly whenever the user overrides their actual per-period payment from checkout.
 */
object InstallmentEngine {
    val quickCounts = listOf(3, 6, 12, 24)

    fun computePlan(
        principalCents: Long,
        count: Int,
        customPerPeriodCents: Long? = null,
    ): InstallmentPlan {
        val n = count.coerceIn(1, 36)
        if (n == 1 || principalCents <= 0L) {
            val safe = principalCents.coerceAtLeast(0L)
            return InstallmentPlan(1, listOf(safe), safe, 0L, 0.0)
        }
        val amounts = if (customPerPeriodCents != null && customPerPeriodCents > 0L) {
            List(n) { customPerPeriodCents }
        } else {
            val base = principalCents / n
            val rem = (principalCents % n).toInt()
            List(n) { idx -> if (idx == 0) base + rem else base }
        }
        val total = amounts.sum()
        val fee = (total - principalCents).coerceAtLeast(0L)
        val pct = if (principalCents > 0L) (fee.toDouble() * 100.0 / principalCents.toDouble()) else 0.0
        return InstallmentPlan(
            count = n,
            perPeriodAmounts = amounts,
            totalRepayCents = total,
            feeCents = fee,
            feePercent = (pct * 10.0).roundToLong() / 10.0,
        )
    }

    fun addMonths(baseMillis: Long, offsetMonths: Int): Long {
        if (offsetMonths == 0) return baseMillis
        return Calendar.getInstance().apply {
            timeInMillis = baseMillis
            add(Calendar.MONTH, offsetMonths)
        }.timeInMillis
    }

    fun shouldOfferInstallment(
        originalCents: Long,
        currencyCode: String,
        category: Category,
    ): Boolean {
        if (originalCents <= 0L) return false
        val baseThreshold = CurrencyCatalog.installmentThresholdCents(currencyCode)
        val multiplier = when (category) {
            Category.FOOD, Category.LIFE, Category.FUN -> 3L
            else -> 1L
        }
        return originalCents >= baseThreshold * multiplier
    }
}
