import Foundation
import Observation
import SwiftData
import UIKit

enum MapCameraCommand: Equatable {
    case flyTo(coord: GeoCoord, spanMeters: Double, id: UUID = UUID())
    case fitBounds(coords: [GeoCoord], id: UUID = UUID())
}

@MainActor
@Observable
final class LedgerViewModel {
    let settings = SettingsStore()
    let locationService = LocationService()
    private let searchService = MapSearchService()

    private var modelContext: ModelContext?

    var allExpenses: [ExpenseItem] = []
    var allSummaries: [PlaceSummary] = []
    var customPlaces: [CustomPlace] = []
    private var overrides: [String: ExpenseCategory] = [:]

    var dateFilter: DateFilter

    var nearbyLoading: Bool = true
    var nearbyPlaces: [PlaceItem] = []
    var nearbyError: String? = nil
    var nearbyCenter: GeoCoord? = nil

    var searchQuery: String = ""
    var searchLoading: Bool = false
    var searchResults: [PlaceItem] = []
    var searchError: String? = nil

    var myLocation: GeoCoord? = nil
    var story = StoryUiState()

    var savedToast: SavedToastEvent? = nil
    /// Set when a SwiftData save fails; RootMapView shows it in an alert.
    var persistenceError: String? = nil
    var deletedForUndo: ExpenseItem? = nil

    var cameraCommand: MapCameraCommand? = nil
    var detailPlaceIdFromStory: String? = nil
    var sharePayload: [Any]? = nil

    private var lastSearchCenter: GeoCoord?
    private var lastSearchRadius: Int = 800

    private var nearbyTask: Task<Void, Never>?
    private var searchTask: Task<Void, Never>?
    private var replayTask: Task<Void, Never>?
    private var toastTask: Task<Void, Never>?
    private var undoTask: Task<Void, Never>?

    init() {
        let store = SettingsStore()
        self.dateFilter = DateFilter.currentBillingMonth(billingStartDay: store.billingStartDay)
        self.lastSearchRadius = store.searchRadiusM
        Task {
            await CurrencyCatalog.refreshIfStale()
        }
    }

    func refreshFxRates() async -> Bool {
        await CurrencyCatalog.refreshIfStale(force: true)
    }

    func attachModelContext(_ context: ModelContext) {
        guard modelContext == nil else { return }
        modelContext = context
        reloadLedger()
    }

    /// Saves the context; on failure rolls back, surfaces the error and returns false.
    @discardableResult
    private func persist(_ ctx: ModelContext) -> Bool {
        do {
            try ctx.save()
            return true
        } catch {
            ctx.rollback()
            persistenceError = "保存失败：\(error.localizedDescription)"
            return false
        }
    }

    func reloadLedger() {
        guard let ctx = modelContext else { return }
        let expDesc = FetchDescriptor<ExpenseItem>(sortBy: [SortDescriptor(\.createdAt, order: .reverse)])
        allExpenses = (try? ctx.fetch(expDesc)) ?? []
        allSummaries = PlaceSummary.aggregate(from: allExpenses)

        let ovDesc = FetchDescriptor<PlaceCategoryOverride>()
        let ovList = (try? ctx.fetch(ovDesc)) ?? []
        overrides = Dictionary(uniqueKeysWithValues: ovList.map { ($0.placeId, ExpenseCategory.from($0.categoryRaw)) })

        let cpDesc = FetchDescriptor<CustomPlace>(sortBy: [SortDescriptor(\.lastUsedAt, order: .reverse)])
        customPlaces = (try? ctx.fetch(cpDesc)) ?? []
    }

    var periodExpenses: [ExpenseItem] {
        guard let (from, to) = dateFilter.bounds(billingStartDay: settings.billingStartDay) else {
            return allExpenses
        }
        return allExpenses.filter { $0.createdAt >= from && $0.createdAt < to }
    }

    var periodSummaries: [PlaceSummary] {
        PlaceSummary.aggregate(from: periodExpenses)
    }

    var periodTotalCents: Int64 {
        periodExpenses.reduce(0) { $0 + $1.amountCents }
    }

    func shiftMonth(_ delta: Int) {
        if case .billingMonth = dateFilter {
            dateFilter = dateFilter.shifted(by: delta)
        } else {
            dateFilter = DateFilter.currentBillingMonth(billingStartDay: settings.billingStartDay).shifted(by: delta)
        }
    }

    func syncBillingMonthIfNeeded(oldStartDay: Int) {
        if oldStartDay != settings.billingStartDay, case .billingMonth = dateFilter {
            dateFilter = DateFilter.currentBillingMonth(billingStartDay: settings.billingStartDay)
        }
    }

    func locateAndSearch() async -> GeoCoord {
        if let fixed = await locationService.locate() {
            myLocation = fixed
            return fixed
        }
        return myLocation ?? .defaultCity
    }

