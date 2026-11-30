import SwiftUI

struct LedgerListView: View {
    @Bindable var vm: LedgerViewModel
    let onOpenPlace: (String) -> Void
    var onEditExpense: ((ExpenseItem) -> Void)? = nil

    @Environment(\.dismiss) private var dismiss
    @State private var channelFilter: ChannelFilter = .all
    @State private var showRangePicker = false
    @State private var selectedDayStart: Date? = nil
    @State private var showCalendar: Bool = false
    @State private var managingInstallment: ExpenseItem? = nil

    private var periodExpenses: [ExpenseItem] { vm.periodExpenses }
    private var totalCents: Int64 { vm.periodTotalCents }
    private var accentColor: Color { vm.settings.accent.color }
    private var primaryCurrency: String { vm.settings.primaryCurrency }
    private var curSymbol: String { CurrencyCatalog.symbol(for: primaryCurrency) }

    private var channelExpenses: [ExpenseItem] {
        switch channelFilter {
        case .all: periodExpenses
        case .offline: periodExpenses.filter { !$0.isOnline }
        case .online: periodExpenses.filter { $0.isOnline }
        }
    }

    private var filteredExpenses: [ExpenseItem] {
        guard let selected = selectedDayStart else { return channelExpenses }
        let cal = Calendar(identifier: .gregorian)
        return channelExpenses.filter { cal.isDate($0.createdAt, inSameDayAs: selected) }
    }

    private var filteredTotal: Int64 {
        if selectedDayStart == nil && channelFilter == .all {
            return totalCents
        }
        return filteredExpenses.reduce(0) { $0 + $1.amountCents }
    }

    private var splitCaption: String? {
        let onlineCents = periodExpenses.filter(\.isOnline).reduce(Int64(0)) { $0 + $1.amountCents }
        guard channelFilter == .all, selectedDayStart == nil, onlineCents > 0, totalCents > 0 else { return nil }
        let onlinePct = min(100, max(0, Int((Double(onlineCents) * 100.0 / Double(totalCents)).rounded())))
        return "线下 \(100 - onlinePct)% · 线上 \(onlinePct)%"
    }

    private var groupedDays: [(day: Date, items: [ExpenseItem])] {
        let cal = Calendar(identifier: .gregorian)
        let dict = Dictionary(grouping: filteredExpenses) { cal.startOfDay(for: $0.createdAt) }
        return dict.keys.sorted(by: >).map { ($0, dict[$0] ?? []) }
    }

