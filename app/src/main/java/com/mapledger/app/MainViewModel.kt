package com.mapledger.app

import android.app.Application
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mapledger.app.a2ui.*
import com.mapledger.app.data.*
import com.mapledger.app.map.LocationProvider
import com.mapledger.app.map.amap.AmapLocationProvider
import com.mapledger.app.place.AmapPlaceSearch
import com.mapledger.app.place.GeoPoint
import com.mapledger.app.place.Place
import com.mapledger.app.place.PlaceSearch
import com.mapledger.app.place.PlaceSearchException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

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
data class SavedEvent(val placeId: String, val amountCents: Long, val category: Category, val nonce: Long)

@Immutable
data class StoryUiState(
    val active: Boolean = false,
    val sampleMode: Boolean = false,
    val loading: Boolean = false,
    val loadingElapsedMs: Long = 0L,
    val lastLoadMs: Long? = null,
    val fromCache: Boolean = false,
    val error: String? = null,
    val surface: A2uiSurfaceState? = null,
    val routePoints: List<GeoPoint> = emptyList(),
    val animatedRoutePoints: List<GeoPoint> = emptyList(),
    val movingPoint: GeoPoint? = null,
    val highlightedPlaceIds: Set<String> = emptySet(),
    val replay: ReplayState? = null,
    val isRemote: Boolean = false,
)

sealed interface MapCommand {
    data class FlyTo(val point: GeoPoint, val zoom: Float? = 16.5f) : MapCommand
    data class FitBounds(val points: List<GeoPoint>) : MapCommand
    data class ShareText(val text: String) : MapCommand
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
    private val a2uiClient = AmapA2uiBridge.client
    private val a2uiCache = A2uiCache(app)

    val settings: StateFlow<AppSettings> = settingsRepo.settings

    private val _dateFilter = MutableStateFlow<DateFilter>(currentBillingMonth(settings.value.billingStartDay))
    val dateFilter: StateFlow<DateFilter> = _dateFilter.asStateFlow()

    private val periodBounds = combine(
        _dateFilter,
        settings.map { it.billingStartDay }.distinctUntilChanged(),
    ) { filter, startDay -> filter.bounds(startDay) }

    val allExpenses = dao.expenses().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val allSummaries = dao.placeSummaries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
    private var storyJob: Job? = null
    private var tickerJob: Job? = null
    private var replayJob: Job? = null
    private var lastSearch: GeoPoint? = null
    private var lastRadius: Int = settings.value.searchRadiusM
    private var cachedFingerprint: String? = null

