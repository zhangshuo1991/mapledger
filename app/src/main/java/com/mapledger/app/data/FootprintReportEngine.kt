package com.mapledger.app.data

import androidx.compose.runtime.Immutable
import com.mapledger.app.place.GeoPoint
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class FootprintScope(val label: String) {
    WEEK("近7天"),
    MONTH("本月"),
    ALL("全部"),
}

enum class PersonaRarity(val code: String) {
    CLASSIC("R"),
    RARE("SR"),
    LEGENDARY("SSR"),
}

@Immutable
data class PersonaPalette(
    val primaryArgb: Long,
    val secondaryArgb: Long,
    val badgeTintArgb: Long,
)

@Immutable
data class ConsumptionPersona(
    val id: String,
    val badge: String,
    val rarity: PersonaRarity,
    val tagline: String,
    val narrative: String,
    val palette: PersonaPalette,
)

@Immutable
data class FootprintMetric(
    val id: String,
    val label: String,
    val value: String,
)

@Immutable
data class FootprintCategoryShare(
    val category: Category,
    val label: String,
    val percent: Int,
    val amountText: String,
)

@Immutable
data class FootprintTimelineEntry(
    val id: String,
    val index: Int,
    val placeId: String,
    val placeName: String,
    val subtitle: String,
    val category: Category,
    val note: String,
    val badge: String,
    val isOnline: Boolean,
    val replayStopIndex: Int?,
)

@Immutable
data class ReplayStop(
    val expenseId: Long,
    val placeId: String,
    val placeName: String,
    val category: Category,
    val amountCents: Long,
    val createdAt: Long,
    val note: String,
    val point: GeoPoint,
    val transitMode: TransitMode? = null,
    val destPlaceName: String = "",
    val destPoint: GeoPoint? = null,
    val tripCode: String = "",
) {
    val displayTitle: String
        get() = if (transitMode != null && destPlaceName.isNotBlank()) "$placeName → $destPlaceName" else placeName
}

@Immutable
data class ReplayState(
    val stops: List<ReplayStop>,
    val currentIndex: Int = 0,
    val playing: Boolean = false,
    val showHud: Boolean = false,
)

@Immutable
data class FootprintReport(
    val id: String,
    val scope: FootprintScope,
    val isSample: Boolean,
    val periodText: String,
    val persona: ConsumptionPersona,
    val metrics: List<FootprintMetric>,
    val categories: List<FootprintCategoryShare>,
    val timeline: List<FootprintTimelineEntry>,
    val stops: List<ReplayStop>,
    val totalDistanceMeters: Double,
    val isEmpty: Boolean,
    val hasOtherScopeData: Boolean,
) {
    val shareTextFallback: String
        get() = buildString {
            appendLine("📍 MapLedger 足迹报告 · ${persona.badge} [${persona.rarity.code}]")
            appendLine(persona.narrative)
            timeline.forEachIndexed { idx, entry ->
                val tag = if (entry.isOnline) "[线上]" else ""
                appendLine("${idx + 1}. ${entry.placeName}$tag (${entry.subtitle})")
            }
        }.trimEnd()
}

object FootprintReportEngine {
    private val dayFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

    fun resolveInitialScope(allExpenses: List<Expense>, billingStartDay: Int, nowMs: Long = System.currentTimeMillis()): FootprintScope {
        val monthItems = filterExpenses(allExpenses, FootprintScope.MONTH, billingStartDay, nowMs)
        if (monthItems.isNotEmpty()) return FootprintScope.MONTH
        if (allExpenses.isNotEmpty()) return FootprintScope.ALL
        return FootprintScope.MONTH
    }

