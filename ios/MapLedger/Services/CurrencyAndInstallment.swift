import Foundation

struct CurrencyInfo: Identifiable, Hashable, Sendable {
    var id: String { code }
    let code: String
    let symbol: String
    let nameZh: String
    let zeroDecimals: Bool
    let baseUnitsPerUsd: Double
}

enum CurrencyCatalog {
    static let all: [CurrencyInfo] = [
        CurrencyInfo(code: "CNY", symbol: "¥", nameZh: "人民币", zeroDecimals: false, baseUnitsPerUsd: 7.25),
        CurrencyInfo(code: "USD", symbol: "$", nameZh: "美元", zeroDecimals: false, baseUnitsPerUsd: 1.00),
        CurrencyInfo(code: "EUR", symbol: "€", nameZh: "欧元", zeroDecimals: false, baseUnitsPerUsd: 0.92),
        CurrencyInfo(code: "GBP", symbol: "£", nameZh: "英镑", zeroDecimals: false, baseUnitsPerUsd: 0.79),
        CurrencyInfo(code: "JPY", symbol: "¥", nameZh: "日元", zeroDecimals: true, baseUnitsPerUsd: 154.0),
        CurrencyInfo(code: "HKD", symbol: "HK$", nameZh: "港币", zeroDecimals: false, baseUnitsPerUsd: 7.78),
        CurrencyInfo(code: "MXN", symbol: "MX$", nameZh: "墨西哥比索", zeroDecimals: false, baseUnitsPerUsd: 20.1),
        CurrencyInfo(code: "COP", symbol: "COL$", nameZh: "哥伦比亚比索", zeroDecimals: true, baseUnitsPerUsd: 4350.0),
        CurrencyInfo(code: "ARS", symbol: "AR$", nameZh: "阿根廷比索", zeroDecimals: false, baseUnitsPerUsd: 1005.0),
        CurrencyInfo(code: "CLP", symbol: "CL$", nameZh: "智利比索", zeroDecimals: true, baseUnitsPerUsd: 975.0),
        CurrencyInfo(code: "KRW", symbol: "₩", nameZh: "韩元", zeroDecimals: true, baseUnitsPerUsd: 1395.0),
        CurrencyInfo(code: "SGD", symbol: "S$", nameZh: "新加坡元", zeroDecimals: false, baseUnitsPerUsd: 1.34),
        CurrencyInfo(code: "AUD", symbol: "A$", nameZh: "澳元", zeroDecimals: false, baseUnitsPerUsd: 1.54),
        CurrencyInfo(code: "CAD", symbol: "C$", nameZh: "加元", zeroDecimals: false, baseUnitsPerUsd: 1.40),
        CurrencyInfo(code: "TWD", symbol: "NT$", nameZh: "新台币", zeroDecimals: false, baseUnitsPerUsd: 32.4),
    ]

    private static let byCode: [String: CurrencyInfo] = Dictionary(uniqueKeysWithValues: all.map { ($0.code, $0) })
    private static let ratesKey = "ml_fx_rates_json"
    private static let updatedKey = "ml_fx_updated_at"
    private static let refreshTTL: TimeInterval = 12 * 3600

    private static let intFmt: NumberFormatter = {
        let f = NumberFormatter()
        f.numberStyle = .decimal
        f.maximumFractionDigits = 0
        return f
    }()

    private static let decFmt: NumberFormatter = {
        let f = NumberFormatter()
        f.numberStyle = .decimal
        f.minimumFractionDigits = 2
        f.maximumFractionDigits = 2
        return f
    }()

