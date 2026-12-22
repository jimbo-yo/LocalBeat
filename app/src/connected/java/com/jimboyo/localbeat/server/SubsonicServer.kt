package com.jimboyo.localbeat.server

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import com.jimboyo.localbeat.LocalBeatApp
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.LibraryCache
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.playback.StreamAhead
import com.jimboyo.localbeat.playback.StreamFormat
import com.jimboyo.localbeat.playback.StreamNetwork
import com.jimboyo.localbeat.playlists.Playlist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.jimboyo.localbeat.tags.Lyrics
import com.jimboyo.localbeat.tags.LyricsReader
import com.jimboyo.localbeat.tags.OggTags
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The music server over OpenSubsonic (Connected edition). Off until the user
 * turns it on in Settings. The catalogue is fetched on start and on request, and
 * kept in a file so the library shows the server's albums straight away.
 */
class SubsonicServer(private val app: LocalBeatApp) : MusicServer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = app.getSharedPreferences("server", Context.MODE_PRIVATE)
    private val cacheFile = File(app.filesDir, "server-library.bin")
    private val connectivity = app.getSystemService(android.net.ConnectivityManager::class.java)

    private val _settings = MutableStateFlow(
        ServerSettings(
            enabled = prefs.getBoolean("enabled", false),
            address = prefs.getString("address", "").orEmpty(),
            username = prefs.getString("username", "").orEmpty(),
            password = prefs.getString("password", "").orEmpty(),
            useMobileData = prefs.getBoolean("mobileData", false),
            flacOnMobileData = prefs.getBoolean("flacOnMobileData", false),
            connectionSound = prefs.getBoolean("connectionSound", true),
            tunnel = EmbeddedTunnelConfig.fromJson(prefs.getString("tunnel", null)),
        )
    )
    override val settings: StateFlow<ServerSettings> = _settings.asStateFlow()
    private val _status = MutableStateFlow<ServerStatus>(ServerStatus.Off)
    override val status: StateFlow<ServerStatus> = _status.asStateFlow()
    private val _tunnelState = MutableStateFlow(TunnelLinkState.Off)
    override val tunnelState: StateFlow<TunnelLinkState> = _tunnelState.asStateFlow()
    private val _tunnelEndpoint = MutableStateFlow<String?>(null)
    override val tunnelEndpoint: StateFlow<String?> = _tunnelEndpoint.asStateFlow()
    @Volatile private var tunnelBridge: EmbeddedTunnelBridge? = null
    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    override val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()
    private val playlistsFile = File(app.filesDir, "server-playlists.json")
    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    override val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()
    /** The server's playlists as last seen (the edits waiting are shown on top of them). */
    @Volatile private var base: List<Playlist> = emptyList()
    private val editsFile = File(app.filesDir, "server-playlist-edits.json")
    private var queue = EditQueue()
    @Volatile private var formPost = false
    private var sendJob: Job? = null
    /** Playlists made on the phone, by their stand-in ID, once the server gave the real one. */
    private val madeAs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val _pendingEdits = MutableStateFlow(0)
    override val pendingEdits: StateFlow<Int> = _pendingEdits.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    override val playlistNotice: StateFlow<String?> = _notice.asStateFlow()

    @Volatile private var api: SubsonicApi? = null
    private var refreshJob: Job? = null
    private val fetchMutex = Mutex()
    private val downloadMutex = Mutex()
    private val offlineLock = Any()

    // ---- the connection: connected or not, with a steadiness rule ----
    private val gate = ConnectionGate(STEADY_MS)
    private val networkLock = Any()
    @Volatile private var activeNetwork: android.net.Network? = null
    /** The default network is Wi-Fi (or wired) as last seen; see the network callback. */
    @Volatile private var onWifi = true
    @Volatile private var lastValidated = false
    @Volatile private var lastWifiLostAt = 0L
    private var handoffKickJob: Job? = null
    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()
    /** The last successful connection's details, shown again on reconnecting. */
    @Volatile private var lastConnected: ServerStatus.Connected? = null
    /** Whether the catalogue has been fetched from this server since it was set up. */
    @Volatile private var fetched = false
    /** When the catalogue was last fetched (elapsedRealtime), to fetch it again when it's old. */
    @Volatile private var lastFetch = 0L
    private val inUse = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** Wakes the watcher early (network changed, a stream failed, came into use). */
    private val kick = Channel<Unit>(Channel.CONFLATED)
    private var watchJob: Job? = null

    // Kept songs: files named by track ID in filesDir/offline (".part" while downloading).
    private val offlineDir = File(app.filesDir, "offline").apply { mkdirs() }
    private val keptBaseFile = File(app.filesDir, "kept-base.json")
    private val keptEditsFile = File(app.filesDir, "kept-edits.json")
    private val revisionsFile = File(app.filesDir, "offline-revisions.json")
    @Volatile private var supportsKept = false
    @Volatile private var keptBase = KeptSnapshot()
    @Volatile private var keptEdits: List<KeptOp> = emptyList()
    private var legacyPinned: Set<String> = emptySet()
    private val revisions = HashMap<String, String>()
    private var sendKeptJob: Job? = null
    private val _offline = MutableStateFlow(OfflineState())
    override val offline: StateFlow<OfflineState> = _offline.asStateFlow()
    private var downloadJob: Job? = null

    init {
        legacyPinned = LinkedHashSet(prefs.getStringSet("pinned", emptySet()).orEmpty())
        loadRevisions()
        restoreKept()
        // Leftovers: half-downloaded files from an interrupted run.
        offlineDir.listFiles()?.forEach { if (it.name.endsWith(".part")) it.delete() }
        val initialPinned = LinkedHashSet(legacyPinned)
        val initialReady = initialPinned.filter { File(offlineDir, it).exists() }.toSet()
        val effectiveKept = KeptSync.applyOps(keptBase, keptEdits)
        _offline.value = OfflineState(
            pinned = initialPinned,
            ready = initialReady,
            keptAlbums = effectiveKept.albums,
            keptPlaylists = effectiveKept.playlists,
        )
        countBytes()

        val initNet = connectivity.activeNetwork
        val initCaps = runCatching { initNet?.let(connectivity::getNetworkCapabilities) }.getOrNull()
        if (initNet != null && initCaps != null) {
            activeNetwork = initNet
            onWifi = isWifi(initCaps)
            lastValidated = initCaps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

        val s = _settings.value
        KeptSyncWorker.schedule(app, s.enabled && s.address.isNotBlank())
        if (s.enabled && s.address.isNotBlank()) {
            api = apiFor(s)
            updateWatch()
            scope.launch {
                loadSavedCatalogue()
                recomputeOffline()
                fetch()
            }
        } else {
            scope.launch {
                _tracks.value = pinnedOnly()
                restorePlaylists()
                recomputeOffline()
            }
        }

        // Downloads waiting for Wi-Fi (or for the server) carry on when the network changes.
        connectivity.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                var shouldReprobe = false
                var preferPublic = false
                var immediateBlocked = false
                synchronized(networkLock) {
                    if (network == activeNetwork) return
                    val caps = runCatching { connectivity.getNetworkCapabilities(network) }.getOrNull()
                    val wifi = caps?.let(::isWifi) ?: false
                    val validated = caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) ?: false
                    val now = SystemClock.elapsedRealtime()
                    val wasOnWifi = onWifi || (lastWifiLostAt > 0L && now - lastWifiLostAt <= WIFI_HANDOFF_WINDOW_MS)
                    activeNetwork = network
                    onWifi = wifi
                    lastValidated = validated
                    shouldReprobe = true
                    preferPublic = !wifi
                    if ((wifi && !wasOnWifi) || (!wifi && wasOnWifi && _settings.value.useMobileData)) {
                        gate.newNetwork(now)
                    }
                    immediateBlocked = !wifi && !_settings.value.useMobileData
                }
                syncTunnelForNetwork()
                if (shouldReprobe && meteredBlock() == null) tunnelBridge?.reprobe(preferPublic = preferPublic)
                refreshTunnelState()
                scheduleHandoffKicks(immediateIfBlocked = immediateBlocked)
                resumeDownloads()
            }

            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                var shouldReprobe = false
                var preferPublic = false
                var shouldSchedule = false
                var immediateBlocked = false
                synchronized(networkLock) {
                    if (activeNetwork != null && network != activeNetwork) return
                    val wifi = isWifi(caps)
                    val validated = caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    val becameValidated = validated && !lastValidated
                    if (activeNetwork != null && wifi == onWifi && !becameValidated) return
                    val prevNull = activeNetwork == null
                    val now = SystemClock.elapsedRealtime()
                    val wasOnWifi = onWifi || (lastWifiLostAt > 0L && now - lastWifiLostAt <= WIFI_HANDOFF_WINDOW_MS)
                    activeNetwork = network
                    onWifi = wifi
                    lastValidated = validated
                    preferPublic = !wifi
                    if (prevNull || wifi != wasOnWifi) {
                        shouldReprobe = true
                        shouldSchedule = true
                        if ((wifi && !wasOnWifi) || (!wifi && wasOnWifi && _settings.value.useMobileData)) {
                            gate.newNetwork(now)
                        }
                        immediateBlocked = !wifi && !_settings.value.useMobileData
                    } else if (becameValidated) {
                        val ts = tunnelBridge?.state()
                        shouldReprobe = ts == TunnelLinkState.Connecting || ts == TunnelLinkState.Stalled
                        shouldSchedule = true
                    }
                }
                syncTunnelForNetwork()
                if (shouldReprobe && meteredBlock() == null) tunnelBridge?.reprobe(preferPublic = preferPublic)
                refreshTunnelState()
                if (shouldSchedule) scheduleHandoffKicks(immediateIfBlocked = immediateBlocked)
                resumeDownloads()
            }

            override fun onLinkPropertiesChanged(network: android.net.Network, linkProperties: android.net.LinkProperties) {
                var shouldReprobe = false
                var preferPublic = false
                synchronized(networkLock) {
                    if (network != activeNetwork) return
                    val ts = tunnelBridge?.state()
                    if (ts == TunnelLinkState.Connecting || ts == TunnelLinkState.Stalled) {
                        shouldReprobe = true
                        preferPublic = !onWifi
                    }
                }
                syncTunnelForNetwork()
                if (shouldReprobe && meteredBlock() == null) {
                    tunnelBridge?.reprobe(preferPublic = preferPublic)
                    refreshTunnelState()
                    scheduleHandoffKicks(immediateIfBlocked = false)
                } else {
                    refreshTunnelState()
                }
            }

            override fun onLost(network: android.net.Network) {
                synchronized(networkLock) {
                    if (activeNetwork != null && network != activeNetwork) return
                    if (onWifi) lastWifiLostAt = SystemClock.elapsedRealtime()
                    activeNetwork = null
                    onWifi = false
                    lastValidated = false
                    handoffKickJob?.cancel()
                }
                refreshTunnelState()
                kick.trySend(Unit)
            }
        })
    }

    private fun isWifi(caps: android.net.NetworkCapabilities): Boolean =
        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)

    private fun scheduleHandoffKicks(immediateIfBlocked: Boolean) {
        synchronized(networkLock) {
            handoffKickJob?.cancel()
            if (immediateIfBlocked || meteredBlock() != null) {
                kick.trySend(Unit)
                return
            }
            handoffKickJob = scope.launch {
                delay(400)
                refreshTunnelState()
                kick.trySend(Unit)
                delay(2_100)
                refreshTunnelState()
                if (!_connected.value) kick.trySend(Unit)
                delay(4_500)
                refreshTunnelState()
                if (!_connected.value) kick.trySend(Unit)
            }
        }
    }

    private fun resumeDownloads() {
        if (_offline.value.waiting != null) startDownloads()
    }

    override fun update(settings: ServerSettings) {
        val s = settings.copy(address = settings.address.trim(), username = settings.username.trim())
        prefs.edit {
            putBoolean("enabled", s.enabled)
            putString("address", s.address)
            putString("username", s.username)
            putString("password", s.password)
            putBoolean("mobileData", s.useMobileData)
            putBoolean("flacOnMobileData", s.flacOnMobileData)
            putBoolean("connectionSound", s.connectionSound)
            if (s.tunnel != null) putString("tunnel", s.tunnel.toJson()) else remove("tunnel")
        }
        val old = _settings.value
        _settings.value = s
        // Only the mobile-data, FLAC or sound switch changed: no need to reconnect.
        if (old != s && api != null &&
            old.copy(useMobileData = s.useMobileData, flacOnMobileData = s.flacOnMobileData, connectionSound = s.connectionSound) == s
        ) {
            if (old.useMobileData != s.useMobileData) syncTunnelForNetwork()
            kick.trySend(Unit)
            startDownloads()
            return
        }
        refreshJob?.cancel()
        sendJob?.cancel()
        sendJob = null
        sendKeptJob?.cancel()
        sendKeptJob = null
        madeAs.clear()
        formPost = false
        supportsKept = false
        gate.reset()
        fetched = false
        lastConnected = null
        _connected.value = false
        KeptSyncWorker.schedule(app, s.enabled && s.address.isNotBlank())
        if (!s.enabled) {
            // Hide the server's songs, except the ones kept on the phone; keep the saved
            // list for when it's turned back on.
            stopTunnel()
            api = null
            _status.value = ServerStatus.Off
            updateWatch()
            refreshJob = scope.launch { _tracks.value = pinnedOnly(); restorePlaylists(); restoreKept(); recomputeOffline() }
            return
        }
        if (s.address.isBlank()) {
            api = null
            _status.value = ServerStatus.Failed("Enter the server's address")
            return
        }
        api = apiFor(s)
        updateWatch()
        refreshJob = scope.launch {
            // Show the last known songs straight away, even if the server can't be reached now.
            if (_tracks.value.isEmpty()) loadSavedCatalogue()
            // Another server or user: not their playlists or Kept list.
            restorePlaylists()
            restoreKept()
            recomputeOffline()
            fetch()
        }
    }

    override suspend fun claimInvite(inviteText: String): Result<String> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            InviteClaimer.claim(inviteText, _settings.value) { newSettings ->
                update(newSettings)
            }.map { it.deviceName }
        }

    /** The song list (and playlists) saved after the last successful fetch, if from this server and user. */
    private fun loadSavedCatalogue() {
        savedCatalogue()?.let { if (api != null) _tracks.value = it }
        restorePlaylists()
    }

    /** The playlists saved after the last fetch, if they're from this server and user. */
    private fun savedPlaylists(): List<Playlist> {
        if (prefs.getString("playlistsFor", null) != serverKey()) return emptyList()
        return runCatching { playlistsFromJson(playlistsFile.readText()) }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun savePlaylists(lists: List<Playlist>) {
        runCatching {
            val tmp = File(playlistsFile.path + ".tmp")
            try {
                tmp.writeText(playlistsToJson(lists))
                if (!tmp.renameTo(playlistsFile)) throw IOException("can't replace ${playlistsFile.name}")
                prefs.edit { putString("playlistsFor", serverKey()) }
            } catch (e: Exception) {
                tmp.delete()
                throw e
            }
        }.onFailure { Log.w(TAG, "Saving the server's playlists: ${it.message}") }
    }

    // ---- editing playlists (docs/control.md step 5) ----

    /** The saved playlists and the edits still to send, for this server and user. */
    private fun restorePlaylists() {
        formPost = prefs.getString("formPostFor", null) == serverKey() && prefs.getBoolean("formPost", false)
        loadEdits()
        setBase(savedPlaylists())
    }

    override val playlistsOnServer: Boolean get() = _settings.value.let { it.enabled && it.address.isNotBlank() }

    @Synchronized
    private fun setBase(lists: List<Playlist>) {
        base = lists
        publishPlaylists()
    }

    /** The user (not the device) the playlists belong to: the owner of their own ones. */
    private fun me(): String = base.firstOrNull { !it.readOnly && it.owner.isNotEmpty() }?.owner ?: _settings.value.username

    @Synchronized
    private fun publishPlaylists() {
        _playlists.value = PlaylistEdits.applyAll(base, queue.edits, me())
        _pendingEdits.value = queue.edits.size
    }

    @Synchronized
    private fun loadEdits() {
        queue = if (prefs.getString("editsFor", null) != serverKey()) EditQueue()
        else runCatching { PlaylistEdits.fromJson(editsFile.readText()) }.getOrDefault(EditQueue())
    }

    @Synchronized
    private fun saveEdits() {
        runCatching {
            val tmp = File(editsFile.path + ".tmp")
            tmp.writeText(PlaylistEdits.toJson(queue))
            if (!tmp.renameTo(editsFile)) throw IOException("can't replace ${editsFile.name}")
            prefs.edit { putString("editsFor", serverKey()) }
        }.onFailure { Log.w(TAG, "Saving playlist changes: ${it.message}") }
    }

    private fun edit(id: String, build: (String) -> PlaylistEdit) {
        synchronized(this) {
            val e = build(madeAs[id] ?: id)
            queue = PlaylistEdits.enqueue(queue, e, base)
            saveEdits()
            publishPlaylists()
        }
        startSending()
    }

    override fun playlistId(id: String): String = madeAs[id] ?: id

    override fun createPlaylist(name: String, trackIds: List<String>): String {
        val id = PlaylistEdits.NEW + java.util.UUID.randomUUID().toString().take(8)
        edit(id) { PlaylistEdit.Create(it, name.trim().ifEmpty { "Playlist" }, trackIds) }
        return id
    }
    override fun addToPlaylist(id: String, trackIds: List<String>) { if (trackIds.isNotEmpty()) edit(id) { PlaylistEdit.Add(it, trackIds) } }
    override fun removeFromPlaylist(id: String, positions: List<Int>) { if (positions.isNotEmpty()) edit(id) { PlaylistEdit.Remove(it, positions) } }
    override fun setPlaylistSongs(id: String, trackIds: List<String>) = edit(id) { PlaylistEdit.SetSongs(it, trackIds) }
    override fun renamePlaylist(id: String, name: String) { if (name.isNotBlank()) edit(id) { PlaylistEdit.Rename(it, name.trim()) } }
    override fun deletePlaylist(id: String) = edit(id) { PlaylistEdit.Delete(it) }
    override fun clearPlaylistNotice() { _notice.value = null }

    @Synchronized
    private fun startSending() {
        if (queue.edits.isEmpty() || sendJob?.isActive == true) return
        sendJob = scope.launch { sendEdits() }
    }

    /**
     * Sends the waiting edits in order while the server answers; stops (to retry
     * later) when it doesn't. Doesn't wait to count as connected (the steadiness
     * rule is for music); only "not on mobile data" applies, as for everything.
     */
    private fun sendEdits() {
        val a = api ?: return
        val key = serverKey()
        if (meteredBlock() != null) return
        fun resolveSongIds(trackIds: List<String>): List<String>? {
            if (trackIds.isEmpty()) return emptyList()
            val songIds = _tracks.value.associate { it.id to it.serverSongId }
            val resolved = trackIds.mapNotNull { songIds[it] }
            // Wait for fetch() if the catalogue isn't loaded yet so we never drop songs or wipe a playlist.
            if (resolved.size < trackIds.size && !fetched) return null
            return resolved
        }
        while (true) {
            if (api !== a) return
            val e = synchronized(this) { queue.edits.firstOrNull() } ?: break
            val usePost = formPost
            try {
                if (e is PlaylistEdit.Create) {
                    val songIds = resolveSongIds(e.songs) ?: return
                    val made = a.createPlaylist(e.name, songIds, usePost)
                    val p = SubsonicApi.toPlaylist(key, a.username, made) ?: throw IOException("no playlist ID")
                    synchronized(this) {
                        if (api !== a) return
                        madeAs[e.playlistId] = p.id
                        queue = PlaylistEdits.created(queue, e.playlistId, p.id, p.changed)
                        base = listOf(p) + base
                    }
                } else {
                    val songIds = when (e) {
                        is PlaylistEdit.Add -> resolveSongIds(e.songs) ?: return
                        is PlaylistEdit.SetSongs -> resolveSongIds(e.songs) ?: return
                        else -> emptyList()
                    }
                    val now = a.playlist(e.playlistId)
                    if (api !== a) return
                    val known = synchronized(this) { queue.known[e.playlistId] }.orEmpty()
                    val name = synchronized(this) { base.firstOrNull { it.id == e.playlistId }?.name } ?: "A playlist"
                    if (now == null || (known.isNotEmpty() && now.optString("changed") != known)) {
                        // Changed (or deleted) elsewhere: the server's version wins.
                        val theirs = now?.let { SubsonicApi.toPlaylist(key, a.username, it) }
                        synchronized(this) {
                            if (api !== a) return
                            queue = PlaylistEdits.dropPlaylist(queue, e.playlistId)
                            base = if (theirs == null) base.filter { it.id != e.playlistId } else base.map { if (it.id == theirs.id) theirs else it }
                        }
                        if (e !is PlaylistEdit.Delete) _notice.value =
                            if (theirs == null) "“$name” is no longer on the music server; your changes to it weren't kept"
                            else "“$name” was changed elsewhere; the music server's version is kept"
                    } else {
                        when (e) {
                            is PlaylistEdit.Add -> a.updatePlaylist(e.playlistId, add = songIds, formPost = usePost)
                            is PlaylistEdit.Remove -> a.updatePlaylist(e.playlistId, remove = e.positions, formPost = usePost)
                            is PlaylistEdit.SetSongs -> a.setPlaylistSongs(e.playlistId, songIds, usePost)
                            is PlaylistEdit.Rename -> a.updatePlaylist(e.playlistId, name = e.name, formPost = usePost)
                            is PlaylistEdit.Delete -> a.deletePlaylist(e.playlistId)
                            is PlaylistEdit.Create -> Unit
                        }
                        // The mutation succeeded: consume it even if the follow-up read fails so we never replay it.
                        val after = if (e is PlaylistEdit.Delete) null else runCatching {
                            a.playlist(e.playlistId)?.let { SubsonicApi.toPlaylist(key, a.username, it) }
                        }.getOrNull()
                        synchronized(this) {
                            if (api !== a) return
                            queue = PlaylistEdits.sent(queue, after?.changed)
                            if (e is PlaylistEdit.Delete) base = base.filter { it.id != e.playlistId }
                            else if (after != null) base = base.map { if (it.id == after.id) after else it }
                        }
                    }
                }
            } catch (x: SubsonicApi.SubsonicException) {
                // The server refused it (not ours, a song it doesn't have…): drop it and say so.
                Log.w(TAG, "Playlist change refused: ${x.message}")
                synchronized(this) {
                    if (api !== a) return
                    queue = PlaylistEdits.dropPlaylist(queue, e.playlistId)
                }
                _notice.value = "The music server didn't take a playlist change: ${x.message}"
            } catch (x: Exception) {
                Log.w(TAG, "Sending playlist changes: ${x.message}; will retry")
                return
            } finally {
                synchronized(this) {
                    if (api === a) {
                        saveEdits()
                        savePlaylists(base)
                        publishPlaylists()
                    }
                }
            }
        }
    }

    private fun savedCatalogue(): List<Track>? =
        if (prefs.getString("savedFor", null) != serverKey()) null else LibraryCache.read(cacheFile)

    /** With the server off: just the songs kept on the phone. */
    private fun pinnedOnly(): List<Track> {
        val ready = _offline.value.ready
        return if (ready.isEmpty()) emptyList() else savedCatalogue()?.filter { it.id in ready }.orEmpty()
    }

    override fun refresh() {
        if (api == null) return
        refreshJob?.cancel()
        refreshJob = scope.launch { fetch() }
    }

    private suspend fun fetch() = fetchMutex.withLock {
        val a = api ?: return@withLock
        val key = serverKey()
        _status.value = ServerStatus.Connecting
        try {
            val ping = a.ping()
            val extensions = if (ping.openSubsonic) a.extensions() else emptySet()
            val albums = a.albums()
            val songs = a.songs()
            val tracks = SubsonicApi.toTracks(key, albums, songs)
            if (api !== a) return@withLock // settings changed meanwhile
            _tracks.value = tracks
            LibraryCache.write(cacheFile, tracks)
            val supportsFormPost = "formPost" in extensions
            val hasKept = "localbeatKept" in extensions
            formPost = supportsFormPost
            supportsKept = hasKept
            prefs.edit {
                putString("savedFor", key)
                putString("formPostFor", key)
                putBoolean("formPost", supportsFormPost)
                putString("keptExtFor", key)
                putBoolean("keptExt", hasKept)
            }
            // Playlists: a server without them (or a failure here) keeps the songs working.
            runCatching { a.playlists().mapNotNull { SubsonicApi.toPlaylist(key, a.username, it) } }
                .onSuccess { lists ->
                    synchronized(this) {
                        if (api === a) {
                            setBase(lists)
                            savePlaylists(lists)
                        }
                    }
                }
                .onFailure { Log.w(TAG, "Server playlists: ${it.message}") }
            // Per-device Kept list (ADR-0002): migrate legacy pins once, flush queued edits, else fetch.
            if (hasKept && api === a) {
                migrateLegacyPinsIfNeeded(tracks)
                syncKeptWithServer(a)
            }
            if (api !== a) return@withLock
            recomputeOffline()
            val connectedStatus = ServerStatus.Connected(ping.type, ping.version, tracks.size, extensions)
            lastConnected = connectedStatus
            fetched = true
            lastFetch = SystemClock.elapsedRealtime()
            _status.value = connectedStatus
            // A fresh, complete fetch: connected now (unless music can't come from it on this network).
            if (meteredBlock() == null) {
                gate.connectNow()
                _connected.value = true
                if (hasKept) runCatching { reportStatusNow(a) }
            } else {
                gate.onFailure(SystemClock.elapsedRealtime())
                setConnected(false)
            }
            startDownloads()
            startSending()
            startSendingKept()
            Log.i(TAG, "Server: ${ping.type} ${ping.version}, ${albums.size} albums, ${tracks.size} songs, extensions $extensions")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (api !== a) return@withLock
            Log.w(TAG, "Server: ${e.message}")
            gate.onFailure(SystemClock.elapsedRealtime())
            _connected.value = false
            _status.value = ServerStatus.Failed(
                when {
                    e is SubsonicApi.SubsonicException && (e.code == 40 || e.code == 41) -> "Wrong username or password"
                    e is SubsonicApi.SubsonicException -> e.message ?: "The server refused"
                    e is java.net.UnknownHostException || e is java.net.ConnectException ||
                        e is java.net.SocketTimeoutException || e is java.net.NoRouteToHostException ->
                        "Can't reach the server. Is WireGuard on, and the address right?"
                    else -> e.message ?: "Can't connect"
                }
            )
        } finally {
            refreshTunnelState()
        }
    }

    @Synchronized
    private fun stopTunnel() {
        tunnelBridge?.close()
        tunnelBridge = null
        _tunnelState.value = TunnelLinkState.Off
        _tunnelEndpoint.value = null
    }

    private fun refreshTunnelState() {
        val b = tunnelBridge
        _tunnelState.value = b?.state() ?: TunnelLinkState.Off
        _tunnelEndpoint.value = b?.activeEndpoint()
    }

    private fun urlPort(address: String): Int {
        val u = runCatching { java.net.URI(address.trim()) }.getOrNull()
        val p = u?.port ?: -1
        return if (p > 0) p else if (address.trim().startsWith("https://")) 443 else 80
    }

    @Synchronized
    private fun syncTunnelForNetwork() {
        val s = _settings.value
        if (!s.enabled || s.tunnel == null || meteredBlock() != null) {
            stopTunnel()
            return
        }
        if (tunnelBridge == null && s.address.isNotBlank()) {
            api = apiFor(s)
        }
    }

    @Synchronized
    private fun apiFor(s: ServerSettings): SubsonicApi {
        val tun = s.tunnel
        if (tun == null || meteredBlock() != null) {
            stopTunnel()
            refreshTunnelState()
            return SubsonicApi(s.address, s.username, s.password)
        }
        val existing = tunnelBridge
        val bridge = if (existing != null && existing.config == tun) {
            existing
        } else {
            stopTunnel()
            EmbeddedTunnelBridge.start(tun)?.also { tunnelBridge = it }
        }
        refreshTunnelState()
        val base = bridge?.baseUrlFor(urlPort(s.address)) ?: s.address
        return SubsonicApi(base, s.username, s.password)
    }

    /** Keeps song IDs apart when the address or user changes. */
    private fun serverKey() = _settings.value.let { "${SubsonicApi.normalize(it.address)}|${it.username}" }

    override fun streamUri(track: Track): Uri? {
        if (!track.onServer) return null
        offlineFile(track.id)?.let { return Uri.fromFile(it) }
        return api?.let { Uri.parse(it.streamUrl(track.serverSongId)) }
    }

    override fun resolve(uri: Uri): Uri {
        when (uri.scheme) {
            "http", "https" -> {
                val songId = uri.getQueryParameter("id") ?: return uri
                val id = SubsonicApi.trackId(serverKey(), songId)
                return offlineFile(id)?.let(Uri::fromFile) ?: uri
            }
            "file" -> {
                val file = File(uri.path ?: return uri)
                if (file.parentFile != offlineDir || file.exists()) return uri
                // Removed from the phone since it was queued: stream it instead.
                val track = _tracks.value.firstOrNull { it.id == file.name } ?: return uri
                return api?.let { Uri.parse(it.streamUrl(track.serverSongId)) } ?: uri
            }
            else -> return uri
        }
    }

    override fun trackOfStream(uri: Uri): Track? {
        val id = SubsonicApi.trackId(serverKey(), uri.getQueryParameter("id") ?: return null)
        return _tracks.value.firstOrNull { it.id == id }
    }

    override fun streamSource(uri: Uri, format: StreamFormat): StreamSource {
        val url = uri.toString()
        return StreamSource(
            if (format == StreamFormat.FLAC) Uri.parse(SubsonicApi.originalUrl(url)) else uri,
            streamCacheKey(uri.getQueryParameter("id").orEmpty(), format),
        )
    }

    override fun streamCacheKey(track: Track, format: StreamFormat) = streamCacheKey(track.serverSongId, format)

    /** By the address in Settings: through the built-in tunnel, streams come from a local one that changes. */
    private fun streamCacheKey(songId: String, format: StreamFormat) =
        StreamAhead.cacheKey(SubsonicApi.normalize(_settings.value.address), songId, format)

    override fun streamNetwork(): StreamNetwork {
        val caps = runCatching { connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities) }.getOrNull()
        return StreamNetwork(
            metered = connectivity.isActiveNetworkMetered,
            // Through a VPN this is its underlying network's. Unknown counts as not roaming; metered still holds.
            roaming = caps != null && !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING),
            dataSaver = connectivity.restrictBackgroundStatus != android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED,
        )
    }

    override fun opusCanSeek(track: Track): Boolean {
        val a = api ?: return false
        if (meteredBlock() != null) return false
        return runCatching {
            val c = URL(a.streamUrl(track.serverSongId)).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 5_000
                c.readTimeout = 5_000
                c.setRequestProperty("Range", "bytes=0-0")
                // Still converting: 200, without ranges.
                c.responseCode == HttpURLConnection.HTTP_PARTIAL
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
    }

    private fun offlineFile(id: String): File? =
        if (id in _offline.value.ready) File(offlineDir, id).takeIf { it.exists() } else null

    // ---- keeping songs on the phone (ADR-0002: per-device Kept albums & playlists) ----

    private fun restoreKept() {
        val key = serverKey()
        supportsKept = prefs.getString("keptExtFor", null) == key && prefs.getBoolean("keptExt", false)
        synchronized(offlineLock) {
            keptBase = if (prefs.getString("keptFor", null) == key) {
                runCatching { KeptSync.snapshotFromJson(keptBaseFile.readText()) }.getOrDefault(KeptSnapshot())
            } else KeptSnapshot()
            keptEdits = if (prefs.getString("keptEditsFor", null) == key) {
                runCatching { KeptSync.opsFromJson(keptEditsFile.readText()) }.getOrDefault(emptyList())
            } else emptyList()
        }
    }

    private fun saveKeptBase(snapshot: KeptSnapshot) {
        runCatching {
            val tmp = File(keptBaseFile.path + ".tmp")
            tmp.writeText(KeptSync.snapshotToJson(snapshot))
            if (!tmp.renameTo(keptBaseFile)) throw IOException("can't replace ${keptBaseFile.name}")
            prefs.edit { putString("keptFor", serverKey()) }
        }.onFailure { Log.w(TAG, "Saving Kept snapshot: ${it.message}") }
    }

    private fun saveKeptEdits(ops: List<KeptOp>) {
        runCatching {
            val tmp = File(keptEditsFile.path + ".tmp")
            tmp.writeText(KeptSync.opsToJson(ops))
            if (!tmp.renameTo(keptEditsFile)) throw IOException("can't replace ${keptEditsFile.name}")
            prefs.edit { putString("keptEditsFor", serverKey()) }
        }.onFailure { Log.w(TAG, "Saving Kept edits: ${it.message}") }
    }

    private fun loadRevisions() {
        synchronized(offlineLock) {
            revisions.clear()
            if (revisionsFile.exists()) {
                runCatching { revisions.putAll(KeptSync.revisionsFromJson(revisionsFile.readText())) }
            }
        }
    }

    private fun saveRevisions() {
        val snapshot = synchronized(offlineLock) { HashMap(revisions) }
        runCatching {
            val tmp = File(revisionsFile.path + ".tmp")
            tmp.writeText(KeptSync.revisionsToJson(snapshot))
            if (!tmp.renameTo(revisionsFile)) throw IOException("can't replace ${revisionsFile.name}")
        }.onFailure { Log.w(TAG, "Saving offline revisions: ${it.message}") }
    }

    private fun migrateLegacyPinsIfNeeded(tracks: List<Track>) {
        val key = serverKey()
        if (prefs.getString("keptMigratedFor", null) == key) return
        val legacy = synchronized(offlineLock) { legacyPinned }
        if (legacy.isNotEmpty()) {
            val albums = KeptSync.migrateLegacyPins(legacy, Library(tracks))
            synchronized(offlineLock) {
                for (albumId in albums) keptEdits = KeptSync.enqueue(keptEdits, KeptOp.AddAlbum(albumId))
                saveKeptEdits(keptEdits)
                legacyPinned = emptySet()
            }
            prefs.edit { remove("pinned") }
            Log.i(TAG, "Migrated ${albums.size} legacy pinned album(s) to server-backed Kept")
        }
        prefs.edit { putString("keptMigratedFor", key) }
    }

    private fun syncKeptWithServer(a: SubsonicApi) {
        val ops = synchronized(offlineLock) { keptEdits }
        runCatching {
            val updated = if (ops.isNotEmpty()) a.updateKept(ops, formPost) else a.kept()
            synchronized(offlineLock) {
                if (api === a) {
                    if (ops.isNotEmpty()) {
                        keptEdits = keptEdits.drop(ops.size)
                        saveKeptEdits(keptEdits)
                    }
                    keptBase = updated
                    saveKeptBase(updated)
                }
            }
        }.onFailure { Log.w(TAG, "Syncing Kept list: ${it.message}") }
    }

    /**
     * Recomputes the target song set from Kept albums + playlists (and legacy pins
     * when talking to a server without `localbeatKept`), prunes removed or stale
     * (re-ripped) files from `offlineDir`, and publishes the updated [OfflineState].
     */
    private fun recomputeOffline() {
        val tracks = _tracks.value
        val playlists = _playlists.value
        val effective = synchronized(offlineLock) { KeptSync.applyOps(keptBase, keptEdits) }
        val lib = Library(tracks)
        val resolved = KeptSync.resolveTargetTracks(effective, lib, playlists)
        val target = LinkedHashSet<String>().apply {
            addAll(resolved)
            if (!supportsKept) synchronized(offlineLock) { addAll(legacyPinned) }
        }
        val tracksById = tracks.associateBy { it.id }
        var revsChanged = false
        val ready = HashSet<String>()
        val downloadingId = _offline.value.downloading
        if (downloadingId != null && downloadingId !in target) downloadJob?.cancel()

        synchronized(offlineLock) {
            for (id in target) {
                val file = File(offlineDir, id)
                if (!file.exists()) continue
                val rev = tracksById[id]?.let(KeptSync::trackRevision)
                val stored = revisions[id]
                if (rev != null && stored != null && stored != rev) {
                    // Song was re-ripped or replaced on the server: drop stale audio so it re-downloads.
                    file.delete()
                    revisions.remove(id)
                    revsChanged = true
                } else {
                    if (rev != null && stored == null) {
                        revisions[id] = rev
                        revsChanged = true
                    }
                    ready += id
                }
            }
            // Only prune unreferenced files once we have a catalogue (avoid wiping before startup load).
            if (tracks.isNotEmpty()) {
                offlineDir.listFiles()?.forEach { f ->
                    val name = f.name
                    if (name.endsWith(".part")) {
                        val id = name.removeSuffix(".part")
                        if (id !in target && id != _offline.value.downloading) f.delete()
                    } else if (name !in target) {
                        f.delete()
                        if (revisions.remove(name) != null) revsChanged = true
                    }
                }
            }
        }
        if (revsChanged) saveRevisions()
        val trackBytes = ready.associateWith { File(offlineDir, it).length() }
        val bytes = trackBytes.values.sum()
        _offline.update {
            it.copy(
                pinned = target,
                ready = ready,
                keptAlbums = effective.albums,
                keptPlaylists = effective.playlists,
                bytes = bytes,
                trackBytes = trackBytes,
            )
        }
        if (api == null) _tracks.value = pinnedOnly()
    }

    private fun enqueueKept(ops: List<KeptOp>) {
        if (ops.isEmpty()) return
        synchronized(offlineLock) {
            for (op in ops) keptEdits = KeptSync.enqueue(keptEdits, op)
            saveKeptEdits(keptEdits)
        }
        recomputeOffline()
        startSendingKept()
        startDownloads()
    }

    override fun keepAlbums(albumIds: Collection<String>) {
        val ids = albumIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        if (!supportsKept) {
            val lib = Library(_tracks.value)
            pin(ids.flatMap { lib.album(it)?.tracks.orEmpty() })
            return
        }
        enqueueKept(ids.map(KeptOp::AddAlbum))
    }

    override fun unkeepAlbums(albumIds: Collection<String>) {
        val ids = albumIds.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return
        if (!supportsKept) {
            val lib = Library(_tracks.value)
            unpin(ids.flatMap { lib.album(it)?.tracks.orEmpty() }.map { it.id })
            return
        }
        enqueueKept(ids.map(KeptOp::RemoveAlbum))
    }

    override fun keepPlaylist(playlistId: String) {
        if (playlistId.isBlank()) return
        val realId = playlistId(playlistId)
        if (!supportsKept) {
            val p = _playlists.value.firstOrNull { it.id == realId } ?: return
            val byId = _tracks.value.associateBy { it.id }
            pin(p.entries.mapNotNull(byId::get))
            return
        }
        enqueueKept(listOf(KeptOp.AddPlaylist(realId)))
    }

    override fun unkeepPlaylist(playlistId: String) {
        if (playlistId.isBlank()) return
        val realId = playlistId(playlistId)
        if (!supportsKept) {
            val p = _playlists.value.firstOrNull { it.id == realId } ?: return
            unpin(p.entries)
            return
        }
        enqueueKept(listOf(KeptOp.RemovePlaylist(realId)))
    }

    override fun clearAllKept() {
        val st = _offline.value
        val ops = st.keptAlbums.map(KeptOp::RemoveAlbum) + st.keptPlaylists.map(KeptOp::RemovePlaylist)
        synchronized(offlineLock) {
            legacyPinned = emptySet()
            for (op in ops) keptEdits = KeptSync.enqueue(keptEdits, op)
            saveKeptEdits(keptEdits)
        }
        prefs.edit { remove("pinned") }
        recomputeOffline()
        startSendingKept()
    }

    override fun pin(tracks: List<Track>) {
        val ids = tracks.filter { it.onServer }.map { it.id }
        if (ids.isEmpty()) return
        synchronized(offlineLock) {
            legacyPinned = LinkedHashSet(legacyPinned) + ids
        }
        prefs.edit { putStringSet("pinned", HashSet(legacyPinned)) }
        recomputeOffline()
        startDownloads()
    }

    override fun unpin(trackIds: Collection<String>) {
        val ids = trackIds.toSet()
        if (ids.none { it in _offline.value.pinned }) return
        synchronized(offlineLock) {
            legacyPinned = LinkedHashSet(legacyPinned) - ids
        }
        prefs.edit { putStringSet("pinned", HashSet(legacyPinned)) }
        recomputeOffline()
        startDownloads()
    }

    @Synchronized
    private fun startSendingKept() {
        if (!supportsKept || keptEdits.isEmpty() || sendKeptJob?.isActive == true) return
        sendKeptJob = scope.launch { sendKeptEdits() }
    }

    private fun sendKeptEdits() {
        val a = api ?: return
        if (!supportsKept || meteredBlock() != null) return
        val ops = synchronized(offlineLock) { keptEdits }
        if (ops.isEmpty()) return
        try {
            val updated = a.updateKept(ops, formPost)
            synchronized(offlineLock) {
                if (api !== a) return
                keptEdits = keptEdits.drop(ops.size)
                saveKeptEdits(keptEdits)
                keptBase = updated
                saveKeptBase(updated)
            }
            recomputeOffline()
            startDownloads()
            runCatching { reportStatusNow(a) }
        } catch (e: Exception) {
            Log.w(TAG, "Sending Kept changes: ${e.message}; will retry")
        }
    }

    private fun reportStatusNow(a: SubsonicApi) {
        if (!supportsKept || meteredBlock() != null) return
        val st = _offline.value
        val freeBytes = runCatching { android.os.StatFs(offlineDir.path).availableBytes }.getOrDefault(0L)
        a.reportDeviceStatus(freeBytes, st.bytes, st.ready.size, st.pinned.size)
    }

    override fun isOnUnmeteredWifi(): Boolean =
        onWifi && !connectivity.isActiveNetworkMetered

    override suspend fun fetchSoundFonts(): Result<ServerSoundFonts> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val a = api ?: return@withContext Result.failure(IOException("Music server is off"))
        meteredBlock()?.let { return@withContext Result.failure(StreamBlockedException(it)) }
        runCatching { a.soundFonts() }
    }

    override suspend fun downloadSoundFont(name: String, dest: File, onProgress: (Float) -> Unit): Result<Unit> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val a = api ?: return@withContext Result.failure(IOException("Music server is off"))
            meteredBlock()?.let { return@withContext Result.failure(StreamBlockedException(it)) }
            dest.parentFile?.mkdirs()
            val part = File(dest.parentFile, "${dest.name}.part")
            val c = URL(a.soundFontDownloadUrl(name)).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 10_000
                c.readTimeout = 60_000
                if (c.responseCode != 200) return@withContext Result.failure(IOException("HTTP ${c.responseCode}"))
                if (c.contentType?.startsWith("application/json") == true) {
                    return@withContext Result.failure(IOException("Server refused SoundFont download"))
                }
                val expected = c.contentLengthLong.coerceAtLeast(1L)
                var done = 0L
                var reported = 0L
                c.inputStream.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            kotlin.coroutines.coroutineContext.ensureActive()
                            meteredBlock()?.let { throw StreamBlockedException(it) }
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (done - reported >= 128 * 1024 || done == expected) {
                                reported = done
                                onProgress((done.toFloat() / expected).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                if (done < 12L) throw IOException("Downloaded SoundFont was empty or corrupt")
                if (dest.exists()) dest.delete()
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
                onProgress(1f)
                Result.success(Unit)
            } catch (t: Throwable) {
                part.delete()
                Result.failure(t)
            } finally {
                c.disconnect()
            }
        }

    override suspend fun saveAmbientMix(mix: ServerAmbientMix): Result<ServerAmbientMix> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            val a = api ?: return@withContext Result.failure(IOException("Music server is off"))
            meteredBlock()?.let { return@withContext Result.failure(StreamBlockedException(it)) }
            runCatching { a.saveAmbientMix(mix) }
        }

    override suspend fun syncKeptOnce(): Boolean {
        val a = api ?: return true
        if (!_settings.value.enabled) return true
        fetch()
        if (_status.value !is ServerStatus.Connected) return false
        runDownloads()
        if (supportsKept) runCatching { reportStatusNow(a) }
        return _offline.value.waiting == null
    }

    private fun countBytes() = _offline.update { s ->
        val tb = s.ready.associateWith { File(offlineDir, it).length() }
        s.copy(bytes = tb.values.sum(), trackBytes = tb)
    }

    @Synchronized
    private fun startDownloads() {
        if (downloadJob?.isActive == true) return
        downloadJob = scope.launch { runDownloads() }
    }

    /** Downloads pinned songs one at a time until they're all here or something's in the way. */
    private suspend fun runDownloads() = downloadMutex.withLock {
        var downloadedAny = false
        while (true) {
            val st = _offline.value
            val todo = st.pinned.filter { it !in st.ready }
            if (todo.isEmpty()) {
                setWaiting(null)
                if (downloadedAny) api?.let { a -> runCatching { reportStatusNow(a) } }
                return@withLock
            }
            val a = api ?: return@withLock setWaiting("Turn the music server on to download ${plural(todo.size)}")
            if (meteredBlock() != null) return@withLock setWaiting("Waiting for Wi-Fi to download ${plural(todo.size)}")
            if (!_connected.value) return@withLock setWaiting("Waiting for the music server to download ${plural(todo.size)}")
            val byId = _tracks.value.associateBy { it.id }
            // Not in the server's list (yet, or any more): nothing to fetch for now.
            val track = todo.firstNotNullOfOrNull(byId::get) ?: run {
                setWaiting(null)
                if (downloadedAny) runCatching { reportStatusNow(a) }
                return@withLock
            }
            try {
                download(a, track)
                downloadedAny = true
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Downloading ${track.title}: ${e.message}")
                if (downloadedAny) runCatching { reportStatusNow(a) }
                return@withLock setWaiting("Can't reach the music server; ${plural(todo.size)} to download")
            }
        }
    }

    private fun setWaiting(reason: String?) = _offline.update { it.copy(waiting = reason) }

    private suspend fun download(a: SubsonicApi, t: Track) {
        _offline.update { it.copy(downloading = t.id, progress = 0f, waiting = null) }
        val part = File(offlineDir, "${t.id}.part")
        val c = URL(a.streamUrl(t.serverSongId)).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 60_000
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            if (c.contentType?.startsWith("application/json") == true || c.contentType?.startsWith("text/") == true) {
                throw IOException("the server sent an error instead of the song")
            }
            // A song being converted comes without a size: estimate from 160 kbps.
            val expected = c.contentLengthLong.takeIf { it > 0 } ?: (t.durationMs * 20).coerceAtLeast(1)
            var done = 0L
            var shown = 0L
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (done - shown > 128 * 1024) {
                            shown = done
                            _offline.update { it.copy(progress = (done.toFloat() / expected).coerceAtMost(0.99f)) }
                        }
                    }
                }
            }
            if (done == 0L) throw IOException("empty")
            val committed = synchronized(offlineLock) {
                if (t.id !in _offline.value.pinned || !part.renameTo(File(offlineDir, t.id))) false
                else {
                    revisions[t.id] = KeptSync.trackRevision(t)
                    _offline.update { it.copy(ready = it.ready + t.id) }
                    true
                }
            }
            if (committed) {
                saveRevisions()
                countBytes()
            }
        } finally {
            c.disconnect()
            part.delete()
            _offline.update { if (it.downloading == t.id) it.copy(downloading = null, progress = 0f) else it }
        }
    }

    private fun plural(n: Int) = if (n == 1) "1 song" else "$n songs"

    override fun streamBlockedReason(): String? {
        meteredBlock()?.let { return it }
        // Known to be disconnected (not just still connecting at start-up).
        if (api != null && !_connected.value && _status.value !is ServerStatus.Connecting) return "The music server isn't connected."
        return null
    }

    /** Why the server can't be used on this network (mobile data with that turned off), or null. */
    private fun meteredBlock(): String? {
        if (_settings.value.useMobileData) return null
        // "Metered" covers mobile data and metered Wi-Fi (hotspots). Through WireGuard,
        // the VPN reports its underlying network's status.
        return if (connectivity.isActiveNetworkMetered)
            "Not on Wi-Fi. To play from the server on mobile data, turn on “Use mobile data” in Settings → Music server."
        else null
    }

    // ---- watching the connection ----

    override fun setInUse(key: String, inUse: Boolean) {
        val changed = if (inUse) this.inUse.add(key) else this.inUse.remove(key)
        if (changed) updateWatch()
        // Back on screen: albums added to the server since (a new rip) show up
        // without a manual refresh. The process outlives the screen (playback
        // service), so the fetch at start isn't enough.
        if (changed && inUse && key == "ui" && fetched && _connected.value &&
            SystemClock.elapsedRealtime() - lastFetch > STALE_MS
        ) refresh()
    }

    override fun checkNow() {
        scope.launch {
            val a = api ?: return@launch
            var ok = probe(a)
            if (api !== a) return@launch
            if (!ok && tunnelBridge != null && meteredBlock() == null) {
                tunnelBridge?.reprobe(preferPublic = !onWifi)
                delay(600)
                refreshTunnelState()
                if (api !== a) return@launch
                ok = probe(a)
                if (api !== a) return@launch
            }
            refreshTunnelState()
            if (ok) {
                gate.connectNow()
                if (!fetched) fetch() else setConnected(true)
            } else {
                gate.onFailure(SystemClock.elapsedRealtime())
                setConnected(false)
            }
        }
    }

    override fun reportStreamFailure() {
        kick.trySend(Unit)
    }

    /** Runs the watcher while the server is on and something needs it; stops it otherwise. */
    @Synchronized
    private fun updateWatch() {
        val run = api != null && inUse.isNotEmpty()
        if (!run) {
            watchJob?.cancel()
            watchJob = null
            return
        }
        if (watchJob?.isActive == true) kick.trySend(Unit)
        else watchJob = scope.launch { watch() }
    }

    /**
     * Connected: ask every 30 s; two failed answers 5 s apart disconnect.
     * Not connected: ask every 5 s; reconnect once the server has answered
     * steadily for [STEADY_MS]. Network changes and stream failures ask at once.
     */
    private suspend fun watch() {
        kick.tryReceive() // a fresh start asks straight away anyway
        while (true) {
            val a = api ?: return
            if (_status.value !is ServerStatus.Connecting) {
                val ok = probe(a)
                refreshTunnelState()
                if (api !== a) continue
                if (ok) {
                    val reconnected = gate.onSuccess(SystemClock.elapsedRealtime())
                    if (!_connected.value && reconnected) {
                        if (!fetched) fetch() else setConnected(true)
                    }
                    // Playlist changes are tiny: send them as soon as the server
                    // answers, without waiting for the steadiness rule (that's for music).
                    startSending()
                } else if (_connected.value) {
                    // One lost answer isn't enough: ask again shortly.
                    delay(RECHECK_MS)
                    val retryOk = api === a && probe(a)
                    refreshTunnelState()
                    if (api === a && !retryOk) {
                        gate.onFailure(SystemClock.elapsedRealtime())
                        setConnected(false)
                    }
                } else {
                    gate.onFailure(SystemClock.elapsedRealtime())
                }
            } else {
                refreshTunnelState()
            }
            withTimeoutOrNull(if (_connected.value) CONNECTED_EVERY_MS else DISCONNECTED_EVERY_MS) { kick.receive() }
        }
    }

    /** Is the server usable right now? No network call when the network itself rules it out. */
    private fun probe(a: SubsonicApi): Boolean = meteredBlock() == null && a.quickPing()

    private fun setConnected(on: Boolean) {
        if (on) {
            lastConnected?.let { _status.value = it }
            _connected.value = true
            startDownloads()
            startSending()
            startSendingKept()
        } else {
            _connected.value = false
            _status.value = ServerStatus.Failed(
                if (meteredBlock() != null) "Not on Wi-Fi, and “Use mobile data” is off"
                else "Can't reach the music server"
            )
        }
        Log.i(TAG, "Server: ${if (on) "connected" else "not connected"}")
    }

    override fun coverBytes(track: Track): ByteArray? {
        // A kept song may carry its cover (LocalBeat's server keeps it; Navidrome's conversion doesn't).
        offlineFile(track.id)?.let { f ->
            runCatching {
                FileInputStream(f).channel.use { ch -> if (OggTags.isOgg(ch)) OggTags.read(ch, wantPicture = true)?.picture?.data else null }
            }.getOrNull()?.let { return it }
        }
        val a = api ?: return null
        if (meteredBlock() != null) return null
        if (track.serverCoverArt.isEmpty()) return null
        val c = URL(a.coverUrl(track.serverCoverArt, 1200)).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8_000
            c.readTimeout = 20_000
            if (c.responseCode != 200 || c.contentType?.startsWith("image/") != true) null
            else c.inputStream.use { SubsonicApi.readLimited(it, MAX_COVER_BYTES) }
        } catch (e: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    override fun lyrics(track: Track): Lyrics? {
        if (!track.onServer) return null
        // A kept song carries its lyrics: the server's Opus copies keep the LYRICS tag.
        offlineFile(track.id)?.let { f ->
            return runCatching { FileInputStream(f).channel.use(LyricsReader::fromOgg) }.getOrNull()
        }
        val a = api ?: return null
        if (meteredBlock() != null) return null
        val status = _status.value
        if (status !is ServerStatus.Connected || "songLyrics" !in status.extensions) return null
        return runCatching { a.lyrics(track.serverSongId) }
            .onFailure { Log.i(TAG, "Lyrics for ${track.title}: ${it.message}") }
            .getOrNull()
    }

    private companion object {
        const val TAG = "LocalBeat"
        const val MAX_COVER_BYTES = 16 * 1024 * 1024
        /**
         * How long the server must answer without a failure before reconnecting: two
         * answers in a row, not one lucky one. Short, because a dropout costs nothing
         * while the player has the songs ahead on the phone (StreamAhead).
         */
        const val STEADY_MS = 8_000L
        const val CONNECTED_EVERY_MS = 30_000L
        /** While out of reach (and in use), ask this often, so music comes back soon after coverage does. */
        const val DISCONNECTED_EVERY_MS = 5_000L
        const val RECHECK_MS = 5_000L
        /** The catalogue is fetched again on coming back on screen when older than this. */
        const val STALE_MS = 5 * 60_000L
        /** Window after Wi-Fi drops so a delayed cellular onAvailable still counts as a Wi-Fi → cellular handoff. */
        const val WIFI_HANDOFF_WINDOW_MS = 30_000L
    }
}
