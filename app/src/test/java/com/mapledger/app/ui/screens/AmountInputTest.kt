package com.mapledger.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountInputTest {

    @Test
    fun applyKey_allowsNineIntegerDigitsAndTwoDecimals() {
        var cur = ""
        repeat(9) { idx ->
            cur = applyKey(cur, ((idx % 9) + 1).toString())!!
        }
        assertEquals("123456789", cur)
        assertNull(applyKey(cur, "0"))

        val withDot = applyKey(cur, ".")!!
        assertEquals("123456789.", withDot)
        val dec1 = applyKey(withDot, "4")!!
        val dec2 = applyKey(dec1, "5")!!
        assertEquals("123456789.45", dec2)
        assertNull(applyKey(dec2, "6"))
    }

    @Test
    fun applyKey_blocksDecimalPointForZeroDecimalCurrencies() {
        assertNull(applyKey("", ".", allowDecimals = false))
        assertNull(applyKey("1500", ".", allowDecimals = false))
        assertEquals("1500000", applyKey("150000", "0", allowDecimals = false))
        assertEquals(150_000_000L, toCents("1500000"))
    }
}
