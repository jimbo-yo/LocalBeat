package com.jimboyo.localbeat.tv.core

import com.jimboyo.localbeat.library.Album
import com.jimboyo.localbeat.library.Artist
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.SortKey
import com.jimboyo.localbeat.library.Track
import java.text.Normalizer
import java.util.Locale

/**
 * Precomputed search index so typing on low-power TV hardware searches thousands
 * of songs in a few milliseconds without re-running Unicode normalization or
 * regexes per keystroke.
 */
class TvSearchIndex(library: Library) {
    private class Entry<T>(
        val item: T,
        val primary: String,
        val combined: String,
        val sortKey: String,
    )

    private val artists: List<Entry<Artist>> = library.artists.map { a ->
        val p = TvSearch.key(a.name)
        Entry(a, p, p, SortKey.of(a.name))
    }

    private val albums: List<Entry<Album>> = library.albums.map { a ->
        val p = TvSearch.key(a.title)
        val extra = buildString {
            append(a.artist)
            if (a.year > 0) append(' ').append(a.year).append(' ').append(a.decadeLabel)
            a.genres.forEach { append(' ').append(it) }
        }
        val combined = if (extra.isEmpty()) p else "$p ${TvSearch.key(extra)}"
        Entry(a, p, combined, SortKey.of(a.title))
    }

    private val tracks: List<Entry<Track>> = library.tracks.map { t ->
        val p = TvSearch.key(t.title)
        val combined = "$p ${TvSearch.key("${t.artist} ${t.album}")}"
        Entry(t, p, combined, SortKey.of(t.title))
    }

    fun search(
        query: String,
        playlists: List<TvPlaylist> = emptyList(),
        limit: Int = 40,
    ): TvSearch.Results {
        val q = TvSearch.key(query)
        if (q.isEmpty()) return TvSearch.Results()
        val words = q.split(' ')
        val plEntries = playlists.map { pl ->
            val p = TvSearch.key(pl.name)
            val c = if (pl.comment.isBlank()) p else "$p ${TvSearch.key(pl.comment)}"
            Entry(pl, p, c, SortKey.of(pl.name))
        }
        return TvSearch.Results(
            artists = match(artists, q, words, limit),
            albums = match(albums, q, words, limit),
            playlists = match(plEntries, q, words, limit),
            tracks = match(tracks, q, words, limit),
        )
    }

    private fun <T> match(entries: List<Entry<T>>, q: String, words: List<String>, limit: Int): List<T> {
        val hits = ArrayList<Pair<Int, Entry<T>>>()
        for (e in entries) {
            if (!words.all { e.combined.contains(it) }) continue
            val rank = when {
                e.primary == q -> 0
                e.primary.startsWith(q) -> 1
                e.primary.contains(q) -> 2
                else -> 3
            }
            hits += rank to e
        }
        hits.sortWith(compareBy<Pair<Int, Entry<T>>>({ it.first }, { it.second.sortKey }))
        return hits.take(limit).map { it.second.item }
    }
}

/**
 * Accent-, case-, quote-, and punctuation-insensitive multi-word search over
 * the TV's library and server playlists. Prefix matches rank first.
 */
object TvSearch {
    data class Results(
        val artists: List<Artist> = emptyList(),
        val albums: List<Album> = emptyList(),
        val playlists: List<TvPlaylist> = emptyList(),
        val tracks: List<Track> = emptyList(),
    ) {
        val isEmpty: Boolean
            get() = artists.isEmpty() && albums.isEmpty() && playlists.isEmpty() && tracks.isEmpty()
    }

    fun run(
        query: String,
        library: Library,
        playlists: List<TvPlaylist> = emptyList(),
        limit: Int = 40,
    ): Results = TvSearchIndex(library).search(query, playlists, limit)

    private val NON_ALNUM = Regex("[^a-z0-9]+")

    fun key(s: String): String {
        val norm = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(norm.length)
        for (ch in norm) {
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) {
                sb.append(ch)
            }
        }
        return sb.toString()
            .lowercase(Locale.ROOT)
            .replace(NON_ALNUM, " ")
            .trim()
    }
}
