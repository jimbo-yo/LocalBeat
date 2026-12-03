package com.jimboyo.localbeat.tv

import android.content.Context
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.tv.core.LanAddress
import com.jimboyo.localbeat.tv.core.Playing
import com.jimboyo.localbeat.tv.core.TvLibraryCache
import com.jimboyo.localbeat.tv.core.TvPlaylist
import com.jimboyo.localbeat.tv.core.TvQueueStore
import com.jimboyo.localbeat.tv.core.TvSearchIndex
import com.jimboyo.localbeat.tv.core.TvSubsonic
import com.jimboyo.localbeat.tv.player.SurroundMode
import com.jimboyo.localbeat.tv.player.TvPlayer
import com.jimboyo.localbeat.tv.player.VisualizerMode
import com.jimboyo.localbeat.tv.ui.BlurredBackdrop
import com.jimboyo.localbeat.tv.ui.TopNavBar
import com.jimboyo.localbeat.tv.ui.CoverArtCache
import com.jimboyo.localbeat.tv.ui.EntryPoint
import com.jimboyo.localbeat.tv.ui.ExplorePage
import com.jimboyo.localbeat.tv.ui.LibraryPage
import com.jimboyo.localbeat.tv.ui.LibraryRoute
import com.jimboyo.localbeat.tv.ui.LibraryTab
import com.jimboyo.localbeat.tv.ui.LoadingScreen
import com.jimboyo.localbeat.tv.ui.LocalBeatTvTheme
import com.jimboyo.localbeat.tv.ui.NowPlayingScreen
import com.jimboyo.localbeat.tv.ui.PlayerStrip
import com.jimboyo.localbeat.tv.ui.PlaylistsPage
import com.jimboyo.localbeat.tv.ui.SearchPage
import com.jimboyo.localbeat.tv.ui.SetupScreen
import com.jimboyo.localbeat.tv.ui.SongGroupKind
import com.jimboyo.localbeat.tv.ui.TvColors
import com.jimboyo.localbeat.tv.ui.VisualizerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {
    private class ReadySession(
        val subsonic: TvSubsonic,
        initialLibrary: Library,
        val player: TvPlayer,
        val covers: CoverArtCache,
    ) {
        var library by mutableStateOf(initialLibrary)
    }

    private var session by mutableStateOf<ReadySession?>(null)
    private var searchIndex by mutableStateOf<TvSearchIndex?>(null)
    private var loadingMessage by mutableStateOf<String?>(null)
    private var setupError by mutableStateOf<String?>(null)
    private var setupBusy by mutableStateOf(false)
    private var showSetup by mutableStateOf(false)
    private var page by mutableStateOf(EntryPoint.EXPLORE)
    private var libraryTab by mutableStateOf(LibraryTab.ALBUMS)
    private var libraryStack by mutableStateOf<List<LibraryRoute>>(listOf(LibraryRoute.Home))
    private var playlists by mutableStateOf<List<TvPlaylist>>(emptyList())
    private var selectedPlaylistId by mutableStateOf<String?>(null)
    private var playlistsRefreshing by mutableStateOf(false)
    private var searchQuery by mutableStateOf("")
    private var nowPlaying by mutableStateOf(false)
    private var visualizerOpen by mutableStateOf(false)
    private var visualizerMode by mutableStateOf(VisualizerMode.PRISM_BARS)
    private var focusedCoverId by mutableStateOf("")

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        visualizerMode = VisualizerMode.fromName(prefs.getString(KEY_VISUALIZER_MODE, null))

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
                        visualizerOpen -> setVisualizerVisible(false)
                        nowPlaying -> nowPlaying = false
                        showSetup && session != null -> showSetup = false
                        page == EntryPoint.LIBRARY && libraryStack.size > 1 -> {
                            libraryStack = libraryStack.dropLast(1)
                        }
                        page == EntryPoint.PLAYLISTS && selectedPlaylistId != null -> {
                            selectedPlaylistId = null
                        }
                        else -> {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                        }
                    }
                }
            },
        )

        val savedServer = prefs.getString(KEY_SERVER, DEFAULT_SERVER).orEmpty()
        val savedUser = prefs.getString(KEY_USER, "").orEmpty()
        val savedSecret = prefs.getString(KEY_SECRET, "").orEmpty()

        if (savedServer.isNotBlank() && savedUser.isNotBlank() && savedSecret.isNotBlank()) {
            connectAndLoad(savedServer, savedUser, savedSecret)
        } else {
            showSetup = true
        }

        setContent {
            LocalBeatTvTheme {
                val cur = session
                val loading = loadingMessage

                when {
                    showSetup || (cur == null && loading == null) -> {
                        SetupScreen(
                            initialServer = prefs.getString(KEY_SERVER, DEFAULT_SERVER).orEmpty(),
                            initialUser = prefs.getString(KEY_USER, "").orEmpty(),
                            initialSecret = prefs.getString(KEY_SECRET, "").orEmpty(),
                            initialDevLoginUrl = DEFAULT_DEV_LOGIN,
                            error = setupError,
                            busy = setupBusy,
                            onConnect = { srv, usr, sec -> connectAndLoad(srv, usr, sec) },
                            onLoadDevLogin = { srv, devUrl -> loadDevLoginAndConnect(srv, devUrl) },
                        )
                    }

                    cur == null -> {
                        LoadingScreen(message = loading ?: "Loading your library…")
                    }

                    visualizerOpen -> {
                        val playerState by cur.player.state.collectAsState()
                        VisualizerScreen(
                            state = playerState,
                            analyzer = cur.player.analyzer,
                            mode = visualizerMode,
                            coverCache = cur.covers,
                            onModeChange = { next ->
                                visualizerMode = next
                                prefs.edit().putString(KEY_VISUALIZER_MODE, next.name).apply()
                            },
                        )
                    }

                    nowPlaying -> {
                        val playerState by cur.player.state.collectAsState()
                        val surround by cur.player.surround.collectAsState()
                        Box(modifier = Modifier.fillMaxSize()) {
                            BlurredBackdrop(
                                cache = cur.covers,
                                coverId = playerState.currentTrack?.serverCoverArt.orEmpty(),
                            )
                            NowPlayingScreen(
                                state = playerState,
                                surround = surround,
                                coverCache = cur.covers,
                                onPlayPause = { cur.player.playPause() },
                                onPrevious = { cur.player.previous() },
                                onNext = { cur.player.next() },
                                onJump = { cur.player.jump(it) },
                                onRandomAlbum = { playRandomAlbum(cur) },
                                onCycleSurround = { cur.player.cycleSurround() },
                                onOpenVisualizer = { setVisualizerVisible(true) },
                            )
                        }
                    }

                    else -> {
                        val playerState by cur.player.state.collectAsState()
                        val backdropCover = focusedCoverId.ifBlank {
                            playerState.currentTrack?.serverCoverArt.orEmpty()
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            BlurredBackdrop(
                                cache = cur.covers,
                                coverId = backdropCover,
                            )
                            Column(modifier = Modifier.fillMaxSize()) {
                                TopNavBar(
                                    current = page,
                                    onSelect = { selected ->
                                        if (selected == EntryPoint.LIBRARY && page == EntryPoint.LIBRARY) {
                                            libraryStack = listOf(LibraryRoute.Home)
                                        } else if (selected == EntryPoint.PLAYLISTS && page == EntryPoint.PLAYLISTS) {
                                            selectedPlaylistId = null
                                        }
                                        page = selected
                                    },
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    when (page) {
                                        EntryPoint.EXPLORE -> ExplorePage(
                                            library = cur.library,
                                            coverCache = cur.covers,
                                            onShuffleAll = { playAndOpen(cur, Playing.shuffled(cur.library.tracks)) },
                                            onRandomAlbum = { playRandomAlbum(cur) },
                                            onOpenAlbum = { album ->
                                                libraryStack = listOf(LibraryRoute.Home, LibraryRoute.AlbumDetail(album.id))
                                                page = EntryPoint.LIBRARY
                                            },
                                            onOpenMood = { mood ->
                                                libraryStack = listOf(
                                                    LibraryRoute.Home,
                                                    LibraryRoute.SongGroupDetail(mood.name, SongGroupKind.MOOD, mood.key),
                                                )
                                                page = EntryPoint.LIBRARY
                                            },
                                            onOpenGenre = { genre ->
                                                libraryStack = listOf(
                                                    LibraryRoute.Home,
                                                    LibraryRoute.SongGroupDetail(genre.name, SongGroupKind.GENRE, genre.key),
                                                )
                                                page = EntryPoint.LIBRARY
                                            },
                                            onOpenDecade = { decade ->
                                                libraryStack = listOf(LibraryRoute.Home, LibraryRoute.DecadeDetail(decade.id))
                                                page = EntryPoint.LIBRARY
                                            },
                                            onOpenSettings = {
                                                setupError = null
                                                showSetup = true
                                            },
                                            onFocusCover = { coverId ->
                                                if (coverId.isNotBlank()) focusedCoverId = coverId
                                            },
                                        )

                                        EntryPoint.LIBRARY -> LibraryPage(
                                            library = cur.library,
                                            coverCache = cur.covers,
                                            tab = libraryTab,
                                            route = libraryStack.last(),
                                            onSelectTab = { libraryTab = it },
                                            onNavigate = { next -> libraryStack = libraryStack + next },
                                            onPlayTracks = { tracks, idx -> playAndOpen(cur, tracks, idx) },
                                        )

                                        EntryPoint.PLAYLISTS -> PlaylistsPage(
                                            playlists = playlists,
                                            library = cur.library,
                                            coverCache = cur.covers,
                                            selectedPlaylistId = selectedPlaylistId,
                                            refreshing = playlistsRefreshing,
                                            onSelectPlaylist = { selectedPlaylistId = it },
                                            onRefresh = { refreshPlaylists(cur.subsonic) },
                                            onPlayTracks = { tracks, idx -> playAndOpen(cur, tracks, idx) },
                                        )

                                        EntryPoint.SEARCH -> SearchPage(
                                            query = searchQuery,
                                            searchIndex = searchIndex,
                                            playlists = playlists,
                                            coverCache = cur.covers,
                                            onQueryChange = { searchQuery = it },
                                            onOpenAlbum = { album ->
                                                libraryStack = listOf(LibraryRoute.Home, LibraryRoute.AlbumDetail(album.id))
                                                page = EntryPoint.LIBRARY
                                            },
                                            onOpenArtist = { artist ->
                                                libraryStack = listOf(LibraryRoute.Home, LibraryRoute.ArtistDetail(artist.id))
                                                page = EntryPoint.LIBRARY
                                            },
                                            onOpenPlaylist = { pl ->
                                                selectedPlaylistId = pl.id
                                                page = EntryPoint.PLAYLISTS
                                            },
                                            onPlayTracks = { tracks, idx -> playAndOpen(cur, tracks, idx) },
                                        )
                                    }
                                }
                                PlayerStrip(
                                    state = playerState,
                                    coverCache = cur.covers,
                                    onOpenNowPlaying = { nowPlaying = true },
                                    onPlayPause = { cur.player.playPause() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        session?.player?.onForeground()
    }

    override fun onStop() {
        session?.player?.onBackground()
        super.onStop()
    }

    override fun onDestroy() {
        session?.player?.release()
        session = null
        super.onDestroy()
    }

    /** Fire TV remote media keys work from every screen. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val player = session?.player
        if (player != null && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE,
                -> {
                    player.playPause()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    player.next()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    player.previous()
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    player.seekBy(SEEK_MS)
                    return true
                }

                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    player.seekBy(-SEEK_MS)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun playAndOpen(cur: ReadySession, queue: List<Track>, startIndex: Int = 0) {
        if (queue.isEmpty()) return
        cur.player.play(queue, startIndex, 0L)
        nowPlaying = true
    }

    private fun playRandomAlbum(cur: ReadySession) {
        val albums = cur.library.albums
        if (albums.isNotEmpty()) {
            playAndOpen(cur, albums.random().tracks)
        }
    }

    private fun loadDevLoginAndConnect(server: String, devLoginUrl: String) {
        setupBusy = true
        setupError = null
        lifecycleScope.launch {
            val creds = withContext(Dispatchers.IO) {
                runCatching {
                    val safeUrl = LanAddress.requirePrivate(devLoginUrl)
                    val conn = URL(safeUrl).openConnection() as HttpURLConnection
                    try {
                        conn.connectTimeout = 5_000
                        conn.readTimeout = 10_000
                        val body = conn.inputStream.use { String(TvSubsonic.readLimited(it, 64 * 1024), Charsets.UTF_8) }
                        val o = JSONObject(body)
                        o.getString("name") to o.getString("secret")
                    } finally {
                        conn.disconnect()
                    }
                }
            }
            creds.onSuccess { (u, s) ->
                connectAndLoad(server, u, s)
            }.onFailure { e ->
                setupBusy = false
                setupError = e.message ?: "Could not load dev login"
            }
        }
    }

    private fun refreshPlaylists(subsonic: TvSubsonic) {
        playlistsRefreshing = true
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { subsonic.playlists() }.getOrNull()
            }
            if (loaded != null) playlists = loaded
            playlistsRefreshing = false
        }
    }

    private fun connectAndLoad(server: String, user: String, secret: String) {
        setupBusy = true
        setupError = null
        val cacheFile = File(filesDir, "tv-library.bin")
        loadingMessage = "Loading your library…"
        val tStart = System.nanoTime()
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val sub = TvSubsonic(server, user.trim(), secret.trim())
                    val tCache0 = System.nanoTime()
                    val cached = TvLibraryCache.read(cacheFile, sub.serverKey)
                    val tCache1 = System.nanoTime()
                    if (!cached.isNullOrEmpty()) {
                        Log.i(TAG_TIMING, "cacheRead=${(tCache1 - tCache0) / 1_000_000}ms (${cached.size} tracks)")
                        Triple(sub, cached, /* fromCache = */ true)
                    } else {
                        Log.i(TAG_TIMING, "cacheMiss=${(tCache1 - tCache0) / 1_000_000}ms")
                        withContext(Dispatchers.Main) {
                            loadingMessage = "Connecting to music server…"
                        }
                        val fetched = sub.fetchIndex(etag = null) { detail -> Log.i(TAG_TIMING, "coldFetch: $detail") }
                        val (tracks, newEtag) = when (fetched) {
                            is TvSubsonic.IndexResult.Updated -> fetched.tracks to fetched.etag
                            TvSubsonic.IndexResult.NotModified -> emptyList<Track>() to null
                        }
                        val tWrite0 = System.nanoTime()
                        TvLibraryCache.write(cacheFile, sub.serverKey, tracks)
                        saveIndexEtag(sub.serverKey, newEtag)
                        Log.i(TAG_TIMING, "cacheWrite=${(System.nanoTime() - tWrite0) / 1_000_000}ms")
                        Triple(sub, tracks, /* fromCache = */ false)
                    }
                }
            }
            loaded.onSuccess { (sub, tracks, fromCache) ->
                val tLib0 = System.nanoTime()
                val library = withContext(Dispatchers.Default) { Library(tracks) }
                val tLib1 = System.nanoTime()
                Log.i(
                    TAG_TIMING,
                    "Library()=${(tLib1 - tLib0) / 1_000_000}ms " +
                        "(${library.albums.size} albums, ${library.artists.size} artists, ${library.tracks.size} tracks) | " +
                        "TOTAL_TO_UI=${(tLib1 - tStart) / 1_000_000}ms (fromCache=$fromCache)",
                )
                prefs.edit()
                    .putString(KEY_SERVER, sub.base)
                    .putString(KEY_USER, user.trim())
                    .putString(KEY_SECRET, secret.trim())
                    .apply()

                session?.player?.release()
                val savedSurround = SurroundMode.fromName(prefs.getString(KEY_SURROUND, null))
                val player = TvPlayer(
                    context = applicationContext,
                    subsonic = sub,
                    onSaveQueue = { saved ->
                        prefs.edit().putString(KEY_QUEUE, TvQueueStore.toJson(saved)).apply()
                    },
                    initialSurround = savedSurround,
                    onSurroundChanged = { mode ->
                        prefs.edit().putString(KEY_SURROUND, mode.name).apply()
                    },
                )
                val saved = TvQueueStore.fromJson(prefs.getString(KEY_QUEUE, null))
                val restored = saved?.let { TvQueueStore.restore(it) { id -> library.track(id) != null } }
                if (restored != null) {
                    val queue = restored.trackIds.mapNotNull { library.track(it) }
                    if (queue.isNotEmpty()) {
                        if (TvQueueStore.carriesOn(restored, System.currentTimeMillis())) {
                            player.play(queue, restored.index, restored.positionMs)
                        } else {
                            player.showStopped(queue, restored.index, restored.positionMs)
                        }
                    }
                }

                playlists = emptyList()
                selectedPlaylistId = null
                searchIndex = null
                val ready = ReadySession(sub, library, player, CoverArtCache(sub))
                session = ready
                showSetup = false
                setupBusy = false
                loadingMessage = null

                // Build search index and fetch playlists in the background so startup stays fast.
                lifecycleScope.launch {
                    val tIdx = System.nanoTime()
                    searchIndex = withContext(Dispatchers.Default) { TvSearchIndex(library) }
                    Log.i(TAG_TIMING, "bg TvSearchIndex()=${(System.nanoTime() - tIdx) / 1_000_000}ms")
                }
                lifecycleScope.launch {
                    val tPl = System.nanoTime()
                    val loadedPl = withContext(Dispatchers.IO) { runCatching { sub.playlists() }.getOrNull() }
                    if (loadedPl != null) playlists = loadedPl
                    Log.i(TAG_TIMING, "bg playlists()=${(System.nanoTime() - tPl) / 1_000_000}ms (${playlists.size} lists)")
                }

                // If we booted from the disk cache, silently refresh from the server in the background.
                if (fromCache) {
                    lifecycleScope.launch {
                        val tBg0 = System.nanoTime()
                        val savedEtag = loadIndexEtag(sub.serverKey)
                        val fetched = withContext(Dispatchers.IO) {
                            runCatching {
                                sub.fetchIndex(savedEtag) { detail -> Log.i(TAG_TIMING, "bgRefresh: $detail") }
                            }.getOrNull()
                        }
                        when (fetched) {
                            TvSubsonic.IndexResult.NotModified -> {
                                Log.i(TAG_TIMING, "bgRefreshTotal=${(System.nanoTime() - tBg0) / 1_000_000}ms (304 unchanged)")
                            }
                            is TvSubsonic.IndexResult.Updated -> {
                                withContext(Dispatchers.IO) {
                                    TvLibraryCache.write(cacheFile, sub.serverKey, fetched.tracks)
                                    saveIndexEtag(sub.serverKey, fetched.etag)
                                }
                                val changed = fetched.tracks != tracks
                                Log.i(TAG_TIMING, "bgRefreshTotal=${(System.nanoTime() - tBg0) / 1_000_000}ms (changed=$changed)")
                                if (changed && session === ready) {
                                    val tRelib = System.nanoTime()
                                    val updated = withContext(Dispatchers.Default) { Library(fetched.tracks) }
                                    ready.library = updated
                                    searchIndex = withContext(Dispatchers.Default) { TvSearchIndex(updated) }
                                    Log.i(TAG_TIMING, "bgRebuildLibrary+Index=${(System.nanoTime() - tRelib) / 1_000_000}ms")
                                }
                            }
                            null -> {
                                Log.i(TAG_TIMING, "bgRefreshTotal=${(System.nanoTime() - tBg0) / 1_000_000}ms (failed)")
                            }
                        }
                    }
                }
            }.onFailure { e ->
                setupBusy = false
                loadingMessage = null
                setupError = e.message ?: "Could not connect to server"
                showSetup = true
            }
        }
    }

    private fun setVisualizerVisible(visible: Boolean) {
        visualizerOpen = visible
        if (visible) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun loadIndexEtag(serverKey: String): String? =
        if (prefs.getString(KEY_INDEX_SERVER, null) == serverKey) prefs.getString(KEY_INDEX_ETAG, null) else null

    private fun saveIndexEtag(serverKey: String, etag: String?) {
        prefs.edit()
            .putString(KEY_INDEX_SERVER, serverKey)
            .putString(KEY_INDEX_ETAG, etag)
            .apply()
    }

    companion object {
        private const val TAG_TIMING = "LocalBeatTiming"
        private const val PREFS_NAME = "localbeat_tv"
        private const val KEY_SERVER = "server"
        private const val KEY_USER = "user"
        private const val KEY_SECRET = "secret"
        private const val KEY_QUEUE = "queue"
        private const val KEY_SURROUND = "surround_mode"
        private const val KEY_VISUALIZER_MODE = "visualizer_mode"
        private const val KEY_INDEX_SERVER = "index_server"
        private const val KEY_INDEX_ETAG = "index_etag"
        private const val DEFAULT_SERVER = "http://192.168.50.143:4533"
        private const val DEFAULT_DEV_LOGIN = "http://192.168.50.63:8765/login.json"
        private const val SEEK_MS = 10_000L
    }
}
