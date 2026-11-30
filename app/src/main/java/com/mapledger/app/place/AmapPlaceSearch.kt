package com.mapledger.app.place

import java.util.Locale

import android.content.Context
import android.util.LruCache
import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.core.PoiItem
import com.amap.api.services.geocoder.GeocodeResult
import com.amap.api.services.geocoder.GeocodeSearch
import com.amap.api.services.geocoder.RegeocodeQuery
import com.amap.api.services.geocoder.RegeocodeResult
import com.amap.api.services.help.Inputtips
import com.amap.api.services.help.InputtipsQuery
import com.amap.api.services.help.Tip
import com.amap.api.services.poisearch.PoiResult
import com.amap.api.services.poisearch.PoiSearch
import com.mapledger.app.data.Category
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

class PlaceSearchException(val code: Int) : Exception("Amap search error $code")

/** Nearby POIs from Amap Web services via the Android search SDK. Results are cached per ~100m grid cell. */
class AmapPlaceSearch(context: Context) : PlaceSearch {
    companion object {
        var SEARCH_TIMEOUT_MS = 25_000L
        /** Per-step timeout for keyword (type-ahead) search; nearby search keeps the longer [SEARCH_TIMEOUT_MS]. */
        const val KEYWORD_STEP_TIMEOUT_MS = 8_000L
        const val KEYWORD_TOTAL_BUDGET_MS = 12_000L
    }
    private val ctx = context.applicationContext
    private val cache = LruCache<String, List<PoiItem>>(32)

    // Consumer-relevant classes only: food, shopping, life, leisure, health, hotel, scenic, edu/culture, transport.
    private val types = "050000|060000|070000|080000|090000|100000|110000|140000|150000"

    override suspend fun nearby(center: GeoPoint, radiusM: Int): List<Place> {
        val key = String.format(Locale.US, "%.3f,%.3f,%d", center.lat, center.lng, radiusM)
        val items = cache.get(key) ?: search(center, radiusM).also { cache.put(key, it) }
        return items.map { it.toPlace(center) }.sortedBy { it.distanceM }
    }

    override suspend fun searchKeyword(keyword: String, center: GeoPoint?, city: String): List<Place> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val startedAt = System.currentTimeMillis()

        val collected = LinkedHashMap<String, Place>()
        fun addAll(list: List<Place>) {
            for (p in list) {
                collected.putIfAbsent(p.id, p)
            }
        }

        // 1. Bounded distance-sorted POI search around current map/user center (50km).
        if (center != null) {
            val nearbyMatches = attempt { keywordPoiSearch(q, center, "", radiusM = 50_000) }.orEmpty()
            addAll(nearbyMatches.mapNotNull { item ->
                val ll = item.latLonPoint ?: return@mapNotNull null
                val p = GeoPoint(ll.latitude, ll.longitude)
                item.toPlace(center).copy(distanceM = center.distanceTo(p).roundToInt())
            })
        }

        // 2. If few nearby hits (e.g. searching another city/district), supplement with city/nationwide POI & Inputtips.
        if (collected.size < 5 && withinBudget(startedAt)) {
            val widePoi = attempt { keywordPoiSearch(q, null, city, radiusM = 0) }.orEmpty()
            addAll(widePoi.mapNotNull { item ->
                val ll = item.latLonPoint ?: return@mapNotNull null
                val p = GeoPoint(ll.latitude, ll.longitude)
                item.toPlace(center ?: p).copy(
                    distanceM = center?.distanceTo(p)?.roundToInt() ?: item.distance.coerceAtLeast(0),
                )
            })
        }
        if (collected.size < 5 && withinBudget(startedAt)) {
            val tips = attempt { inputTipsSearch(q, city) }.orEmpty()
            addAll(tips.mapNotNull { it.toPlace(center) })
        }

