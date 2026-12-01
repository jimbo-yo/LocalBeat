package com.jimboyo.localbeat.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.tv.core.Playing
import com.jimboyo.localbeat.tv.core.TvPlaylist

@Composable
fun PlaylistsPage(
    playlists: List<TvPlaylist>,
    library: Library,
    coverCache: CoverArtCache,
    selectedPlaylistId: String?,
    refreshing: Boolean,
    onSelectPlaylist: (String) -> Unit,
    onRefresh: () -> Unit,
    onPlayTracks: (tracks: List<Track>, startIndex: Int) -> Unit,
) {
    val selected = selectedPlaylistId?.let { id -> playlists.firstOrNull { it.id == id } }
    if (selected != null) {
        PlaylistDetailView(
            playlist = selected,
            library = library,
            coverCache = coverCache,
            onPlayFrom = { tracks, idx -> onPlayTracks(tracks, idx) },
            onShuffle = { tracks -> onPlayTracks(Playing.shuffled(tracks), 0) },
        )
        return
    }

    val mine = remember(playlists) { playlists.filter { !it.readOnly } }
    val shared = remember(playlists) { playlists.filter { it.readOnly } }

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
                    text = "Playlists",
                    color = TvColors.gold,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${playlists.size} ${if (playlists.size == 1) "playlist" else "playlists"} on the music server",
                    color = TvColors.dim,
                    fontSize = 16.sp,
                )
            }
            TvButton(
                label = if (refreshing) "Refreshing…" else "Refresh",
                onClick = { if (!refreshing) onRefresh() },
                minWidth = 140.dp,
            )
        }

        Spacer(Modifier.height(18.dp))

        if (playlists.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize(),
            ) {
                Text(
                    text = "No playlists on the music server yet",
                    color = TvColors.dim,
                    fontSize = 20.sp,
                )
            }
            return
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (mine.isNotEmpty()) {
                if (shared.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "hdr-mine") {
                        SectionHeading("Yours")
                    }
                }
                items(mine, key = { it.id }) { pl ->
                    PlaylistCard(
                        playlist = pl,
                        library = library,
                        coverCache = coverCache,
                        onClick = { onSelectPlaylist(pl.id) },
                    )
                }
            }
            if (shared.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "hdr-shared") {
                    SectionHeading("Shared with you")
                }
                items(shared, key = { it.id }) { pl ->
                    PlaylistCard(
                        playlist = pl,
                        library = library,
                        coverCache = coverCache,
                        onClick = { onSelectPlaylist(pl.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        color = TvColors.gold,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun PlaylistCard(
    playlist: TvPlaylist,
    library: Library,
    coverCache: CoverArtCache,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val resolved = remember(playlist.id, playlist.trackIds) {
        playlist.trackIds.mapNotNull { library.track(it) }
    }
    val coverId = remember(playlist.id, resolved) {
        resolved.firstOrNull { it.serverCoverArt.isNotBlank() }?.serverCoverArt.orEmpty()
    }
    val shape = RoundedCornerShape(10.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused) TvColors.gold else TvColors.navyLight)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        CoverBox(
            cache = coverCache,
            coverId = coverId,
            size = 200,
            modifier = Modifier.size(60.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = if (focused) TvColors.navy else TvColors.text,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = buildString {
                append("${resolved.size} ${if (resolved.size == 1) "song" else "songs"}")
                if (playlist.readOnly && playlist.owner.isNotBlank()) {
                    append(" · ${playlist.owner}")
                }
            }
            Text(
                text = sub,
                color = if (focused) TvColors.navy else TvColors.dim,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlaylistDetailView(
    playlist: TvPlaylist,
    library: Library,
    coverCache: CoverArtCache,
    onPlayFrom: (List<Track>, Int) -> Unit,
    onShuffle: (List<Track>) -> Unit,
) {
    val tracks = remember(playlist.id, playlist.trackIds) {
        playlist.trackIds.mapNotNull { library.track(it) }
    }
    val coverId = remember(playlist.id, tracks) {
        tracks.firstOrNull { it.serverCoverArt.isNotBlank() }?.serverCoverArt.orEmpty()
    }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(playlist.id) {
        runCatching { playFocus.requestFocus() }
    }

    val totalMin = (tracks.sumOf { it.durationMs } / 60_000L).toInt()
    val meta = listOfNotNull(
        "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
        if (totalMin > 0) "$totalMin min" else null,
        if (playlist.readOnly && playlist.owner.isNotBlank()) "by ${playlist.owner}" else null,
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp),
    ) {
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
                text = playlist.name,
                color = TvColors.text,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(text = meta, color = TvColors.dim, fontSize = 15.sp)
            if (playlist.comment.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = playlist.comment,
                    color = TvColors.dim,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(
                    label = "Play",
                    onClick = { if (tracks.isNotEmpty()) onPlayFrom(tracks, 0) },
                    minWidth = 112.dp,
                    modifier = Modifier.focusRequester(playFocus),
                )
                TvButton(
                    label = "Shuffle",
                    onClick = { if (tracks.isNotEmpty()) onShuffle(tracks) },
                    minWidth = 124.dp,
                )
            }
        }

        if (tracks.isEmpty()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                Text(text = "This playlist is empty", color = TvColors.dim, fontSize = 20.sp)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 28.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                itemsIndexed(tracks, key = { idx, t -> "${t.id}:$idx" }) { idx, track ->
                    PlaylistTrackRow(
                        track = track,
                        number = idx + 1,
                        onClick = { onPlayFrom(tracks, idx) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistTrackRow(
    track: Track,
    number: Int,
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
            fontSize = 15.sp,
            modifier = Modifier.width(36.dp),
        )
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
