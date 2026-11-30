package com.mapledger.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.mapledger.app.ui.motion.mapLens
import com.mapledger.app.ui.motion.WeatherAmbience
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mapledger.app.MainActivity
import com.mapledger.app.MainViewModel
import com.mapledger.app.MapCommand
import com.mapledger.app.SavedEvent
import com.mapledger.app.data.Category
import com.mapledger.app.data.CurrencyCatalog
import com.mapledger.app.data.Expense
import com.mapledger.app.data.MapStyleMode
import com.mapledger.app.data.OnlineChannels
import com.mapledger.app.data.ThemeMode
import com.mapledger.app.data.label
import com.mapledger.app.map.MapController
import com.mapledger.app.map.MapEvents
import com.mapledger.app.map.MapPin
import com.mapledger.app.map.MapProvider
import com.mapledger.app.map.TransitArc
import com.mapledger.app.map.amap.AmapMapProvider
import com.mapledger.app.place.GeoPoint
import com.mapledger.app.place.Place
import com.mapledger.app.ui.components.InstallmentManageDialog
import com.mapledger.app.ui.components.LocalHazeState
import com.mapledger.app.ui.components.OnlineChannelPickerDialog
import com.mapledger.app.ui.components.TransitTicketDialog
import com.mapledger.app.ui.components.formatMoney
import com.mapledger.app.data.fullTitle
import com.mapledger.app.ui.components.glassSurface
import com.mapledger.app.ui.screens.*
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val mapProvider: MapProvider = AmapMapProvider()

@Composable
fun AppRoot(
    vm: MainViewModel = viewModel(),
    initialQuickAction: String? = null,
    onConsumeQuickAction: () -> Unit = {},
) {
    val motionSettings by vm.settings.collectAsStateWithLifecycle()
    val reduced = com.mapledger.app.ui.motion.rememberSystemReducedMotion()
    val policy = com.mapledger.app.ui.motion.MotionPolicy(
        effectsEnabled = motionSettings.effectsEnabled,
        systemReduced = reduced,
        hapticsEnabled = motionSettings.hapticsEnabled,
    )
    CompositionLocalProvider(com.mapledger.app.ui.motion.LocalMotion provides policy) {
        com.mapledger.app.ui.motion.ProvideTilt(enabled = policy.blur) {
            AppRootContent(vm, initialQuickAction, onConsumeQuickAction)
        }
    }
}

