package com.jimboyo.localbeat.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import java.io.File
import java.net.URI

/**
 * Music-server songs played through a dead spot (Connected edition).
 *
 * The player reads [AHEAD_MS] ahead (the current song whole, then the next ones),
 * and every server song it reads is written to a disk cache. So a minute or more
 * without coverage plays on from what's already on the phone, a song read once
 * plays again and seeks without the server, and [isCached] tells the player a
 * song can play while the server is out of reach.
 *
 * Streams are cached by server, song and format, not by URL: every stream URL
 * carries a fresh login salt.
 */
@OptIn(UnstableApi::class)
class StreamAhead private constructor(context: Context) {
    private val cache = SimpleCache(
        File(context.cacheDir, "stream-ahead"),
        LeastRecentlyUsedCacheEvictor(MAX_BYTES),
        StandaloneDatabaseProvider(context),
    )
    private val keys = CacheKeyFactory { spec -> keyFor(spec.uri.toString()) }

    /** http(s) through the cache; files (the phone's songs, kept songs) read directly. */
    fun dataSourceFactory(context: Context): DataSource.Factory = DefaultDataSource.Factory(
        context,
        CacheDataSource.Factory()
            .setCache(cache)
            .setCacheKeyFactory(keys)
            .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory())
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR),
    )

    /** True if this stream is on the phone whole, so it plays (and seeks) without the server. */
    fun isCached(uri: Uri): Boolean {
        if (uri.scheme != "http" && uri.scheme != "https") return false
        val key = keyFor(uri.toString())
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length != C.LENGTH_UNSET.toLong() && length > 0 && cache.isCached(key, 0, length)
    }

    companion object {
        /** How far ahead the player reads: about 12 MB at 160 kbps, so a long dead spot plays through. */
        const val AHEAD_MS = 10 * 60_000
        /** Disk space for songs read from the server (least recently used go first). */
        const val MAX_BYTES = 256L * 1024 * 1024

        @Volatile private var instance: StreamAhead? = null

        /** One per process: a cache folder can only be opened once. */
        fun get(context: Context): StreamAhead =
            instance ?: synchronized(this) { instance ?: StreamAhead(context.applicationContext).also { instance = it } }

        /** Reads [AHEAD_MS] ahead instead of Media3's 50 s. */
        fun loadControl(): LoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                AHEAD_MS, AHEAD_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .setTargetBufferBytes(32 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        /**
         * The cache key of a stream: its server, song, format and bit rate, never the
         * login (`u`, `t`, `s`, `p`), whose salt changes with every URL.
         */
        fun keyFor(url: String): String {
            val u = runCatching { URI(url) }.getOrNull() ?: return url
            if (u.scheme != "http" && u.scheme != "https") return url
            val query = (u.rawQuery ?: return url).split('&')
                .mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
                .toMap()
            val id = query["id"] ?: return url
            return "${u.rawAuthority}${u.rawPath}?id=$id&format=${query["format"].orEmpty()}&maxBitRate=${query["maxBitRate"].orEmpty()}"
        }
    }
}
