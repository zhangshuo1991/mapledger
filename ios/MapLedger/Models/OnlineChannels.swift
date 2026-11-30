import Foundation

struct OnlineChannelPreset: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let defaultCategory: ExpenseCategory
    let keywords: [String]

    func toPlace() -> PlaceItem {
        PlaceItem(
            id: id,
            name: name,
            typeName: OnlineChannels.typeName,
            category: defaultCategory,
            coord: .zero,
            distanceM: 0,
            address: "",
            isCustom: false,
            isOnline: true
        )
    }
}

enum OnlineChannels {
    static let typeName = "线上渠道"

    static let presets: [OnlineChannelPreset] = [
        OnlineChannelPreset(id: "online:taobao", name: "淘宝", defaultCategory: .shopping, keywords: ["淘宝", "tb", "taobao", "天猫", "tmall"]),
        OnlineChannelPreset(id: "online:jd", name: "京东", defaultCategory: .shopping, keywords: ["京东", "jd", "jingdong"]),
        OnlineChannelPreset(id: "online:pdd", name: "拼多多", defaultCategory: .shopping, keywords: ["拼多多", "pdd", "pinduoduo"]),
        OnlineChannelPreset(id: "online:meituan", name: "美团外卖", defaultCategory: .food, keywords: ["美团", "外卖", "meituan", "团购"]),
        OnlineChannelPreset(id: "online:eleme", name: "饿了么", defaultCategory: .food, keywords: ["饿了么", "eleme", "闪购"]),
        OnlineChannelPreset(id: "online:douyin", name: "抖音商城", defaultCategory: .shopping, keywords: ["抖音", "douyin"]),
        OnlineChannelPreset(id: "online:hema", name: "盒马/生鲜", defaultCategory: .food, keywords: ["盒马", "叮咚", "买菜", "山姆", "生鲜", "朴朴"]),
        OnlineChannelPreset(id: "online:didi", name: "滴滴/打车", defaultCategory: .transport, keywords: ["滴滴", "打车", "网约车", "高德打车", "哈啰", "didi"]),
        OnlineChannelPreset(id: "online:appstore", name: "App Store", defaultCategory: .fun, keywords: ["app store", "apple", "苹果", "订阅", "会员", "steam", "充值"]),
        OnlineChannelPreset(id: "online:utility", name: "水电/话费", defaultCategory: .life, keywords: ["水电", "话费", "电费", "水费", "燃气", "宽带", "流量", "缴费"]),
    ]

    static let presetIds: Set<String> = Set(presets.map(\.id))

    static func customPlace(_ rawName: String, category: ExpenseCategory = .shopping) -> PlaceItem {
        let trimmed = rawName.trimmingCharacters(in: .whitespacesAndNewlines)
        if let matched = presets.first(where: { $0.name.caseInsensitiveCompare(trimmed) == .orderedSame }) {
            return matched.toPlace()
        }
        let normalized = trimmed
            .lowercased()
            .replacingOccurrences(of: "\\s+", with: "_", options: .regularExpression)
        return PlaceItem(
            id: "online:custom:\(normalized)",
            name: trimmed,
            typeName: typeName,
            category: category,
            coord: .zero,
            distanceM: 0,
            address: "",
            isCustom: true,
            isOnline: true
        )
    }

    static func customChannels(from summaries: [PlaceSummary]) -> [PlaceItem] {
        summaries
            .filter { $0.isOnline && !presetIds.contains($0.placeId) }
            .sorted { $0.lastAt > $1.lastAt }
            .map { s in
                PlaceItem(
                    id: s.placeId,
                    name: s.placeName,
                    typeName: typeName,
                    category: s.expenseCategory,
                    coord: .zero,
                    distanceM: 0,
                    address: "",
                    isCustom: true,
                    isOnline: true
                )
            }
    }

    static func matchQuery(_ query: String, summaries: [PlaceSummary]) -> [PlaceItem] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return [] }
        var seen = Set<String>()
        var result: [PlaceItem] = []

        for preset in presets {
            let matched = preset.name.lowercased().contains(q)
                || preset.keywords.contains { kw in kw.contains(q) || (q.count >= 2 && q.contains(kw)) }
            if matched, seen.insert(preset.id).inserted {
                result.append(preset.toPlace())
            }
        }
        for custom in customChannels(from: summaries) {
            if custom.name.lowercased().contains(q), seen.insert(custom.id).inserted {
                result.append(custom)
            }
        }
        return Array(result.prefix(4))
    }
}
