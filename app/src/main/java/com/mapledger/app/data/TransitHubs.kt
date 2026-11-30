package com.mapledger.app.data

import com.mapledger.app.place.GeoPoint
import com.mapledger.app.place.Place

data class TransitHubSpec(
    val id: String,
    val name: String,
    val city: String,
    val mode: TransitMode,
    val lat: Double,
    val lng: Double,
    val address: String,
) {
    fun toPlace(): Place = Place(
        id = id,
        name = name,
        typeName = mode.shortLabel,
        typeCode = "150000",
        category = Category.TRANSPORT,
        point = GeoPoint(lat, lng),
        distanceM = 0,
        address = if (address.isBlank()) city else "$city · $address",
    )
}

object TransitHubs {
    val hubs: List<TransitHubSpec> = listOf(
        // 机场 (GCJ-02)
        TransitHubSpec("hub:PVG", "上海浦东国际机场", "上海", TransitMode.FLIGHT, 31.1443, 121.8083, "PVG"),
        TransitHubSpec("hub:SHA", "上海虹桥国际机场", "上海", TransitMode.FLIGHT, 31.1979, 121.3363, "SHA"),
        TransitHubSpec("hub:PEK", "北京首都国际机场", "北京", TransitMode.FLIGHT, 40.0799, 116.6031, "PEK"),
        TransitHubSpec("hub:PKX", "北京大兴国际机场", "北京", TransitMode.FLIGHT, 39.5098, 116.4105, "PKX"),
        TransitHubSpec("hub:CAN", "广州白云国际机场", "广州", TransitMode.FLIGHT, 23.3924, 113.2988, "CAN"),
        TransitHubSpec("hub:SZX", "深圳宝安国际机场", "深圳", TransitMode.FLIGHT, 22.6393, 113.8107, "SZX"),
        TransitHubSpec("hub:TFU", "成都天府国际机场", "成都", TransitMode.FLIGHT, 30.3125, 104.4413, "TFU"),
        TransitHubSpec("hub:CTU", "成都双流国际机场", "成都", TransitMode.FLIGHT, 30.5785, 103.9471, "CTU"),
        TransitHubSpec("hub:HGH", "杭州萧山国际机场", "杭州", TransitMode.FLIGHT, 30.2295, 120.4344, "HGH"),
        TransitHubSpec("hub:CKG", "重庆江北国际机场", "重庆", TransitMode.FLIGHT, 29.7192, 106.6417, "CKG"),
        TransitHubSpec("hub:XIY", "西安咸阳国际机场", "西安", TransitMode.FLIGHT, 34.4471, 108.7516, "XIY"),
        TransitHubSpec("hub:WUH", "武汉天河国际机场", "武汉", TransitMode.FLIGHT, 30.7838, 114.2081, "WUH"),
        TransitHubSpec("hub:NKG", "南京禄口国际机场", "南京", TransitMode.FLIGHT, 31.7420, 118.8620, "NKG"),
        TransitHubSpec("hub:KMG", "昆明长水国际机场", "昆明", TransitMode.FLIGHT, 25.1019, 102.9292, "KMG"),
        TransitHubSpec("hub:XMN", "厦门高崎国际机场", "厦门", TransitMode.FLIGHT, 24.5440, 118.1277, "XMN"),
        TransitHubSpec("hub:HKG", "香港国际机场", "香港", TransitMode.FLIGHT, 22.3080, 113.9185, "HKG"),

        // 高铁 / 火车站
        TransitHubSpec("hub:SHH", "上海虹桥站", "上海", TransitMode.TRAIN, 31.1940, 121.3204, "京沪/沪昆高铁"),
        TransitHubSpec("hub:SHS", "上海站", "上海", TransitMode.TRAIN, 31.2497, 121.4557, "静安区"),
        TransitHubSpec("hub:BJS", "北京南站", "北京", TransitMode.TRAIN, 39.8650, 116.3788, "丰台区"),
        TransitHubSpec("hub:BJW", "北京西站", "北京", TransitMode.TRAIN, 39.8949, 116.3220, "丰台区"),
        TransitHubSpec("hub:GZS", "广州南站", "广州", TransitMode.TRAIN, 22.9890, 113.2690, "番禺区"),
        TransitHubSpec("hub:SZN", "深圳北站", "深圳", TransitMode.TRAIN, 22.6097, 114.0292, "龙华区"),
        TransitHubSpec("hub:HZE", "杭州东站", "杭州", TransitMode.TRAIN, 30.2912, 120.2127, "上城区"),
        TransitHubSpec("hub:NJS", "南京南站", "南京", TransitMode.TRAIN, 31.9687, 118.7980, "雨花台区"),
        TransitHubSpec("hub:SZS", "苏州站", "苏州", TransitMode.TRAIN, 31.3299, 120.6105, "姑苏区"),
        TransitHubSpec("hub:CDE", "成都东站", "成都", TransitMode.TRAIN, 30.6317, 104.1422, "成华区"),
        TransitHubSpec("hub:WHN", "武汉站", "武汉", TransitMode.TRAIN, 30.6073, 114.4242, "洪山区"),
        TransitHubSpec("hub:CSN", "长沙南站", "长沙", TransitMode.TRAIN, 28.1466, 113.0650, "雨花区"),

        // 长途汽车枢纽
        TransitHubSpec("hub:BUS_SH", "上海长途汽车客运总站", "上海", TransitMode.BUS, 31.2517, 121.4520, "静安区中兴路"),
        TransitHubSpec("hub:BUS_SH_S", "上海南站长途客运站", "上海", TransitMode.BUS, 31.1538, 121.4285, "徐汇区"),
        TransitHubSpec("hub:BUS_HZ", "杭州客运中心站", "杭州", TransitMode.BUS, 30.3088, 120.2704, "上城区九堡"),
        TransitHubSpec("hub:BUS_BJ", "北京六里桥长途客运站", "北京", TransitMode.BUS, 39.8806, 116.3027, "丰台区"),
        TransitHubSpec("hub:BUS_GZ", "广州天河客运站", "广州", TransitMode.BUS, 23.1715, 113.3446, "天河区"),
    )

    fun suggest(mode: TransitMode, query: String): List<Place> {
        val q = query.trim().lowercase()
        val pool = hubs.filter { it.mode == mode }
        val rest = hubs.filter { it.mode != mode }
        if (q.isEmpty()) return pool.take(10).map { it.toPlace() }
        return (pool + rest).filter { h ->
            h.name.lowercase().contains(q) || h.city.lowercase().contains(q) || h.address.lowercase().contains(q)
        }.map { it.toPlace() }
    }
}
