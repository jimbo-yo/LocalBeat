package com.jimboyo.localbeat.tv.core

import com.jimboyo.localbeat.library.Track
import kotlin.random.Random

object Playing {
    fun formatTime(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun queueSummary(queue: List<Track>, index: Int, positionMs: Long): String {
        if (queue.isEmpty()) return "Empty queue"
        val i = index.coerceIn(0, queue.lastIndex)
        val currentLeft = (queue[i].durationMs - positionMs).coerceAtLeast(0L)
        val restMs = queue.drop(i + 1).sumOf { it.durationMs.coerceAtLeast(0L) }
        val totalMin = ((currentLeft + restMs) / 60_000L).toInt()
        val leftText = when {
            totalMin < 1 -> "< 1 min left"
            totalMin < 60 -> "$totalMin min left"
            else -> "${totalMin / 60} hr ${totalMin % 60} min left"
        }
        return "${i + 1} of ${queue.size} · $leftText"
    }

    fun shuffled(tracks: List<Track>, random: Random = Random.Default): List<Track> =
        tracks.shuffled(random)
}
