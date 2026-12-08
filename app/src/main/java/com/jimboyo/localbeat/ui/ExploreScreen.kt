@file:OptIn(ExperimentalLayoutApi::class)

package com.jimboyo.localbeat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.AlbumGroup
import com.jimboyo.localbeat.library.BroadGenreGroup
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.SortKey
import com.jimboyo.localbeat.playback.BrowseTree
import java.util.Calendar

/** The Explore sections that have a See all page. */
enum class ExploreSection(val title: String) {
    MOODS("Moods"),
    OCCASIONS("Occasions"),
    GENRES("Genres"),
    DECADES("Decades"),
}

/** Genres shown in Explore's row; the rest are on the See all page. */
private const val GENRE_ROW_LIMIT = 12

/** A decade needs this many albums to stand alone at the start of the Decades row. */
private const val DENSE_DECADE_ALBUMS = 3

/**
 * Explore, the entry point for discovering music: Shuffle all, Random album,
 * Recently added, then one row each of Moods, Occasions (with Christmas), Genres and Decades,
 * each with a See all page.
 */
@Composable
fun ExploreScreen(ui: Ui, lib: Library) {
    val onPhone by ui.app.library.onPhoneOnly.collectAsStateWithLifecycle()

    val recent = remember(lib) { lib.recentlyAdded.take(12) }
    val moods = remember(lib) { bySongCount(lib.moods) }
    val occasions = remember(lib) { bySongCount(lib.occasions) }
    val genres = remember(lib) { byAlbumCount(lib.broadGenres) }
    val decades = remember(lib) { DecadeRow.of(lib.decades) }
    val christmasFirst = remember { Calendar.getInstance().get(Calendar.MONTH) == Calendar.DECEMBER }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
    ) {
        item(key = "overview") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                val stats = buildString {
                    append("${plural(lib.albums.size, "album")} · ${plural(lib.artists.size, "artist")} · ${plural(lib.tracks.size, "song")}")
                    if (onPhone) append(" · On this phone")
                }
                Text(stats, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                // Wraps rather than squeezing a label onto two lines at large text sizes.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AccentPill(onClick = { ui.replaceQueue { ui.player.play(BrowseTree.SHUFFLE_ALL) } }) {
                        Icon(Icons.Default.Shuffle, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle all", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                    if (lib.randomAlbumCandidates.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                lib.randomAlbumCandidates.randomOrNull()?.let { album ->
                                    ui.replaceQueue { ui.player.play(BrowseTree.ALBUM + album.id) }
                                    ui.open(Screen.AlbumPage(album.id))
                                }
                            },
                            modifier = Modifier.height(40.dp),
                        ) {
                            Icon(Icons.Default.Casino, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Random album", maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        if (recent.isNotEmpty()) {
            sectionHeader("recent", "Recently added", seeAll = lib.albums.size > 4) { ui.open(Screen.RecentPage) }
            item(key = "recent-row") {
                LazyRow(
                    state = rememberRowState(recent.first().id),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(recent, key = { it.id }) { album -> RecentAlbumCard(ui, album) }
                }
            }
        }

        sectionHeader("moods", "Moods", seeAll = moods.size > 1) { ui.open(Screen.ExploreAllPage(ExploreSection.MOODS)) }
        item(key = "moods-row") {
            if (moods.isEmpty()) {
                EmptyHint("Moods appear when your songs have MOOD tags. LocalBeat Studio's AI Genres & Moods can add them.")
            } else {
                ChipRows(moods.first().id, moods.map { mood -> @Composable { MoodChip(mood) { ui.open(Screen.MoodPage(mood.id)) } } })
            }
        }

        if (occasions.isNotEmpty() || lib.christmas != null) {
            sectionHeader("occasions", "Occasions", seeAll = occasions.isNotEmpty()) { ui.open(Screen.ExploreAllPage(ExploreSection.OCCASIONS)) }
            item(key = "occasions-row") {
                val xmas = lib.christmas
                val xmasChip: (@Composable () -> Unit)? = xmas?.let { x -> @Composable { ChristmasChip(x) { ui.open(Screen.ChristmasPage) } } }
                val occasionChips = occasions.map { occ -> @Composable { OccasionChip(occ) { ui.open(Screen.OccasionPage(occ.id)) } } }
                val chips = when {
                    xmasChip == null -> occasionChips
                    christmasFirst -> listOf(xmasChip) + occasionChips
                    else -> occasionChips + xmasChip
                }
                ChipRows(if (christmasFirst && xmas != null) "xmas" else occasions.firstOrNull()?.id, chips)
            }
        }

        sectionHeader("genres", "Genres", seeAll = genres.size > GENRE_ROW_LIMIT) { ui.open(Screen.ExploreAllPage(ExploreSection.GENRES)) }
        item(key = "genres-row") {
            if (genres.isEmpty()) {
                EmptyHint("Albums with genre tags will appear here.")
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Two cards and part of the third show, so the row says it scrolls.
                    val cardWidth = ((maxWidth - 16.dp - 24.dp) / 2.7f).coerceIn(110.dp, 160.dp)
                    LazyRow(
                        state = rememberRowState(genres.first().id),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(genres.take(GENRE_ROW_LIMIT), key = { "bg-" + it.id }) { bg ->
                            GenreCard(bg, cardWidth) { ui.openGenre(lib, bg.id) }
                        }
                    }
                }
            }
        }

        if (lib.decades.isNotEmpty()) {
            sectionHeader("decades", "Decades", seeAll = decades.earlier != null) { ui.open(Screen.ExploreAllPage(ExploreSection.DECADES)) }
            item(key = "decades-row") {
                LazyRow(
                    state = rememberRowState(lib.decades.first().id),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    decades.earlier?.let { earlier ->
                        item(key = "earlier") {
                            DecadeCard(earlier.label, earlier.albums.size, earlier.cover) {
                                ui.open(Screen.ExploreAllPage(ExploreSection.DECADES, openEarlier = true))
                            }
                        }
                    }
                    items(decades.shown, key = { it.id }) { d ->
                        DecadeCard(d.name, d.albums.size, coverAlbum(d.albums)) { ui.open(Screen.DecadePage(d.id)) }
                    }
                }
            }
        }
    }
}

