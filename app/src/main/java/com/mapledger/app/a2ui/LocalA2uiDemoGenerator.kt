package com.mapledger.app.a2ui

import com.mapledger.app.data.Category
import com.mapledger.app.data.Expense
import com.mapledger.app.data.PlaceSummary
import com.mapledger.app.place.GeoPoint
import com.mapledger.app.ui.components.formatMoney
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class UnifiedLocalResult(
    val rawLines: List<String>,
    val messages: List<A2uiMessage>,
    val stops: List<ReplayStop> = emptyList(),
)

/**
 * Generates a concise, unified A2UI v0.9 JSONL stream (short <=8-char persona chip, KPI metrics,
 * category bar, and chronological trajectory stops) without verbose AI prose.
 */
object LocalA2uiDemoGenerator {
    private val dayFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

    fun generateUnified(
        expenses: List<Expense>,
        summaries: List<PlaceSummary>,
        includeNotes: Boolean = true,
        useSampleWalk: Boolean = false,
    ): UnifiedLocalResult {
        val workingExpenses = if (useSampleWalk && expenses.isEmpty()) sampleWalkExpenses() else expenses
        val workingSummaries = if (useSampleWalk && summaries.isEmpty()) sampleWalkSummaries(workingExpenses) else summaries

        if (workingExpenses.isEmpty()) {
            val lines = buildEmptyWelcomeLines()
            return UnifiedLocalResult(lines, lines.mapNotNull(A2uiParser::parseLine))
        }

        val ordered = workingExpenses.sortedBy { it.createdAt }.takeLast(20)
        val stops = ordered.map { e ->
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

        val totalCents = ordered.sumOf { it.amountCents }.coerceAtLeast(1L)
        val avgCents = totalCents / ordered.size.coerceAtLeast(1)
        val uniquePlaces = ordered.map { it.placeId }.toSet().size

        val byCat = ordered.groupBy { Category.of(it.category) }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }
            .toList()
            .sortedByDescending { it.second }

        val topCat = byCat.first().first
        val shortTag = when {
            useSampleWalk && expenses.isEmpty() -> "上海示例足迹"
            uniquePlaces >= 5 -> "城市探索家"
            else -> "${topCat.label}常客"
        }

        val catBarItems = byCat.map { (c, cents) ->
            mapOf(
                "category" to c.name,
                "label" to c.label,
                "percent" to (cents * 100.0 / totalCents).roundToInt().coerceAtLeast(1),
                "amount" to "¥${formatMoney(cents, trimZeros = true)}",
            )
        }

        val shareReport = buildString {
            appendLine("📍 MapLedger 消费足迹 · $shortTag")
            appendLine("累计 ¥${formatMoney(totalCents, trimZeros = true)} · ${ordered.size} 笔 · $uniquePlaces 处")
            ordered.forEachIndexed { i, e ->
                appendLine("${i + 1}. ${e.placeName} (${dayFmt.get()!!.format(Date(e.createdAt))} · ¥${formatMoney(e.amountCents, trimZeros = true)})")
            }
        }.trim()

        val sid = "story_unified"
        val rootChildren = mutableListOf("u_tag", "u_metrics", "u_catbar", "u_hdr")
        val comps = JSONArray().apply {
            put(comp("root", "Column", children = rootChildren))
            put(comp("u_tag", "Chip", props = mapOf("label" to shortTag, "tone" to "accent")))
            put(comp("u_metrics", "MetricRow", props = mapOf("items" to listOf(
                mapOf("label" to "累计消费", "value" to "¥${formatMoney(totalCents, trimZeros = true)}"),
                mapOf("label" to "笔数 / 地点", "value" to "${ordered.size}笔·${uniquePlaces}处"),
                mapOf("label" to "单笔均值", "value" to "¥${formatMoney(avgCents, trimZeros = true)}"),
            ))))
            put(comp("u_catbar", "CategoryBar", props = mapOf("items" to catBarItems)))
            put(comp("u_hdr", "Text", props = mapOf("text" to "消费时间轴", "variant" to "caption")))
        }

        stops.forEachIndexed { idx, s ->
            val cid = "stop_$idx"
            rootChildren.add(cid)
            val visits = workingSummaries.firstOrNull { it.placeId == s.placeId }?.visits ?: 1
            val sub = "${dayFmt.get()!!.format(Date(s.createdAt))} · ¥${formatMoney(s.amountCents, trimZeros = true)}"
            comps.put(
                comp(
                    cid, "PlaceCard",
                    props = mapOf(
                        "placeId" to s.placeId,
                        "title" to "${idx + 1}. ${s.placeName}",
                        "subtitle" to sub,
                        "category" to s.category.name,
                        "note" to s.note,
                        "badge" to if (visits > 1) "来过${visits}次" else s.category.label,
                        "lat" to s.point.lat,
                        "lng" to s.point.lng,
                    ),
                    action = A2uiAction("replay.jumpTo", mapOf("index" to idx)),
                )
            )
        }

        rootChildren.add("u_actions")
        comps.put(comp("u_actions", "ActionRow", children = listOf("u_share")))
        comps.put(comp("u_share", "Button", props = mapOf("label" to "分享报告", "primary" to true),
            action = A2uiAction("share.text", mapOf("text" to shareReport))))

        comps.put(0, comp("root", "Column", children = rootChildren))

        val routeCoords = stops.map { mapOf("lat" to it.point.lat, "lng" to it.point.lng) }
        val placeIds = stops.map { it.placeId }.distinct()
        val lines = listOf(
            msgCreateSurface(sid),
            msgUpdateDataModel(sid, mapOf("routePoints" to routeCoords, "highlightedPlaceIds" to placeIds)),
            msgUpdateComponents(sid, comps),
        )
        return UnifiedLocalResult(lines, lines.mapNotNull(A2uiParser::parseLine), stops = stops)
    }

