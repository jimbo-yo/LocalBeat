@file:OptIn(ExperimentalLayoutApi::class)

package com.jimboyo.localbeat.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.Switch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.AlbumGroup
import com.jimboyo.localbeat.library.Artist
import com.jimboyo.localbeat.library.BroadGenreGroup
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.SortKey
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.library.fold
import com.jimboyo.localbeat.playback.BrowseTree

internal fun albumActions(ui: Ui, album: Album, withArtist: Boolean = true) = menu(
    queueActions(ui, BrowseTree.ALBUM + album.id) { album.tracks } +
        (if (withArtist) listOf(Action("Go to artist") { ui.open(Screen.ArtistPage(album.artistId)) }) else emptyList()),
    keepAlbumsActions(ui, listOf(album.id), album.tracks),
)

/** Actions for a song row: queue it, add it to a playlist, jump to its album or artist; then [extra]. */
fun trackActions(ui: Ui, lib: Library, t: Track, extra: List<Action> = emptyList()): List<Action> {
    val album = lib.albumOf(t)
    return menu(
        queueActions(ui, BrowseTree.TRACK + t.id) { listOf(t) } + listOfNotNull(
            album?.let { a -> Action("Go to album") { ui.open(Screen.AlbumPage(a.id)) } },
            album?.let { a -> Action("Go to artist") { ui.open(Screen.ArtistPage(a.artistId)) } },
        ),
        extra,
    )
}

/** Sort options for the main Albums tab. */
enum class AlbumSort(val label: String) {
    TITLE("Title"),
    ARTIST("Artist"),
    YEAR("Year"),
    RECENT("Recently added"),
}

/** Library → Albums, with a compact sort bar and A–Z fast scroll. */
@Composable
fun LibraryAlbumsScreen(ui: Ui, lib: Library) {
    var sort by rememberSaveable { mutableStateOf(AlbumSort.TITLE) }
    val sorted = remember(lib, sort) {
        when (sort) {
            AlbumSort.TITLE -> lib.albums
            AlbumSort.ARTIST -> lib.albums.sortedWith(compareBy({ SortKey.of(it.artist) }, { it.year }, { SortKey.of(it.title) }))
            AlbumSort.YEAR -> lib.albums.sortedWith(compareByDescending<Album> { it.year }.thenBy { SortKey.of(it.title) })
            AlbumSort.RECENT -> lib.recentlyAdded
        }
    }
    val fastScrollKeys = when (sort) {
        AlbumSort.TITLE -> sorted.map { it.title }
        AlbumSort.ARTIST -> sorted.map { it.artist }
        AlbumSort.YEAR, AlbumSort.RECENT -> null
    }
    // Every sort gets a strip in the same place, so the grid keeps its width: decades by year,
    // the year added for Recently added.
    val jump = remember(sorted, sort) {
        when (sort) {
            AlbumSort.YEAR -> jumpEntries(sorted.map { a -> if (a.decade > 0) "${a.decade % 100}s".padStart(3, '0') to "${a.decade}s" else "?" to "No year" })
            AlbumSort.RECENT -> jumpEntries(sorted.map { a -> yearAdded(a.dateAdded)?.let { y -> "'${(y % 100).toString().padStart(2, '0')}" to "$y" } ?: ("?" to "?") })
            else -> null
        }
    }
    AlbumGrid(
        ui = ui,
        albums = sorted,
        header = {
            Column(Modifier.fillMaxWidth()) {
                KeptStorageSummaryBar(ui, lib, horizontalPadding = 6.dp)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(AlbumSort.entries) { s ->
                        FilterChip(
                            selected = sort == s,
                            onClick = { sort = s },
                            label = { Text(s.label) },
                            leadingIcon = if (sort == s) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
                        )
                    }
                }
            }
        },
        fastScrollKeys = fastScrollKeys,
        jump = jump,
        reserveJumpGutter = true,
        modifier = Modifier.fillMaxSize(),
    ) { a ->
        when (sort) {
            AlbumSort.YEAR -> if (a.year > 0) "${a.year} · ${shownArtist(a.artist)}" else shownArtist(a.artist)
            else -> shownArtist(a.artist)
        }
    }
}

