package com.jimboyo.localbeat.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.server.MusicServer
import com.jimboyo.localbeat.server.StreamBlockedException
import com.jimboyo.localbeat.server.StreamSource
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Where each queued song loads from: the copy on the phone if there is one, else the
 * music server, as FLAC or Opus ([streamFormat]).
 *
 * The format is settled when a song starts loading and then stays. ExoPlayer makes one
 * data source per loaded song and opens it again for every seek and reconnection, so each
 * [Source] remembers its choice: half a FLAC never carries on as Opus. Songs that haven't
 * started loading follow whatever the output and network are by then.
 */
@OptIn(UnstableApi::class)
class StreamLoader(
    context: Context,
    private val ahead: StreamAhead,
    private val server: () -> MusicServer?,
    private val inAndroidAuto: () -> Boolean,
) {
    private val upstream = ahead.dataSourceFactory(context)
    private val audio = context.getSystemService(AudioManager::class.java)

    /** By queue entry (its address: every one has its own login salt). */
    private val chosen = ConcurrentHashMap<String, StreamFormat>()
    private val opusOnly = ConcurrentHashMap.newKeySet<String>()
    /** Songs still to load as Opus after a FLAC stalled. */
    private val opusSongs = AtomicInteger(0)
    @Volatile private var failedAt = 0L

    val dataSources = DataSource.Factory { ResolvingDataSource(upstream.createDataSource(), Source()) }

    /** The format this queue entry started loading in, or null if it hasn't (or isn't a stream). */
    fun formatOf(entry: Uri?): StreamFormat? = entry?.let { chosen[it.toString()] }

    /** This queue entry loads as Opus, whatever the rule says. */
    fun forceOpus(entry: Uri) { opusOnly.add(entry.toString()) }

    /** The connection can't keep up with FLAC: Opus for the next few songs. */
    fun flacStalled() = opusSongs.set(OPUS_SONGS_AFTER_STALL)

    /** A stream failed: for a while, prefer what's on the phone whole. */
    fun streamFailed() { failedAt = SystemClock.elapsedRealtime() }
    fun reconnected() { failedAt = 0 }

    /** On the phone whole in either format: it plays without the server. */
    fun isOnPhoneWhole(track: Track): Boolean = StreamFormat.entries.any { isCached(track, it) }

    fun isCached(track: Track, format: StreamFormat): Boolean =
        track.onServer && server()?.let { ahead.isCached(it.streamCacheKey(track, format)) } == true

    /** The stream to put on the disk early for this queue entry: FLAC that isn't there yet, over an unmetered network. */
    fun toDownload(entry: Uri, track: Track): StreamSource? {
        val s = server() ?: return null
        if (!track.cdRip || opusSongs.get() > 0 || formatOf(entry) != null || entry.toString() in opusOnly) return null
        if (s.streamNetwork().metered || s.streamBlockedReason() != null) return null
        val uri = s.resolve(entry)
        if (!uri.isHttp || rule(s, track) != StreamFormat.FLAC) return null
        return s.streamSource(uri, StreamFormat.FLAC).takeIf { !ahead.isCached(it.cacheKey) }
    }

    private fun rule(s: MusicServer, track: Track) =
        streamFormat(track.cdRip, output(), s.streamNetwork(), s.settings.value.flacOnMobileData)

    private fun choose(s: MusicServer, entry: Uri, track: Track?): StreamFormat {
        if (track == null || entry.toString() in opusOnly) return StreamFormat.OPUS
        var wanted = rule(s, track)
        if (wanted == StreamFormat.FLAC && !isCached(track, StreamFormat.FLAC) &&
            opusSongs.getAndUpdate { (it - 1).coerceAtLeast(0) } > 0
        ) wanted = StreamFormat.OPUS
        val outOfReach = s.streamBlockedReason() != null ||
            (failedAt > 0 && SystemClock.elapsedRealtime() - failedAt < FAILED_FOR_MS)
        return formatToLoad(wanted, outOfReach) { isCached(track, it) }
    }

    /** Where music really goes: a USB cable that only charges doesn't count. */
    private fun output(): StreamOutput {
        if (inAndroidAuto()) return StreamOutput.ANDROID_AUTO
        val devices = runCatching { audio.getAudioDevicesForAttributes(MUSIC) }.getOrDefault(emptyList())
        return if (devices.isNotEmpty() && devices.all { it.type in WIRED }) StreamOutput.WIRED else StreamOutput.OTHER
    }

    private inner class Source : ResolvingDataSource.Resolver {
        /** The FLAC this song is loading; Opus and files are looked up afresh each time (a song kept since plays from its file). */
        private var flac: StreamSource? = null
        private var opus = false

        override fun resolveDataSpec(spec: DataSpec): DataSpec {
            val s = server()
            val stream = flac ?: run {
                val uri = s?.resolve(spec.uri) ?: spec.uri
                if (uri.scheme == "localbeat") throw StreamBlockedException("Music server is turned off")
                if (s == null || !uri.isHttp) {
                    opus = true // a kept file removed while it plays carries on as the same Opus
                    return if (uri == spec.uri) spec else spec.withUri(uri)
                }
                val format = if (opus) StreamFormat.OPUS else choose(s, spec.uri, s.trackOfStream(uri))
                chosen[spec.uri.toString()] = format
                s.streamSource(uri, format).also {
                    if (format == StreamFormat.FLAC) flac = it else opus = true
                    ahead.stopDownload(it.cacheKey, waitMs = 2_000)
                }
            }
            if (!ahead.isCached(stream.cacheKey)) s?.streamBlockedReason()?.let { throw StreamBlockedException(it) }
            return spec.buildUpon().setUri(stream.uri).setKey(stream.cacheKey).build()
        }
    }

    private companion object {
        const val OPUS_SONGS_AFTER_STALL = 3
        const val FAILED_FOR_MS = 30_000L
        val MUSIC: android.media.AudioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build().platformAudioAttributes
        val WIRED = setOf(
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        )
        val Uri.isHttp get() = scheme == "http" || scheme == "https"
    }
}