    func searchAround(_ center: GeoCoord, force: Bool = false) {
        if !force && settings.pureMapMode { return }
        let radius = settings.searchRadiusM
        if !force,
           let last = lastSearchCenter,
           lastSearchRadius == radius,
           last.distance(to: center) < 120,
           nearbyError == nil {
            return
        }
        lastSearchCenter = center
        lastSearchRadius = radius
        nearbyTask?.cancel()
        nearbyLoading = true
        nearbyError = nil

        nearbyTask = Task { [weak self] in
            guard let self else { return }
            do {
                let places = try await self.searchService.nearby(center: center, radiusM: radius)
                if Task.isCancelled { return }
                let localCustom = self.customPlaces
                    .filter { $0.coord.distance(to: center) <= Double(max(radius, 800)) }
                    .map { $0.toPlaceItem(anchor: center) }
                let seen = Set(localCustom.map(\.id))
                self.nearbyLoading = false
                self.nearbyPlaces = localCustom + places.filter { !seen.contains($0.id) }
                self.nearbyError = nil
                self.nearbyCenter = center
            } catch {
                if Task.isCancelled { return }
                self.nearbyLoading = false
                self.nearbyPlaces = []
                self.nearbyError = "附近地点加载失败，点重试"
                self.nearbyCenter = center
            }
        }
    }

    func refreshNearbyForNewRadius() {
        guard let center = lastSearchCenter else { return }
        searchAround(center, force: true)
    }

    func togglePureMapMode() {
        settings.pureMapMode.toggle()
        if !settings.pureMapMode, let center = lastSearchCenter ?? myLocation {
            searchAround(center, force: true)
        }
    }

    func cycleWalkerAvatar() {
        settings.walkerAvatar = settings.walkerAvatar.next
    }

    func updateSearchQuery(_ query: String, anchor: GeoCoord) {
        searchQuery = query
        searchTask?.cancel()
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            searchLoading = false
            searchResults = []
            searchError = nil
            return
        }
        let onlineMatches = OnlineChannels.matchQuery(trimmed, summaries: allSummaries)
        let bias = myLocation ?? lastSearchCenter ?? anchor
        let customMatches = customPlaces
            .filter { $0.name.localizedCaseInsensitiveContains(trimmed) || $0.address.localizedCaseInsensitiveContains(trimmed) }
            .map { $0.toPlaceItem(anchor: bias) }
        searchResults = customMatches + onlineMatches
        searchError = nil

