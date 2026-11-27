package com.mapledger.app.a2ui

import android.content.Context
import com.mapledger.app.data.A2uiMode
import com.mapledger.app.data.Expense
import org.json.JSONArray
import org.json.JSONObject

data class CachedA2uiEntry(
    val fingerprint: String,
    val rawLines: List<String>,
    val elapsedMs: Long,
    val isRemote: Boolean,
    val cachedAt: Long,
)

/**
 * Computes a deterministic fingerprint for the current ledger & AI config.
 * Any expense addition, deletion, note change, or AI mode/URL change invalidates the cache.
 */
fun computeLedgerFingerprint(
    expenses: List<Expense>,
    mode: A2uiMode,
    endpointUrl: String,
    shareNotes: Boolean,
    sampleMode: Boolean,
): String {
    var rolling = 17L
    var totalCents = 0L
    var maxId = 0L
    var maxCreatedAt = 0L
    for (e in expenses) {
        totalCents += e.amountCents
        if (e.id > maxId) maxId = e.id
        if (e.createdAt > maxCreatedAt) maxCreatedAt = e.createdAt
        rolling = rolling * 31L + e.placeId.hashCode()
        rolling = rolling * 31L + e.category.hashCode()
        if (shareNotes) rolling = rolling * 31L + e.note.hashCode()
    }
    return buildString {
        append("v2|")
        append(mode.name).append('|')
        if (mode == A2uiMode.REMOTE_AGENT) append(endpointUrl.trim()).append('|')
        append(shareNotes).append('|')
        append(sampleMode).append('|')
        append(expenses.size).append('|')
        append(totalCents).append('|')
        append(maxId).append('|')
        append(maxCreatedAt).append('|')
        append(rolling)
    }
}

/** Persistent SharedPreferences cache for rendered A2UI NDJSON streams. */
class A2uiCache(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(fingerprint: String): CachedA2uiEntry? {
        val raw = prefs.getString(KEY_ENTRY, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            if (obj.optString("fingerprint") != fingerprint) return null
            val arr = obj.optJSONArray("rawLines") ?: return null
            val lines = List(arr.length()) { i -> arr.optString(i) }.filter { it.isNotBlank() }
            if (lines.isEmpty()) return null
            CachedA2uiEntry(
                fingerprint = fingerprint,
                rawLines = lines,
                elapsedMs = obj.optLong("elapsedMs", 0L),
                isRemote = obj.optBoolean("isRemote", false),
                cachedAt = obj.optLong("cachedAt", 0L),
            )
        }.getOrNull()
    }

    fun put(entry: CachedA2uiEntry) {
        val obj = JSONObject().apply {
            put("fingerprint", entry.fingerprint)
            put("elapsedMs", entry.elapsedMs)
            put("isRemote", entry.isRemote)
            put("cachedAt", entry.cachedAt)
            put("rawLines", JSONArray(entry.rawLines))
        }
        prefs.edit().putString(KEY_ENTRY, obj.toString()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_ENTRY).apply()
    }

    private companion object {
        const val PREFS_NAME = "mapledger_a2ui_cache"
        const val KEY_ENTRY = "latest_entry"
    }
}