    private var byCategory: [(cat: ExpenseCategory, cents: Int64)] {
        Dictionary(grouping: filteredExpenses, by: \.category)
            .map { ($0.key, $0.value.reduce(Int64(0)) { $0 + $1.amountCents }) }
            .sorted { $0.cents > $1.cents }
    }

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: accentColor)

                VStack(spacing: 0) {
                    VStack(spacing: 10) {
                        dateFilterBar
                        Picker("消费渠道", selection: $channelFilter) {
                            ForEach(ChannelFilter.allCases) { cf in
                                Text(cf.rawValue).tag(cf)
                            }
                        }
                        .pickerStyle(.segmented)
                        .onChange(of: channelFilter) { _, _ in
                            Haptics.tick(vm.settings.hapticsEnabled)
                            selectedDayStart = nil
                        }
                        .onChange(of: vm.dateFilter) { _, _ in
                            selectedDayStart = nil
                        }
                    }
                    .padding(12)
                    .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 22, style: .continuous), strong: false)
                    .padding(.horizontal, 16)
                    .padding(.top, 6)
                    .padding(.bottom, 8)

                    ScrollView {
                        LazyVStack(spacing: 14) {
                            summaryCard

                            if filteredExpenses.isEmpty {
                                VStack(spacing: 10) {
                                    Image(systemName: channelFilter == .online ? "bag.fill" : "map.fill")
                                        .font(.largeTitle)
                                        .foregroundStyle(accentColor)
                                        .padding(18)
                                        .background(accentColor.opacity(0.14), in: Circle())
                                    Text(emptyTitle)
                                        .font(.headline)
                                    Text(emptySubtitle)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 44)
                            } else {
                                ForEach(groupedDays, id: \.day) { group in
                                    VStack(alignment: .leading, spacing: 6) {
                                        HStack {
                                            Text(LedgerFormatter.dayHeader(group.day))
                                            Spacer()
                                            let daySum = group.items.reduce(Int64(0)) { $0 + $1.amountCents }
                                            Text("\(curSymbol)\(LedgerFormatter.money(cents: daySum))")
                                                .monospacedDigit()
                                        }
                                        .font(.caption.weight(.medium))
                                        .foregroundStyle(.secondary)
                                        .padding(.horizontal, 6)

                                        VStack(spacing: 0) {
                                            ForEach(Array(group.items.enumerated()), id: \.element.id) { idx, item in
                                                if idx > 0 { Divider().opacity(0.28).padding(.leading, 56) }
                                                SwipeDeleteExpenseRow(
                                                    item: item,
                                                    accentColor: accentColor,
                                                    primaryCurrency: primaryCurrency,
                                                    hapticsEnabled: vm.settings.hapticsEnabled,
                                                    onTap: { onOpenPlace(item.placeId) },
                                                    onDelete: { vm.deleteExpense(item) },
                                                    onManageInstallment: { managingInstallment = item }
                                                )
                                            }
                                        }
                                        .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                                    }
                                }
                            }
                        }
                        .padding(.horizontal, 16)
                        .padding(.bottom, 80)
                    }
                    .adaptiveSoftScrollEdge()
                }
            }
            .navigationTitle("账本")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("完成") { dismiss() }
                }
            }
            .overlay(alignment: .bottom) {
                if let deleted = vm.deletedForUndo {
                    HStack(spacing: 12) {
                        Text("已删除 \(deleted.placeName) \(CurrencyCatalog.symbol(for: primaryCurrency))\(LedgerFormatter.money(cents: deleted.amountCents))")
                            .font(.subheadline)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                        Button("撤销") {
                            Haptics.tick(vm.settings.hapticsEnabled)
                            vm.undoDelete()
                        }
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(accentColor)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .mapLedgerGlass(in: Capsule(), strong: true, interactive: true)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 16)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.spring(response: 0.35, dampingFraction: 0.8), value: vm.deletedForUndo?.id)
            .sheet(isPresented: $showRangePicker) {
                GlassDateRangePickerSheet(
                    initialFilter: vm.dateFilter,
                    accentColor: accentColor,
                    hapticsEnabled: vm.settings.hapticsEnabled,
                    onCancel: { showRangePicker = false },
                    onConfirm: { filter in
                        vm.dateFilter = filter
                        showRangePicker = false
                    }
                )
            }
            .sheet(item: $managingInstallment) { target in
                InstallmentManageSheet(
                    targetExpense: target,
                    groupExpenses: vm.installmentGroup(id: target.installmentGroupId),
                    accentColor: accentColor,
                    hapticsEnabled: vm.settings.hapticsEnabled,
                    onUpdateAmount: { newPerPeriod, applyRemaining in
                        vm.updateInstallmentAmount(
                            target: target,
                            newPerPeriodOriginalCents: newPerPeriod,
                            applyToRemaining: applyRemaining
                        )
                    },
                    onUpdateTotal: { newTotal, perPeriod in
                        vm.updateInstallmentTotal(
                            groupId: target.installmentGroupId,
                            newTotal: newTotal,
                            perPeriodOriginalCents: perPeriod
                        )
                    },
                    onSettleEarly: {
                        vm.settleInstallmentEarly(
                            groupId: target.installmentGroupId,
                            fromIndex: target.installmentIndex
                        )
                    },
                    onDeleteGroup: {
                        vm.deleteInstallmentGroup(id: target.installmentGroupId)
                    }
                )
            }
        }
    }

    private var emptyTitle: String {
        if channelFilter == .online { return "这个时段暂无线上消费" }
        if case .allTime = vm.dateFilter { return "还没有记录" }
        return "这个时段暂无消费"
    }

    private var emptySubtitle: String {
        channelFilter == .online ? "回到首页点「线上」或搜淘宝/京东即可记一笔" : "回到地图选点记一笔，或切换其他月份"
    }

    private var dateFilterBar: some View {
        let isAll = vm.dateFilter == .allTime
        return HStack(spacing: 8) {
            HStack(spacing: 2) {
                Button {
                    Haptics.tick(vm.settings.hapticsEnabled)
                    vm.shiftMonth(-1)
                } label: {
                    Image(systemName: "chevron.left")
                        .font(.caption.weight(.semibold))
                        .frame(width: 28, height: 32)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(isAll)
                .opacity(isAll ? 0.32 : 1.0)

                Spacer(minLength: 2)
                Text(vm.dateFilter.fullTitle(billingStartDay: vm.settings.billingStartDay))
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
                Spacer(minLength: 2)

                Button {
                    Haptics.tick(vm.settings.hapticsEnabled)
                    vm.shiftMonth(1)
                } label: {
                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .frame(width: 28, height: 32)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(isAll)
                .opacity(isAll ? 0.32 : 1.0)
            }
            .padding(.horizontal, 6)
            .frame(height: DesignMetrics.ledgerFilterHeight)
            .background(.regularMaterial, in: Capsule())

            let isRange: Bool = {
                if case .customRange = vm.dateFilter { return true }
                return false
            }()
            Button {
                Haptics.tick(vm.settings.hapticsEnabled)
                showRangePicker = true
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "calendar")
                    Text("区间")
                }
                .font(.caption.weight(.medium))
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .foregroundStyle(isRange ? accentColor : .primary)
                .padding(.horizontal, 11)
                .frame(height: DesignMetrics.ledgerFilterHeight)
                .background(isRange ? AnyShapeStyle(accentColor.opacity(0.16)) : AnyShapeStyle(.regularMaterial), in: Capsule())
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(vm.settings.hapticsEnabled)
                vm.dateFilter = isAll
                    ? DateFilter.currentBillingMonth(billingStartDay: vm.settings.billingStartDay)
                    : .allTime
            } label: {
                Text("不限")
                    .font(.caption.weight(.medium))
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(isAll ? Color.white : .primary)
                    .padding(.horizontal, 12)
                    .frame(height: DesignMetrics.ledgerFilterHeight)
                    .background(isAll ? AnyShapeStyle(accentColor) : AnyShapeStyle(.regularMaterial), in: Capsule())
            }
            .buttonStyle(.plain)
        }
    }

    private var summaryCard: some View {
        let budget = (vm.dateFilter.isBillingMonth && channelFilter == .all && selectedDayStart == nil)
            ? vm.settings.monthlyBudgetCents
            : 0

        return VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .center, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(vm.dateFilter.fullTitle(billingStartDay: vm.settings.billingStartDay))
                        .font(.system(.title3, design: .serif).weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                    Text("总支出")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer(minLength: 6)
                Button {
                    Haptics.tick(vm.settings.hapticsEnabled)
                    withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                        showCalendar.toggle()
                    }
                } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "calendar")
                            .font(.caption2)
                        Text("消费日历")
                            .font(.caption2.weight(.semibold))
                    }
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(showCalendar || selectedDayStart != nil ? accentColor : .secondary)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(
                        (showCalendar || selectedDayStart != nil ? accentColor : Color.secondary).opacity(0.12),
                        in: Capsule()
                    )
                }
                .buttonStyle(.plain)
            }

            EditorialMoneyView(
                cents: filteredTotal,
                currencyCode: primaryCurrency,
                fontSize: 38,
                weight: .bold,
                color: .primary
            )
            .contentTransition(.numericText())

            if let split = splitCaption {
                Text(split)
                    .font(.caption2.weight(.medium))
                    .foregroundStyle(accentColor)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 4)
                    .background(accentColor.opacity(0.12), in: Capsule())
            }

            if let day = selectedDayStart {
                HStack(spacing: 8) {
                    Text("已筛选 \(LedgerFormatter.dayHeader(day))")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(accentColor)
                    Button("清除") {
                        Haptics.tick(vm.settings.hapticsEnabled)
                        selectedDayStart = nil
                    }
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 4)
                .background(accentColor.opacity(0.10), in: Capsule())
            }

            if showCalendar {
                SpendingCalendarHeatmapView(
                    dateFilter: vm.dateFilter,
                    billingStartDay: vm.settings.billingStartDay,
                    expenses: channelExpenses,
                    selectedDayStart: selectedDayStart,
                    accentColor: accentColor,
                    onSelectDay: { day in
                        Haptics.tick(vm.settings.hapticsEnabled)
                        let cal = Calendar(identifier: .gregorian)
                        if let cur = selectedDayStart, cal.isDate(cur, inSameDayAs: day) {
                            selectedDayStart = nil
                        } else {
                            selectedDayStart = day
                        }
                    }
                )
            }

            if budget > 0 {
                let ratio = min(1.0, max(0.0, Double(filteredTotal) / Double(budget)))
                let remain = budget - filteredTotal
                let barColor: Color = remain < 0 ? .red : (ratio > 0.85 ? .orange : accentColor)
                VStack(spacing: 5) {
                    HStack {
                        Text("预算 \(curSymbol)\(LedgerFormatter.money(cents: budget, trimZeros: true))")
                            .foregroundStyle(.secondary)
                        Spacer()
                        Text(remain >= 0
                            ? "剩余 \(curSymbol)\(LedgerFormatter.money(cents: remain, trimZeros: true))"
                            : "超支 \(curSymbol)\(LedgerFormatter.money(cents: -remain, trimZeros: true))"
                        )
                        .foregroundStyle(barColor)
                    }
                    .font(.caption)

                    GeometryReader { geo in
                        ZStack(alignment: .leading) {
                            Capsule().fill(Color.secondary.opacity(0.18))
                            Capsule().fill(barColor).frame(width: geo.size.width * ratio)
                        }
                    }
                    .frame(height: 5)
                }
            }

            if !byCategory.isEmpty && filteredTotal > 0 {
                GeometryReader { geo in
                    HStack(spacing: 2) {
                        ForEach(byCategory, id: \.cat) { item in
                            let w = max(2, geo.size.width * CGFloat(item.cents) / CGFloat(filteredTotal))
                            RoundedRectangle(cornerRadius: 4).fill(item.cat.color).frame(width: w)
                        }
                    }
                }
                .frame(height: 8)
                .clipShape(Capsule())

                FlowCategoryLegend(items: byCategory, totalCents: filteredTotal)
            }
        }
        .padding(18)
        .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 24, style: .continuous), strong: true)
    }
}