/** Adaptive cover grid (2 columns on compact phones, more on wide screens). */
@Composable
fun AlbumGrid(
    ui: Ui,
    albums: List<Album>,
    header: (@Composable () -> Unit)? = null,
    empty: (@Composable () -> Unit)? = null,
    /** The A–Z strip, for lists sorted by title. */
    fastScroll: Boolean = false,
    /** Custom A–Z strip keys (e.g. artist names when sorted by artist). */
    fastScrollKeys: List<String>? = if (fastScroll) albums.map { it.title } else null,
    /** Other stops for the strip (decades, years added), when not A–Z. */
    jump: List<JumpEntry>? = null,
    /** Keep the strip's gutter even when there's no strip, so the grid's width never changes. */
    reserveJumpGutter: Boolean = false,
    modifier: Modifier = Modifier,
    subtitle: (Album) -> String,
) {
    val state = rememberLazyGridState()
    val useFastScroll = fastScrollKeys != null && fastScrollKeys.size >= 2
    val useJump = !useFastScroll && jump != null && jump.size >= 2
    Box(modifier) {
        val padding = if (useFastScroll || useJump || reserveJumpGutter) PaddingValues(start = 10.dp, end = 10.dp + FastScrollWidth, top = 8.dp, bottom = 16.dp) else listPadding(horizontal = 10)
        LazyVerticalGrid(GridCells.Adaptive(minSize = 160.dp), state = state, contentPadding = padding) {
            if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
            if (albums.isEmpty() && empty != null) {
                item(span = { GridItemSpan(maxLineSpan) }) { empty() }
            }
            items(albums, key = { it.id }) { album ->
                AlbumTile(album, subtitle(album), albumActions(ui, album)) { ui.open(Screen.AlbumPage(album.id)) }
            }
        }
        if (useFastScroll) FastScroll(fastScrollKeys!!) { i -> state.scrollToItem(i + if (header != null) 1 else 0) }
        else if (useJump) JumpStrip(jump!!) { i -> state.scrollToItem(i + if (header != null) 1 else 0) }
    }
}

/** The calendar year of a date-added time (seconds since 1970), or null when unknown. */
private fun yearAdded(seconds: Long): Int? =
    if (seconds <= 0) null else java.time.Instant.ofEpochSecond(seconds).atZone(java.time.ZoneId.systemDefault()).year

/** Sort options for the Artists tab. */
private enum class ArtistSort(val label: String) { NAME("Name"), MOST_SONGS("Most songs") }

@Composable
fun ArtistList(ui: Ui, lib: Library) {
    var sort by rememberSaveable { mutableStateOf(ArtistSort.NAME) }
    val artists = remember(lib, sort) {
        when (sort) {
            ArtistSort.NAME -> lib.artists
            ArtistSort.MOST_SONGS -> lib.artists.sortedByDescending { it.tracks.size }
        }
    }
    ArtistListRows(ui, artists, fastScroll = sort == ArtistSort.NAME, reserveGutter = true, header = {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(ArtistSort.entries) { s ->
                FilterChip(
                    selected = sort == s,
                    onClick = { sort = s },
                    label = { Text(s.label) },
                    leadingIcon = if (sort == s) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
                )
            }
        }
    })
}

