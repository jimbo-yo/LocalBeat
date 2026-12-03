package com.jimboyo.localbeat.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.tv.R
import com.jimboyo.localbeat.tv.core.Playing
import com.jimboyo.localbeat.tv.player.PlaybackStatus
import com.jimboyo.localbeat.tv.player.PlayerState
import com.jimboyo.localbeat.tv.player.SurroundMode

enum class EntryPoint(val label: String) {
    EXPLORE("Explore"),
    LIBRARY("Library"),
    PLAYLISTS("Playlists"),
    SEARCH("Search"),
}

@Composable
fun CoverBox(
    cache: CoverArtCache,
    coverId: String,
    modifier: Modifier = Modifier,
    size: Int = 600,
) {
    val bmp = rememberCoverBitmap(cache, coverId, size)
    val shape = RoundedCornerShape(8.dp)
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(shape),
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(TvColors.navyDark),
        )
    }
}

@Composable
fun PlayerStrip(
    state: PlayerState,
    coverCache: CoverArtCache,
    onOpenNowPlaying: () -> Unit,
    onPlayPause: () -> Unit,
) {
    val song = state.currentTrack
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(Color(0xE60B1017)),
    ) {
        if (song == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0x28FFFFFF)),
            )
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
            ) {
                Text(
                    text = "Nothing playing",
                    color = TvColors.dim,
                    fontSize = 14.sp,
                )
            }
        } else {
            val progress = if (song.durationMs > 0) (state.positionMs.toFloat() / song.durationMs).coerceIn(0f, 1f) else 0f
            val playLabel = when (state.status) {
                PlaybackStatus.PLAYING -> "Pause"
                PlaybackStatus.LOADING -> "Loading…"
                else -> "Play"
            }
            // Thin progress bar along the top edge of the bottom Now Playing bar.
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0x33FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(TvColors.gold),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 3.dp, start = 28.dp, end = 28.dp),
            ) {
                var songFocused by remember { mutableStateOf(false) }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .border(
                            width = 2.dp,
                            color = if (songFocused) TvColors.gold else Color.Transparent,
                            shape = RoundedCornerShape(8.dp),
                        )
                        .onFocusChanged { songFocused = it.isFocused }
                        .clickable(onClick = onOpenNowPlaying)
                        .padding(4.dp),
                ) {
                    CoverBox(
                        cache = coverCache,
                        coverId = song.serverCoverArt,
                        modifier = Modifier.size(42.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            color = TvColors.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song.artist,
                            color = TvColors.dim,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                TvButton(label = playLabel, onClick = onPlayPause, minWidth = 104.dp)
            }
        }
    }
}

@Composable
fun BlurredBackdrop(
    cache: CoverArtCache,
    coverId: String,
    modifier: Modifier = Modifier,
) {
    val blurred = rememberBlurredCoverBitmap(cache, coverId)
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TvColors.navy),
    ) {
        Crossfade(
            targetState = blurred,
            animationSpec = tween(durationMillis = 450),
            label = "backdrop",
            modifier = Modifier.fillMaxSize(),
        ) { bmp ->
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.55f),
                )
            }
        }
        // Dark vertical scrim so white/gold text stays crisp on any album cover.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x880B1017),
                            Color(0xAA0B1017),
                            Color(0xDD0B1017),
                        ),
                    ),
                ),
        )
    }
}

@Composable
fun TopNavBar(
    current: EntryPoint,
    onSelect: (EntryPoint) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xE00B1017)),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .padding(horizontal = 24.dp),
        ) {
            EntryPoint.entries.forEach { entry ->
                var focused by remember { mutableStateOf(false) }
                val selected = entry == current
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(
                            when {
                                focused -> TvColors.gold
                                selected -> Color(0x28F2B33D)
                                else -> Color.Transparent
                            },
                        )
                        .onFocusChanged { focused = it.isFocused }
                        .clickable { onSelect(entry) }
                        .padding(horizontal = 18.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = entry.label,
                        color = when {
                            focused -> TvColors.navy
                            selected -> TvColors.gold
                            else -> TvColors.text
                        },
                        fontSize = 15.sp,
                        fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0x28FFFFFF)),
        )
    }
}

@Composable
fun LoadingScreen(message: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.navy),
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_launcher),
            contentDescription = "LocalBeat",
            modifier = Modifier
                .size(144.dp)
                .clip(RoundedCornerShape(28.dp)),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "LocalBeat",
            color = TvColors.text,
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(20.dp))
        LinearProgressIndicator(
            color = TvColors.gold,
            trackColor = TvColors.navyLight,
            modifier = Modifier
                .width(260.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = message,
            color = TvColors.dim,
            fontSize = 18.sp,
        )
    }
}

@Composable
fun NotYetPage(name: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize(),
    ) {
        Text(
            text = "$name — coming soon",
            color = TvColors.dim,
            fontSize = 24.sp,
        )
    }
}