private struct SpendingCalendarHeatmapView: View {
    let dateFilter: DateFilter
    let billingStartDay: Int
    let expenses: [ExpenseItem]
    let selectedDayStart: Date?
    let accentColor: Color
    let onSelectDay: (Date) -> Void

    private var cal: Calendar { Calendar(identifier: .gregorian) }

    private var gridData: (monthTitle: String, days: [Date?], totals: [Date: Int64], maxTotal: Int64) {
        let now = Date()
        let monthAnchor: Date = {
            if let (_, endExcl) = dateFilter.bounds(billingStartDay: billingStartDay) {
                return endExcl.addingTimeInterval(-1)
            }
            return expenses.first?.createdAt ?? now
        }()
        let comps = cal.dateComponents([.year, .month], from: monthAnchor)
        let firstOfMonth = cal.date(from: comps) ?? now
        let monthTitle = "\(comps.year ?? 2026)年\(comps.month ?? 1)月"
        let daysCount = cal.range(of: .day, in: .month, for: firstOfMonth)?.count ?? 30
        let firstWeekday = cal.component(.weekday, from: firstOfMonth) - 1

        var cells: [Date?] = Array(repeating: nil, count: max(0, firstWeekday))
        for offset in 0..<daysCount {
            if let d = cal.date(byAdding: .day, value: offset, to: firstOfMonth) {
                cells.append(cal.startOfDay(for: d))
            }
        }
        while cells.count % 7 != 0 {
            cells.append(nil)
        }

        var totals: [Date: Int64] = [:]
        for e in expenses {
            let key = cal.startOfDay(for: e.createdAt)
            totals[key, default: 0] += e.amountCents
        }
        let maxTotal = max(1, totals.values.max() ?? 1)
        return (monthTitle, cells, totals, maxTotal)
    }

