import SwiftUI
import UIKit

struct PersonaPosterView: View {
    let report: FootprintReport
    let walkerAvatar: WalkerAvatar

    private var palette: PersonaPalette { report.persona.palette }

    var body: some View {
        ZStack {
            LinearGradient(
                colors: [
                    Color(red: 0.095, green: 0.082, blue: 0.070),
                    Color(red: 0.135, green: 0.115, blue: 0.096),
                    Color(red: 0.078, green: 0.068, blue: 0.058),
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )

            RadialGradient(
                colors: [palette.primary.opacity(0.56), .clear],
                center: .topLeading,
                startRadius: 20,
                endRadius: 340
            )

            RadialGradient(
                colors: [palette.secondary.opacity(0.44), .clear],
                center: .bottomTrailing,
                startRadius: 20,
                endRadius: 320
            )

            VStack(alignment: .leading, spacing: 18) {
                headerRow
                heroSection
                metricsGrid
                if !report.categories.isEmpty {
                    categoriesSection
                }
                if !report.timeline.isEmpty {
                    highlightsSection
                }
                footerRow
            }
            .padding(24)
            .background {
                RoundedRectangle(cornerRadius: 28, style: .continuous)
                    .fill(Color.white.opacity(0.08))
                    .overlay {
                        RoundedRectangle(cornerRadius: 28, style: .continuous)
                            .fill(
                                LinearGradient(
                                    colors: [
                                        palette.primary.opacity(0.16),
                                        Color.clear,
                                        palette.secondary.opacity(0.16),
                                    ],
                                    startPoint: .topLeading,
                                    endPoint: .bottomTrailing
                                )
                            )
                    }
                    .overlay {
                        RoundedRectangle(cornerRadius: 28, style: .continuous)
                            .strokeBorder(
                                LinearGradient(
                                    colors: [
                                        Color.white.opacity(0.55),
                                        palette.primary.opacity(0.55),
                                        palette.secondary.opacity(0.45),
                                        Color.white.opacity(0.25),
                                    ],
                                    startPoint: .topLeading,
                                    endPoint: .bottomTrailing
                                ),
                                lineWidth: 1.4
                            )
                    }
            }
            .padding(20)
        }
        .frame(width: 390)
        .clipShape(RoundedRectangle(cornerRadius: 34, style: .continuous))
    }

    private var headerRow: some View {
        HStack(spacing: 8) {
            HStack(spacing: 6) {
                Image(systemName: "point.topleft.down.to.point.bottomright.curvepath.fill")
                    .font(.caption.weight(.bold))
                Text("MapLedger")
                    .font(.caption.weight(.bold))
            }
            .foregroundStyle(Color.white)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(Color.white.opacity(0.14), in: Capsule())

            Text(report.persona.rarity.rawValue)
                .font(.caption2.weight(.black))
                .foregroundStyle(Color.white)
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .background(
                    LinearGradient(
                        colors: [palette.primary, palette.secondary],
                        startPoint: .leading,
                        endPoint: .trailing
                    ),
                    in: Capsule()
                )

            Spacer()

            Text(report.periodText)
                .font(.caption2.monospacedDigit())
                .foregroundStyle(Color.white.opacity(0.74))
                .lineLimit(1)
        }
    }

    private var heroSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 14) {
                ZStack {
                    Circle()
                        .fill(
                            LinearGradient(
                                colors: [palette.primary, palette.secondary],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            )
                        )
                        .frame(width: 54, height: 54)
                        .overlay(Circle().strokeBorder(Color.white.opacity(0.45), lineWidth: 1.2))
                    Image(systemName: report.persona.symbol)
                        .font(.title3.weight(.bold))
                        .foregroundStyle(Color.white)
                }

                VStack(alignment: .leading, spacing: 3) {
                    Text(report.persona.badge)
                        .font(.system(.title2, design: .serif).weight(.heavy))
                        .foregroundStyle(Color(red: 0.98, green: 0.96, blue: 0.92))
                    Text(report.persona.tagline)
                        .font(.caption.weight(.medium))
                        .foregroundStyle(Color(red: 0.98, green: 0.96, blue: 0.92).opacity(0.78))
                        .fixedSize(horizontal: false, vertical: true)
                }
            }

            Text(report.persona.narrative)
                .font(.subheadline)
                .foregroundStyle(Color.white.opacity(0.92))
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 2)
        }
    }

    private var metricsGrid: some View {
        HStack(spacing: 8) {
            ForEach(report.metrics.prefix(3)) { m in
                VStack(alignment: .leading, spacing: 3) {
                    Text(m.label)
                        .font(.caption2)
                        .foregroundStyle(Color.white.opacity(0.68))
                        .lineLimit(1)
                    Text(m.value)
                        .font(.subheadline.weight(.bold).monospacedDigit())
                        .foregroundStyle(Color.white)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 10)
                .padding(.vertical, 10)
                .background(Color.white.opacity(0.10), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 14, style: .continuous)
                        .strokeBorder(Color.white.opacity(0.20), lineWidth: 0.75)
                )
            }
        }
    }

    private var categoriesSection: some View {
        let totalPct = max(1.0, report.categories.reduce(0.0) { $0 + Double($1.percent) })
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 2) {
                ForEach(report.categories) { cat in
                    RoundedRectangle(cornerRadius: 4)
                        .fill(cat.category.color)
                        .frame(width: max(8, 270 * CGFloat(cat.percent) / CGFloat(totalPct)), height: 8)
                }
            }
            .clipShape(Capsule())

            HStack(spacing: 10) {
                ForEach(report.categories.prefix(4)) { cat in
                    HStack(spacing: 4) {
                        Circle().fill(cat.category.color).frame(width: 7, height: 7)
                        Text("\(cat.label) \(cat.percent)%")
                            .font(.caption2.weight(.medium))
                            .foregroundStyle(Color.white.opacity(0.84))
                            .lineLimit(1)
                    }
                }
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(Color.white.opacity(0.16), lineWidth: 0.75)
        )
    }

    private var highlightsSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("足迹高光")
                .font(.caption2.weight(.semibold))
                .foregroundStyle(Color.white.opacity(0.65))
            ForEach(report.timeline.suffix(3).reversed()) { entry in
                HStack(spacing: 8) {
                    CategoryBadgeView(category: entry.category, size: 28, filled: true)
                    Text(entry.placeName)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Color.white)
                        .lineLimit(1)
                    Spacer()
                    Text(entry.subtitle)
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(Color.white.opacity(0.75))
                        .lineLimit(1)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 7)
                .background(Color.white.opacity(0.07), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
        }
    }

    private var footerRow: some View {
        HStack {
            HStack(spacing: 5) {
                Image(systemName: walkerAvatar == .traveler ? "figure.walk" : "pawprint.fill")
                    .font(.caption2)
                Text("漫游伙伴：\(walkerAvatar.rawValue)")
                    .font(.caption2.weight(.medium))
            }
            .foregroundStyle(Color.white.opacity(0.78))

            Spacer()

            Text("100% 本地离线生成 · 地图足迹账本")
                .font(.caption2)
                .foregroundStyle(Color.white.opacity(0.56))
        }
        .padding(.top, 4)
    }
}

@MainActor
enum PersonaPosterRenderer {
    static func render(report: FootprintReport, walkerAvatar: WalkerAvatar) -> UIImage? {
        let renderer = ImageRenderer(content: PersonaPosterView(report: report, walkerAvatar: walkerAvatar))
        renderer.scale = 3.0
        renderer.isOpaque = false
        return renderer.uiImage
    }
}
