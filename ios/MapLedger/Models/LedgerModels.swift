import CoreLocation
import Foundation
import SwiftData

struct GeoCoord: Equatable, Hashable, Codable, Sendable {
    var lat: Double
    var lng: Double

    static let defaultCity = GeoCoord(lat: 31.2304, lng: 121.4737) // 上海人民广场
    static let zero = GeoCoord(lat: 0.0, lng: 0.0)

    var clCoordinate: CLLocationCoordinate2D {
        CLLocationCoordinate2D(latitude: lat, longitude: lng)
    }

    func distance(to other: GeoCoord) -> Double {
        let a = CLLocation(latitude: lat, longitude: lng)
        let b = CLLocation(latitude: other.lat, longitude: other.lng)
        return a.distance(from: b)
    }
}

enum TransitMode: String, CaseIterable, Identifiable, Codable, Sendable {
    case flight = "FLIGHT"
    case train = "TRAIN"
    case bus = "BUS"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .flight: "飞机"
        case .train: "火车/高铁"
        case .bus: "汽车/大巴"
        }
    }

    var shortLabel: String {
        switch self {
        case .flight: "飞机"
        case .train: "火车"
        case .bus: "汽车"
        }
    }

    var symbol: String {
        switch self {
        case .flight: "airplane"
        case .train: "tram.fill"
        case .bus: "bus.fill"
        }
    }

    var color: Color {
        switch self {
        case .flight: Color(red: 0.14, green: 0.56, blue: 0.96)
        case .train: Color(red: 0.38, green: 0.36, blue: 0.92)
        case .bus: Color(red: 0.06, green: 0.62, blue: 0.58)
        }
    }

    static func from(_ raw: String?) -> TransitMode? {
        guard let raw = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else { return nil }
        return allCases.first { $0.rawValue.caseInsensitiveCompare(raw) == .orderedSame }
    }
}

@Model
final class ExpenseItem {
    var id: UUID
    var amountCents: Int64
    var categoryRaw: String
    var placeId: String
    var placeName: String
    var placeType: String
    var lat: Double
    var lng: Double
    var createdAt: Date
    var note: String
    var isOnline: Bool
    var transitModeRaw: String = ""
    var destPlaceName: String = ""
    var destLat: Double = 0.0
    var destLng: Double = 0.0
    var tripCode: String = ""
    var hasCoord: Bool = true
    var currencyCode: String = "CNY"
    var originalAmountCents: Int64 = 0
    var fxRateSnapshot: Double = 1.0
    var installmentGroupId: String = ""
    var installmentIndex: Int = 0
    var installmentTotal: Int = 0
    var installmentFeeCents: Int64 = 0
    var showOnMap: Bool = true

    init(
        id: UUID = UUID(),
        amountCents: Int64,
        categoryRaw: String,
        placeId: String,
        placeName: String,
        placeType: String,
        lat: Double,
        lng: Double,
        createdAt: Date = Date(),
        note: String = "",
        isOnline: Bool = false,
        transitModeRaw: String = "",
        destPlaceName: String = "",
        destLat: Double = 0.0,
        destLng: Double = 0.0,
        tripCode: String = "",
        hasCoord: Bool = true,
        currencyCode: String = "CNY",
        originalAmountCents: Int64 = 0,
        fxRateSnapshot: Double = 1.0,
        installmentGroupId: String = "",
        installmentIndex: Int = 0,
        installmentTotal: Int = 0,
        installmentFeeCents: Int64 = 0,
        showOnMap: Bool = true
    ) {
        self.id = id
        self.amountCents = amountCents
        self.categoryRaw = categoryRaw
        self.placeId = placeId
        self.placeName = placeName
        self.placeType = placeType
        self.lat = lat
        self.lng = lng
        self.createdAt = createdAt
        self.note = note
        self.isOnline = isOnline
        self.transitModeRaw = transitModeRaw
        self.destPlaceName = destPlaceName
        self.destLat = destLat
        self.destLng = destLng
        self.tripCode = tripCode
        self.hasCoord = hasCoord
        self.currencyCode = currencyCode
        self.originalAmountCents = originalAmountCents
        self.fxRateSnapshot = fxRateSnapshot
        self.installmentGroupId = installmentGroupId
        self.installmentIndex = installmentIndex
        self.installmentTotal = installmentTotal
        self.installmentFeeCents = installmentFeeCents
        self.showOnMap = showOnMap
    }

    var category: ExpenseCategory {
        ExpenseCategory.from(categoryRaw)
    }

    var coord: GeoCoord {
        GeoCoord(lat: lat, lng: lng)
    }

    var transitMode: TransitMode? {
        TransitMode.from(transitModeRaw)
    }

    var isTransit: Bool {
        transitMode != nil
    }

