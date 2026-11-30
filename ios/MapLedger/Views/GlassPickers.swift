import SwiftUI

private let weekdayLabels = ["一", "二", "三", "四", "五", "六", "日"]

private func gregorianCal() -> Calendar {
    var c = Calendar(identifier: .gregorian)
    c.locale = Locale(identifier: "zh_CN")
    return c
}

private func localDayStart(year: Int, month: Int, day: Int) -> Date {
    let cal = gregorianCal()
    return cal.date(from: DateComponents(year: year, month: month, day: day, hour: 0, minute: 0, second: 0)) ?? Date()
}

private func daysInMonth(year: Int, month: Int) -> Int {
    let cal = gregorianCal()
    let d = localDayStart(year: year, month: month, day: 1)
    return cal.range(of: .day, in: .month, for: d)?.count ?? 30
}

private func firstMondayOffset(year: Int, month: Int) -> Int {
    let cal = gregorianCal()
    let d = localDayStart(year: year, month: month, day: 1)
    let dow = cal.component(.weekday, from: d) // 1 = Sun, 2 = Mon ... 7 = Sat
    return (dow + 5) % 7
}

private func stepMonth(year: Int, month: Int, delta: Int) -> (Int, Int) {
    let total = year * 12 + (month - 1) + delta
    let ny = total / 12
    let nm = (total % 12 + 12) % 12 + 1
    return (ny, nm)
}

struct GlassDateTimePickerSheet: View {
    let initialDate: Date
    let accentColor: Color
    let hapticsEnabled: Bool
    let onCancel: () -> UnitLike
    let onConfirm: (Date) -> Void

    typealias UnitLike = Void

    @State private var selYear: Int
    @State private var selMonth: Int
    @State private var selDay: Int
    @State private var selHour: Int
    @State private var selMinute: Int
    @State private var selSecond: Int
    @State private var viewYear: Int
    @State private var viewMonth: Int

    init(
        initialDate: Date,
        accentColor: Color,
        hapticsEnabled: Bool,
        onCancel: @escaping () -> Void,
        onConfirm: @escaping (Date) -> Void
    ) {
        self.initialDate = initialDate
        self.accentColor = accentColor
        self.hapticsEnabled = hapticsEnabled
        self.onCancel = onCancel
        self.onConfirm = onConfirm
        let cal = gregorianCal()
        let y = cal.component(.year, from: initialDate)
        let m = cal.component(.month, from: initialDate)
        _selYear = State(initialValue: y)
        _selMonth = State(initialValue: m)
        _selDay = State(initialValue: cal.component(.day, from: initialDate))
        _selHour = State(initialValue: cal.component(.hour, from: initialDate))
        _selMinute = State(initialValue: cal.component(.minute, from: initialDate))
        _selSecond = State(initialValue: cal.component(.second, from: initialDate))
        _viewYear = State(initialValue: y)
        _viewMonth = State(initialValue: m)
    }

    private var todayStart: Date {
        gregorianCal().startOfDay(for: Date())
    }

