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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.jimboyo.localbeat.library.Artist
import com.jimboyo.localbeat.library.BroadGenreGroup
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.library.fold
import com.jimboyo.localbeat.library.splitGenres
import com.jimboyo.localbeat.tv.core.Playing

enum class SongGroupKind { MOOD, GENRE }

enum class LibraryTab(val label: String) {
    ALBUMS("Albums"),
    ARTISTS("Artists"),
    GENRES("Genres"),
    DECADES("Decades"),
}

sealed interface LibraryRoute {
    data object Home : LibraryRoute
    data class AlbumDetail(val albumId: String) : LibraryRoute
    data class ArtistDetail(val artistId: String) : LibraryRoute
    data class GenreDetail(val broadGenreId: String) : LibraryRoute
    data class DecadeDetail(val decadeId: String) : LibraryRoute
    data class SongGroupDetail(val title: String, val kind: SongGroupKind, val key: String) : LibraryRoute
}

@Composable
fun LibraryPage(
    library: Library,
    coverCache: CoverArtCache,
    tab: LibraryTab,
    route: LibraryRoute,
    onSelectTab: (LibraryTab) -> Unit,
    onNavigate: (LibraryRoute) -> Unit,
    onPlayTracks: (tracks: List<Track>, startIndex: Int) -> Unit,
) {
    when (route) {
        LibraryRoute.Home -> LibraryHomeView(
            library = library,
            coverCache = coverCache,
            tab = tab,
            onSelectTab = onSelectTab,
            onOpenAlbum = { onNavigate(LibraryRoute.AlbumDetail(it.id)) },
            onOpenArtist = { onNavigate(LibraryRoute.ArtistDetail(it.id)) },
            onOpenGenre = { onNavigate(LibraryRoute.GenreDetail(it.id)) },
            onOpenDecade = { onNavigate(LibraryRoute.DecadeDetail(it.id)) },
        )

        is LibraryRoute.AlbumDetail -> {
            val album = library.album(route.albumId)
            if (album == null) {
                EmptyLibraryMessage("Album not found")
            } else {
                AlbumDetailView(
                    album = album,
                    coverCache = coverCache,
                    onPlayFrom = { idx -> onPlayTracks(album.tracks, idx) },
                    onShuffle = { onPlayTracks(Playing.shuffled(album.tracks), 0) },
                    onOpenArtist = { onNavigate(LibraryRoute.ArtistDetail(album.artistId)) },
                )
            }
        }

        is LibraryRoute.ArtistDetail -> {
            val artist = library.artist(route.artistId)
            if (artist == null) {
                EmptyLibraryMessage("Artist not found")
            } else {
                ArtistDetailView(
                    artist = artist,
                    coverCache = coverCache,
                    onOpenAlbum = { onNavigate(LibraryRoute.AlbumDetail(it.id)) },
                    onPlayAll = { onPlayTracks(artist.tracks, 0) },
                    onShuffle = { onPlayTracks(Playing.shuffled(artist.tracks), 0) },
                    onPlayLoose = { idx -> onPlayTracks(artist.looseTracks, idx) },
                )
            }
        }

        is LibraryRoute.GenreDetail -> {
            val group = library.broadGenre(route.broadGenreId)
            if (group == null) {
                EmptyLibraryMessage("Genre not found")
            } else {
                GenreDetailView(
                    genre = group,
                    coverCache = coverCache,
                    onOpenAlbum = { onNavigate(LibraryRoute.AlbumDetail(it.id)) },
                    onPlayAll = { albums -> onPlayTracks(albums.flatMap { it.tracks }, 0) },
                    onShuffle = { albums -> onPlayTracks(Playing.shuffled(albums.flatMap { it.tracks }), 0) },
                )
            }
        }

        is LibraryRoute.DecadeDetail -> {
            val group = library.decade(route.decadeId)
            if (group == null) {
                EmptyLibraryMessage("Decade not found")
            } else {
                AlbumGroupDetailView(
                    title = group.name,
                    albums = group.albums,
                    coverCache = coverCache,
                    onOpenAlbum = { onNavigate(LibraryRoute.AlbumDetail(it.id)) },
                    onPlayAll = { onPlayTracks(group.albums.flatMap { it.tracks }, 0) },
                    onShuffle = { onPlayTracks(Playing.shuffled(group.albums.flatMap { it.tracks }), 0) },
                )
            }
        }

        is LibraryRoute.SongGroupDetail -> {
            val tracks = remember(library, route.kind, route.key) {
                library.tracks.filter { t ->
                    val raw = when (route.kind) {
                        SongGroupKind.MOOD -> t.mood
                        SongGroupKind.GENRE -> t.genre
                    }
                    splitGenres(raw).any { fold(it) == route.key }
                }
            }
            if (tracks.isEmpty()) {
                EmptyLibraryMessage("No songs found")
            } else {
                SongGroupDetailView(
                    title = route.title,
                    tracks = tracks,
                    coverCache = coverCache,
                    onPlayFrom = { idx -> onPlayTracks(tracks, idx) },
                    onShuffle = { onPlayTracks(Playing.shuffled(tracks), 0) },
                )
            }
        }
    }
}

