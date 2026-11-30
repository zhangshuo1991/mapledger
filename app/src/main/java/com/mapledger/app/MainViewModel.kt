package com.mapledger.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mapledger.app.data.*
import com.mapledger.app.map.LocationProvider
import com.mapledger.app.map.amap.AmapLocationProvider
import com.mapledger.app.place.AmapPlaceSearch
import com.mapledger.app.place.GeoPoint
import com.mapledger.app.place.Place
import com.mapledger.app.place.PlaceSearch
import com.mapledger.app.place.PlaceSearchException
import com.mapledger.app.ui.components.renderPersonaPosterPng
import com.mapledger.app.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.roundToInt

@Immutable
data class NearbyState(
    val loading: Boolean = true,
    val places: List<Place> = emptyList(),
    val error: String? = null,
    val center: GeoPoint? = null,
)

@Immutable
data class SearchState(
    val query: String = "",
    val loading: Boolean = false,
    val results: List<Place> = emptyList(),
    val error: String? = null,
)

@Immutable
data class SavedEvent(
    val placeId: String,
    val amountCents: Long,
    val category: Category,
    val nonce: Long,
    val isOnline: Boolean = false,
)

@Immutable
data class StoryUiState(
    val active: Boolean = false,
    val sampleMode: Boolean = false,
    val scope: FootprintScope = FootprintScope.MONTH,
    val report: FootprintReport? = null,
    val routePoints: List<GeoPoint> = emptyList(),
    val animatedRoutePoints: List<GeoPoint> = emptyList(),
    val movingPoint: GeoPoint? = null,
    val movingTransitMode: TransitMode? = null,
    val movingFacingRight: Boolean = true,
    val movingAngleRad: Float = 0f,
    val movingAltitudeProgress: Float = 0.5f,
    val walkTick: Int = 0,
    val highlightedPlaceIds: Set<String> = emptySet(),
    val replay: ReplayState? = null,
    val revealTrigger: Int = 0,
)

sealed interface MapCommand {
    data class FlyTo(val point: GeoPoint, val zoom: Float? = 16.5f) : MapCommand
    data class FitBounds(val points: List<GeoPoint>) : MapCommand
    data class FollowTrack(val point: GeoPoint, val zoom: Float, val tilt: Float = 38f) : MapCommand
    data object ResetTilt : MapCommand
    data class ShareText(val text: String) : MapCommand
    data class ShareImage(val uri: Uri) : MapCommand
    data class OpenPlace(val placeId: String) : MapCommand
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    companion object {
        /** Fallback when location is denied/unavailable: 上海人民广场 (GCJ-02). */
        val DEFAULT_CITY = GeoPoint(31.2304, 121.4737)
    }

    private val dao = LedgerDb.get(app).dao()
    private val search: PlaceSearch = AmapPlaceSearch(app)
    private val location: LocationProvider = AmapLocationProvider(app)
    private val settingsRepo = SettingsRepository.get(app)
    val fxStore = FxRateStore(app)

    val settings: StateFlow<AppSettings> = settingsRepo.settings

    private val _dateFilter = MutableStateFlow<DateFilter>(currentBillingMonth(settings.value.billingStartDay))
    val dateFilter: StateFlow<DateFilter> = _dateFilter.asStateFlow()

    private val periodBounds = combine(
        _dateFilter,
        settings.map { it.billingStartDay }.distinctUntilChanged(),
    ) { filter, startDay -> filter.bounds(startDay) }

