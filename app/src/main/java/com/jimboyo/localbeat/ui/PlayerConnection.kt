package com.jimboyo.localbeat.ui

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.jimboyo.localbeat.playback.BrowseTree
import com.jimboyo.localbeat.playback.PlaybackService

/** One entry in the play queue. [key] stays unique even when a song is queued twice. */
data class QueueEntry(val key: String, val trackId: String, val title: String? = null)

/** The UI's view of the playback service, as Compose state. */
class PlayerConnection(private val context: Context) {
    private var future: ListenableFuture<MediaController>? = null
    var controller by mutableStateOf<MediaController?>(null)
        private set

    var currentTrackId by mutableStateOf<String?>(null)
        private set
    var currentIndex by mutableStateOf(-1)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    /**
     * The queue was put in already mixed (Shuffle all, an album's Shuffle, Android Auto, voice…), as opposed
     * to shuffle mode. Kept by the playback service, so it survives restarts.
     */
    var mixed by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF)
        private set
    var durationMs by mutableStateOf(0L)
        private set
    /** What the playing song really comes in (FLAC, Opus…), or null while unknown. */
    var format by mutableStateOf<String?>(null)
        private set
    var queue by mutableStateOf<List<QueueEntry>>(emptyList())
        private set
    /** Incremented on seeks / discontinuities so paused seek bars refresh immediately. */
    var positionRevision by mutableIntStateOf(0)
        private set

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) =
            sync(player, timelineChanged = events.contains(Player.EVENT_TIMELINE_CHANGED), positionChanged = events.contains(Player.EVENT_POSITION_DISCONTINUITY))
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                    mixed = extras.getBoolean(BrowseTree.EXTRA_MIXED)
                }
            })
            .buildAsync()
        future = f
        f.addListener({
            if (future !== f) return@addListener
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            c.addListener(listener)
            controller = c
            sync(c)
            mixed = c.sessionExtras.getBoolean(BrowseTree.EXTRA_MIXED)
            pending?.let { pending = null; playItem(it) }
        }, MoreExecutors.directExecutor())
    }

    /** A request that arrived before the controller connected (a voice search opening the app). */
    private var pending: MediaItem? = null

    /** Plays a request item, e.g. a voice search ([com.jimboyo.localbeat.playback.VoiceRequest]); waits for the connection if needed. */
    fun playItem(item: MediaItem) {
        val c = controller ?: run { pending = item; return }
        c.shuffleModeEnabled = false
        c.setMediaItem(item)
        c.prepare()
        c.play()
    }

    fun release() {
        controller?.removeListener(listener)
        future?.let(MediaController::releaseFuture)
        future = null
        controller = null
    }

    private fun sync(p: Player, timelineChanged: Boolean = false, positionChanged: Boolean = false) {
        currentTrackId = p.currentMediaItem?.mediaId?.let(BrowseTree::trackIdOf)
        currentIndex = p.currentMediaItemIndex
        isPlaying = p.isPlaying
        shuffle = p.shuffleModeEnabled
        repeatMode = p.repeatMode
        durationMs = p.duration.coerceAtLeast(0)
        format = p.currentTracks.groups.firstOrNull { it.isSelected }?.getTrackFormat(0)?.sampleMimeType?.let(FORMATS::get)
        if (positionChanged) positionRevision++
        val seen = HashMap<String, Int>()
        val q = List(p.mediaItemCount) { i ->
            val id = BrowseTree.trackIdOf(p.getMediaItemAt(i).mediaId).orEmpty()
            val n = seen.merge(id, 1, Int::plus)!!
            QueueEntry("$id#$n", id, p.getMediaItemAt(i).mediaMetadata.title?.toString())
        }
        if (timelineChanged || q != queue) queue = q
    }

    val positionMs: Long get() = controller?.currentPosition ?: 0

    /**
     * Plays a browse-tree item: an album, artist, playlist, or a track in its list (see [BrowseTree]).
     * [shuffled]: its songs go into the queue already mixed, song by song, so the queue shows
     * what plays (shuffle mode would keep album order on screen and start with the first song).
     */
    fun play(mediaId: String, shuffled: Boolean = false) {
        val c = controller ?: return
        c.shuffleModeEnabled = false
        c.setMediaItem(item(if (shuffled) BrowseTree.SHUFFLED + mediaId else mediaId))
        c.prepare()
        c.play()
    }

    /** The queue as it was, so [restore] can put it back (Undo after a page replaced it). */
    class QueueSnapshot(val trackIds: List<String>, val index: Int, val positionMs: Long, val shuffle: Boolean, val playing: Boolean, val mixed: Boolean = false)

    /** The current queue, or null when it's empty or holds something that isn't a song. */
    fun snapshot(): QueueSnapshot? {
        val c = controller ?: return null
        if (c.mediaItemCount == 0) return null
        val ids = List(c.mediaItemCount) { BrowseTree.trackIdOf(c.getMediaItemAt(it).mediaId) }
        if (ids.any { it == null }) return null
        return QueueSnapshot(ids.filterNotNull(), c.currentMediaItemIndex, c.currentPosition, c.shuffleModeEnabled, c.playWhenReady, mixed)
    }

    /** Puts back a [snapshot]: the same songs and song, from the same position, playing or paused as it was. */
    fun restore(s: QueueSnapshot) {
        val c = controller ?: return
        c.shuffleModeEnabled = false
        // Plain "t:<id>" items: a single item is resolved as "play", and must stay just that song.
        c.setMediaItems(s.trackIds.mapIndexed { i, id -> item(BrowseTree.TRACK + id, mixed = i == 0 && s.mixed) }, s.index, s.positionMs)
        c.shuffleModeEnabled = s.shuffle
        c.prepare()
        if (s.playing) c.play() else c.pause()
    }

    /** Plays an explicit list of tracks (e.g. a cross-filtered genre + decade selection). */
    fun playTracks(tracks: List<com.jimboyo.localbeat.library.Track>, shuffled: Boolean = false, startIndex: Int = 0) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        c.shuffleModeEnabled = false
        val start = if (shuffled) 0 else startIndex.coerceIn(0, tracks.lastIndex)
        c.setMediaItems((if (shuffled) tracks.shuffled() else tracks).mapIndexed { i, t -> item(BrowseTree.TRACK + t.id, mixed = i == 0 && shuffled) }, start, 0L)
        c.prepare()
        c.play()
    }

    /** Queues an explicit list of tracks right after the current song. */
    fun playNextTracks(tracks: List<com.jimboyo.localbeat.library.Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) return playTracks(tracks)
        c.addMediaItems(c.currentMediaItemIndex + 1, tracks.map { item(BrowseTree.TRACK + it.id) })
    }

    /** Queues an explicit list of tracks at the end of the queue. */
    fun addTracksToQueue(tracks: List<com.jimboyo.localbeat.library.Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) return playTracks(tracks)
        c.addMediaItems(tracks.map { item(BrowseTree.TRACK + it.id) })
    }

    /** Queues a song, album, playlist… right after the current song. */
    fun playNext(mediaId: String) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(mediaId)
        c.addMediaItem(c.currentMediaItemIndex + 1, item(mediaId))
    }

    /** Queues a song, album, playlist… at the end. */
    fun addToQueue(mediaId: String) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(mediaId)
        c.addMediaItem(item(mediaId))
    }

    fun skipTo(index: Int) = controller?.let {
        if (index in 0 until it.mediaItemCount) { it.seekToDefaultPosition(index); it.play() }
    }
    /** Back to a song at a position (Undo after jumping in the queue); playing or paused as given. */
    fun returnTo(index: Int, positionMs: Long, playing: Boolean) = controller?.let {
        if (index in 0 until it.mediaItemCount) {
            it.seekTo(index, positionMs)
            positionRevision++
            if (playing) it.play() else it.pause()
        }
    }
    fun removeAt(index: Int) = controller?.let {
        if (index in 0 until it.mediaItemCount) it.removeMediaItem(index)
    }
    fun insertAt(index: Int, trackId: String) = controller?.let {
        it.addMediaItem(index.coerceIn(0, it.mediaItemCount), item(BrowseTree.TRACK + trackId))
    }
    fun move(from: Int, to: Int) = controller?.let {
        if (from in 0 until it.mediaItemCount && to in 0 until it.mediaItemCount && from != to) it.moveMediaItem(from, to)
    }
    /** Empties the queue except the song that's playing. */
    fun clearUpcoming() {
        val c = controller ?: return
        if (c.currentMediaItemIndex + 1 < c.mediaItemCount) c.removeMediaItems(c.currentMediaItemIndex + 1, c.mediaItemCount)
        if (c.currentMediaItemIndex > 0) c.removeMediaItems(0, c.currentMediaItemIndex)
    }
    /** Restores tracks before and after the current song (Undo for [clearUpcoming]). */
    fun restoreAroundCurrent(before: List<String>, after: List<String>) {
        val c = controller ?: return
        if (after.isNotEmpty()) {
            val afterPos = (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
            c.addMediaItems(afterPos, after.map { item(BrowseTree.TRACK + it) })
        }
        if (before.isNotEmpty()) {
            c.addMediaItems(0, before.map { item(BrowseTree.TRACK + it) })
        }
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun next() = controller?.seekToNextMediaItem()
    fun previous() = controller?.seekToPrevious()
    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        positionRevision++
    }
    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    private companion object {
        val FORMATS = mapOf(
            MimeTypes.AUDIO_FLAC to "FLAC", MimeTypes.AUDIO_OPUS to "Opus", MimeTypes.AUDIO_AAC to "AAC",
            MimeTypes.AUDIO_MPEG to "MP3", MimeTypes.AUDIO_VORBIS to "Vorbis",
        )
    }

    /** [mixed] on the first item of a list tells the service the list is already shuffled. */
    private fun item(mediaId: String, mixed: Boolean = false) = MediaItem.Builder().setMediaId(mediaId).apply {
        if (mixed) setRequestMetadata(
            MediaItem.RequestMetadata.Builder().setExtras(Bundle().apply { putBoolean(BrowseTree.EXTRA_MIXED, true) }).build()
        )
    }.build()
}