    fun filterExpenses(
        allExpenses: List<Expense>,
        scope: FootprintScope,
        billingStartDay: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Expense> = when (scope) {
        FootprintScope.WEEK -> {
            val cutoff = nowMs - 7L * 86_400_000L
            allExpenses.filter { it.createdAt >= cutoff }
        }
        FootprintScope.MONTH -> {
            val (from, to) = currentBillingMonth(billingStartDay, nowMs).bounds(billingStartDay)
            allExpenses.filter { it.createdAt in from until to }
        }
        FootprintScope.ALL -> allExpenses
    }

    fun build(
        allExpenses: List<Expense>,
        scope: FootprintScope,
        billingStartDay: Int,
        sampleMode: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): FootprintReport {
        val isSample = sampleMode && allExpenses.isEmpty()
        val scoped = if (isSample) sampleWalkExpenses(nowMs) else filterExpenses(allExpenses, scope, billingStartDay, nowMs)

        if (scoped.isEmpty()) {
            return FootprintReport(
                id = UUID.randomUUID().toString(),
                scope = scope,
                isSample = false,
                periodText = scope.label,
                persona = ConsumptionPersona(
                    id = "empty_foot",
                    badge = "等待第一枚足迹",
                    rarity = PersonaRarity.CLASSIC,
                    tagline = "地图正在等你点亮第一站",
                    narrative = "这一时间范围暂无记录，可切换“全部”查看历史消费，或一键体验上海示例漫游。",
                    palette = PersonaPalette(0xFF388EF5, 0xFF706BF0, 0xFF388EF5),
                ),
                metrics = emptyList(),
                categories = emptyList(),
                timeline = emptyList(),
                stops = emptyList(),
                totalDistanceMeters = 0.0,
                isEmpty = true,
                hasOtherScopeData = allExpenses.isNotEmpty(),
            )
        }

        val sortedAll = scoped.sortedBy { it.createdAt }
        val ordered = sortedAll.takeLast(25)
        val summaries = aggregateSummaries(sortedAll)
        val summaryMap = summaries.associateBy { it.placeId }

        val totalCents = sortedAll.sumOf { it.amountCents }.coerceAtLeast(1L)
        val onlineCents = sortedAll.filter { it.isOnline }.sumOf { it.amountCents }
        val onlinePct = if (onlineCents > 0L) ((onlineCents * 100.0) / totalCents).roundToInt().coerceIn(0, 100) else 0
        val offlinePct = 100 - onlinePct
        val avgCents = totalCents / sortedAll.size.coerceAtLeast(1)
        val uniquePlaces = sortedAll.map { it.placeId }.toSet().size
        val uniqueOfflinePlaces = sortedAll.filter { !it.isOnline }.map { it.placeId }.toSet().size

        val byCat = sortedAll.groupBy { Category.of(it.category) }
            .map { (cat, list) -> cat to list.sumOf { it.amountCents } }
            .sortedByDescending { it.second }

        val topCat = byCat.firstOrNull()?.first ?: Category.OTHER
        val topCatPct = (((byCat.firstOrNull()?.second ?: 0L) * 100.0) / totalCents).roundToInt()
        val favPlace = summaries.maxByOrNull { it.visits }

        val cal = Calendar.getInstance(Locale.CHINA)
        val lateNightCount = sortedAll.count { e ->
            cal.timeInMillis = e.createdAt
            val hr = cal.get(Calendar.HOUR_OF_DAY)
            hr >= 21 || hr <= 3
        }

        val coffeeKeys = listOf("咖啡", "coffee", "星巴克", "starbucks", "瑞幸", "luckin", "奶茶", "茶", "拿铁", "美式", "manner")
        val coffeeTeaCount = sortedAll.count { e ->
            val hay = "${e.placeName} ${e.note} ${e.placeType}".lowercase()
            coffeeKeys.any { hay.contains(it) }
        }

        var offlineIdx = 0
        val stops = mutableListOf<ReplayStop>()
        val timeline = mutableListOf<FootprintTimelineEntry>()

        ordered.forEachIndexed { idx, e ->
            val cat = Category.of(e.category)
            val sub = "${formatDay(e.createdAt)} · ¥${formatYuan(e.amountCents)}"
            val visits = summaryMap[e.placeId]?.visits ?: 1
            when {
                e.isOnline -> timeline.add(
                    FootprintTimelineEntry(
                        id = "${e.id}_$idx",
                        index = idx + 1,
                        placeId = e.placeId,
                        placeName = e.displayPlaceTitle,
                        subtitle = sub,
                        category = cat,
                        note = e.note,
                        badge = "线上",
                        isOnline = true,
                        replayStopIndex = null,
                    )
                )
                e.isMapped -> {
                    val stopIdx = offlineIdx++
                    val tm = e.parsedTransitMode
                    val destPt = if (tm != null && (kotlin.math.abs(e.destLat) > 0.0001 || kotlin.math.abs(e.destLng) > 0.0001)) {
                        GeoPoint(e.destLat, e.destLng)
                    } else null
                    stops.add(
                        ReplayStop(
                            expenseId = e.id,
                            placeId = e.placeId,
                            placeName = e.placeName,
                            category = cat,
                            amountCents = e.amountCents,
                            createdAt = e.createdAt,
                            note = e.note,
                            point = GeoPoint(e.lat, e.lng),
                            transitMode = tm,
                            destPlaceName = e.destPlaceName,
                            destPoint = destPt,
                            tripCode = e.tripCode,
                        )
                    )
                    val badgeText = when {
                        tm != null -> if (e.tripCode.isBlank()) tm.shortLabel else "${tm.shortLabel}·${e.tripCode}"
                        visits > 1 -> "来过${visits}次"
                        else -> cat.label
                    }
                    timeline.add(
                        FootprintTimelineEntry(
                            id = "${e.id}_$idx",
                            index = idx + 1,
                            placeId = e.placeId,
                            placeName = e.displayPlaceTitle,
                            subtitle = sub,
                            category = cat,
                            note = e.note,
                            badge = badgeText,
                            isOnline = false,
                            replayStopIndex = stopIdx,
                        )
                    )
                }
                else -> timeline.add(
                    FootprintTimelineEntry(
                        id = "${e.id}_$idx",
                        index = idx + 1,
                        placeId = e.placeId,
                        placeName = e.displayPlaceTitle,
                        subtitle = sub,
                        category = cat,
                        note = e.note,
                        badge = "未标坐标",
                        isOnline = false,
                        replayStopIndex = null,
                    )
                )
            }
        }

        val (totalDistM, maxSpanM) = computeSpatialDistances(stops)
        val flightCount = sortedAll.count { it.parsedTransitMode == TransitMode.FLIGHT }
        val trainCount = sortedAll.count { it.parsedTransitMode == TransitMode.TRAIN }

        val firstDay = formatDay(sortedAll.first().createdAt)
        val lastDay = formatDay(sortedAll.last().createdAt)
        val periodText = when {
            isSample -> "上海示例漫游"
            sortedAll.size == 1 -> firstDay
            else -> "$firstDay → $lastDay"
        }

        val persona = evaluatePersona(
            isSample = isSample,
            count = sortedAll.size,
            totalCents = totalCents,
            avgCents = avgCents,
            onlinePct = onlinePct,
            uniquePlaces = uniquePlaces,
            uniqueOfflinePlaces = uniqueOfflinePlaces,
            topCat = topCat,
            topCatPct = topCatPct,
            favPlace = favPlace,
            lateNightCount = lateNightCount,
            coffeeTeaCount = coffeeTeaCount,
            flightCount = flightCount,
            trainCount = trainCount,
            totalDistM = totalDistM,
            maxSpanM = maxSpanM,
            latestPlaceName = sortedAll.last().displayPlaceTitle,
        )

        val secondMetric = if (onlineCents > 0L) {
            FootprintMetric("mix", "线上 / 线下", "$onlinePct% / $offlinePct%")
        } else {
            FootprintMetric("places", "笔数 / 地点", "${sortedAll.size}笔·${uniquePlaces}处")
        }
        val thirdMetric = if (totalDistM >= 200.0) {
            FootprintMetric("dist", "漫游里程", formatDist(totalDistM))
        } else {
            FootprintMetric("avg", "单笔均值", "¥${formatYuan(avgCents)}")
        }
        val metrics = listOf(
            FootprintMetric("total", "累计消费", "¥${formatYuan(totalCents)}"),
            secondMetric,
            thirdMetric,
        )

        val categories = byCat.map { (cat, cents) ->
            FootprintCategoryShare(
                category = cat,
                label = cat.label,
                percent = ((cents * 100.0) / totalCents).roundToInt().coerceAtLeast(1),
                amountText = "¥${formatYuan(cents)}",
            )
        }

        return FootprintReport(
            id = UUID.randomUUID().toString(),
            scope = scope,
            isSample = isSample,
            periodText = periodText,
            persona = persona,
            metrics = metrics,
            categories = categories,
            timeline = timeline,
            stops = stops,
            totalDistanceMeters = totalDistM,
            isEmpty = false,
            hasOtherScopeData = allExpenses.isNotEmpty(),
        )
    }

    private fun aggregateSummaries(expenses: List<Expense>): List<PlaceSummary> =
        expenses.groupBy { it.placeId }.values.mapNotNull { list ->
            val latest = list.maxByOrNull { it.createdAt } ?: return@mapNotNull null
            PlaceSummary(
                placeId = latest.placeId,
                placeName = latest.placeName,
                placeType = latest.placeType,
                category = latest.category,
                lat = latest.lat,
                lng = latest.lng,
                visits = list.size,
                totalCents = list.sumOf { it.amountCents },
                lastAt = latest.createdAt,
                isOnline = list.any { it.isOnline },
                hasCoord = list.any { !it.isOnline && it.hasCoord },
            )
        }

    private fun computeSpatialDistances(stops: List<ReplayStop>): Pair<Double, Double> {
        var total = 0.0
        val coords = mutableListOf<GeoPoint>()
        stops.forEachIndexed { idx, s ->
            coords.add(s.point)
            s.destPoint?.let { d ->
                total += s.point.distanceTo(d)
                coords.add(d)
            }
            if (idx > 0) {
                val prev = stops[idx - 1].destPoint ?: stops[idx - 1].point
                total += prev.distanceTo(s.point)
            }
        }
        var maxSpan = 0.0
        for (i in coords.indices) {
            for (j in i + 1 until coords.size) {
                val d = coords[i].distanceTo(coords[j])
                if (d > maxSpan) maxSpan = d
            }
        }
        return total to maxSpan
    }

    private fun evaluatePersona(
        isSample: Boolean,
        count: Int,
        totalCents: Long,
        avgCents: Long,
        onlinePct: Int,
        uniquePlaces: Int,
        uniqueOfflinePlaces: Int,
        topCat: Category,
        topCatPct: Int,
        favPlace: PlaceSummary?,
        lateNightCount: Int,
        coffeeTeaCount: Int,
        flightCount: Int,
        trainCount: Int,
        totalDistM: Double,
        maxSpanM: Double,
        latestPlaceName: String,
    ): ConsumptionPersona {
        val avgText = "¥${formatYuan(avgCents.coerceAtLeast(1L))}"
        val lateRatio = lateNightCount.toDouble() / count.coerceAtLeast(1)
        val coffeeRatio = coffeeTeaCount.toDouble() / count.coerceAtLeast(1)
        val favHint = when {
            favPlace != null && favPlace.visits > 1 -> {
                val verb = if (favPlace.isOnline) "最常下单" else "最常光顾"
                "$verb「${favPlace.placeName}」（${favPlace.visits}次）"
            }
            latestPlaceName.isNotBlank() -> "最近打卡「$latestPlaceName」"
            else -> "足迹刚刚点亮"
        }

        if (isSample) {
            return ConsumptionPersona(
                "sample_walk", "上海示例足迹", PersonaRarity.LEGENDARY,
                "从武康路咖啡馆一路漫步到外滩江畔",
                "共串联 4 处经典街区坐标，重心落在「${topCat.label}」（占 $topCatPct%），单笔均价 $avgText。",
                PersonaPalette(0xFF24A8F5, 0xFF705CF5, 0xFF298FF5),
            )
        }
        if (flightCount >= 1 && (totalDistM >= 300_000.0 || flightCount >= 2)) {
            return ConsumptionPersona(
                "cloud_flyer", "云端常旅客", PersonaRarity.LEGENDARY,
                "穿云越海，把城市连成自己的航线网",
                "累计飞行 $flightCount 段航程，总行程跨越 ${formatDist(totalDistM)}，单笔均价 $avgText。",
                PersonaPalette(0xFF1A85FA, 0xFF3DD6F0, 0xFF1A85FA),
            )
        }
        if (trainCount >= 2 || (trainCount >= 1 && totalDistM >= 150_000.0)) {
            return ConsumptionPersona(
                "rail_voyager", "铁道漫游家", PersonaRarity.LEGENDARY,
                "窗外风景飞驰，双城生活自由切换",
                "累计乘坐火车/高铁 $trainCount 次，漫游总里程达 ${formatDist(totalDistM)}，$favHint。",
                PersonaPalette(0xFF5C57F0, 0xFF24B8E0, 0xFF5C57F0),
            )
        }
        if (lateRatio >= 0.35 && count >= 2) {
            return ConsumptionPersona(
                "night_owl", "深夜放毒家", PersonaRarity.LEGENDARY,
                "霓虹亮起之后，才是城市生活的主场",
                "有 $lateNightCount 笔消费发生在 21 点后的夜色里，偏爱「${topCat.label}」（$topCatPct%），$favHint。",
                PersonaPalette(0xFF7547F0, 0xFFEB3DA8, 0xFF7A4DEB),
            )
        }
        if (coffeeTeaCount >= 2 && coffeeRatio >= 0.30) {
            return ConsumptionPersona(
                "coffee_alchemist", "早咖续命师", PersonaRarity.RARE,
                "咖啡因与微甜，是每天准时启动的燃料",
                "累计 $coffeeTeaCount 次打卡饮品/咖啡场景，单笔均价 $avgText，$favHint。",
                PersonaPalette(0xFFC7702E, 0xFFF5B852, 0xFFC7702E),
            )
        }
        if (maxSpanM >= 12_000.0 || totalDistM >= 20_000.0) {
            return ConsumptionPersona(
                "cross_city_nomad", "跨城漫游者", PersonaRarity.LEGENDARY,
                "脚步横跨街区与城市边界，地图为你拉长视野",
                "累计漫游 ${formatDist(totalDistM)}，跨越 $uniqueOfflinePlaces 处坐标，$favHint。",
                PersonaPalette(0xFF0FADB8, 0xFF2ED68F, 0xFF0F9EAD),
            )
        }
        if (onlinePct >= 70) {
            return ConsumptionPersona(
                "online_hunter", "线上剁手侠", PersonaRarity.RARE,
                "指尖下单比出门更快，好物精准送达",
                "线上渠道占比高达 $onlinePct%，主力花在「${topCat.label}」（$topCatPct%），单笔均价 $avgText。",
                PersonaPalette(0xFFEB3D7A, 0xFFFA8552, 0xFFE63D75),
            )
        }
        if (onlinePct in 30..69 && count >= 4) {
            return ConsumptionPersona(
                "dual_channel", "双栖生活家", PersonaRarity.RARE,
                "烟火小店与云端好物一个都不落下",
                "线上占 $onlinePct%、线下占 ${100 - onlinePct}%，重心集中在「${topCat.label}」，单笔均价 $avgText。",
                PersonaPalette(0xFF5766F0, 0xFF24C7BD, 0xFF5766F0),
            )
        }
        if (favPlace != null && favPlace.visits >= 3) {
            return ConsumptionPersona(
                "neighborhood_regular", "街区老熟客", PersonaRarity.RARE,
                "老板都认识你的偏好，熟门熟路最有归属感",
                "高频重访「${favPlace.placeName}」（${favPlace.visits} 次），主力分类「${topCat.label}」占 $topCatPct%。",
                PersonaPalette(0xFFE08F24, 0xFFF56157, 0xFFDB8524),
            )
        }
        if (uniqueOfflinePlaces >= 5) {
            return ConsumptionPersona(
                "city_explorer", "城市探索家", PersonaRarity.LEGENDARY,
                "不走寻常路，用每一笔消费绘制独家城市图鉴",
                "已点亮 $uniqueOfflinePlaces 个线下据点、跨越 ${formatDist(totalDistM)}，单笔均价 $avgText。",
                PersonaPalette(0xFF1A8FF5, 0xFF38DBD1, 0xFF1A85F0),
            )
        }
        if (topCat == Category.EDU && topCatPct >= 35) {
            return ConsumptionPersona(
                "bookish_wanderer", "书香漫步者", PersonaRarity.RARE,
                "把预算投给知识与灵感，步履自带静气",
                "「教育/阅读」占比高达 $topCatPct%，$favHint，单笔均价 $avgText。",
                PersonaPalette(0xFF29948A, 0xFFD6A83D, 0xFF29948A),
            )
        }
        if (topCat == Category.FUN && topCatPct >= 35) {
            return ConsumptionPersona(
                "pleasure_seeker", "微醺享乐派", PersonaRarity.LEGENDARY,
                "懂得用电影、演出和聚会给生活调亮色彩",
                "娱乐消费占比 $topCatPct%，总支出 ¥${formatYuan(totalCents)}，$favHint。",
                PersonaPalette(0xFF9E47F0, 0xFFF557A3, 0xFF9E47F0),
            )
        }
        if (avgCents >= 20_000L) {
            return ConsumptionPersona(
                "quality_connoisseur", "品质犒赏家", PersonaRarity.LEGENDARY,
                "重质不重量，每一次出手都是对体验的投资",
                "单笔均价达到 $avgText，主攻「${topCat.label}」（$topCatPct%），$favHint。",
                PersonaPalette(0xFFDBA338, 0xFFEB5C85, 0xFFD1942E),
            )
        }
        if (avgCents <= 3_500L && count >= 4) {
            return ConsumptionPersona(
                "smart_saver", "精算生活官", PersonaRarity.CLASSIC,
                "小额高频，花得明白又从容",
                "累计 $count 笔把单笔均价控制在 $avgText，集中在「${topCat.label}」，$favHint。",
                PersonaPalette(0xFF1AAD85, 0xFF42C7E0, 0xFF1AA37A),
            )
        }
        return when (topCat) {
            Category.FOOD -> ConsumptionPersona(
                "foodie_cruiser", "味蕾巡游者", PersonaRarity.CLASSIC,
                "街头巷尾的香气，就是最好的路标",
                "「餐饮」以 $topCatPct% 稳居重心，累计穿梭 $uniquePlaces 处，$favHint。",
                PersonaPalette(0xFFF07533, 0xFFF5B83D, 0xFFEB702E),
            )
            Category.SHOPPING -> ConsumptionPersona(
                "treasure_hunter", "灵感淘货家", PersonaRarity.CLASSIC,
                "逛出好心情，总能把喜欢的东西带回家",
                "「购物」占比 $topCatPct%，单笔均价 $avgText，$favHint。",
                PersonaPalette(0xFFE6578A, 0xFFC26BF0, 0xFFE6578A),
            )
            Category.TRANSPORT, Category.HOTEL -> ConsumptionPersona(
                "urban_strider", "都市行者", PersonaRarity.CLASSIC,
                "总在去往下一站的路上，风里都有自由感",
                "「${topCat.label}」占比 $topCatPct%，已点亮 $uniquePlaces 处落脚点，$favHint。",
                PersonaPalette(0xFF3394EB, 0xFF5CCCE0, 0xFF3394EB),
            )
            Category.HEALTH, Category.LIFE -> ConsumptionPersona(
                "mindful_keeper", "治愈生活家", PersonaRarity.CLASSIC,
                "把日子照顾得舒舒服服，细水长流最有力量",
                "主力落在「${topCat.label}」（$topCatPct%），单笔均价 $avgText，$favHint。",
                PersonaPalette(0xFF3DAD7A, 0xFF8AD675, 0xFF3DAD7A),
            )
            else -> ConsumptionPersona(
                "first_trailblazer", "初探足迹官", PersonaRarity.CLASSIC,
                "地图上留下的每个坐标，都在记录真实生活",
                "共记下 $count 笔消费（累计 ¥${formatYuan(totalCents)}），重心在「${topCat.label}」，$favHint。",
                PersonaPalette(0xFF387AEB, 0xFF7A61EB, 0xFF387AEB),
            )
        }
    }

    fun sampleWalkExpenses(nowMs: Long = System.currentTimeMillis()): List<Expense> = listOf(
        Expense(1001L, 3800L, Category.FOOD.name, "sample:1", "武康路角落咖啡", "咖啡厅", 31.2116, 121.4377, nowMs - 6 * 3600_000L, "冰拿铁"),
        Expense(1002L, 6800L, Category.EDU.name, "sample:2", "安福路独立书店", "书店", 31.2138, 121.4414, nowMs - 4 * 3600_000L, "建筑随笔"),
        Expense(1003L, 14600L, Category.FOOD.name, "sample:3", "巨鹿路小酒馆", "西餐厅", 31.2211, 121.4545, nowMs - 2 * 3600_000L),
        Expense(1004L, 2400L, Category.FUN.name, "sample:4", "外滩江畔漫步道", "观景点", 31.2397, 121.4906, nowMs - 3600_000L),
    )

    private fun formatYuan(cents: Long): String {
        val yuan = cents / 100
        val rem = kotlin.math.abs(cents % 100)
        return if (rem == 0L) yuan.toString() else "$yuan.${"%02d".format(Locale.US, rem).trimEnd('0')}"
    }

    private fun formatDay(ms: Long): String = dayFmt.get()!!.format(Date(ms))

    private fun formatDist(meters: Double): String =
        if (meters >= 1000.0) String.format(Locale.US, "%.1fkm", meters / 1000.0) else "${meters.roundToInt()}m"
}
