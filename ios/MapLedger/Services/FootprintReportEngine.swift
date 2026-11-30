import Foundation
import SwiftUI

enum FootprintScope: String, CaseIterable, Identifiable {
    case week = "近7天"
    case month = "本月"
    case all = "全部"
    var id: String { rawValue }
}

enum PersonaRarity: String, Equatable {
    case classic = "R"
    case rare = "SR"
    case legendary = "SSR"
}

struct PersonaPalette: Equatable {
    let primary: Color
    let secondary: Color
    let badgeTint: Color
}

struct ConsumptionPersona: Equatable {
    let id: String
    let badge: String
    let symbol: String
    let rarity: PersonaRarity
    let tagline: String
    let narrative: String
    let palette: PersonaPalette
}

struct FootprintMetric: Identifiable, Equatable {
    let id: String
    let label: String
    let value: String
}

struct FootprintCategoryShare: Identifiable, Equatable {
    let id: String
    let category: ExpenseCategory
    let label: String
    let percent: Int
    let amountText: String
}

struct FootprintTimelineEntry: Identifiable, Equatable {
    let id: String
    let index: Int
    let placeId: String
    let placeName: String
    let subtitle: String
    let category: ExpenseCategory
    let note: String
    let badge: String
    let isOnline: Bool
    let replayStopIndex: Int?
}

struct FootprintReport: Equatable {
    let id: UUID
    let scope: FootprintScope
    let isSample: Bool
    let periodText: String
    let persona: ConsumptionPersona
    let metrics: [FootprintMetric]
    let categories: [FootprintCategoryShare]
    let timeline: [FootprintTimelineEntry]
    let stops: [ReplayStop]
    let totalDistanceMeters: Double
    let isEmpty: Bool
    let hasOtherScopeData: Bool

    var shareTextFallback: String {
        var lines = [
            "📍 MapLedger 足迹报告 · \(persona.badge) [\(persona.rarity.rawValue)]",
            persona.narrative,
        ]
        for (i, entry) in timeline.enumerated() {
            let tag = entry.isOnline ? "[线上]" : ""
            lines.append("\(i + 1). \(entry.placeName)\(tag) (\(entry.subtitle))")
        }
        return lines.joined(separator: "\n")
    }
}

struct StoryUiState: Equatable {
    var active: Bool = false
    var sampleMode: Bool = false
    var scope: FootprintScope = .month
    var report: FootprintReport? = nil
    var routeCoords: [GeoCoord] = []
    var animatedRouteCoords: [GeoCoord] = []
    var movingCoord: GeoCoord? = nil
    var movingFacingRight: Bool = true
    var walkTick: Int = 0
    var legFromIndex: Int = 0
    var legToIndex: Int = 0
    var legStartedAt: Date? = nil
    var legDuration: Double = 1.15
    var isMovingLeg: Bool = false
    var highlightedPlaceIds: Set<String> = []
    var replay: ReplayState? = nil
    var revealTrigger: Int = 0
}

enum FootprintReportEngine {
    static func resolveInitialScope(allExpenses: [ExpenseItem], billingStartDay: Int) -> FootprintScope {
        let monthItems = filterExpenses(allExpenses, scope: .month, billingStartDay: billingStartDay)
        if !monthItems.isEmpty { return .month }
        if !allExpenses.isEmpty { return .all }
        return .month
    }

    static func filterExpenses(_ allExpenses: [ExpenseItem], scope: FootprintScope, billingStartDay: Int) -> [ExpenseItem] {
        switch scope {
        case .week:
            let cutoff = Calendar(identifier: .gregorian).date(byAdding: .day, value: -7, to: Date()) ?? Date()
            return allExpenses.filter { $0.createdAt >= cutoff }
        case .month:
            let filter = DateFilter.currentBillingMonth(billingStartDay: billingStartDay)
            guard let (from, to) = filter.bounds(billingStartDay: billingStartDay) else {
                return allExpenses
            }
            return allExpenses.filter { $0.createdAt >= from && $0.createdAt < to }
        case .all:
            return allExpenses
        }
    }