/** A See all page: every mood, occasion, genre or decade. */
@Composable
fun ExploreAllPage(ui: Ui, lib: Library, section: ExploreSection, openEarlier: Boolean = false) {
    when (section) {
        ExploreSection.MOODS -> ChipPage(
            caption = "The number is how many songs have each mood.",
            isEmpty = lib.moods.isEmpty(),
            empty = "Moods appear when your songs have MOOD tags. LocalBeat Studio's AI Genres & Moods can add them.",
        ) {
            bySongCount(lib.moods).forEach { mood -> MoodChip(mood) { ui.open(Screen.MoodPage(mood.id)) } }
        }
        ExploreSection.OCCASIONS -> ChipPage(
            caption = "The number is how many songs suit each occasion.",
            isEmpty = lib.occasions.isEmpty() && lib.christmas == null,
            empty = "Occasions appear when your songs have LOCALBEAT_OCCASION tags. LocalBeat Studio's AI Genres & Moods can add them.",
        ) {
            bySongCount(lib.occasions).forEach { occ -> OccasionChip(occ) { ui.open(Screen.OccasionPage(occ.id)) } }
            lib.christmas?.let { xmas -> ChristmasChip(xmas) { ui.open(Screen.ChristmasPage) } }
        }
        ExploreSection.GENRES -> AllGenres(ui, lib)
        ExploreSection.DECADES -> AllDecades(ui, lib, openEarlier)
    }
}

/**
 * Every decade in two equal columns. Sparse early decades fold into one "Before …" card, as in
 * Explore's row; opening it lists their albums in place ([openEarlier]: open from the start).
 */
