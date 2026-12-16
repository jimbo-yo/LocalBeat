@file:OptIn(ExperimentalMaterial3Api::class)

package com.jimboyo.localbeat.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.jimboyo.localbeat.LocalBeatApp
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.playlists.Playlist
import com.jimboyo.localbeat.server.OfflineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface Screen {
    data class AlbumPage(val id: String) : Screen
    data class ArtistPage(val id: String) : Screen
    data class BroadGenrePage(val id: String) : Screen
    data class GenrePage(val id: String) : Screen
    data class MoodPage(val id: String) : Screen
    data class OccasionPage(val id: String) : Screen
    data class DecadePage(val id: String) : Screen
    data object ChristmasPage : Screen
    data object RecentPage : Screen
    data class ExploreAllPage(val section: ExploreSection, val openEarlier: Boolean = false) : Screen
    data class PlaylistPage(val id: String) : Screen
    data object NowPlaying : Screen
    data object Equalizer : Screen
    data object Settings : Screen
    data object ServerSettings : Screen
    data object KeptStorage : Screen
}

/** The bottom navigation bar's destinations. */
enum class Dest(val label: String, val icon: ImageVector) {
    EXPLORE("Explore", Icons.Default.Explore),
    LIBRARY("Library", Icons.Default.LibraryMusic),
    PLAYLISTS("Playlists", Icons.AutoMirrored.Filled.QueueMusic),
    BACKGROUND("Background", Icons.Default.Waves),
    SEARCH("Search", Icons.Default.Search),
}

/** The lists inside the Library tab. */
enum class LibraryTab(val label: String) {
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    SONGS("Songs"),
}

/** Navigation and dialog state, plus the things screens need. */
class Ui(
    val app: LocalBeatApp,
    val player: PlayerConnection,
    var importPlaylist: () -> Unit = {},
    var importSoundFont: () -> Unit = {},
    var sharePlaylist: (Playlist) -> Unit = {},
) {
    /** Per-tab back stacks so switching bottom tabs preserves where you were. */
    private val tabStacks: Map<Dest, SnapshotStateList<Screen>> = Dest.entries.associateWith { mutableStateListOf() }
    /** Pages opened on top of the current destination (album, artist, Now Playing…). */
    val stack: SnapshotStateList<Screen> get() = tabStacks.getValue(dest)
    var dest by mutableStateOf(Dest.EXPLORE)
    var libraryTab by mutableStateOf(LibraryTab.ALBUMS)
    /** Songs waiting for the "add to playlist" dialog. */
    var addToPlaylist by mutableStateOf<List<Track>?>(null)
    /** What's typed in the Search tab (kept while browsing results). */
    var searchQuery by mutableStateOf("")
    /** Music-server songs kept on the phone, and downloads (Connected edition). */
    var offline by mutableStateOf(OfflineState())
    /**
     * Each list's saved state (scroll position…), so coming back to a list
     * returns to where it was rather than the top. Set by [LocalBeatUi].
     */
    var savedStates: SaveableStateHolder? = null
    val snackbar = SnackbarHostState()
    var scope: CoroutineScope? = null

    /** The saved-state key of the page at [i] in [stack]. */
    fun pageKey(i: Int) = "page:$dest:$i:${stack[i]}"

    /** The saved-state key of the current main list. */
    fun listKey() = if (dest == Dest.LIBRARY) "list:$dest:$libraryTab" else "list:$dest"

    fun open(s: Screen) {
        if (stack.lastOrNull() != s) stack.add(s)
    }

    /** Opens a genre as a BroadGenrePage if it has child subgenres, else a leaf GenrePage. */
    fun openGenre(lib: Library, id: String) {
        val broad = lib.broadGenre(id)
        if (broad != null && broad.subgenres.isNotEmpty()) open(Screen.BroadGenrePage(id))
        else open(Screen.GenrePage(id))
    }

    fun back() {
        if (stack.isNotEmpty()) {
            // A page closed is gone: opening it again starts at the top.
            savedStates?.removeState(pageKey(stack.lastIndex))
            stack.removeAt(stack.lastIndex)
        } else if (dest != Dest.EXPLORE) dest = Dest.EXPLORE
    }

    /** Clears all stacked pages on the current tab and their saved scroll states. */
    fun clearStack() {
        stack.indices.forEach { savedStates?.removeState(pageKey(it)) }
        stack.clear()
    }

    /** Bottom bar tap: switch to that tab (keeping its stack), or tap the active tab to pop to its root. */
    fun go(d: Dest) {
        if (d == dest) clearStack() else dest = d
    }

    fun showMessage(
        text: String,
        actionLabel: String? = null,
        duration: SnackbarDuration = SnackbarDuration.Short,
        onAction: (() -> Unit)? = null,
    ) {
        val s = scope
        if (s == null) {
            Toast.makeText(app, text, Toast.LENGTH_SHORT).show()
            return
        }
        s.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = actionLabel,
                withDismissAction = actionLabel == null,
                duration = duration,
            )
            if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
        }
    }

    fun toast(text: String) = showMessage(text)

    /** [replaceQueue] as a click handler, for Play and Shuffle buttons. */
    fun replacingQueue(play: () -> Unit): () -> Unit = { replaceQueue(play) }

    /** Runs [play], which replaces the queue, and offers Undo when the queue held songs. */
    fun replaceQueue(play: () -> Unit) {
        val before = player.snapshot()
        play()
        if (before != null) showMessage("Queue replaced", "Undo", SnackbarDuration.Long) { player.restore(before) }
    }
}

