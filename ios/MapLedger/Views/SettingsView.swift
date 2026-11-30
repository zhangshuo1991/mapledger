import SwiftUI
import UniformTypeIdentifiers

struct ShareExportPayload: Identifiable {
    let id = UUID()
    let items: [Any]
}

struct SettingsView: View {
    let vm: LedgerViewModel
    @Bindable var settings: SettingsStore

    @Environment(\.dismiss) private var dismiss
    @Namespace private var glassNS
    @State private var budgetText: String = ""
    @State private var vaultPassphrase: String = ""
    @State private var vaultBusy: Bool = false
    @State private var cloudKitStatus: String = "检测中…"
    @State private var showVaultImporter = false
    @State private var showClearOverridesAlert = false
    @State private var showClearAllAlert = false
    @State private var shareItem: ShareExportPayload?
    @State private var noticeText: String?
    @State private var showPrimaryCurrencyPicker = false
    @State private var showSecondaryCurrencyPicker = false
    @State private var fxLastDate: Date? = CurrencyCatalog.lastUpdatedDate()
    @State private var refreshingFx = false
    @FocusState private var budgetFocused: Bool
    @FocusState private var vaultFocused: Bool

    private var accent: Color { settings.accent.color }

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: accent)

                ScrollView {
                    VStack(spacing: 16) {
                        liveTheaterPreviewCard
                        walkerCharacterTiles
                        appearanceCard
                        mapExplorationCard
                        currencyCard
                        budgetCycleCard
                        localPrivacyCard
                        encryptedVaultCard
                        exportDataRow
                        dangerZoneCard
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 32)
                }
                .adaptiveSoftScrollEdge()
            }
            .navigationTitle("设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("完成") { dismiss() }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") {
                        budgetFocused = false
                        vaultFocused = false
                    }
                    .fontWeight(.semibold)
                }
            }
            .onAppear {
                if settings.monthlyBudgetCents > 0 {
                    budgetText = LedgerFormatter.money(cents: settings.monthlyBudgetCents, trimZeros: true)
                }
                vaultPassphrase = EncryptedVaultService.loadPassphrase()
                Task {
                    cloudKitStatus = await EncryptedVaultService.checkCloudKitAvailability()
                }
            }
            .fileImporter(
                isPresented: $showVaultImporter,
                allowedContentTypes: [.data, .item]
            ) { result in
                switch result {
                case let .success(url):
                    let pass = vaultPassphrase
                    vaultBusy = true
                    Task {
                        defer { vaultBusy = false }
                        do {
                            let count = try await vm.importEncryptedVault(from: url, passphrase: pass)
                            EncryptedVaultService.savePassphrase(pass)
                            noticeText = "解密恢复完成：新增 \(count) 条记录"
                        } catch {
                            noticeText = error.localizedDescription
                        }
                    }
                case let .failure(err):
                    noticeText = err.localizedDescription
                }
            }
            .alert("清除地点分类记忆？", isPresented: $showClearOverridesAlert) {
                Button("取消", role: .cancel) {}
                Button("清除", role: .destructive) {
                    vm.clearOverrides()
                    noticeText = "已清除地点分类记忆"
                }
            }
            .alert("清空全部消费记录？", isPresented: $showClearAllAlert) {
                Button("取消", role: .cancel) {}
                Button("清空", role: .destructive) {
                    vm.clearAllExpenses()
                    noticeText = "已清空全部记录"
                }
            }
            .sheet(item: $shareItem) { payload in
                ShareSheet(items: payload.items)
            }
            .sheet(isPresented: $showPrimaryCurrencyPicker) {
                CurrencyPickerSheet(
                    selectedCode: settings.primaryCurrency,
                    primaryCode: settings.primaryCurrency,
                    allowClearOption: false,
                    title: "选择主记账币种",
                    hapticsEnabled: settings.hapticsEnabled,
                    accentColor: accent
                ) { code in
                    let old = settings.primaryCurrency
                    settings.primaryCurrency = code
                    vm.rebaseCurrency(from: old, to: settings.primaryCurrency)
                }
            }
            .sheet(isPresented: $showSecondaryCurrencyPicker) {
                CurrencyPickerSheet(
                    selectedCode: settings.secondaryCurrency,
                    primaryCode: settings.primaryCurrency,
                    allowClearOption: true,
                    title: "选择旅行/常用副币种",
                    hapticsEnabled: settings.hapticsEnabled,
                    accentColor: accent
                ) { code in
                    settings.secondaryCurrency = code
                }
            }
            .overlay(alignment: .top) {
                if let msg = noticeText {
                    Text(msg)
                        .font(.caption.weight(.semibold))
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .mapLedgerGlass(in: Capsule(), strong: true)
                        .padding(.top, 12)
                        .transition(.move(edge: .top).combined(with: .opacity))
                        .onAppear {
                            Task {
                                try? await Task.sleep(for: .seconds(2))
                                withAnimation { noticeText = nil }
                            }
                        }
                }
            }
        }
    }

    private var liveTheaterPreviewCard: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0, paused: !settings.glassBlurEnabled)) { timeline in
            let t = settings.glassBlurEnabled
                ? Float(timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1000.0))
                : 0
            ZStack {
                RoundedRectangle(cornerRadius: 24, style: .continuous)
                    .fill(.ultraThinMaterial)
                    .overlay {
                        if settings.glassBlurEnabled {
                            RoundedRectangle(cornerRadius: 24, style: .continuous)
                                .fill(accent.opacity(0.08))
                                .visualEffect { inner, proxy in
                                    inner.colorEffect(
                                        ShaderLibrary.auroraCurtain(
                                            .float2(Float(proxy.size.width), Float(proxy.size.height)),
                                            .float(t),
                                            .color(accent)
                                        )
                                    )
                                }
                                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                        } else {
                            RoundedRectangle(cornerRadius: 24, style: .continuous)
                                .fill(accent.opacity(0.08))
                        }
                    }
                    .overlay {
                        RoundedRectangle(cornerRadius: 24, style: .continuous)
                            .strokeBorder(Color.primary.opacity(0.10), lineWidth: 0.9)
                    }

                HStack(spacing: 14) {
                    VectorAvatarPreviewView(avatar: settings.walkerAvatar, accentColor: accent, isMoving: settings.glassBlurEnabled, scale: 1.45)
                        .frame(width: 78, height: 68)
                        .background(Color.primary.opacity(0.06), in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                    VStack(alignment: .leading, spacing: 5) {
                        HStack(spacing: 6) {
                            Text(settings.walkerAvatar.rawValue)
                                .font(.headline)
                                .lineLimit(1)
                            Text(settings.accent.rawValue)
                                .font(.caption2.weight(.semibold))
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .foregroundStyle(accent)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 2)
                                .background(accent.opacity(0.14), in: Capsule())
                        }
                        Text("实时预览漫游角色与主题流光")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        let radiusLabel = settings.searchRadiusM >= 1000
                            ? (settings.searchRadiusM % 1000 == 0
                                ? "\(settings.searchRadiusM / 1000)km"
                                : String(format: "%.1fkm", Double(settings.searchRadiusM) / 1000.0))
                            : "\(settings.searchRadiusM)m"
                        Text(settings.pureMapMode ? "地图纯净模式开启中" : "地图探索半径 \(radiusLabel)")
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                    Spacer(minLength: 0)
                }
                .padding(14)
            }
            .frame(maxWidth: .infinity)
            .shadow(color: accent.opacity(0.10), radius: 12, y: 5)
        }
    }

    private var walkerCharacterTiles: some View {
        VStack(alignment: .leading, spacing: 8) {
            sectionTitle("轨迹漫游伙伴")
            AdaptiveGlassGroup(spacing: 10) {
                HStack(spacing: 10) {
                    ForEach(WalkerAvatar.allCases) { avatar in
                        let selected = settings.walkerAvatar == avatar
                        Button {
                            Haptics.tick(settings.hapticsEnabled)
                            withAnimation(.spring(response: 0.34, dampingFraction: 0.76)) {
                                settings.walkerAvatar = avatar
                            }
                        } label: {
                            VStack(spacing: 6) {
                                VectorAvatarPreviewView(
                                    avatar: avatar,
                                    accentColor: accent,
                                    isMoving: selected && settings.glassBlurEnabled,
                                    scale: selected ? 1.18 : 1.0
                                )
                                .frame(height: 46)

                                Text(avatar.rawValue)
                                    .font(.caption.weight(selected ? .bold : .medium))
                                    .lineLimit(1)
                                    .foregroundStyle(selected ? accent : .primary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                            .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous), interactive: true)
                            .overlay {
                                RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous)
                                    .strokeBorder(selected ? accent : Color.clear, lineWidth: 1.6)
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var appearanceCard: some View {
        glassSection("外观与流光") {
            VStack(spacing: 14) {
                HStack {
                    Text("强调色")
                        .font(.subheadline.weight(.medium))
                    Spacer()
                    HStack(spacing: 4) {
                        ForEach(AccentPreset.allCases) { preset in
                            let selected = settings.accent == preset
                            Button {
                                Haptics.tick(settings.hapticsEnabled)
                                withAnimation(.spring(response: 0.32, dampingFraction: 0.72)) {
                                    settings.accent = preset
                                }
                            } label: {
                                ZStack {
                                    Circle()
                                        .fill(
                                            LinearGradient(
                                                colors: [preset.color.opacity(0.82), preset.color],
                                                startPoint: .topLeading,
                                                endPoint: .bottomTrailing
                                            )
                                        )
                                        .frame(width: 26, height: 26)
                                        .modifier(LiquidBadgeSheenModifier(active: selected))
                                    if selected {
                                        Circle()
                                            .strokeBorder(Color.white, lineWidth: 2)
                                            .frame(width: 26, height: 26)
                                        Circle()
                                            .strokeBorder(preset.color.opacity(0.65), lineWidth: 2)
                                            .frame(width: 33, height: 33)
                                    }
                                }
                                .frame(width: 40, height: 44)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                Divider().opacity(0.28)

                segmentedRow(
                    title: "外观模式",
                    options: ThemeMode.allCases,
                    selection: settings.themeMode,
                    label: \.rawValue,
                    namespaceId: "themeSeg"
                ) { next in
                    settings.themeMode = next
                }

                Divider().opacity(0.28)

                Toggle("毛玻璃与动态流光", isOn: $settings.glassBlurEnabled)
                    .font(.subheadline)
                    .tint(accent)
            }
        }
    }

    private var mapExplorationCard: some View {
        glassSection("地图探索") {
            VStack(spacing: 14) {
                segmentedRow(
                    title: "地图样式",
                    options: MapStyleMode.allCases,
                    selection: settings.mapStyle,
                    label: \.rawValue,
                    namespaceId: "mapStyleSeg"
                ) { next in
                    settings.mapStyle = next
                }

                Divider().opacity(0.28)

                segmentedRow(
                    title: "周边半径",
                    options: [300, 800, 1500],
                    selection: settings.searchRadiusM,
                    label: { $0 >= 1000 ? "1.5km" : "\($0)m" },
                    namespaceId: "radiusSeg"
                ) { next in
                    settings.searchRadiusM = next
                    vm.refreshNearbyForNewRadius()
                }

                Divider().opacity(0.28)

                Toggle("纯净模式（只看消费足迹）", isOn: $settings.pureMapMode)
                    .font(.subheadline)
                    .tint(accent)
            }
        }
    }

    private var currencyCard: some View {
        let primaryInfo = CurrencyCatalog.info(for: settings.primaryCurrency)
        let secCode = settings.secondaryCurrency.trimmingCharacters(in: .whitespacesAndNewlines)
        let secInfo = secCode.isEmpty ? nil : CurrencyCatalog.info(for: secCode)
        return glassSection("币种与汇率") {
            VStack(spacing: 10) {
                Button {
                    Haptics.tick(settings.hapticsEnabled)
                    showPrimaryCurrencyPicker = true
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("主记账币种")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.primary)
                            Text("\(primaryInfo.symbol) \(primaryInfo.code) · \(primaryInfo.nameZh)")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 3)
                }
                .buttonStyle(.plain)

                Divider().opacity(0.28)

                Button {
                    Haptics.tick(settings.hapticsEnabled)
                    showSecondaryCurrencyPicker = true
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("旅行/常用副币种")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.primary)
                            Text(secInfo.map { "\($0.symbol) \($0.code) · \($0.nameZh)" } ?? "未设置（自动按所在国家/地区识别）")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 3)
                }
                .buttonStyle(.plain)

                Divider().opacity(0.28)

                Button {
                    guard !refreshingFx else { return }
                    Haptics.tick(settings.hapticsEnabled)
                    refreshingFx = true
                    Task {
                        let ok = await vm.refreshFxRates()
                        fxLastDate = CurrencyCatalog.lastUpdatedDate()
                        refreshingFx = false
                        noticeText = ok ? "汇率已更新" : "离线模式：使用内置汇率"
                    }
                } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("刷新实时汇率")
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(.primary)
                            Text(fxLastDate.map { "最近同步：\(LedgerFormatter.mdTime($0))" } ?? "内置离线基准汇率")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        if refreshingFx {
                            ProgressView().controlSize(.small)
                        } else {
                            Image(systemName: "arrow.clockwise").font(.caption).foregroundStyle(accent)
                        }
                    }
                    .padding(.vertical, 3)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private var budgetCycleCard: some View {
        glassSection("账本与预算") {
            VStack(spacing: 12) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("账单周期")
                            .font(.subheadline.weight(.medium))
                        Text("每月 \(settings.billingStartDay) 日起算账单月")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                    HStack(spacing: 2) {
                        Button {
                            Haptics.tick(settings.hapticsEnabled)
                            let old = settings.billingStartDay
                            settings.billingStartDay = max(1, old - 1)
                            vm.syncBillingMonthIfNeeded(oldStartDay: old)
                        } label: {
                            Image(systemName: "minus")
                                .font(.caption.weight(.bold))
                                .frame(width: 30, height: 30)
                                .background(Color.secondary.opacity(0.14), in: Circle())
                                .frame(width: 44, height: 44)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)

                        Text("\(settings.billingStartDay)日")
                            .font(.subheadline.weight(.semibold).monospacedDigit())
                            .frame(minWidth: 34)

                        Button {
                            Haptics.tick(settings.hapticsEnabled)
                            let old = settings.billingStartDay
                            settings.billingStartDay = min(28, old + 1)
                            vm.syncBillingMonthIfNeeded(oldStartDay: old)
                        } label: {
                            Image(systemName: "plus")
                                .font(.caption.weight(.bold))
                                .frame(width: 30, height: 30)
                                .background(Color.secondary.opacity(0.14), in: Circle())
                                .frame(width: 44, height: 44)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }

                Divider().opacity(0.28)

                VStack(alignment: .leading, spacing: 8) {
                    let budgetSym = CurrencyCatalog.symbol(for: settings.primaryCurrency)
                    HStack {
                        Text("月度预算 (\(budgetSym))")
                            .font(.subheadline.weight(.medium))
                        Spacer()
                        TextField("0 表示不设", text: $budgetText)
                            .keyboardType(.decimalPad)
                            .focused($budgetFocused)
                            .multilineTextAlignment(.trailing)
                            .font(.subheadline.weight(.semibold).monospacedDigit())
                            .frame(width: 110)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(Color.secondary.opacity(0.12), in: Capsule())
                            .onChange(of: budgetText) { _, val in
                                let cleaned = val.trimmingCharacters(in: .whitespacesAndNewlines)
                                let yuan = Double(cleaned) ?? 0
                                settings.monthlyBudgetCents = Int64((max(0, yuan) * 100.0).rounded())
                            }
                    }

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            ForEach([("不设", 0), ("\(budgetSym)2000", 2000), ("\(budgetSym)3000", 3000), ("\(budgetSym)5000", 5000)], id: \.0) { label, yuan in
                                let targetCents = Int64(yuan) * 100
                                let active = settings.monthlyBudgetCents == targetCents
                                Button {
                                    Haptics.tick(settings.hapticsEnabled)
                                    settings.monthlyBudgetCents = targetCents
                                    budgetText = yuan == 0 ? "" : String(yuan)
                                } label: {
                                    Text(label)
                                        .font(.caption.weight(.medium))
                                        .lineLimit(1)
                                        .fixedSize(horizontal: true, vertical: false)
                                        .foregroundStyle(active ? Color.white : .primary)
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(active ? accent : Color.secondary.opacity(0.12), in: Capsule())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }

                Divider().opacity(0.28)

                Toggle("触感反馈", isOn: $settings.hapticsEnabled)
                    .font(.subheadline)
                    .tint(accent)
            }
        }
    }

    private var localPrivacyCard: some View {
        glassSection("离线隐私") {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 10) {
                    ZStack {
                        Circle()
                            .fill(accent.opacity(0.14))
                            .frame(width: 34, height: 34)
                        Image(systemName: "lock.shield.fill")
                            .font(.subheadline.weight(.semibold))
                            .foregroundStyle(accent)
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text("100% 本地离线引擎")
                            .font(.subheadline.weight(.semibold))
                        Text("所有消费足迹、金额与备注仅保存在你的设备中，不联网、不调用云端 AI，点开即刻 0ms 呈现漫游剧场。")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(["零上传", "0ms 瞬开", "本地 \(vm.allExpenses.count) 条"], id: \.self) { tag in
                            Text(tag)
                                .font(.caption2.weight(.semibold))
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .foregroundStyle(accent)
                                .padding(.horizontal, 9)
                                .padding(.vertical, 4)
                                .background(accent.opacity(0.12), in: Capsule())
                        }
                    }
                }
            }
        }
    }

    private var encryptedVaultCard: some View {
        glassSection("端到端加密同步 · Vault") {
            VStack(alignment: .leading, spacing: 12) {
                Text("本地使用 AES-256-GCM + PBKDF2-SHA256 先加密后打包（密钥仅存 iOS Keychain），生成 .mapledger.enc 可直接存入「iCloud 云盘」跨苹果设备同步。")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                VStack(alignment: .leading, spacing: 4) {
                    Text("同步口令（新快照至少 \(EncryptedVaultService.minSealPassphraseLength) 位）")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(.secondary)
                    SecureField("设置或输入用于加解密的口令", text: $vaultPassphrase)
                        .focused($vaultFocused)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .font(.subheadline)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 9)
                        .background(Color.secondary.opacity(0.12), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous))
                        .onChange(of: vaultPassphrase) { _, val in
                            EncryptedVaultService.savePassphrase(val)
                        }
                }

                HStack(spacing: 10) {
                    Button {
                        Haptics.tick(settings.hapticsEnabled)
                        guard !vaultBusy else { return }
                        let pass = vaultPassphrase
                        vaultBusy = true
                        Task {
                            defer { vaultBusy = false }
                            do {
                                let url = try await vm.exportEncryptedVault(passphrase: pass)
                                EncryptedVaultService.savePassphrase(pass)
                                shareItem = ShareExportPayload(items: [url])
                            } catch {
                                noticeText = error.localizedDescription
                            }
                        }
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "lock.doc.fill")
                            Text(vaultBusy ? "加密中…" : "导出加密快照")
                                .font(.caption.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                        }
                        .foregroundStyle(Color.white)
                        .frame(maxWidth: .infinity)
                        .frame(height: 40)
                        .background(accent, in: Capsule())
                        .modifier(LiquidBadgeSheenModifier(active: vaultPassphrase.count >= EncryptedVaultService.minSealPassphraseLength))
                    }
                    .buttonStyle(.plain)

                    Button {
                        Haptics.tick(settings.hapticsEnabled)
                        guard !vaultBusy,
                              vaultPassphrase.trimmingCharacters(in: .whitespacesAndNewlines).count >= EncryptedVaultService.minOpenPassphraseLength else {
                            noticeText = VaultError.emptyPassphrase.localizedDescription
                            return
                        }
                        showVaultImporter = true
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "arrow.down.doc.fill")
                            Text("导入恢复")
                                .font(.caption.weight(.semibold))
                                .lineLimit(1)
                                .minimumScaleFactor(0.8)
                        }
                        .foregroundStyle(accent)
                        .frame(maxWidth: .infinity)
                        .frame(height: 40)
                        .background(accent.opacity(0.14), in: Capsule())
                    }
                    .buttonStyle(.plain)
                }

                HStack(spacing: 6) {
                    Image(systemName: "icloud.fill")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    Text(cloudKitStatus)
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }
        }
    }

    private var exportDataRow: some View {
        VStack(alignment: .leading, spacing: 8) {
            sectionTitle("数据导出")
            HStack(spacing: 10) {
                Button {
                    Haptics.tick(settings.hapticsEnabled)
                    let csv = LedgerExporter.exportToCsv(vm.allExpenses)
                    if let url = LedgerExporter.writeTempFile(content: csv, filename: "mapledger-export.csv") {
                        shareItem = ShareExportPayload(items: [url])
                    }
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "tablecells").foregroundStyle(accent)
                        Text("导出 CSV")
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: DesignMetrics.compactActionHeight)
                    .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous), interactive: true)
                }
                .buttonStyle(.plain)

                Button {
                    Haptics.tick(settings.hapticsEnabled)
                    let json = LedgerExporter.exportToJson(vm.allExpenses)
                    if let url = LedgerExporter.writeTempFile(content: json, filename: "mapledger-export.json") {
                        shareItem = ShareExportPayload(items: [url])
                    }
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "curlybraces").foregroundStyle(accent)
                        Text("导出 JSON")
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: DesignMetrics.compactActionHeight)
                    .mapLedgerGlass(in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous), interactive: true)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private var dangerZoneCard: some View {
        glassSection("清理与重置") {
            VStack(spacing: 10) {
                Button {
                    showClearOverridesAlert = true
                } label: {
                    HStack {
                        Text("清除地点分类记忆")
                            .font(.subheadline)
                            .foregroundStyle(.primary)
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.plain)

                Divider().opacity(0.28)

                Button {
                    showClearAllAlert = true
                } label: {
                    HStack {
                        Text("清空全部消费记录 (\(vm.allExpenses.count) 条)")
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.red)
                        Spacer()
                        Image(systemName: "trash").font(.caption).foregroundStyle(.red)
                    }
                    .padding(.vertical, 4)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func sectionTitle(_ text: String) -> some View {
        Text(text)
            .font(.caption.weight(.semibold))
            .foregroundStyle(.secondary)
            .padding(.leading, 6)
    }

    private func glassSection<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            sectionTitle(title)
            content()
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 22, style: .continuous), strong: false)
        }
    }

    private func segmentedRow<T: Hashable>(
        title: String,
        options: [T],
        selection: T,
        label: @escaping (T) -> String,
        namespaceId: String,
        onSelect: @escaping (T) -> Void
    ) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .font(.subheadline.weight(.medium))
            HStack(spacing: 4) {
                ForEach(options, id: \.self) { opt in
                    let active = opt == selection
                    Button {
                        Haptics.tick(settings.hapticsEnabled)
                        withAnimation(.spring(response: 0.32, dampingFraction: 0.78)) {
                            onSelect(opt)
                        }
                    } label: {
                        Text(label(opt))
                            .font(.caption.weight(active ? .semibold : .medium))
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                            .padding(.horizontal, 6)
                            .foregroundStyle(active ? .primary : .secondary)
                            .frame(maxWidth: .infinity)
                            .frame(height: 32)
                            .background {
                                if active {
                                    Capsule()
                                        .fill(.regularMaterial)
                                        .overlay(Capsule().strokeBorder(Color.white.opacity(0.42), lineWidth: 0.75))
                                        .shadow(color: Color.black.opacity(0.08), radius: 4, y: 1)
                                        .matchedGeometryEffect(id: namespaceId, in: glassNS)
                                }
                            }
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(3)
            .background(Color.secondary.opacity(0.12), in: Capsule())
        }
    }
}