    private var selectedDate: Date {
        let cal = gregorianCal()
        let clampedDay = min(max(selDay, 1), daysInMonth(year: selYear, month: selMonth))
        return cal.date(from: DateComponents(
            year: selYear,
            month: selMonth,
            day: clampedDay,
            hour: selHour,
            minute: selMinute,
            second: selSecond
        )) ?? initialDate
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("选择消费时间")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(LedgerFormatter.fullDateTime(selectedDate))
                            .font(.title3.weight(.semibold).monospacedDigit())
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            quickPill("此刻", selected: false) {
                                Haptics.tick(hapticsEnabled)
                                let cal = gregorianCal()
                                let now = Date()
                                selYear = cal.component(.year, from: now)
                                selMonth = cal.component(.month, from: now)
                                selDay = cal.component(.day, from: now)
                                selHour = cal.component(.hour, from: now)
                                selMinute = cal.component(.minute, from: now)
                                selSecond = cal.component(.second, from: now)
                                viewYear = selYear
                                viewMonth = selMonth
                            }
                            ForEach([("今天", 0), ("昨天", -1), ("前天", -2)], id: \.0) { label, offset in
                                let cal = gregorianCal()
                                let targetDay = cal.date(byAdding: .day, value: offset, to: todayStart) ?? todayStart
                                let isSel = localDayStart(year: selYear, month: selMonth, day: selDay) == targetDay
                                quickPill(label, selected: isSel) {
                                    Haptics.tick(hapticsEnabled)
                                    selYear = cal.component(.year, from: targetDay)
                                    selMonth = cal.component(.month, from: targetDay)
                                    selDay = cal.component(.day, from: targetDay)
                                    viewYear = selYear
                                    viewMonth = selMonth
                                }
                            }
                        }
                    }

                    monthHeader(year: viewYear, month: viewMonth) { delta in
                        Haptics.tick(hapticsEnabled)
                        let (y, m) = stepMonth(year: viewYear, month: viewMonth, delta: delta)
                        viewYear = y
                        viewMonth = m
                    }

                    calendarGrid

                    HStack(spacing: 0) {
                        Picker("时", selection: $selHour) {
                            ForEach(0..<24, id: \.self) { h in
                                Text(String(format: "%02d 时", h)).tag(h)
                            }
                        }
                        .pickerStyle(.wheel)
                        .frame(maxWidth: .infinity)

                        Picker("分", selection: $selMinute) {
                            ForEach(0..<60, id: \.self) { m in
                                Text(String(format: "%02d 分", m)).tag(m)
                            }
                        }
                        .pickerStyle(.wheel)
                        .frame(maxWidth: .infinity)

                        Picker("秒", selection: $selSecond) {
                            ForEach(0..<60, id: \.self) { s in
                                Text(String(format: "%02d 秒", s)).tag(s)
                            }
                        }
                        .pickerStyle(.wheel)
                        .frame(maxWidth: .infinity)
                    }
                    .frame(height: 124)
                    .clipped()
                    .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
                .padding(18)
            }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { onCancel() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("确定") {
                        Haptics.tick(hapticsEnabled)
                        onConfirm(selectedDate)
                    }
                    .fontWeight(.semibold)
                    .tint(accentColor)
                }
            }
        }
        .presentationDetents([.large])
        .presentationDragIndicator(.visible)
    }

    private var calendarGrid: some View {
        let offset = firstMondayOffset(year: viewYear, month: viewMonth)
        let days = daysInMonth(year: viewYear, month: viewMonth)
        let total = ((offset + days + 6) / 7) * 7
        let selDayDate = localDayStart(year: selYear, month: selMonth, day: selDay)

        return VStack(spacing: 6) {
            HStack {
                ForEach(weekdayLabels, id: \.self) { w in
                    Text(w)
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity)
                }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 4), count: 7), spacing: 4) {
                ForEach(0..<total, id: \.self) { idx in
                    let dayNum = idx - offset + 1
                    if dayNum >= 1 && dayNum <= days {
                        let d = localDayStart(year: viewYear, month: viewMonth, day: dayNum)
                        let isSel = d == selDayDate
                        let isToday = d == todayStart
                        Button {
                            Haptics.tick(hapticsEnabled)
                            selYear = viewYear
                            selMonth = viewMonth
                            selDay = dayNum
                        } label: {
                            Text("\(dayNum)")
                                .font(.subheadline.weight(isSel || isToday ? .semibold : .regular).monospacedDigit())
                                .foregroundStyle(isSel ? Color.white : (isToday ? accentColor : .primary))
                                .frame(width: 34, height: 34)
                                .background {
                                    if isSel {
                                        Circle().fill(accentColor)
                                    } else if isToday {
                                        Circle().strokeBorder(accentColor.opacity(0.6), lineWidth: 1)
                                    }
                                }
                                .frame(maxWidth: .infinity, minHeight: 40)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    } else {
                        Color.clear.frame(height: 40)
                    }
                }
            }
        }
    }

    private func quickPill(_ label: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.caption.weight(.medium))
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .foregroundStyle(selected ? Color.white : .primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background {
                    if selected {
                        Capsule().fill(accentColor)
                    } else {
                        Capsule().fill(Color.secondary.opacity(0.14))
                    }
                }
        }
        .buttonStyle(.plain)
    }

    private func monthHeader(year: Int, month: Int, onStep: @escaping (Int) -> Void) -> some View {
        HStack {
            Button { onStep(-1) } label: {
                Image(systemName: "chevron.left")
                    .font(.subheadline.weight(.semibold))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Spacer()
            Text("\(year)年 \(month)月")
                .font(.headline)
            Spacer()
            Button { onStep(1) } label: {
                Image(systemName: "chevron.right")
                    .font(.subheadline.weight(.semibold))
                    .frame(width: 44, height: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }
}

struct GlassDateRangePickerSheet: View {
    let initialFilter: DateFilter
    let accentColor: Color
    let hapticsEnabled: Bool
    let onCancel: () -> Void
    let onConfirm: (DateFilter) -> Void

    @State private var startDay: Date?
    @State private var endDay: Date?
    @State private var viewYear: Int
    @State private var viewMonth: Int

    init(
        initialFilter: DateFilter,
        accentColor: Color,
        hapticsEnabled: Bool,
        onCancel: @escaping () -> Void,
        onConfirm: @escaping (DateFilter) -> Void
    ) {
        self.initialFilter = initialFilter
        self.accentColor = accentColor
        self.hapticsEnabled = hapticsEnabled
        self.onCancel = onCancel
        self.onConfirm = onConfirm

        let cal = gregorianCal()
        let today = cal.startOfDay(for: Date())
        var s: Date?
        var e: Date?
        if case let .customRange(start, endExcl) = initialFilter {
            s = cal.startOfDay(for: start)
            let last = cal.startOfDay(for: endExcl.addingTimeInterval(-1))
            e = max(s!, last)
        }
        let anchor = e ?? s ?? today
        _startDay = State(initialValue: s)
        _endDay = State(initialValue: e)
        _viewYear = State(initialValue: cal.component(.year, from: anchor))
        _viewMonth = State(initialValue: cal.component(.month, from: anchor))
    }

    private var todayStart: Date {
        gregorianCal().startOfDay(for: Date())
    }

    private var summaryText: String {
        let cal = gregorianCal()
        guard let s = startDay else { return "点击选择开始与结束日期" }
        let sStr = "\(cal.component(.month, from: s))月\(cal.component(.day, from: s))日"
        guard let e = endDay, e != s else { return "\(sStr)（单日）" }
        let eStr = "\(cal.component(.month, from: e))月\(cal.component(.day, from: e))日"
        return "\(sStr) — \(eStr)"
    }

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 14) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("选择日期范围")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Text(summaryText)
                        .font(.title3.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(["近 7 天", "近 30 天", "本月", "上月"], id: \.self) { label in
                            let (ps, pe) = presetRange(label)
                            let active = startDay == ps && endDay == pe
                            Button {
                                Haptics.tick(hapticsEnabled)
                                startDay = ps
                                endDay = pe
                                let cal = gregorianCal()
                                viewYear = cal.component(.year, from: pe)
                                viewMonth = cal.component(.month, from: pe)
                            } label: {
                                Text(label)
                                    .font(.caption.weight(.medium))
                                    .lineLimit(1)
                                    .fixedSize(horizontal: true, vertical: false)
                                    .foregroundStyle(active ? Color.white : .primary)
                                    .padding(.horizontal, 11)
                                    .padding(.vertical, 6)
                                    .background {
                                        if active { Capsule().fill(accentColor) }
                                        else { Capsule().fill(Color.secondary.opacity(0.14)) }
                                    }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                HStack {
                    Button {
                        Haptics.tick(hapticsEnabled)
                        let (y, m) = stepMonth(year: viewYear, month: viewMonth, delta: -1)
                        viewYear = y; viewMonth = m
                    } label: {
                        Image(systemName: "chevron.left")
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    Spacer()
                    Text("\(viewYear)年 \(viewMonth)月").font(.headline)
                    Spacer()
                    Button {
                        Haptics.tick(hapticsEnabled)
                        let (y, m) = stepMonth(year: viewYear, month: viewMonth, delta: 1)
                        viewYear = y; viewMonth = m
                    } label: {
                        Image(systemName: "chevron.right")
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }

                rangeGrid
                Spacer()
            }
            .padding(18)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { onCancel() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("应用区间") {
                        guard let s = startDay else { return }
                        let e = endDay ?? s
                        let lo = min(s, e)
                        let hi = max(s, e)
                        let excl = gregorianCal().date(byAdding: .day, value: 1, to: hi) ?? hi.addingTimeInterval(86_400)
                        Haptics.tick(hapticsEnabled)
                        onConfirm(.customRange(start: lo, endExclusive: excl))
                    }
                    .disabled(startDay == nil)
                    .fontWeight(.semibold)
                    .tint(accentColor)
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    private var rangeGrid: some View {
        let offset = firstMondayOffset(year: viewYear, month: viewMonth)
        let days = daysInMonth(year: viewYear, month: viewMonth)
        let total = ((offset + days + 6) / 7) * 7

        return VStack(spacing: 6) {
            HStack {
                ForEach(weekdayLabels, id: \.self) { w in
                    Text(w).font(.caption2).foregroundStyle(.secondary).frame(maxWidth: .infinity)
                }
            }
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 0), count: 7), spacing: 6) {
                ForEach(0..<total, id: \.self) { idx in
                    let dayNum = idx - offset + 1
                    if dayNum >= 1 && dayNum <= days {
                        let d = localDayStart(year: viewYear, month: viewMonth, day: dayNum)
                        let isStart = d == startDay
                        let isEnd = endDay != nil && d == endDay
                        let hasSpan = startDay != nil && endDay != nil && startDay != endDay
                        let inRange = hasSpan && d >= startDay! && d <= endDay!
                        let isEndpoint = isStart || isEnd
                        let isToday = d == todayStart

                        Button {
                            Haptics.tick(hapticsEnabled)
                            if startDay == nil || endDay != nil {
                                startDay = d
                                endDay = nil
                            } else if let s = startDay, d < s {
                                startDay = d
                                endDay = s
                            } else {
                                endDay = d
                            }
                        } label: {
                            ZStack {
                                if inRange {
                                    HStack(spacing: 0) {
                                        (isStart ? Color.clear : accentColor.opacity(0.16))
                                        (isEnd ? Color.clear : accentColor.opacity(0.16))
                                    }
                                    .frame(height: 32)
                                }
                                Text("\(dayNum)")
                                    .font(.subheadline.weight(isEndpoint || isToday ? .semibold : .regular).monospacedDigit())
                                    .foregroundStyle(isEndpoint ? Color.white : (isToday ? accentColor : .primary))
                                    .frame(width: 34, height: 34)
                                    .background {
                                        if isEndpoint {
                                            Circle().fill(accentColor)
                                        } else if isToday {
                                            Circle().strokeBorder(accentColor.opacity(0.6), lineWidth: 1)
                                        }
                                    }
                            }
                            .frame(maxWidth: .infinity, minHeight: 40)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    } else {
                        Color.clear.frame(height: 40)
                    }
                }
            }
        }
    }

    private func presetRange(_ label: String) -> (Date, Date) {
        let cal = gregorianCal()
        switch label {
        case "近 7 天":
            return (cal.date(byAdding: .day, value: -6, to: todayStart) ?? todayStart, todayStart)
        case "近 30 天":
            return (cal.date(byAdding: .day, value: -29, to: todayStart) ?? todayStart, todayStart)
        case "本月":
            let y = cal.component(.year, from: todayStart)
            let m = cal.component(.month, from: todayStart)
            return (localDayStart(year: y, month: m, day: 1), todayStart)
        default:
            let prev = cal.date(byAdding: .month, value: -1, to: todayStart) ?? todayStart
            let y = cal.component(.year, from: prev)
            let m = cal.component(.month, from: prev)
            return (localDayStart(year: y, month: m, day: 1), localDayStart(year: y, month: m, day: daysInMonth(year: y, month: m)))
        }
    }
}
