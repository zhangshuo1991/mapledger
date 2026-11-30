package com.mapledger.app.data

import com.mapledger.app.place.GeoPoint
import com.mapledger.app.place.Place

data class OnlineChannelPreset(
    val id: String,
    val name: String,
    val defaultCategory: Category,
    val keywords: List<String>,
)

/** Curated virtual platforms and matching helpers for coordinate-free online expenses. */
object OnlineChannels {
    const val TYPE_NAME = "线上渠道"

    val presets: List<OnlineChannelPreset> = listOf(
        OnlineChannelPreset("online:taobao", "淘宝", Category.SHOPPING, listOf("淘宝", "tb", "taobao", "天猫", "tmall")),
        OnlineChannelPreset("online:jd", "京东", Category.SHOPPING, listOf("京东", "jd", "jingdong")),
        OnlineChannelPreset("online:pdd", "拼多多", Category.SHOPPING, listOf("拼多多", "pdd", "pinduoduo")),
        OnlineChannelPreset("online:meituan", "美团外卖", Category.FOOD, listOf("美团", "外卖", "meituan", "团购")),
        OnlineChannelPreset("online:eleme", "饿了么", Category.FOOD, listOf("饿了么", "eleme", "闪购")),
        OnlineChannelPreset("online:douyin", "抖音商城", Category.SHOPPING, listOf("抖音", "douyin")),
        OnlineChannelPreset("online:hema", "盒马/生鲜", Category.FOOD, listOf("盒马", "叮咚", "买菜", "山姆", "生鲜", "朴朴")),
        OnlineChannelPreset("online:didi", "滴滴/打车", Category.TRANSPORT, listOf("滴滴", "打车", "网约车", "高德打车", "哈啰", "didi")),
        OnlineChannelPreset("online:appstore", "App Store", Category.FUN, listOf("app store", "apple", "苹果", "订阅", "会员", "steam", "充值")),
        OnlineChannelPreset("online:utility", "水电/话费", Category.LIFE, listOf("水电", "话费", "电费", "水费", "燃气", "宽带", "流量", "缴费")),
    )

    val presetIds: Set<String> = presets.map { it.id }.toSet()

    fun OnlineChannelPreset.toPlace(): Place = Place(
        id = id,
        name = name,
        typeName = TYPE_NAME,
        typeCode = "online",
        category = defaultCategory,
        point = GeoPoint(0.0, 0.0),
        distanceM = 0,
        address = "",
        isCustom = false,
        isOnline = true,
    )

    fun customPlace(rawName: String, category: Category = Category.SHOPPING): Place {
        val trimmed = rawName.trim()
        presets.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.let { return it.toPlace() }
        val normalized = trimmed.lowercase().replace(Regex("\\s+"), "_")
        return Place(
            id = "online:custom:$normalized",
            name = trimmed,
            typeName = TYPE_NAME,
            typeCode = "online",
            category = category,
            point = GeoPoint(0.0, 0.0),
            distanceM = 0,
            address = "",
            isCustom = true,
            isOnline = true,
        )
    }

    fun customChannelsFrom(summaries: List<PlaceSummary>): List<Place> =
        summaries
            .asSequence()
            .filter { it.isOnline && it.placeId !in presetIds }
            .sortedByDescending { it.lastAt }
            .map { s ->
                Place(
                    id = s.placeId,
                    name = s.placeName,
                    typeName = TYPE_NAME,
                    typeCode = "online",
                    category = Category.of(s.category),
                    point = GeoPoint(0.0, 0.0),
                    distanceM = 0,
                    address = "",
                    isCustom = true,
                    isOnline = true,
                )
            }
            .toList()

    fun matchQuery(query: String, summaries: List<PlaceSummary>): List<Place> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val out = LinkedHashMap<String, Place>()
        for (preset in presets) {
            val matched = preset.name.lowercase().contains(q) ||
                preset.keywords.any { kw -> kw.contains(q) || (q.length >= 2 && q.contains(kw)) }
            if (matched) out[preset.id] = preset.toPlace()
        }
        for (custom in customChannelsFrom(summaries)) {
            if (custom.name.lowercase().contains(q) && custom.id !in out) {
                out[custom.id] = custom
            }
        }
        return out.values.take(4).toList()
    }
}
