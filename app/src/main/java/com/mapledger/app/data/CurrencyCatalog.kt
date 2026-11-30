package com.mapledger.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DecimalFormat
import kotlin.math.roundToLong

data class CurrencyInfo(
    val code: String,
    val symbol: String,
    val nameZh: String,
    val zeroDecimals: Boolean,
    val baseUnitsPerUsd: Double,
)

/**
 * Pure-local multi-currency catalog + offline-safe FX cache.
 * Ships built-in baseline rates and optionally refreshes silently when online.
 */
object CurrencyCatalog {
    val all: List<CurrencyInfo> = listOf(
        CurrencyInfo("CNY", "¥", "人民币", false, 7.25),
        CurrencyInfo("USD", "$", "美元", false, 1.00),
        CurrencyInfo("EUR", "€", "欧元", false, 0.92),
        CurrencyInfo("GBP", "£", "英镑", false, 0.79),
        CurrencyInfo("JPY", "¥", "日元", true, 154.0),
        CurrencyInfo("HKD", "HK$", "港币", false, 7.78),
        CurrencyInfo("MXN", "MX$", "墨西哥比索", false, 20.1),
        CurrencyInfo("COP", "COL$", "哥伦比亚比索", true, 4350.0),
        CurrencyInfo("ARS", "AR$", "阿根廷比索", false, 1005.0),
        CurrencyInfo("CLP", "CL$", "智利比索", true, 975.0),
        CurrencyInfo("KRW", "₩", "韩元", true, 1395.0),
        CurrencyInfo("SGD", "S$", "新加坡元", false, 1.34),
        CurrencyInfo("AUD", "A$", "澳元", false, 1.54),
        CurrencyInfo("CAD", "C$", "加元", false, 1.40),
        CurrencyInfo("TWD", "NT$", "新台币", false, 32.4),
    )

    private val byCode: Map<String, CurrencyInfo> = all.associateBy { it.code }
    private val plainFmt = ThreadLocal.withInitial { DecimalFormat("#,##0") }
    private val decFmt = ThreadLocal.withInitial { DecimalFormat("#,##0.00") }

    fun normalize(raw: String?): String {
        val up = raw?.trim()?.uppercase().orEmpty()
        return if (up in byCode) up else "CNY"
    }

    fun info(code: String?): CurrencyInfo = byCode[normalize(code)] ?: byCode.getValue("CNY")

    fun symbolFor(code: String?): String = info(code).symbol

    fun currencyForCountryCode(iso2: String?): String? = when (iso2?.trim()?.uppercase()) {
        "CN", "CHN" -> "CNY"
        "US", "USA", "PR", "EC", "SV", "PA" -> "USD"
        "ES", "FR", "DE", "IT", "PT", "NL", "BE", "AT", "IE", "FI", "GR" -> "EUR"
        "GB", "UK" -> "GBP"
        "JP" -> "JPY"
        "HK" -> "HKD"
        "MO" -> "HKD"
        "TW" -> "TWD"
        "KR" -> "KRW"
        "MX" -> "MXN"
        "CO" -> "COP"
        "AR" -> "ARS"
        "CL" -> "CLP"
        "SG" -> "SGD"
        "AU" -> "AUD"
        "CA" -> "CAD"
        else -> null
    }

    /** Computes FX multiplier converting 1 major unit of [fromCode] into [toCode] using [ratesPerUsd]. */
    fun rate(
        fromCode: String,
        toCode: String,
        ratesPerUsd: Map<String, Double> = emptyMap(),
    ): Double {
        val from = normalize(fromCode)
        val to = normalize(toCode)
        if (from == to) return 1.0
        val fromPerUsd = ratesPerUsd[from] ?: info(from).baseUnitsPerUsd
        val toPerUsd = ratesPerUsd[to] ?: info(to).baseUnitsPerUsd
        if (fromPerUsd <= 0.0 || toPerUsd <= 0.0) return 1.0
        return toPerUsd / fromPerUsd
    }

