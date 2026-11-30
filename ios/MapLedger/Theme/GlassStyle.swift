import SwiftUI
import UIKit

enum DesignMetrics {
    static let topControlHeight: CGFloat = 38
    static let sheetBarHeight: CGFloat = 40
    static let ledgerFilterHeight: CGFloat = 36
    static let compactActionHeight: CGFloat = 42

    enum CornerRadius {
        static let sheet: CGFloat = 28
        static let card: CGFloat = 22
        static let tile: CGFloat = 16
        static let field: CGFloat = 12
        static let tag: CGFloat = 6
    }
}

struct AdaptiveGlassGroup<Content: View>: View {
    var spacing: CGFloat = 8
    @ViewBuilder var content: () -> Content

    var body: some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            GlassEffectContainer(spacing: spacing) {
                content()
            }
        } else {
            content()
        }
        #else
        content()
        #endif
    }
}

struct AdaptiveGlassModifier<S: InsettableShape>: ViewModifier {
    let shape: S
    var strong: Bool = false
    var tint: Color? = nil
    var interactive: Bool = false
    @Environment(\.colorScheme) private var scheme
    @AppStorage("ml_glass_blur_enabled") private var glassBlurEnabled: Bool = true

    func body(content: Content) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), glassBlurEnabled {
            content
                .glassEffect(
                    {
                        var g = Glass.regular
                        if let tint { g = g.tint(tint) }
                        if interactive { g = g.interactive() }
                        return g
                    }(),
                    in: shape
                )
        } else {
            fallbackGlass(content)
        }
        #else
        fallbackGlass(content)
        #endif
    }

    @ViewBuilder
    private func fallbackGlass(_ content: Content) -> some View {
        let warmLight = Color(red: 0.992, green: 0.986, blue: 0.972)
        let warmDark = Color(red: 0.118, green: 0.110, blue: 0.098)
        let fillAlpha: Double = glassBlurEnabled ? (strong ? 0.90 : 0.78) : (strong ? 0.97 : 0.93)
        let borderColor: Color = {
            if tint != nil {
                return Color.white.opacity(0.26)
            }
            return scheme == .dark
                ? Color(red: 0.96, green: 0.94, blue: 0.90).opacity(0.18)
                : Color(red: 0.16, green: 0.14, blue: 0.11).opacity(0.10)
        }()

        content
            .background {
                if let tint {
                    shape.fill(tint.opacity(0.90))
                } else {
                    shape.fill(scheme == .dark ? warmDark.opacity(fillAlpha) : warmLight.opacity(fillAlpha))
                        .background {
                            if glassBlurEnabled {
                                shape.fill(strong ? Material.regularMaterial : Material.ultraThinMaterial)
                            }
                        }
                }
            }
            .overlay {
                shape.strokeBorder(borderColor, lineWidth: 0.75)
                    .allowsHitTesting(false)
            }
            .shadow(color: Color.black.opacity(strong ? 0.12 : 0.06), radius: strong ? 14 : 8, x: 0, y: strong ? 6 : 3)
    }
}

extension View {
    func mapLedgerGlass<S: InsettableShape>(
        in shape: S,
        strong: Bool = false,
        tint: Color? = nil,
        interactive: Bool = false
    ) -> some View {
        modifier(AdaptiveGlassModifier(shape: shape, strong: strong, tint: tint, interactive: interactive))
    }

    @ViewBuilder
    func adaptiveGlassID(_ id: String, in namespace: Namespace.ID) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.glassEffectID(id, in: namespace)
        } else {
            self
        }
        #else
        self
        #endif
    }

    @ViewBuilder
    func adaptiveSoftScrollEdge() -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            self.scrollEdgeEffectStyle(.soft, for: .all)
        } else {
            self
        }
        #else
        self
        #endif
    }

    @ViewBuilder
    func adaptiveGlassButton(prominent: Bool = false) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            if prominent {
                self.buttonStyle(.glassProminent)
            } else {
                self.buttonStyle(.glass)
            }
        } else {
            self
        }
        #else
        self
        #endif
    }
}

struct AmbientLiquidCanvas: View {
    let accent: Color
    @Environment(\.colorScheme) private var scheme
    @AppStorage("ml_glass_blur_enabled") private var glassBlurEnabled: Bool = true

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 24.0, paused: !glassBlurEnabled)) { timeline in
            let t = glassBlurEnabled ? timeline.date.timeIntervalSinceReferenceDate : 0.0
            let dx = Float(sin(t * 0.45) * 0.12)
            let dy = Float(cos(t * 0.38) * 0.10)
            let baseBg: Color = scheme == .dark
                ? Color(red: 0.078, green: 0.075, blue: 0.067)
                : Color(red: 0.973, green: 0.965, blue: 0.945)
            let mistA = accent.opacity(scheme == .dark ? 0.24 : 0.16)
            let mistB = Color(red: 0.84, green: 0.66, blue: 0.49).opacity(scheme == .dark ? 0.18 : 0.14)
            let mistC = Color(red: 0.49, green: 0.65, blue: 0.58).opacity(scheme == .dark ? 0.16 : 0.12)

            MeshGradient(
                width: 3,
                height: 3,
                points: [
                    SIMD2(0.0, 0.0), SIMD2(0.5 + dx * 0.5, 0.0), SIMD2(1.0, 0.0),
                    SIMD2(0.0, 0.5 - dy * 0.5), SIMD2(0.5 + dx, 0.5 + dy), SIMD2(1.0, 0.5 + dy * 0.5),
                    SIMD2(0.0, 1.0), SIMD2(0.5 - dx * 0.5, 1.0), SIMD2(1.0, 1.0),
                ],
                colors: [
                    mistA, baseBg, mistB,
                    baseBg, mistC, mistA,
                    mistB, baseBg, mistC,
                ]
            )
            .ignoresSafeArea()
        }
    }
}