    val allExpenses = dao.expenses().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val allSummaries = dao.placeSummaries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val customPlaces = dao.customPlaces().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val expenses: StateFlow<List<Expense>> = periodBounds
        .flatMapLatest { (from, to) -> dao.expensesBetween(from, to) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val summaries: StateFlow<List<PlaceSummary>> = periodBounds
        .flatMapLatest { (from, to) -> dao.placeSummariesBetween(from, to) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val monthTotal: StateFlow<Long> = periodBounds
        .flatMapLatest { (from, to) -> dao.totalBetween(from, to) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    private val overrides = dao.overrides()
        .map { list -> list.associate { it.placeId to Category.of(it.category) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _nearby = MutableStateFlow(NearbyState())
    val nearby: StateFlow<NearbyState> = _nearby.asStateFlow()

    private val _searchState = MutableStateFlow(SearchState())
    val searchState: StateFlow<SearchState> = _searchState.asStateFlow()

    private val _myLocation = MutableStateFlow<GeoPoint?>(null)
    val myLocation: StateFlow<GeoPoint?> = _myLocation.asStateFlow()

    private val _locating = MutableStateFlow(false)
    val locating: StateFlow<Boolean> = _locating.asStateFlow()

    private val _saved = MutableSharedFlow<SavedEvent>(extraBufferCapacity = 1)
    val saved: SharedFlow<SavedEvent> = _saved.asSharedFlow()

    private val _mapCommands = MutableSharedFlow<MapCommand>(extraBufferCapacity = 8)
    val mapCommands: SharedFlow<MapCommand> = _mapCommands.asSharedFlow()

    private val _story = MutableStateFlow(StoryUiState())
    val story: StateFlow<StoryUiState> = _story.asStateFlow()

    private var currentCity: String = ""
    private var searchJob: Job? = null
    private var keywordJob: Job? = null
    private var replayJob: Job? = null
    private var lastSearch: GeoPoint? = null
    private var lastRadius: Int = settings.value.searchRadiusM

    init {
        viewModelScope.launch {
            settings.map { it.searchRadiusM }.distinctUntilChanged().drop(1).collect { newRadius ->
                lastRadius = newRadius
                if (!settings.value.pureMapMode) lastSearch?.let { searchAround(it, force = true) }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            fxStore.refreshIfStale()
        }
    }

    fun refreshFxRates(onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = fxStore.refreshIfStale(force = true)
            onDone(ok)
        }
    }

    fun togglePureMapMode() {
        val nextPure = !settings.value.pureMapMode
        updateSettings { it.copy(pureMapMode = nextPure) }
        if (!nextPure) {
            (lastSearch ?: _myLocation.value)?.let { searchAround(it, force = true) }
        }
    }

    fun cycleWalkerAvatar() {
        updateSettings { it.copy(walkerAvatar = it.walkerAvatar.next()) }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val oldStart = settings.value.billingStartDay
        settingsRepo.update(transform)
        val newStart = settingsRepo.settings.value.billingStartDay
        if (oldStart != newStart && _dateFilter.value is DateFilter.BillingMonth) {
            _dateFilter.value = currentBillingMonth(newStart)
        }
    }

    fun setDateFilter(filter: DateFilter) {
        _dateFilter.value = filter
    }

    fun shiftMonth(delta: Int) {
        val cur = _dateFilter.value as? DateFilter.BillingMonth ?: currentBillingMonth(settings.value.billingStartDay)
        _dateFilter.value = cur.shift(delta)
    }

    suspend fun locate(hasPermission: Boolean): GeoPoint {
        if (!hasPermission) return DEFAULT_CITY
        _locating.value = true
        val res = location.currentWithCity() ?: location.currentWithCity()
        _locating.value = false
        if (res != null) {
            _myLocation.value = res.point
            if (res.city.isNotBlank()) currentCity = res.city
        }
        return res?.point ?: DEFAULT_CITY
    }

    fun searchAround(center: GeoPoint, force: Boolean = false) {
        if (!force && settings.value.pureMapMode) return
        val radius = settings.value.searchRadiusM
        val last = lastSearch
        if (!force && last != null && lastRadius == radius && last.distanceTo(center) < 120 && _nearby.value.error == null) return
        lastSearch = center
        lastRadius = radius
        searchJob?.cancel()
        _nearby.update { it.copy(loading = true, error = null) }
        searchJob = viewModelScope.launch {
            runCatching {
                try { search.nearby(center, radius) }
                catch (t: kotlinx.coroutines.TimeoutCancellationException) { search.nearby(center, radius) }
                catch (e: PlaceSearchException) {
                    if (e.code !in 1800..1902) throw e
                    delay(800); search.nearby(center, radius)
                }
            }
                .onSuccess { list ->
                    val localCustom = customPlaces.value
                        .filter { GeoPoint(it.lat, it.lng).distanceTo(center) <= radius.coerceAtLeast(800) }
                        .map { it.toPlace(center) }
                    val seen = localCustom.map { it.id }.toSet()
                    _nearby.value = NearbyState(false, localCustom + list.filter { it.id !in seen }, null, center)
                }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    _nearby.value = NearbyState(false, emptyList(), formatSearchError(e), center)
                }
        }
    }

    fun updateSearchQuery(query: String, anchorCenter: GeoPoint? = lastSearch) {
        keywordJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _searchState.value = SearchState()
            return
        }
        val biasPoint = _myLocation.value ?: anchorCenter ?: DEFAULT_CITY
        val customMatches = customPlaces.value
            .filter { it.name.contains(trimmed, ignoreCase = true) || it.address.contains(trimmed, ignoreCase = true) }
            .map { it.toPlace(biasPoint) }
        val onlineMatches = OnlineChannels.matchQuery(trimmed, allSummaries.value)
        _searchState.update { it.copy(query = query, results = customMatches + onlineMatches, error = null) }
        keywordJob = viewModelScope.launch {
            delay(350)
            _searchState.update { it.copy(loading = true, error = null) }
            runCatching { search.searchKeyword(trimmed, biasPoint, currentCity) }
                .onSuccess { list ->
                    val seen = (customMatches + onlineMatches).map { it.id }.toSet()
                    _searchState.update {
                        it.copy(loading = false, results = customMatches + onlineMatches + list.filter { p -> p.id !in seen }, error = null)
                    }
                }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    _searchState.update {
                        if (customMatches.isNotEmpty() || onlineMatches.isNotEmpty()) {
                            it.copy(loading = false, results = customMatches + onlineMatches, error = null)
                        } else {
                            it.copy(loading = false, results = emptyList(), error = formatSearchError(e))
                        }
                    }
                }
        }
    }

    fun clearSearch() {
        keywordJob?.cancel()
        _searchState.value = SearchState()
    }

    private fun formatSearchError(e: Throwable): String = when ((e as? PlaceSearchException)?.code ?: -1) {
        in 1800..1902 -> "网络不太稳定，点重试"
        1008, 1001, 1002 -> "地图服务鉴权失败"
        -1 -> "加载超时，点重试"
        else -> "地点加载失败 (${(e as PlaceSearchException).code})"
    }

    suspend fun describe(point: GeoPoint): Place = search.describe(point)

    suspend fun placeById(id: String, name: String, point: GeoPoint): Place = search.byId(id, name, point)

    fun categoryFor(place: Place): Category = overrides.value[place.id] ?: place.category

    fun hasOverride(place: Place): Boolean = overrides.value.containsKey(place.id)

    fun visitsAt(placeId: String): Int = allSummaries.value.firstOrNull { it.placeId == placeId }?.visits ?: 0

    fun save(
        place: Place,
        amountCents: Long,
        category: Category,
        createdAt: Long = System.currentTimeMillis(),
        note: String = "",
        customName: String? = null,
        hasCoord: Boolean = true,
        currencyCode: String = settings.value.primaryCurrency,
        installmentCount: Int = 1,
        customPerPeriodOriginalCents: Long? = null,
    ) {
        viewModelScope.launch {
            val trimmedName = customName?.trim().orEmpty()
            val resolvedName = trimmedName.ifEmpty { place.name }
            val nameChanged = resolvedName != place.name
            val effectiveHasCoord = if (place.isOnline) false else hasCoord
            val resolvedId = when {
                !effectiveHasCoord && !place.isOnline -> "unmapped:$resolvedName"
                place.isCustom || nameChanged -> if (place.id.startsWith("custom:")) place.id
                else "custom:$resolvedName@%.5f,%.5f".format(place.point.lat, place.point.lng)
                else -> place.id
            }

            if (category != place.category || overrides.value.containsKey(resolvedId)) {
                dao.upsertOverride(PlaceOverride(resolvedId, category.name))
            }
            if ((place.isCustom || nameChanged) && effectiveHasCoord) {
                dao.upsertCustomPlace(
                    CustomPlace(
                        placeId = resolvedId,
                        name = resolvedName,
                        category = category.name,
                        lat = place.point.lat,
                        lng = place.point.lng,
                        address = place.address,
                        createdAt = createdAt,
                        lastUsedAt = createdAt,
                    )
                )
            }

            val primaryCur = CurrencyCatalog.normalize(settings.value.primaryCurrency)
            val origCur = CurrencyCatalog.normalize(currencyCode)
            val fx = fxStore.rate(origCur, primaryCur)
            val n = installmentCount.coerceIn(1, 36)
            val trimmedNote = note.trim()

            if (n > 1) {
                val plan = InstallmentEngine.computePlan(amountCents, n, customPerPeriodOriginalCents)
                val groupId = java.util.UUID.randomUUID().toString()
                val totalPrimaryFee = if (origCur == primaryCur) plan.feeCents else fxStore.convertCents(plan.feeCents, origCur, primaryCur)
                val list = plan.perPeriodAmounts.mapIndexed { idx, periodOrig ->
                    val primaryPeriod = if (origCur == primaryCur) periodOrig else fxStore.convertCents(periodOrig, origCur, primaryCur)
                    Expense(
                        amountCents = primaryPeriod,
                        category = category.name,
                        placeId = resolvedId,
                        placeName = resolvedName,
                        placeType = if (place.isCustom || nameChanged) "" else place.typeName,
                        lat = if (effectiveHasCoord) place.point.lat else 0.0,
                        lng = if (effectiveHasCoord) place.point.lng else 0.0,
                        createdAt = InstallmentEngine.addMonths(createdAt, idx),
                        note = trimmedNote,
                        isOnline = place.isOnline,
                        hasCoord = effectiveHasCoord,
                        currencyCode = origCur,
                        originalAmountCents = periodOrig,
                        fxRateSnapshot = fx,
                        installmentGroupId = groupId,
                        installmentIndex = idx + 1,
                        installmentTotal = n,
                        installmentFeeCents = totalPrimaryFee,
                        showOnMap = (idx == 0),
                    )
                }
                dao.insertAll(list)
                val firstAmount = list.firstOrNull()?.amountCents ?: amountCents
                _saved.tryEmit(SavedEvent(resolvedId, firstAmount, category, System.nanoTime(), place.isOnline || !effectiveHasCoord))
            } else {
                val primaryAmount = if (origCur == primaryCur) amountCents else fxStore.convertCents(amountCents, origCur, primaryCur)
                dao.insert(
                    Expense(
                        amountCents = primaryAmount,
                        category = category.name,
                        placeId = resolvedId,
                        placeName = resolvedName,
                        placeType = if (place.isCustom || nameChanged) "" else place.typeName,
                        lat = if (effectiveHasCoord) place.point.lat else 0.0,
                        lng = if (effectiveHasCoord) place.point.lng else 0.0,
                        createdAt = createdAt,
                        note = trimmedNote,
                        isOnline = place.isOnline,
                        hasCoord = effectiveHasCoord,
                        currencyCode = origCur,
                        originalAmountCents = amountCents,
                        fxRateSnapshot = fx,
                    )
                )
                _saved.tryEmit(SavedEvent(resolvedId, primaryAmount, category, System.nanoTime(), place.isOnline || !effectiveHasCoord))
            }
            WidgetUpdater.refresh(getApplication())
        }
    }

    fun updateExpense(
        existing: Expense,
        amountCents: Long,
        category: Category,
        createdAt: Long,
        note: String,
        customName: String? = null,
        currencyCode: String = existing.currencyCode,
    ) {
        if (amountCents <= 0L) return
        viewModelScope.launch {
            val primaryCur = CurrencyCatalog.normalize(settings.value.primaryCurrency)
            val origCur = CurrencyCatalog.normalize(currencyCode)
            val fx = fxStore.rate(origCur, primaryCur)
            val primaryAmount = if (origCur == primaryCur) amountCents else fxStore.convertCents(amountCents, origCur, primaryCur)
            val trimmedName = customName?.trim().orEmpty()
            val resolvedName = trimmedName.ifEmpty { existing.placeName }

            if (category.name != existing.category) {
                dao.upsertOverride(PlaceOverride(existing.placeId, category.name))
            }
            dao.updateExpense(
                existing.copy(
                    amountCents = primaryAmount,
                    category = category.name,
                    placeName = resolvedName,
                    createdAt = createdAt,
                    note = note.trim(),
                    currencyCode = origCur,
                    originalAmountCents = amountCents,
                    fxRateSnapshot = fx,
                )
            )
            WidgetUpdater.refresh(getApplication())
            _saved.tryEmit(SavedEvent(existing.placeId, primaryAmount, category, System.nanoTime(), existing.isOnline || !existing.hasCoord))
        }
    }

    suspend fun loadInstallmentGroup(groupId: String): List<Expense> =
        if (groupId.isBlank()) emptyList() else dao.expensesByInstallmentGroup(groupId)

    fun updateInstallmentAmount(
        target: Expense,
        newPerPeriodOriginalCents: Long,
        applyToRemaining: Boolean,
        onDone: () -> Unit = {},
    ) {
        if (newPerPeriodOriginalCents <= 0L || target.installmentGroupId.isBlank()) return
        viewModelScope.launch {
            val primaryCur = CurrencyCatalog.normalize(settings.value.primaryCurrency)
            val group = dao.expensesByInstallmentGroup(target.installmentGroupId)
            val targets = if (applyToRemaining) {
                group.filter { it.installmentIndex >= target.installmentIndex }
            } else {
                group.filter { it.id == target.id }
            }
            for (item in targets) {
                val primaryAmt = if (item.currencyCode.equals(primaryCur, true)) newPerPeriodOriginalCents
                else (newPerPeriodOriginalCents * item.fxRateSnapshot).toLong().coerceAtLeast(1L)
                dao.updateExpense(
                    item.copy(
                        originalAmountCents = newPerPeriodOriginalCents,
                        amountCents = primaryAmt,
                    )
                )
            }
            WidgetUpdater.refresh(getApplication())
            onDone()
        }
    }

    fun updateInstallmentTotal(
        groupId: String,
        newTotal: Int,
        perPeriodOriginalCents: Long,
        onDone: () -> Unit = {},
    ) {
        val n = newTotal.coerceIn(2, 36)
        if (groupId.isBlank() || perPeriodOriginalCents <= 0L) return
        viewModelScope.launch {
            val existing = dao.expensesByInstallmentGroup(groupId)
            val base = existing.firstOrNull() ?: return@launch
            val primaryCur = CurrencyCatalog.normalize(settings.value.primaryCurrency)
            val primaryPer = if (base.currencyCode.equals(primaryCur, true)) perPeriodOriginalCents
            else (perPeriodOriginalCents * base.fxRateSnapshot).toLong().coerceAtLeast(1L)

            val updatedHead = existing.take(n).mapIndexed { idx, item ->
                item.copy(
                    installmentIndex = idx + 1,
                    installmentTotal = n,
                    originalAmountCents = perPeriodOriginalCents,
                    amountCents = primaryPer,
                    showOnMap = (idx == 0),
                )
            }
            updatedHead.forEach { dao.updateExpense(it) }

            if (existing.size > n) {
                dao.deleteByIds(existing.drop(n).map { it.id })
            } else if (existing.size < n) {
                val tail = (existing.size until n).map { idx ->
                    base.copy(
                        id = 0L,
                        createdAt = InstallmentEngine.addMonths(base.createdAt, idx),
                        installmentIndex = idx + 1,
                        installmentTotal = n,
                        originalAmountCents = perPeriodOriginalCents,
                        amountCents = primaryPer,
                        showOnMap = false,
                    )
                }
                dao.insertAll(tail)
            }
            WidgetUpdater.refresh(getApplication())
            onDone()
        }
    }

    fun settleInstallmentEarly(
        groupId: String,
        fromIndex: Int,
        onDone: () -> Unit = {},
    ) {
        if (groupId.isBlank()) return
        viewModelScope.launch {
            val group = dao.expensesByInstallmentGroup(groupId)
            val target = group.firstOrNull { it.installmentIndex == fromIndex } ?: group.firstOrNull() ?: return@launch
            val remaining = group.filter { it.installmentIndex >= target.installmentIndex }
            if (remaining.size <= 1) {
                onDone()
                return@launch
            }
            val totalOrig = remaining.sumOf { it.effectiveOriginalCents }
            val totalPrimary = remaining.sumOf { it.amountCents }
            val prefixNote = if (target.note.isBlank()) "提前结清" else "${target.note} · 提前结清"
            dao.updateExpense(
                target.copy(
                    originalAmountCents = totalOrig,
                    amountCents = totalPrimary,
                    installmentTotal = target.installmentIndex,
                    note = prefixNote,
                )
            )
            val idsToDrop = remaining.filter { it.id != target.id }.map { it.id }
            if (idsToDrop.isNotEmpty()) dao.deleteByIds(idsToDrop)
            WidgetUpdater.refresh(getApplication())
            onDone()
        }
    }

    fun deleteInstallmentGroup(groupId: String, onDone: () -> Unit = {}) {
        if (groupId.isBlank()) return
        viewModelScope.launch {
            dao.deleteByInstallmentGroup(groupId)
            WidgetUpdater.refresh(getApplication())
            onDone()
        }
    }

    fun saveTransit(
        mode: TransitMode,
        origin: Place,
        dest: Place,
        tripCode: String,
        amountCents: Long,
        createdAt: Long,
        note: String,
    ) {
        viewModelScope.launch {
            val placeId = "transit:${mode.name}:${origin.name}->${dest.name}"
            val primaryCur = CurrencyCatalog.normalize(settings.value.primaryCurrency)
            dao.insert(
                Expense(
                    amountCents = amountCents,
                    category = Category.TRANSPORT.name,
                    placeId = placeId,
                    placeName = origin.name,
                    placeType = mode.label,
                    lat = origin.point.lat,
                    lng = origin.point.lng,
                    createdAt = createdAt,
                    note = note.trim(),
                    isOnline = false,
                    transitMode = mode.name,
                    destPlaceName = dest.name,
                    destLat = dest.point.lat,
                    destLng = dest.point.lng,
                    tripCode = tripCode.trim(),
                    hasCoord = true,
                    currencyCode = primaryCur,
                    originalAmountCents = amountCents,
                )
            )
            WidgetUpdater.refresh(getApplication())
            _mapCommands.tryEmit(MapCommand.FitBounds(listOf(origin.point, dest.point)))
            _saved.tryEmit(SavedEvent(placeId, amountCents, Category.TRANSPORT, System.nanoTime(), false))
        }
    }

    suspend fun searchTransitHubs(query: String, mode: TransitMode): List<Place> =
        runCatching { search.searchNationwide(query) }.getOrNull().orEmpty()

    fun delete(e: Expense) = viewModelScope.launch {
        dao.delete(e)
        WidgetUpdater.refresh(getApplication())
        Log.i("MapLedger", "deleted expense ${e.id}")
    }

    fun restore(e: Expense) = viewModelScope.launch {
        dao.insert(e)
        WidgetUpdater.refresh(getApplication())
        Log.i("MapLedger", "restored expense ${e.id}")
    }

    fun expensesAt(placeId: String) = dao.expensesAt(placeId)

    fun clearOverrides() = viewModelScope.launch { dao.clearOverrides() }

    fun clearAllExpenses() = viewModelScope.launch {
        dao.clearExpenses()
        dao.clearCustomPlaces()
        WidgetUpdater.refresh(getApplication())
    }

    fun exportCsv(): String = LedgerExporter.exportToCsv(allExpenses.value)

    fun exportJson(): String = LedgerExporter.exportToJson(allExpenses.value)

    // ---- Pure-Local 0ms Footprint Theater + Geodesic Transit Replay ----

    fun openStory(scope: FootprintScope? = null, sampleMode: Boolean = false) {
        stopReplayLoop()
        val s = settings.value
        val targetScope = scope ?: FootprintReportEngine.resolveInitialScope(allExpenses.value, s.billingStartDay)
        val report = FootprintReportEngine.build(
            allExpenses = allExpenses.value,
            scope = targetScope,
            billingStartDay = s.billingStartDay,
            sampleMode = sampleMode,
        )
        val pts = report.stops.flatMap { st ->
            st.destPoint?.let { listOf(st.point, it) } ?: listOf(st.point)
        }
        val canAutoPlay = report.stops.size >= 2 || report.stops.any { it.transitMode != null }

        _story.value = StoryUiState(
            active = true,
            sampleMode = sampleMode,
            scope = targetScope,
            report = report,
            routePoints = pts,
            animatedRoutePoints = if (canAutoPlay && pts.isNotEmpty()) listOf(pts.first()) else pts,
            movingPoint = if (canAutoPlay) report.stops.firstOrNull()?.point else null,
            highlightedPlaceIds = report.stops.map { it.placeId }.toSet(),
            replay = if (report.stops.isNotEmpty()) {
                ReplayState(report.stops, currentIndex = 0, playing = canAutoPlay, showHud = canAutoPlay)
            } else null,
            revealTrigger = _story.value.revealTrigger + 1,
        )

        if (canAutoPlay) {
            startReplayLoop()
        } else if (pts.isNotEmpty()) {
            _mapCommands.tryEmit(MapCommand.FitBounds(pts))
        }
    }

    fun closeStory() {
        stopReplayLoop()
        _story.update { it.copy(active = false, movingPoint = null, movingTransitMode = null) }
        _mapCommands.tryEmit(MapCommand.ResetTilt)
    }

    fun switchStoryScope(scope: FootprintScope) = openStory(scope = scope, sampleMode = false)
    fun startSampleWalk() = openStory(scope = FootprintScope.ALL, sampleMode = true)
    fun playStoryReplay() = startReplayLoop()
    fun pauseStoryReplay() = stopReplayLoop()

    fun stepStoryReplay(delta: Int) {
        stopReplayLoop()
        val cur = _story.value.replay ?: return
        if (cur.stops.isEmpty()) return
        val nextIdx = (cur.currentIndex + delta).mod(cur.stops.size)
        jumpToReplayStop(nextIdx)
    }

    fun jumpToStoryStop(index: Int) {
        stopReplayLoop()
        jumpToReplayStop(index)
    }

    fun fitStoryRoute() {
        stopReplayLoop()
        val pts = _story.value.replay?.stops?.flatMap { st ->
            st.destPoint?.let { listOf(st.point, it) } ?: listOf(st.point)
        }.orEmpty().ifEmpty { _story.value.routePoints }
        _story.update { st ->
            st.copy(
                replay = st.replay?.copy(showHud = false, playing = false),
                animatedRoutePoints = st.replay?.stops?.map { it.point } ?: st.routePoints,
                movingPoint = null,
                movingTransitMode = null,
            )
        }
        _mapCommands.tryEmit(MapCommand.ResetTilt)
        if (pts.isNotEmpty()) _mapCommands.tryEmit(MapCommand.FitBounds(pts))
    }

    fun openPlaceFromStory(placeId: String) {
        _mapCommands.tryEmit(MapCommand.OpenPlace(placeId))
    }

    fun shareStoryPoster(context: Context) {
        val report = _story.value.report ?: return
        val uri = renderPersonaPosterPng(context, report, settings.value.walkerAvatar)
        if (uri != null) _mapCommands.tryEmit(MapCommand.ShareImage(uri))
        else _mapCommands.tryEmit(MapCommand.ShareText(report.shareTextFallback))
    }

    private fun easeInOutCubic(t: Float): Float =
        if (t < 0.5f) 4f * t * t * t else 1f - ((-2f * t + 2f).let { it * it * it }) / 2f

    private fun zoomForDistance(meters: Double, mode: TransitMode?): Float = when (mode) {
        TransitMode.FLIGHT -> when {
            meters > 1_200_000 -> 4.6f
            meters > 600_000 -> 5.6f
            meters > 250_000 -> 6.8f
            else -> 8.2f
        }
        TransitMode.TRAIN -> when {
            meters > 600_000 -> 6.0f
            meters > 200_000 -> 7.4f
            meters > 60_000 -> 9.2f
            else -> 11.2f
        }
        TransitMode.BUS -> when {
            meters > 100_000 -> 8.8f
            meters > 25_000 -> 10.8f
            else -> 12.8f
        }
        null -> when {
            meters < 350 -> 16.2f
            meters < 1_200 -> 15.2f
            meters < 3_500 -> 14.1f
            meters < 12_000 -> 12.8f
            else -> 11.4f
        }
    }

    private fun startReplayLoop() {
        val rs = _story.value.replay ?: return
        if (rs.stops.isEmpty()) return
        replayJob?.cancel()

        val stops = rs.stops
        val startIdx = if (rs.currentIndex >= stops.lastIndex && stops.size > 1) 0 else rs.currentIndex

        replayJob = viewModelScope.launch {
            val drawnTrail = stops.take(startIdx + 1)
                .flatMap { st -> st.destPoint?.let { listOf(st.point, it) } ?: listOf(st.point) }
                .toMutableList()
            _mapCommands.tryEmit(MapCommand.FollowTrack(stops[startIdx].point, 16.0f, tilt = 38f))
            delay(1000)

            for (idx in startIdx..stops.lastIndex) {
                val stop = stops[idx]
                val dest = stop.destPoint
                val tm = stop.transitMode

                if (idx > startIdx) {
                    val prev = stops[idx - 1].destPoint ?: stops[idx - 1].point
                    val facingRight = stop.point.lng >= prev.lng
                    val distM = prev.distanceTo(stop.point)
                    val legZoom = zoomForDistance(distM, null)
                    val dLat = stop.point.lat - prev.lat
                    val dLng = stop.point.lng - prev.lng
                    val span = kotlin.math.hypot(dLat, dLng).coerceAtLeast(1e-7)
                    val perpScale = if (distM > 60.0) 0.08 * (if (idx % 2 == 0) 1.0 else -1.0) else 0.0
                    val ctrlLat = (prev.lat + stop.point.lat) * 0.5 + (-dLng / span) * (span * perpScale)
                    val ctrlLng = (prev.lng + stop.point.lng) * 0.5 + (dLat / span) * (span * perpScale)

                    val steps = 72
                    for (step in 1..steps) {
                        val t = easeInOutCubic(step.toFloat() / steps).toDouble()
                        val u = 1.0 - t
                        val pt = GeoPoint(
                            u * u * prev.lat + 2 * u * t * ctrlLat + t * t * stop.point.lat,
                            u * u * prev.lng + 2 * u * t * ctrlLng + t * t * stop.point.lng,
                        )
                        drawnTrail.add(pt)
                        _mapCommands.tryEmit(MapCommand.FollowTrack(pt, legZoom, tilt = 40f))
                        _story.update { st ->
                            val curRs = st.replay ?: return@update st
                            st.copy(
                                replay = curRs.copy(currentIndex = idx - 1, playing = true, showHud = true),
                                animatedRoutePoints = drawnTrail.toList(),
                                movingPoint = pt,
                                movingTransitMode = null,
                                movingFacingRight = facingRight,
                                walkTick = if (step % 3 == 0) st.walkTick + 1 else st.walkTick,
                            )
                        }
                        delay(34)
                    }
                }

                _story.update { st ->
                    val curRs = st.replay ?: return@update st
                    st.copy(
                        replay = curRs.copy(currentIndex = idx, playing = true, showHud = true),
                        animatedRoutePoints = drawnTrail.toList(),
                        movingPoint = stop.point,
                        movingTransitMode = tm,
                        highlightedPlaceIds = setOf(stop.placeId),
                    )
                }

                if (tm != null && dest != null) {
                    val distM = stop.point.distanceTo(dest)
                    val transitZoom = zoomForDistance(distM, tm)
                    val span = kotlin.math.hypot(dest.lat - stop.point.lat, dest.lng - stop.point.lng)
                    val archFactor = when (tm) {
                        TransitMode.FLIGHT -> 0.22
                        TransitMode.TRAIN -> 0.10
                        TransitMode.BUS -> 0.06
                    }
                    val ctrlLat = (stop.point.lat + dest.lat) * 0.5 + span * archFactor
                    val ctrlLng = (stop.point.lng + dest.lng) * 0.5
                    val steps = 78
                    for (step in 1..steps) {
                        val eased = easeInOutCubic(step.toFloat() / steps)
                        val t = eased.toDouble()
                        val u = 1.0 - t
                        val pt = GeoPoint(
                            u * u * stop.point.lat + 2 * u * t * ctrlLat + t * t * dest.lat,
                            u * u * stop.point.lng + 2 * u * t * ctrlLng + t * t * dest.lng,
                        )
                        drawnTrail.add(pt)
                        val dLat = 2 * u * (ctrlLat - stop.point.lat) + 2 * t * (dest.lat - ctrlLat)
                        val dLng = 2 * u * (ctrlLng - stop.point.lng) + 2 * t * (dest.lng - ctrlLng)
                        val angle = atan2(-dLat, dLng).toFloat()
                        _mapCommands.tryEmit(MapCommand.FollowTrack(pt, transitZoom, tilt = 32f))
                        _story.update { st ->
                            st.copy(
                                animatedRoutePoints = drawnTrail.toList(),
                                movingPoint = pt,
                                movingTransitMode = tm,
                                movingAngleRad = angle,
                                movingAltitudeProgress = eased,
                            )
                        }
                        delay(36)
                    }
                    delay(950)
                } else {
                    _mapCommands.tryEmit(MapCommand.FollowTrack(stop.point, 16.0f, tilt = 36f))
                    delay(1150)
                }
            }

            val allPts = stops.flatMap { st -> st.destPoint?.let { listOf(st.point, it) } ?: listOf(st.point) }
            if (allPts.isNotEmpty()) {
                _mapCommands.tryEmit(MapCommand.ResetTilt)
                _mapCommands.tryEmit(MapCommand.FitBounds(allPts))
                delay(1100)
            }

            _story.update { st ->
                val curRs = st.replay ?: return@update st
                st.copy(
                    replay = curRs.copy(playing = false),
                    animatedRoutePoints = drawnTrail.toList().ifEmpty { stops.map { it.point } },
                    movingPoint = null,
                    movingTransitMode = null,
                    revealTrigger = st.revealTrigger + 1,
                )
            }
        }
    }

    private fun stopReplayLoop() {
        replayJob?.cancel()
        replayJob = null
        _story.update { st ->
            st.replay?.let { st.copy(replay = it.copy(playing = false), movingPoint = null, movingTransitMode = null) }
                ?: st.copy(movingPoint = null, movingTransitMode = null)
        }
    }

    private fun jumpToReplayStop(index: Int) {
        val cur = _story.value.replay ?: return
        if (cur.stops.isEmpty()) return
        val safeIdx = index.coerceIn(cur.stops.indices)
        val stop = cur.stops[safeIdx]
        _story.update {
            it.copy(
                replay = cur.copy(currentIndex = safeIdx, playing = false, showHud = true),
                animatedRoutePoints = cur.stops.take(safeIdx + 1).map { s -> s.point },
                movingPoint = null,
                movingTransitMode = null,
                highlightedPlaceIds = setOf(stop.placeId),
            )
        }
        val dest = stop.destPoint
        if (dest != null) _mapCommands.tryEmit(MapCommand.FitBounds(listOf(stop.point, dest)))
        else _mapCommands.tryEmit(MapCommand.FlyTo(stop.point, 16.4f))
    }

    private fun CustomPlace.toPlace(anchor: GeoPoint): Place = Place(
        id = placeId,
        name = name,
        typeName = "",
        typeCode = "",
        category = Category.of(category),
        point = GeoPoint(lat, lng),
        distanceM = GeoPoint(lat, lng).distanceTo(anchor).roundToInt(),
        address = address,
        isCustom = true,
        isOnline = false,
    )
}