    private fun buildEmptyWelcomeLines(): List<String> {
        val sid = "story_welcome"
        val comps = JSONArray().apply {
            put(comp("root", "Column", children = listOf("welcome_card")))
            put(comp("welcome_card", "Card", children = listOf("w_title", "w_actions")))
            put(comp("w_title", "Text", props = mapOf("text" to "暂无消费记录，可先预览示例轨迹", "variant" to "h3")))
            put(comp("w_actions", "ActionRow", children = listOf("btn_sample", "btn_close")))
            put(comp("btn_sample", "Button", props = mapOf("label" to "体验上海示例漫游", "primary" to true),
                action = A2uiAction("demo.seed_preview")))
            put(comp("btn_close", "Button", props = mapOf("label" to "去记一笔", "primary" to false),
                action = A2uiAction("map.close_story")))
        }
        return listOf(msgCreateSurface(sid), msgUpdateComponents(sid, comps))
    }

    fun sampleWalkExpenses(): List<Expense> {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        return listOf(
            Expense(1, 3800, Category.FOOD.name, "sample:1", "武康路角落咖啡", "咖啡厅", 31.2116, 121.4377, now - 6 * hour, "冰拿铁"),
            Expense(2, 6800, Category.EDU.name, "sample:2", "安福路独立书店", "书店", 31.2138, 121.4414, now - 4 * hour, "建筑随笔"),
            Expense(3, 14600, Category.FOOD.name, "sample:3", "巨鹿路小酒馆", "西餐厅", 31.2211, 121.4545, now - 2 * hour, ""),
            Expense(4, 2400, Category.FUN.name, "sample:4", "外滩江畔漫步道", "观景点", 31.2397, 121.4906, now - hour, ""),
        )
    }

    fun sampleWalkSummaries(list: List<Expense>): List<PlaceSummary> =
        list.map {
            PlaceSummary(it.placeId, it.placeName, it.placeType, it.category, it.lat, it.lng, 1, it.amountCents, it.createdAt)
        }

    private fun msgCreateSurface(surfaceId: String): String = JSONObject().apply {
        put("version", "v0.9")
        put("createSurface", JSONObject().apply {
            put("surfaceId", surfaceId)
            put("catalogId", A2uiSurfaceState.DEFAULT_CATALOG_ID)
        })
    }.toString()

    private fun msgUpdateDataModel(surfaceId: String, value: Map<String, Any?>): String = JSONObject().apply {
        put("version", "v0.9")
        put("updateDataModel", JSONObject().apply {
            put("surfaceId", surfaceId)
            put("path", "/")
            put("value", toJsonValue(value))
        })
    }.toString()

    private fun msgUpdateComponents(surfaceId: String, components: JSONArray): String = JSONObject().apply {
        put("version", "v0.9")
        put("updateComponents", JSONObject().apply {
            put("surfaceId", surfaceId)
            put("components", components)
        })
    }.toString()

    private fun comp(
        id: String,
        type: String,
        props: Map<String, Any?> = emptyMap(),
        children: List<String> = emptyList(),
        action: A2uiAction? = null,
    ): JSONObject = JSONObject().apply {
        put("id", id)
        put("component", type)
        props.forEach { (k, v) -> put(k, toJsonValue(v)) }
        if (children.isNotEmpty()) put("children", JSONArray(children))
        action?.let { act ->
            put("action", JSONObject().apply {
                put("name", act.name)
                if (act.context.isNotEmpty()) put("context", toJsonValue(act.context))
            })
        }
    }

    private fun toJsonValue(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply { v.forEach { (k, value) -> if (k != null) put(k.toString(), toJsonValue(value)) } }
        is Iterable<*> -> JSONArray().apply { v.forEach { put(toJsonValue(it)) } }
        else -> v
    }
}
