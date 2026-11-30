import Foundation

struct TransitHubSpec {
    let id: String
    let name: String
    let city: String
    let mode: TransitMode
    let lat: Double
    let lng: Double
    let address: String

    func toPlaceItem() -> PlaceItem {
        PlaceItem(
            id: id,
            name: name,
            typeName: mode.shortLabel,
            category: .transport,
            coord: GeoCoord(lat: lat, lng: lng),
            distanceM: 0,
            address: address.isEmpty ? city : "\(city) · \(address)",
            isCustom: false,
            isOnline: false
        )
    }
}

enum TransitHubs {
    static let hubs: [TransitHubSpec] = [
        // 机场 (GCJ-02/国内标准近似坐标)
        TransitHubSpec(id: "hub:PVG", name: "上海浦东国际机场", city: "上海", mode: .flight, lat: 31.1443, lng: 121.8083, address: "PVG"),
        TransitHubSpec(id: "hub:SHA", name: "上海虹桥国际机场", city: "上海", mode: .flight, lat: 31.1979, lng: 121.3363, address: "SHA"),
        TransitHubSpec(id: "hub:PEK", name: "北京首都国际机场", city: "北京", mode: .flight, lat: 40.0799, lng: 116.6031, address: "PEK"),
        TransitHubSpec(id: "hub:PKX", name: "北京大兴国际机场", city: "北京", mode: .flight, lat: 39.5098, lng: 116.4105, address: "PKX"),
        TransitHubSpec(id: "hub:CAN", name: "广州白云国际机场", city: "广州", mode: .flight, lat: 23.3924, lng: 113.2988, address: "CAN"),
        TransitHubSpec(id: "hub:SZX", name: "深圳宝安国际机场", city: "深圳", mode: .flight, lat: 22.6393, lng: 113.8107, address: "SZX"),
        TransitHubSpec(id: "hub:TFU", name: "成都天府国际机场", city: "成都", mode: .flight, lat: 30.3125, lng: 104.4413, address: "TFU"),
        TransitHubSpec(id: "hub:CTU", name: "成都双流国际机场", city: "成都", mode: .flight, lat: 30.5785, lng: 103.9471, address: "CTU"),
        TransitHubSpec(id: "hub:HGH", name: "杭州萧山国际机场", city: "杭州", mode: .flight, lat: 30.2295, lng: 120.4344, address: "HGH"),
        TransitHubSpec(id: "hub:CKG", name: "重庆江北国际机场", city: "重庆", mode: .flight, lat: 29.7192, lng: 106.6417, address: "CKG"),
        TransitHubSpec(id: "hub:XIY", name: "西安咸阳国际机场", city: "西安", mode: .flight, lat: 34.4471, lng: 108.7516, address: "XIY"),
        TransitHubSpec(id: "hub:WUH", name: "武汉天河国际机场", city: "武汉", mode: .flight, lat: 30.7838, lng: 114.2081, address: "WUH"),
        TransitHubSpec(id: "hub:NKG", name: "南京禄口国际机场", city: "南京", mode: .flight, lat: 31.7420, lng: 118.8620, address: "NKG"),
        TransitHubSpec(id: "hub:KMG", name: "昆明长水国际机场", city: "昆明", mode: .flight, lat: 25.1019, lng: 102.9292, address: "KMG"),
        TransitHubSpec(id: "hub:XMN", name: "厦门高崎国际机场", city: "厦门", mode: .flight, lat: 24.5440, lng: 118.1277, address: "XMN"),
        TransitHubSpec(id: "hub:HKG", name: "香港国际机场", city: "香港", mode: .flight, lat: 22.3080, lng: 113.9185, address: "HKG"),

        // 高铁 / 火车站
        TransitHubSpec(id: "hub:SHH", name: "上海虹桥站", city: "上海", mode: .train, lat: 31.1940, lng: 121.3204, address: "京沪/沪昆高铁"),
        TransitHubSpec(id: "hub:SHS", name: "上海站", city: "上海", mode: .train, lat: 31.2497, lng: 121.4557, address: "静安区"),
        TransitHubSpec(id: "hub:BJS", name: "北京南站", city: "北京", mode: .train, lat: 39.8650, lng: 116.3788, address: "丰台区"),
        TransitHubSpec(id: "hub:BJW", name: "北京西站", city: "北京", mode: .train, lat: 39.8949, lng: 116.3220, address: "丰台区"),
        TransitHubSpec(id: "hub:GZS", name: "广州南站", city: "广州", mode: .train, lat: 22.9890, lng: 113.2690, address: "番禺区"),
        TransitHubSpec(id: "hub:SZN", name: "深圳北站", city: "深圳", mode: .train, lat: 22.6097, lng: 114.0292, address: "龙华区"),
        TransitHubSpec(id: "hub:HZE", name: "杭州东站", city: "杭州", mode: .train, lat: 30.2912, lng: 120.2127, address: "上城区"),
        TransitHubSpec(id: "hub:NJS", name: "南京南站", city: "南京", mode: .train, lat: 31.9687, lng: 118.7980, address: "雨花台区"),
        TransitHubSpec(id: "hub:SZS", name: "苏州站", city: "苏州", mode: .train, lat: 31.3299, lng: 120.6105, address: "姑苏区"),
        TransitHubSpec(id: "hub:CDE", name: "成都东站", city: "成都", mode: .train, lat: 30.6317, lng: 104.1422, address: "成华区"),
        TransitHubSpec(id: "hub:WHN", name: "武汉站", city: "武汉", mode: .train, lat: 30.6073, lng: 114.4242, address: "洪山区"),
        TransitHubSpec(id: "hub:CSN", name: "长沙南站", city: "长沙", mode: .train, lat: 28.1466, lng: 113.0650, address: "雨花区"),

        // 长途汽车枢纽
        TransitHubSpec(id: "hub:BUS_SH", name: "上海长途汽车客运总站", city: "上海", mode: .bus, lat: 31.2517, lng: 121.4520, address: "静安区中兴路"),
        TransitHubSpec(id: "hub:BUS_SH_S", name: "上海南站长途客运站", city: "上海", mode: .bus, lat: 31.1538, lng: 121.4285, address: "徐汇区"),
        TransitHubSpec(id: "hub:BUS_HZ", name: "杭州客运中心站", city: "杭州", mode: .bus, lat: 30.3088, lng: 120.2704, address: "上城区九堡"),
        TransitHubSpec(id: "hub:BUS_BJ", name: "北京六里桥长途客运站", city: "北京", mode: .bus, lat: 39.8806, lng: 116.3027, address: "丰台区"),
        TransitHubSpec(id: "hub:BUS_GZ", name: "广州天河客运站", city: "广州", mode: .bus, lat: 23.1715, lng: 113.3446, address: "天河区"),
    ]

    static func suggest(mode: TransitMode, query: String) -> [PlaceItem] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let pool = hubs.filter { $0.mode == mode }
        let rest = hubs.filter { $0.mode != mode }
        if q.isEmpty {
            return Array(pool.prefix(10)).map { $0.toPlaceItem() }
        }
        let matches = (pool + rest).filter { h in
            h.name.lowercased().contains(q) || h.city.lowercased().contains(q) || h.address.lowercased().contains(q)
        }
        return matches.map { $0.toPlaceItem() }
    }
}