    static func build(
        allExpenses: [ExpenseItem],
        scope: FootprintScope,
        billingStartDay: Int,
        sampleMode: Bool
    ) -> FootprintReport {
        let isSample = sampleMode && allExpenses.isEmpty
        let scoped: [ExpenseItem] = isSample
            ? sampleWalkExpenses()
            : filterExpenses(allExpenses, scope: scope, billingStartDay: billingStartDay)

        if scoped.isEmpty {
            let emptyPersona = ConsumptionPersona(
                id: "empty_foot",
                badge: "等待第一枚足迹",
                symbol: "map.fill",
                rarity: .classic,
                tagline: "地图正在等你点亮第一站",
                narrative: "这一时间范围暂无记录，可切换“全部”查看历史消费，或一键体验上海示例漫游。",
                palette: PersonaPalette(
                    primary: Color(red: 0.22, green: 0.56, blue: 0.96),
                    secondary: Color(red: 0.44, green: 0.42, blue: 0.94),
                    badgeTint: Color(red: 0.22, green: 0.56, blue: 0.96)
                )
            )
            return FootprintReport(
                id: UUID(),
                scope: scope,
                isSample: false,
                periodText: scope.rawValue,
                persona: emptyPersona,
                metrics: [],
                categories: [],
                timeline: [],
                stops: [],
                totalDistanceMeters: 0,
                isEmpty: true,
                hasOtherScopeData: !allExpenses.isEmpty
            )
        }

        let sortedAll = scoped.sorted { $0.createdAt < $1.createdAt }
        let ordered = Array(sortedAll.suffix(25))
        let summaries = PlaceSummary.aggregate(from: sortedAll)
        let summaryMap = Dictionary(uniqueKeysWithValues: summaries.map { ($0.placeId, $0) })

        let totalCents = max(Int64(1), sortedAll.reduce(0) { $0 + $1.amountCents })
        let onlineCents = sortedAll.filter(\.isOnline).reduce(Int64(0)) { $0 + $1.amountCents }
        let onlinePct = onlineCents > 0
            ? min(100, max(0, Int((Double(onlineCents) * 100.0 / Double(totalCents)).rounded())))
            : 0
        let offlinePct = 100 - onlinePct
        let avgCents = totalCents / Int64(max(1, sortedAll.count))
        let uniquePlaces = Set(sortedAll.map(\.placeId)).count
        let uniqueOfflinePlaces = Set(sortedAll.filter { !$0.isOnline }.map(\.placeId)).count

        let byCat = Dictionary(grouping: sortedAll, by: \.category)
            .map { (cat: $0.key, cents: $0.value.reduce(Int64(0)) { $0 + $1.amountCents }) }
            .sorted { $0.cents > $1.cents }

        let topCat = byCat.first?.cat ?? .other
        let topCatPct = Int((Double(byCat.first?.cents ?? 0) * 100.0 / Double(totalCents)).rounded())
        let favPlace = summaries.max(by: { $0.visits < $1.visits })

        let cal = Calendar(identifier: .gregorian)
        let lateNightCount = sortedAll.filter { e in
            let hr = cal.component(.hour, from: e.createdAt)
            return hr >= 21 || hr <= 3
        }.count

        let coffeeKeywords = ["咖啡", "coffee", "星巴克", "starbucks", "瑞幸", "luckin", "奶茶", "茶", "拿铁", "美式", "manner"]
        let coffeeTeaCount = sortedAll.filter { e in
            let hay = (e.placeName + " " + e.note + " " + e.placeType).lowercased()
            return coffeeKeywords.contains(where: { hay.contains($0) })
        }.count

        var offlineIdx = 0
        var stops: [ReplayStop] = []
        var timeline: [FootprintTimelineEntry] = []

        for (idx, e) in ordered.enumerated() {
            let sub = "\(LedgerFormatter.mdTime(e.createdAt)) · ¥\(LedgerFormatter.money(cents: e.amountCents, trimZeros: true))"
            let visits = summaryMap[e.placeId]?.visits ?? 1
            if e.isOnline {
                timeline.append(FootprintTimelineEntry(
                    id: "\(e.id.uuidString)_\(idx)",
                    index: idx + 1,
                    placeId: e.placeId,
                    placeName: e.displayPlaceTitle,
                    subtitle: sub,
                    category: e.category,
                    note: e.note,
                    badge: "线上",
                    isOnline: true,
                    replayStopIndex: nil
                ))
            } else if e.isMapped {
                let stopIdx = offlineIdx
                offlineIdx += 1
                stops.append(ReplayStop(
                    expenseId: e.id,
                    placeId: e.placeId,
                    placeName: e.placeName,
                    category: e.category,
                    amountCents: e.amountCents,
                    createdAt: e.createdAt,
                    note: e.note,
                    coord: e.coord,
                    transitMode: e.transitMode,
                    destPlaceName: e.destPlaceName,
                    destCoord: e.destCoord,
                    tripCode: e.tripCode
                ))
                let badgeText: String = {
                    if let tm = e.transitMode {
                        return e.tripCode.isEmpty ? tm.shortLabel : "\(tm.shortLabel)·\(e.tripCode)"
                    }
                    return visits > 1 ? "来过\(visits)次" : e.category.label
                }()
                timeline.append(FootprintTimelineEntry(
                    id: "\(e.id.uuidString)_\(idx)",
                    index: idx + 1,
                    placeId: e.placeId,
                    placeName: e.displayPlaceTitle,
                    subtitle: sub,
                    category: e.category,
                    note: e.note,
                    badge: badgeText,
                    isOnline: false,
                    replayStopIndex: stopIdx
                ))
            } else {
                timeline.append(FootprintTimelineEntry(
                    id: "\(e.id.uuidString)_\(idx)",
                    index: idx + 1,
                    placeId: e.placeId,
                    placeName: e.displayPlaceTitle,
                    subtitle: sub,
                    category: e.category,
                    note: e.note,
                    badge: "未标坐标",
                    isOnline: false,
                    replayStopIndex: nil
                ))
            }
        }

        let (totalDistanceM, maxSpanM) = computeSpatialDistances(stops: stops)
        let flightCount = sortedAll.filter { $0.transitMode == .flight }.count
        let trainCount = sortedAll.filter { $0.transitMode == .train }.count

        let firstDay = LedgerFormatter.mdTime(sortedAll.first!.createdAt)
        let lastDay = LedgerFormatter.mdTime(sortedAll.last!.createdAt)
        let periodText = isSample ? "上海示例漫游" : (sortedAll.count == 1 ? firstDay : "\(firstDay) → \(lastDay)")

        let persona = evaluatePersona(
            isSample: isSample,
            count: sortedAll.count,
            totalCents: totalCents,
            avgCents: avgCents,
            onlinePct: onlinePct,
            uniquePlaces: uniquePlaces,
            uniqueOfflinePlaces: uniqueOfflinePlaces,
            topCat: topCat,
            topCatPct: topCatPct,
            favPlace: favPlace,
            lateNightCount: lateNightCount,
            coffeeTeaCount: coffeeTeaCount,
            flightCount: flightCount,
            trainCount: trainCount,
            totalDistanceM: totalDistanceM,
            maxSpanM: maxSpanM,
            latestPlaceName: sortedAll.last?.displayPlaceTitle ?? ""
        )

        let secondMetric: FootprintMetric = onlineCents > 0
            ? FootprintMetric(id: "mix", label: "线上 / 线下", value: "\(onlinePct)% / \(offlinePct)%")
            : FootprintMetric(id: "places", label: "笔数 / 地点", value: "\(sortedAll.count)笔·\(uniquePlaces)处")

        let thirdMetric: FootprintMetric = totalDistanceM >= 200
            ? FootprintMetric(id: "dist", label: "漫游里程", value: formatDistance(totalDistanceM))
            : FootprintMetric(id: "avg", label: "单笔均值", value: "¥\(LedgerFormatter.money(cents: avgCents, trimZeros: true))")

        let metrics = [
            FootprintMetric(id: "total", label: "累计消费", value: "¥\(LedgerFormatter.money(cents: totalCents, trimZeros: true))"),
            secondMetric,
            thirdMetric,
        ]

        let categories = byCat.map { entry in
            FootprintCategoryShare(
                id: entry.cat.rawValue,
                category: entry.cat,
                label: entry.cat.label,
                percent: max(1, Int((Double(entry.cents) * 100.0 / Double(totalCents)).rounded())),
                amountText: "¥\(LedgerFormatter.money(cents: entry.cents, trimZeros: true))"
            )
        }

        return FootprintReport(
            id: UUID(),
            scope: scope,
            isSample: isSample,
            periodText: periodText,
            persona: persona,
            metrics: metrics,
            categories: categories,
            timeline: timeline,
            stops: stops,
            totalDistanceMeters: totalDistanceM,
            isEmpty: false,
            hasOtherScopeData: !allExpenses.isEmpty
        )
    }

