package com.mapledger.app.a2ui

import androidx.compose.runtime.Immutable
import com.mapledger.app.data.Category
import com.mapledger.app.place.GeoPoint
import org.json.JSONArray
import org.json.JSONObject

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
)

@Immutable
data class ReplayState(
    val stops: List<ReplayStop>,
    val currentIndex: Int = 0,
    val playing: Boolean = false,
    val segmentProgress: Float = 1f,
)

@Immutable
data class A2uiAction(
    val name: String,
    val context: Map<String, Any?> = emptyMap(),
)

@Immutable
data class A2uiComponent(
    val id: String,
    val type: String,
    val props: Map<String, Any?> = emptyMap(),
    val children: List<String> = emptyList(),
    val action: A2uiAction? = null,
)

sealed interface A2uiMessage {
    data class CreateSurface(val surfaceId: String, val catalogId: String) : A2uiMessage
    data class UpdateComponents(val surfaceId: String, val components: List<A2uiComponent>) : A2uiMessage
    data class UpdateDataModel(val surfaceId: String, val path: String, val value: Any?) : A2uiMessage
    data class DeleteSurface(val surfaceId: String) : A2uiMessage
}

@Immutable
data class A2uiSurfaceState(
    val surfaceId: String,
    val catalogId: String = DEFAULT_CATALOG_ID,
    val components: Map<String, A2uiComponent> = emptyMap(),
    val dataModel: Map<String, Any?> = emptyMap(),
    val rootId: String = "root",
) {
    companion object {
        const val DEFAULT_CATALOG_ID = "mapledger.spatial.v1"
    }
}

/**
 * Parser & reducer for A2UI v0.9 JSONL/SSE messages (`createSurface`, `updateComponents`,
 * `updateDataModel`, `deleteSurface`), with graceful support for v0.8 aliases (`surfaceUpdate`, `dataModelUpdate`).
 */
object A2uiParser {
    private val templateRegex = Regex("""\$\{([^}]+)\}""")

    fun parseLine(rawLine: String): A2uiMessage? {
        var line = rawLine.trim()
        if (line.isEmpty() || line.startsWith(":")) return null
        if (line.startsWith("data:")) {
            line = line.removePrefix("data:").trim()
        }
        if (line.isEmpty() || line == "[DONE]") return null
        if (!line.startsWith("{")) return null

        val root = runCatching { JSONObject(line) }.getOrNull() ?: return null
        return parseObject(root)
    }

