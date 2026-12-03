package com.jimboyo.localbeat.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.AlbumGroup
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.library.fold
import com.jimboyo.localbeat.library.splitGenres

private const val SHELF_ALBUM_COUNT = 16

data class SongTagGroup(
    val key: String,
    val name: String,
    val songCount: Int,
)

private fun groupTracksByTag(tracks: List<Track>, extract: (Track) -> String): List<SongTagGroup> {
    val names = HashMap<String, HashMap<String, Int>>()
    val counts = HashMap<String, Int>()
    for (t in tracks) {
        val seenInTrack = HashSet<String>()
        for (raw in splitGenres(extract(t))) {
            val k = fold(raw)
            if (k.isEmpty() || !seenInTrack.add(k)) continue
            counts[k] = (counts[k] ?: 0) + 1
            val variants = names.getOrPut(k) { HashMap() }
            variants[raw] = (variants[raw] ?: 0) + 1
        }
    }
    return counts.entries
        .map { (k, count) ->
            val bestName = names[k]?.maxByOrNull { it.value }?.key ?: k
            SongTagGroup(key = k, name = bestName, songCount = count)
        }
        .sortedWith(compareByDescending<SongTagGroup> { it.songCount }.thenBy { it.name })
}

@Composable
fun ExplorePage(
    library: Library,
    coverCache: CoverArtCache,
    onShuffleAll: () -> Unit,
    onRandomAlbum: () -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenMood: (SongTagGroup) -> Unit,
    onOpenGenre: (SongTagGroup) -> Unit,
    onOpenDecade: (AlbumGroup) -> Unit,
    onOpenSettings: () -> Unit,
    onFocusCover: (String) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
    }

    var pickSeed by remember { mutableIntStateOf(0) }

    val recentlyAdded = remember(library) {
        library.albums
            .filter { it.dateAdded > 0 }
            .sortedByDescending { it.dateAdded }
            .take(SHELF_ALBUM_COUNT)
    }
    val albumPicks = remember(library, pickSeed) {
        library.albums.shuffled().take(SHELF_ALBUM_COUNT)
    }
    val songMoods = remember(library) {
        groupTracksByTag(library.tracks) { it.mood }
    }
    val songGenres = remember(library) {
        groupTracksByTag(library.tracks) { it.genre }
    }
    val decades = remember(library) {
        library.decades
    }

    LazyColumn(
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        // Compact header + quick actions
        item(key = "header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
            ) {
                Text(
                    text = "Explore",
                    color = TvColors.gold,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${library.albums.size} albums · ${library.tracks.size} songs",
                    color = TvColors.dim,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.weight(1f))
                TvButton(
                    label = "Random album",
                    onClick = onRandomAlbum,
                    minWidth = 120.dp,
                )
                TvButton(
                    label = "Shuffle all",
                    onClick = onShuffleAll,
                    minWidth = 104.dp,
                )
                TvButton(
                    label = "Refresh picks",
                    onClick = { pickSeed++ },
                    minWidth = 114.dp,
                )
                TvButton(
                    label = "Settings",
                    onClick = onOpenSettings,
                    minWidth = 88.dp,
                )
            }
        }

        // Top row: Pick an album (random albums, larger covers)
        if (albumPicks.isNotEmpty()) {
            item(key = "picks") {
                ExploreShelfHeader("Pick an album")
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(albumPicks.size, key = { idx -> "pick-$pickSeed-${albumPicks[idx].id}" }) { idx ->
                        val album = albumPicks[idx]
                        ExploreAlbumCard(
                            album = album,
                            coverCache = coverCache,
                            onClick = { onOpenAlbum(album) },
                            onFocused = onFocusCover,
                            modifier = if (idx == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }
            }
        }

        // Second row: Recently added albums (larger covers)
        if (recentlyAdded.isNotEmpty()) {
            item(key = "recently_added") {
                ExploreShelfHeader("Recently added")
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(recentlyAdded, key = { "recent-${it.id}" }) { album ->
                        ExploreAlbumCard(
                            album = album,
                            coverCache = coverCache,
                            onClick = { onOpenAlbum(album) },
                            onFocused = onFocusCover,
                        )
                    }
                }
            }
        }

        // Moods (by song)
        if (songMoods.isNotEmpty()) {
            item(key = "moods") {
                ExploreShelfHeader("Moods")
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(songMoods, key = { "mood-${it.key}" }) { mood ->
                        ExploreGroupCard(
                            title = mood.name,
                            subtitle = songCountLabel(mood.songCount),
                            onClick = { onOpenMood(mood) },
                        )
                    }
                }
            }
        }

        // Genres (by song)
        if (songGenres.isNotEmpty()) {
            item(key = "genres") {
                ExploreShelfHeader("Genres")
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(songGenres, key = { "genre-${it.key}" }) { genre ->
                        ExploreGroupCard(
                            title = genre.name,
                            subtitle = songCountLabel(genre.songCount),
                            onClick = { onOpenGenre(genre) },
                        )
                    }
                }
            }
        }

        // Decades
        if (decades.isNotEmpty()) {
            item(key = "decades") {
                ExploreShelfHeader("Decades")
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(decades, key = { it.id }) { decade ->
                        ExploreGroupCard(
                            title = decade.name,
                            subtitle = albumCountLabel(decade.albums.size),
                            onClick = { onOpenDecade(decade) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExploreShelfHeader(title: String) {
    Text(
        text = title,
        color = TvColors.text,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 32.dp),
    )
}

@Composable
private fun ExploreAlbumCard(
    album: Album,
    coverCache: CoverArtCache,
    onClick: () -> Unit,
    onFocused: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val coverShape = RoundedCornerShape(8.dp)
    val coverId = album.tracks.firstOrNull { it.serverCoverArt.isNotEmpty() }?.serverCoverArt.orEmpty()
    val subtitle = listOfNotNull(
        album.artist.takeIf { it.isNotBlank() },
        album.year.takeIf { it > 0 }?.toString(),
    ).joinToString(" · ")

    Column(
        modifier = modifier
            .width(150.dp)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused(coverId)
            }
            .clickable(onClick = onClick),
    ) {
        CoverBox(
            cache = coverCache,
            coverId = coverId,
            modifier = Modifier
                .size(150.dp)
                .clip(coverShape)
                .border(
                    width = if (focused) 3.dp else 0.dp,
                    color = if (focused) TvColors.gold else Color.Transparent,
                    shape = coverShape,
                ),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = album.title,
            color = if (focused) TvColors.gold else TvColors.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = subtitle,
            color = TvColors.dim,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExploreGroupCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier
            .width(142.dp)
            .clip(shape)
            .background(if (focused) TvColors.gold else TvColors.navyDark)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) TvColors.text else Color(0x28FFFFFF),
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp),
    ) {
        Text(
            text = title,
            color = if (focused) TvColors.navy else TvColors.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun songCountLabel(count: Int): String = if (count == 1) "1 song" else "$count songs"
private fun albumCountLabel(count: Int): String = if (count == 1) "1 album" else "$count albums"
