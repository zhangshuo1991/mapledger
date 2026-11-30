package com.mapledger.app.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Coordinate-system rules shared by Android and iOS (`CoordinateSystem` in ios/MapLedger/Services/LocationService.swift mirrors this file).
 *
 * Stored coordinates are always "map-native": GCJ-02 inside mainland China (what AMap and Apple MapKit's China maps
 * use) and WGS-84 everywhere else, including Hong Kong, Macau and Taiwan.
 */
object CoordSystem {
    const val GCJ02 = "GCJ-02"
    const val WGS84 = "WGS-84"

    // [north, west, south, east] boxes approximating mainland China, minus neighbours and HK / Macau / Taiwan.
    private val inside = arrayOf(
        doubleArrayOf(49.2204, 79.4462, 42.8899, 96.3300),
        doubleArrayOf(54.1415, 109.6872, 39.3742, 135.0002),
        doubleArrayOf(42.8899, 73.1246, 29.5297, 124.143255),
        doubleArrayOf(29.5297, 82.9684, 26.7186, 97.0352),
        doubleArrayOf(29.5297, 97.0253, 20.414096, 124.367395),
        doubleArrayOf(20.414096, 107.975793, 17.871542, 111.744104),
    )
    private val outside = arrayOf(
        doubleArrayOf(25.398623, 119.921265, 21.785006, 122.497559), // Taiwan
        doubleArrayOf(22.284000, 101.865200, 20.098800, 106.665000), // Laos / north Vietnam
        doubleArrayOf(21.542200, 106.452500, 20.487800, 108.051000), // north Vietnam coast
        doubleArrayOf(55.817500, 109.032300, 50.325700, 119.127000), // Russia / Mongolia
        doubleArrayOf(55.817500, 127.456800, 49.557400, 137.022700), // Russia
        doubleArrayOf(44.892200, 131.266200, 42.569200, 137.022700), // Russia / Korea
        doubleArrayOf(22.500000, 113.835000, 22.150000, 114.440000), // Hong Kong
        doubleArrayOf(22.220000, 113.520000, 22.100000, 113.600000), // Macau
        doubleArrayOf(24.560000, 118.200000, 24.380000, 118.500000), // Kinmen (Taiwan-administered)
    )

    private fun inBox(b: DoubleArray, lat: Double, lng: Double) = lat <= b[0] && lng >= b[1] && lat >= b[2] && lng <= b[3]

    /** True when [lat]/[lng] is in mainland China, where maps use GCJ-02. */
    fun isMainlandChina(lat: Double, lng: Double): Boolean =
        inside.any { inBox(it, lat, lng) } && outside.none { inBox(it, lat, lng) }

    fun systemFor(lat: Double, lng: Double): String = if (isMainlandChina(lat, lng)) GCJ02 else WGS84

    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    /** WGS-84 → GCJ-02 inside mainland China; unchanged elsewhere. */
    fun wgs84ToGcj02(lat: Double, lng: Double): Pair<Double, Double> {
        if (!isMainlandChina(lat, lng)) return lat to lng
        val (dLat, dLng) = delta(lat, lng)
        return (lat + dLat) to (lng + dLng)
    }

    /** GCJ-02 → WGS-84 (iterative inverse, < 0.5 m error) inside mainland China; unchanged elsewhere. */
    fun gcj02ToWgs84(lat: Double, lng: Double): Pair<Double, Double> {
        if (!isMainlandChina(lat, lng)) return lat to lng
        var wLat = lat
        var wLng = lng
        repeat(10) {
            val (gLat, gLng) = wLat + delta(wLat, wLng).first to wLng + delta(wLat, wLng).second
            val eLat = gLat - lat
            val eLng = gLng - lng
            wLat -= eLat
            wLng -= eLng
            if (abs(eLat) < 1e-9 && abs(eLng) < 1e-9) return wLat to wLng
        }
        return wLat to wLng
    }

    private fun delta(lat: Double, lng: Double): Pair<Double, Double> {
        var dLat = transformLat(lng - 105.0, lat - 35.0)
        var dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return dLat to dLng
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