@Composable
private fun ArtistListRows(
    ui: Ui,
    artists: List<Artist>,
    fastScroll: Boolean,
    reserveGutter: Boolean = false,
    header: (@Composable () -> Unit)? = null,
) {
    val state = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        val padding = if (fastScroll || reserveGutter) PaddingValues(end = FastScrollWidth, top = 8.dp, bottom = 16.dp) else listPadding()
        LazyColumn(state = state, contentPadding = padding) {
            if (header != null) item(key = "header") { header() }
            items(artists, key = { it.id }) { artist ->
                Row(
                    Modifier.fillMaxWidth().clickable { ui.open(Screen.ArtistPage(artist.id)) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AlbumArt(coverAlbum(artist.albums), Modifier.size(64.dp), maxPx = 200)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(shownArtist(artist.name), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(artistCounts(artist), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    MoreButton(menu(queueActions(ui, BrowseTree.ARTIST_ALL + artist.id) { artist.tracks }, keepAlbumsActions(ui, artist.albums.map { it.id }, artist.tracks)))
                }
            }
        }
        if (fastScroll && artists.size >= 2) FastScroll(artists.map { it.name }) { i -> state.scrollToItem(i + if (header != null) 1 else 0) }
    }
}

// ---- Broad Genre / Genre / Mood / Occasion / Decade / Christmas pages with song-level filtering ----

private enum class GroupViewMode { SONGS, ALBUMS, ARTISTS }

private class FilterOption(val key: String, val label: String, val count: Int)

private val ENERGY_ORDER = listOf("low", "medium", "high")
private val FAMILIARITY_ORDER = listOf("hit", "album cut", "deep cut")

@Composable
fun BroadGenrePage(ui: Ui, lib: Library, broad: BroadGenreGroup) {
    FilteredGroupPage(
        ui = ui,
        lib = lib,
        baseTracks = broad.tracks,
        baseMediaId = BrowseTree.GENRE + broad.id,
        subgenres = broad.subgenres,
        crossFilterKind = CrossFilterKind.DECADE,
        defaultViewMode = GroupViewMode.ALBUMS,
    )
}

@Composable
fun GenrePage(ui: Ui, lib: Library, group: AlbumGroup) {
    FilteredGroupPage(
        ui = ui,
        lib = lib,
        baseTracks = group.tracks,
        baseMediaId = BrowseTree.GENRE + group.id,
        subgenres = emptyList(),
        crossFilterKind = CrossFilterKind.DECADE,
        defaultViewMode = GroupViewMode.ALBUMS,
    )
}

@Composable
fun MoodPage(ui: Ui, lib: Library, group: AlbumGroup) {
    FilteredGroupPage(
        ui = ui,
        lib = lib,
        baseTracks = group.tracks,
        baseMediaId = BrowseTree.MOOD + group.id,
        subgenres = emptyList(),
        crossFilterKind = CrossFilterKind.DECADE,
        secondaryKind = CrossFilterKind.BROAD_GENRE,
        defaultViewMode = GroupViewMode.SONGS,
    )
}

@Composable
fun OccasionPage(ui: Ui, lib: Library, group: AlbumGroup) {
    FilteredGroupPage(
        ui = ui,
        lib = lib,
        baseTracks = group.tracks,
        baseMediaId = BrowseTree.OCCASION + group.id,
        subgenres = emptyList(),
        crossFilterKind = CrossFilterKind.DECADE,
        secondaryKind = CrossFilterKind.BROAD_GENRE,
        defaultViewMode = GroupViewMode.SONGS,
    )
}

@Composable
fun DecadePage(ui: Ui, lib: Library, group: AlbumGroup) {
    FilteredGroupPage(
        ui = ui,
        lib = lib,
        baseTracks = group.tracks,
        baseMediaId = BrowseTree.DECADE + group.id,
        subgenres = emptyList(),
        crossFilterKind = CrossFilterKind.MOOD,
        secondaryKind = CrossFilterKind.BROAD_GENRE,
        defaultViewMode = GroupViewMode.ALBUMS,
    )
}

@Composable
fun ChristmasPage(ui: Ui, lib: Library, group: AlbumGroup) {
    FilteredGroupPage(
        ui = ui,
        lib = lib,
        baseTracks = group.tracks,
        baseMediaId = BrowseTree.CHRISTMAS,
        subgenres = emptyList(),
        crossFilterKind = CrossFilterKind.DECADE,
        secondaryKind = CrossFilterKind.BROAD_GENRE,
        defaultViewMode = GroupViewMode.SONGS,
        topContent = { pad -> IncludeChristmasSwitch(ui, Modifier.padding(horizontal = pad)) },
    )
}

/** Whether Christmas songs also count in Shuffle all, Random album, and the genre, mood, occasion and decade lists. */
@Composable
private fun IncludeChristmasSwitch(ui: Ui, modifier: Modifier = Modifier) {
    val include by ui.app.library.includeChristmas.collectAsStateWithLifecycle()
    Row(
        modifier.fillMaxWidth()
            .toggleable(value = include, role = Role.Switch) { ui.app.library.setIncludeChristmas(it) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Include in Shuffle all and lists", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Off: Christmas songs play only from here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = include, onCheckedChange = null)
    }
}

private enum class CrossFilterKind { NONE, DECADE, MOOD, BROAD_GENRE }

/** The chips turned on in one filter row; saved as a list so it survives rotation and process death. */
private val SelectionSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })

/** The chip rows that filter together (the subgenre row picks the songs they filter). */
private enum class FilterRow { CROSS, SECONDARY, ENERGY, FAMILIARITY }

private fun Set<String>.toggle(key: String) = if (key in this) this - key else this + key

@Composable
private fun FilteredGroupPage(
    ui: Ui,
    lib: Library,
    baseTracks: List<Track>,
    baseMediaId: String,
    subgenres: List<AlbumGroup>,
    crossFilterKind: CrossFilterKind,
    secondaryKind: CrossFilterKind = CrossFilterKind.NONE,
    defaultViewMode: GroupViewMode = GroupViewMode.ALBUMS,
    /** Shown above the filters, e.g. the Christmas page's switch. */
    topContent: (@Composable (horizontalPad: Dp) -> Unit)? = null,
) {
    var selectedSubId by rememberSaveable { mutableStateOf<String?>(null) }
    // Each row is multi-select: a song matches a row if it matches any chip on in it, and must
    // match every row that has a chip on (80s or 90s, and Rock or Pop, and Low or Medium energy).
    var selectedCross by rememberSaveable(stateSaver = SelectionSaver) { mutableStateOf(emptySet<String>()) }
    var selectedSecondary by rememberSaveable(stateSaver = SelectionSaver) { mutableStateOf(emptySet<String>()) }
    var selectedEnergy by rememberSaveable(stateSaver = SelectionSaver) { mutableStateOf(emptySet<String>()) }
    var selectedFamiliarity by rememberSaveable(stateSaver = SelectionSaver) { mutableStateOf(emptySet<String>()) }
    var viewMode by rememberSaveable { mutableStateOf(defaultViewMode) }

    val subTracks = remember(baseTracks, subgenres, selectedSubId) {
        if (selectedSubId == null) baseTracks
        else subgenres.firstOrNull { it.id == selectedSubId }?.tracks ?: baseTracks
    }

    fun optionsFor(tracks: List<Track>, kind: CrossFilterKind): List<FilterOption> = when (kind) {
        CrossFilterKind.NONE -> emptyList()
        CrossFilterKind.DECADE -> tracks.mapNotNull { it.decadeLabel }
            .groupingBy { it }.eachCount().entries
            .sortedBy { it.key }
            .map { FilterOption(it.key, it.key, it.value) }
        CrossFilterKind.MOOD -> tracks.flatMap { it.moodList.distinctBy(::fold) }
            .groupingBy(::fold).eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { (k, count) ->
                val display = lib.moodByName(k)?.name ?: k.replaceFirstChar { it.uppercase() }
                FilterOption(k, display, count)
            }
        CrossFilterKind.BROAD_GENRE -> tracks.mapNotNull { lib.broadGenreOf(it) }
            .groupingBy { fold(it.name) }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { (k, count) ->
                val display = lib.broadGenreByName(k)?.name ?: lib.genreByName(k)?.name ?: k.replaceFirstChar { it.uppercase() }
                FilterOption(k, display, count)
            }
    }

    fun matches(t: Track, kind: CrossFilterKind, key: String): Boolean = when (kind) {
        CrossFilterKind.NONE -> true
        CrossFilterKind.DECADE -> t.decadeLabel == key
        CrossFilterKind.MOOD -> t.moodList.any { fold(it) == key }
        CrossFilterKind.BROAD_GENRE -> lib.broadGenreOf(t)?.let { fold(it.name) } == key
    }

    val crossOptions = remember(subTracks, crossFilterKind, lib) { optionsFor(subTracks, crossFilterKind) }
    val secondaryOptions = remember(subTracks, secondaryKind, lib) { optionsFor(subTracks, secondaryKind) }
    val energyOptions = remember(subTracks) {
        val counts = subTracks.filter { it.energy.isNotBlank() }.groupingBy { fold(it.energy) }.eachCount()
        val display = subTracks.filter { it.energy.isNotBlank() }.associate { fold(it.energy) to it.energy }
        counts.entries
            .sortedBy { e -> ENERGY_ORDER.indexOf(e.key).let { if (it < 0) Int.MAX_VALUE else it } }
            .map { FilterOption(it.key, display[it.key] ?: it.key, it.value) }
    }
    val familiarityOptions = remember(subTracks) {
        val counts = subTracks.filter { it.familiarity.isNotBlank() }.groupingBy { fold(it.familiarity) }.eachCount()
        val display = subTracks.filter { it.familiarity.isNotBlank() }.associate { fold(it.familiarity) to it.familiarity }
        counts.entries
            .sortedBy { e -> FAMILIARITY_ORDER.indexOf(e.key).let { if (it < 0) Int.MAX_VALUE else it } }
            .map { FilterOption(it.key, display[it.key] ?: it.key, it.value) }
    }

    /** Whether [t] passes every row's chips, leaving out the row [except]. */
    fun passes(t: Track, except: FilterRow?): Boolean =
        (except == FilterRow.CROSS || selectedCross.isEmpty() || selectedCross.any { matches(t, crossFilterKind, it) }) &&
            (except == FilterRow.SECONDARY || selectedSecondary.isEmpty() || selectedSecondary.any { matches(t, secondaryKind, it) }) &&
            (except == FilterRow.ENERGY || selectedEnergy.isEmpty() || fold(t.energy) in selectedEnergy) &&
            (except == FilterRow.FAMILIARITY || selectedFamiliarity.isEmpty() || fold(t.familiarity) in selectedFamiliarity)

    fun keysOf(t: Track, kind: CrossFilterKind): List<String> = when (kind) {
        CrossFilterKind.NONE -> emptyList()
        CrossFilterKind.DECADE -> listOfNotNull(t.decadeLabel)
        CrossFilterKind.MOOD -> t.moodList.map(::fold).distinct()
        CrossFilterKind.BROAD_GENRE -> listOfNotNull(lib.broadGenreOf(t)?.let { fold(it.name) })
    }

    // A chip's count is how many songs you'd see with it turned on: the songs that pass the other
    // rows' chips and carry this chip's value (within a row, chips add songs, so its own row is left out).
    val counts = remember(subTracks, selectedCross, selectedSecondary, selectedEnergy, selectedFamiliarity, crossFilterKind, secondaryKind, lib) {
        fun rowCounts(row: FilterRow, keys: (Track) -> List<String>) =
            subTracks.filter { passes(it, row) }.flatMap(keys).groupingBy { it }.eachCount()
        mapOf(
            FilterRow.CROSS to rowCounts(FilterRow.CROSS) { keysOf(it, crossFilterKind) },
            FilterRow.SECONDARY to rowCounts(FilterRow.SECONDARY) { keysOf(it, secondaryKind) },
            FilterRow.ENERGY to rowCounts(FilterRow.ENERGY) { t -> listOfNotNull(fold(t.energy).takeIf { t.energy.isNotBlank() }) },
            FilterRow.FAMILIARITY to rowCounts(FilterRow.FAMILIARITY) { t -> listOfNotNull(fold(t.familiarity).takeIf { t.familiarity.isNotBlank() }) },
        )
    }
    fun countOf(row: FilterRow, key: String) = counts[row]?.get(key) ?: 0

    val filteredTracks = remember(subTracks, selectedCross, selectedSecondary, selectedEnergy, selectedFamiliarity, lib) {
        subTracks.filter { passes(it, except = null) }
    }
    val filteredAlbums = remember(filteredTracks, lib) {
        filteredTracks.mapNotNull(lib::albumOf).distinct()
            .sortedWith(compareBy({ SortKey.of(it.artist) }, { it.year }, { SortKey.of(it.title) }))
    }
    val filteredArtists = remember(filteredAlbums, lib) {
        filteredAlbums.groupBy { it.artistId }.entries.map { (artistId, groupAlbums) ->
            val full = lib.artist(artistId)
            Artist(
                id = artistId,
                name = full?.name ?: groupAlbums.first().artist,
                albums = groupAlbums.sortedWith(compareBy({ it.year }, { SortKey.of(it.title) })),
                looseTracks = emptyList(),
            )
        }.sortedBy { SortKey.of(it.name) }
    }

    val noCrossFilters = selectedCross.isEmpty() && selectedSecondary.isEmpty() &&
        selectedEnergy.isEmpty() && selectedFamiliarity.isEmpty()
    val isFiltered = selectedSubId != null || !noCrossFilters
    val activeMediaId = if (!isFiltered) baseMediaId
    else if (noCrossFilters && selectedSubId != null)
        BrowseTree.GENRE + selectedSubId
    else null

    val clearFilters = {
        selectedSubId = null
        selectedCross = emptySet()
        selectedSecondary = emptySet()
        selectedEnergy = emptySet()
        selectedFamiliarity = emptySet()
    }

    val header: @Composable (horizontalPad: Dp) -> Unit = { horizontalPad ->
        Column(Modifier.fillMaxWidth()) {
            topContent?.invoke(horizontalPad)
            if (subgenres.isNotEmpty()) {
                Text(
                    "Subgenres", Modifier.padding(start = horizontalPad, top = 4.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "sub-all") {
                        FilterChip(
                            selected = selectedSubId == null,
                            onClick = { selectedSubId = null; selectedCross = emptySet() },
                            label = { Text("All (${baseTracks.size})") },
                        )
                    }
                    items(subgenres, key = { it.id }) { sub ->
                        FilterChip(
                            selected = selectedSubId == sub.id,
                            onClick = {
                                selectedSubId = if (selectedSubId == sub.id) null else sub.id
                                selectedCross = emptySet()
                            },
                            label = { Text("${sub.name} (${sub.tracks.size})") },
                        )
                    }
                }
            }
            if (secondaryOptions.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(secondaryOptions, key = { "sec-${it.key}" }) { opt ->
                        FilterChip(
                            selected = opt.key in selectedSecondary,
                            onClick = { selectedSecondary = selectedSecondary.toggle(opt.key) },
                            // Greyed out when it would add nothing to what the other rows leave.
                            enabled = opt.key in selectedSecondary || countOf(FilterRow.SECONDARY, opt.key) > 0,
                            label = { Text("${opt.label} (${countOf(FilterRow.SECONDARY, opt.key)})") },
                        )
                    }
                }
            }
            if (crossOptions.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(crossOptions, key = { "x-${it.key}" }) { opt ->
                        FilterChip(
                            selected = opt.key in selectedCross,
                            onClick = { selectedCross = selectedCross.toggle(opt.key) },
                            // Greyed out when it would add nothing to what the other rows leave.
                            enabled = opt.key in selectedCross || countOf(FilterRow.CROSS, opt.key) > 0,
                            label = { Text("${opt.label} (${countOf(FilterRow.CROSS, opt.key)})") },
                        )
                    }
                }
            }
            if (energyOptions.size > 1 || familiarityOptions.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (energyOptions.size > 1) {
                        items(energyOptions, key = { "en-${it.key}" }) { opt ->
                            FilterChip(
                                selected = opt.key in selectedEnergy,
                                onClick = { selectedEnergy = selectedEnergy.toggle(opt.key) },
                                // Greyed out when it would add nothing to what the other rows leave.
                                enabled = opt.key in selectedEnergy || countOf(FilterRow.ENERGY, opt.key) > 0,
                                label = { Text("${opt.label} energy (${countOf(FilterRow.ENERGY, opt.key)})") },
                            )
                        }
                    }
                    if (familiarityOptions.size > 1) {
                        items(familiarityOptions, key = { "fam-${it.key}" }) { opt ->
                            FilterChip(
                                selected = opt.key in selectedFamiliarity,
                                onClick = { selectedFamiliarity = selectedFamiliarity.toggle(opt.key) },
                                // Greyed out when it would add nothing to what the other rows leave.
                                enabled = opt.key in selectedFamiliarity || countOf(FilterRow.FAMILIARITY, opt.key) > 0,
                                label = { Text("${opt.label} (${countOf(FilterRow.FAMILIARITY, opt.key)})") },
                            )
                        }
                    }
                }
            }
            PlayButtons(
                onPlay = ui.replacingQueue {
                    if (activeMediaId != null) ui.player.play(activeMediaId)
                    else ui.player.playTracks(filteredTracks, shuffled = false)
                },
                onShuffle = ui.replacingQueue {
                    if (activeMediaId != null) ui.player.play(activeMediaId, shuffled = true)
                    else ui.player.playTracks(filteredTracks, shuffled = true)
                },
                more = menu(
                    if (activeMediaId != null) queueActions(ui, activeMediaId) { filteredTracks } else listOf(
                        Action("Play next") { ui.player.playNextTracks(filteredTracks); ui.toast("Playing next") },
                        Action("Add to queue") { ui.player.addTracksToQueue(filteredTracks); ui.toast("Added to queue") },
                        Action("Add to playlist…") { ui.addToPlaylist = filteredTracks },
                    ),
                    keepAlbumsActions(ui, filteredAlbums.map { it.id }, filteredTracks),
                ),
                tracks = filteredTracks,
                keepTarget = KeepTarget.Albums(filteredAlbums.map { it.id }, filteredTracks),
                horizontalPadding = horizontalPad,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPad, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${plural(filteredTracks.size, "song")} · ${plural(filteredAlbums.size, "album")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = viewMode == GroupViewMode.SONGS, onClick = { viewMode = GroupViewMode.SONGS }, label = { Text("Songs") })
                    FilterChip(selected = viewMode == GroupViewMode.ALBUMS, onClick = { viewMode = GroupViewMode.ALBUMS }, label = { Text("Albums") })
                    if (filteredArtists.size > 1) {
                        FilterChip(selected = viewMode == GroupViewMode.ARTISTS, onClick = { viewMode = GroupViewMode.ARTISTS }, label = { Text("Artists") })
                    }
                }
            }
        }
    }

    when {
        viewMode == GroupViewMode.SONGS -> {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = listPadding()) {
                item(key = "header") { header(16.dp) }
                if (filteredTracks.isEmpty() && isFiltered) {
                    item(key = "empty") {
                        EmptyFilterState("No songs match these filters.", clearFilters)
                    }
                } else {
                    itemsIndexedKeyed(filteredTracks) { i, t ->
                        val subtitle = listOfNotNull(
                            t.artist.ifBlank { t.filedUnder }.ifBlank { null },
                            t.album.ifBlank { null },
                            t.effectiveYear.takeIf { it > 0 }?.toString(),
                        ).joinToString(" · ")
                        TrackRow(
                            t,
                            playing = ui.player.currentTrackId == t.id,
                            subtitle = subtitle,
                            actions = trackActions(ui, lib, t),
                            leading = { Thumb(lib, t) },
                        ) { ui.player.playTracks(filteredTracks, shuffled = false, startIndex = i) }
                    }
                }
            }
        }
        viewMode == GroupViewMode.ARTISTS && filteredArtists.size > 1 -> {
            ArtistListRows(ui, filteredArtists, fastScroll = filteredArtists.size > 15, header = { header(16.dp) })
        }
        else -> {
            AlbumGrid(
                ui = ui,
                albums = filteredAlbums,
                header = { header(6.dp) },
                empty = if (isFiltered) {
                    { EmptyFilterState("No albums match these filters.", clearFilters) }
                } else null,
                fastScrollKeys = if (filteredAlbums.size > 20) filteredAlbums.map { it.artist } else null,
            ) { a -> if (a.year > 0) "${a.artist} · ${a.year}" else a.artist }
        }
    }
}

