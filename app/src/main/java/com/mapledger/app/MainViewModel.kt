package com.mapledger.app

import java.util.Locale

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.mapledger.app.data.*
import com.mapledger.app.map.LocationProvider
import com.mapledger.app.map.MoverState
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
import kotlinx.coroutines.withContext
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
    val point: GeoPoint? = null,
    val placeName: String = "",
    val isEdit: Boolean = false,
)

@Immutable
data class StoryUiState(
    val active: Boolean = false,
    val sampleMode: Boolean = false,
    val scope: FootprintScope = FootprintScope.MONTH,
    val report: FootprintReport? = null,
    val routePoints: List<GeoPoint> = emptyList(),
    val highlightedPlaceIds: Set<String> = emptySet(),
    val replay: ReplayState? = null,
    val revealTrigger: Int = 0,
)

/** Read-only window over an append-only list, so each animation frame doesn't copy the whole trail. */
private class TrailView(private val backing: ArrayList<GeoPoint>, override val size: Int) : AbstractList<GeoPoint>() {
    override fun get(index: Int): GeoPoint {
        if (index < 0 || index >= size) throw IndexOutOfBoundsException("$index/$size")
        return backing[index]
    }
}

sealed interface MapCommand {
    data class FlyTo(val point: GeoPoint, val zoom: Float? = 16.5f) : MapCommand
    data class FitBounds(val points: List<GeoPoint>) : MapCommand
    data class FollowTrack(val point: GeoPoint, val zoom: Float, val tilt: Float = 38f, val bearing: Float = 0f) : MapCommand
    /** Animated cinematic move (SDK animateCamera with tilt + bearing). */
    data class Cinematic(val point: GeoPoint, val zoom: Float, val tilt: Float, val bearing: Float, val durationMs: Long) : MapCommand
    data object ResetTilt : MapCommand
    data class ShareText(val text: String) : MapCommand
    data class ShareImage(val uri: Uri) : MapCommand
    data class OpenPlace(val placeId: String) : MapCommand
}

