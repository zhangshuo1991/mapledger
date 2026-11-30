package com.mapledger.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

/** Weather ambience shown on the map (easter egg). */
enum class WeatherKind { CLEAR, RAIN, FOG, SNOW }

/** Hidden manual override from Settings; LIVE follows the real weather. */
enum class WeatherPreview(val label: String) { LIVE("实时"), RAIN("雨"), FOG("雾"), SNOW("雪"), OFF("关") }

data class WeatherNow(val kind: WeatherKind, val intensity: Float, val code: Int, val tempC: Double?, val fetchedAt: Long)

object WeatherCodes {
    /** WMO weather interpretation codes (as used by Open-Meteo) → ambience. */
    fun kindOf(code: Int): WeatherKind = when (code) {
        in 51..67, in 80..82, in 95..99 -> WeatherKind.RAIN
        45, 48 -> WeatherKind.FOG
        in 71..77, 85, 86 -> WeatherKind.SNOW
        else -> WeatherKind.CLEAR
    }

    /** 0.35 (light) … 1.0 (heavy / storm). */
    fun intensityOf(code: Int): Float = when (code) {
        51, 56, 61, 66, 71, 77, 80, 85 -> 0.4f
        53, 63, 73, 81, 45 -> 0.7f
        55, 57, 65, 67, 75, 82, 86, 48, in 95..99 -> 1f
        else -> 0.6f
    }

    fun parse(json: String, now: Long): WeatherNow? = runCatching {
        val cur = JSONObject(json).getJSONObject("current")
        val code = cur.getInt("weather_code")
        val t = if (cur.has("temperature_2m")) cur.getDouble("temperature_2m") else null
        WeatherNow(kindOf(code), intensityOf(code), code, t, now)
    }.getOrNull()
}

/**
 * Fetches current weather from Open-Meteo (free, no API key). Only a coarse location
 * (rounded to 0.1°, ≈10 km) is sent; nothing about the ledger.
 */
class WeatherService {
    suspend fun fetch(lat: Double, lng: Double): WeatherNow? = withContext(Dispatchers.IO) {
        val la = (lat * 10).roundToInt() / 10.0
        val lo = (lng * 10).roundToInt() / 10.0
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f&current=weather_code,temperature_2m,is_day",
            la, lo,
        )
        runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                WeatherCodes.parse(body, System.currentTimeMillis())
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