@Composable
private fun LibraryHomeView(
    library: Library,
    coverCache: CoverArtCache,
    tab: LibraryTab,
    onSelectTab: (LibraryTab) -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    onOpenGenre: (BroadGenreGroup) -> Unit,
    onOpenDecade: (AlbumGroup) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryTab.entries.forEach { t ->
                FilterPill(
                    label = t.label,
                    selected = t == tab,
                    onClick = { onSelectTab(t) },
                )
            }
            Spacer(Modifier.weight(1f))
            val countText = when (tab) {
                LibraryTab.ALBUMS -> "${library.albums.size} albums"
                LibraryTab.ARTISTS -> "${library.artists.size} artists"
                LibraryTab.GENRES -> "${library.broadGenres.size} genres"
                LibraryTab.DECADES -> "${library.decades.size} decades"
            }
            Text(text = countText, color = TvColors.dim, fontSize = 16.sp)
        }

        Spacer(Modifier.height(16.dp))

        when (tab) {
            LibraryTab.ALBUMS -> AlbumGrid(
                albums = library.albums,
                coverCache = coverCache,
                onOpenAlbum = onOpenAlbum,
            )

            LibraryTab.ARTISTS -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(library.artists, key = { it.id }) { artist ->
                    val albumCount = artist.albums.size
                    val songCount = artist.tracks.size
                    val sub = buildString {
                        if (albumCount > 0) append("$albumCount ${if (albumCount == 1) "album" else "albums"}")
                        if (albumCount > 0 && songCount > 0) append(" · ")
                        append("$songCount ${if (songCount == 1) "song" else "songs"}")
                    }
                    GroupCard(
                        title = artist.name,
                        subtitle = sub,
                        onClick = { onOpenArtist(artist) },
                    )
                }
            }

            LibraryTab.GENRES -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(library.broadGenres, key = { it.id }) { genre ->
                    val sub = "${genre.albums.size} ${if (genre.albums.size == 1) "album" else "albums"}" +
                        if (genre.subgenres.isNotEmpty()) " · ${genre.subgenres.size} subgenres" else ""
                    GroupCard(
                        title = genre.name,
                        subtitle = sub,
                        onClick = { onOpenGenre(genre) },
                    )
                }
            }

            LibraryTab.DECADES -> LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(library.decades, key = { it.id }) { decade ->
                    GroupCard(
                        title = decade.name,
                        subtitle = "${decade.albums.size} ${if (decade.albums.size == 1) "album" else "albums"}",
                        onClick = { onOpenDecade(decade) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumGrid(
    albums: List<Album>,
    coverCache: CoverArtCache,
    onOpenAlbum: (Album) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (albums.isEmpty()) {
        EmptyLibraryMessage("No albums")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(bottom = 28.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.id }) { album ->
            AlbumTile(
                album = album,
                coverCache = coverCache,
                onClick = { onOpenAlbum(album) },
            )
        }
    }
}

@Composable
private fun AlbumTile(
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
            .fillMaxWidth()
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            CoverBox(
                cache = coverCache,
                coverId = coverId,
                size = 300,
                modifier = Modifier.fillMaxSize(),
            )
            if (album.cdRip) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(TvColors.gold)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = "CD",
                        color = TvColors.navy,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = album.title,
            color = if (focused) TvColors.gold else TvColors.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val meta = listOfNotNull(
            album.artist.takeIf { it.isNotBlank() },
            album.year.takeIf { it > 0 }?.toString(),
        ).joinToString(" · ")
        Text(
            text = meta,
            color = TvColors.dim,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GroupCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) TvColors.gold else TvColors.navyLight)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(
            text = title,
            color = if (focused) TvColors.navy else TvColors.text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    val bg = when {
        focused -> TvColors.gold
        selected -> TvColors.navyLight
        else -> Color.Transparent
    }
    val textColor = when {
        focused -> TvColors.navy
        selected -> TvColors.gold
        else -> TvColors.dim
    }
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(
                width = 2.dp,
                color = if (selected && !focused) TvColors.gold else Color.Transparent,
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 16.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun AlbumDetailView(
    album: Album,
    coverCache: CoverArtCache,
    onPlayFrom: (Int) -> Unit,
    onShuffle: () -> Unit,
    onOpenArtist: () -> Unit,
) {
    val coverId = remember(album.id) {
        album.tracks.firstOrNull { it.serverCoverArt.isNotBlank() }?.serverCoverArt.orEmpty()
    }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(album.id) {
        runCatching { playFocus.requestFocus() }
    }

    val multiDisc = album.discCount > 1
    val totalMin = (album.durationMs / 60_000L).toInt()
    val meta = listOfNotNull(
        album.year.takeIf { it > 0 }?.toString(),
        "${album.tracks.size} ${if (album.tracks.size == 1) "song" else "songs"}",
        if (totalMin > 0) "$totalMin min" else null,
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp),
    ) {
        // Left: Album cover, metadata, Play / Shuffle
        Column(
            modifier = Modifier
                .width(300.dp)
                .fillMaxHeight()
                .padding(end = 28.dp),
        ) {
            CoverBox(
                cache = coverCache,
                coverId = coverId,
                size = 600,
                modifier = Modifier.size(170.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = album.title,
                color = TvColors.text,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            var artistFocused by remember { mutableStateOf(false) }
            Text(
                text = album.artist,
                color = if (artistFocused) TvColors.navy else TvColors.gold,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (artistFocused) TvColors.gold else Color.Transparent)
                    .onFocusChanged { artistFocused = it.isFocused }
                    .clickable(onClick = onOpenArtist)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = meta, color = TvColors.dim, fontSize = 15.sp)
                if (album.cdRip) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(TvColors.gold)
                            .padding(horizontal = 7.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "CD rip",
                            color = TvColors.navy,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(
                    label = "Play",
                    onClick = { onPlayFrom(0) },
                    minWidth = 110.dp,
                    modifier = Modifier.focusRequester(playFocus),
                )
                TvButton(
                    label = "Shuffle",
                    onClick = onShuffle,
                    minWidth = 120.dp,
                )
            }
        }

        // Right: Track list
        LazyColumn(
            contentPadding = PaddingValues(bottom = 28.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            itemsIndexed(album.tracks, key = { idx, t -> "${t.id}:$idx" }) { idx, track ->
                val showDiscHeader = multiDisc && (idx == 0 || album.tracks[idx - 1].discNumber != track.discNumber)
                if (showDiscHeader) {
                    Text(
                        text = "Disc ${track.discNumber}",
                        color = TvColors.gold,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = if (idx == 0) 0.dp else 14.dp, bottom = 6.dp, start = 12.dp),
                    )
                }
                TrackRow(
                    track = track,
                    number = if (track.trackNumber > 0) track.trackNumber else idx + 1,
                    showArtist = !track.artist.equals(album.artist, ignoreCase = true) && track.artist.isNotBlank(),
                    onClick = { onPlayFrom(idx) },
                )
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: Track,
    number: Int,
    showArtist: Boolean,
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
        Text(
            text = number.toString(),
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 16.sp,
            modifier = Modifier.width(36.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (focused) TvColors.navy else TvColors.text,
                fontSize = 18.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showArtist) {
                Text(
                    text = track.artist,
                    color = if (focused) TvColors.navy else TvColors.dim,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = Playing.formatTime(track.durationMs),
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 16.sp,
        )
    }
}

@Composable
private fun ArtistDetailView(
    artist: Artist,
    coverCache: CoverArtCache,
    onOpenAlbum: (Album) -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onPlayLoose: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    color = TvColors.gold,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${artist.albums.size} albums · ${artist.tracks.size} songs",
                    color = TvColors.dim,
                    fontSize = 16.sp,
                )
            }
            TvButton(label = "Play all", onClick = onPlayAll, minWidth = 130.dp)
            TvButton(label = "Shuffle", onClick = onShuffle, minWidth = 130.dp)
        }
        Spacer(Modifier.height(16.dp))
        if (artist.albums.isNotEmpty()) {
            AlbumGrid(
                albums = artist.albums,
                coverCache = coverCache,
                onOpenAlbum = onOpenAlbum,
                modifier = Modifier.weight(1f),
            )
        } else if (artist.looseTracks.isNotEmpty()) {
            LazyColumn(modifier = Modifier.weight(1f)) {
                itemsIndexed(artist.looseTracks, key = { idx, t -> "${t.id}:$idx" }) { idx, track ->
                    TrackRow(track = track, number = idx + 1, showArtist = false, onClick = { onPlayLoose(idx) })
                }
            }
        }
    }
}

@Composable
private fun GenreDetailView(
    genre: BroadGenreGroup,
    coverCache: CoverArtCache,
    onOpenAlbum: (Album) -> Unit,
    onPlayAll: (List<Album>) -> Unit,
    onShuffle: (List<Album>) -> Unit,
) {
    var selectedSubId by remember(genre.id) { mutableStateOf<String?>(null) }
    val activeAlbums = remember(genre.id, selectedSubId) {
        selectedSubId?.let { id -> genre.subgenres.firstOrNull { it.id == id }?.albums } ?: genre.albums
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = genre.name,
                    color = TvColors.gold,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${activeAlbums.size} ${if (activeAlbums.size == 1) "album" else "albums"}",
                    color = TvColors.dim,
                    fontSize = 16.sp,
                )
            }
            TvButton(label = "Play all", onClick = { onPlayAll(activeAlbums) }, minWidth = 130.dp)
            TvButton(label = "Shuffle", onClick = { onShuffle(activeAlbums) }, minWidth = 130.dp)
        }

        if (genre.subgenres.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "all") {
                    FilterPill(
                        label = "All (${genre.albums.size})",
                        selected = selectedSubId == null,
                        onClick = { selectedSubId = null },
                    )
                }
                items(genre.subgenres, key = { it.id }) { sub ->
                    FilterPill(
                        label = "${sub.name} (${sub.albums.size})",
                        selected = selectedSubId == sub.id,
                        onClick = { selectedSubId = sub.id },
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        AlbumGrid(
            albums = activeAlbums,
            coverCache = coverCache,
            onOpenAlbum = onOpenAlbum,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AlbumGroupDetailView(
    title: String,
    albums: List<Album>,
    coverCache: CoverArtCache,
    onOpenAlbum: (Album) -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = TvColors.gold,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${albums.size} ${if (albums.size == 1) "album" else "albums"}",
                    color = TvColors.dim,
                    fontSize = 16.sp,
                )
            }
            TvButton(label = "Play all", onClick = onPlayAll, minWidth = 130.dp)
            TvButton(label = "Shuffle", onClick = onShuffle, minWidth = 130.dp)
        }
        Spacer(Modifier.height(16.dp))
        AlbumGrid(
            albums = albums,
            coverCache = coverCache,
            onOpenAlbum = onOpenAlbum,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SongGroupDetailView(
    title: String,
    tracks: List<Track>,
    coverCache: CoverArtCache,
    onPlayFrom: (Int) -> Unit,
    onShuffle: () -> Unit,
) {
    val shuffleFocus = remember { FocusRequester() }
    LaunchedEffect(title) {
        runCatching { shuffleFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 20.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = TvColors.gold,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
                    color = TvColors.dim,
                    fontSize = 15.sp,
                )
            }
            TvButton(
                label = "Shuffle",
                onClick = onShuffle,
                minWidth = 130.dp,
                modifier = Modifier.focusRequester(shuffleFocus),
            )
            TvButton(
                label = "Play all",
                onClick = { onPlayFrom(0) },
                minWidth = 130.dp,
            )
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(tracks, key = { idx, t -> "$idx-${t.id}" }) { idx, track ->
                var focused by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(8.dp)
                val sub = listOfNotNull(
                    track.artist.takeIf { it.isNotBlank() },
                    track.album.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (focused) TvColors.navyLight else Color.Transparent)
                        .border(
                            width = if (focused) 2.dp else 0.dp,
                            color = if (focused) TvColors.gold else Color.Transparent,
                            shape = shape,
                        )
                        .onFocusChanged { focused = it.isFocused }
                        .clickable { onPlayFrom(idx) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    CoverBox(
                        cache = coverCache,
                        coverId = track.serverCoverArt,
                        size = 160,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = if (focused) TvColors.gold else TvColors.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (sub.isNotBlank()) {
                            Text(
                                text = sub,
                                color = TvColors.dim,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = Playing.formatTime(track.durationMs),
                        color = TvColors.dim,
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryMessage(text: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize(),
    ) {
        Text(text = text, color = TvColors.dim, fontSize = 20.sp)
    }
}
