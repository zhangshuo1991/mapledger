import MapKit
import SwiftData
import SwiftUI

enum HomeWorld {
    case map
    case online
}

struct RootMapView: View {
    @Environment(\.modelContext) private var modelContext
    @Environment(QuickActionRouter.self) private var quickRouter
    @State private var vm = LedgerViewModel()
    @Namespace private var glassNS

    @State private var cameraPosition: MapCameraPosition = .region(
        MKCoordinateRegion(
            center: GeoCoord.defaultCity.clCoordinate,
            latitudinalMeters: 1600,
            longitudinalMeters: 1600
        )
    )
    @State private var mapCenter: GeoCoord = .defaultCity
    @State private var cameraMoving = false
    @State private var suppressIdle = false
    @State private var locatedOnce = false
    @State private var pinBusy = false

    @State private var homeWorld: HomeWorld = .map
    @State private var sheetDetent: SheetDetent = .peek
    @State private var amountPlace: PlaceItem? = nil
    @State private var pendingAmountPlace: PlaceItem? = nil
    @State private var showOnlinePicker = false
    @State private var showTransitPicker = false
    @State private var showLedger = false
    @State private var showSettings = false
    @State private var detailPlaceId: String? = nil
    @State private var pendingDetailPlaceId: String? = nil
    @State private var pendingInstallment: ExpenseItem? = nil
    @State private var managingInstallment: ExpenseItem? = nil
    @State private var pendingEditExpense: ExpenseItem? = nil
    @State private var editingExpense: ExpenseItem? = nil

    private var accentColor: Color { vm.settings.accent.color }