@Composable
private fun AllDecades(ui: Ui, lib: Library, openEarlier: Boolean) {
    val row = remember(lib) { DecadeRow.of(lib.decades) }
    var open by rememberSaveable { mutableStateOf(openEarlier) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        row.earlier?.let { earlier ->
            item(key = "earlier") { EarlierCard(earlier, open) { open = !open } }
            if (open) {
                items(earlier.albums, key = { "early-" + it.id }) { album ->
                    EarlyAlbumRow(album) { ui.open(Screen.AlbumPage(album.id)) }
                }
            }
        }
        item(key = "grid") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = 2,
            ) {
                row.shown.forEach { d ->
                    DecadeCard(d.name, d.albums.size, coverAlbum(d.albums), Modifier.weight(1f)) { ui.open(Screen.DecadePage(d.id)) }
                }
                if (row.shown.size % 2 == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The folded early decades, full width above the grid; tapping shows or hides their albums. */
@Composable
private fun EarlierCard(earlier: DecadeRow.Earlier, open: Boolean, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = "${earlier.label}, ${earlier.span}, ${plural(earlier.albums.size, "album")}, ${if (open) "shown" else "hidden"}"
        },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            AlbumArt(earlier.cover, Modifier.size(44.dp), maxPx = 150)
            Column(Modifier.weight(1f).padding(start = 10.dp, end = 6.dp)) {
                Text(earlier.label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    "${earlier.span} · ${plural(earlier.albums.size, "album")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EarlyAlbumRow(album: Album, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AlbumArt(album, Modifier.size(44.dp), maxPx = 150)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(album.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                album.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChipPage(caption: String, empty: String, isEmpty: Boolean, chips: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                if (isEmpty) {
                    Text(empty, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(caption, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) { chips() }
                }
            }
        }
    }
}

@Composable
private fun AllGenres(ui: Ui, lib: Library) {
    var byCount by rememberSaveable { mutableStateOf(true) }
    val genres = remember(lib, byCount) { if (byCount) byAlbumCount(lib.broadGenres) else lib.broadGenres }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item(key = "sort") {
            var open by remember { mutableStateOf(false) }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                AssistChip(
                    onClick = { open = true },
                    label = { Text(if (byCount) "Most albums" else "A–Z") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp)) },
                    trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp)) },
                    modifier = Modifier.semantics { contentDescription = "Sort genres: ${if (byCount) "most albums" else "A to Z"}" },
                )
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text("Most albums") }, onClick = { byCount = true; open = false })
                    DropdownMenuItem(text = { Text("A–Z") }, onClick = { byCount = false; open = false })
                }
            }
        }
        if (genres.isEmpty()) {
            item(key = "empty") { EmptyHint("Albums with genre tags will appear here.") }
        }
        items(genres, key = { "bg-" + it.id }) { bg -> BroadGenreRow(bg) { ui.openGenre(lib, bg.id) } }
    }
}

/** The Decades row: sparse early decades (one classical compilation can reach back centuries) fold into one card. */
private class DecadeRow(val earlier: Earlier?, val shown: List<AlbumGroup>) {
    class Earlier(val label: String, val span: String, val albums: List<Album>) {
        val cover: Album? get() = coverAlbum(albums)
    }

    companion object {
        fun of(decades: List<AlbumGroup>): DecadeRow {
            val firstDense = decades.indexOfFirst { it.albums.size >= DENSE_DECADE_ALBUMS }
            // Fold only a run of two or more sparse decades; one stays as it is.
            if (firstDense < 2) return DecadeRow(null, decades)
            val sparse = decades.subList(0, firstDense)
            val albums = sparse.flatMap { it.albums }.distinctBy { it.id }
            val span = "${sparse.first().name}–${sparse.last().name}"
            return DecadeRow(Earlier("Before ${decades[firstDense].name.removeSuffix("s")}", span, albums), decades.drop(firstDense))
        }
    }
}

private fun bySongCount(groups: List<AlbumGroup>) =
    groups.sortedWith(compareByDescending<AlbumGroup> { it.tracks.size }.thenBy { SortKey.of(it.name) })

private fun byAlbumCount(groups: List<BroadGenreGroup>) =
    groups.sortedWith(compareByDescending<BroadGenreGroup> { it.albums.size }.thenBy { SortKey.of(it.name) })

private fun LazyListScope.sectionHeader(key: String, title: String, seeAll: Boolean, onSeeAll: () -> Unit) {
    item(key = "$key-header") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (seeAll) TextButton(onClick = onSeeAll) { Text("See all") }
        }
    }
}

/**
 * A row's scroll state that goes back to the start when its first item changes. A lazy row
 * otherwise keeps showing the item it showed, so when the full library replaces the kept
 * songs shown at launch, the items now ahead of it would sit hidden off the left edge.
 * The scroll position survives leaving Explore and coming back.
 */
@Composable
private fun rememberRowState(firstKey: String?): LazyListState {
    val state = rememberLazyListState()
    var seen by rememberSaveable { mutableStateOf(firstKey) }
    LaunchedEffect(firstKey) {
        if (firstKey != seen) {
            seen = firstKey
            state.scrollToItem(0)
        }
    }
    return state
}

/**
 * Chips in two staggered rows that scroll together: the rows end at different places, so a
 * chip is always cut off at the edge and the row reads as one that scrolls. Short lists only
 * (moods, occasions): every chip is composed.
 */
