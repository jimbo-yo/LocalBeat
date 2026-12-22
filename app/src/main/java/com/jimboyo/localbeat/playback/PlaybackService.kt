package com.jimboyo.localbeat.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import android.widget.Toast
import androidx.media3.common.PlaybackException
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Observer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.jimboyo.localbeat.audio.EqualizerProcessor
import com.jimboyo.localbeat.audio.RoadNoise
import com.jimboyo.localbeat.audio.RoadNoiseProcessor
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.jimboyo.localbeat.R
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.jimboyo.localbeat.LocalBeatApp
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.server.MusicServer
import com.jimboyo.localbeat.server.StreamBlockedException
import com.jimboyo.localbeat.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Playback plus the browse tree. This one service is what Android Auto, the
 * notification, the lock screen, Bluetooth/steering-wheel buttons and
 * LocalBeat's own UI all talk to.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as LocalBeatApp
    private lateinit var player: ExoPlayer
    private val ahead by lazy { StreamAhead.get(this) }
    private val streams by lazy { StreamLoader(this, ahead, { app.server }) { inAndroidAuto } }
    @Volatile private var inAndroidAuto = false
    private lateinit var carConnection: CarConnection
    private val carObserver = Observer<Int> { type ->
        inAndroidAuto = type == CarConnection.CONNECTION_TYPE_PROJECTION
        app.roadNoise.inCar(inAndroidAuto)
    }
    private lateinit var tree: BrowseTree
    private var session: MediaLibrarySession? = null
    /** Don't save over the stored queue until it has been restored. */
    private var restored = false
    private var saveTicker: Job? = null

    override fun onCreate() {
        super.onCreate()
        tree = BrowseTree(
            app.art,
            { app.allPlaylists() },
            { t -> app.server?.streamUri(t) },
            { id -> app.server?.playlistId(id) ?: id },
        )
        // These run inside the audio sink, so they apply to every output.
        val equalizer = EqualizerProcessor { app.equalizer.state.value }
        val roadNoise = RoadNoiseProcessor { app.roadNoise.state.value.level }
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(equalizer, roadNoise))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        // Server songs (Connected edition) are checked as they start: the copy on the
        // phone if there is one, else the stream, if allowed (e.g. Wi-Fi only). Streams
        // read before are on the phone whole (StreamAhead) and play without the server.
        player = ExoPlayer.Builder(this, renderers)
            .setLoadControl(StreamAhead.loadControl())
            .setMediaSourceFactory(DefaultMediaSourceFactory(streams.dataSources))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones/Bluetooth disconnect
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // Say why a server song stopped; other errors as before.
                var cause: Throwable? = error
                while (cause != null && cause !is StreamBlockedException) cause = cause.cause
                val onServer = player.currentMediaItem?.mediaId?.let(BrowseTree::trackIdOf)
                    ?.let { app.library.library.value?.track(it) }?.onServer == true
                val networkError = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                if (onServer && (cause != null || networkError)) {
                    streams.streamFailed()
                    // The server can't be used right now: check the connection, and carry on
                    // with the next song that's on the phone rather than stopping (only if playing).
                    app.server?.reportStreamFailure()
                    if (player.playWhenReady && skipToPlayable()) {
                        if (!toldSkipping) {
                            toldSkipping = true
                            Toast.makeText(this@PlaybackService, "Music server not connected: playing the songs on this phone", Toast.LENGTH_LONG).show()
                        }
                        return
                    }
                    if (!player.playWhenReady) return
                }
                // The FLAC itself is the trouble (refused, or this phone can't play it): the Opus will do.
                val entry = player.currentMediaItem?.localConfiguration?.uri
                if (entry != null && !networkError && cause == null && streams.formatOf(entry) == StreamFormat.FLAC) {
                    scope.launch {
                        if (!playAsOpus(entry)) Toast.makeText(this@PlaybackService, "Couldn't play this song from the music server.", Toast.LENGTH_LONG).show()
                    }
                    return
                }
                val message = cause?.message ?: when {
                    !onServer -> null
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                        "Can't reach the music server. Is WireGuard on, and the address in Settings right?"
                    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                        "The music server refused that song."
                    else -> null
                }
                message?.let { Toast.makeText(this@PlaybackService, it, Toast.LENGTH_LONG).show() }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) saveQueue()
                if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    app.server?.setInUse("playing", player.playWhenReady)
                    if (player.playWhenReady) app.ambient.deactivate()
                }
                if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                    saveTicker?.cancel()
                    if (player.isPlaying) saveTicker = scope.launch {
                        while (isActive) { delay(15_000); saveQueue() }
                    }
                    downloadTicker?.cancel()
                    if (player.isPlaying && app.server != null) downloadTicker = scope.launch {
                        while (isActive) { delay(5_000); downloadAhead() }
                    } else ahead.stopDownload()
                }
                if (events.containsAny(
                        Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    )
                ) watchForStall()
            }
        })

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val sessionPlayer = ServerSeekPlayer(player, this, { app.server }, streams) { id ->
            BrowseTree.trackIdOf(id)?.let { app.library.library.value?.track(it) }
        }
        session = MediaLibrarySession.Builder(this, sessionPlayer, Callback())
            .setSessionActivity(openApp)
            .build()

        carConnection = CarConnection(this).also { it.type.observeForever(carObserver) }

        app.library.start()
        app.ambient.onWillPlay = { scope.launch { if (player.playWhenReady) player.pause() } }
        scope.launch { restoreQueue() }

        scope.launch {
            app.roadNoise.state.drop(1).collect { session?.setMediaButtonPreferences(mediaButtons()) }
        }
        // The "On this phone" button follows the switch, wherever it's flipped.
        app.server?.let { server ->
            scope.launch {
                app.library.onPhoneOnly.drop(1).collect { session?.setMediaButtonPreferences(mediaButtons()) }
            }
            scope.launch {
                server.settings.drop(1).collect { session?.setMediaButtonPreferences(mediaButtons()) }
            }
            // Connected or not: the button shows it, and a tone says so while music plays.
            scope.launch {
                server.connected.drop(1).collect { on ->
                    session?.setMediaButtonPreferences(mediaButtons())
                    if (on) {
                        toldSkipping = false
                        streams.reconnected()
                    }
                    if (player.playWhenReady && server.settings.value.connectionSound) chime(on)
                }
            }
        }

        // Let Android Auto refresh its lists when the library or playlists change.
        scope.launch {
            app.library.generation.drop(1).collect {
                notifyChanged(
                    BrowseTree.EXPLORE, BrowseTree.MOODS, BrowseTree.GENRES, BrowseTree.LIBRARY,
                    BrowseTree.ALBUMS, BrowseTree.ARTISTS, BrowseTree.DECADES, BrowseTree.SONGS, BrowseTree.RECENT,
                )
            }
        }
        scope.launch {
            app.playlists.playlists.drop(1).collect { list ->
                notifyChanged(BrowseTree.PLAYLISTS, *list.map { BrowseTree.PLAYLIST + it.id }.toTypedArray())
            }
        }
        app.server?.let { server ->
            scope.launch {
                server.playlists.drop(1).collect { list ->
                    notifyChanged(BrowseTree.PLAYLISTS, *list.map { BrowseTree.PLAYLIST + it.id }.toTypedArray())
                }
            }
        }
    }

    private suspend fun notifyChanged(vararg parentIds: String) {
        val s = session ?: return
        val lib = app.library.awaitShown()
        for (id in parentIds) s.notifyChildrenChanged(id, tree.children(id, lib)?.size ?: 0, null)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    // ---- the buttons beside the usual ones: Android Auto's playing screen, the phone's media controls ----

    private val onPhoneCommand = SessionCommand(ON_PHONE_ACTION, Bundle.EMPTY)
    private val roadNoiseCommand = SessionCommand(ROAD_NOISE_ACTION, Bundle.EMPTY)

    private fun mediaButtons(): List<CommandButton> = listOf(roadNoiseButton()) + listOfNotNull(app.server?.let(::onPhoneButton))

    /** Road noise compression: each tap goes on to the next of Off, Low and High. */
    private fun roadNoiseButton(): CommandButton {
        val level = app.roadNoise.state.value.level
        return CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(
                when (level) {
                    RoadNoise.OFF -> R.drawable.ic_road_noise_off
                    RoadNoise.LOW -> R.drawable.ic_road_noise_low
                    RoadNoise.HIGH -> R.drawable.ic_road_noise_high
                }
            )
            .setDisplayName("Road noise compression: ${level.label}")
            .setSessionCommand(roadNoiseCommand)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
    }

    /**
     * The "On this phone" switch (Connected edition): a phone while only the phone's music shows, a cloud
     * while everything does. Tapping it flips the switch.
     */
    private fun onPhoneButton(server: MusicServer): CommandButton {
        // Not connected: a crossed-out cloud. Tapping it tries the server at once.
        if (server.settings.value.enabled && !server.connected.value) {
            return CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(R.drawable.ic_cloud_off)
                .setDisplayName("Music server not connected")
                .setSessionCommand(onPhoneCommand)
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build()
        }
        val on = app.library.onPhoneOnly.value
        return CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(if (on) R.drawable.ic_on_phone else R.drawable.ic_all_music)
            .setDisplayName(if (on) "Showing only music on this phone" else "Showing all music")
            .setSessionCommand(onPhoneCommand)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
    }

    // ---- when the music server isn't connected ----

    /** Said once per disconnection, not for every skipped song. */
    private var toldSkipping = false

    /**
     * Moves to the next song in the queue (in play order, shuffle included) that
     * plays without the server, and plays it. False if there is none.
     */
    private fun skipToPlayable(): Boolean {
        val lib = app.library.library.value ?: return false
        val kept = app.server?.offline?.value?.ready.orEmpty()
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return false
        val repeat = if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else player.repeatMode
        val start = player.currentMediaItemIndex
        var i = start
        while (true) {
            i = timeline.getNextWindowIndex(i, repeat, player.shuffleModeEnabled)
            if (i == C.INDEX_UNSET || i == start) return false
            val track = BrowseTree.trackIdOf(player.getMediaItemAt(i).mediaId)?.let(lib::track) ?: continue
            if (!track.onServer || track.id in kept || streams.isOnPhoneWhole(track)) break
        }
        player.seekTo(i, 0)
        player.prepare()
        player.play()
        return true
    }

    // ---- FLAC from the music server ----

    private var downloadTicker: Job? = null
    private var downloadJob: Job? = null
    private var stallJob: Job? = null

    private fun trackAt(index: Int): Track? =
        BrowseTree.trackIdOf(player.getMediaItemAt(index).mediaId)?.let { app.library.library.value?.track(it) }

    /**
     * Puts the next songs' FLAC on the disk, up to [StreamAhead.AHEAD_MS] ahead: more than the
     * player holds in memory. One song at a time, only once the player has a minute in hand.
     */
    private fun downloadAhead() {
        val server = app.server ?: return
        if (downloadJob?.isActive == true) {
            if (server.streamNetwork().metered) ahead.stopDownload()
            return
        }
        if (player.isLoading && player.totalBufferedDuration < 60_000) return
        val timeline = player.currentTimeline
        if (timeline.isEmpty || player.repeatMode == Player.REPEAT_MODE_ONE) return
        val start = player.currentMediaItemIndex
        var untilStart = (player.duration - player.currentPosition).coerceAtLeast(0) // unknown duration: 0
        var i = start
        while (untilStart < StreamAhead.AHEAD_MS) {
            i = timeline.getNextWindowIndex(i, player.repeatMode, player.shuffleModeEnabled)
            if (i == C.INDEX_UNSET || i == start) return
            val track = trackAt(i) ?: continue
            val source = player.getMediaItemAt(i).localConfiguration?.uri?.let { streams.toDownload(it, track) }
            if (source != null) {
                downloadJob = scope.launch {
                    try {
                        withContext(Dispatchers.IO) { ahead.download(source) }
                    } catch (e: IOException) {
                        delay(15_000) // stopped, or the connection failed: not again at once
                    }
                }
                return
            }
            untilStart += track.durationMs.coerceAtLeast(1_000)
        }
    }

    /** A weak signal doesn't fail, it only stalls: when a FLAC does for [STALL_MS], its Opus takes over. */
    private fun watchForStall() {
        stallJob?.cancel()
        if (app.server == null || !player.playWhenReady || player.playbackState != Player.STATE_BUFFERING) return
        stallJob = scope.launch {
            delay(STALL_MS)
            val entry = player.currentMediaItem?.localConfiguration?.uri ?: return@launch
            if (streams.formatOf(entry) != StreamFormat.FLAC) return@launch
            streams.flacStalled()
            playAsOpus(entry)
        }
    }

    /**
     * Carries on with the current song as Opus from the same position. Opus the server is still
     * converting only plays from its start, so this waits until it's done (a few seconds).
     * False if that didn't work out; true too if the queue has moved on meanwhile.
     */
    private suspend fun playAsOpus(entry: android.net.Uri): Boolean {
        val server = app.server ?: return false
        val track = trackAt(player.currentMediaItemIndex) ?: return false
        if (player.currentPosition > 1_000 && !streams.isCached(track, StreamFormat.OPUS)) {
            var tries = 0
            while (!withContext(Dispatchers.IO) { server.opusCanSeek(track) }) {
                if (++tries == 20) return false
                delay(1_000)
            }
        }
        val item = player.currentMediaItem
        if (item?.localConfiguration?.uri != entry) return true
        val uri = server.streamUri(track) ?: return false
        streams.forceOpus(uri)
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        player.replaceMediaItem(index, item.buildUpon().setUri(uri).build())
        player.seekTo(index, position)
        player.prepare()
        return true
    }

    /** A short tone over the music: two quick beeps for connected, a low buzz for not connected. */
    private fun chime(connected: Boolean) {
        val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 80) }.getOrNull() ?: return
        tone.startTone(if (connected) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 600)
        scope.launch {
            try {
                delay(1_000)
            } finally {
                tone.release()
            }
        }
    }

    override fun onDestroy() {
        carConnection.type.removeObserver(carObserver)
        ahead.stopDownload()
        app.ambient.onWillPlay = null
        app.server?.setInUse("playing", false)
        saveQueue(sync = true)
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // ---- queue persistence ----

    /** The queue went in already shuffled; told to every controller as a session extra, kept with the saved queue. */
    private var mixed = false

    private fun setMixed(value: Boolean) {
        mixed = value
        session?.setSessionExtras(Bundle().apply { putBoolean(BrowseTree.EXTRA_MIXED, value) })
    }


    private suspend fun restoreQueue() {
        val saved = kotlinx.coroutines.withContext(Dispatchers.IO) { app.queueStore.load() }
        if (saved == null || player.mediaItemCount > 0) {
            val hadItems = player.mediaItemCount > 0
            restored = true
            if (hadItems) saveQueue()
            return
        }
        val lib = app.library.awaitLibrary()
        if (player.mediaItemCount == 0) {
            val items = savedItems(saved, lib)
            if (items != null) {
                player.setMediaItems(items.mediaItems, items.startIndex, items.startPositionMs)
                player.shuffleModeEnabled = saved.shuffle
                player.repeatMode = saved.repeatMode
                setMixed(saved.mixed)
                player.prepare()
            }
            restored = true
        } else {
            restored = true
            saveQueue()
        }
    }

    private fun savedItems(saved: QueueStore.Saved, lib: Library): MediaSession.MediaItemsWithStartPosition? {
        val resolved = saved.trackIds.map(lib::track)
        val tracks = resolved.filterNotNull()
        if (tracks.isEmpty()) return null
        val hasCurrent = saved.index in resolved.indices && resolved[saved.index] != null
        val index = if (hasCurrent) resolved.take(saved.index).count { it != null } else 0
        return MediaSession.MediaItemsWithStartPosition(
            tracks.map { tree.queueItem(it, lib) },
            index.coerceIn(0, tracks.lastIndex),
            if (hasCurrent) saved.positionMs else 0,
        )
    }

    private fun saveQueue(sync: Boolean = false) {
        if (!restored || !::player.isInitialized) return
        val ids = List(player.mediaItemCount) { BrowseTree.trackIdOf(player.getMediaItemAt(it).mediaId) ?: "" }
        val snapshot = QueueStore.Saved(ids, player.currentMediaItemIndex, player.currentPosition, player.shuffleModeEnabled, player.repeatMode, mixed)
        if (sync) app.queueStore.save(snapshot)
        else scope.launch(Dispatchers.IO) { app.queueStore.save(snapshot) }
    }

    // ---- session callback ----

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (!controller.isTrusted) return super.onConnect(session, controller)
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(roadNoiseCommand).apply { if (app.server != null) add(onPhoneCommand) }.build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .setMediaButtonPreferences(mediaButtons())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction != ON_PHONE_ACTION && customCommand.customAction != ROAD_NOISE_ACTION) {
                return super.onCustomCommand(session, controller, customCommand, args)
            }
            if (!controller.isTrusted) return Futures.immediateFuture(SessionResult(SessionError.ERROR_PERMISSION_DENIED))
            val server = app.server
            if (customCommand.customAction == ROAD_NOISE_ACTION) app.roadNoise.choose(app.roadNoise.state.value.level.next())
            else if (server != null && server.settings.value.enabled && !server.connected.value) server.checkNow()
            else app.library.setOnPhoneOnly(!app.library.onPhoneOnly.value)
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            app.library.start()
            return Futures.immediateFuture(LibraryResult.ofItem(tree.root(), LibraryParams.Builder().setExtras(tree.rootExtras()).build()))
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            tree.item(mediaId, app.library.awaitShown())?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val children = tree.children(parentId, app.library.awaitShown())
            if (children == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            else LibraryResult.ofItemList(children.page(page, pageSize), params)
        }

        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            // Logged to find why search didn't work in Android Auto (2026-11-17): who asks, what, how many.
            val started = android.os.SystemClock.elapsedRealtime()
            val count = tree.search(query, app.library.awaitShown()).size
            android.util.Log.i("LocalBeat", "Search from ${browser.packageName} (trusted ${browser.isTrusted}, v${browser.controllerVersion}): " +
                "\"$query\" -> $count results in ${android.os.SystemClock.elapsedRealtime() - started} ms")
            session.notifySearchResultChanged(browser, query, count, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val items = tree.search(query, app.library.awaitShown()).page(page, pageSize)
            android.util.Log.i("LocalBeat", "Search results to ${browser.packageName}: \"$query\" page $page size $pageSize -> ${items.size} items")
            LibraryResult.ofItemList(items, params)
        }

        /** "Add to queue": albums and artists add all their songs. */
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = scope.future {
            val lib = app.library.awaitShown()
            mediaItems.flatMap { item ->
                val id = item.mediaId
                // A track in context is just that track when adding (the context is for "play").
                val q = if ('|' in id) tree.resolve(MediaItem.Builder().setMediaId(BrowseTree.TRACK + BrowseTree.trackIdOf(id)).build(), lib)
                else tree.resolve(item, lib)
                q.tracks.map { tree.queueItem(it, lib) }
            }
        }

        /** "Play": a tapped track plays its album/list from that track. */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>,
            startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val lib = app.library.awaitShown()
            if (mediaItems.size == 1) {
                val q = tree.resolve(mediaItems[0], lib)
                setMixed(q.mixed)
                MediaSession.MediaItemsWithStartPosition(q.tracks.map { tree.queueItem(it, lib) }, q.startIndex, startPositionMs)
            } else {
                setMixed(mediaItems.first().requestMetadata.extras?.getBoolean(BrowseTree.EXTRA_MIXED) == true)
                val tracks = mediaItems.map { item -> BrowseTree.trackIdOf(item.mediaId)?.let(lib::track) }
                val resolved = tracks.filterNotNull().map { tree.queueItem(it, lib) }
                val start = if (resolved.isEmpty()) C.INDEX_UNSET
                else tracks.take(startIndex.coerceAtLeast(0)).count { it != null }.coerceIn(0, resolved.lastIndex)
                MediaSession.MediaItemsWithStartPosition(resolved, start, startPositionMs)
            }
        }

        /** Play pressed with nothing loaded (Bluetooth, Android Auto, after a reboot): resume the saved queue. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val saved = kotlinx.coroutines.withContext(Dispatchers.IO) { app.queueStore.load() }
                ?: throw UnsupportedOperationException("Nothing to resume")
            setMixed(saved.mixed)
            savedItems(saved, app.library.awaitLibrary()) ?: throw UnsupportedOperationException("Saved queue is gone")
        }
    }

    private companion object {
        const val ON_PHONE_ACTION = "com.jimboyo.localbeat.ON_PHONE"
        const val ROAD_NOISE_ACTION = "com.jimboyo.localbeat.ROAD_NOISE"
        const val STALL_MS = 4_000L
    }

    private fun <T> List<T>.page(page: Int, pageSize: Int): List<T> =
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) this
        else drop((page.coerceAtLeast(0).toLong() * pageSize).coerceAtMost(size.toLong()).toInt()).take(pageSize)
}