@Composable
private fun AppRootContent(
    vm: MainViewModel,
    initialQuickAction: String?,
    onConsumeQuickAction: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Foreground return: roll "本月" into a new billing month if the app stayed open across midnight, refresh widgets.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) vm.onAppResumed() }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val palette = LocalPalette.current

    val settings by vm.settings.collectAsStateWithLifecycle()
    val dateFilter by vm.dateFilter.collectAsStateWithLifecycle()
    val nearby by vm.nearby.collectAsStateWithLifecycle()
    val searchState by vm.searchState.collectAsStateWithLifecycle()
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val allExpenses by vm.allExpenses.collectAsStateWithLifecycle()
    val summaries by vm.summaries.collectAsStateWithLifecycle()
    val allSummaries by vm.allSummaries.collectAsStateWithLifecycle()
    val monthTotal by vm.monthTotal.collectAsStateWithLifecycle()
    val locating by vm.locating.collectAsStateWithLifecycle()
    val myLocation by vm.myLocation.collectAsStateWithLifecycle()
    val story by vm.story.collectAsStateWithLifecycle()

    val systemDark = isSystemInDarkTheme()
    val darkMap = when (settings.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    var controller by remember { mutableStateOf<MapController?>(null) }
    var cameraMoving by remember { mutableStateOf(false) }
    var center by rememberSaveable(
        stateSaver = androidx.compose.runtime.saveable.Saver<GeoPoint, DoubleArray>(
            save = { doubleArrayOf(it.lat, it.lng) }, restore = { GeoPoint(it[0], it[1]) },
        )
    ) { mutableStateOf(MainViewModel.DEFAULT_CITY) }
    var located by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var suppressIdle by remember { mutableStateOf(false) }
    var pinBusy by remember { mutableStateOf(false) }
    var pinAnchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        if (located) c.animateTo(myLocation ?: center, 16.5f, 1L)
    }
    LaunchedEffect(controller, pinAnchor) {
        val c = controller; val a = pinAnchor
        if (c != null && a != null) c.setTargetAnchor(a.first, a.second)
    }

    var amountPlace by remember { mutableStateOf<Place?>(null) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var showOnlinePicker by remember { mutableStateOf(false) }
    var showTransitPicker by remember { mutableStateOf(false) }
    var showLedger by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<SavedEvent?>(null) }
    var deleted by remember { mutableStateOf<com.mapledger.app.data.Expense?>(null) }
    var undoGen by remember { mutableIntStateOf(0) }
    var managingInstallment by remember { mutableStateOf<Expense?>(null) }
    var managingGroup by remember { mutableStateOf<List<Expense>>(emptyList()) }
    LaunchedEffect(managingInstallment) {
        val target = managingInstallment
        val gid = target?.installmentGroupId ?: ""
        managingGroup = if (gid.isNotBlank()) vm.loadInstallmentGroup(gid) else emptyList()
    }
    LaunchedEffect(deleted) { if (deleted != null) { delay(6000); deleted = null } }

    LaunchedEffect(initialQuickAction) {
        when (initialQuickAction) {
            MainActivity.ACTION_QUICK_PIN -> {
                showLedger = false
                showSettings = false
                detailId = null
                editingExpense = null
                showOnlinePicker = false
                showTransitPicker = false
                val pt = myLocation ?: center
                // Consume first so a cancelled/recreated effect can't replay the shortcut.
                onConsumeQuickAction()
                pinBusy = true
                val place = try { vm.describe(pt) } finally { pinBusy = false }
                amountPlace = place
            }
            MainActivity.ACTION_QUICK_ONLINE -> {
                showLedger = false
                showSettings = false
                detailId = null
                editingExpense = null
                showTransitPicker = false
                amountPlace = null
                showOnlinePicker = true
                onConsumeQuickAction()
            }
        }
    }

    fun hasPerm() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locateAndSearch() {
        scope.launch {
            val granted = hasPerm()
            denied = !granted
            val pt = vm.locate(granted)
            located = true
            center = pt
            controller?.animateTo(pt, 16.5f, 600)
            vm.searchAround(pt, force = true)
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { locateAndSearch() }
    LaunchedEffect(Unit) {
        when {
            hasPerm() -> locateAndSearch()
            !located -> permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            else -> vm.searchAround(center)
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let {
            scope.launch {
                val ok = vm.writeExport(it, json = false)
                Toast.makeText(ctx, if (ok) "已导出 CSV 账单" else "导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            scope.launch {
                val ok = vm.writeExport(it, json = true)
                Toast.makeText(ctx, if (ok) "已导出 JSON 账单" else "导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val motion = com.mapledger.app.ui.motion.LocalMotion.current
    val motionNow by rememberUpdatedState(motion)
    val lens = remember { com.mapledger.app.ui.motion.MapLensState() }
    var ceremony by remember { mutableStateOf<SavedEvent?>(null) }
    var ledgerAnchor by remember { mutableStateOf<Offset?>(null) }
    var heldTotal by remember { mutableStateOf<Long?>(null) }
    var settledTotal by remember { mutableLongStateOf(monthTotal) }
    LaunchedEffect(monthTotal, heldTotal) { if (heldTotal == null) settledTotal = monthTotal }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var morph by remember { mutableStateOf<com.mapledger.app.ui.motion.LiquidMorphSpec?>(null) }
    val morphOrigins = remember { HashMap<String, Pair<Offset, Int>>() }
    var pinDetail by remember { mutableStateOf<String?>(null) }
    fun openDetailFromPin(placeId: String) {
        val s = allSummaries.firstOrNull { it.placeId == placeId }
        val origin = s?.let { controller?.screenPoint(GeoPoint(it.lat, it.lng)) }
        if (!motionNow.fx || s == null || origin == null || morph != null) { detailId = placeId; return }
        val color = Category.of(s.category).color
        morphOrigins[placeId] = origin to color.toArgb()
        controller?.setPinHidden(placeId, true)
        morph = com.mapledger.app.ui.motion.LiquidMorphSpec(placeId, origin, color, opening = true)
    }
    var report3d by remember { mutableStateOf<com.mapledger.app.ui.motion.Report3DData?>(null) }
    var building3d by remember { mutableStateOf(false) }
    fun open3D() {
        if (building3d) return
        building3d = true
        scope.launch {
            val sym = CurrencyCatalog.symbolFor(settings.primaryCurrency)
            val places = summaries.filter { it.hasCoord && !it.isOnline }
            val onlineCents = summaries.filter { it.isOnline }.sumOf { it.totalCents }
            var bmp: android.graphics.Bitmap? = null
            val bars = ArrayList<com.mapledger.app.ui.motion.Bar3D>()
            val ctl = controller
            val w = rootSize.width.toFloat().coerceAtLeast(1f)
            val h = rootSize.height.toFloat().coerceAtLeast(1f)
            if (places.isNotEmpty() && ctl != null) {
                suppressIdle = true
                ctl.resetTilt(0)
                ctl.fitBounds(places.map { GeoPoint(it.lat, it.lng) }, paddingPx = 180, durationMs = 250)
                delay(1300)
                bmp = kotlinx.coroutines.withTimeoutOrNull(2500) {
                    kotlinx.coroutines.suspendCancellableCoroutine { cont -> ctl.snapshot { b -> if (cont.isActive) cont.resume(b) { } } }
                }
                places.forEach { pl ->
                    val sp = ctl.screenPoint(GeoPoint(pl.lat, pl.lng)) ?: return@forEach
                    bars.add(
                        com.mapledger.app.ui.motion.Bar3D(
                            pl.placeId, pl.placeName, Category.of(pl.category).color, pl.totalCents, pl.visits,
                            (sp.x / w).coerceIn(0.03f, 0.97f), (sp.y / h).coerceIn(0.03f, 0.97f),
                        )
                    )
                }
            }
            val aspect = bmp?.let { it.height.toFloat() / it.width } ?: (h / w)
            report3d = com.mapledger.app.ui.motion.Report3DData(
                title = dateFilter.fullTitle(settings.billingStartDay) + " · 3D 足迹月报",
                totalText = sym + formatMoney(monthTotal),
                bars = bars,
                ground = bmp,
                aspect = aspect,
                onlineText = if (onlineCents > 0) "线上 $sym${formatMoney(onlineCents, true)}" else null,
            )
            building3d = false
        }
    }
    fun closeDetail() {
        val id = detailId
        val o = id?.let { morphOrigins[it] }
        val fromPin = id != null && id == pinDetail && !showLedger && !showSettings
        pinDetail = null
        if (!motionNow.fx || id == null || o == null || morph != null || !fromPin) { detailId = null; return }
        // Re-project in case the camera moved while the detail was open.
        val s = allSummaries.firstOrNull { it.placeId == id }
        val origin = s?.let { controller?.screenPoint(GeoPoint(it.lat, it.lng)) } ?: o.first
        controller?.setPinHidden(id, true)
        morph = com.mapledger.app.ui.motion.LiquidMorphSpec(id, origin, androidx.compose.ui.graphics.Color(o.second), opening = false)
    }

    LaunchedEffect(Unit) {
        vm.saved.collect { ev ->
            if (motionNow.fx) {
                // The physical save ceremony replaces the toast + native bounce.
                heldTotal = settledTotal
                ceremony = ev
                return@collect
            }
            toast = ev
            if (!ev.isOnline) {
                delay(260)
                controller?.bouncePin(ev.placeId)
                delay(1900)
            } else {
                delay(2160)
            }
            if (toast == ev) toast = null
        }
    }

    LaunchedEffect(motion.fx) { vm.cinematic = motion.fx }
    val weatherNow by vm.weather.collectAsStateWithLifecycle()
    val weatherPreview by vm.weatherPreview.collectAsStateWithLifecycle()
    LaunchedEffect(motion.fx, settings.weatherAmbience, located) {
        if (!motion.fx || !settings.weatherAmbience) return@LaunchedEffect
        while (true) {
            vm.refreshWeather(center)
            delay(30 * 60_000L)
        }
    }
    var posterReport by remember { mutableStateOf<com.mapledger.app.data.FootprintReport?>(null) }
    LaunchedEffect(Unit) { vm.posterMorph.collect { if (motionNow.fx) posterReport = it } }
    LaunchedEffect(story.active) { if (!story.active) posterReport = null }

    LaunchedEffect(Unit) {
        vm.mapCommands.collect { cmd ->
            when (cmd) {
                is MapCommand.FlyTo -> {
                    suppressIdle = true
                    controller?.animateTo(cmd.point, cmd.zoom, 560)
                }
                is MapCommand.FitBounds -> {
                    suppressIdle = true
                    controller?.fitBounds(cmd.points, paddingPx = 150, durationMs = 750)
                }
                is MapCommand.FollowTrack -> {
                    suppressIdle = true
                    controller?.followTrack(cmd.point, cmd.zoom, cmd.tilt, cmd.bearing)
                }
                is MapCommand.Cinematic -> {
                    suppressIdle = true
                    controller?.cinematicFly(cmd.point, cmd.zoom, cmd.tilt, cmd.bearing, cmd.durationMs)
                }
                MapCommand.ResetTilt -> {
                    suppressIdle = true
                    controller?.resetTilt(420)
                }
                is MapCommand.OpenPlace -> detailId = cmd.placeId
                is MapCommand.ShareText -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, cmd.text)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(intent, "分享城市探店清单")) }
                }
                is MapCommand.ShareImage -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, cmd.uri)
                        // ClipData lets the system chooser read the poster for its preview.
                        clipData = android.content.ClipData.newRawUri(null, cmd.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(intent, "分享全息消费人格海报")) }
                }
            }
        }
    }

    val transitArcs = remember(expenses, story.active, story.replay) {
        if (story.active) {
            story.replay?.stops.orEmpty().mapNotNull { st ->
                val mode = st.transitMode ?: return@mapNotNull null
                val dest = st.destPoint ?: return@mapNotNull null
                TransitArc(st.expenseId.toString(), st.point, dest, mode, mode.colorLong.toInt())
            }
        } else {
            expenses.mapNotNull { e ->
                val mode = e.parsedTransitMode ?: return@mapNotNull null
                if (kotlin.math.abs(e.destLat) < 0.0001 && kotlin.math.abs(e.destLng) < 0.0001) return@mapNotNull null
                TransitArc(e.id.toString(), GeoPoint(e.lat, e.lng), GeoPoint(e.destLat, e.destLng), mode, mode.colorLong.toInt())
            }
        }
    }

    val pinSource = if (story.active) allSummaries else summaries
    val pins = remember(pinSource, story.active, story.replay, story.highlightedPlaceIds) {
        val replay = story.replay
        if (story.active && replay != null && replay.stops.isNotEmpty()) {
            replay.stops.mapIndexed { idx, stop ->
                val activeStop = idx == replay.currentIndex
                val futureStop = replay.playing && idx > replay.currentIndex
                val amountLabel = when {
                    activeStop -> "¥${formatMoney(stop.amountCents, trimZeros = true)} · ${stop.placeName.take(6)}"
                    idx < replay.currentIndex || !replay.playing -> "¥${formatMoney(stop.amountCents, trimZeros = true)}"
                    else -> ""
                }
                MapPin(
                    placeId = "stop_${idx}_${stop.placeId}",
                    point = stop.point,
                    color = stop.category.color.toArgb(),
                    visits = 3,
                    dimmed = futureStop,
                    highlighted = activeStop,
                    badgeText = "${idx + 1}",
                    label = amountLabel,
                )
            }
        } else {
            val hl = story.highlightedPlaceIds
            val hasFilter = story.active && hl.isNotEmpty()
            pinSource.filter { !it.isOnline && it.hasCoord }.map { s ->
                MapPin(
                    placeId = s.placeId,
                    point = GeoPoint(s.lat, s.lng),
                    color = Category.of(s.category).color.toArgb(),
                    visits = s.visits,
                    dimmed = hasFilter && s.placeId !in hl,
                    highlighted = hasFilter && s.placeId in hl,
                    badgeText = "",
                    label = "",
                )
            }
        }
    }

    fun openAmount(place: Place) {
        if (!place.isOnline) {
            suppressIdle = true
            center = place.point
            controller?.animateTo(place.point, null, 380)
        }
        amountPlace = place
    }

    val events = remember {
        object : MapEvents {
            override fun onCameraMoving() { cameraMoving = true }
            override fun onCameraIdle(target: GeoPoint, byUser: Boolean) {
                cameraMoving = false
                if (suppressIdle) { suppressIdle = false; return }
                if (!byUser && located && target.distanceTo(center) > 150) {
                    controller?.animateTo(center, 16.5f, 1L)
                    return
                }
                center = target
                if (located && !story.active && !settings.pureMapMode) vm.searchAround(target)
            }
            override fun onPinClick(placeId: String) {
                if (placeId.startsWith("stop_")) {
                    val idx = placeId.removePrefix("stop_").substringBefore('_').toIntOrNull()
                    if (idx != null) {
                        vm.jumpToStoryStop(idx)
                        return
                    }
                }
                openDetailFromPin(placeId)
            }
            override fun onPoiClick(poiId: String, name: String, point: GeoPoint) {
                scope.launch { openAmount(vm.placeById(poiId, name, point)) }
            }
            override fun onMapLongClick(point: GeoPoint) {
                if (!story.active) {
                    scope.launch {
                        val base = vm.describe(point)
                        val custom = base.copy(
                            id = "custom:${java.util.UUID.randomUUID().toString().take(8)}",
                            typeName = "",
                            isCustom = true,
                        )
                        center = point
                        amountPlace = custom
                    }
                }
            }
        }
    }

    val mapHazeState = remember { HazeState() }

    Box(Modifier.fillMaxSize().background(palette.bg).onSizeChanged { rootSize = it }) {
        // Map layer acts as the Haze source for floating glass overlays.
        Box(Modifier.fillMaxSize().hazeSource(mapHazeState).mapLens(lens, motion.shaders)) {
            mapProvider.Map(
                modifier = Modifier.fillMaxSize(),
                initial = center,
                darkTheme = darkMap,
                satellite = settings.mapStyle == MapStyleMode.SATELLITE,
                pureMode = settings.pureMapMode,
                pins = pins,
                transitArcs = transitArcs,
                routePoints = if (story.active) story.routePoints else emptyList(),
                routeFlow = vm.storyTrail,
                moverFlow = vm.storyMover,
                walkerAvatar = settings.walkerAvatar,
                routeColor = palette.accent.toArgb(),
                myLocation = myLocation,
                events = events,
                onReady = { controller = it },
            )
        }

        var homeWorld by remember { mutableStateOf(HomeWorld.MAP) }

        // Weather ambience easter egg (live Open-Meteo weather or the hidden preview).
        val ambienceKind = when (weatherPreview) {
            com.mapledger.app.data.WeatherPreview.OFF -> com.mapledger.app.data.WeatherKind.CLEAR
            com.mapledger.app.data.WeatherPreview.RAIN -> com.mapledger.app.data.WeatherKind.RAIN
            com.mapledger.app.data.WeatherPreview.FOG -> com.mapledger.app.data.WeatherKind.FOG
            com.mapledger.app.data.WeatherPreview.SNOW -> com.mapledger.app.data.WeatherKind.SNOW
            com.mapledger.app.data.WeatherPreview.LIVE ->
                if (settings.weatherAmbience) weatherNow?.kind ?: com.mapledger.app.data.WeatherKind.CLEAR
                else com.mapledger.app.data.WeatherKind.CLEAR
        }
        val ambienceIntensity = if (weatherPreview == com.mapledger.app.data.WeatherPreview.LIVE) weatherNow?.intensity ?: 0.6f else 0.9f
        if (motion.fx && homeWorld == HomeWorld.MAP && !story.active) {
            WeatherAmbience(
                kind = ambienceKind,
                intensity = ambienceIntensity,
                paused = cameraMoving,
                lens = if (motion.shaders) lens else null,
            )
        } else {
            DisposableEffect(Unit) { lens.setDrops(FloatArray(0), 0); onDispose { } }
        }

        AnimatedVisibility(
            visible = homeWorld == HomeWorld.ONLINE && !story.active,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180)),
        ) {
            OnlineBubbleCloud(
                summaries = summaries,
                periodLabel = dateFilter.label(settings.billingStartDay),
                onOpenPlace = { detailId = it },
                onAddOnline = { showOnlinePicker = true },
            )
        }

        CompositionLocalProvider(LocalHazeState provides mapHazeState) {
            MapChrome(
                nearby = nearby,
                searchState = searchState,
                periodLabel = dateFilter.label(settings.billingStartDay),
                monthTotalCents = heldTotal ?: monthTotal,
                monthlyBudgetCents = settings.monthlyBudgetCents,
                primaryCurrency = settings.primaryCurrency,
                cameraMoving = cameraMoving,
                locating = locating,
                locationDenied = denied,
                storyActive = story.active,
                homeWorld = homeWorld,
                pureMapMode = settings.pureMapMode,
                offlinePinCount = summaries.count { !it.isOnline },
                visits = { id -> allSummaries.firstOrNull { it.placeId == id }?.visits ?: 0 },
                categoryOf = vm::categoryFor,
                pinBusy = pinBusy,
                onPlaceClick = { openAmount(it) },
                onSearchResultClick = { place ->
                    if (!place.isOnline) vm.searchAround(place.point, force = true)
                    openAmount(place)
                },
                onSearchQueryChange = { vm.updateSearchQuery(it, center) },
                onSearchClear = { vm.clearSearch() },
                onPinHere = {
                    if (!pinBusy) scope.launch {
                        pinBusy = true
                        val place = try { vm.describe(center) } finally { pinBusy = false }
                        amountPlace = place
                    }
                },
                onOpenOnlinePicker = { showOnlinePicker = true },
                onOpenTransitPicker = { showTransitPicker = true },
                onCreateCustomPlace = { name ->
                    val custom = Place(
                        id = "custom:${java.util.UUID.randomUUID().toString().take(8)}",
                        name = name,
                        typeName = "",
                        typeCode = "",
                        category = Category.OTHER,
                        point = center,
                        distanceM = 0,
                        isCustom = true,
                    )
                    openAmount(custom)
                },
                onSwitchHomeWorld = { homeWorld = it },
                onTogglePureMode = { vm.togglePureMapMode() },
                onLocate = {
                    if (hasPerm()) locateAndSearch()
                    else if (denied && located) {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                        }
                    } else permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                },
                onRetry = { vm.searchAround(center, force = true) },
                onOpenLedger = { showLedger = true },
                onOpenStory = {
                    homeWorld = HomeWorld.MAP
                    vm.openStory()
                },
                onOpenSettings = { showSettings = true },
                onPinAnchor = { x, y -> pinAnchor = x to y },
                onLedgerAnchor = { if (ledgerAnchor != it) ledgerAnchor = it },
            )

            if (motion.fx) {
                val density = LocalDensity.current
                com.mapledger.app.ui.motion.SaveCeremonyOverlay(
                    event = ceremony,
                    currencySymbol = CurrencyCatalog.symbolFor(settings.primaryCurrency),
                    project = { pt -> controller?.screenPoint(pt) },
                    ledgerTarget = ledgerAnchor ?: Offset(rootSize.width / 2f, rootSize.height - with(density) { 218.dp.toPx() }),
                    lens = lens,
                    onPinHidden = { id, hidden -> controller?.setPinHidden(id, hidden) },
                    onLanded = { heldTotal = null },
                    onFinished = { ev -> if (ceremony == ev) ceremony = null },
                )
            }

            if (motion.fx) com.mapledger.app.ui.motion.CinematicReplayLayer(
                active = story.active && story.replay?.playing == true,
                pops = vm.stopPops,
                mover = vm.storyMover,
                currencySymbol = CurrencyCatalog.symbolFor(settings.primaryCurrency),
                project = { controller?.screenPoint(it) },
            )

            AnimatedVisibility(
                visible = story.active,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 360f)) { it } + fadeIn(),
                exit = slideOutVertically(spring(stiffness = 460f)) { it } + fadeOut(),
            ) {
                StoryOverlay(
                    state = story,
                    walkerAvatar = settings.walkerAvatar,
                    onSwitchScope = { vm.switchStoryScope(it) },
                    onStartSampleWalk = { vm.startSampleWalk() },
                    onPlay = { vm.playStoryReplay() },
                    onPause = { vm.pauseStoryReplay() },
                    onStep = { vm.stepStoryReplay(it) },
                    onJumpToStop = { vm.jumpToStoryStop(it) },
                    onFitRoute = { vm.fitStoryRoute() },
                    onOpenPlace = { vm.openPlaceFromStory(it) },
                    onSharePoster = { vm.shareStoryPoster(ctx) },
                    onOpen3D = { open3D() },
                    onCycleWalker = { vm.cycleWalkerAvatar() },
                    onClose = { vm.closeStory() },
                )
            }
        }

        val slideSpec = spring(dampingRatio = 1f, stiffness = 420f, visibilityThreshold = IntOffset.VisibilityThreshold)

        AnimatedVisibility(
            showLedger,
            enter = slideInHorizontally(slideSpec) { it } + fadeIn(tween(120)),
            exit = slideOutHorizontally(slideSpec) { it } + fadeOut(tween(200, delayMillis = 80)),
        ) {
            LedgerScreen(
                expenses = expenses,
                monthTotalCents = monthTotal,
                dateFilter = dateFilter,
                billingStartDay = settings.billingStartDay,
                monthlyBudgetCents = settings.monthlyBudgetCents,
                primaryCurrency = settings.primaryCurrency,
                onShiftMonth = { vm.shiftMonth(it) },
                onSetDateFilter = { vm.setDateFilter(it) },
                onBack = { showLedger = false },
                onOpenPlace = { detailId = it },
                onDelete = { vm.delete(it); deleted = it },
                onManageInstallment = { managingInstallment = it },
                undoGeneration = undoGen,
                onOpen3D = { open3D() },
            )
        }

        AnimatedVisibility(
            showSettings,
            enter = slideInHorizontally(slideSpec) { it } + fadeIn(tween(120)),
            exit = slideOutHorizontally(slideSpec) { it } + fadeOut(tween(200, delayMillis = 80)),
        ) {
            var latestFxMillis by remember { mutableLongStateOf(vm.fxStore.lastUpdatedMillis()) }
            LaunchedEffect(showSettings) {
                if (showSettings) latestFxMillis = vm.fxStore.lastUpdatedMillis()
            }
            fun pinWidget(providerClass: Class<*>) {
                val mgr = android.appwidget.AppWidgetManager.getInstance(ctx)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && mgr.isRequestPinAppWidgetSupported) {
                    val ok = mgr.requestPinAppWidget(android.content.ComponentName(ctx, providerClass), null, null)
                    if (ok) {
                        Toast.makeText(ctx, "已向桌面发起添加请求，请在系统弹窗中确认", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, "当前桌面不支持一键添加，请长按桌面空白处 → 小组件添加", Toast.LENGTH_LONG).show()
                    }
                } else {
                    Toast.makeText(ctx, "当前桌面不支持一键添加，请长按桌面空白处 → 小组件添加", Toast.LENGTH_LONG).show()
                }
            }
            SettingsScreen(
                settings = settings,
                hasLocationPermission = hasPerm(),
                expenseCount = allExpenses.size,
                fxLastUpdatedMillis = latestFxMillis,
                onUpdateSettings = { vm.updateSettings(it) },
                weatherPreview = weatherPreview,
                weatherStatus = weatherNow?.let { w ->
                    val k = when (w.kind) {
                        com.mapledger.app.data.WeatherKind.RAIN -> "雨"
                        com.mapledger.app.data.WeatherKind.FOG -> "雾"
                        com.mapledger.app.data.WeatherKind.SNOW -> "雪"
                        com.mapledger.app.data.WeatherKind.CLEAR -> "无雨雪雾"
                    }
                    "当前：$k" + (w.tempC?.let { " ${it.toInt()}°C" } ?: "")
                },
                onWeatherPreview = { vm.setWeatherPreview(it) },
                onRefreshFx = {
                    vm.refreshFxRates { ok ->
                        latestFxMillis = vm.fxStore.lastUpdatedMillis()
                        Toast.makeText(ctx, if (ok) "实时汇率已更新" else "离线模式：使用内置基准汇率", Toast.LENGTH_SHORT).show()
                    }
                },
                onPinSmallWidget = { pinWidget(com.mapledger.app.widget.SmallLedgerWidgetProvider::class.java) },
                onPinMediumWidget = { pinWidget(com.mapledger.app.widget.MediumLedgerWidgetProvider::class.java) },
                onExportCsv = { exportCsvLauncher.launch("mapledger-export.csv") },
                onExportJson = { exportJsonLauncher.launch("mapledger-export.json") },
                onClearOverrides = {
                    vm.clearOverrides()
                    Toast.makeText(ctx, "已清除地点分类记忆", Toast.LENGTH_SHORT).show()
                },
                onClearAllExpenses = {
                    vm.clearAllExpenses()
                    Toast.makeText(ctx, "已清空全部记录", Toast.LENGTH_SHORT).show()
                },
                onBack = { showSettings = false },
            )
        }

        var lastDetail by remember { mutableStateOf<String?>(null) }
        if (detailId != null) lastDetail = detailId
        com.mapledger.app.ui.motion.Report3DScreen(
            data = report3d,
            animate = motion.fx,
            currencySymbol = CurrencyCatalog.symbolFor(settings.primaryCurrency),
            onOpenPlace = { detailId = it },
            onClose = { report3d = null },
        )

        val morphing = morph != null
        AnimatedVisibility(
            detailId != null,
            enter = if (morphing) fadeIn(tween(90)) else slideInHorizontally(slideSpec) { it } + fadeIn(tween(120)),
            exit = if (morphing) fadeOut(tween(60)) else slideOutHorizontally(slideSpec) { it } + fadeOut(tween(200, delayMillis = 80)),
        ) {
            val id = lastDetail
            val summary = allSummaries.firstOrNull { it.placeId == id }
            val visits by remember(id) { vm.expensesAt(id ?: "") }.collectAsStateWithLifecycle(emptyList())
            PlaceDetailScreen(
                summary = summary, visits = visits,
                primaryCurrency = settings.primaryCurrency,
                onBack = { closeDetail() },
                onRecord = {
                    summary?.let {
                        val place = Place(
                            id = it.placeId, name = it.placeName, typeName = it.placeType, typeCode = "",
                            category = Category.of(it.category), point = GeoPoint(it.lat, it.lng), distanceM = 0,
                            isCustom = it.placeId.startsWith("pin:") || it.placeId.startsWith("online:custom:"),
                            isOnline = it.isOnline,
                        )
                        amountPlace = place
                    }
                },
                onShowOnMap = {
                    summary?.let {
                        detailId = null; showLedger = false; showSettings = false
                        suppressIdle = false
                        center = GeoPoint(it.lat, it.lng)
                        controller?.animateTo(center, 17f, 600)
                    }
                },
                onManageInstallment = { managingInstallment = it },
                onEditExpense = { editingExpense = it },
            )
        }

        if (motion.fx) com.mapledger.app.ui.motion.PosterMorphOverlay(
            report = posterReport,
            project = { controller?.screenPoint(it) },
            currencySymbol = CurrencyCatalog.symbolFor(settings.primaryCurrency),
            onShare = { vm.shareStoryPoster(ctx) },
            onClose = { posterReport = null },
        )

        com.mapledger.app.ui.motion.LiquidMorphOverlay(
            spec = morph,
            targetColor = palette.bg,
            onCovered = { sp ->
                detailId = if (sp.opening) sp.placeId else null
                pinDetail = if (sp.opening) sp.placeId else null
            },
            onDone = { sp ->
                controller?.setPinHidden(sp.placeId, false)
                if (morph?.nonce == sp.nonce) morph = null
            },
        )

        CompositionLocalProvider(LocalHazeState provides mapHazeState) {
            if (showOnlinePicker) {
                val customChannels = remember(allSummaries) { OnlineChannels.customChannelsFrom(allSummaries) }
                OnlineChannelPickerDialog(
                    customChannels = customChannels,
                    visits = { id -> allSummaries.firstOrNull { it.placeId == id }?.visits ?: 0 },
                    onDismiss = { showOnlinePicker = false },
                    onSelect = { place ->
                        showOnlinePicker = false
                        openAmount(place)
                    },
                )
            }

            val editExp = editingExpense
            val ap = amountPlace ?: editExp?.let { e ->
                Place(
                    id = e.placeId,
                    name = e.placeName,
                    typeName = e.placeType,
                    typeCode = "",
                    category = Category.of(e.category),
                    point = GeoPoint(e.lat, e.lng),
                    distanceM = 0,
                    isCustom = e.placeId.startsWith("custom:") || e.placeId.startsWith("pin:") || e.placeId.startsWith("online:custom:"),
                    isOnline = e.isOnline,
                )
            }
            AmountSheet(
                place = ap,
                editingExpense = editExp,
                initialCategory = editExp?.let { Category.of(it.category) } ?: ap?.let { vm.categoryFor(it) } ?: Category.OTHER,
                autoCategory = ap?.category ?: Category.OTHER,
                remembered = editExp == null && ap != null && vm.hasOverride(ap),
                primaryCurrency = settings.primaryCurrency,
                secondaryCurrency = settings.secondaryCurrency,
                fxStore = vm.fxStore,
                onDismiss = { amountPlace = null; editingExpense = null },
                onSave = { cents, cat, createdAt, note, customName, hasCoord, currencyCode, instCount, customPerPeriod ->
                    val currentEdit = editingExpense
                    if (currentEdit != null) {
                        vm.updateExpense(
                            existing = currentEdit,
                            amountCents = cents,
                            category = cat,
                            createdAt = createdAt,
                            note = note,
                            customName = customName,
                            currencyCode = currencyCode,
                        )
                    } else {
                        ap?.let {
                            vm.save(
                                place = it,
                                amountCents = cents,
                                category = cat,
                                createdAt = createdAt,
                                note = note,
                                customName = customName,
                                hasCoord = hasCoord,
                                currencyCode = currencyCode,
                                installmentCount = instCount,
                                customPerPeriodOriginalCents = customPerPeriod,
                            )
                        }
                    }
                    amountPlace = null
                    editingExpense = null
                },
            )

            if (showTransitPicker) {
                TransitTicketDialog(
                    primaryCurrency = settings.primaryCurrency,
                    onSearchHubs = { q, mode -> vm.searchTransitHubs(q, mode) },
                    onDismiss = { showTransitPicker = false },
                    onSave = { mode, origin, dest, tripCode, cents, createdAt, note ->
                        vm.saveTransit(mode, origin, dest, tripCode, cents, createdAt, note)
                        showTransitPicker = false
                    },
                )
            }

            val mi = managingInstallment
            if (mi != null) {
                InstallmentManageDialog(
                    targetExpense = mi,
                    groupExpenses = managingGroup,
                    onUpdateAmount = { newPerPeriod, applyRemaining ->
                        vm.updateInstallmentAmount(mi, newPerPeriod, applyRemaining) { managingInstallment = null }
                    },
                    onUpdateTotal = { newTotal, perPeriod ->
                        vm.updateInstallmentTotal(mi.installmentGroupId, newTotal, perPeriod) { managingInstallment = null }
                    },
                    onSettleEarly = {
                        vm.settleInstallmentEarly(mi.installmentGroupId, mi.installmentIndex) { managingInstallment = null }
                    },
                    onDeleteGroup = {
                        vm.deleteInstallmentGroup(mi.installmentGroupId) { managingInstallment = null }
                    },
                    onDismiss = { managingInstallment = null },
                )
            }

            if (pinBusy && ap == null) {
                Row(
                    Modifier
                        .align(Alignment.Center)
                        .glassSurface(RoundedCornerShape(18.dp), strong = true, elevation = 16.dp)
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = palette.accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在识别当前位置…", style = Type.caption, color = palette.text, maxLines = 1, softWrap = false)
                }
            }

            val primSym = CurrencyCatalog.symbolFor(settings.primaryCurrency)
            SavedToast(toast, primSym, Modifier.align(Alignment.TopCenter))
            UndoPill(deleted, primSym, Modifier.align(Alignment.BottomCenter)) {
                deleted?.let { vm.restore(it); undoGen++ }; deleted = null
            }
        }
    }

    BackHandler(amountPlace != null || editingExpense != null || showOnlinePicker || showTransitPicker || detailId != null || report3d != null || showSettings || showLedger || story.active) {
        when {
            editingExpense != null -> editingExpense = null
            amountPlace != null -> amountPlace = null
            showOnlinePicker -> showOnlinePicker = false
            showTransitPicker -> showTransitPicker = false
            detailId != null -> closeDetail()
            report3d != null -> report3d = null
            showSettings -> showSettings = false
            showLedger -> showLedger = false
            story.active -> vm.closeStory()
        }
    }
}

