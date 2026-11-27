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
        sb.append("id,time,placeId,placeName,placeType,category,amountYuan,amountCents,lat,lng,note\n")
        for (e in expenses) {
            val cat = Category.of(e.category).label
            val time = isoFmt.get()!!.format(Date(e.createdAt))
            val yuan = String.format(Locale.US, "%.2f", e.amountCents / 100.0)
            sb.append(e.id).append(',')
                .append(csvCell(time)).append(',')
                .append(csvCell(e.placeId)).append(',')
                .append(csvCell(e.placeName)).append(',')
                .append(csvCell(e.placeType)).append(',')
                .append(csvCell(cat)).append(',')
                .append(yuan).append(',')
                .append(e.amountCents).append(',')
                .append(e.lat).append(',')
                .append(e.lng).append(',')
                .append(csvCell(e.note)).append('\n')
        }
        return sb.toString()
    }

    fun exportToJson(expenses: List<Expense>): String {
        val arr = JSONArray()
        for (e in expenses) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("createdAt", e.createdAt)
                    put("time", isoFmt.get()!!.format(Date(e.createdAt)))
                    put("placeId", e.placeId)
                    put("placeName", e.placeName)
                    put("placeType", e.placeType)
                    put("category", e.category)
                    put("categoryLabel", Category.of(e.category).label)
                    put("amountCents", e.amountCents)
                    put("lat", e.lat)
                    put("lng", e.lng)
                    put("note", e.note)
                }
            )
        }
        return JSONObject().apply {
            put("app", "MapLedger")
            put("version", 2)
            put("count", expenses.size)
            put("expenses", arr)
        }.toString(2)
    }

    private fun csvCell(v: String): String {
        val needsQuote = v.contains(',') || v.contains('"') || v.contains('\n') || v.contains('\r')
        return if (!needsQuote) v else "\"${v.replace("\"", "\"\"")}\""
    }
}
