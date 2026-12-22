@file:OptIn(ExperimentalLayoutApi::class)

package com.jimboyo.localbeat.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lyrics
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateContentSize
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
    // Once: say where the hidden things are (the back of the cover, the queue's long-press menu).
    val context = LocalContext.current
    LaunchedEffect(track != null) {
        if (track == null) return@LaunchedEffect
        val hints = context.getSharedPreferences("hints", android.content.Context.MODE_PRIVATE)
        if (!hints.getBoolean("nowPlaying", false)) {
            hints.edit { putBoolean("nowPlaying", true) }
            ui.showMessage("Tip: tap the cover for song details, or hold a song in the queue for more", actionLabel = "Got it", duration = SnackbarDuration.Long)
        }
    }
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
        // Tap the cover to turn it over: the back holds what the tags say about the song and album,
        // or (the lyrics button) the song's lyrics. Details turn back by themselves when the song
        // changes; lyrics stay, following the next song.
        var face by rememberSaveable { mutableStateOf(CoverFace.Cover) }
        var lastBack by remember { mutableStateOf(CoverFace.Details) }
        if (face != CoverFace.Cover) lastBack = face
        LaunchedEffect(track?.id) { if (face == CoverFace.Details) face = CoverFace.Cover }
        val flipped = face != CoverFace.Cover
        val turn by animateFloatAsState(if (flipped) 180f else 0f, tween(420, easing = FastOutSlowInEasing), label = "coverTurn")
        val density = LocalDensity.current.density
        Box(Modifier.widthIn(max = 480.dp).fillMaxWidth().aspectRatio(1f)) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { rotationY = turn; cameraDistance = 16f * density }
                    .clip(RoundedCornerShape(14.dp))
                    // On the lyrics a tap is for a line; the buttons turn it back.
                    .clickable(enabled = track != null && face != CoverFace.Lyrics, onClickLabel = if (flipped) "Show the cover" else "Show song details") {
                        face = if (flipped) CoverFace.Cover else CoverFace.Details
                    },
            ) {
                val back = Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }
                when {
                    turn <= 90f || track == null -> AlbumArt(album, Modifier.fillMaxSize(), maxPx = 1200, cornerRadius = 14.dp)
                    lastBack == CoverFace.Lyrics -> CoverLyrics(ui, track, album, back)
                    else -> CoverBack(track, album, ui.player.format, back)
                }
            }
            // The visible ways in: they stay put while the cover turns.
            if (track != null) Row(Modifier.align(Alignment.BottomEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable
                fun CornerButton(to: CoverFace, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
                    IconButton(
                        onClick = { face = to },
                        Modifier.size(40.dp).background(if (flipped) Color.Transparent else Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(icon, label, Modifier.size(22.dp), tint = when (face) {
                            // The details face is the theme's colours; the cover and the lyrics are dark.
                            CoverFace.Details -> MaterialTheme.colorScheme.onSurfaceVariant
                            CoverFace.Lyrics -> Color.White.copy(alpha = 0.8f)
                            CoverFace.Cover -> Color.White
                        })
                    }
                }
                when (face) {
                    CoverFace.Cover -> {
                        CornerButton(CoverFace.Lyrics, Icons.Outlined.Lyrics, "Lyrics")
                        CornerButton(CoverFace.Details, Icons.Outlined.Info, "Song details")
                    }
                    CoverFace.Details -> {
                        CornerButton(CoverFace.Lyrics, Icons.Outlined.Lyrics, "Lyrics")
                        CornerButton(CoverFace.Cover, Icons.Outlined.Album, "Show the cover")
                    }
                    CoverFace.Lyrics -> {
                        CornerButton(CoverFace.Details, Icons.Outlined.Info, "Song details")
                        CornerButton(CoverFace.Cover, Icons.Outlined.Album, "Show the cover")
                    }
                }
            }
        }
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
        if (album != null) {
            // Genres, the decade, then moods. Collapsed to a few so the queue comes soon; all of them
            // one tap away, in place.
            val tags = buildList<Pair<String, @Composable () -> Unit>> {
                album.genres.forEach { g ->
                    lib.genreByName(g)?.let { group -> add(group.name to { TagChip(group.name) { ui.openGenre(lib, group.id) } }) }
                }
                album.decadeId?.let { did ->
                    album.decadeLabel?.let { dlabel -> add(dlabel to { TagChip(dlabel) { ui.open(Screen.DecadePage(did)) } }) }
                }
                album.moods.forEach { m ->
                    lib.moodByName(m)?.let { group -> add(group.name to { TagChip(group.name, isMood = true) { ui.open(Screen.MoodPage(group.id)) } }) }
                }
            }
            if (tags.isNotEmpty()) {
                var allTags by rememberSaveable(album.id) { mutableStateOf(false) }
                val more: @Composable (hidden: Int) -> Unit = { hidden ->
                    val c = MaterialTheme.colorScheme
                    AssistChip(
                        onClick = { allTags = !allTags },
                        label = { Text(if (hidden == 0) "Fewer" else "+$hidden", style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.semantics { contentDescription = if (hidden == 0) "Show fewer tags" else "Show all ${tags.size} tags" },
                        shape = RoundedCornerShape(12.dp),
                        colors = AssistChipDefaults.assistChipColors(containerColor = Color.Transparent, labelColor = c.primary),
                        border = BorderStroke(1.dp, c.outlineVariant),
                    )
                }
                Box(Modifier.padding(top = 4.dp).animateContentSize()) {
                    TagLines(tags.map { it.second }, expanded = allTags, toggle = more)
                }
            }
        }
    }
}

/**
 * As many [tags] as fit on one centred line, then [toggle] with how many were left out. Expanded,
 * that first line stays as it was with [toggle] (hidden = 0: "Fewer") in the same place, and the
 * rest flow on below. No [toggle] when they all fit.
 */
@Composable
private fun TagLines(tags: List<@Composable () -> Unit>, expanded: Boolean, toggle: @Composable (hidden: Int) -> Unit) {
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val lineGap = with(LocalDensity.current) { 4.dp.roundToPx() }
    SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val width = constraints.maxWidth
        val chips = tags.mapIndexed { i, tag -> subcompose("tag$i", tag).first().measure(loose) }
        fun lineWidth(line: List<Placeable>) = line.sumOf { it.width } + gap * (line.size - 1).coerceAtLeast(0)
        val lines = mutableListOf<List<Placeable>>()
        if (lineWidth(chips) <= width) {
            lines += chips
        } else {
            // Leave room for the toggle at its widest ("+N" or "Fewer").
            val room = maxOf(
                subcompose("probeMore") { toggle(chips.size) }.first().measure(loose).width,
                subcompose("probeFewer") { toggle(0) }.first().measure(loose).width,
            )
            var n = 0
            while (n < chips.size && lineWidth(chips.take(n + 1)) + gap + room <= width) n++
            n = n.coerceAtLeast(1)
            val indicator = subcompose("toggle") { toggle(if (expanded) 0 else chips.size - n) }.first().measure(loose)
            lines += chips.take(n) + indicator
            if (expanded) {
                var line = mutableListOf<Placeable>()
                chips.drop(n).forEach { chip ->
                    if (line.isNotEmpty() && lineWidth(line + chip) > width) { lines += line; line = mutableListOf() }
                    line += chip
                }
                if (line.isNotEmpty()) lines += line
            }
        }
        val heights = lines.map { line -> line.maxOf { it.height } }
        layout(width, heights.sum() + lineGap * (lines.size - 1)) {
            var y = 0
            lines.forEachIndexed { li, line ->
                var x = ((width - lineWidth(line)) / 2).coerceAtLeast(0)
                line.forEach { p -> p.placeRelative(x, y + (heights[li] - p.height) / 2); x += p.width + gap }
                y += heights[li] + lineGap
            }
        }
    }
}