    var body: some View {
        let data = gridData
        let cols = Array(repeating: GridItem(.flexible(), spacing: 5), count: 7)
        VStack(spacing: 6) {
            HStack {
                Text(data.monthTitle)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                Spacer()
            }
            LazyVGrid(columns: cols, spacing: 5) {
                ForEach(["日", "一", "二", "三", "四", "五", "六"], id: \.self) { wd in
                    Text(wd)
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity)
                }
                ForEach(Array(data.days.enumerated()), id: \.offset) { _, day in
                    if let day {
                        let spend = data.totals[day] ?? 0
                        let ratio = spend > 0 ? min(1.0, max(0.20, Double(spend) / Double(data.maxTotal))) : 0
                        let isSelected = selectedDayStart.map { cal.isDate($0, inSameDayAs: day) } ?? false
                        Button {
                            onSelectDay(day)
                        } label: {
                            Text("\(cal.component(.day, from: day))")
                                .font(.caption2.weight(spend > 0 ? .semibold : .regular).monospacedDigit())
                                .foregroundStyle(ratio > 0.72 ? Color.white : .primary)
                                .frame(maxWidth: .infinity)
                                .frame(height: 34)
                                .background(
                                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                                        .fill(spend > 0 ? accentColor.opacity(ratio) : Color.secondary.opacity(0.08))
                                )
                                .overlay {
                                    if isSelected {
                                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                                            .strokeBorder(accentColor, lineWidth: 1.5)
                                    }
                                }
                        }
                        .buttonStyle(.plain)
                    } else {
                        Color.clear.frame(height: 34)
                    }
                }
            }
        }
        .padding(10)
        .background(Color.secondary.opacity(0.06), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous))
    }
}