    var destCoord: GeoCoord? {
        guard isTransit, abs(destLat) > 0.0001 || abs(destLng) > 0.0001 else { return nil }
        return GeoCoord(lat: destLat, lng: destLng)
    }

    var isMapped: Bool {
        !isOnline && hasCoord && showOnMap
    }

    var effectiveOriginalCents: Int64 {
        originalAmountCents > 0 ? originalAmountCents : amountCents
    }

    var isInstallment: Bool {
        installmentTotal > 1 && !installmentGroupId.isEmpty
    }

    func isForeignCurrency(primary: String) -> Bool {
        currencyCode.caseInsensitiveCompare(CurrencyCatalog.normalize(primary)) != .orderedSame
    }

    var displayPlaceTitle: String {
        if isTransit, !destPlaceName.isEmpty {
            return "\(placeName) → \(destPlaceName)"
        }
        return placeName
    }
}

@Model
final class CustomPlace {
    @Attribute(.unique) var placeId: String
    var name: String
    var categoryRaw: String
    var lat: Double
    var lng: Double
    var address: String
    var createdAt: Date
    var lastUsedAt: Date

    init(
        placeId: String,
        name: String,
        categoryRaw: String,
        lat: Double,
        lng: Double,
        address: String = "",
        createdAt: Date = Date(),
        lastUsedAt: Date = Date()
    ) {
        self.placeId = placeId
        self.name = name
        self.categoryRaw = categoryRaw
        self.lat = lat
        self.lng = lng
        self.address = address
        self.createdAt = createdAt
        self.lastUsedAt = lastUsedAt
    }

    var coord: GeoCoord { GeoCoord(lat: lat, lng: lng) }
    var category: ExpenseCategory { ExpenseCategory.from(categoryRaw) }

    func toPlaceItem(anchor: GeoCoord?) -> PlaceItem {
        let dist = anchor.map { Int(coord.distance(to: $0).rounded()) } ?? 0
        return PlaceItem(
            id: placeId,
            name: name,
            typeName: "",
            category: category,
            coord: coord,
            distanceM: dist,
            address: address,
            isCustom: true,
            isOnline: false
        )
    }
}

@Model
final class PlaceCategoryOverride {
    @Attribute(.unique) var placeId: String
    var categoryRaw: String

    init(placeId: String, categoryRaw: String) {
        self.placeId = placeId
        self.categoryRaw = categoryRaw
    }
}

struct PlaceItem: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let typeName: String
    let category: ExpenseCategory
    let coord: GeoCoord
    let distanceM: Int
    let address: String
    let isCustom: Bool
    let isOnline: Bool
    var countryCode: String = ""
}

struct PlaceSummary: Identifiable, Hashable, Sendable {
    var id: String { placeId }
    let placeId: String
    let placeName: String
    let placeType: String
    let category: String
    let lat: Double
    let lng: Double
    let visits: Int
    let totalCents: Int64
    let lastAt: Date
    let isOnline: Bool
    let hasCoord: Bool

    var coord: GeoCoord { GeoCoord(lat: lat, lng: lng) }
    var expenseCategory: ExpenseCategory { ExpenseCategory.from(category) }

    static func aggregate(from expenses: [ExpenseItem]) -> [PlaceSummary] {
        let grouped = Dictionary(grouping: expenses, by: { $0.placeId })
        return grouped.compactMap { placeId, list in
            guard let latest = list.max(by: { $0.createdAt < $1.createdAt }) else { return nil }
            let total = list.reduce(Int64(0)) { $0 + $1.amountCents }
            return PlaceSummary(
                placeId: placeId,
                placeName: latest.placeName,
                placeType: latest.placeType,
                category: latest.categoryRaw,
                lat: latest.lat,
                lng: latest.lng,
                visits: list.count,
                totalCents: total,
                lastAt: latest.createdAt,
                isOnline: list.contains(where: { $0.isOnline }),
                hasCoord: list.contains(where: { !$0.isOnline && $0.hasCoord && $0.showOnMap })
            )
        }
        .sorted { $0.lastAt > $1.lastAt }
    }
}

enum ChannelFilter: String, CaseIterable, Identifiable {
    case all = "全部"
    case offline = "线下"
    case online = "线上"
    var id: String { rawValue }
}

enum DateFilter: Equatable, Hashable {
    case billingMonth(year: Int, month: Int) // month: 1...12
    case customRange(start: Date, endExclusive: Date)
    case allTime

    static func currentBillingMonth(billingStartDay: Int, now: Date = Date()) -> DateFilter {
        let cal = Calendar(identifier: .gregorian)
        let startDay = min(max(billingStartDay, 1), 28)
        var year = cal.component(.year, from: now)
        var month = cal.component(.month, from: now)
        let day = cal.component(.day, from: now)
        if day < startDay {
            month -= 1
            if month < 1 {
                month = 12
                year -= 1
            }
        }
        return .billingMonth(year: year, month: month)
    }