/** The back of the cover: what the files' tags say about the song and its album. Never guessed. */
@Composable
private fun CoverBack(track: Track, album: Album?, playingFormat: String?, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val artist = track.artist.ifBlank { track.filedUnder }
    val about = buildList<Pair<String, String>> {
        val albumName = track.album.ifBlank { null }
        if (albumName != null) add("Album" to (albumName + (album?.artist?.takeIf { !it.equals(artist, ignoreCase = true) }?.let { " · $it" } ?: "")))
        if (track.trackNumber > 0) {
            val onDisc = album?.tracks?.count { it.discNumber == track.discNumber } ?: 0
            val of = if (onDisc >= track.trackNumber) " of $onDisc" else ""
            val multiDisc = track.discTotal > 1 || (album?.discCount ?: 1) > 1
            add("Track" to (if (multiDisc) "Disc ${track.discNumber}, track ${track.trackNumber}$of" else "${track.trackNumber}$of"))
        }
        val albumYear = album?.year ?: track.year
        if (albumYear > 0) add("Released" to albumYear.toString())
        if (track.songYear > 0 && track.songYear != albumYear) add("Recorded" to track.songYear.toString())
        add("Length" to duration(track.durationMs))
        track.genreList.takeIf { it.isNotEmpty() }?.let { add("Genres" to it.joinToString(", ")) }
        track.moodList.takeIf { it.isNotEmpty() }?.let { add("Moods" to it.joinToString(", ")) }
        track.occasionList.takeIf { it.isNotEmpty() }?.let { add("Occasions" to it.joinToString(", ")) }
        listOf(track.energy.ifBlank { null }?.let { "$it energy" }, track.tempo.ifBlank { null }?.let { "$it tempo" }, track.vocal.ifBlank { null })
            .filterNotNull().takeIf { it.isNotEmpty() }?.let { add("Feel" to it.joinToString(" · ")) }
        track.familiarity.ifBlank { null }?.let { add("Familiarity" to it) }
    }
    // Like the small print at the foot of a sleeve: where this copy comes from.
    val source = buildList<Pair<String, String>> {
        if (track.onServer) {
            add("Source" to if (track.cdRip) "Music server · CD rip" else "Music server")
            playingFormat?.let { add("Playing as" to it) }
        } else {
            val ext = track.path.substringAfterLast('.', "").uppercase()
            val kbps = if (track.durationMs > 0) track.size * 8 / track.durationMs else 0
            add("File" to listOfNotNull(ext.ifBlank { null }, "%.1f MB".format(track.size / 1_048_576.0), if (kbps > 0) "about $kbps kbps" else null).joinToString(" · "))
            if (track.cdRip) add("Source" to "CD rip")
            add("Path" to track.path.substringAfter("/Music/", track.path))
        }
    }
    @Composable
    fun Fact(label: String, value: String) = Row {
        Text(label, Modifier.widthIn(min = 92.dp, max = 92.dp), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = c.onSurface)
    }
    BoxWithConstraints(
        modifier.background(c.surfaceContainerHigh).border(1.dp, c.outlineVariant, RoundedCornerShape(14.dp)),
    ) {
        val fullHeight = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Column(
                Modifier.heightIn(min = fullHeight).padding(horizontal = 22.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(track.title.ifBlank { "Untitled" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = c.onSurface)
                    Text(artist, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                    Spacer(Modifier.size(10.dp))
                    about.forEach { (l, v) -> Fact(l, v) }
                }
                // Clear of the turn-back button in the corner.
                Column(Modifier.padding(top = 16.dp, end = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    HorizontalDivider(color = c.outlineVariant)
                    Spacer(Modifier.size(4.dp))
                    source.forEach { (l, v) -> Fact(l, v) }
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
                "${plural(queue.size, "song")} · ${timeLeft(remainingMs)} left" + if (p.shuffle || p.mixed) " · shuffled" else "",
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

    // While a message (Undo…) shows, leave room for it so it never covers the last songs.
    val messageShowing = ui.snackbar.currentSnackbarData != null
    val bottomRoom by androidx.compose.animation.core.animateDpAsState(if (messageShowing) 80.dp else 0.dp, label = "messageRoom")
    LazyColumn(modifier.padding(bottom = bottomRoom), state = listState, contentPadding = listPadding()) {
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
            // Brass means playing: the playing row is tinted with it and its title is in it.
            val play = LocalPlayColors.current
            val bg = if (current) play.fill.copy(alpha = 0.12f).compositeOver(MaterialTheme.colorScheme.background) else MaterialTheme.colorScheme.background
            val isCurrent = i == p.currentIndex
            val rowAlbum = t?.let(lib::albumOf)
            fun remove() {
                val removedId = entry.trackId
                p.removeAt(i)
                ui.showMessage("Removed from queue", actionLabel = "Undo", duration = SnackbarDuration.Long) { p.insertAt(i, removedId) }
            }
            // Long-press menu, also offered to TalkBack as actions (so the queue can be reordered without dragging).
            val actions = buildList<Action> {
                if (i != p.currentIndex + 1 && !isCurrent) add(Action("Play next") {
                    val cur = p.currentIndex
                    p.move(i, if (i > cur) cur + 1 else cur)
                    ui.toast("Playing next")
                })
                if (t != null) add(Action("Add to playlist…") { ui.addToPlaylist = listOf(t) })
                rowAlbum?.let { al ->
                    add(Action("Go to album") { ui.open(Screen.AlbumPage(al.id)) })
                    add(Action("Go to artist") { ui.open(Screen.ArtistPage(al.artistId)) })
                }
                val own = listOfNotNull(
                    Action("Move up") { p.move(i, i - 1) }.takeIf { i > 0 },
                    Action("Move down") { p.move(i, i + 1) }.takeIf { i < queue.lastIndex },
                    Action("Remove from queue") { remove() }.takeIf { !isCurrent },
                )
                own.forEachIndexed { k, a -> add(if (k == 0 && isNotEmpty()) Action(a.label, divider = true, run = a.run) else a) }
            }
            var menuOpen by remember { mutableStateOf(false) }
            Box(reorder.rowModifier(entry.key).then(if (reorder.draggingKey == null) Modifier.animateItem() else Modifier)) {
            Row(
                Modifier
                    .fillMaxWidth().background(bg)
                    .semantics {
                        if (current) stateDescription = "Now playing"
                        if (reorder.draggingKey == null) customActions = actions.map { a -> CustomAccessibilityAction(a.label) { a.run(); true } }
                    }
                    .combinedClickable(onLongClickLabel = "More options", onLongClick = { menuOpen = true }) {
                        if (i == p.currentIndex) {
                            // The playing song: carry on (or resume), never restart it.
                            if (!p.isPlaying) p.togglePlay()
                        } else {
                            val from = p.currentIndex
                            val at = p.positionMs
                            val wasPlaying = p.isPlaying
                            p.skipTo(i)
                            if (from >= 0) {
                                ui.showMessage("Playing ${t?.title ?: "song"}", actionLabel = "Undo", duration = SnackbarDuration.Long) { p.returnTo(from, at, wasPlaying) }
                            }
                        }
                    }
                    .padding(start = 4.dp, end = 4.dp),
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
                        t?.title ?: entry.title ?: "Missing song", style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (current) FontWeight.Bold else null,
                        color = if (current) play.fill else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(t?.let { it.artist.ifBlank { it.filedUnder } } ?: "No longer in the library", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(duration(t?.durationMs ?: 0), style = MaterialTheme.typography.bodySmall.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (i != p.currentIndex) {
                    IconButton(
                        onClick = { remove() },
                        enabled = reorder.draggingKey == null,
                    ) { Icon(Icons.Default.Close, "Remove from queue", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)) }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
            }
            ActionMenu(menuOpen, actions) { menuOpen = false }
            }
        }
    }
}