@Composable
private fun ChipRows(firstKey: String?, chips: List<@Composable () -> Unit>) {
    val state = rememberRowScroll(firstKey)
    Column(
        modifier = Modifier.fillMaxWidth().horizontalScroll(state).padding(horizontal = 16.dp),
        // No extra gap: each chip's 48dp touch target already leaves 8dp between the rows.
    ) {
        for (row in 0..1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEachIndexed { i, chip -> if (i % 2 == row) chip() }
            }
        }
    }
}

/** [rememberRowState] for a plain scrolling row. */
@Composable
private fun rememberRowScroll(firstKey: String?): ScrollState {
    val state = rememberScrollState()
    var seen by rememberSaveable { mutableStateOf(firstKey) }
    LaunchedEffect(firstKey) {
        if (firstKey != seen) {
            seen = firstKey
            state.scrollTo(0)
        }
    }
    return state
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RecentAlbumCard(ui: Ui, album: Album) {
    Column(modifier = Modifier.width(128.dp)) {
        AlbumTile(album, album.artist, albumActions(ui, album), showMenuButton = false, titleLines = 2, showCloud = false) {
            ui.open(Screen.AlbumPage(album.id))
        }
    }
}

/** A chip naming a group of songs, with how many: [container] sets how loud it is. */
@Composable
private fun CountChip(name: String, songs: Int, container: Color, content: Color, count: Color, onClick: () -> Unit, border: BorderStroke? = null) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = container,
        contentColor = content,
        border = border,
        modifier = Modifier.semantics { contentDescription = "$name, ${plural(songs, "song")}" },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Text("%,d".format(songs), style = MaterialTheme.typography.labelMedium.tabular(), color = count, maxLines = 1)
        }
    }
}

@Composable
private fun MoodChip(mood: AlbumGroup, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    CountChip(
        mood.name, mood.tracks.size, c.secondaryContainer, c.onSecondaryContainer, c.onSecondaryContainer.copy(alpha = 0.72f),
        onClick, border = BorderStroke(1.dp, c.secondary.copy(alpha = 0.4f)),
    )
}

/** Occasions sit on a quieter surface than moods, so Shuffle all stays the brightest thing on Explore. */
@Composable
private fun OccasionChip(occasion: AlbumGroup, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    CountChip(occasion.name, occasion.tracks.size, c.surfaceContainerHigh, c.onSurface, c.onSurfaceVariant, onClick)
}

@Composable
private fun ChristmasChip(xmas: AlbumGroup, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    CountChip("Christmas", xmas.tracks.size, c.surfaceContainerHigh, c.onSurface, c.onSurfaceVariant, onClick)
}

/**
 * A genre in Explore's row: four covers from different artists in a square, so it reads as a
 * genre rather than one album (one cover when there aren't four), then the name and album count.
 */
@Composable
private fun GenreCard(bg: BroadGenreGroup, width: Dp, onClick: () -> Unit) {
    val covers = remember(bg) {
        bg.albums.filter { a -> a.tracks.any { it.hasEmbeddedArt } }.distinctBy { SortKey.of(it.artist) }.take(4)
    }
    Column(
        Modifier.width(width)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        if (covers.size == 4) {
            val gap = 2.dp
            val cell = (width - gap) / 2
            Column(Modifier.size(width).clip(RoundedCornerShape(8.dp)), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (r in 0..1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        for (c in 0..1) AlbumArt(covers[r * 2 + c], Modifier.size(cell), maxPx = 250, cornerRadius = 0.dp)
                    }
                }
            }
        } else {
            AlbumArt(coverAlbum(bg.albums), Modifier.size(width), maxPx = 400, cornerRadius = 8.dp)
        }
        Text(
            bg.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            plural(bg.albums.size, "album"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** A genre on the See all page, with its subgenres. */
@Composable
private fun BroadGenreRow(bg: BroadGenreGroup, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArt(coverAlbum(bg.albums), Modifier.size(56.dp), maxPx = 180)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        bg.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        plural(bg.albums.size, "album"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (bg.subgenres.isNotEmpty()) {
                    val preview = bg.subgenres.take(3).joinToString(" · ") { it.name } +
                        if (bg.subgenres.size > 3) " +${bg.subgenres.size - 3}" else ""
                    Text(
                        preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DecadeCard(label: String, albumCount: Int, cover: Album?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArt(cover, Modifier.size(44.dp), maxPx = 150)
            Column(Modifier.padding(start = 10.dp, end = 6.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    plural(albumCount, "album"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
