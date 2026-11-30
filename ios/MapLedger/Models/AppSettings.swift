import Foundation
import Observation
import SwiftUI

enum ThemeMode: String, CaseIterable, Identifiable {
    case system = "跟随系统"
    case light = "浅色"
    case dark = "深色"
    var id: String { rawValue }

    var colorScheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

enum AccentPreset: String, CaseIterable, Identifiable {
    case terracotta = "赤陶暖橙"
    case mint = "松烟青绿"
    case blue = "钢笔靛蓝"
    case amber = "焦糖琥珀"
    case rose = "干枯玫瑰"
    var id: String { rawValue }

    var color: Color {
        switch self {
        case .terracotta: Color(red: 0.784, green: 0.392, blue: 0.259)
        case .mint: Color(red: 0.247, green: 0.490, blue: 0.388)
        case .blue: Color(red: 0.294, green: 0.404, blue: 0.557)
        case .amber: Color(red: 0.722, green: 0.490, blue: 0.184)
        case .rose: Color(red: 0.722, green: 0.365, blue: 0.435)
        }
    }
}

enum MapStyleMode: String, CaseIterable, Identifiable {
    case standard = "标准"
    case satellite = "卫星"
    var id: String { rawValue }
}

enum WalkerAvatar: String, CaseIterable, Identifiable {
    case shiba = "柴犬"
    case cat = "小猫"
    case traveler = "旅人"
    var id: String { rawValue }

    var emoji: String {
        switch self {
        case .shiba: "🐶"
        case .cat: "🐱"
        case .traveler: "🚶"
        }
    }

    var next: WalkerAvatar {
        let all = Self.allCases
        let idx = all.firstIndex(of: self) ?? 0
        return all[(idx + 1) % all.count]
    }
}

@MainActor
@Observable
final class SettingsStore {
    private enum Keys {
        static let themeMode = "ml_theme_mode"
        static let accent = "ml_accent"
        static let searchRadiusM = "ml_search_radius"
        static let mapStyle = "ml_map_style"
        static let monthlyBudgetCents = "ml_monthly_budget"
        static let billingStartDay = "ml_billing_start_day"
        static let hapticsEnabled = "ml_haptics"
        static let pureMapMode = "ml_pure_map_mode"
        static let walkerAvatar = "ml_walker_avatar"
        static let primaryCurrency = "ml_primary_currency"
        static let secondaryCurrency = "ml_secondary_currency"
        static let glassBlurEnabled = "ml_glass_blur_enabled"
    }

    private let defaults = UserDefaults.standard

    var themeMode: ThemeMode {
        didSet { defaults.set(themeMode.rawValue, forKey: Keys.themeMode) }
    }
    var accent: AccentPreset {
        didSet { defaults.set(accent.rawValue, forKey: Keys.accent) }
    }
    var searchRadiusM: Int {
        didSet {
            let clamped = min(max(searchRadiusM, 300), 3000)
            if clamped != searchRadiusM { searchRadiusM = clamped; return }
            defaults.set(clamped, forKey: Keys.searchRadiusM)
        }
    }
    var mapStyle: MapStyleMode {
        didSet { defaults.set(mapStyle.rawValue, forKey: Keys.mapStyle) }
    }
    var monthlyBudgetCents: Int64 {
        didSet {
            let clamped = max(0, monthlyBudgetCents)
            if clamped != monthlyBudgetCents { monthlyBudgetCents = clamped; return }
            defaults.set(clamped, forKey: Keys.monthlyBudgetCents)
        }
    }
    var billingStartDay: Int {
        didSet {
            let clamped = min(max(billingStartDay, 1), 28)
            if clamped != billingStartDay { billingStartDay = clamped; return }
            defaults.set(clamped, forKey: Keys.billingStartDay)
        }
    }
    var hapticsEnabled: Bool {
        didSet { defaults.set(hapticsEnabled, forKey: Keys.hapticsEnabled) }
    }
    var pureMapMode: Bool {
        didSet { defaults.set(pureMapMode, forKey: Keys.pureMapMode) }
    }
    var walkerAvatar: WalkerAvatar {
        didSet { defaults.set(walkerAvatar.rawValue, forKey: Keys.walkerAvatar) }
    }
    var primaryCurrency: String {
        didSet {
            let norm = CurrencyCatalog.normalize(primaryCurrency)
            if norm != primaryCurrency { primaryCurrency = norm; return }
            defaults.set(norm, forKey: Keys.primaryCurrency)
        }
    }
    var secondaryCurrency: String {
        didSet {
            let trimmed = secondaryCurrency.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            let clean = (!trimmed.isEmpty && trimmed != primaryCurrency) ? trimmed : ""
            if clean != secondaryCurrency { secondaryCurrency = clean; return }
            defaults.set(clean, forKey: Keys.secondaryCurrency)
        }
    }
    var glassBlurEnabled: Bool {
        didSet { defaults.set(glassBlurEnabled, forKey: Keys.glassBlurEnabled) }
    }

    init() {
        let d = UserDefaults.standard
        themeMode = ThemeMode(rawValue: d.string(forKey: Keys.themeMode) ?? "") ?? .system
        let rawAccent = d.string(forKey: Keys.accent) ?? ""
        accent = AccentPreset(rawValue: rawAccent) ?? .terracotta
        let radius = d.object(forKey: Keys.searchRadiusM) as? Int ?? 800
        searchRadiusM = min(max(radius, 300), 3000)
        mapStyle = MapStyleMode(rawValue: d.string(forKey: Keys.mapStyle) ?? "") ?? .standard
        monthlyBudgetCents = max(0, Int64(d.integer(forKey: Keys.monthlyBudgetCents)))
        let startDay = d.object(forKey: Keys.billingStartDay) as? Int ?? 1
        billingStartDay = min(max(startDay, 1), 28)
        hapticsEnabled = d.object(forKey: Keys.hapticsEnabled) as? Bool ?? true
        pureMapMode = d.object(forKey: Keys.pureMapMode) as? Bool ?? false
        walkerAvatar = WalkerAvatar(rawValue: d.string(forKey: Keys.walkerAvatar) ?? "") ?? .shiba
        let pCur = CurrencyCatalog.normalize(d.string(forKey: Keys.primaryCurrency) ?? "CNY")
        primaryCurrency = pCur
        let rawSec = (d.string(forKey: Keys.secondaryCurrency) ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        secondaryCurrency = (!rawSec.isEmpty && rawSec != pCur) ? rawSec : ""
        glassBlurEnabled = d.object(forKey: Keys.glassBlurEnabled) as? Bool ?? true
    }
}
