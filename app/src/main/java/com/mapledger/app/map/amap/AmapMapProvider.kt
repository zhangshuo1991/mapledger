package com.mapledger.app.map.amap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.LruCache
import android.view.MotionEvent
import android.view.animation.OvershootInterpolator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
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
import com.mapledger.app.map.*
import com.mapledger.app.place.GeoPoint

private data class PinIcon(val descriptor: BitmapDescriptor, val anchorY: Float)

class AmapMapProvider : MapProvider {
    @Composable
    override fun Map(
        modifier: Modifier,
        initial: GeoPoint,
        darkTheme: Boolean,
        satellite: Boolean,
        pins: List<MapPin>,
        routePoints: List<GeoPoint>,
        movingPoint: GeoPoint?,
        routeColor: Int,
        myLocation: GeoPoint?,
        events: MapEvents,
        onReady: (MapController) -> Unit,
    ) {
        // Defer the (native, heavy) map view creation until after the first frame so the UI chrome appears instantly.
        var create by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { withFrameNanos { }; create = true }
        if (!create) { androidx.compose.foundation.layout.Box(modifier); return }
        MapContent(modifier, initial, darkTheme, satellite, pins, routePoints, movingPoint, routeColor, myLocation, events, onReady)
    }

    @Composable
    private fun MapContent(
        modifier: Modifier,
        initial: GeoPoint,
        darkTheme: Boolean,
        satellite: Boolean,
        pins: List<MapPin>,
        routePoints: List<GeoPoint>,
        movingPoint: GeoPoint?,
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
        LaunchedEffect(pins, darkTheme) { holder.syncPins(pins, darkTheme) }
        LaunchedEffect(routePoints, routeColor) { holder.syncRoute(routePoints, routeColor) }
        LaunchedEffect(movingPoint, routeColor) { holder.setMovingPoint(movingPoint, routeColor) }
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
    private var lastDarkTheme = false
    private val iconCache = LruCache<String, PinIcon>(160)
    private var routeGlow: Polyline? = null
    private var routeCore: Polyline? = null
    private var lastRouteColor = 0
    private var moverMarker: Marker? = null
    private var lastMoverColor = 0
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
    }

    override fun animateTo(point: GeoPoint, zoom: Float?, durationMs: Long) {
        userGesture = false
        val target = LatLng(point.lat, point.lng)
        val update = if (zoom != null) CameraUpdateFactory.newLatLngZoom(target, zoom)
        else CameraUpdateFactory.changeLatLng(target)
        map.animateCamera(update, durationMs, null)
    }

