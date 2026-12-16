package com.jimboyo.localbeat.ambient

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder
import com.jimboyo.localbeat.LocalBeatApp
import com.jimboyo.localbeat.R
import com.jimboyo.localbeat.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Foreground media service + system `MediaSession` for continuous Background playback.
 * Keeps audio running with the screen off and wires lock-screen / Bluetooth / headset
 * Play, Pause, Next (New variation), and Stop actions to [AmbientController].
 */
class AmbientService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as LocalBeatApp
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val ms = MediaSession(this, "LocalBeatAmbient").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    app.ambient.play()
                }

                override fun onPause() {
                    app.ambient.pause()
                }

                override fun onSkipToNext() {
                    app.ambient.nextVariation()
                }

                override fun onStop() {
                    app.ambient.stop()
                }
            })
            setSessionActivity(openAppIntent())
            isActive = true
        }
        session = ms

        startForeground(
            NOTIFICATION_ID,
            buildNotification(app.ambient.state.value, ms),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )

        scope.launch {
            app.ambient.state.collect { s ->
                if (!s.active) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    updateSession(s, ms)
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, buildNotification(s, ms))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> app.ambient.togglePlay()
            ACTION_VARIATION -> app.ambient.nextVariation()
            ACTION_STOP -> app.ambient.stop()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        session?.run {
            isActive = false
            release()
        }
        session = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateSession(s: AmbientState, ms: MediaSession) {
        val status = s.status
        ms.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Background · ${s.genre.label}")
                .putString(
                    MediaMetadata.METADATA_KEY_ARTIST,
                    "${status.intensityLabel} · ${status.keyName} · ${status.bpm.roundToInt()} BPM",
                )
                .putString(MediaMetadata.METADATA_KEY_ALBUM, status.soundEngine)
                .build()
        )
        val playbackState = if (s.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        ms.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_STOP
                )
                .setState(playbackState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build()
        )
    }

    private fun buildNotification(s: AmbientState, ms: MediaSession): Notification {
        val status = s.status
        val playPauseAction = Notification.Action.Builder(
            if (s.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (s.playing) "Pause" else "Play",
            serviceIntent(ACTION_TOGGLE, 1),
        ).build()
        val variationAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next,
            "New variation",
            serviceIntent(ACTION_VARIATION, 2),
        ).build()
        val stopAction = Notification.Action.Builder(
            android.R.drawable.ic_menu_close_clear_cancel,
            "Stop",
            serviceIntent(ACTION_STOP, 3),
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_all_music)
            .setContentTitle("Background · ${s.genre.label}")
            .setContentText("${status.intensityLabel} · ${status.keyName} · ${status.bpm.roundToInt()} BPM")
            .setSubText(status.soundEngine)
            .setContentIntent(openAppIntent())
            .setOngoing(s.playing)
            .setOnlyAlertOnce(true)
            .addAction(playPauseAction)
            .addAction(variationAction)
            .addAction(stopAction)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(ms.sessionToken)
                    .setShowActionsInCompactView(0, 1)
            )
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Background music", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Playback controls for continuous generated background music"
                    setShowBadge(false)
                }
            )
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun serviceIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this,
        code,
        Intent(this, AmbientService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL_ID = "ambient_playback"
        private const val NOTIFICATION_ID = 4091
        private const val ACTION_TOGGLE = "com.jimboyo.localbeat.ambient.TOGGLE"
        private const val ACTION_VARIATION = "com.jimboyo.localbeat.ambient.VARIATION"
        private const val ACTION_STOP = "com.jimboyo.localbeat.ambient.STOP"
    }
}
