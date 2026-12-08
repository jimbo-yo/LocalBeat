@file:OptIn(ExperimentalLayoutApi::class)

package com.jimboyo.localbeat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import kotlinx.coroutines.launch

/** Below the expanded controls: the big cover, then the queue (two panes on wide screens). */
@Composable
fun NowPlayingBody(ui: Ui, lib: Library, modifier: Modifier) {
    val p = ui.player
    val track = p.currentTrackId?.let(lib::track)
    val album = track?.let(lib::albumOf)
    BoxWithConstraints(modifier) {
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(0.44f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    NowPlayingArtSection(ui, lib, track, album)
                }
                QueuePane(ui, lib, track, album, includeArt = false, modifier = Modifier.weight(0.56f).fillMaxHeight())
            }
        } else {
            QueuePane(ui, lib, track, album, includeArt = true, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun NowPlayingArtSection(ui: Ui, lib: Library, track: Track?, album: Album?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AlbumArt(album, Modifier.widthIn(max = 480.dp).fillMaxWidth().aspectRatio(1f), maxPx = 1200, cornerRadius = 14.dp)
        FlowRow(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val buttonPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            if (album != null) {
                TextButton(onClick = { ui.open(Screen.AlbumPage(album.id)) }, contentPadding = buttonPadding) { Text("Go to album") }
                TextButton(onClick = { ui.open(Screen.ArtistPage(album.artistId)) }, contentPadding = buttonPadding) { Text("Go to artist") }
            }
            if (track != null) {
                TextButton(onClick = { ui.addToPlaylist = listOf(track) }, contentPadding = buttonPadding) { Text("Add to playlist") }
            }
        }
        if (album != null && (album.genres.isNotEmpty() || album.moods.isNotEmpty() || album.decadeId != null)) {
            FlowRow(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                album.genres.forEach { g ->
                    lib.genreByName(g)?.let { group ->
                        TagChip(group.name) { ui.openGenre(lib, group.id) }
                    }
                }
                album.moods.forEach { m ->
                    lib.moodByName(m)?.let { group ->
                        TagChip(group.name, isMood = true) { ui.open(Screen.MoodPage(group.id)) }
                    }
                }
                album.decadeId?.let { did ->
                    album.decadeLabel?.let { dlabel ->
                        TagChip(dlabel) { ui.open(Screen.DecadePage(did)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueHeader(
    ui: Ui,
    lib: Library,
    queue: List<QueueEntry>,
    p: PlayerConnection,
    remainingMs: Long,
    currentVisible: Boolean,
    onScrollCurrent: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Queue", style = MaterialTheme.typography.titleMedium)
            Text(
                "${plural(queue.size, "song")} · ${duration(remainingMs)} left" + if (p.shuffle) " · shuffled" else "",
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (p.currentIndex >= 0 && queue.size > 8 && !currentVisible) {
            TextButton(onClick = onScrollCurrent) { Text("Current") }
        }
        TextButton(onClick = { ui.addToPlaylist = queue.mapNotNull { lib.track(it.trackId) } }) { Text("Save") }
        TextButton(
            onClick = {
                val before = if (p.currentIndex in queue.indices) queue.take(p.currentIndex).map { it.trackId } else emptyList()
                val after = if (p.currentIndex in queue.indices) queue.drop(p.currentIndex + 1).map { it.trackId } else emptyList()
                p.clearUpcoming()
                ui.showMessage("Cleared queue", actionLabel = "Undo", duration = SnackbarDuration.Long) {
                    p.restoreAroundCurrent(before, after)
                }
            },
            enabled = queue.size > 1,
        ) { Text("Clear") }
    }
}

@Composable
private fun QueuePane(
    ui: Ui,
    lib: Library,
    track: Track?,
    album: Album?,
    includeArt: Boolean,
    modifier: Modifier,
) {
    val p = ui.player
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val headerCount = if (includeArt) 2 else 1
    val reorder = rememberReorderState(listState, p.queue, headerCount = headerCount, keyOf = { it.key }, onMove = { a, b -> p.move(a, b) })
    val queue = reorder.items
    val remainingMs = queue.drop(p.currentIndex + 1).sumOf { lib.track(it.trackId)?.durationMs ?: 0 }
    val currentVisible by remember(p.currentIndex, headerCount) {
        derivedStateOf {
            val targetIndex = p.currentIndex + headerCount
            listState.layoutInfo.visibleItemsInfo.any { it.index == targetIndex }
        }
    }

    LazyColumn(modifier, state = listState, contentPadding = listPadding()) {
        if (includeArt) {
            item(key = "art") {
                Column(Modifier.fillMaxWidth()) {
                    NowPlayingArtSection(ui, lib, track, album)
                    HorizontalDivider(
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                }
            }
        }
        item(key = "header") {
            QueueHeader(
                ui = ui,
                lib = lib,
                queue = queue,
                p = p,
                remainingMs = remainingMs,
                currentVisible = currentVisible,
                onScrollCurrent = { scope.launch { listState.animateScrollToItem(p.currentIndex + headerCount) } },
            )
        }
        itemsIndexed(queue, key = { _, e -> e.key }) { i, entry ->
            val t = lib.track(entry.trackId)
            val current = i == p.currentIndex && reorder.draggingKey == null
            val bg = if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background
            Row(
                reorder.rowModifier(entry.key).then(if (reorder.draggingKey == null) Modifier.animateItem() else Modifier)
                    .fillMaxWidth().background(bg).clickable { p.skipTo(i) }.padding(start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.DragHandle, "Drag to reorder",
                    reorder.handleModifier(entry.key).padding(12.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box {
                    AlbumArt(t?.let(lib::albumOf), Modifier.size(44.dp), maxPx = 160)
                    if (current) PlayingOverlay(Modifier.matchParentSize())
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(
                        t?.title ?: "Missing song", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (current) FontWeight.Bold else null,
                        color = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(t?.let { it.artist.ifBlank { it.filedUnder } }.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(duration(t?.durationMs ?: 0), style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (i != p.currentIndex) {
                    IconButton(
                        onClick = {
                            val removedId = entry.trackId
                            p.removeAt(i)
                            ui.showMessage("Removed from queue", actionLabel = "Undo", duration = SnackbarDuration.Long) {
                                p.insertAt(i, removedId)
                            }
                        },
                        enabled = reorder.draggingKey == null,
                    ) { Icon(Icons.Default.Close, "Remove from queue") }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
            }
        }
    }
}
