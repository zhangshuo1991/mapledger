import SwiftUI

struct AmountSheetView: View {
    let place: PlaceItem
    let initialCategory: ExpenseCategory
    let autoCategory: ExpenseCategory
    let remembered: Bool
    var primaryCurrency: String = "CNY"
    var secondaryCurrency: String = ""
    let accentColor: Color
    let hapticsEnabled: Bool
    var editingExpense: ExpenseItem? = nil
    let onDismiss: () -> Void
    let onSave: (Int64, ExpenseCategory, Date, String, String, Bool, String, Int, Int64?) -> Void
    var onUpdate: ((Int64, ExpenseCategory, Date, String, String) -> Void)? = nil

    @State private var amountText: String = ""
    @State private var currencyCode: String
    @State private var installmentCount: Int = 1
    @State private var customPerPeriodCents: Int64? = nil
    @State private var category: ExpenseCategory
    @State private var selectedAt: Date = Date()
    @State private var note: String = ""
    @State private var customName: String
    @State private var editingName: Bool
    @State private var showDatePicker: Bool = false
    @State private var showCurrencyPicker: Bool = false
    @State private var showInstallmentSetup: Bool = false
    @State private var shakePhase: CGFloat = 0
    @FocusState private var nameFocused: Bool
    @FocusState private var noteFocused: Bool

    init(
        place: PlaceItem,
        initialCategory: ExpenseCategory,
        autoCategory: ExpenseCategory,
        remembered: Bool,
        primaryCurrency: String = "CNY",
        secondaryCurrency: String = "",
        accentColor: Color,
        hapticsEnabled: Bool,
        editingExpense: ExpenseItem? = nil,
        onDismiss: @escaping () -> Void,
        onSave: @escaping (Int64, ExpenseCategory, Date, String, String, Bool, String, Int, Int64?) -> Void,
        onUpdate: ((Int64, ExpenseCategory, Date, String, String) -> Void)? = nil
    ) {
        self.place = place
        self.initialCategory = initialCategory
        self.autoCategory = autoCategory
        self.remembered = remembered
        self.primaryCurrency = primaryCurrency
        self.secondaryCurrency = secondaryCurrency
        self.accentColor = accentColor
        self.hapticsEnabled = hapticsEnabled
        self.editingExpense = editingExpense
        self.onDismiss = onDismiss
        self.onSave = onSave
        self.onUpdate = onUpdate

        if let edit = editingExpense {
            let normCur = CurrencyCatalog.normalize(edit.currencyCode)
            let origCents = edit.effectiveOriginalCents
            let info = CurrencyCatalog.info(for: normCur)
            let initialAmount: String = {
                guard origCents > 0 else { return "" }
                if info.zeroDecimals || origCents % 100 == 0 {
                    return String(origCents / 100)
                }
                return LedgerFormatter.money(cents: origCents, trimZeros: true)
            }()
            _amountText = State(initialValue: initialAmount)
            _currencyCode = State(initialValue: normCur)
            _category = State(initialValue: edit.category)
            _selectedAt = State(initialValue: edit.createdAt)
            _note = State(initialValue: edit.note)
            _customName = State(initialValue: edit.displayPlaceTitle)
            _editingName = State(initialValue: false)
        } else {
            _category = State(initialValue: initialCategory)
            _customName = State(initialValue: place.name)
            _editingName = State(initialValue: false)
            let detected = CurrencyCatalog.currencyForCountryCode(place.countryCode)
            let normPrimary = CurrencyCatalog.normalize(primaryCurrency)
            let initial = (detected != nil && detected != normPrimary) ? detected! : normPrimary
            _currencyCode = State(initialValue: initial)
        }
    }

    private var cents: Int64 {
        guard let dec = Decimal(string: amountText), dec > 0 else { return 0 }
        return NSDecimalNumber(decimal: dec * 100).int64Value
    }

    private var subtitleText: String {
        if place.isOnline { return OnlineChannels.typeName }
        return [place.typeName, place.distanceM > 0 ? LedgerFormatter.distance(place.distanceM) : ""]
            .filter { !$0.isEmpty }
            .joined(separator: " · ")
    }