struct ProgressiveEdgeBlur: View {
    let edge: VerticalEdge
    var height: CGFloat = 88

    var body: some View {
        Rectangle()
            .fill(.ultraThinMaterial)
            .frame(height: height)
            .mask {
                LinearGradient(
                    colors: edge == .top
                        ? [Color.black.opacity(0.92), Color.black.opacity(0.42), .clear]
                        : [.clear, Color.black.opacity(0.42), Color.black.opacity(0.92)],
                    startPoint: .top,
                    endPoint: .bottom
                )
            }
            .allowsHitTesting(false)
    }
}

enum Haptics {
    static func tick(_ enabled: Bool = true) {
        guard enabled else { return }
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }

    static func confirm(_ enabled: Bool = true) {
        guard enabled else { return }
        UINotificationFeedbackGenerator().notificationOccurred(.success)
    }

    static func reject(_ enabled: Bool = true) {
        guard enabled else { return }
        UINotificationFeedbackGenerator().notificationOccurred(.error)
    }
}

enum LedgerFormatter {
    private static let timeFmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "HH:mm"
        return f
    }()

    private static let hmsFmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "HH:mm:ss"
        return f
    }()

    private static let dayHeaderFmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "M月d日 EEEE"
        return f
    }()

    private static let fullDateFmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "yyyy年M月d日"
        return f
    }()

    private static let mdTimeFmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "M月d日 HH:mm"
        return f
    }()

    private static let fullDateTimeFmt: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "zh_CN")
        f.dateFormat = "yyyy年M月d日  HH:mm:ss"
        return f
    }()

    static func money(cents: Int64, trimZeros: Bool = false) -> String {
        let yuan = Double(cents) / 100.0
        if trimZeros, cents % 100 == 0 {
            return String(cents / 100)
        }
        let raw = String(format: "%.2f", yuan)
        if trimZeros {
            return raw.replacingOccurrences(of: "\\.?0+$", with: "", options: .regularExpression)
        }
        return raw
    }

    static func moneyYuan(_ yuan: Double) -> String {
        money(cents: Int64((yuan * 100.0).rounded()), trimZeros: true)
    }

    static func distance(_ meters: Int) -> String {
        if meters < 10 { return "就在这" }
        if meters < 1000 { return "\(meters)m" }
        return String(format: "%.1fkm", Double(meters) / 1000.0)
    }

    static func relativeDay(_ date: Date, now: Date = Date()) -> String {
        let cal = Calendar(identifier: .gregorian)
        let todayStart = cal.startOfDay(for: now)
        let targetStart = cal.startOfDay(for: date)
        let diff = cal.dateComponents([.day], from: targetStart, to: todayStart).day ?? 0
        switch diff {
        case 0: return "今天"
        case 1: return "昨天"
        case 2: return "前天"
        case 3...6: return "\(diff)天前"
        default: return fullDateFmt.string(from: date)
        }
    }

    static func hm(_ date: Date) -> String { timeFmt.string(from: date) }
    static func hms(_ date: Date) -> String { hmsFmt.string(from: date) }
    static func dayHeader(_ date: Date) -> String { dayHeaderFmt.string(from: date) }
    static func mdTime(_ date: Date) -> String { mdTimeFmt.string(from: date) }
    static func fullDateTime(_ date: Date) -> String { fullDateTimeFmt.string(from: date) }
}

struct CategoryBadgeView: View {
    let category: ExpenseCategory
    var size: CGFloat = 40
    var filled: Bool = false

    var body: some View {
        ZStack {
            Circle()
                .fill(filled ? category.color : category.color.opacity(0.16))
            Image(systemName: category.symbolName)
                .font(.system(size: size * 0.44, weight: .semibold))
                .foregroundStyle(filled ? Color.white : category.color)
        }
        .frame(width: size, height: size)
    }
}

struct EditorialMoneyView: View {
    let cents: Int64
    var currencyCode: String = "CNY"
    var fontSize: CGFloat = 34
    var weight: Font.Weight = .bold
    var color: Color = .primary

    private static let intFmt: NumberFormatter = {
        let f = NumberFormatter()
        f.numberStyle = .decimal
        f.maximumFractionDigits = 0
        return f
    }()

    var body: some View {
        let info = CurrencyCatalog.info(for: currencyCode)
        let absCents = abs(cents)
        let sign = cents < 0 ? "-" : ""
        let intStr = Self.intFmt.string(from: NSNumber(value: absCents / 100)) ?? "\(absCents / 100)"
        let decPart = Int(absCents % 100)

        HStack(alignment: .firstTextBaseline, spacing: 2) {
            Text("\(sign)\(info.symbol)")
                .font(.system(size: fontSize * 0.62, weight: .semibold, design: .rounded))
                .foregroundStyle(color.opacity(0.75))
            Text(intStr)
                .font(.system(size: fontSize, weight: weight, design: .rounded).monospacedDigit())
                .foregroundStyle(color)
            if !info.zeroDecimals {
                Text(String(format: ".%02d", decPart))
                    .font(.system(size: fontSize * 0.64, weight: .medium, design: .rounded).monospacedDigit())
                    .foregroundStyle(color.opacity(0.54))
            }
        }
        .lineLimit(1)
        .minimumScaleFactor(0.55)
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }

    func updateUIViewController(_ uiViewController: UIActivityViewController, context: Context) {}
}
