import SwiftUI

struct CurrencyPickerSheet: View {
    let selectedCode: String
    let primaryCode: String
    var allowClearOption: Bool = false
    var title: String = "选择币种"
    let hapticsEnabled: Bool
    let accentColor: Color
    let onSelect: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: accentColor)

                List {
                    if allowClearOption {
                        Button {
                            Haptics.tick(hapticsEnabled)
                            onSelect("")
                            dismiss()
                        } label: {
                            HStack {
                                Text("暂不设置副币种")
                                    .foregroundStyle(.primary)
                                Spacer()
                                if selectedCode.isEmpty {
                                    Image(systemName: "checkmark")
                                        .foregroundStyle(accentColor)
                                }
                            }
                        }
                    }
                    ForEach(CurrencyCatalog.all) { cur in
                        let active = cur.code == selectedCode
                        Button {
                            Haptics.tick(hapticsEnabled)
                            onSelect(cur.code)
                            dismiss()
                        } label: {
                            HStack(spacing: 12) {
                                Text(cur.symbol)
                                    .font(.headline.monospacedDigit())
                                    .foregroundStyle(active ? accentColor : .primary)
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.8)
                                    .frame(width: 52, alignment: .leading)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("\(cur.code) · \(cur.nameZh)")
                                        .font(.subheadline.weight(.medium))
                                        .foregroundStyle(.primary)
                                    if cur.code == primaryCode && !allowClearOption {
                                        Text("主币种")
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                Spacer()
                                if active {
                                    Image(systemName: "checkmark")
                                        .foregroundStyle(accentColor)
                                }
                            }
                        }
                    }
                }
                .scrollContentBackground(.hidden)
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

struct InstallmentSetupSheet: View {
    let principalCents: Int64
    let currencyCode: String
    let initialCount: Int
    let initialCustomPerPeriodCents: Int64?
    let accentColor: Color
    let hapticsEnabled: Bool
    let onConfirm: (Int, Int64?) -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var selectedCount: Int
    @State private var customText: String
    @FocusState private var customFocused: Bool

    init(
        principalCents: Int64,
        currencyCode: String,
        initialCount: Int,
        initialCustomPerPeriodCents: Int64?,
        accentColor: Color,
        hapticsEnabled: Bool,
        onConfirm: @escaping (Int, Int64?) -> Void
    ) {
        self.principalCents = principalCents
        self.currencyCode = currencyCode
        self.initialCount = initialCount
        self.initialCustomPerPeriodCents = initialCustomPerPeriodCents
        self.accentColor = accentColor
        self.hapticsEnabled = hapticsEnabled
        self.onConfirm = onConfirm
        _selectedCount = State(initialValue: initialCount > 1 ? initialCount : 6)
        if let custom = initialCustomPerPeriodCents, custom > 0 {
            let info = CurrencyCatalog.info(for: currencyCode)
            _customText = State(initialValue: String(format: info.zeroDecimals ? "%.0f" : "%.2f", Double(custom) / 100.0))
        } else {
            _customText = State(initialValue: "")
        }
    }

    private var customCents: Int64? {
        guard let v = Double(customText), v > 0 else { return nil }
        return Int64((v * 100.0).rounded())
    }