    func shifted(by delta: Int) -> DateFilter {
        switch self {
        case let .billingMonth(year, month):
            let total = year * 12 + (month - 1) + delta
            let ny = total / 12
            let nm = (total % 12 + 12) % 12 + 1
            return .billingMonth(year: ny, month: nm)
        default:
            return self
        }
    }

    func bounds(billingStartDay: Int) -> (start: Date, endExclusive: Date)? {
        let cal = Calendar(identifier: .gregorian)
        let startDay = min(max(billingStartDay, 1), 28)
        switch self {
        case let .billingMonth(year, month):
            var comp = DateComponents(year: year, month: month, day: 1, hour: 0, minute: 0, second: 0)
            guard let monthStart = cal.date(from: comp),
                  let dayRange = cal.range(of: .day, in: .month, for: monthStart)
            else { return nil }
            comp.day = min(startDay, dayRange.count)
            guard let from = cal.date(from: comp) else { return nil }

            let next = shifted(by: 1)
            if case let .billingMonth(ny, nm) = next {
                var nComp = DateComponents(year: ny, month: nm, day: 1, hour: 0, minute: 0, second: 0)
                if let nextMonthStart = cal.date(from: nComp),
                   let nextRange = cal.range(of: .day, in: .month, for: nextMonthStart) {
                    nComp.day = min(startDay, nextRange.count)
                    if let to = cal.date(from: nComp) {
                        return (from, to)
                    }
                }
            }
            return nil
        case let .customRange(start, endExclusive):
            return (start, endExclusive)
        case .allTime:
            return nil
        }
    }

    func label(billingStartDay: Int) -> String {
        switch self {
        case let .billingMonth(year, month):
            let current = Self.currentBillingMonth(billingStartDay: billingStartDay)
            if current == self { return "本月" }
            let curYear = Calendar(identifier: .gregorian).component(.year, from: Date())
            return year == curYear ? "\(month)月" : "\(year)年\(month)月"
        case let .customRange(start, endExclusive):
            let cal = Calendar(identifier: .gregorian)
            let endInclusive = endExclusive.addingTimeInterval(-1)
            let sm = cal.component(.month, from: start)
            let sd = cal.component(.day, from: start)
            let em = cal.component(.month, from: endInclusive)
            let ed = cal.component(.day, from: endInclusive)
            return sm == em && sd == ed ? "\(sm)/\(sd)" : "\(sm)/\(sd)-\(em)/\(ed)"
        case .allTime:
            return "全部"
        }
    }

    func fullTitle(billingStartDay: Int) -> String {
        switch self {
        case let .billingMonth(year, month):
            let startDay = min(max(billingStartDay, 1), 28)
            if startDay == 1 {
                return "\(year)年\(month)月"
            }
            guard let (from, to) = bounds(billingStartDay: startDay) else {
                return "\(year)年\(month)月"
            }
            let endInclusive = to.addingTimeInterval(-1)
            let cal = Calendar(identifier: .gregorian)
            return "\(month)月\(cal.component(.day, from: from))日 - \(cal.component(.month, from: endInclusive))月\(cal.component(.day, from: endInclusive))日"
        case let .customRange(start, endExclusive):
            let endInclusive = endExclusive.addingTimeInterval(-1)
            let cal = Calendar(identifier: .gregorian)
            let sStr = "\(cal.component(.month, from: start))月\(cal.component(.day, from: start))日"
            let eStr = "\(cal.component(.month, from: endInclusive))月\(cal.component(.day, from: endInclusive))日"
            return sStr == eStr ? sStr : "\(sStr) - \(eStr)"
        case .allTime:
            return "全部时间"
        }
    }
}

struct SavedToastEvent: Equatable {
    let placeId: String
    let amountCents: Int64
    let category: ExpenseCategory
    let nonce: UUID
    let isOnline: Bool
}

struct ReplayStop: Identifiable, Equatable {
    var id: String { "\(expenseId.uuidString)_\(createdAt.timeIntervalSince1970)" }
    let expenseId: UUID
    let placeId: String
    let placeName: String
    let category: ExpenseCategory
    let amountCents: Int64
    let createdAt: Date
    let note: String
    let coord: GeoCoord
    var transitMode: TransitMode? = nil
    var destPlaceName: String = ""
    var destCoord: GeoCoord? = nil
    var tripCode: String = ""

    var displayTitle: String {
        if transitMode != nil, !destPlaceName.isEmpty {
            return "\(placeName) → \(destPlaceName)"
        }
        return placeName
    }
}

struct ReplayState: Equatable {
    var stops: [ReplayStop]
    var currentIndex: Int = 0
    var playing: Bool = false
    var segmentProgress: Double = 1.0
    var showHud: Bool = false
}
