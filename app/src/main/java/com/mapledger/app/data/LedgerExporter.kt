package com.mapledger.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Exports ledger expenses to UTF-8 BOM CSV or structured JSON. */
object LedgerExporter {
    private val isoFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA) }

    fun exportToCsv(expenses: List<Expense>): String {
        val sb = StringBuilder("\uFEFF")
        sb.append("id,time,scene,placeId,placeName,placeType,category,currencyCode,originalAmount,fxRate,installment,amountYuan,amountCents,lat,lng,note,transitMode,tripCode,destPlaceName,destLat,destLng,hasCoord,coordSystem\n")
        for (e in expenses) {
            val cat = Category.of(e.category).label
            val scene = when {
                e.isTransit -> "出行"
                e.isOnline -> "线上"
                e.hasCoord -> "线下"
                else -> "无坐标"
            }
            val time = isoFmt.get()!!.format(Date(e.createdAt))
            val yuan = String.format(Locale.US, "%.2f", e.amountCents / 100.0)
            val orig = String.format(Locale.US, "%.2f", e.effectiveOriginalCents / 100.0)
            val inst = if (e.isInstallment) "${e.installmentIndex}/${e.installmentTotal}" else ""
            sb.append(e.id).append(',')
                .append(csvCell(time)).append(',')
                .append(scene).append(',')
                .append(csvCell(e.placeId)).append(',')
                .append(csvCell(e.placeName)).append(',')
                .append(csvCell(e.placeType)).append(',')
                .append(csvCell(cat)).append(',')
                .append(csvCell(e.currencyCode)).append(',')
                .append(orig).append(',')
                .append(String.format(Locale.US, "%.4f", e.fxRateSnapshot)).append(',')
                .append(csvCell(inst)).append(',')
                .append(yuan).append(',')
                .append(e.amountCents).append(',')
                .append(if (e.isMapped) e.lat.toString() else "").append(',')
                .append(if (e.isMapped) e.lng.toString() else "").append(',')
                .append(csvCell(e.note)).append(',')
                .append(csvCell(e.transitMode)).append(',')
                .append(csvCell(e.tripCode)).append(',')
                .append(csvCell(e.destPlaceName)).append(',')
                .append(if (e.isTransit) e.destLat.toString() else "").append(',')
                .append(if (e.isTransit) e.destLng.toString() else "").append(',')
                .append(if (e.hasCoord) "1" else "0").append(',')
                .append(if (e.isMapped || e.isTransit) CoordSystem.systemFor(e.lat, e.lng) else "").append('\n')
        }
        return sb.toString()
    }

    fun exportToJson(expenses: List<Expense>): String {
        val arr = JSONArray()
        for (e in expenses) {
            val scene = when {
                e.isTransit -> "出行"
                e.isOnline -> "线上"
                e.hasCoord -> "线下"
                else -> "无坐标"
            }
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("createdAt", e.createdAt)
                    put("time", isoFmt.get()!!.format(Date(e.createdAt)))
                    put("isOnline", e.isOnline)
                    put("hasCoord", e.hasCoord)
                    put("showOnMap", e.showOnMap)
                    put("scene", scene)
                    put("transitMode", e.transitMode)
                    put("tripCode", e.tripCode)
                    put("placeId", e.placeId)
                    put("placeName", e.placeName)
                    put("destPlaceName", e.destPlaceName)
                    put("placeType", e.placeType)
                    put("category", e.category)
                    put("categoryLabel", Category.of(e.category).label)
                    put("currencyCode", e.currencyCode)
                    put("originalAmountCents", e.effectiveOriginalCents)
                    put("fxRateSnapshot", e.fxRateSnapshot)
                    put("installmentGroupId", e.installmentGroupId)
                    put("installmentIndex", e.installmentIndex)
                    put("installmentTotal", e.installmentTotal)
                    put("installmentFeeCents", e.installmentFeeCents)
                    put("amountCents", e.amountCents)
                    put("lat", e.lat)
                    put("lng", e.lng)
                    put("destLat", e.destLat)
                    put("destLng", e.destLng)
                    put("note", e.note)
                    if (e.isMapped || e.isTransit) put("coordSystem", CoordSystem.systemFor(e.lat, e.lng))
                }
            )
        }
        return JSONObject().apply {
            put("app", "MapLedger")
            put("version", 5)
            put("coordSystemNote", "GCJ-02 in mainland China, WGS-84 elsewhere (map-native)")
            put("count", expenses.size)
            put("expenses", arr)
        }.toString(2)
    }

    /**
     * RFC-4180 quoting plus spreadsheet formula-injection protection: cells starting with = + - @ (or tab / CR) are
     * prefixed with an apostrophe so Excel / Numbers / Sheets treat them as text.
     */
    internal fun csvCell(raw: String): String {
        val v = if (raw.isNotEmpty() && raw[0] in FORMULA_LEAD) "'$raw" else raw
        val needsQuote = v.contains(',') || v.contains('"') || v.contains('\n') || v.contains('\r')
        return if (!needsQuote) v else "\"${v.replace("\"", "\"\"")}\""
    }

    private val FORMULA_LEAD = charArrayOf('=', '+', '-', '@', '\t', '\r')
}
