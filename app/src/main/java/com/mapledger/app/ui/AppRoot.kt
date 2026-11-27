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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mapledger.app.MainViewModel
import com.mapledger.app.MapCommand
import com.mapledger.app.SavedEvent
import com.mapledger.app.data.Category
import com.mapledger.app.data.MapStyleMode
import com.mapledger.app.data.ThemeMode
import com.mapledger.app.data.label
import com.mapledger.app.map.MapController
import com.mapledger.app.map.MapEvents
import com.mapledger.app.map.MapPin
import com.mapledger.app.map.MapProvider
import com.mapledger.app.map.amap.AmapMapProvider
import com.mapledger.app.place.GeoPoint
import com.mapledger.app.place.Place
import com.mapledger.app.ui.components.LocalHazeState
import com.mapledger.app.ui.components.formatMoney
import com.mapledger.app.ui.components.glassSurface
import com.mapledger.app.ui.screens.*
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val mapProvider: MapProvider = AmapMapProvider()

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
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
    var showLedger by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<SavedEvent?>(null) }
    var deleted by remember { mutableStateOf<com.mapledger.app.data.Expense?>(null) }
    var undoGen by remember { mutableIntStateOf(0) }
    LaunchedEffect(deleted) { if (deleted != null) { delay(6000); deleted = null } }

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
            runCatching {
                ctx.contentResolver.openOutputStream(it)?.use { os -> os.write(vm.exportCsv().toByteArray(Charsets.UTF_8)) }
                Toast.makeText(ctx, "已导出 CSV 账单", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(ctx, "导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            runCatching {
                ctx.contentResolver.openOutputStream(it)?.use { os -> os.write(vm.exportJson().toByteArray(Charsets.UTF_8)) }
                Toast.makeText(ctx, "已导出 JSON 账单", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(ctx, "导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.saved.collect { ev ->
            toast = ev
            delay(260)
            controller?.bouncePin(ev.placeId)
            delay(1900)
            if (toast == ev) toast = null
        }
    }

    LaunchedEffect(Unit) {
        vm.mapCommands.collect { cmd ->
            when (cmd) {
                is MapCommand.FlyTo -> {
                    suppressIdle = true
                    controller?.animateTo(cmd.point, cmd.zoom, 560)
                }
                is MapCommand.FitBounds -> {
                    suppressIdle = true
                    controller?.fitBounds(cmd.points, paddingPx = 150, durationMs = 650)
                }
                is MapCommand.OpenPlace -> detailId = cmd.placeId
                is MapCommand.ShareText -> {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, cmd.text)
                    }
                    runCatching { ctx.startActivity(Intent.createChooser(intent, "分享城市探店清单")) }
                }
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
                MapPin(
                    placeId = "stop_${idx}_${stop.placeId}",
                    point = stop.point,
                    color = stop.category.color.toArgb(),
                    visits = 3,
                    dimmed = futureStop,
                    highlighted = activeStop,
                    badgeText = "${idx + 1}",
                    label = "",
                )
            }
        } else {
            val hl = story.highlightedPlaceIds
            val hasFilter = story.active && hl.isNotEmpty()
            pinSource.map { s ->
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
        suppressIdle = true
        center = place.point
        controller?.animateTo(place.point, null, 380)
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
                if (located && !story.active) vm.searchAround(target)
            }
            override fun onPinClick(placeId: String) {
                if (placeId.startsWith("stop_")) {
                    val idx = placeId.removePrefix("stop_").substringBefore('_').toIntOrNull()
                    if (idx != null) {
                        vm.handleA2uiAction(com.mapledger.app.a2ui.A2uiAction("replay.jumpTo", mapOf("index" to idx)))
                        return
                    }
                }
                detailId = placeId
            }
            override fun onPoiClick(poiId: String, name: String, point: GeoPoint) {
                scope.launch { openAmount(vm.placeById(poiId, name, point)) }
            }
        }
    }

    val mapHazeState = remember { HazeState() }

    Box(Modifier.fillMaxSize().background(palette.bg)) {
        // Map layer acts as the Haze source for floating glass overlays.
        Box(Modifier.fillMaxSize().hazeSource(mapHazeState)) {
            mapProvider.Map(
                modifier = Modifier.fillMaxSize(),
                initial = center,
                darkTheme = darkMap,
                satellite = settings.mapStyle == MapStyleMode.SATELLITE,
                pins = pins,
                routePoints = if (story.active) story.animatedRoutePoints.ifEmpty { story.routePoints } else emptyList(),
                movingPoint = if (story.active) story.movingPoint else null,
                routeColor = palette.accent.toArgb(),
                myLocation = myLocation,
                events = events,
                onReady = { controller = it },
            )
        }

        CompositionLocalProvider(LocalHazeState provides mapHazeState) {
            MapChrome(
                nearby = nearby,
                searchState = searchState,
                periodLabel = dateFilter.label(settings.billingStartDay),
                monthTotalCents = monthTotal,
                monthlyBudgetCents = settings.monthlyBudgetCents,
                cameraMoving = cameraMoving,
                locating = locating,
                locationDenied = denied,
                storyActive = story.active,
                visits = { id -> allSummaries.firstOrNull { it.placeId == id }?.visits ?: 0 },
                categoryOf = vm::categoryFor,
                pinBusy = pinBusy,
                onPlaceClick = { openAmount(it) },
                onSearchResultClick = { place ->
                    vm.searchAround(place.point, force = true)
                    openAmount(place)
                },
                onSearchQueryChange = { vm.updateSearchQuery(it, center) },
                onSearchClear = { vm.clearSearch() },
                onPinHere = {
                    if (!pinBusy) scope.launch {
                        pinBusy = true
                        val place = vm.describe(center)
                        pinBusy = false
                        amountPlace = place
                    }
                },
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
                onOpenStory = { vm.openStory() },
                onOpenSettings = { showSettings = true },
                onPinAnchor = { x, y -> pinAnchor = x to y },
            )

            AnimatedVisibility(
                visible = story.active,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(spring(dampingRatio = 0.85f, stiffness = 360f)) { it } + fadeIn(),
                exit = slideOutVertically(spring(stiffness = 460f)) { it } + fadeOut(),
            ) {
                StoryOverlay(
                    state = story,
                    onClose = { vm.closeStory() },
                    onRefresh = { vm.refreshStory() },
                    onAction = { vm.handleA2uiAction(it) },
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
                onShiftMonth = { vm.shiftMonth(it) },
                onSetDateFilter = { vm.setDateFilter(it) },
                onBack = { showLedger = false },
                onOpenPlace = { detailId = it },
                onDelete = { vm.delete(it); deleted = it },
                undoGeneration = undoGen,
            )
        }

        AnimatedVisibility(
            showSettings,
            enter = slideInHorizontally(slideSpec) { it } + fadeIn(tween(120)),
            exit = slideOutHorizontally(slideSpec) { it } + fadeOut(tween(200, delayMillis = 80)),
        ) {
            SettingsScreen(
                settings = settings,
                hasLocationPermission = hasPerm(),
                expenseCount = allExpenses.size,
                onUpdateSettings = { vm.updateSettings(it) },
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
        AnimatedVisibility(
            detailId != null,
            enter = slideInHorizontally(slideSpec) { it } + fadeIn(tween(120)),
            exit = slideOutHorizontally(slideSpec) { it } + fadeOut(tween(200, delayMillis = 80)),
        ) {
            val id = lastDetail
            val summary = allSummaries.firstOrNull { it.placeId == id }
            val visits by remember(id) { vm.expensesAt(id ?: "") }.collectAsStateWithLifecycle(emptyList())
            PlaceDetailScreen(
                summary = summary, visits = visits,
                onBack = { detailId = null },
                onRecord = {
                    summary?.let {
                        val place = Place(
                            id = it.placeId, name = it.placeName, typeName = it.placeType, typeCode = "",
                            category = Category.of(it.category), point = GeoPoint(it.lat, it.lng), distanceM = 0,
                            isCustom = it.placeId.startsWith("pin:"),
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
            )
        }

        CompositionLocalProvider(LocalHazeState provides mapHazeState) {
            val ap = amountPlace
            AmountSheet(
                place = ap,
                initialCategory = ap?.let { vm.categoryFor(it) } ?: Category.OTHER,
                autoCategory = ap?.category ?: Category.OTHER,
                remembered = ap != null && vm.hasOverride(ap),
                onDismiss = { amountPlace = null },
                onSave = { cents, cat, createdAt, note ->
                    ap?.let { vm.save(it, cents, cat, createdAt, note) }
                    amountPlace = null
                },
            )

            SavedToast(toast, Modifier.align(Alignment.TopCenter))
            UndoPill(deleted, Modifier.align(Alignment.BottomCenter)) {
                deleted?.let { vm.restore(it); undoGen++ }; deleted = null
            }
        }
    }

    BackHandler(amountPlace != null || detailId != null || showSettings || showLedger || story.active) {
        when {
            amountPlace != null -> amountPlace = null
            detailId != null -> detailId = null
            showSettings -> showSettings = false
            showLedger -> showLedger = false
            story.active -> vm.closeStory()
        }
    }
}

@Composable
private fun SavedToast(ev: SavedEvent?, modifier: Modifier) {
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
            Modifier.statusBarsPadding().padding(top = 66.dp)
                .glassSurface(CircleShape, strong = true, elevation = 16.dp)
                .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(e.category.color), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text("已记录 ¥${formatMoney(e.amountCents)} · ${e.category.label}", style = Type.bodyStrong, color = p.text)
        }
    }
}

@Composable
private fun UndoPill(e: com.mapledger.app.data.Expense?, modifier: Modifier, onUndo: () -> Unit) {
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
            Modifier.navigationBarsPadding().padding(bottom = 20.dp)
                .glassSurface(CircleShape, strong = true, elevation = 16.dp)
                .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "已删除 ${if (d.placeName.length > 9) d.placeName.take(8) + "…" else d.placeName} ¥${formatMoney(d.amountCents)}",
                style = Type.body, color = p.text, maxLines = 1,
            )
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.clip(CircleShape).background(p.accent.copy(alpha = 0.14f))
                    .clickable(onClick = onUndo).padding(horizontal = 14.dp, vertical = 8.dp),
            ) { Text("撤销", style = Type.bodyStrong, color = p.accent) }
        }
    }
}