    private var categoryHint: String {
        if category != initialCategory {
            return "已改为「\(category.label)」，下次在这里会自动使用"
        }
        if remembered {
            return "按你上次在这里的选择：\(category.label)"
        }
        return ""
    }

    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 3) {
                    if editingExpense == nil && !place.isOnline && editingName {
                        HStack(spacing: 8) {
                            TextField("地点名称", text: $customName)
                                .font(.headline.weight(.semibold))
                                .textFieldStyle(.plain)
                                .focused($nameFocused)
                                .submitLabel(.done)
                                .onSubmit {
                                    editingName = false
                                    nameFocused = false
                                }
                            Button {
                                editingName = false
                                nameFocused = false
                            } label: {
                                Image(systemName: "checkmark.circle.fill")
                                    .font(.subheadline)
                                    .foregroundStyle(accentColor)
                                    .frame(width: 36, height: 36)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                        .padding(.leading, 14)
                        .padding(.trailing, 4)
                        .frame(height: 44)
                        .background(Color.secondary.opacity(0.11), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous))
                        .overlay(
                            RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous)
                                .strokeBorder(accentColor.opacity(0.45), lineWidth: 1)
                        )
                    } else {
                        HStack(spacing: 8) {
                            Text(customName.isEmpty ? place.name : customName)
                                .font(.title3.weight(.semibold))
                                .lineLimit(1)
                            Spacer(minLength: 4)
                            if editingExpense == nil && !place.isOnline {
                                Image(systemName: "pencil")
                                    .font(.subheadline.weight(.medium))
                                    .foregroundStyle(.tertiary)
                            }
                        }
                        .contentShape(Rectangle())
                        .onTapGesture {
                            if editingExpense == nil && !place.isOnline {
                                editingName = true
                                nameFocused = true
                            }
                        }
                    }

                    if !subtitleText.isEmpty {
                        Text(subtitleText)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 18)

                let curInfo = CurrencyCatalog.info(for: currencyCode)
                let normPrimary = CurrencyCatalog.normalize(primaryCurrency)
                let detectedLocal = CurrencyCatalog.currencyForCountryCode(place.countryCode)
                let altCurrency: String = {
                    if currencyCode != normPrimary { return normPrimary }
                    if let detectedLocal, detectedLocal != normPrimary { return detectedLocal }
                    if !secondaryCurrency.isEmpty && secondaryCurrency != normPrimary { return secondaryCurrency }
                    return ""
                }()
                let offerInstallment = editingExpense == nil && (
                    InstallmentEngine.shouldOfferInstallment(
                        originalCents: cents,
                        currencyCode: currencyCode,
                        category: category
                    ) || installmentCount > 1
                )

                VStack(spacing: 6) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        HStack(spacing: 3) {
                            Text(curInfo.symbol)
                                .font(.system(size: 24, weight: .semibold, design: .rounded))
                                .foregroundStyle(cents > 0 ? accentColor : .secondary)
                            Image(systemName: "chevron.down")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundStyle(.secondary)
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(Color.secondary.opacity(0.09), in: Capsule())
                        .frame(minHeight: 40)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            Haptics.tick(hapticsEnabled)
                            if !altCurrency.isEmpty {
                                switchCurrency(to: altCurrency)
                            } else {
                                showCurrencyPicker = true
                            }
                        }
                        .onLongPressGesture {
                            Haptics.tick(hapticsEnabled)
                            showCurrencyPicker = true
                        }
                        Text(amountText.isEmpty ? "0" : amountText)
                            .font(.system(size: 48, weight: .bold, design: .rounded).monospacedDigit())
                            .foregroundStyle(amountText.isEmpty ? .tertiary : .primary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.55)
                            .contentTransition(.numericText())
                    }
                    .padding(.horizontal, 20)
                    Capsule()
                        .fill(cents > 0 ? accentColor : Color.secondary.opacity(0.22))
                        .frame(width: 32, height: 3)
                        .animation(.easeOut(duration: 0.2), value: cents > 0)
                }
                .frame(maxWidth: .infinity)
                .frame(height: 74)
                .contentShape(Rectangle())
                .onTapGesture {
                    editingName = false
                    nameFocused = false
                    noteFocused = false
                }
                .offset(x: sin(shakePhase * .pi * 6) * (1 - shakePhase) * 12)

                let isForeign = currencyCode != normPrimary
                if (isForeign && cents > 0) || offerInstallment {
                    HStack(spacing: 8) {
                        if isForeign && cents > 0 {
                            let converted = CurrencyCatalog.convertCents(cents, from: currencyCode, to: normPrimary)
                            Text("≈ \(CurrencyCatalog.formatOriginal(cents: converted, code: normPrimary)) \(normPrimary)")
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                        }
                        if offerInstallment {
                            let plan = InstallmentEngine.computePlan(
                                principalCents: cents,
                                count: installmentCount,
                                customPerPeriodCents: customPerPeriodCents
                            )
                            let label = installmentCount > 1
                                ? "\(installmentCount)期 · 每期\(CurrencyCatalog.formatOriginal(cents: plan.perPeriodAmounts.first ?? 0, code: currencyCode))"
                                : "分期"
                            Button {
                                Haptics.tick(hapticsEnabled)
                                editingName = false
                                nameFocused = false
                                noteFocused = false
                                showInstallmentSetup = true
                            } label: {
                                HStack(spacing: 4) {
                                    Image(systemName: "creditcard")
                                        .font(.caption2)
                                    Text(label)
                                        .font(.system(size: 11.5, weight: .medium))
                                        .lineLimit(1)
                                }
                                .fixedSize(horizontal: true, vertical: false)
                                .foregroundStyle(installmentCount > 1 ? accentColor : .secondary)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background(
                                    installmentCount > 1 ? accentColor.opacity(0.15) : Color.secondary.opacity(0.11),
                                    in: Capsule()
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.bottom, 4)
                    .transition(.opacity)
                }

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(ExpenseCategory.allCases) { cat in
                            let selected = cat == category
                            Button {
                                Haptics.tick(hapticsEnabled)
                                withAnimation(.spring(response: 0.28, dampingFraction: 0.78)) {
                                    category = cat
                                }
                            } label: {
                                HStack(spacing: 5) {
                                    Image(systemName: cat.symbolName)
                                        .font(.caption)
                                    Text(cat.label)
                                        .font(.caption.weight(.medium))
                                }
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .foregroundStyle(selected ? Color.white : .primary)
                                .padding(.horizontal, 12)
                                .frame(height: 34)
                                .background {
                                    if selected {
                                        Capsule().fill(cat.color)
                                    } else {
                                        Capsule()
                                            .fill(Color.secondary.opacity(0.11))
                                            .overlay(Capsule().strokeBorder(Color.primary.opacity(0.06), lineWidth: 0.6))
                                    }
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 6)
                }

                if editingExpense == nil && !categoryHint.isEmpty {
                    Text(categoryHint)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 20)
                        .padding(.bottom, 4)
                }

                HStack(spacing: 0) {
                    Button {
                        Haptics.tick(hapticsEnabled)
                        nameFocused = false
                        noteFocused = false
                        showDatePicker = true
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "calendar")
                                .font(.caption)
                                .foregroundStyle(accentColor)
                            Text("\(LedgerFormatter.relativeDay(selectedAt)) \(LedgerFormatter.hm(selectedAt))")
                                .font(.caption.weight(.medium).monospacedDigit())
                                .foregroundStyle(.primary)
                        }
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                    }
                    .buttonStyle(.plain)

                    Rectangle()
                        .fill(Color.secondary.opacity(0.22))
                        .frame(width: 1, height: 18)
                        .padding(.horizontal, 10)

                    HStack(spacing: 6) {
                        Image(systemName: "note.text")
                            .font(.caption)
                            .foregroundStyle(note.isEmpty ? Color.secondary : accentColor)
                        TextField("添加备注…", text: $note)
                            .font(.caption)
                            .focused($noteFocused)
                            .submitLabel(.done)
                            .onSubmit { noteFocused = false }
                    }
                    .frame(maxWidth: .infinity)
                }
                .padding(.horizontal, 14)
                .frame(height: 44)
                .background(Color.secondary.opacity(0.11), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous))
                .padding(.horizontal, 20)
                .padding(.top, 6)
                .padding(.bottom, 10)

                if !editingName && !nameFocused && !noteFocused {
                    keypad
                        .padding(.horizontal, 20)
                        .padding(.bottom, 12)
                }
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("完成") {
                    editingName = false
                    nameFocused = false
                    noteFocused = false
                }
                .fontWeight(.semibold)
            }
        }
        .sheet(isPresented: $showDatePicker) {
            GlassDateTimePickerSheet(
                initialDate: selectedAt,
                accentColor: accentColor,
                hapticsEnabled: hapticsEnabled,
                onCancel: { showDatePicker = false },
                onConfirm: { picked in
                    selectedAt = picked
                    showDatePicker = false
                }
            )
        }
        .sheet(isPresented: $showCurrencyPicker) {
            CurrencyPickerSheet(
                selectedCode: currencyCode,
                primaryCode: primaryCurrency,
                hapticsEnabled: hapticsEnabled,
                accentColor: accentColor
            ) { picked in
                switchCurrency(to: picked)
            }
        }
        .sheet(isPresented: $showInstallmentSetup) {
            InstallmentSetupSheet(
                principalCents: max(100, cents),
                currencyCode: currencyCode,
                initialCount: installmentCount,
                initialCustomPerPeriodCents: customPerPeriodCents,
                accentColor: accentColor,
                hapticsEnabled: hapticsEnabled
            ) { cnt, custom in
                installmentCount = cnt
                customPerPeriodCents = custom
            }
        }
        .presentationDetents([.height(585), .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(.ultraThinMaterial)
    }

    private var keypad: some View {
        let rows: [[String]] = [
            ["1", "2", "3"],
            ["4", "5", "6"],
            ["7", "8", "9"],
            [".", "0", "del"],
        ]
        return VStack(spacing: 10) {
            VStack(spacing: 8) {
                ForEach(rows, id: \.self) { row in
                    HStack(spacing: 8) {
                        ForEach(row, id: \.self) { key in
                            let isUtility = key == "." || key == "del"
                            Button {
                                pressKey(key)
                            } label: {
                                Group {
                                    if key == "del" {
                                        Image(systemName: "delete.backward")
                                            .font(.title3)
                                    } else {
                                        Text(key)
                                            .font(.title2.weight(.medium).monospacedDigit())
                                    }
                                }
                                .foregroundStyle(.primary)
                                .frame(maxWidth: .infinity)
                                .frame(height: 42)
                                .background(
                                    Color.secondary.opacity(isUtility ? 0.06 : 0.12),
                                    in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous)
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }

            Button {
                submit()
            } label: {
                let verb = editingExpense == nil ? "保存" : "保存修改"
                HStack(spacing: 6) {
                    if cents > 0 {
                        Image(systemName: "checkmark")
                            .font(.subheadline.weight(.bold))
                        Text("\(verb) · \(CurrencyCatalog.symbol(for: currencyCode))\(amountText)")
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    } else {
                        Text(verb)
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                    }
                }
                .foregroundStyle(cents > 0 ? Color.white : Color.secondary)
                .frame(maxWidth: .infinity)
                .frame(height: 44)
                .background(
                    cents > 0 ? accentColor : Color.secondary.opacity(0.14),
                    in: Capsule()
                )
                .modifier(LiquidBadgeSheenModifier(active: cents > 0))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(editingExpense == nil ? "保存" : "保存修改")
        }
    }

    private func switchCurrency(to nextCode: String) {
        currencyCode = nextCode
        if CurrencyCatalog.info(for: nextCode).zeroDecimals, let dotIdx = amountText.firstIndex(of: ".") {
            let intPart = String(amountText[..<dotIdx])
            amountText = intPart == "0" ? "" : intPart
        }
    }

    private func pressKey(_ key: String) {
        let isZeroDecimal = CurrencyCatalog.info(for: currencyCode).zeroDecimals
        switch key {
        case "del":
            guard !amountText.isEmpty else { triggerReject(); return }
            Haptics.tick(hapticsEnabled)
            amountText.removeLast()
        case ".":
            guard !isZeroDecimal, !amountText.contains(".") else { triggerReject(); return }
            Haptics.tick(hapticsEnabled)
            amountText = amountText.isEmpty ? "0." : "\(amountText)."
        default:
            if let dotIdx = amountText.firstIndex(of: ".") {
                let decimals = amountText.distance(from: dotIdx, to: amountText.endIndex) - 1
                if decimals >= 2 { triggerReject(); return }
            } else if amountText.count >= 9 {
                triggerReject()
                return
            }
            Haptics.tick(hapticsEnabled)
            amountText = (amountText == "0") ? key : "\(amountText)\(key)"
        }
    }

    private func submit() {
        guard cents > 0 else { triggerReject(); return }
        Haptics.confirm(hapticsEnabled)
        if editingExpense != nil {
            onUpdate?(cents, category, selectedAt, note, currencyCode)
        } else {
            let finalName = customName.trimmingCharacters(in: .whitespacesAndNewlines)
            onSave(cents, category, selectedAt, note, finalName.isEmpty ? place.name : finalName, !place.isOnline, currencyCode, installmentCount, customPerPeriodCents)
        }
    }

    private func triggerReject() {
        Haptics.reject(hapticsEnabled)
        shakePhase = 0
        withAnimation(.linear(duration: 0.36)) {
            shakePhase = 1
        }
    }
}