    private static func computeSpatialDistances(stops: [ReplayStop]) -> (totalMeters: Double, maxSpanMeters: Double) {
        var total = 0.0
        var coords: [GeoCoord] = []
        for (i, stop) in stops.enumerated() {
            coords.append(stop.coord)
            if let dest = stop.destCoord {
                total += stop.coord.distance(to: dest)
                coords.append(dest)
            }
            if i > 0 {
                let prevAnchor = stops[i - 1].destCoord ?? stops[i - 1].coord
                total += prevAnchor.distance(to: stop.coord)
            }
        }
        var maxSpan = 0.0
        for i in 0..<coords.count {
            for j in (i + 1)..<coords.count {
                let d = coords[i].distance(to: coords[j])
                if d > maxSpan { maxSpan = d }
            }
        }
        return (total, maxSpan)
    }

    private static func formatDistance(_ meters: Double) -> String {
        if meters >= 1000 {
            return String(format: "%.1fkm", meters / 1000.0)
        }
        return "\(Int(meters.rounded()))m"
    }

    private static func evaluatePersona(
        isSample: Bool,
        count: Int,
        totalCents: Int64,
        avgCents: Int64,
        onlinePct: Int,
        uniquePlaces: Int,
        uniqueOfflinePlaces: Int,
        topCat: ExpenseCategory,
        topCatPct: Int,
        favPlace: PlaceSummary?,
        lateNightCount: Int,
        coffeeTeaCount: Int,
        flightCount: Int,
        trainCount: Int,
        totalDistanceM: Double,
        maxSpanM: Double,
        latestPlaceName: String
    ) -> ConsumptionPersona {
        let avgText = "¥\(LedgerFormatter.money(cents: max(1, avgCents), trimZeros: true))"
        let lateRatio = Double(lateNightCount) / Double(max(1, count))
        let coffeeRatio = Double(coffeeTeaCount) / Double(max(1, count))
        let favHint: String = {
            if let favPlace, favPlace.visits > 1 {
                let verb = favPlace.isOnline ? "最常下单" : "最常光顾"
                return "\(verb)「\(favPlace.placeName)」（\(favPlace.visits)次）"
            }
            return latestPlaceName.isEmpty ? "足迹刚刚点亮" : "最近打卡「\(latestPlaceName)」"
        }()

        if isSample {
            return ConsumptionPersona(
                id: "sample_walk",
                badge: "上海示例足迹",
                symbol: "sparkles",
                rarity: .legendary,
                tagline: "从武康路咖啡馆一路漫步到外滩江畔",
                narrative: "共串联 4 处经典街区坐标，重心落在「\(topCat.label)」（占 \(topCatPct)%），单笔均价 \(avgText)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.14, green: 0.66, blue: 0.96),
                    secondary: Color(red: 0.44, green: 0.36, blue: 0.96),
                    badgeTint: Color(red: 0.16, green: 0.56, blue: 0.96)
                )
            )
        }

