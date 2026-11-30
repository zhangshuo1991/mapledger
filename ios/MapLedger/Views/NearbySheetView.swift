import SwiftUI
import UIKit

enum SheetDetent: Int {
    case expanded = 0
    case mid = 1
    case peek = 2
    case hidden = 3

    static func offsetY(for target: SheetDetent, containerHeight: CGFloat) -> CGFloat {
        switch target {
        case .expanded: return max(112, containerHeight * 0.15)
        case .mid: return containerHeight * 0.44
        case .peek: return max(containerHeight * 0.62, containerHeight - min(240, containerHeight * 0.36))
        case .hidden: return containerHeight + 40
        }
    }
}

struct NearbySheetView: View {
    @Binding var detent: SheetDetent
    let containerHeight: CGFloat
    var bottomInset: CGFloat = 0
    let nearbyLoading: Bool
    let nearbyPlaces: [PlaceItem]
    let nearbyError: String?
    let searchQuery: String
    let searchLoading: Bool
    let searchResults: [PlaceItem]
    let searchError: String?
    let locationDenied: Bool
    let pinBusy: Bool
    let accentColor: Color
    let hapticsEnabled: Bool
    let visits: (String) -> Int
    let categoryOf: (PlaceItem) -> ExpenseCategory
    let onPlaceTap: (PlaceItem) -> Void
    let onSearchResultTap: (PlaceItem) -> Void
    let onSearchQueryChange: (String) -> Void
    let onSearchClear: () -> Void
    let onOpenOnlinePicker: () -> Void
    let onOpenTransitPicker: () -> Void
    let onCreateCustomPlace: (String) -> Void
    let onPinHere: () -> Void
    let onRetry: () -> Void

    @FocusState private var searchFocused: Bool
    @GestureState private var dragDelta: CGFloat = 0

