package com.jimboyo.localbeat.tv.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.jimboyo.localbeat.tv.core.TvSubsonic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-memory cover art cache keyed by Subsonic coverArt ID so art never flashes
 * on redraw or between songs of the same album.
 */
class CoverArtCache(private val subsonic: TvSubsonic, maxEntries: Int = 64) {
    private val cache = LruCache<String, ImageBitmap>(maxEntries)

    fun getCached(coverId: String): ImageBitmap? = cache.get(coverId)

    suspend fun load(coverId: String, size: Int = 600): ImageBitmap? {
        if (coverId.isBlank()) return null
        cache.get(coverId)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(subsonic.coverUrl(coverId, size)).openConnection() as HttpURLConnection
                try {
                    conn.connectTimeout = 8_000
                    conn.readTimeout = 15_000
                    if (conn.responseCode !in 200..299) return@runCatching null
                    conn.inputStream.use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()?.also { cache.put(coverId, it) }
        }
    }
}

@Composable
fun rememberCoverBitmap(cache: CoverArtCache, coverId: String): ImageBitmap? {
    var bitmap by remember(coverId) { mutableStateOf(if (coverId.isNotBlank()) cache.getCached(coverId) else null) }
    LaunchedEffect(coverId) {
        if (coverId.isNotBlank() && bitmap == null) {
            bitmap = cache.load(coverId)
        }
    }
    return bitmap
}
