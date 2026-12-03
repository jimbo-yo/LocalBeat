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
    private val blurCache = LruCache<String, ImageBitmap>(64)
    private val fetchSemaphore = Semaphore(4)

    private fun key(coverId: String, size: Int): String = "$coverId@$size"

    fun getCached(coverId: String, size: Int = 600): ImageBitmap? =
        cache.get(key(coverId, size))?.image

    fun getCachedBlur(coverId: String): ImageBitmap? =
        if (coverId.isBlank()) null else blurCache.get(coverId)

    /**
     * Loads a tiny (~48x48) heavily blurred bitmap for full-screen TV backdrops.
     * Works on API 25 (Fire OS 6) where Compose's Modifier.blur() is a no-op,
     * uses ~9 KB per entry, and upscales with GPU bilinear filtering for a smooth
     * Gaussian look.
     */
    suspend fun loadBlurred(coverId: String): ImageBitmap? {
        if (coverId.isBlank()) return null
        blurCache.get(coverId)?.let { return it }
        return fetchSemaphore.withPermit {
            blurCache.get(coverId)?.let { return@withPermit it }
            withContext(Dispatchers.IO) {
                runCatching {
                    val conn = URL(subsonic.coverUrl(coverId, 160)).openConnection() as HttpURLConnection
                    try {
                        conn.connectTimeout = 8_000
                        conn.readTimeout = 15_000
                        if (conn.responseCode !in 200..299) return@runCatching null
                        val bytes = conn.inputStream.use { TvSubsonic.readLimited(it, MAX_COVER_BYTES) }
                        decodeAndBlur(bytes)
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()?.also { img ->
                    blurCache.put(coverId, img)
                }
            }
        }
    }

    private fun decodeAndBlur(bytes: ByteArray): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 64 && bounds.outHeight / (sample * 2) >= 64) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val small = Bitmap.createScaledBitmap(raw, BLUR_SIZE, BLUR_SIZE, true)
        if (small !== raw) raw.recycle()
        val w = small.width
        val h = small.height
        val src = IntArray(w * h)
        val tmp = IntArray(w * h)
        small.getPixels(src, 0, w, 0, 0, w, h)
        // Two passes of separable 5-tap box blur (radius 2) on 48x48 -> lush backdrop.
        repeat(2) {
            boxBlurHorizontal(src, tmp, w, h, 2)
            boxBlurVertical(tmp, src, w, h, 2)
        }
        small.setPixels(src, 0, w, 0, 0, w, h)
        return small.asImageBitmap()
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var sr = 0; var sg = 0; var sb = 0
                for (dx in -r..r) {
                    val px = src[row + (x + dx).coerceIn(0, w - 1)]
                    sr += (px shr 16) and 0xFF
                    sg += (px shr 8) and 0xFF
                    sb += px and 0xFF
                }
                dst[row + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (x in 0 until w) {
            for (y in 0 until h) {
                var sr = 0; var sg = 0; var sb = 0
                for (dy in -r..r) {
                    val px = src[(y + dy).coerceIn(0, h - 1) * w + x]
                    sr += (px shr 16) and 0xFF
                    sg += (px shr 8) and 0xFF
                    sb += px and 0xFF
                }
                dst[y * w + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
            }
        }
    }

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
        private const val BLUR_SIZE = 48
    }
}

@Composable
fun rememberBlurredCoverBitmap(cache: CoverArtCache, coverId: String): ImageBitmap? {
    var bitmap by remember(coverId) {
        mutableStateOf(if (coverId.isNotBlank()) cache.getCachedBlur(coverId) else null)
    }
    LaunchedEffect(coverId) {
        if (coverId.isNotBlank() && bitmap == null) {
            bitmap = cache.loadBlurred(coverId)
        }
    }
    return bitmap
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