    private var searching: Bool {
        !searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    func offsetY(for target: SheetDetent) -> CGFloat {
        SheetDetent.offsetY(for: target, containerHeight: containerHeight)
    }

    var body: some View {
        let baseY = offsetY(for: detent)
        let currentY = max(offsetY(for: .expanded) - 16, baseY + dragDelta)
        let visibleTop = min(currentY, containerHeight + bottomInset)
        let hiddenOffset = max(0, currentY - visibleTop)
        let sheetHeight = max(0, containerHeight + bottomInset - visibleTop)

        VStack(spacing: 0) {
            Spacer(minLength: 0)
            VStack(spacing: 0) {
                VStack(spacing: 8) {
                    Capsule()
                        .fill(Color.secondary.opacity(0.45))
                        .frame(width: 36, height: 5)
                        .padding(.top, 9)

                    HStack(spacing: 8) {
                        HStack(spacing: 8) {
                            Image(systemName: "magnifyingglass")
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                            TextField("搜地点…", text: Binding(
                                get: { searchQuery },
                                set: { onSearchQueryChange($0) }
                            ))
                            .font(.subheadline)
                            .focused($searchFocused)
                            .submitLabel(.search)
                            .onChange(of: searchFocused) { _, focused in
                                if focused && detent.rawValue >= SheetDetent.peek.rawValue {
                                    withAnimation(.spring(response: 0.35, dampingFraction: 0.86)) {
                                        detent = .mid
                                    }
                                }
                            }

                            if searchLoading {
                                ProgressView().controlSize(.small)
                            } else if !searchQuery.isEmpty {
                                Button {
                                    searchFocused = false
                                    onSearchClear()
                                } label: {
                                    Image(systemName: "xmark.circle.fill")
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                        .frame(width: 36, height: 36)
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.leading, 12)
                        .padding(.trailing, searchQuery.isEmpty || searchLoading ? 12 : 4)
                        .frame(height: DesignMetrics.sheetBarHeight)
                        .background(Color.secondary.opacity(0.11), in: Capsule())

                        Button {
                            Haptics.tick(hapticsEnabled)
                            searchFocused = false
                            onPinHere()
                        } label: {
                            Group {
                                if pinBusy {
                                    ProgressView().tint(.white).controlSize(.small)
                                } else {
                                    Image(systemName: "mappin.and.ellipse")
                                        .font(.subheadline.weight(.semibold))
                                }
                            }
                            .foregroundStyle(Color.white)
                            .frame(width: DesignMetrics.sheetBarHeight, height: DesignMetrics.sheetBarHeight)
                            .background(accentColor, in: Circle())
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        Button {
                            Haptics.tick(hapticsEnabled)
                            searchFocused = false
                            withAnimation(.spring(response: 0.35, dampingFraction: 0.86)) {
                                detent = .hidden
                            }
                        } label: {
                            Image(systemName: "chevron.down")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .frame(width: DesignMetrics.sheetBarHeight, height: DesignMetrics.sheetBarHeight)
                                .background(Color.secondary.opacity(0.11), in: Circle())
                                .frame(minWidth: 44, minHeight: 44)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }

                    HStack(spacing: 8) {
                        Button {
                            Haptics.tick(hapticsEnabled)
                            searchFocused = false
                            onOpenOnlinePicker()
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "bag.fill")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(accentColor)
                                Text("线上")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.primary)
                            }
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .padding(.horizontal, 12)
                            .frame(height: 32)
                            .background(Color.secondary.opacity(0.11), in: Capsule())
                        }
                        .buttonStyle(.plain)

                        Button {
                            Haptics.tick(hapticsEnabled)
                            searchFocused = false
                            onOpenTransitPicker()
                        } label: {
                            HStack(spacing: 4) {
                                Image(systemName: "airplane")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(accentColor)
                                Text("出行")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.primary)
                            }
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .padding(.horizontal, 12)
                            .frame(height: 32)
                            .background(Color.secondary.opacity(0.11), in: Capsule())
                        }
                        .buttonStyle(.plain)

                        Spacer(minLength: 0)
                    }

                    if let warn = warnMessage {
                        HStack(spacing: 8) {
                            Text(warn)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(2)
                            Spacer(minLength: 4)
                            if !searching && locationDenied {
                                Button("去开启") {
                                    Haptics.tick(hapticsEnabled)
                                    if let url = URL(string: UIApplication.openSettingsURLString) {
                                        UIApplication.shared.open(url)
                                    }
                                }
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(accentColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background(accentColor.opacity(0.14), in: Capsule())
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 4)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 10)
                .contentShape(Rectangle())
                .gesture(
                    DragGesture(minimumDistance: 6)
                        .updating($dragDelta) { value, state, _ in
                            state = value.translation.height
                        }
                        .onEnded { value in
                            let predicted = baseY + value.predictedEndTranslation.height
                            let targets: [(SheetDetent, CGFloat)] = [
                                (.expanded, offsetY(for: .expanded)),
                                (.mid, offsetY(for: .mid)),
                                (.peek, offsetY(for: .peek)),
                                (.hidden, offsetY(for: .hidden)),
                            ]
                            let closest = targets.min(by: { abs($0.1 - predicted) < abs($1.1 - predicted) })?.0 ?? .peek
                            withAnimation(.spring(response: 0.34, dampingFraction: 0.85)) {
                                detent = closest
                            }
                        }
                )

                Divider().opacity(0.35)

                ScrollView {
                    LazyVStack(spacing: 0) {
                        if searching {
                            let trimmed = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
                            if searchLoading && searchResults.isEmpty {
                                skeletonRows(4)
                            } else if let err = searchError, searchResults.isEmpty {
                                errorView(err) { onSearchQueryChange(searchQuery) }
                            } else {
                                if !searchLoading && searchResults.isEmpty {
                                    VStack(spacing: 6) {
                                        Image(systemName: "mappin.slash")
                                            .font(.title3)
                                            .foregroundStyle(.secondary)
                                        Text("地图暂未收录「\(trimmed)」")
                                            .font(.subheadline)
                                            .foregroundStyle(.secondary)
                                    }
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 18)
                                } else {
                                    ForEach(searchResults) { place in
                                        placeRow(place) {
                                            searchFocused = false
                                            onSearchResultTap(place)
                                        }
                                    }
                                }
                                if !trimmed.isEmpty {
                                    customCreateRow(name: trimmed) {
                                        searchFocused = false
                                        onCreateCustomPlace(trimmed)
                                    }
                                }
                            }
                        } else {
                            if nearbyLoading && nearbyPlaces.isEmpty {
                                skeletonRows(6)
                            } else if let err = nearbyError, nearbyPlaces.isEmpty {
                                errorView(err, onRetry: onRetry)
                            } else {
                                ForEach(nearbyPlaces) { place in
                                    placeRow(place) { onPlaceTap(place) }
                                }
                            }
                        }
                    }
                    .padding(.bottom, max(24, bottomInset + 16))
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: sheetHeight)
            .mapLedgerGlass(in: UnevenRoundedRectangle(topLeadingRadius: DesignMetrics.CornerRadius.sheet, topTrailingRadius: DesignMetrics.CornerRadius.sheet, style: .continuous), strong: true)
        }
        .ignoresSafeArea(edges: .bottom)
        .offset(y: hiddenOffset)
    }

    private var warnMessage: String? {
        if searching, let err = searchError, !searchResults.isEmpty { return err }
        if !searching, let err = nearbyError, !nearbyPlaces.isEmpty { return err }
        if !searching, locationDenied { return "未开启定位，可拖动地图或直接搜地点" }
        return nil
    }

    private func placeRow(_ place: PlaceItem, action: @escaping () -> Void) -> some View {
        let cat = categoryOf(place)
        let v = visits(place.id)
        return Button {
            Haptics.tick(hapticsEnabled)
            action()
        } label: {
            HStack(spacing: 14) {
                CategoryBadgeView(category: cat, size: 40)
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text(place.name)
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(.primary)
                            .lineLimit(1)
                        if place.isOnline {
                            Text("线上")
                                .font(.caption2.weight(.medium))
                                .foregroundStyle(accentColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .layoutPriority(1)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(accentColor.opacity(0.14), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tag, style: .continuous))
                        } else if place.isCustom {
                            Text("我的标注")
                                .font(.caption2.weight(.medium))
                                .foregroundStyle(accentColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .layoutPriority(1)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(accentColor.opacity(0.14), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tag, style: .continuous))
                        }
                    }
                    HStack(spacing: 6) {
                        let rawParts = place.isOnline
                            ? [cat.label, place.address]
                            : [cat.label, place.typeName, place.address]
                        let meta = deduplicatedMeta(rawParts).prefix(2).joined(separator: " · ")
                        Text(meta)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                        if v > 0 {
                            Text(place.isOnline ? "下单 \(v) 次" : "来过 \(v) 次")
                                .font(.caption2.weight(.medium))
                                .foregroundStyle(accentColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .layoutPriority(1)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(accentColor.opacity(0.14), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tag, style: .continuous))
                        }
                    }
                }
                Spacer()
                if !place.isOnline && place.distanceM > 0 {
                    Text(LedgerFormatter.distance(place.distanceM))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .layoutPriority(1)
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func customCreateRow(name: String, action: @escaping () -> Void) -> some View {
        Button {
            Haptics.tick(hapticsEnabled)
            action()
        } label: {
            HStack(spacing: 12) {
                ZStack {
                    Circle().fill(accentColor.opacity(0.16)).frame(width: 40, height: 40)
                    Image(systemName: "plus.circle.fill")
                        .font(.title3)
                        .foregroundStyle(accentColor)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text("在地图中心标注「\(name)」")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(accentColor)
                        .lineLimit(1)
                    Text("创建为私人地标，下次自动出现在列表顶部")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
                Spacer()
                Image(systemName: "chevron.right")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func deduplicatedMeta(_ parts: [String]) -> [String] {
        var seen = Set<String>()
        var out: [String] = []
        for raw in parts {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if !trimmed.isEmpty, seen.insert(trimmed).inserted {
                out.append(trimmed)
            }
        }
        return out
    }

    private func skeletonRows(_ count: Int) -> some View {
        ForEach(0..<count, id: \.self) { i in
            HStack(spacing: 14) {
                Circle().fill(Color.secondary.opacity(0.18)).frame(width: 40, height: 40)
                VStack(alignment: .leading, spacing: 6) {
                    RoundedRectangle(cornerRadius: 4).fill(Color.secondary.opacity(0.18))
                        .frame(width: CGFloat(120 + (i % 3) * 30), height: 13)
                    RoundedRectangle(cornerRadius: 4).fill(Color.secondary.opacity(0.12))
                        .frame(width: 90, height: 10)
                }
                Spacer()
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 13)
        }
    }

    private func errorView(_ msg: String, onRetry: @escaping () -> Void) -> some View {
        VStack(spacing: 12) {
            Image(systemName: "wifi.slash")
                .font(.title2)
                .foregroundStyle(.secondary)
            Text(msg)
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Button("重试", action: onRetry)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(accentColor)
                .padding(.horizontal, 20)
                .padding(.vertical, 8)
                .background(accentColor.opacity(0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 36)
    }
}
