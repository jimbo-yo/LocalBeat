package com.jimboyo.localbeat.tv

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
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
import com.jimboyo.localbeat.tv.core.TvPlaylist
import com.jimboyo.localbeat.tv.core.TvQueueStore
import com.jimboyo.localbeat.tv.core.TvSearchIndex
import com.jimboyo.localbeat.tv.core.TvSubsonic
import com.jimboyo.localbeat.tv.player.SurroundMode
import com.jimboyo.localbeat.tv.player.TvPlayer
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
import com.jimboyo.localbeat.tv.ui.Rail
import com.jimboyo.localbeat.tv.ui.SearchPage
import com.jimboyo.localbeat.tv.ui.SetupScreen
import com.jimboyo.localbeat.tv.ui.TvColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {
    private class ReadySession(
        val subsonic: TvSubsonic,
        val library: Library,
        val player: TvPlayer,
        val covers: CoverArtCache,
    )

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

    private val prefs by lazy { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    when {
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

                    nowPlaying -> {
                        val playerState by cur.player.state.collectAsState()
                        val surround by cur.player.surround.collectAsState()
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
                        )
                    }

                    else -> {
                        val playerState by cur.player.state.collectAsState()
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(TvColors.navy),
                        ) {
                            PlayerStrip(
                                state = playerState,
                                coverCache = cur.covers,
                                onOpenNowPlaying = { nowPlaying = true },
                                onPlayPause = { cur.player.playPause() },
                            )
                            Row(modifier = Modifier.weight(1f)) {
                                Rail(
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
                                            onShuffleAll = { playAndOpen(cur, Playing.shuffled(cur.library.tracks)) },
                                            onRandomAlbum = { playRandomAlbum(cur) },
                                            onOpenSettings = {
                                                setupError = null
                                                showSetup = true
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
        loadingMessage = "Connecting to music server…"
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val sub = TvSubsonic(server, user.trim(), secret.trim())
                    val tracks = sub.tracks()
                    withContext(Dispatchers.Main) {
                        loadingMessage = "Organising ${tracks.size} songs…"
                    }
                    sub to Library(tracks)
                }
            }
            result.onSuccess { (sub, library) ->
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
                session = ReadySession(sub, library, player, CoverArtCache(sub))
                showSetup = false
                setupBusy = false
                loadingMessage = null

                // Build search index and fetch playlists in the background so startup stays fast.
                lifecycleScope.launch {
                    searchIndex = withContext(Dispatchers.Default) { TvSearchIndex(library) }
                }
                refreshPlaylists(sub)
            }.onFailure { e ->
                setupBusy = false
                loadingMessage = null
                setupError = e.message ?: "Could not connect to server"
                showSetup = true
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "localbeat_tv"
        private const val KEY_SERVER = "server"
        private const val KEY_USER = "user"
        private const val KEY_SECRET = "secret"
        private const val KEY_QUEUE = "queue"
        private const val KEY_SURROUND = "surround_mode"
        private const val DEFAULT_SERVER = "http://192.168.50.143:4533"
        private const val DEFAULT_DEV_LOGIN = "http://192.168.50.63:8765/login.json"
        private const val SEEK_MS = 10_000L
    }
}
