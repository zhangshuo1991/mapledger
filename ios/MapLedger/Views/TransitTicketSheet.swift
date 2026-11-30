import SwiftUI

struct TransitTicketSheet: View {
    let accentColor: Color
    var primaryCurrency: String = "CNY"
    let hapticsEnabled: Bool
    let defaultOrigin: GeoCoord
    let onSearchHubs: (String, TransitMode) async -> [PlaceItem]
    let onDismiss: () -> Void
    let onSave: (TransitMode, PlaceItem, PlaceItem, String, Int64, Date, String) -> Void

    @State private var mode: TransitMode = .flight
    @State private var originPlace: PlaceItem? = nil
    @State private var destPlace: PlaceItem? = nil
    @State private var tripCode: String = ""
    @State private var amountText: String = ""
    @State private var selectedAt: Date = Date()
    @State private var note: String = ""
    @State private var pickingOrigin: Bool = false
    @State private var pickingDest: Bool = false
    @State private var showDatePicker: Bool = false
    @State private var errorHint: String? = nil
    @FocusState private var amountFocused: Bool
    @FocusState private var textFocused: Bool

    private var cents: Int64 {
        guard let dec = Decimal(string: amountText.trimmingCharacters(in: .whitespaces)), dec > 0 else { return 0 }
        return NSDecimalNumber(decimal: dec * 100).int64Value
    }

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: mode.color)

                ScrollView {
                    VStack(spacing: 14) {
                        modeSegmentedBar
                        ticketRouteCard
                        ticketAmountAndMetaCard
                        if let err = errorHint {
                            Text(err)
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.red)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 4)
                        }
                        saveButton
                    }
                    .padding(16)
                    .padding(.bottom, 24)
                }
                .adaptiveSoftScrollEdge()
                .scrollDismissesKeyboard(.interactively)
            }
            .navigationTitle("记录出行票据")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { onDismiss() }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") {
                        amountFocused = false
                        textFocused = false
                    }
                    .fontWeight(.semibold)
                }
            }
            .onAppear {
                if originPlace == nil {
                    originPlace = TransitHubs.suggest(mode: mode, query: "").first
                }
            }
            .sheet(isPresented: $pickingOrigin) {
                HubPickerSheet(
                    title: "选择出发地 / 站点",
                    mode: mode,
                    accentColor: mode.color,
                    onSearch: onSearchHubs,
                    onSelect: { picked in
                        originPlace = picked
                        pickingOrigin = false
                    }
                )
            }
            .sheet(isPresented: $pickingDest) {
                HubPickerSheet(
                    title: "选择目的地 / 到达站",
                    mode: mode,
                    accentColor: mode.color,
                    onSearch: onSearchHubs,
                    onSelect: { picked in
                        destPlace = picked
                        pickingDest = false
                    }
                )
            }
            .sheet(isPresented: $showDatePicker) {
                GlassDateTimePickerSheet(
                    initialDate: selectedAt,
                    accentColor: mode.color,
                    hapticsEnabled: hapticsEnabled,
                    onCancel: { showDatePicker = false },
                    onConfirm: { picked in
                        selectedAt = picked
                        showDatePicker = false
                    }
                )
            }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private var modeSegmentedBar: some View {
        HStack(spacing: 6) {
            ForEach(TransitMode.allCases) { item in
                let active = mode == item
                Button {
                    Haptics.tick(hapticsEnabled)
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) {
                        mode = item
                        if originPlace == nil || originPlace?.id.hasPrefix("hub:") == true {
                            originPlace = TransitHubs.suggest(mode: item, query: "").first
                        }
                    }
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: item.symbol)
                            .font(.caption.weight(.semibold))
                        Text(item.shortLabel)
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                    }
                    .foregroundStyle(active ? Color.white : .primary)
                    .frame(maxWidth: .infinity)
                    .frame(height: 36)
                    .background(active ? item.color : Color.secondary.opacity(0.12), in: Capsule())
                }
                .buttonStyle(.plain)
            }
        }
    }

    private var ticketRouteCard: some View {
        VStack(spacing: 12) {
            HStack(spacing: 10) {
                routeStopButton(label: "出发地", value: originPlace?.name ?? "选择起点", icon: "circle.circle.fill") {
                    pickingOrigin = true
                }

                Button {
                    Haptics.tick(hapticsEnabled)
                    let tmp = originPlace
                    originPlace = destPlace
                    destPlace = tmp
                } label: {
                    Image(systemName: "arrow.left.arrow.right")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(mode.color)
                        .frame(width: 34, height: 34)
                        .background(mode.color.opacity(0.14), in: Circle())
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                routeStopButton(label: "目的地", value: destPlace?.name ?? "点击选择终点", icon: "mappin.and.ellipse") {
                    pickingDest = true
                }
            }

            if let o = originPlace, let d = destPlace {
                let km = o.coord.distance(to: d.coord) / 1000.0
                HStack(spacing: 6) {
                    Image(systemName: mode.symbol)
                        .font(.caption2)
                        .foregroundStyle(mode.color)
                    Text(String(format: "直线航程约 %.0f km", km))
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(.secondary)
                    Spacer()
                }
            }

            TextField(mode == .flight ? "航班号（可选，如 MU5101）" : (mode == .train ? "车次（可选，如 G12）" : "班次/线路备注（可选）"), text: $tripCode)
                .focused($textFocused)
                .textInputAutocapitalization(.characters)
                .font(.subheadline)
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Color.secondary.opacity(0.10), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous))
        }
        .padding(14)
        .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous))
    }

    private func routeStopButton(label: String, value: String, icon: String, action: @escaping () -> Void) -> some View {
        Button {
            Haptics.tick(hapticsEnabled)
            action()
        } label: {
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 4) {
                    Image(systemName: icon)
                        .font(.caption2)
                        .foregroundStyle(mode.color)
                    Text(label)
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
                Text(value)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.primary)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            .frame(maxWidth: .infinity, minHeight: 54, alignment: .topLeading)
            .padding(10)
            .background(Color.secondary.opacity(0.10), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
    }

    private var ticketAmountAndMetaCard: some View {
        let curSymbol = CurrencyCatalog.symbol(for: primaryCurrency)
        return VStack(spacing: 12) {
            HStack {
                Text("票价 (\(curSymbol))")
                    .font(.subheadline.weight(.medium))
                    .lineLimit(1)
                Spacer()
                TextField("0.00", text: $amountText)
                    .keyboardType(.decimalPad)
                    .focused($amountFocused)
                    .multilineTextAlignment(.trailing)
                    .font(.title2.weight(.bold).monospacedDigit())
                    .frame(width: 140)
            }

            Divider().opacity(0.28)

            HStack {
                Text("出发时间")
                    .font(.subheadline.weight(.medium))
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                Spacer()
                Button {
                    Haptics.tick(hapticsEnabled)
                    showDatePicker = true
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "calendar")
                            .font(.caption2)
                            .foregroundStyle(mode.color)
                        Text("\(LedgerFormatter.relativeDay(selectedAt)) \(LedgerFormatter.hm(selectedAt))")
                            .font(.caption.monospacedDigit())
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .padding(.horizontal, 11)
                    .padding(.vertical, 6)
                    .background(Color.secondary.opacity(0.12), in: Capsule())
                }
                .buttonStyle(.plain)
            }

            Divider().opacity(0.28)

            TextField("备注（如：舱位/座位/出差报销）", text: $note)
                .focused($textFocused)
                .font(.subheadline)
        }
        .padding(14)
        .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous))
    }

    private var saveButton: some View {
        Button {
            guard let origin = originPlace, let dest = destPlace else {
                errorHint = "请选择出发地与目的地"
                Haptics.reject(hapticsEnabled)
                return
            }
            guard origin.id != dest.id else {
                errorHint = "出发地与目的地不能相同"
                Haptics.reject(hapticsEnabled)
                return
            }
            guard cents > 0 else {
                errorHint = "请输入大于 0 的票价金额"
                Haptics.reject(hapticsEnabled)
                return
            }
            Haptics.confirm(hapticsEnabled)
            onSave(mode, origin, dest, tripCode.trimmingCharacters(in: .whitespacesAndNewlines), cents, selectedAt, note.trimmingCharacters(in: .whitespacesAndNewlines))
        } label: {
            HStack(spacing: 8) {
                Image(systemName: mode.symbol)
                Text("保存\(mode.shortLabel)票据并生成航线")
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .foregroundStyle(Color.white)
            .frame(maxWidth: .infinity)
            .frame(height: 44)
            .background(mode.color, in: Capsule())
            .modifier(LiquidBadgeSheenModifier(active: cents > 0))
        }
        .buttonStyle(.plain)
    }
}

