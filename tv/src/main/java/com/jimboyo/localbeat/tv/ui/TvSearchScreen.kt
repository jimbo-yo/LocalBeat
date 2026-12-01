package com.jimboyo.localbeat.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.Artist
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.tv.core.Playing
import com.jimboyo.localbeat.tv.core.TvPlaylist
import com.jimboyo.localbeat.tv.core.TvSearch
import com.jimboyo.localbeat.tv.core.TvSearchIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun SearchPage(
    query: String,
    searchIndex: TvSearchIndex?,
    playlists: List<TvPlaylist>,
    coverCache: CoverArtCache,
    onQueryChange: (String) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenPlaylist: (TvPlaylist) -> Unit,
    onPlayTracks: (tracks: List<Track>, startIndex: Int) -> Unit,
) {
    var results by remember { mutableStateOf(TvSearch.Results()) }
    var searching by remember { mutableStateOf(false) }

    LaunchedEffect(query, searchIndex, playlists) {
        if (query.isBlank() || searchIndex == null) {
            results = TvSearch.Results()
            searching = searchIndex == null && query.isNotBlank()
            return@LaunchedEffect
        }
        searching = true
        delay(150L)
        results = withContext(Dispatchers.Default) {
            searchIndex.search(query, playlists)
        }
        searching = false
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TvColors.text,
        unfocusedTextColor = TvColors.text,
        focusedBorderColor = TvColors.gold,
        unfocusedBorderColor = TvColors.dim,
        focusedLabelColor = TvColors.gold,
        unfocusedLabelColor = TvColors.dim,
        cursorColor = TvColors.gold,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Search artists, albums, playlists, songs") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f),
            )
            if (query.isNotEmpty()) {
                TvButton(
                    label = "Clear",
                    onClick = { onQueryChange("") },
                    minWidth = 110.dp,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        if (query.isBlank()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(
                    text = "Type a name, album, genre, year or song title",
                    color = TvColors.dim,
                    fontSize = 18.sp,
                )
            }
            return
        }

        if (results.isEmpty) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(
                    text = if (searching) "Searching…" else "No matches for \"$query\"",
                    color = TvColors.dim,
                    fontSize = 20.sp,
                )
            }
            return
        }

        LazyColumn(
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (results.artists.isNotEmpty()) {
                item(key = "sec-artists") {
                    SearchSectionTitle("Artists (${results.artists.size})")
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(results.artists, key = { it.id }) { artist ->
                            SearchChipCard(
                                title = artist.name,
                                subtitle = "${artist.albums.size} albums · ${artist.tracks.size} songs",
                                onClick = { onOpenArtist(artist) },
                            )
                        }
                    }
                }
            }

            if (results.albums.isNotEmpty()) {
                item(key = "sec-albums") {
                    SearchSectionTitle("Albums (${results.albums.size})")
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(results.albums, key = { it.id }) { album ->
                            SearchAlbumCard(
                                album = album,
                                coverCache = coverCache,
                                onClick = { onOpenAlbum(album) },
                            )
                        }
                    }
                }
            }

            if (results.playlists.isNotEmpty()) {
                item(key = "sec-playlists") {
                    SearchSectionTitle("Playlists (${results.playlists.size})")
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(results.playlists, key = { it.id }) { pl ->
                            SearchChipCard(
                                title = pl.name,
                                subtitle = "${pl.trackIds.size} songs",
                                onClick = { onOpenPlaylist(pl) },
                            )
                        }
                    }
                }
            }

            if (results.tracks.isNotEmpty()) {
                item(key = "sec-songs-hdr") {
                    SearchSectionTitle("Songs (${results.tracks.size})")
                }
                itemsIndexed(results.tracks, key = { idx, t -> "${t.id}:$idx" }) { idx, track ->
                    SearchSongRow(
                        track = track,
                        onClick = { onPlayTracks(results.tracks, idx) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchSectionTitle(text: String) {
    Text(
        text = text,
        color = TvColors.gold,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun SearchChipCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .width(230.dp)
            .clip(shape)
            .background(if (focused) TvColors.gold else TvColors.navyLight)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(
            text = title,
            color = if (focused) TvColors.navy else TvColors.text,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchAlbumCard(
    album: Album,
    coverCache: CoverArtCache,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val coverId = remember(album.id) {
        album.tracks.firstOrNull { it.serverCoverArt.isNotBlank() }?.serverCoverArt.orEmpty()
    }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(shape)
            .background(if (focused) TvColors.navyLight else Color.Transparent)
            .border(
                width = 3.dp,
                color = if (focused) TvColors.gold else Color.Transparent,
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        CoverBox(
            cache = coverCache,
            coverId = coverId,
            size = 300,
            modifier = Modifier.size(140.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = album.title,
            color = if (focused) TvColors.gold else TvColors.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = album.artist,
            color = TvColors.dim,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchSongRow(
    track: Track,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) TvColors.gold else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (focused) TvColors.navy else TvColors.text,
                fontSize = 17.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(
                track.artist.takeIf { it.isNotBlank() },
                track.album.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            Text(
                text = sub,
                color = if (focused) TvColors.navy else TvColors.dim,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = Playing.formatTime(track.durationMs),
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 15.sp,
        )
    }
}