@Composable
private fun EmptyFilterState(message: String, onClear: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onClear) {
            Text("Clear filters")
        }
    }
}

@Composable
fun SongList(ui: Ui, lib: Library) {
    val state = rememberLazyListState()
    Box {
        LazyColumn(state = state, contentPadding = PaddingValues(end = FastScrollWidth, top = 8.dp, bottom = 16.dp)) {
            item(key = "header") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(plural(lib.tracks.size, "song"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AccentPill(onClick = { ui.replaceQueue { ui.player.play(BrowseTree.SONGS, shuffled = true) } }) {
                        Icon(Icons.Default.Shuffle, null)
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle", style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                }
            }
            itemsIndexedKeyed(lib.tracks) { i, t ->
                TrackRow(
                    t, playing = ui.player.currentTrackId == t.id,
                    subtitle = listOf(shownArtist(t.artist.ifBlank { t.filedUnder }), t.album).filter { it.isNotBlank() }.joinToString(" · "),
                    actions = trackActions(ui, lib, t),
                    leading = { Thumb(lib, t) },
                ) { ui.player.play(BrowseTree.inList(BrowseTree.SONGS, i, t.id)) }
            }
        }
        FastScroll(lib.tracks.map { it.title }) { state.scrollToItem(it + 1) }
    }
}

/** "CD rip": every song of the album is from a verified CD rip. Album page only. */
@Composable
private fun CdRipBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Text("CD rip", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** Small tappable tag pill for Genre, Mood, or Decade metadata. */
@Composable
internal fun TagChip(label: String, isMood: Boolean = false, onClick: () -> Unit) {
    // Same looks as Explore's chips: moods tinted with a sage edge, everything else quieter.
    val c = MaterialTheme.colorScheme
    AssistChip(
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = RoundedCornerShape(12.dp),
        colors = AssistChipDefaults.assistChipColors(
            containerColor = if (isMood) c.secondaryContainer else c.surfaceContainerHigh,
            labelColor = if (isMood) c.onSecondaryContainer else c.onSurface,
        ),
        border = if (isMood) BorderStroke(1.dp, c.secondary.copy(alpha = 0.4f)) else null,
    )
}

@Composable
fun AlbumPage(ui: Ui, lib: Library, album: Album) {
    val albumId = BrowseTree.ALBUM + album.id
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(0.42f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    AlbumHeaderSection(ui, lib, album, albumId)
                }
                LazyColumn(Modifier.weight(0.58f).fillMaxHeight(), contentPadding = listPadding()) {
                    albumTrackItems(ui, lib, album, albumId)
                }
            }
        } else {
            LazyColumn(contentPadding = listPadding()) {
                item(key = "header") { AlbumHeaderSection(ui, lib, album, albumId) }
                albumTrackItems(ui, lib, album, albumId)
            }
        }
    }
}

