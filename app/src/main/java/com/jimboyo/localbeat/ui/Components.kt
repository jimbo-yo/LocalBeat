package com.jimboyo.localbeat.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.playlists.Playlist

/** A menu entry; [divider] draws a line above it. */
class Action(val label: String, val divider: Boolean = false, val run: () -> Unit)

/**
 * A menu in the suite's shared order (docs/ui-refinement.md): the shared items first
 * (Play next, Add to queue, Add to playlist…, Go to album, Go to artist), then a divider
 * and this phone's own (Keep on phone, Remove from phone, Rename…).
 */
fun menu(shared: List<Action>, own: List<Action>): List<Action> =
    shared + own.mapIndexed { i, a -> if (i == 0 && shared.isNotEmpty()) Action(a.label, divider = true, run = a.run) else a }

/** The first shared actions for anything playable: a song, album, artist, playlist… */
fun queueActions(ui: Ui, mediaId: String, tracks: () -> List<Track>): List<Action> = listOf(
    Action("Play next") { ui.player.playNext(mediaId); ui.toast("Playing next") },
    Action("Add to queue") { ui.player.addToQueue(mediaId); ui.toast("Added to queue") },
    Action("Add to playlist…") { ui.addToPlaylist = tracks() },
)

/** What a Keep button or menu action targets (ADR-0002: albums and server playlists). */
sealed interface KeepTarget {
    val tracks: List<Track>
    data class Albums(val albumIds: List<String>, override val tracks: List<Track>) : KeepTarget
    data class PlaylistTarget(val playlistId: String, override val tracks: List<Track>) : KeepTarget
}

/** "Keep on phone" / "Remove from phone" for one or more albums on the music server. */
fun keepAlbumsActions(ui: Ui, albumIds: List<String>, tracks: List<Track>): List<Action> {
    val server = ui.app.server ?: return emptyList()
    if (albumIds.isEmpty() || tracks.none { it.onServer }) return emptyList()
    val kept = ui.offline.keptAlbums
    val unkept = albumIds.filter { it !in kept }
    val already = albumIds.filter { it in kept }
    return listOfNotNull(
        Action("Keep on phone") {
            server.keepAlbums(unkept)
            ui.toast(if (unkept.size == 1) "Keeping album on this phone" else "Keeping ${unkept.size} albums on this phone")
        }.takeIf { unkept.isNotEmpty() },
        Action("Remove from phone") {
            server.unkeepAlbums(already)
            ui.showMessage("Removed from this phone", actionLabel = "Undo", duration = SnackbarDuration.Long) {
                server.keepAlbums(already)
            }
        }.takeIf { already.isNotEmpty() },
    )
}

/** "Keep on phone" / "Remove from phone" for a server playlist. */
fun keepPlaylistActions(ui: Ui, playlistId: String, onServer: Boolean, tracks: List<Track>): List<Action> {
    val server = ui.app.server ?: return emptyList()
    if (!onServer) return emptyList()
    val realId = server.playlistId(playlistId)
    val isKept = realId in ui.offline.keptPlaylists
    return listOf(
        if (!isKept) Action("Keep on phone") {
            server.keepPlaylist(realId)
            ui.toast("Keeping playlist on this phone")
        } else Action("Remove from phone") {
            server.unkeepPlaylist(realId)
            ui.showMessage("Removed from this phone", actionLabel = "Undo", duration = SnackbarDuration.Long) {
                server.keepPlaylist(realId)
            }
        }
    )
}

/**
 * For an album, set of albums, or server playlist: a cloud; tap it to Keep on
 * this phone (synced with the music server), shown by a pin. Tap the pin to
 * remove again.
 */