/** The UI state, for components deep in lists (the keep-on-phone button). */
val LocalUi = staticCompositionLocalOf<Ui?> { null }

@Composable
fun LocalBeatUi(
    ui: Ui,
    hasPermission: Boolean,
    permissionDeniedPermanently: Boolean = false,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    // Everything, for the player; the lists show what the "On this phone" switch allows.
    val library by ui.app.library.library.collectAsStateWithLifecycle()
    val shown by ui.app.library.shown.collectAsStateWithLifecycle()
    val scanning by ui.app.library.scanning.collectAsStateWithLifecycle()
    val all = library ?: Library.EMPTY
    val lib = shown ?: all
    val top = ui.stack.lastOrNull()
    val savedStates = rememberSaveableStateHolder()
    val uiScope = rememberCoroutineScope()
    DisposableEffect(uiScope) {
        ui.scope = uiScope
        onDispose { if (ui.scope === uiScope) ui.scope = null }
    }
    ui.savedStates = savedStates
    val serverEnabled = ui.app.server?.settings?.collectAsStateWithLifecycle()?.value?.enabled == true
    val serverStatus = ui.app.server?.status?.collectAsStateWithLifecycle()?.value
    val hasServerSongs = ui.app.server != null && (serverEnabled || all.tracks.any { it.onServer })

    LaunchedEffect(Unit) { ui.app.server?.offline?.collect { ui.offline = it } }
    BackHandler(enabled = ui.stack.isNotEmpty() || ui.dest != Dest.EXPLORE) { ui.back() }

    CompositionLocalProvider(LocalPlayer provides ui.player, LocalUi provides ui) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            // The player controls are always at the top, whatever screen is showing, on felt
            // that runs up behind the status bar.
            Felt {
                Column(Modifier.background(MaterialTheme.colorScheme.surface).statusBarsPadding()) {
                    TopControls(ui, all, expanded = top == Screen.NowPlaying)
                }
            }
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            ServerBanner(ui)
            PlaylistNotices(ui)

            if (top == Screen.NowPlaying) {
                Box(Modifier.weight(1f).fillMaxWidth().navigationBarsPadding()) {
                    NowPlayingBody(ui, all, Modifier.fillMaxSize())
                    SnackbarHost(ui.snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 8.dp))
                }
                return@Column
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val wide = maxWidth >= 600.dp
                val mainBody: @Composable (Modifier) -> Unit = { mod ->
                    Column(mod) {
                        // Only pages opened on top get a title row (they need a back button);
                        // root destinations get a compact utility bar for destination context,
                        // the "On this phone" toggle, and Settings.
                        if (top != null) BackBar(ui, lib, top)
                        else RootUtilityBar(ui, showOnPhoneToggle = hasServerSongs && ui.dest in ON_PHONE_TABS)
                        if (top == null && ui.dest in ON_PHONE_TABS && hasServerSongs) DownloadStatus(ui)
                        if (top == null && ui.dest == Dest.LIBRARY) {
                            PrimaryTabRow(selectedTabIndex = ui.libraryTab.ordinal) {
                                LibraryTab.entries.forEach { t ->
                                    Tab(
                                        selected = ui.libraryTab == t,
                                        onClick = { ui.libraryTab = t },
                                        text = { Text(t.label, style = MaterialTheme.typography.titleSmall) },
                                        // Only the selected tab in the accent; the others step back.
                                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        val stateKey = if (top != null) ui.pageKey(ui.stack.lastIndex) else ui.listKey()
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            savedStates.SaveableStateProvider(stateKey) {
                                when {
                                    top == Screen.Settings -> SettingsScreen(ui, all)
                                    top == Screen.ServerSettings -> ServerSettingsScreen(ui, all)
                                    top == Screen.Equalizer -> EqualizerScreen(ui)
                                    top == Screen.KeptStorage -> KeptStorageScreen(ui, all)
                                    top == null && ui.dest == Dest.BACKGROUND -> AmbientScreen(ui)
                                    !hasPermission && !serverEnabled -> if (permissionDeniedPermanently) {
                                        Message("LocalBeat needs music access in Android Settings to read your files.", "Open settings", onOpenSettings)
                                    } else {
                                        Message("LocalBeat needs access to your music files.", "Allow access", onGrant)
                                    }
                                    library == null -> LoadingMessage(if (serverEnabled) "Connecting to your music server…" else "Loading your library…")
                                    all.tracks.isEmpty() && serverEnabled -> {
                                        if (serverStatus is com.jimboyo.localbeat.server.ServerStatus.Connecting) {
                                            LoadingMessage("Connecting to your music server…")
                                        } else {
                                            Message("No music found on the music server.", "Refresh") { ui.app.server?.refresh() }
                                        }
                                    }
                                    all.tracks.isEmpty() -> Message("No music found in Internal Storage/Music.", "Rescan") { ui.app.library.rescan(); ui.app.server?.refresh() }
                                    top is Screen.AlbumPage -> lib.album(top.id)?.let { AlbumPage(ui, lib, it) } ?: Message("This album isn't available right now.", "Back", ui::back)
                                    top is Screen.ArtistPage -> lib.artist(top.id)?.let { ArtistPage(ui, lib, it) } ?: Message("This artist isn't available right now.", "Back", ui::back)
                                    top is Screen.BroadGenrePage -> lib.broadGenre(top.id)?.let { BroadGenrePage(ui, lib, it) } ?: Message("This genre isn't available right now.", "Back", ui::back)
                                    top is Screen.GenrePage -> (lib.broadGenre(top.id)?.asGroup() ?: lib.genre(top.id))?.let { GenrePage(ui, lib, it) } ?: Message("This genre isn't available right now.", "Back", ui::back)
                                    top is Screen.MoodPage -> lib.mood(top.id)?.let { MoodPage(ui, lib, it) } ?: Message("This mood isn't available right now.", "Back", ui::back)
                                    top is Screen.OccasionPage -> lib.occasion(top.id)?.let { OccasionPage(ui, lib, it) } ?: Message("This occasion isn't available right now.", "Back", ui::back)
                                    top is Screen.DecadePage -> lib.decade(top.id)?.let { DecadePage(ui, lib, it) } ?: Message("This decade isn't available right now.", "Back", ui::back)
                                    top == Screen.ChristmasPage -> lib.christmas?.let { ChristmasPage(ui, lib, it) } ?: Message("No Christmas songs are available right now.", "Back", ui::back)
                                    top is Screen.ExploreAllPage -> ExploreAllPage(ui, lib, top.section, top.openEarlier)
                                    top == Screen.RecentPage -> AlbumGrid(ui, lib.recentlyAdded) { a -> if (a.year > 0) "${a.artist} · ${a.year}" else a.artist }
                                    top is Screen.PlaylistPage -> PlaylistPage(ui, lib, top.id)
                                    else -> when (ui.dest) {
                                        Dest.EXPLORE -> ExploreScreen(ui, lib)
                                        Dest.LIBRARY -> when (ui.libraryTab) {
                                            LibraryTab.ALBUMS -> LibraryAlbumsScreen(ui, lib)
                                            LibraryTab.ARTISTS -> ArtistList(ui, lib)
                                            LibraryTab.SONGS -> SongList(ui, lib)
                                        }
                                        Dest.PLAYLISTS -> PlaylistList(ui, lib)
                                        Dest.BACKGROUND -> AmbientScreen(ui)
                                        Dest.SEARCH -> SearchScreen(ui, lib)
                                    }
                                }
                            }
                            SnackbarHost(ui.snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 8.dp))
                        }
                        if (!wide) {
                            Felt {
                                NavigationBar {
                                    Dest.entries.forEach { d ->
                                        NavigationBarItem(
                                            selected = ui.dest == d,
                                            onClick = { ui.go(d) },
                                            icon = { Icon(d.icon, null) },
                                            label = { Text(d.label, style = MaterialTheme.typography.labelMedium) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (wide) {
                    Row(Modifier.fillMaxSize()) {
                        NavigationRail(Modifier.navigationBarsPadding()) {
                            Dest.entries.forEach { d ->
                                NavigationRailItem(
                                    selected = ui.dest == d,
                                    onClick = { ui.go(d) },
                                    icon = { Icon(d.icon, null) },
                                    label = { Text(d.label, style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                        }
                        mainBody(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding())
                    }
                } else {
                    mainBody(Modifier.fillMaxSize())
                }
            }
        }
    }

    ui.addToPlaylist?.let { tracks -> AddToPlaylistFlow(ui, tracks) }
    }
}

private val ON_PHONE_TABS = setOf(Dest.EXPLORE, Dest.LIBRARY, Dest.SEARCH)

/**
 * Utility strip below the top player bar on root destinations: destination title,
 * optional "On this phone" toggle (Connected edition), and Settings.
 */
@Composable
private fun RootUtilityBar(ui: Ui, showOnPhoneToggle: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(ui.dest.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        val server = ui.app.server
        if (showOnPhoneToggle && server != null) {
            val onPhone by ui.app.library.onPhoneOnly.collectAsStateWithLifecycle()
            val connected by server.connected.collectAsStateWithLifecycle()
            val active = onPhone || !connected
            FilterChip(
                selected = active,
                onClick = {
                    if (connected) {
                        val next = !onPhone
                        ui.app.library.setOnPhoneOnly(next)
                        ui.toast(if (next) "On this phone" else "All music")
                    }
                },
                enabled = connected,
                leadingIcon = {
                    Icon(
                        if (active) Icons.Filled.PhoneAndroid else Icons.Outlined.PhoneAndroid,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = if (!connected) {
                    { Icon(Icons.Default.CloudOff, contentDescription = "Offline", modifier = Modifier.size(16.dp)) }
                } else null,
                label = { Text("On this phone") },
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        IconButton(onClick = { ui.open(Screen.Settings) }) {
            Icon(Icons.Default.Settings, "Settings", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Under the player controls while the music server is on but not connected: says so,
 * why, and that only the phone's music is showing; "Try now" checks at once.
 */
@Composable
private fun ServerBanner(ui: Ui) {
    val server = ui.app.server ?: return
    val settings by server.settings.collectAsStateWithLifecycle()
    val connected by server.connected.collectAsStateWithLifecycle()
    val status by server.status.collectAsStateWithLifecycle()
    if (!settings.enabled || connected) return
    val reason = (status as? com.jimboyo.localbeat.server.ServerStatus.Failed)?.message ?: return
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(checking) { if (checking) { delay(6_000); checking = false } }
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CloudOff, null)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text("Music server not connected", style = MaterialTheme.typography.titleSmall)
                Text("$reason. Showing the music on this phone.", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = { checking = true; server.checkNow() }, enabled = !checking) { Text(if (checking) "Checking…" else "Try now") }
        }
    }
}

/** How downloads to the phone are going, above the lists; nothing when there are none. */
@Composable
private fun DownloadStatus(ui: Ui) {
    val off = ui.offline
    val status = when {
        off.downloading != null -> if (off.queued == 1) "Downloading 1 song to this phone" else "Downloading ${off.queued} songs to this phone"
        else -> off.waiting
    } ?: return
    Text(
        status, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun BackBar(ui: Ui, lib: Library, top: Screen) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = ui::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text(
            when (top) {
                is Screen.AlbumPage -> lib.album(top.id)?.title.orEmpty()
                is Screen.ArtistPage -> lib.artist(top.id)?.name.orEmpty()
                is Screen.BroadGenrePage -> lib.broadGenre(top.id)?.name.orEmpty()
                is Screen.GenrePage -> (lib.broadGenre(top.id)?.name ?: lib.genre(top.id)?.name).orEmpty()
                is Screen.MoodPage -> lib.mood(top.id)?.name.orEmpty()
                is Screen.OccasionPage -> lib.occasion(top.id)?.name.orEmpty()
                is Screen.DecadePage -> lib.decade(top.id)?.name.orEmpty()
                Screen.ChristmasPage -> "Christmas"
                Screen.RecentPage -> "Recently added"
                is Screen.ExploreAllPage -> top.section.title
                is Screen.PlaylistPage -> ui.app.playlist(top.id)?.name.orEmpty()
                Screen.NowPlaying -> ""
                Screen.Equalizer -> "Equalizer"
                Screen.Settings -> "Settings"
                Screen.ServerSettings -> "Music server"
                Screen.KeptStorage -> "Kept on this phone"
            },
            style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Message(text: String, action: String, onAction: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun LoadingMessage(text: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---- the always-on-top player controls ----

@Composable
private fun TopControls(ui: Ui, lib: Library, expanded: Boolean) {
    val p = ui.player
    val ambient by ui.app.ambient.state.collectAsStateWithLifecycle()
    val track = p.currentTrackId?.let(lib::track)
    val album = track?.let(lib::albumOf)
    val showAmbientStrip = !expanded && ambient.active && !p.isPlaying
    val density = LocalDensity.current
    val dragThresholdPx = with(density) { 40.dp.toPx() }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
            .pointerInput(expanded, track != null) {
                var totalDrag = 0f
                var triggered = false
                detectVerticalDragGestures(
                    onDragStart = {
                        totalDrag = 0f
                        triggered = false
                    },
                    onVerticalDrag = { _, dragAmount ->
                        if (triggered) return@detectVerticalDragGestures
                        totalDrag += dragAmount
                        if (!expanded && track != null && totalDrag > dragThresholdPx) {
                            triggered = true
                            ui.open(Screen.NowPlaying)
                        } else if (expanded && totalDrag < -dragThresholdPx) {
                            triggered = true
                            ui.back()
                        }
                    },
                )
            },
    ) {
        AnimatedContent(
            targetState = expanded,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "topControls",
        ) { isExpanded ->
            if (!isExpanded && showAmbientStrip) Column {
                val st = ambient.status
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).minimumInteractiveComponentSize().clickable(
                            onClickLabel = "Open Background music",
                        ) {
                            ui.clearStack()
                            ui.dest = Dest.BACKGROUND
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.size(48.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.Waves,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
                            Text("Background · ${ambient.genre.label}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${st.intensityLabel} · ${st.keyName} · ${st.bpm.roundToInt()} BPM",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    PlayPauseButton(ambient.playing, ui.app.ambient::togglePlay, size = 48.dp, iconSize = 28.dp)
                    IconButton(onClick = ui.app.ambient::nextVariation) { Icon(Icons.Default.SkipNext, "New variation", Modifier.size(26.dp)) }
                    IconButton(onClick = ui.app.ambient::stop) { Icon(Icons.Default.Close, "Stop background", Modifier.size(22.dp)) }
                }
                ThinProgress(ambient.intensity)
            } else if (!isExpanded) Column {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).minimumInteractiveComponentSize().clickable(
                            enabled = track != null,
                            onClickLabel = "Open Now Playing and queue",
                        ) { ui.open(Screen.NowPlaying) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AlbumArt(album, Modifier.size(52.dp), maxPx = 200)
                        Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
                            Text(track?.title ?: "Nothing playing", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track?.let { it.artist.ifBlank { it.filedUnder } } ?: "Pick an album or song", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (track != null) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.padding(end = 4.dp).size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    PlayPauseButton(p.isPlaying, p::togglePlay, size = 48.dp, iconSize = 28.dp, enabled = track != null)
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { p.next() }, enabled = track != null) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(28.dp)) }
                }
                Progress(p) { pos, dur ->
                    ThinProgress(if (dur > 0) pos.toFloat() / dur else 0f)
                }
            } else Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ui::back) { Icon(Icons.Default.KeyboardArrowUp, "Close Now Playing") }
                    Column(Modifier.weight(1f).padding(start = 4.dp, top = 8.dp)) {
                        // One line each, so the controls below never move between songs; the full
                        // title is on the back of the cover and in the queue.
                        Text(track?.title ?: "Nothing playing", style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val artist = track?.let { it.artist.ifBlank { it.filedUnder } }
                        // A self-titled album would read "Ozomatli · Ozomatli": say so instead.
                        val albumName = track?.album?.ifBlank { null }?.let { if (artist != null && it.equals(artist, ignoreCase = true)) "self-titled" else it }
                        val year = album?.year?.takeIf { it > 0 }?.toString()
                        Row {
                            // The album is cut short first, then a very long artist name; the year always shows.
                            val subtitle = MaterialTheme.typography.bodyLarge
                            val dim = MaterialTheme.colorScheme.onSurfaceVariant
                            Text(artist ?: "Pick an album or song", Modifier.widthIn(max = 200.dp), style = subtitle, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (albumName != null) Text(" · $albumName", Modifier.weight(1f, fill = false), style = subtitle, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (year != null) Text(" · $year", style = subtitle, color = dim, maxLines = 1)
                        }
                    }
                    val eq by ui.app.equalizer.state.collectAsStateWithLifecycle()
                    IconButton(
                        onClick = { ui.open(Screen.Equalizer) },
                        Modifier.padding(top = 4.dp).semantics { stateDescription = if (eq.active) "On" else "Off" },
                    ) {
                        // On: tinted and marked with a dot, so the state isn't colour alone.
                        Box {
                            Icon(Icons.Default.GraphicEq, "Equalizer", tint = if (eq.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (eq.active) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(7.dp).background(MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape))
                        }
                    }
                }
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Progress(p) { pos, dur -> SeekBar(p, pos, dur) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        Toggle(
                            Icons.Default.Shuffle,
                            "Shuffle",
                            p.shuffle,
                            stateDesc = when {
                                p.shuffle -> "On"
                                p.mixed -> "Off. The queue is already shuffled"
                                else -> "Off"
                            },
                            onClick = p::toggleShuffle,
                        )
                        IconButton(onClick = { p.previous() }, Modifier.size(60.dp), enabled = track != null) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(40.dp)) }
                        PlayPauseButton(p.isPlaying, p::togglePlay, size = 76.dp, iconSize = 44.dp, enabled = track != null)
                        IconButton(onClick = { p.next() }, Modifier.size(60.dp), enabled = track != null) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(40.dp)) }
                        Toggle(
                            if (p.repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                            "Repeat",
                            p.repeatMode != Player.REPEAT_MODE_OFF,
                            stateDesc = when (p.repeatMode) {
                                Player.REPEAT_MODE_ONE -> "One"
                                Player.REPEAT_MODE_ALL -> "All"
                                else -> "Off"
                            },
                            onClick = p::cycleRepeat,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SeekBar(p: PlayerConnection, pos: Long, dur: Long) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    Column {
        SeekSlider(
            value = if (dragging) dragValue else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = { p.seekTo((dragValue * dur).toLong()); dragging = false },
        )
        Row(Modifier.fillMaxWidth().offset(y = (-6).dp)) {
            Text(
                duration(if (dragging) (dragValue * dur).toLong() else pos),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Text(
                duration(dur),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, stateDesc: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { stateDescription = stateDesc }) {
        Icon(icon, label, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f))
    }
}

/** Polls the playback position while playing, and refreshes immediately on seeks. */
@Composable
private fun Progress(player: PlayerConnection, content: @Composable (positionMs: Long, durationMs: Long) -> Unit) {
    var pos by remember { mutableLongStateOf(player.positionMs) }
    LaunchedEffect(player.isPlaying, player.currentTrackId, player.controller, player.positionRevision) {
        pos = player.positionMs
        while (player.isPlaying) { delay(500); pos = player.positionMs }
    }
    content(pos, player.durationMs)
}
