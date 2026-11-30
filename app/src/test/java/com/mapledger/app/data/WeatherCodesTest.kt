package com.mapledger.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCodesTest {
    @Test
    fun wmoCodesMapToAmbience() {
        listOf(0, 1, 2, 3).forEach { assertEquals(WeatherKind.CLEAR, WeatherCodes.kindOf(it)) }
        listOf(45, 48).forEach { assertEquals(WeatherKind.FOG, WeatherCodes.kindOf(it)) }
        listOf(51, 55, 61, 65, 66, 67, 80, 82, 95, 99).forEach { assertEquals("code $it", WeatherKind.RAIN, WeatherCodes.kindOf(it)) }
        listOf(71, 73, 75, 77, 85, 86).forEach { assertEquals("code $it", WeatherKind.SNOW, WeatherCodes.kindOf(it)) }
    }

    @Test
    fun heavyIsMoreIntenseThanLight() {
        assertTrue(WeatherCodes.intensityOf(75) > WeatherCodes.intensityOf(71))
        assertTrue(WeatherCodes.intensityOf(65) > WeatherCodes.intensityOf(61))
        for (c in 0..99) assertTrue(WeatherCodes.intensityOf(c) in 0.3f..1f)
    }
}