        val results = collected.values.toList()
        return if (center != null) results.sortedBy { it.distanceM } else results
    }

    override suspend fun searchNationwide(keyword: String): List<Place> {
        val q = keyword.trim()
        if (q.isEmpty()) return emptyList()
        val startedAt = System.currentTimeMillis()
        val collected = LinkedHashMap<String, Place>()
        val widePoi = attempt { keywordPoiSearch(q, null, "", radiusM = 0) }.orEmpty()
        for (item in widePoi) {
            val ll = item.latLonPoint ?: continue
            val p = GeoPoint(ll.latitude, ll.longitude)
            collected.putIfAbsent("amap:${item.poiId}", item.toPlace(p))
        }
        if (collected.size < 8 && withinBudget(startedAt)) {
            val tips = attempt { inputTipsSearch(q, "") }.orEmpty()
            for (t in tips) {
                t.toPlace(null)?.let { collected.putIfAbsent(it.id, it) }
            }
        }
        return collected.values.toList()
    }

    /**
     * Runs one search step: a step timeout or SDK error just yields null (so the next fallback can run), but a real
     * cancellation (the user typed again / left the screen) propagates immediately instead of being swallowed.
     */
    private suspend inline fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (e: TimeoutCancellationException) {
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Keyword search is type-ahead: stop adding fallback steps once the whole search has taken this long. */
    private fun withinBudget(startedAt: Long) = System.currentTimeMillis() - startedAt < KEYWORD_TOTAL_BUDGET_MS

    private suspend fun keywordPoiSearch(
        keyword: String,
        center: GeoPoint?,
        city: String,
        radiusM: Int,
    ): List<PoiItem> = withTimeout(KEYWORD_STEP_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            val query = PoiSearch.Query(keyword, "", city).apply {
                pageSize = 25
                pageNum = 1
                isDistanceSort = center != null
                extensions = PoiSearch.EXTENSIONS_BASE
            }
            val search = PoiSearch(ctx, query)
            if (center != null && radiusM > 0) {
                search.bound = PoiSearch.SearchBound(LatLonPoint(center.lat, center.lng), radiusM, true)
            }
            search.setOnPoiSearchListener(object : PoiSearch.OnPoiSearchListener {
                override fun onPoiSearched(result: PoiResult?, code: Int) {
                    if (!cont.isActive) return
                    if (code == 1000) cont.resume(result?.pois?.toList().orEmpty())
                    else cont.resumeWithException(PlaceSearchException(code))
                }
                override fun onPoiItemSearched(item: PoiItem?, code: Int) {}
            })
            search.searchPOIAsyn()
        }
    }

    private suspend fun inputTipsSearch(keyword: String, city: String): List<Tip> = withTimeout(KEYWORD_STEP_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            val query = InputtipsQuery(keyword, city).apply {
                cityLimit = false
            }
            val inputTips = Inputtips(ctx, query)
            inputTips.setInputtipsListener { tipList, code ->
                if (!cont.isActive) return@setInputtipsListener
                if (code == 1000) cont.resume(tipList.orEmpty())
                else cont.resumeWithException(PlaceSearchException(code))
            }
            inputTips.requestInputtipsAsyn()
        }
    }

    private suspend fun search(center: GeoPoint, radiusM: Int): List<PoiItem> = withTimeout(SEARCH_TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            val query = PoiSearch.Query("", types, "").apply {
                pageSize = 40
                pageNum = 1
                isDistanceSort = true
                extensions = PoiSearch.EXTENSIONS_BASE
            }
            val t0 = System.currentTimeMillis()
            val search = PoiSearch(ctx, query)
            search.bound = PoiSearch.SearchBound(LatLonPoint(center.lat, center.lng), radiusM, true)
            search.setOnPoiSearchListener(object : PoiSearch.OnPoiSearchListener {
                override fun onPoiSearched(result: PoiResult?, code: Int) {
                    android.util.Log.i("MapLedger", "poi callback code=$code n=${result?.pois?.size} after ${System.currentTimeMillis() - t0}ms")
                    if (!cont.isActive) return
                    if (code == 1000) cont.resume(result?.pois?.toList().orEmpty())
                    else cont.resumeWithException(PlaceSearchException(code))
                }
                override fun onPoiItemSearched(item: PoiItem?, code: Int) {}
            })
            search.searchPOIAsyn()
        }
    }

    override suspend fun describe(point: GeoPoint): Place {
        val (label, matchedCategory, country) = runCatching {
            withTimeout(12_000) {
                suspendCancellableCoroutine<Triple<String, Category, String>> { cont ->
                    val gs = GeocodeSearch(ctx)
                    gs.setOnGeocodeSearchListener(object : GeocodeSearch.OnGeocodeSearchListener {
                        override fun onRegeocodeSearched(r: RegeocodeResult?, code: Int) {
                            if (!cont.isActive) return
                            android.util.Log.i("MapLedger", "regeo callback code=$code")
                            val a = r?.regeocodeAddress
                            val nearPoi = a?.pois?.firstOrNull { !it.title.isNullOrBlank() && it.distance in 0..80 }
                            val street = a?.streetNumber?.street?.takeIf { it.isNotBlank() }
                            val number = a?.streetNumber?.number?.takeIf { it.isNotBlank() }
                            val streetFull = street?.let { if (number != null) "$it$number" else it }
                            val road = a?.roads?.firstOrNull { !it.name.isNullOrBlank() }?.name
                            val name = when {
                                nearPoi != null -> nearPoi.title.orEmpty()
                                !a?.aois.isNullOrEmpty() -> a!!.aois.first().aoiName.orEmpty()
                                !a?.building.isNullOrBlank() -> a!!.building.orEmpty()
                                streetFull != null -> streetFull
                                road != null -> road
                                !a?.neighborhood.isNullOrBlank() -> a!!.neighborhood.orEmpty()
                                !a?.township.isNullOrBlank() -> a!!.township.orEmpty()
                                else -> ""
                            }
                            val cat = nearPoi?.let { AmapCategoryMapper.map(it.typeCode) } ?: Category.OTHER
                            val iso = a?.countryCode.orEmpty()
                            cont.resume(Triple(name, cat, iso))
                        }
                        override fun onGeocodeSearched(r: GeocodeResult?, code: Int) {}
                    })
                    gs.getFromLocationAsyn(RegeocodeQuery(LatLonPoint(point.lat, point.lng), 200f, GeocodeSearch.AMAP))
                }
            }
        }.getOrNull() ?: Triple("", Category.OTHER, "")
        return Place(
            id = String.format(Locale.US, "pin:%.5f,%.5f", point.lat, point.lng),
            name = label.ifBlank { String.format(Locale.US, "%.5f, %.5f", point.lat, point.lng) },
            typeName = "",
            typeCode = "",
            category = matchedCategory,
            point = point,
            distanceM = 0,
            isCustom = true,
            countryCode = country,
        )
    }

    override suspend fun byId(id: String, fallbackName: String, point: GeoPoint): Place {
        val item = runCatching {
            withTimeout(8_000) {
                suspendCancellableCoroutine<PoiItem?> { cont ->
                    val s = PoiSearch(ctx, PoiSearch.Query("", "", ""))
                    s.setOnPoiSearchListener(object : PoiSearch.OnPoiSearchListener {
                        override fun onPoiSearched(result: PoiResult?, code: Int) {}
                        override fun onPoiItemSearched(item: PoiItem?, code: Int) {
                            if (cont.isActive) cont.resume(if (code == 1000) item else null)
                        }
                    })
                    s.searchPOIIdAsyn(id)
                }
            }
        }.getOrNull()
        return item?.toPlace(point) ?: Place(
            id = "amap:$id", name = fallbackName, typeName = "", typeCode = "",
            category = Category.OTHER, point = point, distanceM = 0,
        )
    }

    private fun PoiItem.toPlace(from: GeoPoint): Place {
        val p = GeoPoint(latLonPoint.latitude, latLonPoint.longitude)
        val typeLeaf = typeDes?.split(';')?.lastOrNull().orEmpty()
        return Place(
            id = "amap:$poiId",
            name = title.orEmpty(),
            typeName = typeLeaf,
            typeCode = typeCode.orEmpty(),
            category = AmapCategoryMapper.map(typeCode),
            point = p,
            distanceM = if (distance > 0) distance else from.distanceTo(p).roundToInt(),
            address = snippet.orEmpty(),
        )
    }

    private fun Tip.toPlace(from: GeoPoint?): Place? {
        val ll = point ?: return null
        val p = GeoPoint(ll.latitude, ll.longitude)
        val id = poiID?.takeIf { it.isNotBlank() }?.let { "amap:$it" } ?: String.format(Locale.US, "pin:%.5f,%.5f", p.lat, p.lng)
        return Place(
            id = id,
            name = name.orEmpty(),
            typeName = district.orEmpty(),
            typeCode = typeCode.orEmpty(),
            category = AmapCategoryMapper.map(typeCode),
            point = p,
            distanceM = from?.distanceTo(p)?.roundToInt() ?: 0,
            address = address.orEmpty(),
        )
    }
}