    fun parseObject(root: JSONObject): A2uiMessage? {
        root.optJSONObject("createSurface")?.let { cs ->
            val sid = cs.optString("surfaceId", "main").ifBlank { "main" }
            val cid = cs.optString("catalogId", A2uiSurfaceState.DEFAULT_CATALOG_ID)
            return A2uiMessage.CreateSurface(sid, cid)
        }
        root.optJSONObject("beginRendering")?.let { br ->
            val sid = br.optString("surfaceId", "main").ifBlank { "main" }
            val cid = br.optString("catalogId", A2uiSurfaceState.DEFAULT_CATALOG_ID)
            return A2uiMessage.CreateSurface(sid, cid)
        }
        (root.optJSONObject("updateComponents") ?: root.optJSONObject("surfaceUpdate"))?.let { uc ->
            val sid = uc.optString("surfaceId", "main").ifBlank { "main" }
            val arr = uc.optJSONArray("components") ?: JSONArray()
            val list = ArrayList<A2uiComponent>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseComponent(obj)?.let(list::add)
            }
            return A2uiMessage.UpdateComponents(sid, list)
        }
        (root.optJSONObject("updateDataModel") ?: root.optJSONObject("dataModelUpdate"))?.let { ud ->
            val sid = ud.optString("surfaceId", "main").ifBlank { "main" }
            val path = ud.optString("path", "/").ifBlank { "/" }
            val value = if (ud.has("value")) jsonToKotlin(ud.opt("value"))
            else if (ud.has("contents")) parseV08Contents(ud.optJSONArray("contents"))
            else emptyMap<String, Any?>()
            return A2uiMessage.UpdateDataModel(sid, path, value)
        }
        root.optJSONObject("deleteSurface")?.let { ds ->
            val sid = ds.optString("surfaceId", "main").ifBlank { "main" }
            return A2uiMessage.DeleteSurface(sid)
        }
        return null
    }

    private fun parseComponent(obj: JSONObject): A2uiComponent? {
        val id = obj.optString("id", "").trim()
        if (id.isEmpty()) return null

        val rawComp = obj.opt("component")
        val type: String
        val propsObj: JSONObject
        if (rawComp is JSONObject) {
            val firstKey = rawComp.keys().asSequence().firstOrNull() ?: return null
            type = firstKey
            propsObj = rawComp.optJSONObject(firstKey) ?: JSONObject()
        } else {
            type = obj.optString("component", obj.optString("type", "")).trim()
            if (type.isEmpty()) return null
            propsObj = obj
        }

        val props = LinkedHashMap<String, Any?>()
        val keys = propsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "id" || k == "component" || k == "type" || k == "children" || k == "action") continue
            props[k] = jsonToKotlin(propsObj.opt(k))
        }

        val children = ArrayList<String>()
        val childrenArr = propsObj.optJSONArray("children") ?: obj.optJSONArray("children")
        if (childrenArr != null) {
            for (i in 0 until childrenArr.length()) {
                val cid = childrenArr.optString(i, "").trim()
                if (cid.isNotEmpty()) children.add(cid)
            }
        } else {
            propsObj.optString("child", "").trim().takeIf { it.isNotEmpty() }?.let(children::add)
        }

        val actionObj = propsObj.optJSONObject("action") ?: obj.optJSONObject("action")
        val action = actionObj?.let(::parseAction)

        return A2uiComponent(id = id, type = type, props = props, children = children, action = action)
    }

    private fun parseAction(obj: JSONObject): A2uiAction? {
        val inner = obj.optJSONObject("event") ?: obj
        val name = inner.optString("name", "").trim()
        if (name.isEmpty()) return null
        val ctx = inner.optJSONObject("context")?.let(::jsonObjectToMap).orEmpty()
        return A2uiAction(name = name, context = ctx)
    }

    private fun parseV08Contents(arr: JSONArray?): Map<String, Any?> {
        if (arr == null) return emptyMap()
        val out = LinkedHashMap<String, Any?>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val k = item.optString("key", "")
            if (k.isBlank()) continue
            val v: Any? = when {
                item.has("valueString") -> item.optString("valueString")
                item.has("valueNumber") -> item.opt("valueNumber")
                item.has("valueBoolean") -> item.optBoolean("valueBoolean")
                item.has("valueMap") -> parseV08Contents(item.optJSONArray("valueMap"))
                else -> null
            }
            out[k] = v
        }
        return out
    }

    private fun jsonToKotlin(v: Any?): Any? = when (v) {
        null, JSONObject.NULL -> null
        is JSONObject -> jsonObjectToMap(v)
        is JSONArray -> List(v.length()) { idx -> jsonToKotlin(v.opt(idx)) }
        else -> v
    }

    private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            map[k] = jsonToKotlin(obj.opt(k))
        }
        return map
    }

    fun applyMessage(
        surfaces: Map<String, A2uiSurfaceState>,
        msg: A2uiMessage,
    ): Map<String, A2uiSurfaceState> {
        val mutable = surfaces.toMutableMap()
        when (msg) {
            is A2uiMessage.CreateSurface -> {
                mutable[msg.surfaceId] = A2uiSurfaceState(
                    surfaceId = msg.surfaceId,
                    catalogId = msg.catalogId.ifBlank { A2uiSurfaceState.DEFAULT_CATALOG_ID },
                )
            }
            is A2uiMessage.UpdateComponents -> {
                val cur = mutable[msg.surfaceId] ?: A2uiSurfaceState(msg.surfaceId)
                val nextComps = cur.components.toMutableMap()
                for (c in msg.components) nextComps[c.id] = c
                val rootId = if (nextComps.containsKey("root")) "root" else cur.rootId
                mutable[msg.surfaceId] = cur.copy(components = nextComps, rootId = rootId)
            }
            is A2uiMessage.UpdateDataModel -> {
                val cur = mutable[msg.surfaceId] ?: A2uiSurfaceState(msg.surfaceId)
                val nextModel = updateModelAtPath(cur.dataModel, msg.path, msg.value)
                mutable[msg.surfaceId] = cur.copy(dataModel = nextModel)
            }
            is A2uiMessage.DeleteSurface -> {
                mutable.remove(msg.surfaceId)
            }
        }
        return mutable
    }

    @Suppress("UNCHECKED_CAST")
    private fun updateModelAtPath(
        current: Map<String, Any?>,
        path: String,
        value: Any?,
    ): Map<String, Any?> {
        val clean = path.trim().trim('/')
        if (clean.isEmpty()) {
            return (value as? Map<String, Any?>)?.let { current + it } ?: current
        }
        val parts = clean.split('/').filter { it.isNotEmpty() }
        fun setRecursive(map: Map<String, Any?>, idx: Int): Map<String, Any?> {
            val key = parts[idx]
            val copy = map.toMutableMap()
            if (idx == parts.lastIndex) {
                copy[key] = value
            } else {
                val child = (copy[key] as? Map<String, Any?>).orEmpty()
                copy[key] = setRecursive(child, idx + 1)
            }
            return copy
        }
        return setRecursive(current, 0)
    }

    fun resolvePath(path: String, dataModel: Map<String, Any?>): Any? {
        val parts = path.trim().trim('/').split('/').filter { it.isNotEmpty() }
        var cur: Any? = dataModel
        for (p in parts) {
            cur = when (cur) {
                is Map<*, *> -> cur[p]
                is List<*> -> p.toIntOrNull()?.let { cur.getOrNull(it) }
                else -> return null
            }
        }
        return cur
    }

    fun resolveString(raw: Any?, dataModel: Map<String, Any?>): String {
        if (raw == null) return ""
        if (raw is Map<*, *>) {
            val path = raw["path"] as? String
            if (!path.isNullOrBlank()) return resolvePath(path, dataModel)?.toString().orEmpty()
            val lit = raw["literalString"] as? String
            if (lit != null) return resolveString(lit, dataModel)
            return ""
        }
        val text = raw.toString()
        if (!text.contains("\${")) return text
        return templateRegex.replace(text) { match ->
            resolvePath(match.groupValues[1], dataModel)?.toString().orEmpty()
        }
    }
}