/** A shop card that pops up on the map as the replay passes a stop. */
data class StopPop(val index: Int, val stop: com.mapledger.app.data.ReplayStop, val nonce: Long = System.nanoTime())

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    companion object {
        /** Fallback when location is denied/unavailable: 上海人民广场 (GCJ-02). */
        val DEFAULT_CITY = GeoPoint(31.2304, 121.4737)
        private const val K_PRIMARY_REPAIR = "primary_currency_repair_v1"
    }

    private val db = LedgerDb.get(app)
    private val dao = db.dao()
    private val search: PlaceSearch = AmapPlaceSearch(app)
    private val location: LocationProvider = AmapLocationProvider(app)
    private val settingsRepo = SettingsRepository.get(app)
    val fxStore = FxRateStore(app)

    val settings: StateFlow<AppSettings> = settingsRepo.settings

    // ---- Weather ambience (easter egg) ----
    private val weatherService = WeatherService()
    private val _weather = MutableStateFlow<WeatherNow?>(null)
    val weather: StateFlow<WeatherNow?> = _weather.asStateFlow()
    private val _weatherPreview = MutableStateFlow(WeatherPreview.LIVE)
    val weatherPreview: StateFlow<WeatherPreview> = _weatherPreview.asStateFlow()
    private var weatherAt: GeoPoint? = null
    private var weatherJob: Job? = null

    fun setWeatherPreview(p: WeatherPreview) { _weatherPreview.value = p }

    /** Refresh at most every 30 minutes, or when the user moved > 20 km. */
    fun refreshWeather(point: GeoPoint, force: Boolean = false) {
        if (!settings.value.weatherAmbience) return
        val last = _weather.value
        val fresh = last != null && System.currentTimeMillis() - last.fetchedAt < 30 * 60_000L
        val near = weatherAt?.let { it.distanceTo(point) < 20_000 } == true
        if (!force && fresh && near) return
        if (weatherJob?.isActive == true) return
        weatherJob = viewModelScope.launch {
            weatherService.fetch(point.lat, point.lng)?.let {
                _weather.value = it
                weatherAt = point
            }
        }
    }

    private val _dateFilter = MutableStateFlow<DateFilter>(currentBillingMonth(settings.value.billingStartDay))
    /** The billing month that was "current" when we last checked; only that filter auto-rolls into the new month. */
    private var lastAutoMonth: DateFilter.BillingMonth = _dateFilter.value as DateFilter.BillingMonth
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

    /** Replay trail drawn so far; updated per animation frame separately from [story]. */
    private val _trail = MutableStateFlow<List<GeoPoint>>(emptyList())
    val storyTrail: StateFlow<List<GeoPoint>> = _trail.asStateFlow()

    /** Moving walker/vehicle marker; updated per animation frame separately from [story]. */
    private val _mover = MutableStateFlow<MoverState?>(null)
    val storyMover: StateFlow<MoverState?> = _mover.asStateFlow()
    private var walkTick = 0

    private var currentCity: String = ""
    private var searchJob: Job? = null
    private var keywordJob: Job? = null
    private var replayJob: Job? = null

    /** Cinematic replay (bearing-following camera, stop pops, poster morph); set by the UI from the motion policy. */
    @Volatile var cinematic: Boolean = false
    private val _stopPops = MutableSharedFlow<StopPop>(extraBufferCapacity = 8)
    val stopPops: SharedFlow<StopPop> = _stopPops
    private val _posterMorph = MutableSharedFlow<FootprintReport>(extraBufferCapacity = 1)
    /** Emitted when a cinematic replay finishes on its own: the UI morphs the route into the poster. */
    val posterMorph: SharedFlow<FootprintReport> = _posterMorph
    private var camBearing = 0f

    /** Compass bearing (degrees clockwise from north) from [a] to [b]. */
    private fun bearingOf(a: GeoPoint, b: GeoPoint): Float {
        val dLat = b.lat - a.lat
        val dLng = (b.lng - a.lng) * kotlin.math.cos(Math.toRadians(a.lat))
        if (kotlin.math.abs(dLat) < 1e-9 && kotlin.math.abs(dLng) < 1e-9) return camBearing
        return ((Math.toDegrees(kotlin.math.atan2(dLng, dLat)) + 360.0) % 360.0).toFloat()
    }

    /** Low-pass the camera bearing along the shortest arc so the camera swings smoothly. */
    private fun steerBearing(target: Float, k: Float = 0.08f): Float {
        var d = (target - camBearing) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        camBearing = (camBearing + d * k + 360f) % 360f
        return camBearing
    }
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
        viewModelScope.launch {
            val prefs = app.getSharedPreferences("mapledger_maintenance", 0)
            if (!prefs.getBoolean(K_PRIMARY_REPAIR, false)) {
                db.withTransaction {
                    val fixed = CurrencyRebase.repairPrimaryRows(dao.allExpensesOnce(), settings.value.primaryCurrency)
                    if (fixed.isNotEmpty()) dao.updateAll(fixed)
                    Log.i("MapLedger", "primary currency repair fixed ${fixed.size}")
                }
                prefs.edit().putBoolean(K_PRIMARY_REPAIR, true).apply()
            }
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
        val oldPrimary = settings.value.primaryCurrency
        settingsRepo.update(transform)
        val newStart = settingsRepo.settings.value.billingStartDay
        if (oldStart != newStart && _dateFilter.value is DateFilter.BillingMonth) {
            _dateFilter.value = currentBillingMonth(newStart)
        }
        val newPrimary = settingsRepo.settings.value.primaryCurrency
        if (!oldPrimary.equals(newPrimary, ignoreCase = true)) rebaseCurrency(oldPrimary, newPrimary)
    }

    /** Re-derives every record's primary-currency amount from its original amount when the primary currency changes. */
    private fun rebaseCurrency(oldPrimary: String, newPrimary: String) {
        viewModelScope.launch {
            db.withTransaction {
                val changed = CurrencyRebase.rebase(dao.allExpensesOnce(), oldPrimary, newPrimary, fxStore.ratesSnapshot())
                if (changed.isNotEmpty()) dao.updateAll(changed)
                Log.i("MapLedger", "currency rebase $oldPrimary->$newPrimary updated ${changed.size}")
            }
            WidgetUpdater.refresh(getApplication())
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
                else "custom:$resolvedName@" + String.format(Locale.US, "%.5f,%.5f", place.point.lat, place.point.lng)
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
                _saved.tryEmit(SavedEvent(resolvedId, firstAmount, category, System.nanoTime(), place.isOnline || !effectiveHasCoord, place.point, resolvedName))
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
                _saved.tryEmit(SavedEvent(resolvedId, primaryAmount, category, System.nanoTime(), place.isOnline || !effectiveHasCoord, place.point, resolvedName))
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
            _saved.tryEmit(SavedEvent(existing.placeId, primaryAmount, category, System.nanoTime(), existing.isOnline || !existing.hasCoord, GeoPoint(existing.lat, existing.lng), existing.placeName, isEdit = true))
        }
    }

    suspend fun loadInstallmentGroup(groupId: String): List<Expense> =
        if (groupId.isBlank()) emptyList() else dao.expensesByInstallmentGroup(groupId)

    /** Applies an installment edit atomically, so a killed process can't leave a half-edited group. */
    private suspend fun applyEdit(edit: GroupEdit) {
        if (edit.updates.isEmpty() && edit.deleteIds.isEmpty() && edit.inserts.isEmpty()) return
        db.withTransaction {
            if (edit.updates.isNotEmpty()) dao.updateAll(edit.updates)
            if (edit.deleteIds.isNotEmpty()) dao.deleteByIds(edit.deleteIds)
            if (edit.inserts.isNotEmpty()) dao.insertAll(edit.inserts)
        }
    }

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
            applyEdit(
                InstallmentEdits.changeAmount(
                    group, target, newPerPeriodOriginalCents, applyToRemaining, primaryCur, System.currentTimeMillis(),
                )
            )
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
        if (groupId.isBlank() || perPeriodOriginalCents <= 0L) return
        viewModelScope.launch {
            val existing = dao.expensesByInstallmentGroup(groupId)
            val primaryCur = CurrencyCatalog.normalize(settings.value.primaryCurrency)
            applyEdit(
                InstallmentEdits.resize(
                    existing, newTotal, perPeriodOriginalCents, primaryCur, System.currentTimeMillis(),
                    InstallmentEngine::addMonths,
                )
            )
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
            applyEdit(InstallmentEdits.settle(dao.expensesByInstallmentGroup(groupId), fromIndex))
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

    /** Builds the export and writes it to [uri] off the main thread. */
    suspend fun writeExport(uri: Uri, json: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val rows = dao.allExpensesOnce().sortedByDescending { it.createdAt }
            val text = if (json) LedgerExporter.exportToJson(rows) else LedgerExporter.exportToCsv(rows)
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use { os ->
                os.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("no output stream")
            true
        }.onFailure { Log.w("MapLedger", "export failed: ${it.javaClass.simpleName}") }.getOrDefault(false)
    }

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
            highlightedPlaceIds = report.stops.map { it.placeId }.toSet(),
            replay = if (report.stops.isNotEmpty()) {
                ReplayState(report.stops, currentIndex = 0, playing = canAutoPlay, showHud = canAutoPlay)
            } else null,
            revealTrigger = _story.value.revealTrigger + 1,
        )
        _trail.value = if (canAutoPlay && pts.isNotEmpty()) listOf(pts.first()) else pts
        _mover.value = if (canAutoPlay) report.stops.firstOrNull()?.point?.let { MoverState(it) } else null

        if (canAutoPlay) {
            startReplayLoop()
        } else if (pts.isNotEmpty()) {
            _mapCommands.tryEmit(MapCommand.FitBounds(pts))
        }
    }

    fun closeStory() {
        stopReplayLoop()
        _story.update { it.copy(active = false) }
        _mover.value = null
        _trail.value = emptyList()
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
            )
        }
        _trail.value = _story.value.replay?.stops?.map { it.point } ?: _story.value.routePoints
        _mover.value = null
        _mapCommands.tryEmit(MapCommand.ResetTilt)
        if (pts.isNotEmpty()) _mapCommands.tryEmit(MapCommand.FitBounds(pts))
    }

    fun openPlaceFromStory(placeId: String) {
        _mapCommands.tryEmit(MapCommand.OpenPlace(placeId))
    }

    private var posterJob: Job? = null

    /** Renders the 1080×1480 poster + PNG encode on a background thread, then hands the Uri to the UI. */
    fun shareStoryPoster(context: Context) {
        val report = _story.value.report ?: return
        if (posterJob?.isActive == true) return
        val appCtx = context.applicationContext
        val avatar = settings.value.walkerAvatar
        posterJob = viewModelScope.launch {
            val uri = withContext(Dispatchers.Default) { renderPersonaPosterPng(appCtx, report, avatar) }
            if (uri != null) _mapCommands.tryEmit(MapCommand.ShareImage(uri))
            else _mapCommands.tryEmit(MapCommand.ShareText(report.shareTextFallback))
        }
    }

    /** Called when the app returns to the foreground: roll the "本月" filter over and refresh widgets. */
    fun onAppResumed(nowMs: Long = System.currentTimeMillis()) {
        val start = settings.value.billingStartDay
        val current = currentBillingMonth(start, nowMs)
        val shown = _dateFilter.value
        if (shown is DateFilter.BillingMonth && shown == lastAutoMonth && shown != current) {
            _dateFilter.value = current
        }
        lastAutoMonth = current
        WidgetUpdater.refresh(getApplication())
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

    /** Replay timings honour the system animator duration scale (0 → treated as 1; motion is off then anyway). */
    private fun animScaled(ms: Long): Long =
        (ms * runCatching {
            android.provider.Settings.Global.getFloat(
                getApplication<Application>().contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
            )
        }.getOrDefault(1f).let { if (it <= 0f) 1f else it }).toLong()

    private fun startReplayLoop() {
        val rs = _story.value.replay ?: return
        if (rs.stops.isEmpty()) return
        replayJob?.cancel()

        val stops = rs.stops
        val startIdx = if (rs.currentIndex >= stops.lastIndex && stops.size > 1) 0 else rs.currentIndex

        replayJob = viewModelScope.launch {
            val drawnTrail = stops.take(startIdx + 1)
                .flatMap { st -> st.destPoint?.let { listOf(st.point, it) } ?: listOf(st.point) }
                .toCollection(ArrayList())
            val cine = cinematic
            camBearing = if (cine && stops.size > startIdx + 1) bearingOf(stops[startIdx].point, stops[startIdx + 1].point) else 0f
            if (cine) {
                // Establishing shot: swoop down from high above onto the first stop.
                _mapCommands.tryEmit(MapCommand.Cinematic(stops[startIdx].point, 13.5f, 20f, camBearing - 40f, animScaled(10))) 
                delay(animScaled(60))
                _mapCommands.tryEmit(MapCommand.Cinematic(stops[startIdx].point, 16.6f, 55f, camBearing, animScaled(1400))) 
                _stopPops.tryEmit(StopPop(startIdx, stops[startIdx]))
                delay(animScaled(1500))
            } else {
                _mapCommands.tryEmit(MapCommand.FollowTrack(stops[startIdx].point, 16.0f, tilt = 38f))
                delay(animScaled(1000))
            }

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
                    _story.update { st ->
                        val curRs = st.replay ?: return@update st
                        st.copy(replay = curRs.copy(currentIndex = idx - 1, playing = true, showHud = true))
                    }
                    for (step in 1..steps) {
                        val t = easeInOutCubic(step.toFloat() / steps).toDouble()
                        val u = 1.0 - t
                        val pt = GeoPoint(
                            u * u * prev.lat + 2 * u * t * ctrlLat + t * t * stop.point.lat,
                            u * u * prev.lng + 2 * u * t * ctrlLng + t * t * stop.point.lng,
                        )
                        val prevPt = drawnTrail.lastOrNull() ?: prev
                        drawnTrail.add(pt)
                        if (cine) {
                            val b = steerBearing(bearingOf(prevPt, pt))
                            _mapCommands.tryEmit(MapCommand.FollowTrack(pt, legZoom + 0.5f, tilt = 52f, bearing = b))
                        } else {
                            _mapCommands.tryEmit(MapCommand.FollowTrack(pt, legZoom, tilt = 40f))
                        }
                        // Per-frame updates go to the dedicated trail/mover flows only (no full StoryUiState copy,
                        // no copy of the whole trail): the map collects them without recomposing the screen.
                        _trail.value = TrailView(drawnTrail, drawnTrail.size)
                        if (step % 3 == 0) walkTick++
                        _mover.value = MoverState(pt, null, facingRight, 0f, 0.5f, walkTick)
                        delay(animScaled(34))
                    }
                }

                _story.update { st ->
                    val curRs = st.replay ?: return@update st
                    st.copy(
                        replay = curRs.copy(currentIndex = idx, playing = true, showHud = true),
                        highlightedPlaceIds = setOf(stop.placeId),
                    )
                }
                _trail.value = TrailView(drawnTrail, drawnTrail.size)
                _mover.value = MoverState(stop.point, tm, _mover.value?.facingRight ?: true, 0f, 0.5f, walkTick)
                if (cine && idx > startIdx) _stopPops.tryEmit(StopPop(idx, stop))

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
                        if (cine) {
                            val b = steerBearing(bearingOf(drawnTrail[drawnTrail.size - 2], pt), 0.05f)
                            _mapCommands.tryEmit(MapCommand.FollowTrack(pt, transitZoom, tilt = 45f, bearing = b))
                        } else {
                            _mapCommands.tryEmit(MapCommand.FollowTrack(pt, transitZoom, tilt = 32f))
                        }
                        _trail.value = TrailView(drawnTrail, drawnTrail.size)
                        _mover.value = MoverState(pt, tm, true, angle, eased, walkTick)
                        delay(animScaled(36))
                    }
                    delay(animScaled(950))
                } else if (cine) {
                    // Arrival beat: slow orbit around the shop while its card pops.
                    _mapCommands.tryEmit(MapCommand.Cinematic(stop.point, 17.2f, 58f, camBearing + 28f, animScaled(1100))) 
                    camBearing = (camBearing + 28f) % 360f
                    delay(animScaled(1250))
                } else {
                    _mapCommands.tryEmit(MapCommand.FollowTrack(stop.point, 16.0f, tilt = 36f))
                    delay(animScaled(1150))
                }
            }

            val allPts = stops.flatMap { st -> st.destPoint?.let { listOf(st.point, it) } ?: listOf(st.point) }
            if (allPts.isNotEmpty()) {
                _mapCommands.tryEmit(MapCommand.ResetTilt)
                _mapCommands.tryEmit(MapCommand.FitBounds(allPts))
                delay(animScaled(1100))
            }

            _story.update { st ->
                val curRs = st.replay ?: return@update st
                st.copy(
                    replay = curRs.copy(playing = false),
                    revealTrigger = st.revealTrigger + 1,
                )
            }
            _trail.value = drawnTrail.toList().ifEmpty { stops.map { it.point } }
            _mover.value = null
            if (cine) _story.value.report?.let { _posterMorph.tryEmit(it) }
        }
    }

    private fun stopReplayLoop() {
        replayJob?.cancel()
        replayJob = null
        _story.update { st ->
            st.replay?.let { st.copy(replay = it.copy(playing = false)) } ?: st
        }
        _mover.value = null
    }

    private fun jumpToReplayStop(index: Int) {
        val cur = _story.value.replay ?: return
        if (cur.stops.isEmpty()) return
        val safeIdx = index.coerceIn(cur.stops.indices)
        val stop = cur.stops[safeIdx]
        _story.update {
            it.copy(
                replay = cur.copy(currentIndex = safeIdx, playing = false, showHud = true),
                highlightedPlaceIds = setOf(stop.placeId),
            )
        }
        _trail.value = cur.stops.take(safeIdx + 1).map { s -> s.point }
        _mover.value = null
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