@Composable
private fun SavedToast(ev: SavedEvent?, currencySymbol: String, modifier: Modifier) {
    val p = LocalPalette.current
    var last by remember { mutableStateOf(ev) }
    if (ev != null) last = ev
    AnimatedVisibility(
        visible = ev != null, modifier = modifier,
        enter = slideInVertically(spring(dampingRatio = 0.62f, stiffness = 420f)) { -it * 2 } + fadeIn(),
        exit = slideOutVertically(spring(stiffness = 500f)) { -it * 2 } + fadeOut(),
    ) {
        val e = last ?: return@AnimatedVisibility
        Row(
            Modifier.statusBarsPadding().padding(top = 108.dp, start = 16.dp, end = 16.dp)
                .glassSurface(CircleShape, strong = true, elevation = 16.dp)
                .padding(start = 8.dp, end = 16.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(e.category.color), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(
                "已记录 $currencySymbol${formatMoney(e.amountCents)} · ${e.category.label}",
                style = Type.bodyStrong,
                color = p.text,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun UndoPill(e: com.mapledger.app.data.Expense?, currencySymbol: String, modifier: Modifier, onUndo: () -> Unit) {
    val p = LocalPalette.current
    var last by remember { mutableStateOf(e) }
    if (e != null) last = e
    AnimatedVisibility(
        visible = e != null, modifier = modifier,
        enter = slideInVertically(spring(dampingRatio = 0.7f, stiffness = 420f)) { it * 2 } + fadeIn(),
        exit = slideOutVertically(spring(stiffness = 500f)) { it * 2 } + fadeOut(),
    ) {
        val d = last ?: return@AnimatedVisibility
        Row(
            Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
                .glassSurface(CircleShape, strong = true, elevation = 16.dp)
                .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "已删除 ${d.placeName} $currencySymbol${formatMoney(d.amountCents)}",
                style = Type.body,
                color = p.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.clip(CircleShape).background(p.accent.copy(alpha = 0.14f))
                    .clickable(onClick = onUndo).padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("撤销", style = Type.bodyStrong, color = p.accent, maxLines = 1, softWrap = false)
            }
        }
    }
}
