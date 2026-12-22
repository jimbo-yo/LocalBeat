package com.jimboyo.localbeat.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import com.jimboyo.localbeat.server.StreamSource
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Music-server songs played through a dead spot (Connected edition).
 *
 * The player reads [AHEAD_MS] ahead (the current song whole, then the next ones),
 * and every server song it reads is written to a disk cache. So a minute or more
 * without coverage plays on from what's already on the phone, a song read once
 * plays again and seeks without the server, and [isCached] tells the player a
 * song can play while the server is out of reach.
 *
 * FLAC is about six times bigger, so [BUFFER_BYTES] stops the player's own reading
 * ahead after a few minutes of it; [download] puts the next songs straight on disk.
 *
 * Streams are cached by [cacheKey] (server, song and format), not by URL: every
 * stream URL carries a fresh login salt, and the built-in tunnel's address changes
 * each time the app starts.
 */
@OptIn(UnstableApi::class)
class StreamAhead private constructor(context: Context) {
    private val cache = File(context.cacheDir, "stream-ahead").let { dir ->
        SimpleCache(
            dir,
            LeastRecentlyUsedCacheEvictor(cacheBytes(free = context.cacheDir.usableSpace, used = dir.walk().sumOf { if (it.isFile) it.length() else 0 })),
            StandaloneDatabaseProvider(context),
        )
    }

    private val streams = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory())
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** http(s) through the cache, under the DataSpec's key; files (the phone's songs, kept songs) read directly. */
    fun dataSourceFactory(context: Context): DataSource.Factory = DefaultDataSource.Factory(context, streams)

    /** True if this stream ([cacheKey]) is on the phone whole, so it plays (and seeks) without the server. */
    fun isCached(key: String): Boolean {
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length != C.LENGTH_UNSET.toLong() && length > 0 && cache.isCached(key, 0, length)
    }

    private class Running(val key: String, val writer: CacheWriter) { val finished = CountDownLatch(1) }
    private val lock = Any()
    private var running: Running? = null

    /** Reads a whole stream onto the disk. Blocking, one at a time; throws if it's stopped or fails. */
    @Throws(IOException::class)
    fun download(source: StreamSource) {
        val spec = DataSpec.Builder().setUri(source.uri).setKey(source.cacheKey).build()
        val r = Running(source.cacheKey, CacheWriter(streams.createDataSourceForDownloading(), spec, null, null))
        synchronized(lock) {
            if (running != null) throw IOException("Already downloading")
            running = r
        }
        try {
            r.writer.cache()
        } finally {
            synchronized(lock) { running = null }
            r.finished.countDown()
        }
    }

    /**
     * Stops the [download] of this stream (or of any), keeping what it has. The player calls it
     * before loading the same song: while one of them writes it, the other would read past the cache.
     */
    fun stopDownload(key: String? = null, waitMs: Long = 0) {
        val r = synchronized(lock) { running }?.takeIf { key == null || it.key == key } ?: return
        r.writer.cancel()
        if (waitMs > 0) r.finished.await(waitMs, TimeUnit.MILLISECONDS)
    }

    companion object {
        /** How far ahead the player reads: about 12 MB at 160 kbps, so a long dead spot plays through. */
        const val AHEAD_MS = 10 * 60_000
        /** The most the player holds in memory: all of [AHEAD_MS] in Opus, about 4-5 minutes (a song) of FLAC. */
        const val BUFFER_BYTES = 32 * 1024 * 1024
        /**
         * Disk space for songs read from the server (least recently used go first): about
         * 2.5 hours of FLAC, or 14 of Opus. Less on a phone that's nearly full.
         */
        const val MAX_BYTES = 1024L * 1024 * 1024
        const val MIN_BYTES = 256L * 1024 * 1024

        /** A tenth of the space it could have, between [MIN_BYTES] and [MAX_BYTES]. */
        fun cacheBytes(free: Long, used: Long): Long = ((free + used) / 10).coerceIn(MIN_BYTES, MAX_BYTES)

        @Volatile private var instance: StreamAhead? = null

        /** One per process: a cache folder can only be opened once. */
        fun get(context: Context): StreamAhead =
            instance ?: synchronized(this) { instance ?: StreamAhead(context.applicationContext).also { instance = it } }

        /** Reads [AHEAD_MS] ahead instead of Media3's 50 s, but never more than [BUFFER_BYTES]. */
        fun loadControl(): LoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                AHEAD_MS, AHEAD_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
                DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            )
            .setTargetBufferBytes(BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        /** [server]: its address as set in Settings, never a local tunnel's. */
        fun cacheKey(server: String, songId: String, format: StreamFormat): String = "$server|$songId|${format.name.lowercase()}"
    }
}
