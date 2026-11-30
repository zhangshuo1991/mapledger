package com.mapledger.app.data

import org.junit.Assert.*
import org.junit.Test

class OnlineChannelsTest {
    @Test
    fun matchesPresetPlatformsAndAliases() {
        val taobao = OnlineChannels.matchQuery("淘宝", emptyList())
        assertEquals(listOf("online:taobao"), taobao.map { it.id })
        assertTrue(taobao.first().isOnline)

        val jd = OnlineChannels.matchQuery("JD", emptyList())
        assertEquals(listOf("online:jd"), jd.map { it.id })

        val takeout = OnlineChannels.matchQuery("外卖", emptyList())
        assertTrue(takeout.any { it.id == "online:meituan" })

        val ride = OnlineChannels.matchQuery("滴滴", emptyList())
        assertEquals(listOf("online:didi"), ride.map { it.id })
    }

    @Test
    fun matchesHistoricalCustomChannelsAndDedupesPresets() {
        val summaries = listOf(
            PlaceSummary("online:custom:steam", "Steam", OnlineChannels.TYPE_NAME, Category.FUN.name, 0.0, 0.0, 2, 16800, 1_700_000_000_000L, isOnline = true),
            PlaceSummary("p1", "角落咖啡", "咖啡厅", Category.FOOD.name, 31.2, 121.4, 3, 9000, 1_700_000_000_000L, isOnline = false),
        )
        val customMatches = OnlineChannels.matchQuery("ste", summaries)
        assertTrue(customMatches.any { it.id == "online:custom:steam" && it.isOnline })
        assertFalse(customMatches.any { it.id == "p1" })

        val sameAsPreset = OnlineChannels.customPlace("淘宝")
        assertEquals("online:taobao", sameAsPreset.id)
        assertFalse(sameAsPreset.isCustom)

        val newCustom = OnlineChannels.customPlace("闲鱼 集市")
        assertEquals("online:custom:闲鱼_集市", newCustom.id)
        assertTrue(newCustom.isOnline)
        assertTrue(newCustom.isCustom)
    }
}
