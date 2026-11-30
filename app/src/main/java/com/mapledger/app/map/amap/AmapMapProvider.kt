package com.mapledger.app.map.amap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.LruCache
import com.mapledger.app.map.MoverState
import kotlinx.coroutines.flow.StateFlow
import android.view.MotionEvent
import android.view.animation.OvershootInterpolator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.Polyline
import com.amap.api.maps.model.PolylineOptions
import com.amap.api.maps.model.animation.ScaleAnimation
import com.mapledger.app.data.TransitMode
import com.mapledger.app.data.WalkerAvatar
import com.mapledger.app.map.*
import com.mapledger.app.place.GeoPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAIL_LIMIT = 48

private data class PinIcon(val descriptor: BitmapDescriptor, val anchorY: Float)

class AmapMapProvider : MapProvider {
    @Composable
    override fun Map(
        modifier: Modifier,
        initial: GeoPoint,
        darkTheme: Boolean,
        satellite: Boolean,
        pureMode: Boolean,
        pins: List<MapPin>,
        transitArcs: List<TransitArc>,
        routePoints: List<GeoPoint>,
        routeFlow: StateFlow<List<GeoPoint>>?,
        moverFlow: StateFlow<MoverState?>?,
        walkerAvatar: WalkerAvatar,
        routeColor: Int,
        myLocation: GeoPoint?,
        events: MapEvents,
        onReady: (MapController) -> Unit,
    ) {
        var create by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { withFrameNanos { }; create = true }
        if (!create) { androidx.compose.foundation.layout.Box(modifier); return }
        MapContent(
            modifier, initial, darkTheme, satellite, pureMode, pins, transitArcs, routePoints,
            routeFlow, moverFlow, walkerAvatar, routeColor, myLocation, events, onReady,
        )
    }

    @Composable
    private fun MapContent(
        modifier: Modifier,
        initial: GeoPoint,
        darkTheme: Boolean,
        satellite: Boolean,
        pureMode: Boolean,
        pins: List<MapPin>,
        transitArcs: List<TransitArc>,
        routePoints: List<GeoPoint>,
        routeFlow: StateFlow<List<GeoPoint>>?,
        moverFlow: StateFlow<MoverState?>?,
        walkerAvatar: WalkerAvatar,
        routeColor: Int,
        myLocation: GeoPoint?,
        events: MapEvents,
        onReady: (MapController) -> Unit,
    ) {
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val currentEvents by rememberUpdatedState(events)
        val holder = remember { AmapHolder(context, initial) }

        DisposableEffect(lifecycle) {
            val obs = LifecycleEventObserver { _, e ->
                when (e) {
                    Lifecycle.Event.ON_RESUME -> holder.view.onResume()
                    Lifecycle.Event.ON_PAUSE -> holder.view.onPause()
                    else -> {}
                }
            }
            lifecycle.addObserver(obs)
            onDispose { lifecycle.removeObserver(obs); holder.view.onDestroy() }
        }
        LaunchedEffect(Unit) {
            holder.bind(object : MapEvents {
                override fun onCameraMoving() = currentEvents.onCameraMoving()
                override fun onCameraIdle(target: GeoPoint, byUser: Boolean) = currentEvents.onCameraIdle(target, byUser)
                override fun onPinClick(placeId: String) = currentEvents.onPinClick(placeId)
                override fun onPoiClick(poiId: String, name: String, point: GeoPoint) = currentEvents.onPoiClick(poiId, name, point)
                override fun onMapLongClick(point: GeoPoint) = currentEvents.onMapLongClick(point)
            })
            onReady(holder)
        }
        LaunchedEffect(darkTheme, satellite) {
            holder.map.mapType = when {
                satellite -> AMap.MAP_TYPE_SATELLITE
                darkTheme -> AMap.MAP_TYPE_NIGHT
                else -> AMap.MAP_TYPE_NORMAL
            }
        }
        LaunchedEffect(pureMode) { holder.setPureMode(pureMode) }
        LaunchedEffect(pins, darkTheme) { holder.syncPins(pins, darkTheme) }
        LaunchedEffect(transitArcs) { holder.syncTransitArcs(transitArcs) }
        // Trail + mover are collected here (per frame during replay) so the surrounding screen never recomposes
        // for animation frames; the polyline itself is extended incrementally (see AmapHolder.syncRoute).
        LaunchedEffect(routeFlow, routePoints, routeColor) {
            if (routeFlow == null) holder.syncRoute(routePoints, routeColor)
            else routeFlow.collect { trail -> holder.syncRoute(trail.ifEmpty { routePoints }, routeColor) }
        }
        LaunchedEffect(moverFlow, walkerAvatar, routeColor) {
            if (moverFlow == null) { holder.setMovingPoint(null, routeColor, walkerAvatar, null, 0, true, 0f, 0.5f); return@LaunchedEffect }
            moverFlow.collect { m ->
                holder.setMovingPoint(
                    m?.point, routeColor, walkerAvatar, m?.transitMode,
                    (m?.walkTick ?: 0) % 4, m?.facingRight ?: true, m?.angleRad ?: 0f, m?.altitude ?: 0.5f,
                )
            }
        }
        LaunchedEffect(myLocation) { holder.setMyLocation(myLocation) }

        AndroidView(factory = { holder.view }, modifier = modifier)
    }
}

