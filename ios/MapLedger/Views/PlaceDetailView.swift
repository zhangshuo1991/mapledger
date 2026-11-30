import SwiftUI

struct PlaceDetailView: View {
    let summary: PlaceSummary?
    let visits: [ExpenseItem]
    let accentColor: Color
    var primaryCurrency: String = "CNY"
    let hapticsEnabled: Bool
    let onRecordAgain: (PlaceItem) -> Void
    let onShowOnMap: (PlaceSummary) -> Void
    var onManageInstallment: ((ExpenseItem) -> Void)? = nil
    var onEditExpense: ((ExpenseItem) -> Void)? = nil

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: accentColor)

                Group {
                    if let summary {
                        ScrollView {
                            VStack(alignment: .leading, spacing: 18) {
                                VStack(alignment: .leading, spacing: 10) {
                                    CategoryBadgeView(category: summary.expenseCategory, size: 58, filled: true)
                                    Text(summary.placeName)
                                        .font(.system(.title, design: .serif).weight(.bold))
                                    let sub = [summary.expenseCategory.label, summary.isOnline ? OnlineChannels.typeName : summary.placeType]
                                        .filter { !$0.isEmpty }
                                        .joined(separator: " · ")
                                    Text(sub)
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                }
                                .padding(.horizontal, 6)

                                let curUnit = primaryCurrency == "CNY" ? "元" : primaryCurrency
                                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                                    statTile(summary.isOnline ? "下单" : "来过", "\(summary.visits)", "次")
                                    statTile("累计", LedgerFormatter.money(cents: summary.totalCents, trimZeros: true), curUnit)
                                    statTile("平均每次", LedgerFormatter.money(cents: summary.totalCents / Int64(max(1, summary.visits)), trimZeros: true), curUnit)
                                    statTile("上次", LedgerFormatter.relativeDay(summary.lastAt), "")
                                }

                                HStack(spacing: 10) {
                                    Button {
                                        Haptics.tick(hapticsEnabled)
                                        let place = PlaceItem(
                                            id: summary.placeId,
                                            name: summary.placeName,
                                            typeName: summary.placeType,
                                            category: summary.expenseCategory,
                                            coord: summary.coord,
                                            distanceM: 0,
                                            address: "",
                                            isCustom: summary.placeId.hasPrefix("pin:") || summary.placeId.hasPrefix("online:custom:"),
                                            isOnline: summary.isOnline
                                        )
                                        onRecordAgain(place)
                                    } label: {
                                        Label("再记一笔", systemImage: "plus")
                                            .font(.subheadline.weight(.semibold))
                                            .lineLimit(1)
                                            .minimumScaleFactor(0.8)
                                            .foregroundStyle(Color.white)
                                            .frame(maxWidth: .infinity)
                                            .frame(height: 44)
                                            .background(accentColor, in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous))
                                            .modifier(LiquidBadgeSheenModifier(active: true))
                                    }
                                    .buttonStyle(.plain)

                                    if !summary.isOnline {
                                        Button {
                                            Haptics.tick(hapticsEnabled)
                                            dismiss()
                                            onShowOnMap(summary)
                                        } label: {
                                            Label("在地图上看", systemImage: "map")
                                                .font(.subheadline.weight(.semibold))
                                                .lineLimit(1)
                                                .minimumScaleFactor(0.8)
                                                .foregroundStyle(.primary)
                                                .frame(maxWidth: .infinity)
                                                .frame(height: 44)
                                                .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous), interactive: true)
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }

                                VStack(alignment: .leading, spacing: 8) {
                                    Text("消费记录")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                        .padding(.leading, 4)

                                    VStack(spacing: 0) {
                                        ForEach(Array(visits.enumerated()), id: \.element.id) { idx, item in
                                            if idx > 0 { Divider().opacity(0.35).padding(.leading, 56) }
                                            ExpenseRowView(
                                                item: item,
                                                accentColor: accentColor,
                                                primaryCurrency: primaryCurrency,
                                                showTime: false,
                                                onManageInstallment: { onManageInstallment?(item) }
                                            )
                                            .padding(.horizontal, 14)
                                            .padding(.vertical, 6)
                                            .contentShape(Rectangle())
                                            .onTapGesture {
                                                Haptics.tick(hapticsEnabled)
                                                if item.isInstallment {
                                                    onManageInstallment?(item)
                                                } else {
                                                    onEditExpense?(item)
                                                }
                                            }
                                        }
                                    }
                                    .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous))
                                }
                            }
                            .padding(16)
                        }
                        .adaptiveSoftScrollEdge()
                    } else {
                        Text("未找到该地点记录")
                            .foregroundStyle(.secondary)
                    }
                }
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }

    private func statTile(_ label: String, _ value: String, _ unit: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Text(value)
                    .font(.title3.weight(.bold).monospacedDigit())
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                if !unit.isEmpty {
                    Text(unit)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous))
    }
}
