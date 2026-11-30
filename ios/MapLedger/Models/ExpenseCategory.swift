import MapKit
import SwiftUI

enum ExpenseCategory: String, CaseIterable, Identifiable, Codable, Sendable {
    case food = "FOOD"
    case fun = "FUN"
    case shopping = "SHOPPING"
    case transport = "TRANSPORT"
    case hotel = "HOTEL"
    case health = "HEALTH"
    case life = "LIFE"
    case edu = "EDU"
    case other = "OTHER"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .food: "餐饮"
        case .fun: "娱乐"
        case .shopping: "购物"
        case .transport: "交通"
        case .hotel: "住宿"
        case .health: "医疗"
        case .life: "生活"
        case .edu: "教育"
        case .other: "其他"
        }
    }

    var color: Color {
        switch self {
        case .food: Color(red: 0.839, green: 0.478, blue: 0.337)
        case .fun: Color(red: 0.549, green: 0.478, blue: 0.663)
        case .shopping: Color(red: 0.788, green: 0.510, blue: 0.325)
        case .transport: Color(red: 0.353, green: 0.518, blue: 0.612)
        case .hotel: Color(red: 0.549, green: 0.427, blue: 0.337)
        case .health: Color(red: 0.353, green: 0.588, blue: 0.494)
        case .life: Color(red: 0.490, green: 0.545, blue: 0.435)
        case .edu: Color(red: 0.361, green: 0.431, blue: 0.569)
        case .other: Color(red: 0.580, green: 0.557, blue: 0.518)
        }
    }

    var symbolName: String {
        switch self {
        case .food: "fork.knife"
        case .fun: "film"
        case .shopping: "bag.fill"
        case .transport: "tram.fill"
        case .hotel: "bed.double.fill"
        case .health: "cross.case.fill"
        case .life: "washer.fill"
        case .edu: "book.fill"
        case .other: "mappin.circle.fill"
        }
    }

    static func from(_ raw: String?) -> ExpenseCategory {
        guard let raw = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return .other
        }
        return allCases.first { $0.rawValue.caseInsensitiveCompare(raw) == .orderedSame || $0.label == raw } ?? .other
    }

    static func from(poiCategory: MKPointOfInterestCategory?, name: String) -> ExpenseCategory {
        let lower = name.lowercased()
        if lower.contains("咖啡") || lower.contains("coffee") || lower.contains("starbucks") || lower.contains("星巴克")
            || lower.contains("瑞幸") || lower.contains("luckin") || lower.contains("奶茶") || lower.contains("茶")
            || lower.contains("火锅") || lower.contains("烧烤") || lower.contains("烤肉") || lower.contains("餐厅")
            || lower.contains("面") || lower.contains("饭") || lower.contains("食") || lower.contains("麦当劳")
            || lower.contains("肯德基") || lower.contains("烘焙") || lower.contains("面包") || lower.contains("甜品")
        {
            return .food
        }
        if lower.contains("地铁") || lower.contains("公交") || lower.contains("火车") || lower.contains("高铁")
            || lower.contains("机场") || lower.contains("加油") || lower.contains("充电") || lower.contains("停车")
        {
            return .transport
        }
        if lower.contains("酒店") || lower.contains("宾馆") || lower.contains("民宿") || lower.contains("旅馆") {
            return .hotel
        }
        if lower.contains("医院") || lower.contains("诊所") || lower.contains("药房") || lower.contains("药店")
            || lower.contains("体检") || lower.contains("口腔")
        {
            return .health
        }
        if lower.contains("影院") || lower.contains("电影") || lower.contains("剧场") || lower.contains("ktv")
            || lower.contains("酒吧") || lower.contains("livehouse") || lower.contains("乐园") || lower.contains("博物馆")
        {
            return .fun
        }
        if lower.contains("超市") || lower.contains("便利") || lower.contains("百货") || lower.contains("商场")
            || lower.contains("购物") || lower.contains("全家") || lower.contains("罗森") || lower.contains("7-eleven")
            || lower.contains("apple") || lower.contains("服饰")
        {
            return .shopping
        }
        if lower.contains("书店") || lower.contains("图书馆") || lower.contains("学校") || lower.contains("大学")
            || lower.contains("培训")
        {
            return .edu
        }
        if lower.contains("洗衣") || lower.contains("美发") || lower.contains("理发") || lower.contains("邮政")
            || lower.contains("快递") || lower.contains("宠物")
        {
            return .life
        }

        guard let poiCategory else { return .other }
        switch poiCategory {
        case .restaurant, .cafe, .bakery, .foodMarket, .brewery, .winery:
            return .food
        case .movieTheater, .theater, .nightlife, .amusementPark, .museum, .park, .zoo, .aquarium, .stadium:
            return .fun
        case .store:
            return .shopping
        case .publicTransport, .airport, .gasStation, .parking, .evCharger:
            return .transport
        case .hotel:
            return .hotel
        case .hospital, .pharmacy:
            return .health
        case .school, .university, .library:
            return .edu
        case .laundry, .postOffice, .bank, .atm, .fitnessCenter, .spa:
            return .life
        default:
            return .other
        }
    }
}