private struct SwipeDeleteExpenseRow: View {
    let item: ExpenseItem
    let accentColor: Color
    var primaryCurrency: String = "CNY"
    let hapticsEnabled: Bool
    let onTap: () -> Void
    let onDelete: () -> Void
    var onManageInstallment: (() -> Void)? = nil

    @State private var dragX: CGFloat = 0
    @State private var isHorizontalSwipe: Bool? = nil

    var body: some View {
        ZStack(alignment: .trailing) {
            if dragX < -4 {
                Button {
                    Haptics.confirm(hapticsEnabled)
                    onDelete()
                } label: {
                    Image(systemName: "trash.fill")
                        .font(.subheadline)
                        .foregroundStyle(Color.white)
                        .frame(width: 64)
                        .frame(maxHeight: .infinity)
                        .background(Color.red)
                }
                .buttonStyle(.plain)
            }

            ExpenseRowView(
                item: item,
                accentColor: accentColor,
                primaryCurrency: primaryCurrency,
                showTime: true,
                onManageInstallment: onManageInstallment
            )
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .contentShape(Rectangle())
            .onTapGesture {
                if dragX < -10 {
                    withAnimation(.spring(response: 0.25, dampingFraction: 0.85)) {
                        dragX = 0
                    }
                } else {
                    onTap()
                }
            }
            .offset(x: dragX)
            .gesture(
                DragGesture(minimumDistance: 20)
                    .onChanged { val in
                        if isHorizontalSwipe == nil {
                            let dx = abs(val.translation.width)
                            let dy = abs(val.translation.height)
                            if hypot(dx, dy) > 8 {
                                isHorizontalSwipe = dx > dy * 1.4
                            }
                        }
                        guard isHorizontalSwipe == true else { return }
                        if val.translation.width < 0 {
                            dragX = max(-72, val.translation.width)
                        } else if dragX < 0 {
                            dragX = min(0, dragX + val.translation.width)
                        }
                    }
                    .onEnded { _ in
                        defer { isHorizontalSwipe = nil }
                        guard isHorizontalSwipe == true else { return }
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                            dragX = dragX < -32 ? -64 : 0
                        }
                    }
            )
        }
        .clipped()
    }
}

