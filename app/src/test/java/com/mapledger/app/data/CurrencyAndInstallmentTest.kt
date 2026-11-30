package com.mapledger.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CurrencyAndInstallmentTest {

    @Test
    fun currencyCatalog_covers15CurrenciesAndCountryCodes() {
        assertEquals(15, CurrencyCatalog.all.size)
        assertEquals("JPY", CurrencyCatalog.currencyForCountryCode("jp"))
        assertEquals("MXN", CurrencyCatalog.currencyForCountryCode("MX"))
        assertEquals("USD", CurrencyCatalog.currencyForCountryCode("US"))
        assertEquals("EUR", CurrencyCatalog.currencyForCountryCode("ES"))
        assertEquals("COP", CurrencyCatalog.currencyForCountryCode("CO"))
        assertEquals("CNY", CurrencyCatalog.currencyForCountryCode("CN"))
        assertNull(CurrencyCatalog.currencyForCountryCode("ZZ"))
        assertEquals("CNY", CurrencyCatalog.normalize("unknown"))
    }

    @Test
    fun currencyCatalog_formatsZeroAndTwoDecimalCurrenciesCorrectly() {
        assertEquals("¥500", CurrencyCatalog.formatOriginal(50_000L, "JPY"))
        assertEquals("₩1,500", CurrencyCatalog.formatOriginal(150_000L, "KRW"))
        assertEquals("$123.45", CurrencyCatalog.formatOriginal(12_345L, "USD"))
        assertEquals("¥99.00", CurrencyCatalog.formatOriginal(9_900L, "CNY"))
    }

    @Test
    fun currencyCatalog_convertsBaselineAndIdentityRates() {
        assertEquals(1.0, CurrencyCatalog.rate("USD", "USD"), 1e-6)
        assertEquals(10_000L, CurrencyCatalog.convertCents(10_000L, "CNY", "CNY"))
        assertEquals(72_500L, CurrencyCatalog.convertCents(10_000L, "USD", "CNY"))
        val customRates = mapOf("USD" to 1.0, "JPY" to 150.0, "CNY" to 7.5)
        assertEquals(5_000L, CurrencyCatalog.convertCents(100_000L, "JPY", "CNY", customRates))
    }

    @Test
    fun installmentEngine_zeroInterestPlacesRemainderOnFirstPeriod() {
        val plan = InstallmentEngine.computePlan(principalCents = 10_000L, count = 3)
        assertEquals(3, plan.count)
        assertEquals(listOf(3334L, 3333L, 3333L), plan.perPeriodAmounts)
        assertEquals(10_000L, plan.totalRepayCents)
        assertEquals(0L, plan.feeCents)
        assertEquals(0.0, plan.feePercent, 0.01)
    }

    @Test
    fun installmentEngine_customPaymentReverseCalculatesFeeAndPercent() {
        val plan = InstallmentEngine.computePlan(
            principalCents = 100_000L,
            count = 6,
            customPerPeriodCents = 18_000L,
        )
        assertEquals(6, plan.count)
        assertEquals(108_000L, plan.totalRepayCents)
        assertEquals(8_000L, plan.feeCents)
        assertEquals(8.0, plan.feePercent, 0.05)
    }

    @Test
    fun installmentEngine_addMonthsClampsMonthEndsProperly() {
        val jan31Leap = Calendar.getInstance().apply {
            clear()
            set(2024, Calendar.JANUARY, 31, 14, 30, 0)
        }.timeInMillis
        val febLeap = Calendar.getInstance().apply {
            timeInMillis = InstallmentEngine.addMonths(jan31Leap, 1)
        }
        assertEquals(2024, febLeap.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, febLeap.get(Calendar.MONTH))
        assertEquals(29, febLeap.get(Calendar.DAY_OF_MONTH))

        val jan31NonLeap = Calendar.getInstance().apply {
            clear()
            set(2025, Calendar.JANUARY, 31, 14, 30, 0)
        }.timeInMillis
        val febNonLeap = Calendar.getInstance().apply {
            timeInMillis = InstallmentEngine.addMonths(jan31NonLeap, 1)
        }
        assertEquals(2025, febNonLeap.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, febNonLeap.get(Calendar.MONTH))
        assertEquals(28, febNonLeap.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun installmentEngine_respectsCategoryThresholds() {
        val nonRoutine = Category.entries.first {
            it != Category.FOOD && it != Category.LIFE && it != Category.FUN
        }
        assertTrue(InstallmentEngine.shouldOfferInstallment(60_000L, "CNY", nonRoutine))
        assertFalse(InstallmentEngine.shouldOfferInstallment(60_000L, "CNY", Category.FOOD))
        assertFalse(InstallmentEngine.shouldOfferInstallment(60_000L, "CNY", Category.LIFE))
        assertFalse(InstallmentEngine.shouldOfferInstallment(60_000L, "CNY", Category.FUN))
        assertTrue(InstallmentEngine.shouldOfferInstallment(160_000L, "CNY", Category.FOOD))
        assertTrue(InstallmentEngine.shouldOfferInstallment(15_000L, "USD", nonRoutine))
        assertFalse(InstallmentEngine.shouldOfferInstallment(15_000L, "USD", Category.FUN))
    }
}