    fun convertCents(
        originalCents: Long,
        fromCode: String,
        toCode: String,
        ratesPerUsd: Map<String, Double> = emptyMap(),
    ): Long {
        if (originalCents <= 0L) return 0L
        val r = rate(fromCode, toCode, ratesPerUsd)
        return (originalCents.toDouble() * r).roundToLong().coerceAtLeast(1L)
    }

    fun formatOriginal(cents: Long, code: String?): String {
        val c = info(code)
        val abs = kotlin.math.abs(cents)
        val sign = if (cents < 0) "-" else ""
        val num = if (c.zeroDecimals) {
            plainFmt.get()!!.format(abs / 100L)
        } else {
            decFmt.get()!!.format(abs / 100.0)
        }
        return "$sign${c.symbol}$num"
    }

    /** Threshold in original currency cents above which the low-friction Installment pill can surface. */
    fun installmentThresholdCents(code: String?): Long = when (normalize(code)) {
        "CNY" -> 50_000L
        "USD", "EUR", "GBP", "AUD", "CAD", "SGD" -> 10_000L
        "HKD", "TWD" -> 50_000L
        "JPY" -> 1_000_000L
        "KRW" -> 10_000_000L
        "MXN" -> 150_000L
        "COP", "CLP" -> 30_000_000L
        "ARS" -> 10_000_000L
        else -> 50_000L
    }
}

class FxRateStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    @Volatile
    private var cached: Map<String, Double> = loadCached()

    fun ratesSnapshot(): Map<String, Double> = cached

    fun lastUpdatedMillis(): Long = prefs.getLong(K_UPDATED_AT, 0L)

    fun rate(fromCode: String, toCode: String): Double =
        CurrencyCatalog.rate(fromCode, toCode, cached)

    fun convertCents(originalCents: Long, fromCode: String, toCode: String): Long =
        CurrencyCatalog.convertCents(originalCents, fromCode, toCode, cached)

    suspend fun refreshIfStale(force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        val last = prefs.getLong(K_UPDATED_AT, 0L)
        if (!force && now - last < REFRESH_TTL_MS && cached.isNotEmpty()) return true
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(FX_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "GET"
                }
                val body = try {
                    if (conn.responseCode !in 200..299) return@runCatching false
                    conn.inputStream.bufferedReader().use { it.readText() }
                } finally {
                    conn.disconnect()
                }
                val json = JSONObject(body)
                val ratesObj = json.optJSONObject("rates") ?: return@runCatching false
                val next = HashMap<String, Double>()
                for (item in CurrencyCatalog.all) {
                    val v = ratesObj.optDouble(item.code, Double.NaN)
                    if (!v.isNaN() && v > 0.0) next[item.code] = v
                }
                if (next.isEmpty()) return@runCatching false
                cached = next
                val saveJson = JSONObject()
                next.forEach { (k, v) -> saveJson.put(k, v) }
                prefs.edit()
                    .putString(K_RATES_JSON, saveJson.toString())
                    .putLong(K_UPDATED_AT, System.currentTimeMillis())
                    .apply()
                true
            }.getOrDefault(false)
        }
    }

    private fun loadCached(): Map<String, Double> {
        val raw = prefs.getString(K_RATES_JSON, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = HashMap<String, Double>()
            obj.keys().forEach { k ->
                val v = obj.optDouble(k, Double.NaN)
                if (!v.isNaN() && v > 0.0) map[k] = v
            }
            map
        }.getOrDefault(emptyMap())
    }

    companion object {
        private const val PREFS_NAME = "mapledger_fx"
        private const val K_RATES_JSON = "rates_json"
        private const val K_UPDATED_AT = "updated_at"
        private const val REFRESH_TTL_MS = 12 * 3600_000L
        private const val FX_URL = "https://open.er-api.com/v6/latest/USD"
    }
}