@Composable
fun NowPlayingScreen(
    state: PlayerState,
    surround: SurroundMode,
    coverCache: CoverArtCache,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onJump: (Int) -> Unit,
    onRandomAlbum: () -> Unit,
    onCycleSurround: () -> Unit,
    onOpenVisualizer: () -> Unit,
) {
    val song = state.currentTrack
    if (song == null) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(TvColors.navy),
        ) {
            Text(text = "Nothing playing", color = TvColors.text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(20.dp))
            TvButton(label = "Random album", onClick = onRandomAlbum, minWidth = 200.dp)
        }
        return
    }

    val listState = rememberLazyListState()
    LaunchedEffect(state.index, state.queue.size) {
        if (state.queue.isNotEmpty()) {
            val target = (state.index - 2).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { playFocus.requestFocus() }
    }

    val progress = if (song.durationMs > 0) (state.positionMs.toFloat() / song.durationMs).coerceIn(0f, 1f) else 0f
    val playLabel = when (state.status) {
        PlaybackStatus.PLAYING -> "Pause"
        PlaybackStatus.LOADING -> "Loading…"
        else -> "Play"
    }
    val albumLine = listOfNotNull(
        song.album.takeIf { it.isNotBlank() },
        song.year.takeIf { it > 0 }?.toString(),
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
    ) {
        // Left: Now Playing
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .weight(3f)
                .fillMaxHeight()
                .padding(end = 32.dp),
        ) {
            CoverBox(
                cache = coverCache,
                coverId = song.serverCoverArt,
                modifier = Modifier.size(188.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = song.title,
                color = TvColors.text,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = song.artist,
                color = TvColors.text,
                fontSize = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = albumLine,
                    color = TvColors.dim,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (song.cdRip) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(TvColors.gold)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "CD rip",
                            color = TvColors.navy,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // Progress bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(TvColors.navyLight),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(TvColors.gold),
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = Playing.formatTime(state.positionMs), color = TvColors.dim, fontSize = 14.sp)
                Text(text = Playing.formatTime(song.durationMs), color = TvColors.dim, fontSize = 14.sp)
            }
            if (state.status == PlaybackStatus.ERROR && !state.error.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(text = state.error, color = TvColors.error, fontSize = 15.sp, maxLines = 2)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TvButton(label = "Previous", onClick = onPrevious, minWidth = 116.dp)
                TvButton(
                    label = playLabel,
                    onClick = onPlayPause,
                    minWidth = 150.dp,
                    modifier = Modifier.focusRequester(playFocus),
                )
                TvButton(label = "Next", onClick = onNext, minWidth = 116.dp)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvButton(
                    label = "Visualizer",
                    onClick = onOpenVisualizer,
                    minWidth = 148.dp,
                )
                TvButton(
                    label = surround.label,
                    onClick = onCycleSurround,
                    minWidth = 190.dp,
                )
                if (surround != SurroundMode.OFF) {
                    Text(
                        text = "DPL II",
                        color = TvColors.gold,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Divider
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(TvColors.navyLight),
        )

        // Right: Queue
        Column(
            modifier = Modifier
                .weight(2f)
                .fillMaxHeight()
                .padding(start = 28.dp),
        ) {
            Text(
                text = "Queue",
                color = TvColors.gold,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = Playing.queueSummary(state.queue, state.index, state.positionMs),
                color = TvColors.dim,
                fontSize = 15.sp,
            )
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(
                    items = state.queue,
                    key = { idx, t -> "${t.id}:$idx" },
                ) { idx, track ->
                    QueueRow(
                        track = track,
                        number = idx + 1,
                        playing = idx == state.index,
                        onClick = { onJump(idx) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueRow(
    track: Track,
    number: Int,
    playing: Boolean,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> TvColors.gold
        playing -> TvColors.navyLight
        else -> Color.Transparent
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = number.toString(),
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 15.sp,
            modifier = Modifier.width(34.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = when {
                    focused -> TvColors.navy
                    playing -> TvColors.gold
                    else -> TvColors.text
                },
                fontSize = 17.sp,
                fontWeight = if (playing || focused) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                color = if (focused) TvColors.navy else TvColors.dim,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = Playing.formatTime(track.durationMs),
            color = if (focused) TvColors.navy else TvColors.dim,
            fontSize = 15.sp,
        )
    }
}

@Composable
fun SetupScreen(
    initialServer: String,
    initialUser: String,
    initialSecret: String,
    initialDevLoginUrl: String,
    error: String?,
    busy: Boolean,
    onConnect: (server: String, user: String, secret: String) -> Unit,
    onLoadDevLogin: (server: String, devLoginUrl: String) -> Unit,
) {
    var server by remember(initialServer) { mutableStateOf(initialServer) }
    var user by remember(initialUser) { mutableStateOf(initialUser) }
    var secret by remember(initialSecret) { mutableStateOf(initialSecret) }
    var devUrl by remember(initialDevLoginUrl) { mutableStateOf(initialDevLoginUrl) }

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
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(TvColors.navy)
            .padding(horizontal = 80.dp, vertical = 36.dp),
    ) {
        Text(
            text = "Connect to LocalBeat Server",
            color = TvColors.gold,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Home network only — streams original FLAC/MP3/AAC files directly.",
            color = TvColors.dim,
            fontSize = 16.sp,
        )
        Spacer(Modifier.height(20.dp))

        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text("Music server (LAN address)") },
            singleLine = true,
            colors = fieldColors,
            modifier = Modifier.fillMaxWidth(0.75f),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth(0.75f),
        ) {
            OutlinedTextField(
                value = user,
                onValueChange = { user = it },
                label = { Text("Device login") },
                singleLine = true,
                colors = fieldColors,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = secret,
                onValueChange = { secret = it },
                label = { Text("Secret") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                colors = fieldColors,
                modifier = Modifier.weight(1f),
            )
        }

        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(text = error, color = TvColors.error, fontSize = 16.sp)
        }

        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvButton(
                label = if (busy) "Connecting…" else "Connect",
                onClick = { if (!busy) onConnect(server, user, secret) },
                minWidth = 170.dp,
            )
            TvButton(
                label = "Load dev login",
                onClick = { if (!busy) onLoadDevLogin(server, devUrl) },
                minWidth = 180.dp,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Dev login URL: $devUrl",
            color = TvColors.dim,
            fontSize = 13.sp,
        )
    }
}