private extension DateFilter {
    var isBillingMonth: Bool {
        if case .billingMonth = self { return true }
        return false
    }
}

private struct FlowCategoryLegend: View {
    let items: [(cat: ExpenseCategory, cents: Int64)]
    let totalCents: Int64

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 12) {
                ForEach(items, id: \.cat) { item in
                    let pct = Int((Double(item.cents) * 100.0 / Double(max(1, totalCents))).rounded())
                    HStack(spacing: 5) {
                        Circle().fill(item.cat.color).frame(width: 8, height: 8)
                        Text("\(item.cat.label) \(pct)%")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
    }
}

struct ExpenseRowView: View {
    let item: ExpenseItem
    let accentColor: Color
    var primaryCurrency: String = "CNY"
    var showTime: Bool = true
    var onManageInstallment: (() -> Void)? = nil

    var body: some View {
        let primSym = CurrencyCatalog.symbol(for: primaryCurrency)
        HStack(spacing: 12) {
            CategoryBadgeView(category: item.category, size: 38)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(showTime ? item.placeName : "\(LedgerFormatter.relativeDay(item.createdAt)) \(LedgerFormatter.hm(item.createdAt))")
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                    if showTime && item.isOnline {
                        Text("线上")
                            .font(.caption2.weight(.medium))
                            .foregroundStyle(accentColor)
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .layoutPriority(1)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(accentColor.opacity(0.14), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tag, style: .continuous))
                    }
                    if item.isInstallment {
                        Button {
                            onManageInstallment?()
                        } label: {
                            Text("\(item.installmentIndex)/\(item.installmentTotal)期")
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(accentColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .padding(.horizontal, 7)
                                .padding(.vertical, 3)
                                .background(accentColor.opacity(0.14), in: Capsule())
                                .frame(minHeight: 32)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .layoutPriority(1)
                    }
                }
                Text(showTime ? "\(item.category.label) · \(LedgerFormatter.hm(item.createdAt))" : item.category.label)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                if !item.note.isEmpty {
                    Text("“\(item.note)”")
                        .font(.system(.caption, design: .serif).italic())
                        .foregroundStyle(accentColor)
                        .lineLimit(1)
                }
            }
            Spacer()
            VStack(alignment: .trailing, spacing: 2) {
                Text("-\(primSym)\(LedgerFormatter.money(cents: item.amountCents))")
                    .font(.subheadline.weight(.semibold).monospacedDigit())
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                if item.currencyCode != primaryCurrency && item.effectiveOriginalCents > 0 {
                    Text(CurrencyCatalog.formatOriginal(cents: item.effectiveOriginalCents, code: item.currencyCode))
                        .font(.caption2.monospacedDigit())
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                }
            }
            .layoutPriority(1)
        }
        .padding(.vertical, 4)
    }
}