@Composable
fun KeepButton(target: KeepTarget, iconSize: Dp = 18.dp, labelled: Boolean = false) {
    val ui = LocalUi.current ?: return
    val server = ui.app.server ?: return
    val list = target.tracks.filter { it.onServer }
    if (list.isEmpty() && target !is KeepTarget.PlaylistTarget) return
    val off = ui.offline
    val isMarkedKept = when (target) {
        is KeepTarget.Albums -> target.albumIds.isNotEmpty() && target.albumIds.all { it in off.keptAlbums }
        is KeepTarget.PlaylistTarget -> server.playlistId(target.playlistId) in off.keptPlaylists
    }
    val ready = list.count { it.id in off.ready }
    val allReady = isMarkedKept && ready == list.size

    fun applyKeep() = when (target) {
        is KeepTarget.Albums -> {
            server.keepAlbums(target.albumIds)
            ui.toast(if (target.albumIds.size == 1) "Keeping album on this phone" else "Keeping ${target.albumIds.size} albums on this phone")
        }
        is KeepTarget.PlaylistTarget -> {
            server.keepPlaylist(target.playlistId)
            ui.toast("Keeping playlist on this phone")
        }
    }

    fun applyUnkeep() = when (target) {
        is KeepTarget.Albums -> server.unkeepAlbums(target.albumIds)
        is KeepTarget.PlaylistTarget -> server.unkeepPlaylist(target.playlistId)
    }

    val onClick = {
        if (!isMarkedKept) applyKeep()
        else {
            applyUnkeep()
            ui.showMessage("Removed from this phone", actionLabel = "Undo", duration = SnackbarDuration.Long) {
                applyKeep()
            }
        }
    }
    val progress = if (list.isEmpty()) 1f else {
        val current = if (list.any { it.id == off.downloading }) off.progress else 0f
        (ready + current) / list.size
    }
    val mark = @Composable {
        when {
            allReady -> Icon(Icons.Filled.PushPin, if (labelled) null else "Kept on this phone", Modifier.size(iconSize), tint = MaterialTheme.colorScheme.primary)
            isMarkedKept -> CircularProgressIndicator(progress = { progress }, Modifier.size(iconSize), strokeWidth = 2.dp, trackColor = MaterialTheme.colorScheme.surfaceVariant)
            labelled -> Icon(Icons.Outlined.PushPin, null, Modifier.size(iconSize))
            else -> Icon(Icons.Outlined.Cloud, "On the music server: tap to keep on this phone", Modifier.size(iconSize), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (!labelled) {
        IconButton(onClick = onClick) { mark() }
        return
    }
    // On album and playlist pages: says what it does, next to Play and Shuffle.
    val label = when {
        allReady -> "Kept"
        isMarkedKept -> "${(progress * 100).toInt()}%"
        else -> "Keep"
    }
    val spoken = when {
        allReady -> "Kept on this phone. Tap to remove from this phone"
        isMarkedKept -> "Keeping on this phone, $label"
        else -> "Keep on this phone"
    }
    TextButton(
        onClick = onClick,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        mark()
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelLarge.tabular(), color = if (allReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MoreButton(actions: List<Action>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, "More") }
        ActionMenu(open, actions) { open = false }
    }
}

@Composable
fun ActionMenu(open: Boolean, actions: List<Action>, onDismiss: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        actions.forEach { a ->
            if (a.divider) HorizontalDivider()
            DropdownMenuItem(text = { Text(a.label) }, onClick = { onDismiss(); a.run() })
        }
    }
}

/** An artist name as shown: a missing or placeholder name ("[unknown]") reads "Unknown artist". */
fun shownArtist(name: String): String {
    val n = name.trim()
    return if (n.isEmpty() || n.equals("[unknown]", ignoreCase = true) || n.equals("unknown", ignoreCase = true)) "Unknown artist" else name
}

/** "3 albums · 38 songs", or just "2 songs" for an artist with no albums. */
fun artistCounts(artist: com.jimboyo.localbeat.library.Artist): String =
    if (artist.albums.isEmpty()) plural(artist.tracks.size, "song")
    else "${plural(artist.albums.size, "album")} · ${plural(artist.tracks.size, "song")}"

/** Standard list padding (the bottom bar or Now Playing handles the gesture-bar inset). */
fun listPadding(horizontal: Int = 0) = PaddingValues(start = horizontal.dp, end = horizontal.dp, top = 8.dp, bottom = 16.dp)

/**
 * Play and Shuffle for an album, artist, playlist… While the song playing is one of
 * [tracks], Play becomes Pause (and, paused, Play carries on rather than restarting).
 * [tracks] also gets the keep-on-phone button when some are on the music server.
 */
@Composable
fun PlayButtons(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    more: List<Action> = emptyList(),
    tracks: List<Track> = emptyList(),
    keepTarget: KeepTarget? = null,
    horizontalPadding: Dp = 16.dp,
) {
    val player = LocalPlayer.current
    val current = player?.currentTrackId
    val here = player != null && current != null && tracks.any { it.id == current }
    val pause = here && player?.isPlaying == true
    Row(Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AccentPill(onClick = { if (here) player?.togglePlay() else onPlay() }) {
            Icon(if (pause) Icons.Default.Pause else Icons.Default.PlayArrow, null)
            Spacer(Modifier.width(6.dp))
            Text(if (pause) "Pause" else "Play", style = MaterialTheme.typography.labelLarge)
        }
        FilledTonalButton(onClick = onShuffle) { Icon(Icons.Default.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Shuffle") }
        Spacer(Modifier.weight(1f))
        if (keepTarget != null) KeepButton(keepTarget, iconSize = 18.dp, labelled = true)
        if (more.isNotEmpty()) MoreButton(more)
    }
}

/** A big cover tile for album grids. Long-press or tap the menu icon for actions. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AlbumTile(
    album: Album, subtitle: String, actions: List<Action>, showMenuButton: Boolean = true,
    /** Up to this many title lines; the subtitle follows the title directly. */
    titleLines: Int = 1,
    /** Also mark music-server albums with a cloud; by default only kept ones get a mark (the pin). */
    showCloud: Boolean = false,
    onOpen: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Column(Modifier.combinedClickable(onClick = onOpen, onLongClick = { menu = true }).padding(6.dp)) {
            AlbumArt(album, Modifier.fillMaxWidth().aspectRatio(1f), maxPx = 600, cornerRadius = 8.dp)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(album.title, style = MaterialTheme.typography.titleSmall, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KeepMark(album.tracks, Modifier.padding(end = 4.dp), showCloud)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (showMenuButton && actions.isNotEmpty()) {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "More options for ${album.title}",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        ActionMenu(menu, actions) { menu = false }
    }
}

@Composable
fun TrackRow(
    t: Track, playing: Boolean, subtitle: String?, actions: List<Action>,
    modifier: Modifier = Modifier,
    startPadding: Dp = 16.dp,
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    val color = if (playing) LocalPlayColors.current.fill else MaterialTheme.colorScheme.onSurface
    Row(modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = startPadding, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        leading()
        Column(Modifier.weight(1f).padding(start = 16.dp, top = 6.dp, bottom = 6.dp)) {
            Text(t.title, color = color, style = MaterialTheme.typography.bodyLarge, fontWeight = if (playing) FontWeight.Bold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.onServer && LocalUi.current?.offline?.ready?.contains(t.id) == true) {
            Icon(Icons.Filled.PushPin, "Kept on this phone", Modifier.padding(start = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(duration(t.durationMs), style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
        MoreButton(actions)
        trailing()
    }
}

/**
 * A small mark for an album that's on the music server: a cloud, or a pin once
 * it's all kept on the phone. Nothing for albums on the phone, or partly so.
 */
@Composable
fun KeepMark(tracks: List<Track>, modifier: Modifier = Modifier, showCloud: Boolean = false) {
    if (tracks.isEmpty() || !tracks.all { it.onServer }) return
    val kept = LocalUi.current?.offline?.ready?.let { ready -> tracks.all { it.id in ready } } == true
    if (kept) Icon(Icons.Filled.PushPin, "Kept on this phone", modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
    else if (showCloud) Icon(Icons.Outlined.Cloud, "On the music server", modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun TrackNumber(t: Track) {
    if (isCurrent(t.id)) Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterEnd) { PlayingBars(size = 18.dp) }
    else Text(if (t.trackNumber > 0) "${t.trackNumber}" else "", Modifier.width(28.dp), style = MaterialTheme.typography.bodyMedium.tabular(), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun Thumb(lib: Library, t: Track, size: Int = 48) {
    Box {
        AlbumArt(lib.albumOf(t), Modifier.size(size.dp), maxPx = 160)
        if (isCurrent(t.id)) PlayingOverlay(Modifier.matchParentSize())
    }
}

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Pick a playlist (or make a new one) to add songs to. */
@Composable
fun AddToPlaylistDialog(playlists: List<Playlist>, count: Int, onDismiss: () -> Unit, onNew: () -> Unit, onPick: (Playlist) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count == 1) "Add 1 song to…" else "Add $count songs to…") },
        text = {
            LazyColumn {
                item {
                    Row(Modifier.fillMaxWidth().clickable(onClick = onNew).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Add, null)
                        Text("New playlist", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
                items(playlists, key = { "${if (it.onServer) "s" else "p"}:${it.id}" }) { p ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null)
                        Text(p.name, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

fun duration(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** A playlist's total length, easy to read at a glance: "45 min", "4 h 53 min", "116 h". */
fun totalTime(ms: Long): String {
    val min = (ms + 30_000) / 60_000
    return when {
        min < 60 -> "$min min"
        min < 10 * 60 -> if (min % 60 == 0L) "${min / 60} h" else "${min / 60} h ${min % 60} min"
        else -> "${"%,d".format((min + 30) / 60)} h"
    }
}

/** A long total for "… left": "12 min", "3 h 12 min", "16 days". */
fun timeLeft(ms: Long): String {
    val min = (ms + 59_999) / 60_000
    return when {
        min >= 48 * 60 -> "${"%,d".format(min / (24 * 60))} days"
        min >= 60 -> if (min % 60 == 0L) "${min / 60} h" else "${min / 60} h ${min % 60} min"
        else -> "$min min"
    }
}

/** "1 album", "5,895 songs" (digits grouped the locale's way). */
fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "${"%,d".format(n)} ${word}s"