    static func normalize(_ raw: String?) -> String {
        let up = (raw ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        return byCode[up] != nil ? up : "CNY"
    }

    static func info(for code: String?) -> CurrencyInfo {
        byCode[normalize(code)] ?? byCode["CNY"]!
    }

    static func symbol(for code: String?) -> String {
        info(for: code).symbol
    }

    static func currencyForCountryCode(_ iso2: String?) -> String? {
        switch (iso2 ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
        case "CN", "CHN": return "CNY"
        case "US", "USA", "PR", "EC", "SV", "PA": return "USD"
        case "ES", "FR", "DE", "IT", "PT", "NL", "BE", "AT", "IE", "FI", "GR": return "EUR"
        case "GB", "UK": return "GBP"
        case "JP": return "JPY"
        case "HK", "MO": return "HKD"
        case "TW": return "TWD"
        case "KR": return "KRW"
        case "MX": return "MXN"
        case "CO": return "COP"
        case "AR": return "ARS"
        case "CL": return "CLP"
        case "SG": return "SGD"
        case "AU": return "AUD"
        case "CA": return "CAD"
        default: return nil
        }
    }

    static func cachedRates() -> [String: Double] {
        guard let data = UserDefaults.standard.data(forKey: ratesKey),
              let dict = try? JSONDecoder().decode([String: Double].self, from: data)
        else { return [:] }
        return dict
    }

    static func lastUpdatedDate() -> Date? {
        let ts = UserDefaults.standard.double(forKey: updatedKey)
        return ts > 0 ? Date(timeIntervalSince1970: ts) : nil
    }

    @discardableResult
    static func refreshIfStale(force: Bool = false) async -> Bool {
        let last = UserDefaults.standard.double(forKey: updatedKey)
        let now = Date().timeIntervalSince1970
        let cached = cachedRates()
        if !force, now - last < refreshTTL, !cached.isEmpty {
            return true
        }
        guard let url = URL(string: "https://open.er-api.com/v6/latest/USD") else { return false }
        var req = URLRequest(url: url, timeoutInterval: 6)
        req.httpMethod = "GET"
        do {
            let (data, _) = try await URLSession.shared.data(for: req)
            if let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
               let rawRates = root["rates"] as? [String: Any] {
                var next: [String: Double] = [:]
                for item in all {
                    if let v = rawRates[item.code] as? Double, v > 0 {
                        next[item.code] = v
                    } else if let n = rawRates[item.code] as? NSNumber, n.doubleValue > 0 {
                        next[item.code] = n.doubleValue
                    }
                }
                guard !next.isEmpty else { return false }
                let encoded = try JSONEncoder().encode(next)
                UserDefaults.standard.set(encoded, forKey: ratesKey)
                UserDefaults.standard.set(Date().timeIntervalSince1970, forKey: updatedKey)
                return true
            }
        } catch {
            return false
        }
        return false
    }

    static func rate(from fromCode: String, to toCode: String, rates: [String: Double]? = nil) -> Double {
        let from = normalize(fromCode)
        let to = normalize(toCode)
        if from == to { return 1.0 }
        let map = rates ?? cachedRates()
        let fromPerUsd = map[from] ?? info(for: from).baseUnitsPerUsd
        let toPerUsd = map[to] ?? info(for: to).baseUnitsPerUsd
        guard fromPerUsd > 0, toPerUsd > 0 else { return 1.0 }
        return toPerUsd / fromPerUsd
    }

    static func convertCents(_ originalCents: Int64, from fromCode: String, to toCode: String) -> Int64 {
        guard originalCents > 0 else { return 0 }
        let r = rate(from: fromCode, to: toCode)
        return max(1, Int64((Double(originalCents) * r).rounded()))
    }

    static func formatOriginal(cents: Int64, code: String?) -> String {
        let c = info(for: code)
        let absVal = abs(cents)
        let sign = cents < 0 ? "-" : ""
        let formatted: String
        if c.zeroDecimals {
            formatted = intFmt.string(from: NSNumber(value: absVal / 100)) ?? "\(absVal / 100)"
        } else {
            formatted = decFmt.string(from: NSNumber(value: Double(absVal) / 100.0)) ?? String(format: "%.2f", Double(absVal) / 100.0)
        }
        return "\(sign)\(c.symbol)\(formatted)"
    }

    static func installmentThresholdCents(for code: String?) -> Int64 {
        switch normalize(code) {
        case "CNY": return 50_000
        case "USD", "EUR", "GBP", "AUD", "CAD", "SGD": return 10_000
        case "HKD", "TWD": return 50_000
        case "JPY": return 1_000_000
        case "KRW": return 10_000_000
        case "MXN": return 150_000
        case "COP", "CLP": return 30_000_000
        case "ARS": return 10_000_000
        default: return 50_000
        }
    }
}

struct InstallmentPlan: Sendable {
    let count: Int
    let perPeriodAmounts: [Int64]
    let totalRepayCents: Int64
    let feeCents: Int64
    let feePercent: Double
}

enum InstallmentEngine {
    static let quickCounts: [Int] = [3, 6, 12, 24]

    static func computePlan(principalCents: Int64, count: Int, customPerPeriodCents: Int64? = nil) -> InstallmentPlan {
        let n = min(max(count, 1), 36)
        if n == 1 || principalCents <= 0 {
            let safe = max(0, principalCents)
            return InstallmentPlan(count: 1, perPeriodAmounts: [safe], totalRepayCents: safe, feeCents: 0, feePercent: 0)
        }
        let amounts: [Int64]
        if let custom = customPerPeriodCents, custom > 0 {
            amounts = Array(repeating: custom, count: n)
        } else {
            let base = principalCents / Int64(n)
            let rem = Int(principalCents % Int64(n))
            amounts = (0..<n).map { idx in idx == 0 ? base + Int64(rem) : base }
        }
        let total = amounts.reduce(0, +)
        let fee = max(0, total - principalCents)
        let pct = principalCents > 0 ? (Double(fee) * 100.0 / Double(principalCents)) : 0
        return InstallmentPlan(
            count: n,
            perPeriodAmounts: amounts,
            totalRepayCents: total,
            feeCents: fee,
            feePercent: (pct * 10.0).rounded() / 10.0
        )
    }

    static func addMonths(to date: Date, months: Int) -> Date {
        guard months != 0 else { return date }
        return Calendar(identifier: .gregorian).date(byAdding: .month, value: months, to: date) ?? date
    }

    static func shouldOfferInstallment(originalCents: Int64, currencyCode: String, category: ExpenseCategory) -> Bool {
        guard originalCents > 0 else { return false }
        let base = CurrencyCatalog.installmentThresholdCents(for: currencyCode)
        let mult: Int64
        switch category {
        case .food, .life, .fun: mult = 3
        default: mult = 1
        }
        return originalCents >= base * mult
    }
}