        if flightCount >= 1 && (totalDistanceM >= 300_000 || flightCount >= 2) {
            return ConsumptionPersona(
                id: "cloud_flyer",
                badge: "云端常旅客",
                symbol: "airplane",
                rarity: .legendary,
                tagline: "穿云越海，把城市连成自己的航线网",
                narrative: "累计飞行 \(flightCount) 段航程，总行程跨越 \(formatDistance(totalDistanceM))，单笔均价 \(avgText)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.10, green: 0.52, blue: 0.98),
                    secondary: Color(red: 0.24, green: 0.84, blue: 0.94),
                    badgeTint: Color(red: 0.10, green: 0.52, blue: 0.98)
                )
            )
        }

        if trainCount >= 2 || (trainCount >= 1 && totalDistanceM >= 150_000) {
            return ConsumptionPersona(
                id: "rail_voyager",
                badge: "铁道漫游家",
                symbol: "tram.fill",
                rarity: .legendary,
                tagline: "窗外风景飞驰，双城生活自由切换",
                narrative: "累计乘坐火车/高铁 \(trainCount) 次，漫游总里程达 \(formatDistance(totalDistanceM))，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.36, green: 0.34, blue: 0.94),
                    secondary: Color(red: 0.14, green: 0.72, blue: 0.88),
                    badgeTint: Color(red: 0.36, green: 0.34, blue: 0.94)
                )
            )
        }

        if lateRatio >= 0.35 && count >= 2 {
            return ConsumptionPersona(
                id: "night_owl",
                badge: "深夜放毒家",
                symbol: "moon.stars.fill",
                rarity: .legendary,
                tagline: "霓虹亮起之后，才是城市生活的主场",
                narrative: "有 \(lateNightCount) 笔消费发生在 21 点后的夜色里，偏爱「\(topCat.label)」（\(topCatPct)%），\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.46, green: 0.28, blue: 0.94),
                    secondary: Color(red: 0.92, green: 0.24, blue: 0.66),
                    badgeTint: Color(red: 0.48, green: 0.30, blue: 0.92)
                )
            )
        }

        if coffeeTeaCount >= 2 && coffeeRatio >= 0.30 {
            return ConsumptionPersona(
                id: "coffee_alchemist",
                badge: "早咖续命师",
                symbol: "cup.and.saucer.fill",
                rarity: .rare,
                tagline: "咖啡因与微甜，是每天准时启动的燃料",
                narrative: "累计 \(coffeeTeaCount) 次打卡饮品/咖啡场景，单笔均价 \(avgText)，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.78, green: 0.44, blue: 0.18),
                    secondary: Color(red: 0.96, green: 0.72, blue: 0.32),
                    badgeTint: Color(red: 0.78, green: 0.44, blue: 0.18)
                )
            )
        }

        if maxSpanM >= 12_000 || totalDistanceM >= 20_000 {
            return ConsumptionPersona(
                id: "cross_city_nomad",
                badge: "跨城漫游者",
                symbol: "airplane.departure",
                rarity: .legendary,
                tagline: "脚步横跨街区与城市边界，地图为你拉长视野",
                narrative: "累计漫游 \(formatDistance(totalDistanceM))，跨越 \(uniqueOfflinePlaces) 处坐标，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.06, green: 0.68, blue: 0.72),
                    secondary: Color(red: 0.18, green: 0.84, blue: 0.56),
                    badgeTint: Color(red: 0.06, green: 0.62, blue: 0.68)
                )
            )
        }

        if onlinePct >= 70 {
            return ConsumptionPersona(
                id: "online_hunter",
                badge: "线上剁手侠",
                symbol: "shippingbox.fill",
                rarity: .rare,
                tagline: "指尖下单比出门更快，好物精准送达",
                narrative: "线上渠道占比高达 \(onlinePct)%，主力花在「\(topCat.label)」（\(topCatPct)%），单笔均价 \(avgText)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.92, green: 0.24, blue: 0.48),
                    secondary: Color(red: 0.98, green: 0.52, blue: 0.32),
                    badgeTint: Color(red: 0.90, green: 0.24, blue: 0.46)
                )
            )
        }

        if onlinePct >= 30 && onlinePct <= 69 && count >= 4 {
            return ConsumptionPersona(
                id: "dual_channel",
                badge: "双栖生活家",
                symbol: "arrow.trianglehead.2.clockwise.rotate.90",
                rarity: .rare,
                tagline: "烟火小店与云端好物一个都不落下",
                narrative: "线上占 \(onlinePct)%、线下占 \(100 - onlinePct)%，重心集中在「\(topCat.label)」，单笔均价 \(avgText)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.34, green: 0.40, blue: 0.94),
                    secondary: Color(red: 0.14, green: 0.78, blue: 0.74),
                    badgeTint: Color(red: 0.34, green: 0.40, blue: 0.94)
                )
            )
        }

        if let favPlace, favPlace.visits >= 3 {
            return ConsumptionPersona(
                id: "neighborhood_regular",
                badge: "街区老熟客",
                symbol: "heart.circle.fill",
                rarity: .rare,
                tagline: "老板都认识你的偏好，熟门熟路最有归属感",
                narrative: "高频重访「\(favPlace.placeName)」（\(favPlace.visits) 次），主力分类「\(topCat.label)」占 \(topCatPct)%。",
                palette: PersonaPalette(
                    primary: Color(red: 0.88, green: 0.56, blue: 0.14),
                    secondary: Color(red: 0.96, green: 0.38, blue: 0.34),
                    badgeTint: Color(red: 0.86, green: 0.52, blue: 0.14)
                )
            )
        }

        if uniqueOfflinePlaces >= 5 {
            return ConsumptionPersona(
                id: "city_explorer",
                badge: "城市探索家",
                symbol: "safari.fill",
                rarity: .legendary,
                tagline: "不走寻常路，用每一笔消费绘制独家城市图鉴",
                narrative: "已点亮 \(uniqueOfflinePlaces) 个线下据点、跨越 \(formatDistance(totalDistanceM))，单笔均价 \(avgText)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.10, green: 0.56, blue: 0.96),
                    secondary: Color(red: 0.22, green: 0.86, blue: 0.82),
                    badgeTint: Color(red: 0.10, green: 0.52, blue: 0.94)
                )
            )
        }

        if topCat == .edu && topCatPct >= 35 {
            return ConsumptionPersona(
                id: "bookish_wanderer",
                badge: "书香漫步者",
                symbol: "books.vertical.fill",
                rarity: .rare,
                tagline: "把预算投给知识与灵感，步履自带静气",
                narrative: "「教育/阅读」占比高达 \(topCatPct)%，\(favHint)，单笔均价 \(avgText)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.16, green: 0.58, blue: 0.54),
                    secondary: Color(red: 0.84, green: 0.66, blue: 0.24),
                    badgeTint: Color(red: 0.16, green: 0.58, blue: 0.54)
                )
            )
        }

        if topCat == .fun && topCatPct >= 35 {
            return ConsumptionPersona(
                id: "pleasure_seeker",
                badge: "微醺享乐派",
                symbol: "music.note.sparkles",
                rarity: .legendary,
                tagline: "懂得用电影、演出和聚会给生活调亮色彩",
                narrative: "娱乐消费占比 \(topCatPct)%，总支出 ¥\(LedgerFormatter.money(cents: totalCents, trimZeros: true))，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.62, green: 0.28, blue: 0.94),
                    secondary: Color(red: 0.96, green: 0.34, blue: 0.64),
                    badgeTint: Color(red: 0.62, green: 0.28, blue: 0.94)
                )
            )
        }

        if avgCents >= 20_000 {
            return ConsumptionPersona(
                id: "quality_connoisseur",
                badge: "品质犒赏家",
                symbol: "crown.fill",
                rarity: .legendary,
                tagline: "重质不重量，每一次出手都是对体验的投资",
                narrative: "单笔均价达到 \(avgText)，主攻「\(topCat.label)」（\(topCatPct)%），\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.86, green: 0.64, blue: 0.22),
                    secondary: Color(red: 0.92, green: 0.36, blue: 0.52),
                    badgeTint: Color(red: 0.82, green: 0.58, blue: 0.18)
                )
            )
        }

        if avgCents <= 3_500 && count >= 4 {
            return ConsumptionPersona(
                id: "smart_saver",
                badge: "精算生活官",
                symbol: "leaf.fill",
                rarity: .classic,
                tagline: "小额高频，花得明白又从容",
                narrative: "累计 \(count) 笔把单笔均价控制在 \(avgText)，集中在「\(topCat.label)」，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.10, green: 0.68, blue: 0.52),
                    secondary: Color(red: 0.26, green: 0.78, blue: 0.88),
                    badgeTint: Color(red: 0.10, green: 0.64, blue: 0.48)
                )
            )
        }

        switch topCat {
        case .food:
            return ConsumptionPersona(
                id: "foodie_cruiser",
                badge: "味蕾巡游者",
                symbol: "fork.knife.circle.fill",
                rarity: .classic,
                tagline: "街头巷尾的香气，就是最好的路标",
                narrative: "「餐饮」以 \(topCatPct)% 稳居重心，累计穿梭 \(uniquePlaces) 处，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.94, green: 0.46, blue: 0.20),
                    secondary: Color(red: 0.96, green: 0.72, blue: 0.24),
                    badgeTint: Color(red: 0.92, green: 0.44, blue: 0.18)
                )
            )
        case .shopping:
            return ConsumptionPersona(
                id: "treasure_hunter",
                badge: "灵感淘货家",
                symbol: "bag.fill",
                rarity: .classic,
                tagline: "逛出好心情，总能把喜欢的东西带回家",
                narrative: "「购物」占比 \(topCatPct)%，单笔均价 \(avgText)，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.90, green: 0.34, blue: 0.54),
                    secondary: Color(red: 0.76, green: 0.42, blue: 0.94),
                    badgeTint: Color(red: 0.90, green: 0.34, blue: 0.54)
                )
            )
        case .transport, .hotel:
            return ConsumptionPersona(
                id: "urban_strider",
                badge: "都市行者",
                symbol: "tram.fill",
                rarity: .classic,
                tagline: "总在去往下一站的路上，风里都有自由感",
                narrative: "「\(topCat.label)」占比 \(topCatPct)%，已点亮 \(uniquePlaces) 处落脚点，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.20, green: 0.58, blue: 0.92),
                    secondary: Color(red: 0.36, green: 0.80, blue: 0.88),
                    badgeTint: Color(red: 0.20, green: 0.58, blue: 0.92)
                )
            )
        case .health, .life:
            return ConsumptionPersona(
                id: "mindful_keeper",
                badge: "治愈生活家",
                symbol: "sun.max.fill",
                rarity: .classic,
                tagline: "把日子照顾得舒舒服服，细水长流最有力量",
                narrative: "主力落在「\(topCat.label)」（\(topCatPct)%），单笔均价 \(avgText)，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.24, green: 0.68, blue: 0.48),
                    secondary: Color(red: 0.54, green: 0.84, blue: 0.46),
                    badgeTint: Color(red: 0.24, green: 0.68, blue: 0.48)
                )
            )
        default:
            return ConsumptionPersona(
                id: "first_trailblazer",
                badge: "初探足迹官",
                symbol: "footprint.fill",
                rarity: .classic,
                tagline: "地图上留下的每个坐标，都在记录真实生活",
                narrative: "共记下 \(count) 笔消费（累计 ¥\(LedgerFormatter.money(cents: totalCents, trimZeros: true))），重心在「\(topCat.label)」，\(favHint)。",
                palette: PersonaPalette(
                    primary: Color(red: 0.22, green: 0.48, blue: 0.92),
                    secondary: Color(red: 0.48, green: 0.38, blue: 0.92),
                    badgeTint: Color(red: 0.22, green: 0.48, blue: 0.92)
                )
            )
        }
    }

    static func sampleWalkExpenses() -> [ExpenseItem] {
        let now = Date()
        return [
            ExpenseItem(amountCents: 3800, categoryRaw: ExpenseCategory.food.rawValue, placeId: "sample:1", placeName: "武康路角落咖啡", placeType: "咖啡厅", lat: 31.2116, lng: 121.4377, createdAt: now.addingTimeInterval(-6 * 3600), note: "冰拿铁"),
            ExpenseItem(amountCents: 6800, categoryRaw: ExpenseCategory.edu.rawValue, placeId: "sample:2", placeName: "安福路独立书店", placeType: "书店", lat: 31.2138, lng: 121.4414, createdAt: now.addingTimeInterval(-4 * 3600), note: "建筑随笔"),
            ExpenseItem(amountCents: 14600, categoryRaw: ExpenseCategory.food.rawValue, placeId: "sample:3", placeName: "巨鹿路小酒馆", placeType: "西餐厅", lat: 31.2211, lng: 121.4545, createdAt: now.addingTimeInterval(-2 * 3600)),
            ExpenseItem(amountCents: 2400, categoryRaw: ExpenseCategory.fun.rawValue, placeId: "sample:4", placeName: "外滩江畔漫步道", placeType: "观景点", lat: 31.2397, lng: 121.4906, createdAt: now.addingTimeInterval(-3600)),
        ]
    }
}