    override fun fitBounds(points: List<GeoPoint>, paddingPx: Int, durationMs: Long) {
        if (points.isEmpty()) return
        if (points.size == 1) {
            animateTo(points.first(), 16.5f, durationMs)
            return
        }
        userGesture = false
        val builder = LatLngBounds.Builder()
        points.forEach { builder.include(LatLng(it.lat, it.lng)) }
        val bounds = runCatching { builder.build() }.getOrNull() ?: return
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx), durationMs, null)
    }

    override fun setTargetAnchor(xPx: Int, yPx: Int) {
        map.setPointToCenter(xPx, yPx)
    }

    override fun bouncePin(placeId: String) {
        val m = markers[placeId] ?: return
        m.setAnimation(ScaleAnimation(0.2f, 1f, 0.2f, 1f).apply {
            setDuration(520)
            setInterpolator(OvershootInterpolator(3f))
        })
        m.startAnimation()
    }

    fun syncRoute(points: List<GeoPoint>, accentArgb: Int) {
        if (points.size < 2) {
            routeGlow?.remove(); routeGlow = null
            routeCore?.remove(); routeCore = null
            return
        }
        val latLngs = points.map { LatLng(it.lat, it.lng) }
        val existingGlow = routeGlow
        val existingCore = routeCore
        if (existingGlow != null && existingCore != null && lastRouteColor == accentArgb) {
            existingGlow.points = latLngs
            existingCore.points = latLngs
            return
        }
        existingGlow?.remove()
        existingCore?.remove()
        lastRouteColor = accentArgb
        val glowArgb = (0x44 shl 24) or (accentArgb and 0x00FFFFFF)
        routeGlow = map.addPolyline(
            PolylineOptions()
                .addAll(latLngs)
                .width(12f * density)
                .color(glowArgb)
                .useGradient(false)
                .lineCapType(PolylineOptions.LineCapType.LineCapRound)
                .lineJoinType(PolylineOptions.LineJoinType.LineJoinRound)
                .zIndex(2f),
        )
        routeCore = map.addPolyline(
            PolylineOptions()
                .addAll(latLngs)
                .width(4.5f * density)
                .color(accentArgb)
                .useGradient(false)
                .lineCapType(PolylineOptions.LineCapType.LineCapRound)
                .lineJoinType(PolylineOptions.LineJoinType.LineJoinRound)
                .zIndex(3f),
        )
    }

    fun setMovingPoint(point: GeoPoint?, accentArgb: Int) {
        if (point == null) {
            moverMarker?.remove(); moverMarker = null
            return
        }
        val ll = LatLng(point.lat, point.lng)
        val existing = moverMarker
        if (existing != null && lastMoverColor == accentArgb) {
            existing.position = ll
            return
        }
        existing?.remove()
        lastMoverColor = accentArgb
        moverMarker = map.addMarker(
            MarkerOptions()
                .position(ll)
                .icon(moverIcon(accentArgb))
                .anchor(0.5f, 0.5f)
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
            val alpha = if (pin.dimmed) 0.40f else 1f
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

    private fun moverIcon(color: Int): BitmapDescriptor {
        val r = 7.5f * density; val halo = 17 * density
        val dim = (2 * halo).toInt()
        val bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); val cx = dim / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = (0x4D shl 24) or (color and 0x00FFFFFF)
        c.drawCircle(cx, cx, halo, p)
        p.color = 0xFFFFFFFF.toInt()
        p.setShadowLayer(3 * density, 0f, 1f * density, 0x44000000)
        c.drawCircle(cx, cx, r + 2.5f * density, p)
        p.clearShadowLayer()
        p.color = color
        c.drawCircle(cx, cx, r, p)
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
        p.color = 0x33000000
        p.setShadowLayer(3 * density, 0f, 1.2f * density, 0x45000000)
        c.drawCircle(cx, cy, r, p)
        p.clearShadowLayer()

        p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(cx, cy, r, p)
        p.color = color
        c.drawCircle(cx, cy, r - 2.4f * density, p)

        p.color = 0xFFFFFFFF.toInt()
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        p.textSize = if (glyph.length >= 2) r * 0.80f else r * 0.95f
        val fm = p.fontMetrics
        c.drawText(glyph, cx, cy - (fm.ascent + fm.descent) / 2f, p)

        if (hasLabel) {
            val pillTop = cy + r + gap
            val pillRect = RectF(cx - pillW / 2f, pillTop, cx + pillW / 2f, pillTop + pillH)
            val corner = pillH / 2f
            p.color = if (darkTheme) 0xEB181A22.toInt() else 0xF5FFFFFF.toInt()
            p.setShadowLayer(2.5f * density, 0f, 1f * density, 0x33000000)
            c.drawRoundRect(pillRect, corner, corner, p)
            p.clearShadowLayer()

            p.style = Paint.Style.STROKE
            p.strokeWidth = 0.9f * density
            p.color = if (darkTheme) 0x3DFFFFFF else 0x1F000000
            c.drawRoundRect(pillRect, corner, corner, p)
            p.style = Paint.Style.FILL

            textPaint.color = if (darkTheme) 0xFFF4F6FA.toInt() else 0xFF14171F.toInt()
            val textBaseY = pillTop + pillH / 2f - (fmLabel.ascent + fmLabel.descent) / 2f
            c.drawText(label, cx, textBaseY, textPaint)
        }

        val anchorY = (cy / height.toFloat()).coerceIn(0.1f, 0.9f)
        return PinIcon(BitmapDescriptorFactory.fromBitmap(bmp), anchorY).also {
            iconCache.put(key, it)
        }
    }
}