        searchTask = Task { [weak self] in
            guard let self else { return }
            try? await Task.sleep(for: .milliseconds(350))
            if Task.isCancelled { return }
            self.searchLoading = true
            self.searchError = nil
            do {
                let offline = try await self.searchService.searchKeyword(trimmed, center: bias)
                if Task.isCancelled { return }
                let seen = Set((customMatches + onlineMatches).map(\.id))
                self.searchLoading = false
                self.searchResults = customMatches + onlineMatches + offline.filter { !seen.contains($0.id) }
                self.searchError = nil
            } catch {
                if Task.isCancelled { return }
                self.searchLoading = false
                if !customMatches.isEmpty || !onlineMatches.isEmpty {
                    self.searchResults = customMatches + onlineMatches
                    self.searchError = nil
                } else {
                    self.searchResults = []
                    self.searchError = "搜索失败，点重试"
                }
            }
        }
    }

    func clearSearch() {
        searchTask?.cancel()
        searchQuery = ""
        searchLoading = false
        searchResults = []
        searchError = nil
    }

    func describePin(at coord: GeoCoord) async -> PlaceItem {
        await searchService.describe(coord: coord)
    }

    func categoryFor(_ place: PlaceItem) -> ExpenseCategory {
        overrides[place.id] ?? place.category
    }

    func hasOverride(for place: PlaceItem) -> Bool {
        overrides[place.id] != nil
    }

    func visits(at placeId: String) -> Int {
        allSummaries.first(where: { $0.placeId == placeId })?.visits ?? 0
    }

    func expenses(at placeId: String) -> [ExpenseItem] {
        allExpenses.filter { $0.placeId == placeId }
    }

    func saveExpense(
        place: PlaceItem,
        amountCents: Int64,
        category: ExpenseCategory,
        createdAt: Date,
        note: String,
        customName: String? = nil,
        hasCoord: Bool = true,
        currencyCode: String? = nil,
        installmentCount: Int = 1,
        customPerPeriodOriginalCents: Int64? = nil
    ) {
        guard let ctx = modelContext else { return }
        let trimmedCustom = customName?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let resolvedName = trimmedCustom.isEmpty ? place.name : trimmedCustom
        let nameChanged = resolvedName != place.name
        let effectiveHasCoord = place.isOnline ? false : hasCoord
        let resolvedId: String = {
            if !effectiveHasCoord && !place.isOnline {
                return "unmapped:\(resolvedName)"
            }
            if place.isCustom || nameChanged {
                return place.id.hasPrefix("custom:")
                    ? place.id
                    : String(format: "custom:%@@%.5f,%.5f", resolvedName, place.coord.lat, place.coord.lng)
            }
            return place.id
        }()

        if category != place.category || overrides[resolvedId] != nil {
            let pid = resolvedId
            let desc = FetchDescriptor<PlaceCategoryOverride>(predicate: #Predicate { $0.placeId == pid })
            if let existing = try? ctx.fetch(desc).first {
                existing.categoryRaw = category.rawValue
            } else {
                ctx.insert(PlaceCategoryOverride(placeId: resolvedId, categoryRaw: category.rawValue))
            }
        }

        if (place.isCustom || nameChanged) && effectiveHasCoord {
            let pid = resolvedId
            let desc = FetchDescriptor<CustomPlace>(predicate: #Predicate { $0.placeId == pid })
            if let existingCustom = try? ctx.fetch(desc).first {
                existingCustom.name = resolvedName
                existingCustom.categoryRaw = category.rawValue
                existingCustom.lastUsedAt = createdAt
            } else {
                ctx.insert(CustomPlace(
                    placeId: resolvedId,
                    name: resolvedName,
                    categoryRaw: category.rawValue,
                    lat: place.coord.lat,
                    lng: place.coord.lng,
                    address: place.address,
                    createdAt: createdAt,
                    lastUsedAt: createdAt
                ))
            }
        }

        let primaryCur = CurrencyCatalog.normalize(settings.primaryCurrency)
        let origCur = CurrencyCatalog.normalize(currencyCode ?? primaryCur)
        let fx = CurrencyCatalog.rate(from: origCur, to: primaryCur)
        let n = min(max(installmentCount, 1), 36)
        let trimmedNote = note.trimmingCharacters(in: .whitespacesAndNewlines)

        let toastAmount: Int64
        if n > 1 {
            let plan = InstallmentEngine.computePlan(
                principalCents: amountCents,
                count: n,
                customPerPeriodCents: customPerPeriodOriginalCents
            )
            let groupId = UUID().uuidString
            let totalPrimaryFee = origCur == primaryCur
                ? plan.feeCents
                : CurrencyCatalog.convertCents(plan.feeCents, from: origCur, to: primaryCur)
            var firstPrimary: Int64 = amountCents
            for (idx, periodOrig) in plan.perPeriodAmounts.enumerated() {
                let periodPrimary = origCur == primaryCur
                    ? periodOrig
                    : CurrencyCatalog.convertCents(periodOrig, from: origCur, to: primaryCur)
                if idx == 0 { firstPrimary = periodPrimary }
                ctx.insert(ExpenseItem(
                    amountCents: periodPrimary,
                    categoryRaw: category.rawValue,
                    placeId: resolvedId,
                    placeName: resolvedName,
                    placeType: place.isCustom || nameChanged ? "" : place.typeName,
                    lat: effectiveHasCoord ? place.coord.lat : 0.0,
                    lng: effectiveHasCoord ? place.coord.lng : 0.0,
                    createdAt: InstallmentEngine.addMonths(to: createdAt, months: idx),
                    note: trimmedNote,
                    isOnline: place.isOnline,
                    hasCoord: effectiveHasCoord,
                    currencyCode: origCur,
                    originalAmountCents: periodOrig,
                    fxRateSnapshot: fx,
                    installmentGroupId: groupId,
                    installmentIndex: idx + 1,
                    installmentTotal: n,
                    installmentFeeCents: totalPrimaryFee,
                    showOnMap: idx == 0
                ))
            }
            toastAmount = firstPrimary
        } else {
            let primaryAmt = origCur == primaryCur
                ? amountCents
                : CurrencyCatalog.convertCents(amountCents, from: origCur, to: primaryCur)
            ctx.insert(ExpenseItem(
                amountCents: primaryAmt,
                categoryRaw: category.rawValue,
                placeId: resolvedId,
                placeName: resolvedName,
                placeType: place.isCustom || nameChanged ? "" : place.typeName,
                lat: effectiveHasCoord ? place.coord.lat : 0.0,
                lng: effectiveHasCoord ? place.coord.lng : 0.0,
                createdAt: createdAt,
                note: trimmedNote,
                isOnline: place.isOnline,
                hasCoord: effectiveHasCoord,
                currencyCode: origCur,
                originalAmountCents: amountCents,
                fxRateSnapshot: fx
            ))
            toastAmount = primaryAmt
        }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()

        let toast = SavedToastEvent(
            placeId: resolvedId,
            amountCents: toastAmount,
            category: category,
            nonce: UUID(),
            isOnline: place.isOnline || !effectiveHasCoord
        )
        savedToast = toast
        toastTask?.cancel()
        toastTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(2200))
            if self?.savedToast == toast {
                self?.savedToast = nil
            }
        }
    }

    func updateExpense(
        _ item: ExpenseItem,
        originalCents: Int64,
        category: ExpenseCategory,
        createdAt: Date,
        note: String,
        currencyCode: String
    ) {
        guard let ctx = modelContext, originalCents > 0 else { return }
        let primaryCur = CurrencyCatalog.normalize(settings.primaryCurrency)
        let origCur = CurrencyCatalog.normalize(currencyCode)
        let fx = CurrencyCatalog.rate(from: origCur, to: primaryCur)
        let primaryAmt = origCur == primaryCur
            ? originalCents
            : CurrencyCatalog.convertCents(originalCents, from: origCur, to: primaryCur)

        item.categoryRaw = category.rawValue
        item.createdAt = createdAt
        item.note = note.trimmingCharacters(in: .whitespacesAndNewlines)
        item.currencyCode = origCur
        item.originalAmountCents = originalCents
        item.fxRateSnapshot = fx
        item.amountCents = primaryAmt

        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()

        let toast = SavedToastEvent(
            placeId: item.placeId,
            amountCents: primaryAmt,
            category: category,
            nonce: UUID(),
            isOnline: item.isOnline || !item.hasCoord
        )
        savedToast = toast
        toastTask?.cancel()
        toastTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(2200))
            if self?.savedToast == toast {
                self?.savedToast = nil
            }
        }
    }

    /// Re-expresses every record in the new primary currency from its original
    /// amount + currency, so totals never mix currencies after a primary switch.
    func rebaseCurrency(from oldCode: String, to newCode: String) {
        guard let ctx = modelContext else { return }
        let old = CurrencyCatalog.normalize(oldCode)
        let target = CurrencyCatalog.normalize(newCode)
        guard old != target else { return }
        for e in allExpenses {
            let cur = CurrencyCatalog.normalize(e.currencyCode)
            let orig = e.effectiveOriginalCents
            e.originalAmountCents = orig
            if cur == target {
                e.amountCents = orig
                e.fxRateSnapshot = 1.0
            } else {
                e.amountCents = max(1, CurrencyCatalog.convertCents(orig, from: cur, to: target))
                e.fxRateSnapshot = CurrencyCatalog.rate(from: cur, to: target)
            }
            if e.installmentFeeCents > 0 {
                e.installmentFeeCents = CurrencyCatalog.convertCents(e.installmentFeeCents, from: old, to: target)
            }
        }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    func installmentGroup(id groupId: String) -> [ExpenseItem] {
        guard !groupId.isEmpty else { return [] }
        return allExpenses
            .filter { $0.installmentGroupId == groupId }
            .sorted { ($0.installmentIndex, $0.createdAt) < ($1.installmentIndex, $1.createdAt) }
    }

    func updateInstallmentAmount(target: ExpenseItem, newPerPeriodOriginalCents: Int64, applyToRemaining: Bool) {
        guard let ctx = modelContext, newPerPeriodOriginalCents > 0, !target.installmentGroupId.isEmpty else { return }
        let primaryCur = CurrencyCatalog.normalize(settings.primaryCurrency)
        let group = installmentGroup(id: target.installmentGroupId)
        // Only the chosen period plus not-yet-due periods change; periods that are
        // already due (createdAt <= now) keep their recorded amount.
        let now = Date()
        let targets = applyToRemaining
            ? group.filter { $0.id == target.id || ($0.installmentIndex >= target.installmentIndex && $0.createdAt > now) }
            : group.filter { $0.id == target.id }
        for item in targets {
            item.originalAmountCents = newPerPeriodOriginalCents
            if item.currencyCode.caseInsensitiveCompare(primaryCur) == .orderedSame {
                item.amountCents = newPerPeriodOriginalCents
            } else {
                item.amountCents = max(1, Int64((Double(newPerPeriodOriginalCents) * item.fxRateSnapshot).rounded()))
            }
        }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    func updateInstallmentTotal(groupId: String, newTotal: Int, perPeriodOriginalCents: Int64) {
        guard let ctx = modelContext, !groupId.isEmpty, perPeriodOriginalCents > 0 else { return }
        let existing = installmentGroup(id: groupId)
        guard let base = existing.first else { return }
        let now = Date()
        // Can't shrink below the periods that are already due.
        let paidCount = existing.filter { $0.createdAt <= now }.count
        let n = min(max(newTotal, max(2, paidCount)), 36)
        let primaryCur = CurrencyCatalog.normalize(settings.primaryCurrency)
        let primaryPer: Int64 = base.currencyCode.caseInsensitiveCompare(primaryCur) == .orderedSame
            ? perPeriodOriginalCents
            : max(1, Int64((Double(perPeriodOriginalCents) * base.fxRateSnapshot).rounded()))

        for (idx, item) in existing.prefix(n).enumerated() {
            item.installmentIndex = idx + 1
            item.installmentTotal = n
            item.showOnMap = (idx == 0)
            if item.createdAt > now {
                item.originalAmountCents = perPeriodOriginalCents
                item.amountCents = primaryPer
            }
        }
        if existing.count > n {
            for extra in existing.dropFirst(n) {
                ctx.delete(extra)
            }
        } else if existing.count < n {
            for idx in existing.count..<n {
                ctx.insert(ExpenseItem(
                    amountCents: primaryPer,
                    categoryRaw: base.categoryRaw,
                    placeId: base.placeId,
                    placeName: base.placeName,
                    placeType: base.placeType,
                    lat: base.lat,
                    lng: base.lng,
                    createdAt: InstallmentEngine.addMonths(to: base.createdAt, months: idx),
                    note: base.note,
                    isOnline: base.isOnline,
                    hasCoord: base.hasCoord,
                    currencyCode: base.currencyCode,
                    originalAmountCents: perPeriodOriginalCents,
                    fxRateSnapshot: base.fxRateSnapshot,
                    installmentGroupId: groupId,
                    installmentIndex: idx + 1,
                    installmentTotal: n,
                    installmentFeeCents: base.installmentFeeCents,
                    showOnMap: false
                ))
            }
        }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    func settleInstallmentEarly(groupId: String, fromIndex: Int) {
        guard let ctx = modelContext, !groupId.isEmpty else { return }
        let group = installmentGroup(id: groupId)
        guard let target = group.first(where: { $0.installmentIndex == fromIndex }) ?? group.first else { return }
        let remaining = group.filter { $0.installmentIndex >= target.installmentIndex }
        guard remaining.count > 1 else { return }
        let sumOrig = remaining.reduce(Int64(0)) { $0 + $1.effectiveOriginalCents }
        let sumPrimary = remaining.reduce(Int64(0)) { $0 + $1.amountCents }
        target.originalAmountCents = sumOrig
        target.amountCents = sumPrimary
        target.installmentTotal = target.installmentIndex
        // Keep "x / N" consistent for the periods before the settled one.
        for earlier in group where earlier.installmentIndex < target.installmentIndex {
            earlier.installmentTotal = target.installmentIndex
        }
        target.note = target.note.isEmpty ? "提前结清" : "\(target.note) · 提前结清"
        for extra in remaining where extra.id != target.id {
            ctx.delete(extra)
        }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    func deleteInstallmentGroup(id groupId: String) {
        guard let ctx = modelContext, !groupId.isEmpty else { return }
        let group = installmentGroup(id: groupId)
        group.forEach { ctx.delete($0) }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    func saveTransitExpense(
        mode: TransitMode,
        origin: PlaceItem,
        dest: PlaceItem,
        tripCode: String,
        amountCents: Int64,
        createdAt: Date,
        note: String
    ) {
        guard let ctx = modelContext else { return }
        let placeId = "transit:\(mode.rawValue):\(origin.name)->\(dest.name)"
        let primaryCur = CurrencyCatalog.normalize(settings.primaryCurrency)
        let item = ExpenseItem(
            amountCents: amountCents,
            categoryRaw: ExpenseCategory.transport.rawValue,
            placeId: placeId,
            placeName: origin.name,
            placeType: mode.label,
            lat: origin.coord.lat,
            lng: origin.coord.lng,
            createdAt: createdAt,
            note: note.trimmingCharacters(in: .whitespacesAndNewlines),
            isOnline: false,
            transitModeRaw: mode.rawValue,
            destPlaceName: dest.name,
            destLat: dest.coord.lat,
            destLng: dest.coord.lng,
            tripCode: tripCode,
            hasCoord: true,
            currencyCode: primaryCur,
            originalAmountCents: amountCents
        )
        ctx.insert(item)
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()

        cameraCommand = .fitBounds(coords: [origin.coord, dest.coord])
        let toast = SavedToastEvent(
            placeId: placeId,
            amountCents: amountCents,
            category: .transport,
            nonce: UUID(),
            isOnline: false
        )
        savedToast = toast
        toastTask?.cancel()
        toastTask = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(2200))
            if self?.savedToast == toast {
                self?.savedToast = nil
            }
        }
    }

    func searchTransitHubs(query: String, mode: TransitMode) async -> [PlaceItem] {
        let anchor = myLocation ?? lastSearchCenter ?? .defaultCity
        return (try? await searchService.searchNationwide(query, anchor: anchor)) ?? []
    }

    func exportEncryptedVault(passphrase: String) async throws -> URL {
        guard let ctx = modelContext else { throw VaultError.invalidEnvelope }
        let ovList = (try? ctx.fetch(FetchDescriptor<PlaceCategoryOverride>())) ?? []
        let snapshot = VaultSnapshot(
            version: 1,
            exportedAtMs: Int64(Date().timeIntervalSince1970 * 1000),
            expenses: allExpenses.map { e in
                VaultExpenseRecord(
                    id: e.id.uuidString,
                    amountCents: e.amountCents,
                    categoryRaw: e.categoryRaw,
                    placeId: e.placeId,
                    placeName: e.placeName,
                    placeType: e.placeType,
                    lat: e.lat,
                    lng: e.lng,
                    createdAtMs: Int64(e.createdAt.timeIntervalSince1970 * 1000),
                    note: e.note,
                    isOnline: e.isOnline,
                    transitModeRaw: e.transitModeRaw,
                    destPlaceName: e.destPlaceName,
                    destLat: e.destLat,
                    destLng: e.destLng,
                    tripCode: e.tripCode,
                    hasCoord: e.hasCoord,
                    currencyCode: e.currencyCode,
                    originalAmountCents: e.effectiveOriginalCents,
                    fxRateSnapshot: e.fxRateSnapshot,
                    installmentGroupId: e.installmentGroupId,
                    installmentIndex: e.installmentIndex,
                    installmentTotal: e.installmentTotal,
                    installmentFeeCents: e.installmentFeeCents,
                    showOnMap: e.showOnMap
                )
            },
            customPlaces: customPlaces.map { cp in
                VaultCustomPlaceRecord(
                    placeId: cp.placeId,
                    name: cp.name,
                    categoryRaw: cp.categoryRaw,
                    lat: cp.lat,
                    lng: cp.lng,
                    address: cp.address,
                    createdAtMs: Int64(cp.createdAt.timeIntervalSince1970 * 1000),
                    lastUsedAtMs: Int64(cp.lastUsedAt.timeIntervalSince1970 * 1000)
                )
            },
            overrides: ovList.map { VaultOverrideRecord(placeId: $0.placeId, categoryRaw: $0.categoryRaw) }
        )
        // PBKDF2 (600k rounds) + AES-GCM run off the main actor so the UI stays responsive.
        return try await Task.detached(priority: .userInitiated) {
            let sealed = try EncryptedVaultService.seal(snapshot: snapshot, passphrase: passphrase)
            return try EncryptedVaultService.writeEncryptedSnapshot(sealed)
        }.value
    }

    func importEncryptedVault(from url: URL, passphrase: String) async throws -> Int {
        guard let ctx = modelContext else { throw VaultError.invalidEnvelope }
        let snapshot: VaultSnapshot = try await Task.detached(priority: .userInitiated) {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            let data = try Data(contentsOf: url)
            return try EncryptedVaultService.open(data: data, passphrase: passphrase)
        }.value
        let primaryCur = CurrencyCatalog.normalize(settings.primaryCurrency)

        let existingIds = Set(allExpenses.map(\.id))
        var insertedCount = 0
        for rec in snapshot.expenses {
            let uuid = UUID(uuidString: rec.id) ?? UUID()
            if existingIds.contains(uuid) { continue }
            // The snapshot may come from a device with another primary currency:
            // re-express the amount in this device's primary currency.
            let recCur = CurrencyCatalog.normalize(rec.currencyCode ?? "CNY")
            let recOrig = rec.originalAmountCents ?? rec.amountCents
            let localAmount: Int64 = recCur == primaryCur
                ? recOrig
                : (rec.currencyCode == nil ? rec.amountCents : max(1, CurrencyCatalog.convertCents(recOrig, from: recCur, to: primaryCur)))
            ctx.insert(ExpenseItem(
                id: uuid,
                amountCents: localAmount,
                categoryRaw: rec.categoryRaw,
                placeId: rec.placeId,
                placeName: rec.placeName,
                placeType: rec.placeType,
                lat: rec.lat,
                lng: rec.lng,
                createdAt: Date(timeIntervalSince1970: Double(rec.createdAtMs) / 1000.0),
                note: rec.note,
                isOnline: rec.isOnline,
                transitModeRaw: rec.transitModeRaw,
                destPlaceName: rec.destPlaceName,
                destLat: rec.destLat,
                destLng: rec.destLng,
                tripCode: rec.tripCode,
                hasCoord: rec.hasCoord,
                currencyCode: rec.currencyCode ?? "CNY",
                originalAmountCents: rec.originalAmountCents ?? rec.amountCents,
                fxRateSnapshot: recCur == primaryCur ? 1.0 : CurrencyCatalog.rate(from: recCur, to: primaryCur),
                installmentGroupId: rec.installmentGroupId ?? "",
                installmentIndex: rec.installmentIndex ?? 0,
                installmentTotal: rec.installmentTotal ?? 0,
                installmentFeeCents: rec.installmentFeeCents ?? 0,
                showOnMap: rec.showOnMap ?? true
            ))
            insertedCount += 1
        }

        let existingCustom = Set(customPlaces.map(\.placeId))
        for cp in snapshot.customPlaces where !existingCustom.contains(cp.placeId) {
            ctx.insert(CustomPlace(
                placeId: cp.placeId,
                name: cp.name,
                categoryRaw: cp.categoryRaw,
                lat: cp.lat,
                lng: cp.lng,
                address: cp.address,
                createdAt: Date(timeIntervalSince1970: Double(cp.createdAtMs) / 1000.0),
                lastUsedAt: Date(timeIntervalSince1970: Double(cp.lastUsedAtMs) / 1000.0)
            ))
        }

        for ov in snapshot.overrides where overrides[ov.placeId] == nil {
            ctx.insert(PlaceCategoryOverride(placeId: ov.placeId, categoryRaw: ov.categoryRaw))
        }

        do {
            try ctx.save()
        } catch {
            ctx.rollback()
            reloadLedger()
            throw error
        }
        reloadLedger()
        return insertedCount
    }

    func deleteExpense(_ item: ExpenseItem) {
        guard let ctx = modelContext else { return }
        let snapshot = ExpenseItem(
            id: item.id,
            amountCents: item.amountCents,
            categoryRaw: item.categoryRaw,
            placeId: item.placeId,
            placeName: item.placeName,
            placeType: item.placeType,
            lat: item.lat,
            lng: item.lng,
            createdAt: item.createdAt,
            note: item.note,
            isOnline: item.isOnline
        )
        ctx.delete(item)
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()

        deletedForUndo = snapshot
        undoTask?.cancel()
        undoTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(6))
            self?.deletedForUndo = nil
        }
    }

    func undoDelete() {
        guard let ctx = modelContext, let item = deletedForUndo else { return }
        undoTask?.cancel()
        deletedForUndo = nil
        ctx.insert(item)
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    func clearOverrides() {
        guard let ctx = modelContext else { return }
        let list = (try? ctx.fetch(FetchDescriptor<PlaceCategoryOverride>())) ?? []
        list.forEach { ctx.delete($0) }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    func clearAllExpenses() {
        guard let ctx = modelContext else { return }
        let list = (try? ctx.fetch(FetchDescriptor<ExpenseItem>())) ?? []
        list.forEach { ctx.delete($0) }
        guard persist(ctx) else { reloadLedger(); return }
        reloadLedger()
    }

    // MARK: - Pure-Local 0ms Footprint Theater & Trajectory Replay

    func openStory(scope: FootprintScope? = nil, sampleMode: Bool = false) {
        stopReplayLoop()

        let targetScope = scope ?? FootprintReportEngine.resolveInitialScope(
            allExpenses: allExpenses,
            billingStartDay: settings.billingStartDay
        )
        let report = FootprintReportEngine.build(
            allExpenses: allExpenses,
            scope: targetScope,
            billingStartDay: settings.billingStartDay,
            sampleMode: sampleMode
        )
        let pts = report.stops.flatMap { stop -> [GeoCoord] in
            if let dest = stop.destCoord { return [stop.coord, dest] }
            return [stop.coord]
        }
        let canAutoPlay = report.stops.count >= 2 || report.stops.contains(where: { $0.transitMode != nil })

        story = StoryUiState(
            active: true,
            sampleMode: sampleMode,
            scope: targetScope,
            report: report,
            routeCoords: pts,
            animatedRouteCoords: canAutoPlay && !pts.isEmpty ? [pts[0]] : pts,
            movingCoord: canAutoPlay ? pts.first : nil,
            highlightedPlaceIds: Set(report.stops.map(\.placeId)),
            replay: report.stops.isEmpty
                ? nil
                : ReplayState(
                    stops: report.stops,
                    currentIndex: 0,
                    playing: canAutoPlay,
                    segmentProgress: 1.0,
                    showHud: canAutoPlay
                ),
            revealTrigger: story.revealTrigger + 1
        )

        if canAutoPlay {
            startReplayLoop()
        } else if !pts.isEmpty {
            cameraCommand = .fitBounds(coords: pts)
        }
    }

    func closeStory() {
        stopReplayLoop()
        story.active = false
        story.movingCoord = nil
    }

    func switchStoryScope(_ scope: FootprintScope) {
        openStory(scope: scope, sampleMode: false)
    }

    func startSampleWalk() {
        openStory(scope: .all, sampleMode: true)
    }

    func playStoryReplay() {
        startReplayLoop()
    }

    func pauseStoryReplay() {
        stopReplayLoop()
    }

    func stepStoryReplay(delta: Int) {
        stopReplayLoop()
        guard let cur = story.replay, !cur.stops.isEmpty else { return }
        let count = cur.stops.count
        let nextIdx = ((cur.currentIndex + delta) % count + count) % count
        jumpToReplayStop(nextIdx)
    }

    func jumpToStoryStop(_ index: Int) {
        stopReplayLoop()
        jumpToReplayStop(index)
    }

    func fitStoryRoute() {
        stopReplayLoop()
        let pts = story.replay?.stops.flatMap { stop -> [GeoCoord] in
            if let dest = stop.destCoord { return [stop.coord, dest] }
            return [stop.coord]
        } ?? story.routeCoords
        if var rs = story.replay {
            rs.showHud = false
            rs.playing = false
            story.replay = rs
        }
        story.animatedRouteCoords = story.replay?.stops.map(\.coord) ?? story.routeCoords
        story.movingCoord = nil
        if !pts.isEmpty {
            cameraCommand = .fitBounds(coords: pts)
        }
    }

    func openPlaceFromStory(_ placeId: String) {
        detailPlaceIdFromStory = placeId
    }

    func shareStoryPoster(_ image: UIImage?) {
        if let image {
            sharePayload = [image]
        } else if let text = story.report?.shareTextFallback {
            sharePayload = [text]
        }
    }

    private func startReplayLoop() {
        guard var rs = story.replay, !rs.stops.isEmpty else { return }
        replayTask?.cancel()
        let stops = rs.stops
        let startIdx = rs.currentIndex >= stops.count - 1 ? 0 : rs.currentIndex

        replayTask = Task { [weak self] in
            guard let self else { return }
            let first = stops[startIdx]
            rs.currentIndex = startIdx
            rs.playing = true
            rs.segmentProgress = 1.0
            rs.showHud = true
            self.story.replay = rs
            self.story.animatedRouteCoords = Array(stops.prefix(startIdx + 1)).map(\.coord)
            self.story.movingCoord = first.coord
            self.story.isMovingLeg = false
            self.story.legFromIndex = startIdx
            self.story.legToIndex = startIdx
            self.story.legStartedAt = nil
            self.story.highlightedPlaceIds = [first.placeId]
            self.cameraCommand = first.destCoord != nil
                ? .fitBounds(coords: [first.coord, first.destCoord!])
                : .flyTo(coord: first.coord, spanMeters: 900)
            try? await Task.sleep(for: .milliseconds(1200))
            if Task.isCancelled { return }

            if startIdx + 1 < stops.count {
                for leg in (startIdx + 1)..<stops.count {
                    let prevPt = stops[leg - 1].destCoord ?? stops[leg - 1].coord
                    let nextStop = stops[leg]
                    let nextPt = nextStop.coord
                    let facingRight = nextPt.lng >= prevPt.lng
                    let legSec = 2.45

                    if var curRs = self.story.replay {
                        curRs.currentIndex = leg - 1
                        curRs.playing = true
                        curRs.segmentProgress = 0.0
                        curRs.showHud = true
                        self.story.replay = curRs
                    }
                    self.story.movingFacingRight = facingRight
                    self.story.legFromIndex = leg - 1
                    self.story.legToIndex = leg
                    self.story.legDuration = legSec
                    self.story.legStartedAt = Date()
                    self.story.isMovingLeg = true

                    try? await Task.sleep(for: .milliseconds(1000))
                    if Task.isCancelled { return }
                    let midPt = GeoCoord(lat: (prevPt.lat + nextPt.lat) * 0.5, lng: (prevPt.lng + nextPt.lng) * 0.5)
                    let spanM = max(850, prevPt.distance(to: nextPt) * 1.4)
                    self.cameraCommand = .flyTo(coord: midPt, spanMeters: spanM)
                    try? await Task.sleep(for: .milliseconds(1450))
                    if Task.isCancelled { return }

                    if var curRs = self.story.replay {
                        curRs.currentIndex = leg
                        curRs.playing = true
                        curRs.segmentProgress = 1.0
                        curRs.showHud = true
                        self.story.replay = curRs
                    }
                    self.story.isMovingLeg = false
                    self.story.legStartedAt = nil
                    self.story.animatedRouteCoords = Array(stops.prefix(leg + 1)).map(\.coord)
                    self.story.movingCoord = nextPt
                    self.story.walkTick = 0
                    self.story.highlightedPlaceIds = [nextStop.placeId]
                    self.cameraCommand = nextStop.destCoord != nil
                        ? .fitBounds(coords: [nextPt, nextStop.destCoord!])
                        : .flyTo(coord: nextPt, spanMeters: 800)
                    try? await Task.sleep(for: .milliseconds(1350))
                    if Task.isCancelled { return }
                }
            }

            let allPts = stops.flatMap { st -> [GeoCoord] in
                if let dest = st.destCoord { return [st.coord, dest] }
                return [st.coord]
            }
            if !allPts.isEmpty {
                self.cameraCommand = .fitBounds(coords: allPts)
                try? await Task.sleep(for: .milliseconds(1100))
                if Task.isCancelled { return }
            }

            if var curRs = self.story.replay {
                curRs.playing = false
                curRs.segmentProgress = 1.0
                self.story.replay = curRs
            }
            self.story.isMovingLeg = false
            self.story.legStartedAt = nil
            self.story.animatedRouteCoords = stops.map(\.coord)
            self.story.movingCoord = nil
            self.story.revealTrigger += 1
        }
    }

    private func stopReplayLoop() {
        replayTask?.cancel()
        replayTask = nil
        if var rs = story.replay {
            rs.playing = false
            story.replay = rs
        }
        story.isMovingLeg = false
        story.legStartedAt = nil
        story.movingCoord = nil
    }

    private func jumpToReplayStop(_ index: Int) {
        guard var rs = story.replay, !rs.stops.isEmpty else { return }
        let safeIdx = min(max(index, 0), rs.stops.count - 1)
        let stop = rs.stops[safeIdx]
        rs.currentIndex = safeIdx
        rs.playing = false
        rs.segmentProgress = 1.0
        rs.showHud = true
        story.replay = rs
        story.isMovingLeg = false
        story.legStartedAt = nil
        story.animatedRouteCoords = Array(rs.stops.prefix(safeIdx + 1)).map(\.coord)
        story.movingCoord = nil
        story.highlightedPlaceIds = [stop.placeId]
        cameraCommand = stop.destCoord != nil
            ? .fitBounds(coords: [stop.coord, stop.destCoord!])
            : .flyTo(coord: stop.coord, spanMeters: 750)
    }
}