    init {
        viewModelScope.launch {
            settings.map { it.searchRadiusM }.distinctUntilChanged().drop(1).collect { newRadius ->
                lastRadius = newRadius
                lastSearch?.let { searchAround(it, force = true) }
            }
        }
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

    /** Returns the location to center on (real fix, or default city). */
    suspend fun locate(hasPermission: Boolean): GeoPoint {
        if (!hasPermission) return DEFAULT_CITY
        _locating.value = true
        val res = location.currentWithCity() ?: run {
            Log.w("MapLedger", "locate timed out, retrying once")
            location.currentWithCity()
        }
        Log.i("MapLedger", "locate -> ${res?.point ?: "fallback"} city=${res?.city.orEmpty()}")
        _locating.value = false
        if (res != null) {
            _myLocation.value = res.point
            if (res.city.isNotBlank()) currentCity = res.city
        }
        return res?.point ?: DEFAULT_CITY
    }

    fun searchAround(center: GeoPoint, force: Boolean = false) {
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
                catch (t: kotlinx.coroutines.TimeoutCancellationException) {
                    Log.w("MapLedger", "nearby timeout, retrying once"); search.nearby(center, radius)
                } catch (e: PlaceSearchException) {
                    if (e.code !in 1800..1902) throw e
                    Log.w("MapLedger", "nearby io error ${e.code}, retrying once"); delay(800); search.nearby(center, radius)
                }
            }
                .onSuccess { list ->
                    Log.i("MapLedger", "nearby ${list.size} @ $center (r=$radius)")
                    _nearby.value = NearbyState(false, list, null, center)
                }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    Log.w("MapLedger", "nearby failed: $e")
                    _nearby.value = NearbyState(false, emptyList(), formatSearchError(e), center)
                }
        }
    }

    fun updateSearchQuery(query: String, anchorCenter: GeoPoint? = lastSearch) {
        _searchState.update { it.copy(query = query, error = null) }
        keywordJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _searchState.value = SearchState()
            return
        }
        keywordJob = viewModelScope.launch {
            delay(350)
            _searchState.update { it.copy(loading = true, error = null) }
            val biasPoint = _myLocation.value ?: anchorCenter ?: DEFAULT_CITY
            runCatching {
                search.searchKeyword(trimmed, biasPoint, currentCity)
            }
                .onSuccess { list ->
                    _searchState.update { it.copy(loading = false, results = list, error = null) }
                }
                .onFailure { e ->
                    if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    _searchState.update { it.copy(loading = false, results = emptyList(), error = formatSearchError(e)) }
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

    suspend fun describe(point: GeoPoint): Place {
        val p = search.describe(point)
        if (p.name != "地图上的位置") return p
        val near = _nearby.value.places.minByOrNull { it.point.distanceTo(point) }
            ?.takeIf { it.point.distanceTo(point) < 150 }
        return if (near != null) p.copy(name = "${near.name}附近") else p
    }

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
    ) {
        viewModelScope.launch {
            if (category != place.category || overrides.value.containsKey(place.id)) {
                dao.upsertOverride(PlaceOverride(place.id, category.name))
            }
            dao.insert(
                Expense(
                    amountCents = amountCents,
                    category = category.name,
                    placeId = place.id,
                    placeName = place.name,
                    placeType = place.typeName,
                    lat = place.point.lat,
                    lng = place.point.lng,
                    createdAt = createdAt,
                    note = note.trim(),
                )
            )
            _saved.tryEmit(SavedEvent(place.id, amountCents, category, System.nanoTime()))
        }
    }

    fun delete(e: Expense) = viewModelScope.launch { dao.delete(e); Log.i("MapLedger", "deleted expense ${e.id}") }

    fun restore(e: Expense) = viewModelScope.launch { dao.insert(e); Log.i("MapLedger", "restored expense ${e.id}") }

    fun expensesAt(placeId: String) = dao.expensesAt(placeId)

    fun clearOverrides() = viewModelScope.launch { dao.clearOverrides() }

    fun clearAllExpenses() = viewModelScope.launch {
        dao.clearExpenses()
        a2uiCache.clear()
        cachedFingerprint = null
    }

    fun exportCsv(): String = LedgerExporter.exportToCsv(allExpenses.value)

    fun exportJson(): String = LedgerExporter.exportToJson(allExpenses.value)

    // ---- Unified Cached A2UI Report + Animated Trajectory ----

    fun openStory(forceRefresh: Boolean = false, sampleMode: Boolean = false) {
        storyJob?.cancel()
        tickerJob?.cancel()
        stopReplayLoop()

        val s = settings.value
        val activeExpenses = if (sampleMode && allExpenses.value.isEmpty()) LocalA2uiDemoGenerator.sampleWalkExpenses() else allExpenses.value
        val activeSummaries = if (sampleMode && allSummaries.value.isEmpty()) LocalA2uiDemoGenerator.sampleWalkSummaries(activeExpenses) else allSummaries.value
        val fp = computeLedgerFingerprint(
            expenses = activeExpenses,
            mode = s.a2uiMode,
            endpointUrl = s.agentEndpointUrl,
            shareNotes = s.agentShareNotes,
            sampleMode = sampleMode,
        )

        if (!forceRefresh) {
            // 1. In-memory cache hit
            val curSurface = _story.value.surface
            if (curSurface != null && cachedFingerprint == fp) {
                val stops = buildReplayStops(activeExpenses, s.agentShareNotes)
                val routePts = stops.map { it.point }
                _story.update {
                    it.copy(
                        active = true,
                        sampleMode = sampleMode,
                        loading = false,
                        fromCache = true,
                        movingPoint = null,
                        routePoints = routePts,
                        animatedRoutePoints = routePts,
                        replay = if (stops.isNotEmpty()) ReplayState(stops, 0, false) else null,
                    )
                }
                if (routePts.isNotEmpty()) _mapCommands.tryEmit(MapCommand.FitBounds(routePts))
                return
            }
            // 2. Persistent disk cache hit
            val diskHit = a2uiCache.get(fp)
            if (diskHit != null) {
                var surfaces = emptyMap<String, A2uiSurfaceState>()
                diskHit.rawLines.mapNotNull(A2uiParser::parseLine).forEach { msg ->
                    surfaces = A2uiParser.applyMessage(surfaces, msg)
                }
                val surf = surfaces.values.lastOrNull()
                if (surf != null) {
                    cachedFingerprint = fp
                    val stops = buildReplayStops(activeExpenses, s.agentShareNotes)
                    val routePts = stops.map { it.point }
                    _story.value = StoryUiState(
                        active = true,
                        sampleMode = sampleMode,
                        loading = false,
                        loadingElapsedMs = 0L,
                        lastLoadMs = diskHit.elapsedMs,
                        fromCache = true,
                        surface = surf,
                        routePoints = routePts,
                        animatedRoutePoints = routePts,
                        movingPoint = null,
                        highlightedPlaceIds = stops.map { it.placeId }.toSet(),
                        replay = if (stops.isNotEmpty()) ReplayState(stops, 0, false) else null,
                        isRemote = diskHit.isRemote,
                    )
                    if (routePts.isNotEmpty()) _mapCommands.tryEmit(MapCommand.FitBounds(routePts))
                    return
                }
            }
        }

        val useRemote = s.a2uiMode == A2uiMode.REMOTE_AGENT && s.agentEndpointUrl.isNotBlank() && activeExpenses.isNotEmpty()
        val t0 = System.currentTimeMillis()
        _story.update {
            it.copy(
                active = true,
                sampleMode = sampleMode,
                loading = true,
                loadingElapsedMs = 0L,
                fromCache = false,
                error = null,
                isRemote = useRemote,
                movingPoint = null,
                animatedRoutePoints = emptyList(),
                routePoints = emptyList(),
            )
        }

        tickerJob = viewModelScope.launch {
            while (true) {
                delay(100)
                _story.update { st -> if (st.loading) st.copy(loadingElapsedMs = System.currentTimeMillis() - t0) else st }
            }
        }

        storyJob = viewModelScope.launch {
            var rawLines: List<String>
            var remoteUsed = false
            if (useRemote) {
                val req = AgentRequestContext(
                    prompt = "unified_report",
                    action = A2uiAction("story.unified"),
                    surfaceId = "story_unified",
                    expenses = activeExpenses,
                    summaries = activeSummaries,
                    center = lastSearch ?: _myLocation.value ?: DEFAULT_CITY,
                    includeNotes = s.agentShareNotes,
                )
                val remoteResult = runCatching {
                    a2uiClient.fetchRemoteRawLines(s.agentEndpointUrl, s.agentAuthToken, req)
                }.getOrNull()?.takeIf { it.isNotEmpty() }

                if (remoteResult != null) {
                    rawLines = remoteResult
                    remoteUsed = true
                } else {
                    rawLines = LocalA2uiDemoGenerator.generateUnified(
                        expenses = activeExpenses,
                        summaries = activeSummaries,
                        includeNotes = s.agentShareNotes,
                        useSampleWalk = sampleMode,
                    ).rawLines
                }
            } else {
                rawLines = LocalA2uiDemoGenerator.generateUnified(
                    expenses = activeExpenses,
                    summaries = activeSummaries,
                    includeNotes = s.agentShareNotes,
                    useSampleWalk = sampleMode,
                ).rawLines
            }

            tickerJob?.cancel()
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)

            var surfaces = emptyMap<String, A2uiSurfaceState>()
            rawLines.mapNotNull(A2uiParser::parseLine).forEach { msg ->
                surfaces = A2uiParser.applyMessage(surfaces, msg)
            }
            val surf = surfaces.values.lastOrNull()
            val stops = buildReplayStops(activeExpenses, s.agentShareNotes)
            val routePts = stops.map { it.point }

            if (activeExpenses.isNotEmpty() && surf != null) {
                a2uiCache.put(CachedA2uiEntry(fp, rawLines, elapsed, remoteUsed, System.currentTimeMillis()))
                cachedFingerprint = fp
            }

            _story.value = StoryUiState(
                active = true,
                sampleMode = sampleMode,
                loading = false,
                loadingElapsedMs = elapsed,
                lastLoadMs = elapsed,
                fromCache = false,
                surface = surf,
                routePoints = routePts,
                animatedRoutePoints = routePts,
                movingPoint = null,
                highlightedPlaceIds = stops.map { it.placeId }.toSet(),
                replay = if (stops.isNotEmpty()) ReplayState(stops, 0, false) else null,
                isRemote = remoteUsed,
            )

            if (stops.size >= 2) {
                delay(280)
                startReplayLoop()
            } else if (routePts.isNotEmpty()) {
                _mapCommands.tryEmit(MapCommand.FitBounds(routePts))
            }
        }
    }

    fun refreshStory() {
        openStory(forceRefresh = true, sampleMode = _story.value.sampleMode)
    }

    fun closeStory() {
        storyJob?.cancel()
        tickerJob?.cancel()
        stopReplayLoop()
        _story.update {
            it.copy(
                active = false,
                loading = false,
                movingPoint = null,
            )
        }
    }

    fun handleA2uiAction(action: A2uiAction) {
        when (action.name) {
            "map.close_story" -> closeStory()
            "demo.seed_preview" -> openStory(forceRefresh = false, sampleMode = true)
            "map.flyTo" -> {
                val lat = (action.context["lat"] as? Number)?.toDouble()
                val lng = (action.context["lng"] as? Number)?.toDouble()
                val zoom = (action.context["zoom"] as? Number)?.toFloat() ?: 16.5f
                val placeId = action.context["placeId"] as? String
                if (lat != null && lng != null) {
                    _mapCommands.tryEmit(MapCommand.FlyTo(GeoPoint(lat, lng), zoom))
                }
                if (!placeId.isNullOrBlank()) {
                    _story.update { it.copy(highlightedPlaceIds = setOf(placeId)) }
                }
            }
            "map.fitRoute" -> {
                stopReplayLoop()
                val stopsPts = _story.value.replay?.stops?.map { it.point }.orEmpty()
                val pts = stopsPts.ifEmpty { _story.value.routePoints }
                _story.update { it.copy(animatedRoutePoints = pts, movingPoint = null) }
                if (pts.isNotEmpty()) _mapCommands.tryEmit(MapCommand.FitBounds(pts))
            }
            "replay.play" -> startReplayLoop()
            "replay.pause" -> stopReplayLoop()
            "replay.restart" -> {
                stopReplayLoop()
                _story.update { st -> st.replay?.let { st.copy(replay = it.copy(currentIndex = 0, segmentProgress = 1f)) } ?: st }
                startReplayLoop()
            }
            "replay.step" -> {
                stopReplayLoop()
                val delta = (action.context["delta"] as? Number)?.toInt() ?: 1
                val cur = _story.value.replay ?: return
                if (cur.stops.isEmpty()) return
                val nextIdx = (cur.currentIndex + delta).mod(cur.stops.size)
                jumpToReplayStop(nextIdx)
            }
            "replay.jumpTo" -> {
                stopReplayLoop()
                val idx = (action.context["index"] as? Number)?.toInt() ?: 0
                jumpToReplayStop(idx)
            }
            "ledger.openPlace" -> {
                val pid = action.context["placeId"] as? String ?: return
                _mapCommands.tryEmit(MapCommand.OpenPlace(pid))
            }
            "share.text" -> {
                val text = action.context["text"] as? String ?: return
                _mapCommands.tryEmit(MapCommand.ShareText(text))
            }
        }
    }

    private fun startReplayLoop() {
        val rs = _story.value.replay ?: return
        if (rs.stops.isEmpty()) return
        replayJob?.cancel()

        val stops = rs.stops
        val startIdx = if (rs.currentIndex >= stops.lastIndex) 0 else rs.currentIndex

        replayJob = viewModelScope.launch {
            val firstStop = stops[startIdx]
            _story.update {
                it.copy(
                    replay = rs.copy(currentIndex = startIdx, playing = true, segmentProgress = 1f),
                    animatedRoutePoints = stops.take(startIdx + 1).map { s -> s.point },
                    movingPoint = firstStop.point,
                    highlightedPlaceIds = setOf(firstStop.placeId),
                )
            }
            _mapCommands.tryEmit(MapCommand.FlyTo(firstStop.point, 16.0f))
            delay(1700)

            for (leg in (startIdx + 1)..stops.lastIndex) {
                val prevPt = stops[leg - 1].point
                val nextStop = stops[leg]
                val nextPt = nextStop.point
                val steps = 20
                for (step in 1..steps) {
                    val linear = step.toFloat() / steps
                    val eased = linear * linear * (3f - 2f * linear)
                    val curPt = GeoPoint(
                        prevPt.lat + (nextPt.lat - prevPt.lat) * eased,
                        prevPt.lng + (nextPt.lng - prevPt.lng) * eased,
                    )
                    _story.update { st ->
                        val curReplay = st.replay ?: return@update st
                        st.copy(
                            replay = curReplay.copy(currentIndex = leg - 1, playing = true, segmentProgress = eased),
                            animatedRoutePoints = stops.take(leg).map { s -> s.point } + curPt,
                            movingPoint = curPt,
                        )
                    }
                    delay(50)
                }

                _story.update { st ->
                    val curReplay = st.replay ?: return@update st
                    st.copy(
                        replay = curReplay.copy(currentIndex = leg, playing = true, segmentProgress = 1f),
                        animatedRoutePoints = stops.take(leg + 1).map { s -> s.point },
                        movingPoint = nextPt,
                        highlightedPlaceIds = setOf(nextStop.placeId),
                    )
                }
                _mapCommands.tryEmit(MapCommand.FlyTo(nextPt, 16.2f))
                delay(2100)
            }

            _story.update { st ->
                val curReplay = st.replay ?: return@update st
                st.copy(
                    replay = curReplay.copy(playing = false, segmentProgress = 1f),
                    animatedRoutePoints = stops.map { s -> s.point },
                    movingPoint = null,
                )
            }
        }
    }

    private fun stopReplayLoop() {
        replayJob?.cancel()
        replayJob = null
        _story.update { st ->
            st.replay?.let { st.copy(replay = it.copy(playing = false), movingPoint = null) } ?: st.copy(movingPoint = null)
        }
    }

    private fun jumpToReplayStop(index: Int) {
        val cur = _story.value.replay ?: return
        if (cur.stops.isEmpty()) return
        val safeIdx = index.coerceIn(cur.stops.indices)
        val stop = cur.stops[safeIdx]
        _story.update {
            it.copy(
                replay = cur.copy(currentIndex = safeIdx, playing = false, segmentProgress = 1f),
                animatedRoutePoints = cur.stops.take(safeIdx + 1).map { s -> s.point },
                movingPoint = null,
                highlightedPlaceIds = setOf(stop.placeId),
            )
        }
        _mapCommands.tryEmit(MapCommand.FlyTo(stop.point, 16.4f))
    }

    private fun buildReplayStops(list: List<Expense>, includeNotes: Boolean): List<ReplayStop> =
        list.sortedBy { it.createdAt }.takeLast(20).map { e ->
            ReplayStop(
                expenseId = e.id,
                placeId = e.placeId,
                placeName = e.placeName,
                category = Category.of(e.category),
                amountCents = e.amountCents,
                createdAt = e.createdAt,
                note = if (includeNotes) e.note else "",
                point = GeoPoint(e.lat, e.lng),
            )
        }
}

private object AmapA2uiBridge {
    val client = A2uiClient()
}
