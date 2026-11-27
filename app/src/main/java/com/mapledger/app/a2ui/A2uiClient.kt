package com.mapledger.app.a2ui

import com.mapledger.app.data.Category
import com.mapledger.app.data.Expense
import com.mapledger.app.data.PlaceSummary
import com.mapledger.app.place.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class AgentRequestContext(
    val prompt: String,
    val action: A2uiAction? = null,
    val surfaceId: String? = null,
    val expenses: List<Expense>,
    val summaries: List<PlaceSummary>,
    val center: GeoPoint,
    val includeNotes: Boolean = true,
)

/** HTTP/SSE/NDJSON transport for an external A2UI v0.9 Agent backend. */
class A2uiClient {
    suspend fun fetchRemoteRawLines(
        endpointUrl: String,
        authToken: String,
        request: AgentRequestContext,
    ): List<String> = withContext(Dispatchers.IO) {
        val url = endpointUrl.trim()
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "请先在设置中填写有效的 Agent URL"
        }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/x-ndjson, text/event-stream, application/json")
            if (authToken.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${authToken.trim()}")
            }
        }
        try {
            val payload = buildRequestJson(request).toString()
            conn.outputStream.use { os -> os.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (code !in 200..299) {
                val err = stream?.bufferedReader()?.readText().orEmpty().take(160)
                throw IllegalStateException("HTTP $code${if (err.isNotBlank()) ": $err" else ""}")
            }

            val contentType = conn.contentType.orEmpty().lowercase()
            val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
            val out = ArrayList<String>()
            if (contentType.contains("application/json") && !contentType.contains("ndjson")) {
                val body = reader.readText().trim()
                if (body.startsWith("[")) {
                    val arr = JSONArray(body)
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.toString()?.let(out::add)
                    }
                } else if (body.isNotEmpty()) {
                    out.add(body)
                }
            } else {
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val raw = line?.trim().orEmpty()
                    if (raw.isEmpty() || raw.startsWith(":") || raw == "[DONE]") continue
                    val normalized = if (raw.startsWith("data:")) raw.removePrefix("data:").trim() else raw
                    if (normalized.startsWith("{")) out.add(normalized)
                }
            }
            out
        } finally {
            conn.disconnect()
        }
    }

    fun streamRemote(
        endpointUrl: String,
        authToken: String,
        request: AgentRequestContext,
    ): Flow<A2uiMessage> = flow {
        val lines = fetchRemoteRawLines(endpointUrl, authToken, request)
        lines.mapNotNull(A2uiParser::parseLine).forEach { emit(it) }
    }.flowOn(Dispatchers.IO)

    private fun buildRequestJson(req: AgentRequestContext): JSONObject {
        val recentArr = JSONArray()
        req.expenses.take(80).forEach { e ->
            recentArr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("placeId", e.placeId)
                    put("placeName", e.placeName)
                    put("placeType", e.placeType)
                    put("category", Category.of(e.category).label)
                    put("amountYuan", e.amountCents / 100.0)
                    put("createdAt", e.createdAt)
                    put("lat", e.lat)
                    put("lng", e.lng)
                    if (req.includeNotes && e.note.isNotBlank()) put("note", e.note)
                }
            )
        }
        val summaryArr = JSONArray()
        req.summaries.take(50).forEach { s ->
            summaryArr.put(
                JSONObject().apply {
                    put("placeId", s.placeId)
                    put("placeName", s.placeName)
                    put("category", Category.of(s.category).label)
                    put("visits", s.visits)
                    put("totalYuan", s.totalCents / 100.0)
                    put("lastAt", s.lastAt)
                    put("lat", s.lat)
                    put("lng", s.lng)
                }
            )
        }
        return JSONObject().apply {
            put("protocol", "a2ui/v0.9")
            put("catalogId", A2uiSurfaceState.DEFAULT_CATALOG_ID)
            put("prompt", req.prompt)
            req.surfaceId?.let { put("surfaceId", it) }
            req.action?.let { act ->
                put("userAction", JSONObject().apply {
                    put("name", act.name)
                    put("context", JSONObject(act.context))
                })
            }
            put("context", JSONObject().apply {
                put("center", JSONObject().apply {
                    put("lat", req.center.lat)
                    put("lng", req.center.lng)
                })
                put("placeSummaries", summaryArr)
                put("recentExpenses", recentArr)
            })
        }
    }
}
