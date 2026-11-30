package com.jimboyo.localbeat.tv.core

import org.json.JSONArray
import org.json.JSONObject

data class SavedQueue(
    val trackIds: List<String>,
    val index: Int,
    val positionMs: Long,
    val savedAtMs: Long,
)

/**
 * Saved queue + position with the TV's 1-hour carry-on rule:
 * - Returning within an hour of the last save resumes playback.
 * - Later, the app opens stopped with the queue kept.
 */
object TvQueueStore {
    const val CARRY_ON_MS: Long = 60L * 60L * 1000L

    fun toJson(q: SavedQueue): String = JSONObject()
        .put("trackIds", JSONArray(q.trackIds))
        .put("index", q.index)
        .put("positionMs", q.positionMs)
        .put("savedAtMs", q.savedAtMs)
        .toString()

    fun fromJson(text: String?): SavedQueue? {
        if (text.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(text)
            val arr = o.optJSONArray("trackIds") ?: return null
            val ids = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotEmpty() } }
            SavedQueue(
                trackIds = ids,
                index = o.optInt("index", 0),
                positionMs = o.optLong("positionMs", 0L).coerceAtLeast(0L),
                savedAtMs = o.optLong("savedAtMs", 0L).coerceAtLeast(0L),
            )
        }.getOrNull()
    }

    /** Drops tracks no longer in the library; returns null if nothing remains. */
    fun restore(saved: SavedQueue, exists: (String) -> Boolean): SavedQueue? {
        if (saved.trackIds.isEmpty()) return null
        val kept = ArrayList<String>(saved.trackIds.size)
        var newIndex = 0
        var playingKept = false
        for ((i, id) in saved.trackIds.withIndex()) {
            if (!exists(id)) continue
            if (i == saved.index) {
                newIndex = kept.size
                playingKept = true
            } else if (!playingKept && i < saved.index) {
                newIndex = kept.size + 1
            }
            kept += id
        }
        if (kept.isEmpty()) return null
        val clampedIndex = newIndex.coerceIn(0, kept.lastIndex)
        val pos = if (playingKept) saved.positionMs else 0L
        return SavedQueue(kept, clampedIndex, pos, saved.savedAtMs)
    }

    fun carriesOn(saved: SavedQueue, nowMs: Long): Boolean {
        val elapsed = nowMs - saved.savedAtMs
        return saved.savedAtMs > 0L && elapsed in 0L..CARRY_ON_MS
    }
}
