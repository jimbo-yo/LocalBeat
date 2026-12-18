package com.jimboyo.localbeat.ui

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.server.MusicServer
import com.jimboyo.localbeat.tags.Lyrics
import com.jimboyo.localbeat.tags.LyricsReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.FileInputStream

/** The big cover's faces on Now Playing. */
enum class CoverFace { Cover, Details, Lyrics }

/** Lyrics being read, or what was found (null lyrics: none). */
private class LyricsLoad(val trackId: String, val lyrics: Lyrics?, val done: Boolean)

/**
 * The cover's lyrics face: the cover dimmed behind the words. Synced lyrics follow the song, the
 * line being sung bright and kept a third of the way down; tap a line to play from there. Plain
 * lyrics scroll. Lyrics come from the song's file (LYRICS tag), or for a server song from its
 * Kept file or the music server.
 */
@Composable
internal fun CoverLyrics(ui: Ui, track: Track, album: Album?, modifier: Modifier) {
    val context = LocalContext.current
    val server = ui.app.server
    val load by produceState(LyricsLoad(track.id, null, done = false), track.id) {
        value = LyricsLoad(track.id, null, done = false)
        val found = withContext(Dispatchers.IO) { runCatching { lyricsFor(context, server, track) }.getOrNull() }
        value = LyricsLoad(track.id, found, done = true)
    }
    Box(modifier) {
        AlbumArt(album, Modifier.fillMaxSize(), maxPx = 1200, cornerRadius = 14.dp)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.74f)))
        val lyrics = load.lyrics
        when {
            !load.done || load.trackId != track.id -> Unit
            lyrics == null -> NoLyrics(track, server)
            lyrics.synced -> SyncedLyrics(ui, lyrics)
            else -> PlainLyrics(lyrics)
        }
    }
}

/** Blocking: call off the main thread. */
private fun lyricsFor(context: Context, server: MusicServer?, track: Track): Lyrics? {
    if (track.onServer) return server?.lyrics(track)
    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, track.mediaStoreId)
    return context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
        FileInputStream(pfd.fileDescriptor).channel.use(LyricsReader::fromOgg)
    }
}

private val lineStyle @Composable get() = MaterialTheme.typography.titleMedium

@Composable
private fun NoLyrics(track: Track, server: MusicServer?) {
    val connected = server?.connected?.collectAsStateWithLifecycle()?.value ?: false
    Column(
        Modifier.fillMaxSize().padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No lyrics for this song", style = MaterialTheme.typography.titleMedium, color = Color.White, textAlign = TextAlign.Center)
        val why = if (track.onServer && !connected) "The music server can't be reached right now."
        else "LocalBeat Studio's Find lyrics adds them to the music."
        Text(why, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center)
    }
}

@Composable
private fun PlainLyrics(lyrics: Lyrics) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp)) {
        itemsIndexed(lyrics.lines) { _, line ->
            Text(line.text.ifEmpty { " " }, Modifier.fillMaxWidth().padding(vertical = 3.dp), style = lineStyle, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

@Composable
private fun SyncedLyrics(ui: Ui, lyrics: Lyrics) {
    val p = ui.player
    // The position, often enough that a line lights up as it's sung.
    var pos by remember { mutableLongStateOf(p.positionMs) }
    LaunchedEffect(p.isPlaying, p.currentTrackId, p.controller, p.positionRevision) {
        pos = p.positionMs
        while (p.isPlaying) { delay(200); pos = p.positionMs }
    }
    val current = lyrics.currentLine(pos)
    val list = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Half a face of padding above the first line; scrolled on by a sixth more, the line
        // being sung sits a third of the way down.
        val sixth = with(LocalDensity.current) { (maxHeight / 6).roundToPx() }
        // Follows the song, unless the list is being scrolled by hand.
        LaunchedEffect(current, sixth) {
            if (!list.isScrollInProgress) list.animateScrollToItem(current.coerceAtLeast(0), sixth)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = maxHeight / 2),
        ) {
            itemsIndexed(lyrics.lines) { i, line ->
                val now = i == current
                Text(
                    line.text.ifEmpty { "♪" },
                    Modifier.fillMaxWidth()
                        .clickable(role = Role.Button, onClickLabel = "Play from here") { line.startMs?.let(p::seekTo) }
                        .padding(vertical = 5.dp),
                    style = lineStyle,
                    fontWeight = if (now) FontWeight.Bold else FontWeight.Normal,
                    color = when {
                        now -> Color.White
                        i < current -> Color.White.copy(alpha = 0.45f)
                        else -> Color.White.copy(alpha = 0.62f)
                    },
                )
            }
        }
    }
}
