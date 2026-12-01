package com.jimboyo.localbeat.tv.ui

import android.graphics.Bitmap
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Memory-bounded cover art cache keyed by Subsonic coverArt ID + target size.
 *
 * On Fire OS 6 (Android 7.1 / API 25), decoded Bitmap pixels live in the Java
 * heap (typically 192 MB), so we:
 * - cap the cache strictly by kilobytes (16 MB max),
 * - downsample with `inSampleSize` even if the server sends a large image,
 * - decode opaque covers as RGB_565 (half the memory of ARGB_8888), and
 * - cap concurrent fetches so fast grid scrolling never spikes memory.
 */
class CoverArtCache(
    private val subsonic: TvSubsonic,
    maxKb: Int = 16 * 1024,
) {
    private data class Entry(val image: ImageBitmap, val sizeKb: Int)

    private val cache = object : LruCache<String, Entry>(maxKb) {
        override fun sizeOf(key: String, value: Entry): Int = value.sizeKb.coerceAtLeast(1)
    }
    private val fetchSemaphore = Semaphore(4)

    private fun key(coverId: String, size: Int): String = "$coverId@$size"

    fun getCached(coverId: String, size: Int = 600): ImageBitmap? =
        cache.get(key(coverId, size))?.image

    suspend fun load(coverId: String, size: Int = 600): ImageBitmap? {
        if (coverId.isBlank()) return null
        val k = key(coverId, size)
        cache.get(k)?.let { return it.image }
        return fetchSemaphore.withPermit {
            cache.get(k)?.let { return@withPermit it.image }
            withContext(Dispatchers.IO) {
                runCatching {
                    val conn = URL(subsonic.coverUrl(coverId, size)).openConnection() as HttpURLConnection
                    try {
                        conn.connectTimeout = 8_000
                        conn.readTimeout = 15_000
                        if (conn.responseCode !in 200..299) return@runCatching null
                        val bytes = conn.inputStream.use { TvSubsonic.readLimited(it, MAX_COVER_BYTES) }
                        decodeDownsampled(bytes, size)
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()?.also { entry ->
                    cache.put(k, entry)
                }?.image
            }
        }
    }

    private fun decodeDownsampled(bytes: ByteArray, maxDim: Int): Entry? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxDim && bounds.outHeight / (sample * 2) >= maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val kb = (bmp.allocationByteCount / 1024).coerceAtLeast(1)
        return Entry(bmp.asImageBitmap(), kb)
    }

    companion object {
        private const val MAX_COVER_BYTES = 8 * 1024 * 1024
    }
}

@Composable
fun rememberCoverBitmap(cache: CoverArtCache, coverId: String, size: Int = 600): ImageBitmap? {
    var bitmap by remember(coverId, size) {
        mutableStateOf(if (coverId.isNotBlank()) cache.getCached(coverId, size) else null)
    }
    LaunchedEffect(coverId, size) {
        if (coverId.isNotBlank() && bitmap == null) {
            bitmap = cache.load(coverId, size)
        }
    }
    return bitmap
}
