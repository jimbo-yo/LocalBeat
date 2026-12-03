package com.jimboyo.localbeat.tv.player

import android.content.Context
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.tv.core.SavedQueue
import com.jimboyo.localbeat.tv.core.TvSubsonic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class PlaybackStatus {
    IDLE,
    LOADING,
    PLAYING,
    PAUSED,
    ERROR,
}

data class PlayerState(
    val queue: List<Track> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0L,
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val error: String? = null,
) {
    val currentTrack: Track? get() = queue.getOrNull(index)
}

/**
 * Media3 ExoPlayer wrapper for Fire OS 6 / Android TV.
 *
 * - Streams original files directly over HTTP (FLAC, MP3, AAC, ALAC — no transcoding).
 * - Plays only while on screen: [onBackground] pauses and releases the buffer;
 *   [onForeground] resumes from the saved position.
 * - Persists the queue on track change, every 5 s while playing, and on background.
 */
class TvPlayer(
    context: Context,
    private val subsonic: TvSubsonic,
    private val onSaveQueue: (SavedQueue) -> Unit,
    initialSurround: SurroundMode = SurroundMode.OFF,
    private val onSurroundChanged: (SurroundMode) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _surround = MutableStateFlow(initialSurround)
    val surround: StateFlow<SurroundMode> = _surround.asStateFlow()

    /** Real-time PCM tap for full-screen visualizers (dormant unless `analyzer.active == true`). */
    val analyzer: AudioAnalyzer = AudioAnalyzer()

    fun cycleSurround(): SurroundMode {
        val next = _surround.value.next()
        _surround.value = next
        onSurroundChanged(next)
        return next
    }

    private var exo: ExoPlayer? = null
    private var tickJob: Job? = null
    private var lastSaveMs: Long = 0L
    private var resumeOnForeground: Boolean = false
    private var queueLoadedInExo: Boolean = false

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromExo()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromExo()
            if (isPlaying) startTicker() else stopTicker()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncFromExo()
            persistNow()
        }

        override fun onPlayerError(error: PlaybackException) {
            stopTicker()
            _state.value = _state.value.copy(
                status = PlaybackStatus.ERROR,
                error = error.localizedMessage ?: "Playback error (${error.errorCodeName})",
            )
        }
    }

    @OptIn(UnstableApi::class)
    private fun ensureExo(): ExoPlayer {
        exo?.let { return it }
        val visualizer = VisualizerProcessor(analyzer)
        val proLogic = ProLogicProcessor { _surround.value }
        val renderers = object : DefaultRenderersFactory(appContext) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(visualizer, proLogic))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(appContext, renderers)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also {
                it.addListener(listener)
                exo = it
            }
    }

    fun play(queue: List<Track>, index: Int = 0, positionMs: Long = 0L) {
        if (queue.isEmpty()) return
        val clamped = index.coerceIn(0, queue.lastIndex)
        val pos = positionMs.coerceAtLeast(0L)
        _state.value = PlayerState(
            queue = queue,
            index = clamped,
            positionMs = pos,
            status = PlaybackStatus.LOADING,
            error = null,
        )
        val player = ensureExo()
        // Android 7.1 / Fire OS 6 (API 25) has no built-in MediaCodec FLAC decoder (added in API 27).
        val preferWavForFlac = Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1
        val items = queue.map { MediaItem.fromUri(subsonic.streamUrl(it, preferWavForFlac)) }
        player.setMediaItems(items, clamped, pos)
        player.prepare()
        player.playWhenReady = true
        queueLoadedInExo = true
        persistNow()
    }

    /** Shows a restored queue without starting playback (e.g. after > 1 hour away). */
    fun showStopped(queue: List<Track>, index: Int, positionMs: Long) {
        if (queue.isEmpty()) return
        val clamped = index.coerceIn(0, queue.lastIndex)
        queueLoadedInExo = false
        _state.value = PlayerState(
            queue = queue,
            index = clamped,
            positionMs = positionMs.coerceAtLeast(0L),
            status = PlaybackStatus.PAUSED,
            error = null,
        )
    }

    fun playPause() {
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        val player = exo
        if (player == null || !queueLoadedInExo) {
            play(cur.queue, cur.index, cur.positionMs)
            return
        }
        if (player.isPlaying || player.playWhenReady) {
            player.pause()
            syncFromExo()
            persistNow()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(cur.index, 0L)
            }
            player.play()
        }
    }

    fun jump(index: Int) {
        val cur = _state.value
        if (index !in cur.queue.indices) return
        val player = exo
        if (player == null || !queueLoadedInExo) {
            play(cur.queue, index, 0L)
        } else {
            player.seekTo(index, 0L)
            player.playWhenReady = true
            syncFromExo()
            persistNow()
        }
    }

    fun next() {
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        if (cur.index + 1 < cur.queue.size) {
            jump(cur.index + 1)
        }
    }

    fun previous() {
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        val pos = exo?.currentPosition ?: cur.positionMs
        if (pos > 3_000L) {
            seekTo(0L)
        } else if (cur.index > 0) {
            jump(cur.index - 1)
        } else {
            seekTo(0L)
        }
    }

    fun seekBy(deltaMs: Long) {
        val cur = _state.value
        val track = cur.currentTrack ?: return
        val pos = exo?.currentPosition ?: cur.positionMs
        val target = (pos + deltaMs).coerceIn(0L, track.durationMs.coerceAtLeast(0L))
        seekTo(target)
    }

    fun seekTo(positionMs: Long) {
        val player = exo
        if (player != null && queueLoadedInExo) {
            player.seekTo(positionMs.coerceAtLeast(0L))
            syncFromExo()
        } else {
            _state.value = _state.value.copy(positionMs = positionMs.coerceAtLeast(0L))
        }
    }

    /** Rule: plays only while on screen. Stop and release ExoPlayer when leaving the app. */
    fun onBackground() {
        val player = exo
        val wasPlaying = player != null && (player.isPlaying || player.playWhenReady)
        resumeOnForeground = wasPlaying
        if (player != null && queueLoadedInExo) {
            syncFromExo()
            persistNow()
            player.pause()
            player.stop()
            player.removeListener(listener)
            player.release()
            exo = null
            queueLoadedInExo = false
            stopTicker()
            _state.value = _state.value.copy(status = PlaybackStatus.PAUSED)
        }
    }

    fun onForeground() {
        if (resumeOnForeground) {
            resumeOnForeground = false
            val cur = _state.value
            if (cur.queue.isNotEmpty()) {
                play(cur.queue, cur.index, cur.positionMs)
            }
        }
    }

    fun release() {
        stopTicker()
        exo?.let {
            it.removeListener(listener)
            it.release()
        }
        exo = null
        queueLoadedInExo = false
        scope.cancel()
    }

    private fun syncFromExo() {
        val player = exo ?: return
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        val idx = player.currentMediaItemIndex.coerceIn(0, cur.queue.lastIndex)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val status = when {
            player.playerError != null -> PlaybackStatus.ERROR
            player.playbackState == Player.STATE_BUFFERING -> PlaybackStatus.LOADING
            player.isPlaying -> PlaybackStatus.PLAYING
            player.playbackState == Player.STATE_ENDED -> PlaybackStatus.PAUSED
            player.playbackState == Player.STATE_READY -> if (player.playWhenReady) PlaybackStatus.PLAYING else PlaybackStatus.PAUSED
            else -> PlaybackStatus.IDLE
        }
        _state.value = cur.copy(
            index = idx,
            positionMs = pos,
            status = status,
            error = if (status == PlaybackStatus.ERROR) cur.error else null,
        )
    }

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                delay(250L)
                syncFromExo()
                val now = System.currentTimeMillis()
                if (now - lastSaveMs >= 5_000L) {
                    persistNow()
                }
            }
        }
    }

    private fun stopTicker() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun persistNow() {
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        val now = System.currentTimeMillis()
        lastSaveMs = now
        onSaveQueue(
            SavedQueue(
                trackIds = cur.queue.map { it.id },
                index = cur.index,
                positionMs = cur.positionMs,
                savedAtMs = now,
            ),
        )
    }
}
