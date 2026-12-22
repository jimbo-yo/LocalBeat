package com.jimboyo.localbeat

import android.app.Application
import com.jimboyo.localbeat.ambient.AmbientController
import com.jimboyo.localbeat.art.ArtStore
import com.jimboyo.localbeat.audio.EqualizerStore
import com.jimboyo.localbeat.audio.RoadNoiseStore
import com.jimboyo.localbeat.library.LibraryRepository
import com.jimboyo.localbeat.playback.QueueStore
import com.jimboyo.localbeat.playlists.Playlist
import com.jimboyo.localbeat.playlists.PlaylistStore
import com.jimboyo.localbeat.server.MusicServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** App-wide singletons, shared by the UI, the playback service and the artwork provider. */
class LocalBeatApp : Application() {
    lateinit var library: LibraryRepository
        private set
    lateinit var art: ArtStore
        private set
    lateinit var queueStore: QueueStore
        private set
    lateinit var playlists: PlaylistStore
        private set
    lateinit var settings: Settings
        private set
    lateinit var equalizer: EqualizerStore
        private set
    lateinit var roadNoise: RoadNoiseStore
        private set
    lateinit var ambient: AmbientController
        private set
    /** The user's music server; null in the offline edition. */
    val server: MusicServer? by lazy { Edition.musicServer(this) }

    /** Every playlist: the phone's own, then the music server's (Connected edition). */
    fun allPlaylists(): List<Playlist> = playlists.playlists.value + server?.playlists?.value.orEmpty()
    fun playlist(id: String): Playlist? = playlists.get(id) ?: server?.let { s ->
        // A playlist made on the phone keeps its stand-in ID in open pages; the server gives another.
        val real = s.playlistId(id)
        s.playlists.value.firstOrNull { it.id == real }
    }

    override fun onCreate() {
        super.onCreate()
        library = LibraryRepository(this)
        art = ArtStore(this) { track -> server?.coverBytes(track) }
        queueStore = QueueStore(this)
        playlists = PlaylistStore(this)
        settings = Settings(this)
        equalizer = EqualizerStore(this)
        roadNoise = RoadNoiseStore(this)
        ambient = AmbientController(this).apply { bindServer(server) }

        // When the music server is enabled, it is the sole library source (ADR-0002).
        server?.let { s ->
            library.setServerEnabled(s.settings.value.enabled)
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                s.settings.collect { library.setServerEnabled(it.enabled) }
            }
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                s.tracks.collect { library.setServerTracks(it) }
            }
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                s.offline.collect { library.setKept(it.ready) }
            }
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                s.connected.collect { library.setServerConnected(it) }
            }
        }

        // After each scan, drop covers of albums that changed or are gone
        // (skip pruning while an enabled server hasn't loaded its catalogue yet).
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            library.generation.drop(1).collect {
                val waitingForServer = server?.let { it.settings.value.enabled && it.tracks.value.isEmpty() } == true
                if (!waitingForServer) {
                    library.library.value?.let { art.prune(it.albums) }
                    com.jimboyo.localbeat.ui.ArtMemory.clear()
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        com.jimboyo.localbeat.ui.ArtMemory.trim(level)
    }
}