@Composable
private fun AlbumHeaderSection(ui: Ui, lib: Library, album: Album, albumId: String) {
    Column(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AlbumArt(album, Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f), maxPx = 1024, cornerRadius = 14.dp)
            Text(album.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
            TextButton(onClick = { ui.open(Screen.ArtistPage(album.artistId)) }) {
                Text(album.artist, style = MaterialTheme.typography.titleMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (album.cdRip) CdRipBadge()
                Text(
                    listOfNotNull(album.year.takeIf { it > 0 }?.toString(), plural(album.tracks.size, "song"), duration(album.durationMs)).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val hasTags = album.genres.isNotEmpty() || album.moods.isNotEmpty() || album.occasions.isNotEmpty() || album.decadeId != null
            if (hasTags) {
                FlowRow(
                    modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    album.genres.forEach { g ->
                        if (fold(g) == "christmas") {
                            if (lib.christmas != null) TagChip("Christmas") { ui.open(Screen.ChristmasPage) }
                        } else {
                            val group = lib.genreByName(g)
                            if (group != null) {
                                TagChip(group.name) { ui.openGenre(lib, group.id) }
                            }
                        }
                    }
                    album.moods.forEach { m ->
                        val group = lib.moodByName(m)
                        if (group != null) {
                            TagChip(group.name, isMood = true) { ui.open(Screen.MoodPage(group.id)) }
                        }
                    }
                    album.occasions.forEach { o ->
                        val group = lib.occasionByName(o)
                        if (group != null) {
                            TagChip(group.name, isMood = true) { ui.open(Screen.OccasionPage(group.id)) }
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
        PlayButtons(
            onPlay = ui.replacingQueue { ui.player.play(albumId) }, onShuffle = ui.replacingQueue { ui.player.play(albumId, shuffled = true) },
            more = albumActions(ui, album), tracks = album.tracks,
            keepTarget = KeepTarget.Albums(listOf(album.id), album.tracks),
        )
    }
}

private fun LazyListScope.albumTrackItems(ui: Ui, lib: Library, album: Album, albumId: String) {
    var lastDisc = 0
    album.tracks.forEachIndexed { i, t ->
        if (album.discCount > 1 && t.discNumber != lastDisc) {
            lastDisc = t.discNumber
            item(key = "disc${t.discNumber}") {
                Text("Disc ${t.discNumber}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
            }
        }
        item(key = t.id) {
            TrackRow(
                t, playing = ui.player.currentTrackId == t.id,
                subtitle = if (t.artist.isNotBlank() && t.artist != album.artist) t.artist else null,
                actions = trackActions(ui, lib, t).filter { it.label != "Go to album" },
                leading = { TrackNumber(t) },
            ) { ui.player.play(BrowseTree.inList(albumId, i, t.id)) }
        }
    }
}

@Composable
fun ArtistPage(ui: Ui, lib: Library, artist: Artist) {
    val allId = BrowseTree.ARTIST_ALL + artist.id
    val artistGenres = remember(artist, lib) { artist.genres.mapNotNull(lib::genreByName).take(4) }
    val artistMoods = remember(artist, lib) { artist.moods.mapNotNull(lib::moodByName).take(4) }
    LazyVerticalGrid(GridCells.Adaptive(minSize = 160.dp), contentPadding = listPadding(horizontal = 10)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text(
                    artistCounts(artist),
                    modifier = Modifier.padding(horizontal = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (artistGenres.isNotEmpty() || artistMoods.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        artistGenres.forEach { g -> TagChip(g.name) { ui.openGenre(lib, g.id) } }
                        artistMoods.forEach { m -> TagChip(m.name, isMood = true) { ui.open(Screen.MoodPage(m.id)) } }
                    }
                }
                val tracks = artist.tracks
                val albumIds = artist.albums.map { it.id }
                PlayButtons(
                    onPlay = ui.replacingQueue { ui.player.play(allId) }, onShuffle = ui.replacingQueue { ui.player.play(allId, shuffled = true) },
                    more = menu(queueActions(ui, allId) { tracks }, keepAlbumsActions(ui, albumIds, tracks)), tracks = tracks,
                    keepTarget = KeepTarget.Albums(albumIds, tracks),
                    horizontalPadding = 6.dp,
                )
            }
        }
        items(artist.albums, key = { it.id }) { album ->
            AlbumTile(album, if (album.year > 0) "${album.year}" else "", albumActions(ui, album, withArtist = false)) { ui.open(Screen.AlbumPage(album.id)) }
        }
        if (artist.looseTracks.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Songs", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 6.dp, top = 16.dp))
        }
        artist.looseTracks.forEachIndexed { i, t ->
            item(key = t.id, span = { GridItemSpan(maxLineSpan) }) {
                TrackRow(t, playing = ui.player.currentTrackId == t.id, subtitle = null, actions = trackActions(ui, lib, t), startPadding = 6.dp, leading = { Thumb(lib, t) }) {
                    ui.player.play(BrowseTree.inList(allId, artist.albums.sumOf { it.tracks.size } + i, t.id))
                }
            }
        }
    }
}

/** The first album in a list that has a cover, for list thumbnails. */
fun coverAlbum(albums: List<Album>): Album? = albums.firstOrNull { a -> a.tracks.any { it.hasEmbeddedArt } } ?: albums.firstOrNull()

private fun <T> androidx.compose.foundation.lazy.LazyListScope.itemsIndexedKeyed(list: List<T>, content: @Composable (Int, T) -> Unit) where T : Track {
    items(list.size, key = { list[it].id }) { i -> content(i, list[i]) }
}