private class AmapHolder(context: Context, initial: GeoPoint) : MapController {
    val view = TextureMapView(context).apply { onCreate(Bundle()) }
    val map: AMap = view.map
    private val density = context.resources.displayMetrics.density
    private val markers = HashMap<String, Marker>()
    private val pinState = HashMap<String, MapPin>()
    private val arcPolylines = mutableListOf<Polyline>()
    private var lastDarkTheme = false
    private val iconCache = LruCache<String, PinIcon>(160)
    private var lastRouteColor = 0
    private var moverMarker: Marker? = null
    private var lastMoverKey = ""
    private val walkerIconCache = LruCache<String, BitmapDescriptor>(64)
    private var userGesture = false
    private var moving = false

    init {
        map.uiSettings.apply {
            isZoomControlsEnabled = false
            isCompassEnabled = false
            isMyLocationButtonEnabled = false
            isScaleControlsEnabled = false
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = false
        }
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(initial.lat, initial.lng), 16.5f))
    }

    fun bind(events: MapEvents) {
        map.setOnMapLoadedListener { android.util.Log.i("MapLedger", "amap map loaded") }
        map.setOnMapTouchListener { e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) userGesture = true }
        map.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
            override fun onCameraChange(p: CameraPosition?) {
                if (!moving) { moving = true; events.onCameraMoving() }
            }
            override fun onCameraChangeFinish(p: CameraPosition?) {
                moving = false
                val t = p?.target ?: return
                events.onCameraIdle(GeoPoint(t.latitude, t.longitude), userGesture)
                userGesture = false
            }
        })
        map.setOnMarkerClickListener { m -> (m.`object` as? String)?.let(events::onPinClick); true }
        map.setOnPOIClickListener { poi ->
            val c = poi.coordinate
            events.onPoiClick(poi.poiId, poi.name, GeoPoint(c.latitude, c.longitude))
        }
        map.setOnMapLongClickListener { ll ->
            // Before the engine has a valid projection (e.g. auth still pending) Amap reports (0,0): ignore it.
            if (ll == null || (kotlin.math.abs(ll.latitude) < 1e-6 && kotlin.math.abs(ll.longitude) < 1e-6)) return@setOnMapLongClickListener
            events.onMapLongClick(GeoPoint(ll.latitude, ll.longitude))
        }
    }

    override fun animateTo(point: GeoPoint, zoom: Float?, durationMs: Long) {
        userGesture = false
        val target = LatLng(point.lat, point.lng)
        runCatching {
            val z = zoom ?: map.cameraPosition.zoom
            val cam = CameraPosition.Builder()
                .target(target)
                .zoom(z)
                .tilt(0f)
                .bearing(0f)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), durationMs, null)
        }
    }

    override fun fitBounds(points: List<GeoPoint>, paddingPx: Int, durationMs: Long) {
        if (points.isEmpty()) return
        if (points.size == 1) {
            animateTo(points.first(), 16.5f, durationMs)
            return
        }
        val minLat = points.minOf { it.lat }
        val maxLat = points.maxOf { it.lat }
        val minLng = points.minOf { it.lng }
        val maxLng = points.maxOf { it.lng }
        if ((maxLat - minLat) < 0.0001 && (maxLng - minLng) < 0.0001) {
            animateTo(points.first(), 16.2f, durationMs)
            return
        }
        userGesture = false
        val builder = LatLngBounds.Builder()
        points.forEach { builder.include(LatLng(it.lat, it.lng)) }
        val bounds = runCatching { builder.build() }.getOrNull() ?: return
        runCatching {
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx), durationMs, null)
        }
    }

    override fun followTrack(point: GeoPoint, zoom: Float, tilt: Float, bearing: Float) {
        userGesture = false
        runCatching {
            val cam = CameraPosition(LatLng(point.lat, point.lng), zoom, tilt, bearing)
            map.moveCamera(CameraUpdateFactory.newCameraPosition(cam))
        }
    }

    override fun resetTilt(durationMs: Long) {
        userGesture = false
        runCatching {
            val cur = map.cameraPosition ?: return
            if (cur.tilt == 0f && cur.bearing == 0f) return
            val cam = CameraPosition.Builder(cur).tilt(0f).bearing(0f).build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), durationMs, null)
        }
    }

    override fun setTargetAnchor(xPx: Int, yPx: Int) {
        map.setPointToCenter(xPx, yPx)
    }

    private val hiddenPins = HashSet<String>()

    override fun screenPoint(point: GeoPoint): androidx.compose.ui.geometry.Offset? = runCatching {
        val p = map.projection.toScreenLocation(LatLng(point.lat, point.lng))
        androidx.compose.ui.geometry.Offset(p.x.toFloat(), p.y.toFloat())
    }.getOrNull()

    override fun setPinHidden(placeId: String, hidden: Boolean) {
        if (hidden) hiddenPins.add(placeId) else hiddenPins.remove(placeId)
        markers[placeId]?.isVisible = !hidden
    }

    override fun cinematicFly(point: GeoPoint, zoom: Float, tilt: Float, bearing: Float, durationMs: Long) {
        userGesture = false
        runCatching {
            val cam = CameraPosition(LatLng(point.lat, point.lng), zoom, tilt.coerceIn(0f, 60f), bearing)
            map.animateCamera(CameraUpdateFactory.newCameraPosition(cam), durationMs, null)
        }
    }

    override fun bearing(): Float = runCatching { map.cameraPosition.bearing }.getOrDefault(0f)

    override fun snapshot(onResult: (android.graphics.Bitmap?) -> Unit) {
        var done = false
        fun once(b: android.graphics.Bitmap?) { if (!done) { done = true; onResult(b) } }
        val ok = runCatching {
            map.getMapScreenShot(object : AMap.OnMapScreenShotListener {
                override fun onMapScreenShot(bitmap: android.graphics.Bitmap?) { once(bitmap) }
                override fun onMapScreenShot(bitmap: android.graphics.Bitmap?, status: Int) { once(bitmap) }
            })
        }.isSuccess
        if (!ok) once(null)
    }

    override fun bouncePin(placeId: String) {
        val m = markers[placeId] ?: return
        m.setAnimation(ScaleAnimation(0.2f, 1f, 0.2f, 1f).apply {
            setDuration(520)
            setInterpolator(OvershootInterpolator(3f))
        })
        m.startAnimation()
    }

    fun syncTransitArcs(arcs: List<TransitArc>) {
        arcPolylines.forEach { it.remove() }
        arcPolylines.clear()
        for (arc in arcs) {
            val pts = buildGeodesicArcLatLngs(arc.from, arc.to, arc.mode)
            val baseWidth = if (arc.mode == TransitMode.FLIGHT) 2.8f else 3.2f
            val casingOpts = PolylineOptions()
                .addAll(pts)
                .width((baseWidth + 2.4f) * density)
                .color(0x8A141311.toInt())
                .setDottedLine(arc.mode == TransitMode.FLIGHT)
                .lineCapType(PolylineOptions.LineCapType.LineCapRound)
                .zIndex(2.2f)
            arcPolylines.add(map.addPolyline(casingOpts))
            val opts = PolylineOptions()
                .addAll(pts)
                .width(baseWidth * density)
                .color((0xEE shl 24) or (arc.colorArgb and 0x00FFFFFF))
                .setDottedLine(arc.mode == TransitMode.FLIGHT)
                .lineCapType(PolylineOptions.LineCapType.LineCapRound)
                .zIndex(2.5f)
            arcPolylines.add(map.addPolyline(opts))
        }
    }

    private fun buildGeodesicArcLatLngs(from: GeoPoint, to: GeoPoint, mode: TransitMode): List<LatLng> {
        val dLat = to.lat - from.lat
        val dLng = to.lng - from.lng
        val span = kotlin.math.hypot(dLat, dLng)
        val archFactor = when (mode) {
            TransitMode.FLIGHT -> 0.22
            TransitMode.TRAIN -> 0.10
            TransitMode.BUS -> 0.06
        }
        val ctrlLat = (from.lat + to.lat) * 0.5 + span * archFactor
        val ctrlLng = (from.lng + to.lng) * 0.5
        val steps = 28
        return (0..steps).map { i ->
            val t = i.toDouble() / steps
            val u = 1.0 - t
            LatLng(
                u * u * from.lat + 2 * u * t * ctrlLat + t * t * to.lat,
                u * u * from.lng + 2 * u * t * ctrlLng + t * t * to.lng,
            )
        }
    }

    /** One drawn piece of the route: glow + dark core + accent inner line. */
    private inner class RouteSeg(pts: List<LatLng>, accentArgb: Int) {
        val glow: Polyline = map.addPolyline(routeOptions(pts, 18f, (0x4C shl 24) or (accentArgb and 0x00FFFFFF), 2f))
        val core: Polyline = map.addPolyline(routeOptions(pts, 7.2f, 0xD61F1C18.toInt(), 2.8f))
        val inner: Polyline = map.addPolyline(routeOptions(pts, 4.2f, accentArgb, 3.5f))
        fun setPoints(pts: List<LatLng>) { glow.points = pts; core.points = pts; inner.points = pts }
        fun remove() { glow.remove(); core.remove(); inner.remove() }
    }

    private fun routeOptions(pts: List<LatLng>, widthDp: Float, color: Int, z: Float) = PolylineOptions()
        .addAll(pts)
        .width(widthDp * density)
        .color(color)
        .useGradient(false)
        .lineCapType(PolylineOptions.LineCapType.LineCapRound)
        .lineJoinType(PolylineOptions.LineJoinType.LineJoinRound)
        .zIndex(z)

    private val frozenSegs = ArrayList<RouteSeg>()
    private var tailSeg: RouteSeg? = null
    private var routeFrozenUpTo = 0          // points [0, routeFrozenUpTo) live in frozenSegs
    private var routeDrawnCount = 0
    private var routeFirst: GeoPoint? = null
    private var routeLast: GeoPoint? = null

    private fun clearRoute() {
        frozenSegs.forEach { it.remove() }; frozenSegs.clear()
        tailSeg?.remove(); tailSeg = null
        routeFrozenUpTo = 0; routeDrawnCount = 0; routeFirst = null; routeLast = null
    }

    /**
     * Incremental route drawing: when [points] only appends to what is on screen (the replay case), just the short
     * tail polyline is updated; every [TAIL_LIMIT] points the tail is frozen and a new one started. Any other change
     * redraws from scratch. Per-frame cost is O(TAIL_LIMIT) instead of O(route length).
     */
    fun syncRoute(points: List<GeoPoint>, accentArgb: Int) {
        if (points.size < 2) { clearRoute(); return }
        val extends = lastRouteColor == accentArgb && routeDrawnCount >= 2 && points.size >= routeDrawnCount &&
            points[0] == routeFirst && points[routeDrawnCount - 1] == routeLast
        if (!extends) { clearRoute(); lastRouteColor = accentArgb }
        if (extends && points.size == routeDrawnCount) return
        val tailStart = (routeFrozenUpTo - 1).coerceAtLeast(0)
        val tailPts = ArrayList<LatLng>(points.size - tailStart)
        for (i in tailStart until points.size) tailPts.add(LatLng(points[i].lat, points[i].lng))
        val tail = tailSeg
        if (tail == null) tailSeg = RouteSeg(tailPts, accentArgb) else tail.setPoints(tailPts)
        if (tailPts.size >= TAIL_LIMIT) {
            tailSeg?.let { frozenSegs.add(it) }
            tailSeg = null
            routeFrozenUpTo = points.size
        }
        routeDrawnCount = points.size
        routeFirst = points[0]
        routeLast = points[points.size - 1]
    }

    fun setPureMode(pure: Boolean) {
        map.showMapText(!pure)
    }

    fun setMovingPoint(
        point: GeoPoint?,
        accentArgb: Int,
        avatar: WalkerAvatar,
        transitMode: TransitMode?,
        walkPhase: Int,
        facingRight: Boolean,
        angleRad: Float,
        altitudeProgress: Float,
    ) {
        if (point == null) {
            moverMarker?.remove(); moverMarker = null; lastMoverKey = ""
            return
        }
        val ll = LatLng(point.lat, point.lng)
        val phase = ((walkPhase % 4) + 4) % 4
        val quantAngle = ((angleRad * 180f / PI.toFloat()) / 8f).roundToInt() * 8
        val quantAlt = (altitudeProgress * 8f).roundToInt()
        val key = if (transitMode != null) {
            "v|${transitMode.name}|$quantAngle|$quantAlt"
        } else {
            "w|$accentArgb|${avatar.name}|$phase|$facingRight"
        }
        val descriptor = walkerIconCache.get(key) ?: run {
            val built = if (transitMode != null) {
                vectorVehicleIcon(transitMode, quantAngle.toFloat(), quantAlt / 8f)
            } else {
                vectorWalkerIcon(accentArgb, avatar, phase, facingRight)
            }
            walkerIconCache.put(key, built)
            built
        }

        val existing = moverMarker
        if (existing != null) {
            existing.position = ll
            if (lastMoverKey != key) {
                lastMoverKey = key
                existing.setIcon(descriptor)
            }
            return
        }
        lastMoverKey = key
        moverMarker = map.addMarker(
            MarkerOptions()
                .position(ll)
                .icon(descriptor)
                .anchor(0.5f, 0.72f)
                .zIndex(8f),
        )
    }

    fun syncPins(pins: List<MapPin>, darkTheme: Boolean) {
        val themeChanged = lastDarkTheme != darkTheme
        lastDarkTheme = darkTheme
        val incoming = pins.associateBy { it.placeId }
        (markers.keys - incoming.keys).forEach { markers.remove(it)?.remove(); pinState.remove(it) }
        for (pin in pins) {
            val old = pinState[pin.placeId]
            if (!themeChanged && old == pin) continue
            val pinIcon = icon(pin.color, sizeFor(pin.visits), pin.highlighted, darkTheme, pin.badgeText, pin.label)
            val existing = markers[pin.placeId]
            val z = if (pin.highlighted) 6f else 1.5f
            val alpha = if (pin.dimmed) 0.55f else 1f
            if (existing != null) {
                existing.setIcon(pinIcon.descriptor)
                existing.setAnchor(0.5f, pinIcon.anchorY)
                existing.position = LatLng(pin.point.lat, pin.point.lng)
                existing.zIndex = z
                existing.alpha = alpha
            } else {
                val m = map.addMarker(
                    MarkerOptions()
                        .position(LatLng(pin.point.lat, pin.point.lng))
                        .icon(pinIcon.descriptor)
                        .anchor(0.5f, pinIcon.anchorY)
                        .zIndex(z)
                        .alpha(alpha),
                )
                m.`object` = pin.placeId
                if (pin.placeId in hiddenPins) m.isVisible = false
                markers[pin.placeId] = m
            }
            pinState[pin.placeId] = pin
        }
    }

    private var meMarker: Marker? = null
    fun setMyLocation(p: GeoPoint?) {
        if (p == null) { meMarker?.remove(); meMarker = null; return }
        val ll = LatLng(p.lat, p.lng)
        val m = meMarker
        if (m != null) { m.position = ll; return }
        meMarker = map.addMarker(MarkerOptions().position(ll).icon(meIcon()).anchor(0.5f, 0.5f).zIndex(-1f))
    }

    private fun meIcon(): BitmapDescriptor {
        val r = 7 * density; val halo = 18 * density
        val dim = (2 * halo).toInt()
        val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val cx = dim / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0x261F6FEB; c.drawCircle(cx, cx, halo, p)
        p.color = 0xFFFFFFFF.toInt(); p.setShadowLayer(2 * density, 0f, 0.6f * density, 0x40000000); c.drawCircle(cx, cx, r + 2.5f * density, p)
        p.clearShadowLayer(); p.color = 0xFF1F6FEB.toInt(); c.drawCircle(cx, cx, r, p)
        return BitmapDescriptorFactory.fromBitmap(bmp)
    }

    private fun vectorVehicleIcon(mode: TransitMode, angleDeg: Float, altProg: Float): BitmapDescriptor {
        val size = (58 * density).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = size * 0.5f
        val cy = size * 0.5f
        val lift = if (mode == TransitMode.FLIGHT) sin(altProg * PI).toFloat() else 0f
        val scale = if (mode == TransitMode.FLIGHT) 1f + lift * 0.30f else 1f

        // Ground shadow separated during flight
        val shadowOffset = (4f + lift * 14f) * density
        p.color = 0x3C000000
        c.drawOval(
            RectF(cx - 10f * density, cy + shadowOffset - 3f * density, cx + 10f * density, cy + shadowOffset + 3f * density),
            p,
        )

        c.save()
        c.translate(cx, cy - lift * 6f * density)
        c.rotate(angleDeg)
        c.scale(scale, scale)

        val col = mode.colorLong.toInt()
        when (mode) {
            TransitMode.FLIGHT -> {
                val wing = Path().apply {
                    moveTo(4f * density, 0f)
                    lineTo(-5f * density, -15f * density)
                    lineTo(-8.5f * density, -15f * density)
                    lineTo(-2.5f * density, 0f)
                    lineTo(-8.5f * density, 15f * density)
                    lineTo(-5f * density, 15f * density)
                    close()
                }
                p.color = col
                c.drawPath(wing, p)
                val fuselage = RectF(-14f * density, -3f * density, 16f * density, 3f * density)
                p.color = 0xFFFFFFFF.toInt()
                c.drawRoundRect(fuselage, 3f * density, 3f * density, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.6f * density
                p.color = col
                c.drawRoundRect(fuselage, 3f * density, 3f * density, p)
                p.style = Paint.Style.FILL
            }
            TransitMode.TRAIN -> {
                val body = RectF(-14f * density, -5.5f * density, 14f * density, 5.5f * density)
                p.color = 0xFFFFFFFF.toInt()
                c.drawRoundRect(body, 5f * density, 5f * density, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2f * density; p.color = col
                c.drawRoundRect(body, 5f * density, 5f * density, p)
                p.style = Paint.Style.FILL; p.color = col
                c.drawRoundRect(RectF(-10f * density, -2f * density, 7f * density, 2f * density), 2f * density, 2f * density, p)
            }
            TransitMode.BUS -> {
                val body = RectF(-12f * density, -6.5f * density, 12f * density, 6.5f * density)
                p.color = col
                c.drawRoundRect(body, 3.5f * density, 3.5f * density, p)
                p.color = 0xE6FFFFFF.toInt()
                c.drawRoundRect(RectF(-8f * density, -3.5f * density, 8f * density, 1f * density), 1.5f * density, 1.5f * density, p)
            }
        }
        c.restore()
        return BitmapDescriptorFactory.fromBitmap(bmp)
    }

    private fun vectorWalkerIcon(accentArgb: Int, avatar: WalkerAvatar, phase: Int, facingRight: Boolean): BitmapDescriptor {
        val w = (54 * density).toInt().coerceAtLeast(1)
        val h = (58 * density).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = w * 0.5f
        val groundY = h * 0.72f
        val stepSin = when (phase) {
            1 -> 1f
            3 -> -1f
            else -> 0f
        }
        val lift = kotlin.math.abs(stepSin) * 4f * density
        val shadowScale = if (lift > 0f) 0.80f else 1f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Pulsing motion-track beacon ring beneath the moving walker
        val pulseFrac = (phase % 4) / 3f
        val pulseR = (10f + pulseFrac * 6f) * density
        val pulseAlpha = ((1f - pulseFrac * 0.65f) * 84f).toInt().coerceIn(22, 92)
        p.color = (pulseAlpha shl 24) or (accentArgb and 0x00FFFFFF)
        c.drawCircle(cx, groundY - 1f * density, pulseR, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.6f * density
        p.color = (0x99 shl 24) or (accentArgb and 0x00FFFFFF)
        c.drawCircle(cx, groundY - 1f * density, pulseR, p)
        p.style = Paint.Style.FILL

        p.color = 0x45000000
        c.drawOval(
            RectF(cx - 11f * density * shadowScale, groundY - 2.5f * density, cx + 11f * density * shadowScale, groundY + 2.5f * density),
            p,
        )

        // Contrast halo behind walker so light & dark/satellite tiles stay crisp
        p.style = Paint.Style.FILL
        p.color = 0x5A141311
        c.drawCircle(cx, groundY - 12f * density - lift, 15f * density, p)

        c.save()
        c.translate(cx, groundY - 6f * density - lift)
        c.scale((if (facingRight) 1f else -1f) * density, density)
        val legSwing = stepSin * 4f

        when (avatar) {
            WalkerAvatar.SHIBA -> {
                val fur = 0xFFE88F38.toInt()
                val cream = 0xFFFCF2DB.toInt()
                val scarf = 0xFFE6454D.toInt()
                val ink = 0xFF292421.toInt()

                p.color = fur
                p.strokeWidth = 3.2f; p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
                c.drawLine(-10f, -3f, -15f, -11f + stepSin * 2f, p)
                p.style = Paint.Style.FILL
                c.drawRoundRect(RectF(-12f, -6f, 10f, 6f), 5.5f, 5.5f, p)
                p.color = cream
                c.drawRoundRect(RectF(-7f, 0f, 7f, 6f), 3f, 3f, p)
                p.strokeWidth = 2.8f; p.style = Paint.Style.STROKE
                c.drawLine(-5f, 4f, -5f + legSwing, 10f, p)
                c.drawLine(6f, 4f, 6f - legSwing, 10f, p)
                p.style = Paint.Style.FILL
                p.color = scarf
                c.drawRoundRect(RectF(4f, -7.5f, 11.5f, -2.5f), 2.5f, 2.5f, p)
                p.color = fur
                c.drawRoundRect(RectF(4f, -18f, 19f, -4f), 7f, 7f, p)
                p.color = cream
                c.drawRoundRect(RectF(11f, -12f, 20f, -4.5f), 3.8f, 3.8f, p)
                p.color = fur
                val ear = Path().apply { moveTo(6f, -16f); lineTo(8.5f, -23f); lineTo(12f, -16.5f); close() }
                c.drawPath(ear, p)
                p.color = ink
                c.drawCircle(14.5f, -12.5f, 1.3f, p)
                c.drawCircle(19.2f, -9.5f, 1.4f, p)
            }
            WalkerAvatar.CAT -> {
                val coat = 0xFF4D5973.toInt()
                val cream = 0xFFF5F5FA.toInt()
                val bell = 0xFFF5C440.toInt()
                val ink = 0xFF24262E.toInt()
                p.color = coat
                p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
                c.drawLine(-10f, -2f, -16f, -13f + stepSin * 2f, p)
                p.style = Paint.Style.FILL
                c.drawRoundRect(RectF(-11f, -5.5f, 10f, 5.5f), 5f, 5f, p)
                p.color = cream; p.strokeWidth = 2.6f; p.style = Paint.Style.STROKE
                c.drawLine(-5f, 3.5f, -5f + legSwing, 10f, p)
                c.drawLine(6f, 3.5f, 6f - legSwing, 10f, p)
                p.style = Paint.Style.FILL
                p.color = coat
                c.drawOval(RectF(4.5f, -17.5f, 18.5f, -4.5f), p)
                val ear = Path().apply { moveTo(6f, -15f); lineTo(8f, -23f); lineTo(12f, -16.5f); close() }
                c.drawPath(ear, p)
                p.color = cream
                c.drawOval(RectF(11f, -12f, 18.5f, -5.5f), p)
                p.color = bell
                c.drawCircle(12f, -4.5f, 2.2f, p)
                p.color = ink
                c.drawCircle(14.5f, -12f, 1.3f, p)
            }
            WalkerAvatar.TRAVELER -> {
                val pack = 0xFFC7854D.toInt()
                val skin = 0xFFFCD6B8.toInt()
                val pants = 0xFF334057.toInt()
                p.color = pack
                c.drawRoundRect(RectF(-9.5f, -11f, -2.5f, 0f), 3f, 3f, p)
                p.color = pants; p.strokeWidth = 2.8f; p.strokeCap = Paint.Cap.ROUND; p.style = Paint.Style.STROKE
                c.drawLine(-1f, 1f, -1f - legSwing, 11f, p)
                c.drawLine(2f, 1f, 2f + legSwing, 11f, p)
                p.style = Paint.Style.FILL; p.color = accentArgb
                c.drawRoundRect(RectF(-4f, -11.5f, 6f, 1.5f), 4.5f, 4.5f, p)
                p.color = skin
                c.drawOval(RectF(-3.5f, -22.5f, 7.5f, -11.5f), p)
                p.color = accentArgb
                c.drawRoundRect(RectF(-3.5f, -23f, 10f, -18f), 2f, 2f, p)
            }
        }
        c.restore()
        return BitmapDescriptorFactory.fromBitmap(bmp)
    }

    private fun sizeFor(visits: Int) = when { visits >= 8 -> 30; visits >= 3 -> 26; else -> 24 }

    private fun icon(
        color: Int,
        sizeDp: Int,
        highlighted: Boolean,
        darkTheme: Boolean,
        badgeText: String,
        label: String,
    ): PinIcon {
        val key = "$color|$sizeDp|$highlighted|$darkTheme|$badgeText|$label"
        iconCache.get(key)?.let { return it }

        val effSize = if (highlighted) sizeDp + 8 else sizeDp
        val pad = (if (highlighted) 9 else 5) * density
        val r = effSize * density / 2f
        val glyph = badgeText.ifBlank { "¥" }

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11f * density
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val hasLabel = label.isNotBlank()
        val labelPadX = 7f * density
        val labelPadY = 3.5f * density
        val fmLabel = textPaint.fontMetrics
        val labelTextH = fmLabel.descent - fmLabel.ascent
        val pillH = if (hasLabel) labelTextH + labelPadY * 2 else 0f
        val pillW = if (hasLabel) (textPaint.measureText(label) + labelPadX * 2).coerceAtMost(172f * density) else 0f
        val gap = if (hasLabel) 3f * density else 0f

        val circleSpan = 2f * (r + pad)
        val width = maxOf(circleSpan, pillW + 8f * density).toInt().coerceAtLeast(1)
        val height = (circleSpan + gap + pillH + (if (hasLabel) 4f * density else 0f)).toInt().coerceAtLeast(1)

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = width / 2f
        val cy = pad + r

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (highlighted) {
            p.color = (0x4D shl 24) or (color and 0x00FFFFFF)
            c.drawCircle(cx, cy, r + 5.5f * density, p)
        }
        p.color = 0x38282018
        p.setShadowLayer(3.2f * density, 0f, 1.4f * density, 0x45282018)
        c.drawCircle(cx, cy, r, p)
        p.clearShadowLayer()

        // Stationery sticker / wax-seal outer rim adapted for light & dark maps + inner debossed highlight
        p.color = if (darkTheme) 0xFF2B2722.toInt() else 0xFFFFFDF9.toInt()
        c.drawCircle(cx, cy, r, p)
        p.color = color
        c.drawCircle(cx, cy, r - 2.6f * density, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 0.9f * density
        p.color = if (darkTheme) 0x4DF4EFE6 else 0x38FFFFFF
        c.drawCircle(cx, cy, r - 3.6f * density, p)
        p.style = Paint.Style.FILL

        val brightFill = ColorUtils.calculateLuminance(color) > 0.42
        p.color = if (brightFill) 0xFF1F1612.toInt() else 0xFFFFFFFF.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = if (glyph.length >= 2) r * 0.80f else r * 0.95f
        val fm = p.fontMetrics
        c.drawText(glyph, cx, cy - (fm.ascent + fm.descent) / 2f, p)

        if (hasLabel) {
            val pillTop = cy + r + gap
            val pillRect = RectF(cx - pillW / 2f, pillTop, cx + pillW / 2f, pillTop + pillH)
            val corner = pillH / 2f
            p.color = if (darkTheme) 0xF0211F1B.toInt() else 0xF7FAF7F0.toInt()
            p.setShadowLayer(2.5f * density, 0f, 1f * density, 0x33282018)
            c.drawRoundRect(pillRect, corner, corner, p)
            p.clearShadowLayer()

            p.style = Paint.Style.STROKE
            p.strokeWidth = 0.9f * density
            p.color = if (darkTheme) 0x3DF4EFE6 else 0x243A3228
            c.drawRoundRect(pillRect, corner, corner, p)
            p.style = Paint.Style.FILL

            textPaint.color = if (darkTheme) 0xFFF4EFE6.toInt() else 0xFF1E1C18.toInt()
            val textBaseY = pillTop + pillH / 2f - (fmLabel.ascent + fmLabel.descent) / 2f
            c.drawText(label, cx, textBaseY, textPaint)
        }

        val anchorY = (cy / height.toFloat()).coerceIn(0.1f, 0.9f)
        return PinIcon(BitmapDescriptorFactory.fromBitmap(bmp), anchorY).also {
            iconCache.put(key, it)
        }
    }
}