    var body: some View {
        GeometryReader { geo in
            ZStack {
                MapReader { proxy in
                    ZStack {
                        mapLayer
                            .ignoresSafeArea()

                        if vm.story.active, let replay = vm.story.replay, !replay.stops.isEmpty {
                            TrajectoryCanvasView(
                                stops: replay.stops,
                                replay: replay,
                                legFromIndex: vm.story.legFromIndex,
                                legToIndex: vm.story.legToIndex,
                                legStartedAt: vm.story.legStartedAt,
                                legDuration: vm.story.legDuration,
                                isMovingLeg: vm.story.isMovingLeg,
                                avatar: vm.settings.walkerAvatar,
                                accentColor: accentColor,
                                proxy: proxy
                            )
                            .ignoresSafeArea()
                        }
                    }
                }
                .modifier(RippleTransitionModifier(trigger: vm.settings.pureMapMode, originNormalized: CGPoint(x: 0.62, y: 0.08)))

                if homeWorld == .online && !vm.story.active {
                    OnlineBubbleCloudView(
                        summaries: vm.periodSummaries,
                        periodLabel: vm.dateFilter.label(billingStartDay: vm.settings.billingStartDay),
                        accentColor: accentColor,
                        hapticsEnabled: vm.settings.hapticsEnabled,
                        onOpenPlace: { detailPlaceId = $0 },
                        onAddOnline: { showOnlinePicker = true }
                    )
                    .transition(.opacity)
                }

                // Progressive Blur edges for seamless optical transition under floating Liquid Glass chrome
                VStack {
                    ProgressiveEdgeBlur(edge: .top, height: 102)
                    Spacer()
                    if !vm.story.active && homeWorld == .map && (vm.settings.pureMapMode || sheetDetent == .hidden) {
                        ProgressiveEdgeBlur(edge: .bottom, height: 84)
                    }
                }
                .ignoresSafeArea()

                if !vm.story.active && homeWorld == .map && !vm.settings.pureMapMode {
                    centerPinOverlay(in: geo)
                }

                VStack(spacing: 8) {
                    topGlassBar
                        .padding(.horizontal, 16)
                        .padding(.top, 6)
                    if !vm.story.active {
                        worldSwitchBar
                    }
                    Spacer()
                }

                if !vm.story.active && homeWorld == .map {
                    if vm.settings.pureMapMode {
                        let offlineCount = vm.periodSummaries.filter { !$0.isOnline }.count
                        VStack {
                            Spacer()
                            HStack(spacing: 10) {
                                Image(systemName: "eye.fill")
                                    .foregroundStyle(accentColor)
                                Text("我的足迹 · \(offlineCount) 处")
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                Button("退出") {
                                    Haptics.tick(vm.settings.hapticsEnabled)
                                    vm.togglePureMapMode()
                                }
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(accentColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(accentColor.opacity(0.14), in: Capsule())
                            }
                            .padding(.leading, 16)
                            .padding(.trailing, 10)
                            .frame(height: DesignMetrics.topControlHeight)
                            .mapLedgerGlass(in: Capsule(), strong: true, interactive: true)
                            .adaptiveGlassID("bottomActionPill", in: glassNS)
                            .padding(.bottom, 20)
                        }
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                    } else {
                        locateButtonOverlay(in: geo)

                        NearbySheetView(
                            detent: $sheetDetent,
                            containerHeight: geo.size.height,
                            bottomInset: geo.safeAreaInsets.bottom,
                            nearbyLoading: vm.nearbyLoading,
                            nearbyPlaces: vm.nearbyPlaces,
                            nearbyError: vm.nearbyError,
                            searchQuery: vm.searchQuery,
                            searchLoading: vm.searchLoading,
                            searchResults: vm.searchResults,
                            searchError: vm.searchError,
                            locationDenied: vm.locationService.authorizationDenied,
                            pinBusy: pinBusy,
                            accentColor: accentColor,
                            hapticsEnabled: vm.settings.hapticsEnabled,
                            visits: { vm.visits(at: $0) },
                            categoryOf: { vm.categoryFor($0) },
                            onPlaceTap: { openAmount(for: $0) },
                            onSearchResultTap: { place in
                                if !place.isOnline {
                                    vm.searchAround(place.coord, force: true)
                                }
                                openAmount(for: place)
                            },
                            onSearchQueryChange: { vm.updateSearchQuery($0, anchor: mapCenter) },
                            onSearchClear: { vm.clearSearch() },
                            onOpenOnlinePicker: { showOnlinePicker = true },
                            onOpenTransitPicker: { showTransitPicker = true },
                            onCreateCustomPlace: { name in
                                let custom = PlaceItem(
                                    id: "custom:\(UUID().uuidString.prefix(8))",
                                    name: name,
                                    typeName: "我的标注",
                                    category: ExpenseCategory.from(poiCategory: nil, name: name),
                                    coord: mapCenter,
                                    distanceM: 0,
                                    address: "",
                                    isCustom: true,
                                    isOnline: false
                                )
                                openAmount(for: custom)
                            },
                            onPinHere: {
                                guard !pinBusy else { return }
                                pinBusy = true
                                Task {
                                    let p = await vm.describePin(at: mapCenter)
                                    pinBusy = false
                                    amountPlace = p
                                }
                            },
                            onRetry: { vm.searchAround(mapCenter, force: true) }
                        )

                        if sheetDetent == .hidden {
                            VStack {
                                Spacer()
                                Button {
                                    Haptics.tick(vm.settings.hapticsEnabled)
                                    withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) {
                                        sheetDetent = .peek
                                    }
                                } label: {
                                    HStack(spacing: 8) {
                                        Image(systemName: "plus.circle.fill")
                                            .foregroundStyle(accentColor)
                                        Text("记一笔 · 搜地点")
                                            .font(.subheadline.weight(.semibold))
                                            .lineLimit(1)
                                            .minimumScaleFactor(0.85)
                                    }
                                    .fixedSize(horizontal: true, vertical: false)
                                    .padding(.horizontal, 16)
                                    .frame(height: DesignMetrics.topControlHeight)
                                    .mapLedgerGlass(in: Capsule(), strong: true, interactive: true)
                                    .adaptiveGlassID("bottomActionPill", in: glassNS)
                                }
                                .buttonStyle(.plain)
                                .padding(.bottom, 20)
                            }
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                        }
                    }
                } else {
                    VStack {
                        Spacer()
                        StoryOverlayView(
                            state: vm.story,
                            containerHeight: geo.size.height,
                            bottomSafeInset: geo.safeAreaInsets.bottom,
                            accentColor: accentColor,
                            hapticsEnabled: vm.settings.hapticsEnabled,
                            walkerAvatar: vm.settings.walkerAvatar,
                            onSwitchScope: { vm.switchStoryScope($0) },
                            onStartSampleWalk: { vm.startSampleWalk() },
                            onPlay: { vm.playStoryReplay() },
                            onPause: { vm.pauseStoryReplay() },
                            onStep: { vm.stepStoryReplay(delta: $0) },
                            onJumpToStop: { vm.jumpToStoryStop($0) },
                            onFitRoute: { vm.fitStoryRoute() },
                            onOpenPlace: { vm.openPlaceFromStory($0) },
                            onSharePoster: { vm.shareStoryPoster($0) },
                            onCycleWalker: { vm.cycleWalkerAvatar() },
                            onClose: { vm.closeStory() }
                        )
                    }
                    .ignoresSafeArea(edges: .bottom)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                PurchaseFireworksOverlay(
                    triggerId: vm.savedToast?.nonce,
                    accentColor: accentColor,
                    categoryColor: vm.savedToast?.category.color ?? accentColor
                )
                .ignoresSafeArea()

                if let toast = vm.savedToast {
                    VStack {
                        SavedToastBanner(event: toast)
                            .padding(.horizontal, 16)
                            .padding(.top, 102)
                        Spacer()
                    }
                    .transition(.move(edge: .top).combined(with: .opacity))
                    .allowsHitTesting(false)
                }
            }
            .animation(.spring(response: 0.36, dampingFraction: 0.82), value: vm.savedToast)
            .animation(.spring(response: 0.36, dampingFraction: 0.85), value: vm.settings.pureMapMode)
        }
        .preferredColorScheme(vm.settings.themeMode.colorScheme)
        .tint(accentColor)
        .alert(
            "保存失败",
            isPresented: Binding(
                get: { vm.persistenceError != nil },
                set: { if !$0 { vm.persistenceError = nil } }
            )
        ) {
            Button("好", role: .cancel) {}
        } message: {
            Text(vm.persistenceError ?? "")
        }
        .task {
            vm.attachModelContext(modelContext)
            if !locatedOnce {
                await performLocate()
            }
            handleQuickActionIfNeeded()
        }
        .onChange(of: quickRouter.pendingAction) { _, _ in
            handleQuickActionIfNeeded()
        }
        .onChange(of: vm.cameraCommand) { _, cmd in
            guard let cmd else { return }
            executeCameraCommand(cmd)
        }
        .onChange(of: vm.detailPlaceIdFromStory) { _, pid in
            if let pid {
                detailPlaceId = pid
                vm.detailPlaceIdFromStory = nil
            }
        }
        .sheet(isPresented: $showOnlinePicker) {
            OnlineChannelSheet(
                customChannels: OnlineChannels.customChannels(from: vm.allSummaries),
                visits: { vm.visits(at: $0) },
                accentColor: accentColor,
                hapticsEnabled: vm.settings.hapticsEnabled,
                onDismiss: { showOnlinePicker = false },
                onSelect: { place in
                    showOnlinePicker = false
                    openAmount(for: place)
                }
            )
        }
        .sheet(item: $amountPlace) { place in
            AmountSheetView(
                place: place,
                initialCategory: vm.categoryFor(place),
                autoCategory: place.category,
                remembered: vm.hasOverride(for: place),
                primaryCurrency: vm.settings.primaryCurrency,
                secondaryCurrency: vm.settings.secondaryCurrency,
                accentColor: accentColor,
                hapticsEnabled: vm.settings.hapticsEnabled,
                onDismiss: { amountPlace = nil },
                onSave: { cents, cat, date, note, customName, hasCoord, currencyCode, instCount, customPerPeriod in
                    vm.saveExpense(
                        place: place,
                        amountCents: cents,
                        category: cat,
                        createdAt: date,
                        note: note,
                        customName: customName,
                        hasCoord: hasCoord,
                        currencyCode: currencyCode,
                        installmentCount: instCount,
                        customPerPeriodOriginalCents: customPerPeriod
                    )
                    amountPlace = nil
                }
            )
        }
        .sheet(isPresented: $showTransitPicker) {
            TransitTicketSheet(
                accentColor: accentColor,
                primaryCurrency: vm.settings.primaryCurrency,
                hapticsEnabled: vm.settings.hapticsEnabled,
                defaultOrigin: mapCenter,
                onSearchHubs: { q, mode in await vm.searchTransitHubs(query: q, mode: mode) },
                onDismiss: { showTransitPicker = false },
                onSave: { mode, origin, dest, tripCode, cents, date, note in
                    vm.saveTransitExpense(
                        mode: mode,
                        origin: origin,
                        dest: dest,
                        tripCode: tripCode,
                        amountCents: cents,
                        createdAt: date,
                        note: note
                    )
                    showTransitPicker = false
                }
            )
        }
        .sheet(isPresented: $showLedger, onDismiss: {
            if let nextDetail = pendingDetailPlaceId {
                pendingDetailPlaceId = nil
                detailPlaceId = nextDetail
            } else if let nextPlace = pendingAmountPlace {
                pendingAmountPlace = nil
                openAmount(for: nextPlace)
            } else if let nextEdit = pendingEditExpense {
                pendingEditExpense = nil
                editingExpense = nextEdit
            }
        }) {
            LedgerListView(
                vm: vm,
                onOpenPlace: { pid in
                    pendingDetailPlaceId = pid
                    showLedger = false
                },
                onEditExpense: { item in
                    pendingEditExpense = item
                    showLedger = false
                }
            )
        }
        .sheet(isPresented: $showSettings) {
            SettingsView(vm: vm, settings: vm.settings)
        }
        .sheet(item: Binding(
            get: { detailPlaceId.map { PlaceDetailID(id: $0) } },
            set: { detailPlaceId = $0?.id }
        ), onDismiss: {
            if let nextPlace = pendingAmountPlace {
                pendingAmountPlace = nil
                openAmount(for: nextPlace)
            } else if let pendingInst = pendingInstallment {
                pendingInstallment = nil
                managingInstallment = pendingInst
            } else if let nextEdit = pendingEditExpense {
                pendingEditExpense = nil
                editingExpense = nextEdit
            }
        }) { wrapper in
            let summary = vm.allSummaries.first(where: { $0.placeId == wrapper.id })
            PlaceDetailView(
                summary: summary,
                visits: vm.expenses(at: wrapper.id),
                accentColor: accentColor,
                primaryCurrency: vm.settings.primaryCurrency,
                hapticsEnabled: vm.settings.hapticsEnabled,
                onRecordAgain: { place in
                    pendingAmountPlace = place
                    detailPlaceId = nil
                },
                onShowOnMap: { sum in
                    showLedger = false
                    detailPlaceId = nil
                    vm.cameraCommand = .flyTo(coord: sum.coord, spanMeters: 700)
                },
                onManageInstallment: { item in
                    pendingInstallment = item
                    detailPlaceId = nil
                },
                onEditExpense: { item in
                    pendingEditExpense = item
                    detailPlaceId = nil
                }
            )
        }
        .sheet(item: $editingExpense) { target in
            let place = PlaceItem(
                id: target.placeId,
                name: target.displayPlaceTitle,
                typeName: target.placeType,
                category: target.category,
                coord: target.coord,
                distanceM: 0,
                address: "",
                isCustom: target.placeId.hasPrefix("custom:") || target.placeId.hasPrefix("unmapped:"),
                isOnline: target.isOnline
            )
            AmountSheetView(
                place: place,
                initialCategory: target.category,
                autoCategory: target.category,
                remembered: false,
                primaryCurrency: vm.settings.primaryCurrency,
                secondaryCurrency: vm.settings.secondaryCurrency,
                accentColor: accentColor,
                hapticsEnabled: vm.settings.hapticsEnabled,
                editingExpense: target,
                onDismiss: { editingExpense = nil },
                onSave: { _, _, _, _, _, _, _, _, _ in
                    editingExpense = nil
                },
                onUpdate: { origCents, cat, date, note, curCode in
                    vm.updateExpense(
                        target,
                        originalCents: origCents,
                        category: cat,
                        createdAt: date,
                        note: note,
                        currencyCode: curCode
                    )
                    editingExpense = nil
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
        .sheet(item: Binding(
            get: { vm.sharePayload.map { ShareExportPayload(items: $0) } },
            set: { if $0 == nil { vm.sharePayload = nil } }
        )) { payload in
            ShareSheet(items: payload.items)
        }
    }

    @ViewBuilder
    private var mapLayer: some View {
        let poiMode: PointOfInterestCategories = vm.settings.pureMapMode ? .excludingAll : .all
        let mapStyle: MapStyle = vm.settings.mapStyle == .satellite
            ? .hybrid(elevation: .realistic, pointsOfInterest: poiMode)
            : .standard(elevation: .realistic, pointsOfInterest: poiMode)

        Map(position: $cameraPosition, interactionModes: .all) {
            UserAnnotation()

            if vm.story.active, let replay = vm.story.replay, !replay.stops.isEmpty {
                ForEach(Array(replay.stops.enumerated()), id: \.offset) { idx, stop in
                    let activeStop = idx == replay.currentIndex && !vm.story.isMovingLeg
                    let visited = idx < replay.currentIndex || (!replay.playing && !vm.story.isMovingLeg)
                    let futureStop = replay.playing && idx > replay.currentIndex
                    let callout: String = {
                        if activeStop {
                            return "¥\(LedgerFormatter.money(cents: stop.amountCents, trimZeros: true)) · \(String(stop.placeName.prefix(7)))"
                        }
                        if visited {
                            return "¥\(LedgerFormatter.money(cents: stop.amountCents, trimZeros: true))"
                        }
                        return ""
                    }()
                    Annotation("", coordinate: stop.coord.clCoordinate, anchor: .bottom) {
                        Button {
                            vm.jumpToStoryStop(idx)
                        } label: {
                            ZStack {
                                if activeStop {
                                    ShopArrivalPulseView(color: stop.category.color)
                                }
                                MapPinView(
                                    color: stop.category.color,
                                    badgeText: "\(idx + 1)",
                                    highlighted: activeStop,
                                    dimmed: futureStop,
                                    calloutText: callout,
                                    calloutProminent: activeStop
                                )
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
            } else {
                let transitLegs = vm.periodExpenses.filter { $0.isTransit && $0.destCoord != nil }
                ForEach(transitLegs, id: \.id) { leg in
                    if let dest = leg.destCoord, let mode = leg.transitMode {
                        MapPolyline(coordinates: [leg.coord.clCoordinate, dest.clCoordinate])
                            .stroke(mode.color.opacity(0.65), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, dash: mode == .flight ? [6, 5] : []))
                    }
                }

                let offlineSummaries = vm.periodSummaries.filter { !$0.isOnline && $0.hasCoord }
                ForEach(offlineSummaries) { summary in
                    Annotation("", coordinate: summary.coord.clCoordinate, anchor: .bottom) {
                        Button {
                            Haptics.tick(vm.settings.hapticsEnabled)
                            detailPlaceId = summary.placeId
                        } label: {
                            MapPinView(
                                color: summary.expenseCategory.color,
                                badgeText: summary.visits > 1 ? "\(summary.visits)" : "",
                                highlighted: false,
                                dimmed: false
                            )
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .mapStyle(mapStyle)
        .mapControls { }
        .onMapCameraChange(frequency: .continuous) { _ in
            if !cameraMoving { cameraMoving = true }
        }
        .onMapCameraChange(frequency: .onEnd) { context in
            cameraMoving = false
            let next = GeoCoord(lat: context.region.center.latitude, lng: context.region.center.longitude)
            mapCenter = next
            if suppressIdle {
                suppressIdle = false
                return
            }
            if !vm.story.active {
                vm.searchAround(next)
            }
        }
    }

    private var topGlassBar: some View {
        AdaptiveGlassGroup(spacing: 8) {
            HStack(spacing: 8) {
                Button {
                    Haptics.tick(vm.settings.hapticsEnabled)
                    showLedger = true
                } label: {
                    HStack(spacing: 6) {
                        Text(vm.dateFilter.label(billingStartDay: vm.settings.billingStartDay))
                            .font(.caption.weight(.medium))
                            .foregroundStyle(.secondary)
                            .minimumScaleFactor(0.85)
                        Text("\(CurrencyCatalog.symbol(for: vm.settings.primaryCurrency))\(LedgerFormatter.money(cents: vm.periodTotalCents))")
                            .font(.subheadline.weight(.bold).monospacedDigit())
                            .foregroundStyle(.primary)
                            .minimumScaleFactor(0.8)
                    }
                    .lineLimit(1)
                    .padding(.horizontal, 12)
                    .frame(height: DesignMetrics.topControlHeight)
                    .overlay(alignment: .bottom) {
                        if vm.settings.monthlyBudgetCents > 0 {
                            let ratio = min(1.0, max(0.0, Double(vm.periodTotalCents) / Double(vm.settings.monthlyBudgetCents)))
                            let barColor: Color = vm.periodTotalCents > vm.settings.monthlyBudgetCents
                                ? .red : (ratio > 0.85 ? .orange : accentColor)
                            GeometryReader { g in
                                ZStack(alignment: .leading) {
                                    Capsule().fill(Color.secondary.opacity(0.18))
                                    Capsule().fill(barColor).frame(width: g.size.width * ratio)
                                }
                            }
                            .frame(height: 2.5)
                            .padding(.horizontal, 14)
                            .padding(.bottom, 4)
                        }
                    }
                    .mapLedgerGlass(in: Capsule(), interactive: true)
                    .adaptiveGlassID("topLedgerSummary", in: glassNS)
                }
                .buttonStyle(.plain)

                Spacer(minLength: 4)

                if homeWorld == .map {
                    Button {
                        Haptics.tick(vm.settings.hapticsEnabled)
                        vm.togglePureMapMode()
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: vm.settings.pureMapMode ? "eye.fill" : "eye")
                                .font(.caption.weight(.semibold))
                            Text("足迹")
                                .font(.caption.weight(.semibold))
                        }
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(vm.settings.pureMapMode ? Color.white : .primary)
                        .padding(.horizontal, 10)
                        .frame(height: DesignMetrics.topControlHeight)
                        .mapLedgerGlass(in: Capsule(), tint: vm.settings.pureMapMode ? accentColor : nil, interactive: true)
                        .adaptiveGlassID("topPureToggle", in: glassNS)
                    }
                    .buttonStyle(.plain)
                }

                Button {
                    Haptics.tick(vm.settings.hapticsEnabled)
                    homeWorld = .map
                    vm.openStory()
                } label: {
                    Image(systemName: "point.topleft.down.to.point.bottomright.curvepath.fill")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(accentColor)
                        .frame(width: DesignMetrics.topControlHeight, height: DesignMetrics.topControlHeight)
                        .mapLedgerGlass(in: Circle(), interactive: true)
                        .adaptiveGlassID("topStoryBtn", in: glassNS)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("topStoryButton")

                Button {
                    Haptics.tick(vm.settings.hapticsEnabled)
                    showSettings = true
                } label: {
                    Image(systemName: "gearshape.fill")
                        .font(.system(size: 17, weight: .medium))
                        .foregroundStyle(.primary)
                        .frame(width: DesignMetrics.topControlHeight, height: DesignMetrics.topControlHeight)
                        .mapLedgerGlass(in: Circle(), interactive: true)
                        .adaptiveGlassID("topSettingsBtn", in: glassNS)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private var worldSwitchBar: some View {
        HStack(spacing: 2) {
            worldSegmentButton(world: .map, symbol: "map.fill", title: "地图", a11yId: "worldSwitchMap", a11yLabel: "切换地图视图")
            worldSegmentButton(world: .online, symbol: "cloud.fill", title: "线上", a11yId: "worldSwitchOnline", a11yLabel: "切换线上气泡云")
        }
        .padding(3)
        .frame(height: 36)
        .mapLedgerGlass(in: Capsule(), interactive: true)
        .adaptiveGlassID("worldSwitchPill", in: glassNS)
    }

    private func worldSegmentButton(world: HomeWorld, symbol: String, title: String, a11yId: String, a11yLabel: String) -> some View {
        let active = homeWorld == world
        return Button {
            Haptics.tick(vm.settings.hapticsEnabled)
            withAnimation(.spring(response: 0.3, dampingFraction: 0.85)) {
                homeWorld = world
            }
        } label: {
            HStack(spacing: 4) {
                Image(systemName: symbol)
                    .font(.caption.weight(.semibold))
                Text(title)
                    .font(.caption.weight(.semibold))
            }
            .lineLimit(1)
            .fixedSize(horizontal: true, vertical: false)
            .foregroundStyle(active ? Color.white : .secondary)
            .padding(.horizontal, 14)
            .frame(maxHeight: .infinity)
            .background {
                if active {
                    Capsule().fill(accentColor)
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(a11yId)
        .accessibilityLabel(a11yLabel)
    }

    private func centerPinOverlay(in geo: GeometryProxy) -> some View {
        let topChromeBottom: CGFloat = 94
        let sheetY = SheetDetent.offsetY(for: sheetDetent, containerHeight: geo.size.height)
        let targetY = sheetDetent == .hidden
            ? max(topChromeBottom + 44, geo.size.height * 0.48)
            : (topChromeBottom + sheetY) * 0.5
        return CenterPinView(lifted: cameraMoving, accentColor: accentColor)
            .position(x: geo.size.width / 2, y: targetY)
            .allowsHitTesting(false)
    }

    private func locateButtonOverlay(in geo: GeometryProxy) -> some View {
        let sheetY: CGFloat = sheetDetent == .hidden
            ? geo.size.height - 80
            : SheetDetent.offsetY(for: sheetDetent, containerHeight: geo.size.height)
        let y = min(max(120, sheetY - 30), geo.size.height - 90)
        let visibleOpacity: Double = sheetDetent == .expanded ? 0 : 1

        return VStack {
            HStack {
                Spacer()
                Button {
                    Haptics.tick(vm.settings.hapticsEnabled)
                    Task { await performLocate() }
                } label: {
                    Group {
                        if vm.locationService.isLocating {
                            ProgressView().controlSize(.small).tint(accentColor)
                        } else {
                            Image(systemName: vm.locationService.authorizationDenied ? "location.slash" : "location.fill")
                                .font(.system(size: 17, weight: .medium))
                                .foregroundStyle(.primary)
                        }
                    }
                    .frame(width: DesignMetrics.topControlHeight, height: DesignMetrics.topControlHeight)
                    .mapLedgerGlass(in: Circle(), interactive: true)
                }
                .buttonStyle(.plain)
                .padding(.trailing, 16)
            }
            .position(x: geo.size.width / 2, y: y)
            .opacity(visibleOpacity)
        }
    }

    private func handleQuickActionIfNeeded() {
        guard let action = quickRouter.consume() else { return }
        showLedger = false
        showSettings = false
        detailPlaceId = nil
        showTransitPicker = false
        switch action {
        case .quickPin:
            showOnlinePicker = false
            guard !pinBusy else { return }
            pinBusy = true
            let coord = vm.locationService.lastLocation ?? mapCenter
            Task {
                let p = await vm.describePin(at: coord)
                pinBusy = false
                openAmount(for: p)
            }
        case .quickOnline:
            amountPlace = nil
            showOnlinePicker = true
        }
    }

    private func performLocate() async {
        let pt = await vm.locateAndSearch()
        locatedOnce = true
        mapCenter = pt
        suppressIdle = true
        withAnimation(.easeInOut(duration: 0.55)) {
            cameraPosition = .region(MKCoordinateRegion(
                center: pt.clCoordinate,
                latitudinalMeters: 1200,
                longitudinalMeters: 1200
            ))
        }
        vm.searchAround(pt, force: true)
    }

    private func openAmount(for place: PlaceItem) {
        if !place.isOnline {
            suppressIdle = true
            mapCenter = place.coord
            withAnimation(.easeInOut(duration: 0.35)) {
                cameraPosition = .region(MKCoordinateRegion(
                    center: place.coord.clCoordinate,
                    latitudinalMeters: 900,
                    longitudinalMeters: 900
                ))
            }
        }
        amountPlace = place
    }

    private func executeCameraCommand(_ cmd: MapCameraCommand) {
        suppressIdle = true
        switch cmd {
        case let .flyTo(coord, spanMeters, _):
            withAnimation(.easeInOut(duration: 0.55)) {
                cameraPosition = .region(MKCoordinateRegion(
                    center: coord.clCoordinate,
                    latitudinalMeters: spanMeters,
                    longitudinalMeters: spanMeters
                ))
            }
        case let .fitBounds(coords, _):
            guard !coords.isEmpty else { return }
            if coords.count == 1 {
                withAnimation(.easeInOut(duration: 0.55)) {
                    cameraPosition = .region(MKCoordinateRegion(
                        center: coords[0].clCoordinate,
                        latitudinalMeters: 900,
                        longitudinalMeters: 900
                    ))
                }
                return
            }
            let lats = coords.map(\.lat)
            let lngs = coords.map(\.lng)
            let minLat = lats.min()!, maxLat = lats.max()!
            let minLng = lngs.min()!, maxLng = lngs.max()!
            let center = CLLocationCoordinate2D(latitude: (minLat + maxLat) / 2, longitude: (minLng + maxLng) / 2)
            let span = MKCoordinateSpan(
                latitudeDelta: max(0.008, (maxLat - minLat) * 1.45),
                longitudeDelta: max(0.008, (maxLng - minLng) * 1.45)
            )
            withAnimation(.easeInOut(duration: 0.6)) {
                cameraPosition = .region(MKCoordinateRegion(center: center, span: span))
            }
        }
    }
}

private struct PlaceDetailID: Identifiable {
    let id: String
}

private struct CenterPinView: View {
    let lifted: Bool
    let accentColor: Color

    var body: some View {
        VStack(spacing: 0) {
            ZStack {
                Circle()
                    .fill(accentColor)
                    .frame(width: 22, height: 22)
                    .shadow(color: Color.black.opacity(0.22), radius: 4, y: 2)
                Circle()
                    .fill(Color.white)
                    .frame(width: 8, height: 8)
            }
            .offset(y: lifted ? -12 : 0)

            Rectangle()
                .fill(accentColor)
                .frame(width: 2.5, height: 14)
                .offset(y: lifted ? -12 : 0)

            Ellipse()
                .fill(Color.black.opacity(lifted ? 0.14 : 0.28))
                .frame(width: lifted ? 8 : 12, height: lifted ? 3 : 4.5)
        }
        .animation(.spring(response: 0.28, dampingFraction: 0.58), value: lifted)
    }
}

private struct MapPinView: View {
    let color: Color
    let badgeText: String
    let highlighted: Bool
    let dimmed: Bool
    var calloutText: String = ""
    var calloutProminent: Bool = false
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let paperBg = colorScheme == .dark
            ? Color(red: 0.16, green: 0.145, blue: 0.13).opacity(0.94)
            : Color(red: 0.996, green: 0.988, blue: 0.969).opacity(0.94)
        let paperBorder = colorScheme == .dark
            ? Color(red: 0.96, green: 0.94, blue: 0.90).opacity(0.28)
            : Color(red: 1.0, green: 0.992, blue: 0.976).opacity(0.72)

        VStack(spacing: 4) {
            if !calloutText.isEmpty {
                Text(calloutText)
                    .font(.system(size: calloutProminent ? 12 : 11, weight: .bold).monospacedDigit())
                    .foregroundStyle(calloutProminent ? Color.white : .primary)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 4)
                    .background {
                        if calloutProminent {
                            Capsule().fill(color)
                        } else {
                            Capsule().fill(paperBg)
                        }
                    }
                    .overlay {
                        Capsule().strokeBorder(
                            calloutProminent ? Color(red: 1.0, green: 0.992, blue: 0.976).opacity(0.52) : paperBorder,
                            lineWidth: 0.85
                        )
                    }
                    .shadow(color: Color(red: 0.16, green: 0.12, blue: 0.08).opacity(0.18), radius: 6, y: 2)
                    .modifier(LiquidBadgeSheenModifier(active: calloutProminent))
                    .transition(.scale(scale: 0.7).combined(with: .opacity))
            }
            ZStack {
                Circle()
                    .fill(color)
                    .frame(width: highlighted ? 30 : 25, height: highlighted ? 30 : 25)
                    .overlay(Circle().strokeBorder(Color(red: 1.0, green: 0.992, blue: 0.976), lineWidth: highlighted ? 2.8 : 2.3))
                    .overlay(Circle().strokeBorder(Color.white.opacity(0.28), lineWidth: 1).padding(2.5))
                    .shadow(color: Color(red: 0.16, green: 0.12, blue: 0.08).opacity(0.24), radius: 4, y: 2)
                if !badgeText.isEmpty {
                    Text(badgeText)
                        .font(.system(size: 11, weight: .bold).monospacedDigit())
                        .foregroundStyle(Color.white)
                }
            }
        }
        .opacity(dimmed ? 0.35 : 1.0)
        .scaleEffect(highlighted ? 1.12 : 1.0)
        .animation(.spring(response: 0.3, dampingFraction: 0.72), value: highlighted)
        .animation(.spring(response: 0.3, dampingFraction: 0.74), value: calloutText)
    }
}

private struct SavedToastBanner: View {
    let event: SavedToastEvent

    var body: some View {
        HStack(spacing: 10) {
            ZStack {
                Circle().fill(event.category.color).frame(width: 26, height: 26)
                Image(systemName: "checkmark")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(Color.white)
            }
            Text("已记录 ¥\(LedgerFormatter.money(cents: event.amountCents)) · \(event.category.label)")
                .font(.subheadline.weight(.semibold))
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .padding(.leading, 8)
        .padding(.trailing, 16)
        .frame(height: 40)
        .mapLedgerGlass(in: Capsule(), strong: true)
    }
}
