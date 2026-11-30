package com.mapledger.app.ui.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpendScaleTest {
    @Test
    fun scaleGrowsWithSpendAndIsBounded() {
        assertEquals(0.85f, spendScale(0), 1e-4f)
        assertTrue(spendScale(1_000) < spendScale(100_000))
        assertTrue(spendScale(100_000) < spendScale(1_000_000))
        assertEquals(1.3f, spendScale(10_000_000_00L), 1e-4f)
        assertTrue(spendScale(-500) >= 0.85f)
    }
}