private struct HubPickerSheet: View {
    let title: String
    let mode: TransitMode
    let accentColor: Color
    let onSearch: (String, TransitMode) async -> [PlaceItem]
    let onSelect: (PlaceItem) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var query: String = ""
    @State private var results: [PlaceItem] = []
    @State private var loading: Bool = false

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: accentColor)

                List {
                    ForEach(results) { hub in
                        Button {
                            onSelect(hub)
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: mode.symbol)
                                    .foregroundStyle(accentColor)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(hub.name)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                    if !hub.address.isEmpty {
                                        Text(hub.address)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                Spacer()
                            }
                        }
                    }
                }
                .scrollContentBackground(.hidden)
            }
            .searchable(text: $query, prompt: "搜索城市 / 机场 / 高铁站 / 车站")
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
            }
            .task(id: query) {
                results = TransitHubs.suggest(mode: mode, query: query)
                let q = query.trimmingCharacters(in: .whitespacesAndNewlines)
                guard q.count >= 2 else { return }
                loading = true
                try? await Task.sleep(for: .milliseconds(300))
                if Task.isCancelled { return }
                let remote = await onSearch(q, mode)
                if !remote.isEmpty {
                    var seen = Set(results.map(\.id))
                    for item in remote where seen.insert(item.id).inserted {
                        results.append(item)
                    }
                }
                loading = false
            }
        }
    }
}
