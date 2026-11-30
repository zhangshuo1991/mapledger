package com.mapledger.app.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow
import com.mapledger.app.data.TransitMode
import com.mapledger.app.data.WalkerAvatar
import com.mapledger.app.place.GeoPoint

/** A spending marker drawn on the map: one per place, colored by category. */
data class MapPin(
    val placeId: String,
    val point: GeoPoint,
    val color: Int,
    val visits: Int,
    val dimmed: Boolean = false,
    val highlighted: Boolean = false,
    val label: String = "",
    val badgeText: String = "",
)

data class TransitArc(
    val id: String,
    val from: GeoPoint,
    val to: GeoPoint,
    val mode: TransitMode,
    val colorArgb: Int,
)

/** Animated replay marker (walker or vehicle). Streamed per frame through a StateFlow, not via recomposition. */
data class MoverState(
    val point: GeoPoint,
    val transitMode: TransitMode? = null,
    val facingRight: Boolean = true,
    val angleRad: Float = 0f,
    val altitude: Float = 0.5f,
    val walkTick: Int = 0,
)

/** Imperative handle to the map, created by a [MapProvider]. */
@Stable
interface MapController {
    fun animateTo(point: GeoPoint, zoom: Float? = null, durationMs: Long = 450)
    fun fitBounds(points: List<GeoPoint>, paddingPx: Int = 140, durationMs: Long = 600)
    /** Smooth frame-by-frame motion-track follow camera with 3D pitch. */
    fun followTrack(point: GeoPoint, zoom: Float, tilt: Float = 38f, bearing: Float = 0f)
    /** Reset any 3D pitch/bearing back to flat overhead map view. */
    fun resetTilt(durationMs: Long = 420)
    /** Pixel (in the map view) the camera target sits at; the center pin is drawn at the same spot. */
    fun setTargetAnchor(xPx: Int, yPx: Int)
    /** Play a drop animation on the pin for [placeId] (after saving an expense). */
    fun bouncePin(placeId: String)
    /** Screen position (px, in the map view) of [point], or null when the map can't project yet. */
    fun screenPoint(point: GeoPoint): androidx.compose.ui.geometry.Offset? = null
    /** Hide/show the native marker for [placeId] while a Compose effect stands in for it. */
    fun setPinHidden(placeId: String, hidden: Boolean) {}
    /** Animated cinematic camera move (tilt + bearing) via the SDK's animateCamera. */
    fun cinematicFly(point: GeoPoint, zoom: Float, tilt: Float, bearing: Float, durationMs: Long) {}
    /** Current camera bearing in degrees (0 = north up). */
    fun bearing(): Float = 0f
    /** Grab the currently rendered map as a bitmap (async; null when unsupported). */
    fun snapshot(onResult: (android.graphics.Bitmap?) -> Unit) { onResult(null) }
}

interface MapEvents {
    fun onCameraMoving()
    fun onCameraIdle(target: GeoPoint, byUser: Boolean)
    fun onPinClick(placeId: String)
    fun onPoiClick(poiId: String, name: String, point: GeoPoint)
    fun onMapLongClick(point: GeoPoint) {}
}

/**
 * Pluggable map backend implemented on Android with AMap 3D SDK.
 */
interface MapProvider {
    @Composable
    fun Map(
        modifier: Modifier,
        initial: GeoPoint,
        darkTheme: Boolean,
        satellite: Boolean = false,
        pureMode: Boolean = false,
        pins: List<MapPin>,
        transitArcs: List<TransitArc> = emptyList(),
        routePoints: List<GeoPoint> = emptyList(),
        /** Optional animated trail; when non-empty it replaces [routePoints]. Collected inside the map. */
        routeFlow: StateFlow<List<GeoPoint>>? = null,
        /** Optional animated mover marker, collected inside the map. */
        moverFlow: StateFlow<MoverState?>? = null,
        walkerAvatar: WalkerAvatar = WalkerAvatar.SHIBA,
        routeColor: Int = 0xFF1F6FEB.toInt(),
        myLocation: GeoPoint?,
        events: MapEvents,
        onReady: (MapController) -> Unit,
    )
}

data class LocationResult(val point: GeoPoint, val city: String = "")

interface LocationProvider {
    suspend fun current(): GeoPoint?
    suspend fun currentWithCity(): LocationResult? = current()?.let { LocationResult(it) }
}