    var body: some View {
        let cur = CurrencyCatalog.info(for: currencyCode)
        let preview = InstallmentEngine.computePlan(
            principalCents: principalCents,
            count: selectedCount,
            customPerPeriodCents: customCents
        )
        let defaultPer = InstallmentEngine.computePlan(principalCents: principalCents, count: selectedCount).perPeriodAmounts.first ?? 0

        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    HStack(spacing: 8) {
                        ForEach(InstallmentEngine.quickCounts, id: \.self) { cnt in
                            let active = selectedCount == cnt
                            Button {
                                Haptics.tick(hapticsEnabled)
                                selectedCount = cnt
                            } label: {
                                Text("\(cnt)期")
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.85)
                                    .foregroundStyle(active ? .white : .primary)
                                    .frame(maxWidth: .infinity)
                                    .frame(height: 38)
                                    .background(active ? accentColor : Color.secondary.opacity(0.12), in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    VStack(alignment: .leading, spacing: 6) {
                        Text("每期实付（留空默认免息 \(CurrencyCatalog.formatOriginal(cents: defaultPer, code: currencyCode))）")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        HStack(spacing: 6) {
                            Text(cur.symbol)
                                .font(.title3.weight(.semibold))
                                .foregroundStyle(.secondary)
                            TextField("有息费时直接填结账页每期金额", text: $customText)
                                .keyboardType(.decimalPad)
                                .focused($customFocused)
                                .font(.title3.weight(.semibold).monospacedDigit())
                            if !customText.isEmpty {
                                Button {
                                    customText = ""
                                } label: {
                                    Image(systemName: "xmark.circle.fill")
                                        .foregroundStyle(.secondary)
                                        .frame(width: 36, height: 36)
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .background(Color.secondary.opacity(0.10), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous))
                    }

                    Text(
                        preview.feeCents > 0
                            ? "共还 \(CurrencyCatalog.formatOriginal(cents: preview.totalRepayCents, code: currencyCode)) · 含息费 \(CurrencyCatalog.formatOriginal(cents: preview.feeCents, code: currencyCode)) (+\(String(format: "%.1f", preview.feePercent))%)"
                            : "0% 免息 · 自动分 \(selectedCount) 个月计入账单"
                    )
                    .font(.caption.weight(.medium))
                    .foregroundStyle(preview.feeCents > 0 ? accentColor : .secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)

                    HStack(spacing: 10) {
                        Button {
                            Haptics.tick(hapticsEnabled)
                            onConfirm(1, nil)
                            dismiss()
                        } label: {
                            Text("不分期")
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.85)
                                .foregroundStyle(.secondary)
                                .padding(.horizontal, 18)
                                .frame(height: DesignMetrics.compactActionHeight)
                                .background(Color.secondary.opacity(0.12), in: Capsule())
                        }
                        .buttonStyle(.plain)

                        Button {
                            Haptics.tick(hapticsEnabled)
                            onConfirm(selectedCount, customCents)
                            dismiss()
                        } label: {
                            Text("确认 \(selectedCount) 期")
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.85)
                                .foregroundStyle(.white)
                                .frame(maxWidth: .infinity)
                                .frame(height: DesignMetrics.compactActionHeight)
                                .background(accentColor, in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(20)
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("分期计划 · \(CurrencyCatalog.formatOriginal(cents: principalCents, code: currencyCode))")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { dismiss() }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") { customFocused = false }
                        .fontWeight(.semibold)
                }
            }
        }
        .presentationDetents([.height(360), .medium, .large])
    }
}

struct InstallmentManageSheet: View {
    let targetExpense: ExpenseItem
    let groupExpenses: [ExpenseItem]
    let accentColor: Color
    let hapticsEnabled: Bool
    let onUpdateAmount: (Int64, Bool) -> Void
    let onUpdateTotal: (Int, Int64) -> Void
    let onSettleEarly: () -> Void
    let onDeleteGroup: () -> Void
    @Environment(\.dismiss) private var dismiss

    @State private var amountText: String
    @State private var applyToRemaining: Bool = true
    @State private var totalCount: Int
    @State private var confirmDelete: Bool = false
    @FocusState private var amountFocused: Bool

    init(
        targetExpense: ExpenseItem,
        groupExpenses: [ExpenseItem],
        accentColor: Color,
        hapticsEnabled: Bool,
        onUpdateAmount: @escaping (Int64, Bool) -> Void,
        onUpdateTotal: @escaping (Int, Int64) -> Void,
        onSettleEarly: @escaping () -> Void,
        onDeleteGroup: @escaping () -> Void
    ) {
        self.targetExpense = targetExpense
        self.groupExpenses = groupExpenses
        self.accentColor = accentColor
        self.hapticsEnabled = hapticsEnabled
        self.onUpdateAmount = onUpdateAmount
        self.onUpdateTotal = onUpdateTotal
        self.onSettleEarly = onSettleEarly
        self.onDeleteGroup = onDeleteGroup
        let info = CurrencyCatalog.info(for: targetExpense.currencyCode)
        _amountText = State(initialValue: String(format: info.zeroDecimals ? "%.0f" : "%.2f", Double(targetExpense.effectiveOriginalCents) / 100.0))
        _totalCount = State(initialValue: min(max(targetExpense.installmentTotal, 2), 36))
    }

    private var parsedCents: Int64 {
        guard let v = Double(amountText), v > 0 else { return 0 }
        return Int64((v * 100.0).rounded())
    }

    private var remainingCount: Int {
        groupExpenses.filter { $0.installmentIndex >= targetExpense.installmentIndex }.count
    }

    var body: some View {
        let cur = CurrencyCatalog.info(for: targetExpense.currencyCode)
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: accentColor)

                List {
                    Section("第 \(targetExpense.installmentIndex)/\(targetExpense.installmentTotal) 期 · 剩余 \(remainingCount) 期") {
                        HStack(spacing: 8) {
                            Text(cur.symbol)
                                .font(.headline)
                                .foregroundStyle(.secondary)
                            TextField("每期金额", text: $amountText)
                                .keyboardType(.decimalPad)
                                .focused($amountFocused)
                                .font(.title3.weight(.semibold).monospacedDigit())
                        }
                        Picker("生效范围", selection: $applyToRemaining) {
                            Text("同步剩余各期").tag(true)
                            Text("仅修改本期").tag(false)
                        }
                        .pickerStyle(.segmented)

                        Stepper("总期数：\(totalCount) 期", value: $totalCount, in: 2...36)
                    }

                    Section {
                        Button {
                            guard parsedCents > 0 else { return }
                            Haptics.confirm(hapticsEnabled)
                            if totalCount != targetExpense.installmentTotal {
                                onUpdateTotal(totalCount, parsedCents)
                            } else {
                                onUpdateAmount(parsedCents, applyToRemaining)
                            }
                            dismiss()
                        } label: {
                            Text("保存分期修改")
                                .font(.subheadline.weight(.semibold))
                                .lineLimit(1)
                                .foregroundStyle(parsedCents > 0 ? accentColor : .secondary)
                                .frame(maxWidth: .infinity, alignment: .center)
                        }
                        .disabled(parsedCents <= 0)
                    }

                    Section {
                        if remainingCount > 1 {
                            Button {
                                Haptics.confirm(hapticsEnabled)
                                onSettleEarly()
                                dismiss()
                            } label: {
                                Text("提前结清（合并剩余 \(remainingCount) 期到本月）")
                                    .foregroundStyle(accentColor)
                            }
                        }
                        if !confirmDelete {
                            Button(role: .destructive) {
                                Haptics.tick(hapticsEnabled)
                                confirmDelete = true
                            } label: {
                                Text("删除整组分期")
                            }
                        } else {
                            Button(role: .destructive) {
                                Haptics.reject(hapticsEnabled)
                                onDeleteGroup()
                                dismiss()
                            } label: {
                                Text("确认删除整组 \(targetExpense.installmentTotal) 期记录")
                                    .fontWeight(.bold)
                            }
                        }
                    }
                }
                .scrollContentBackground(.hidden)
                .scrollDismissesKeyboard(.interactively)
            }
            .navigationTitle(targetExpense.placeName)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") { amountFocused = false }
                        .fontWeight(.semibold)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
