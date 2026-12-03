package com.jimboyo.localbeat.tv.core

import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.library.shortHash
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

data class TvPlaylist(
    val id: String,
    val name: String,
    val owner: String,
    val readOnly: Boolean,
    val comment: String,
    val trackIds: List<String>,
)

/**
 * OpenSubsonic client for the TV app.
 *
 * Rules:
 * - Home LAN only ([LanAddress.requirePrivate]).
 * - Original files only: `stream?id=ID` (no `format=opus`, no re-encoding).
 * - DRM `.m4p` files are skipped; FLAC files are marked `cdRip = true`.
 * - API 25 (Fire OS 6) safe: no `java.time` calls.
 */
class TvSubsonic(
    server: String,
    val username: String,
    private val password: String,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    val base: String = LanAddress.requirePrivate(server)
    val serverKey: String = "$base|$username"

    class SubsonicException(val code: Int, message: String) : IOException(message)

    sealed interface IndexResult {
        data object NotModified : IndexResult
        data class Updated(val tracks: List<Track>, val etag: String?) : IndexResult
    }

    fun url(method: String, params: List<Pair<String, String>> = emptyList()): String {
        val salt = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val token = md5Hex(password + salt)
        val all = params + listOf(
            "u" to username,
            "t" to token,
            "s" to salt,
            "v" to API_VERSION,
            "c" to CLIENT,
            "f" to "json",
        )
        return "$base/rest/$method?" + all.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
    }

    /** Original file as-is (`format=raw`), or lossless `format=wav` for FLAC on API < 27 (Fire OS 6). */
    fun streamUrl(songId: String, format: String = "raw"): String =
        url("stream", listOf("id" to songId, "format" to format))

    fun streamUrl(track: Track, preferWavForFlac: Boolean): String {
        val isFlac = track.cdRip || track.path.endsWith(".flac", ignoreCase = true)
        val fmt = if (preferWavForFlac && isFlac) "wav" else "raw"
        return streamUrl(track.serverSongId, fmt)
    }

    fun coverUrl(coverArtId: String, size: Int = 600): String =
        url("getCoverArt", listOf("id" to coverArtId, "size" to size.toString()))

    fun call(method: String, params: List<Pair<String, String>> = emptyList()): JSONObject {
        val c = open(URL(url(method, params)))
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 30_000
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)
                ?.use { String(readLimited(it, MAX_JSON_BYTES), Charsets.UTF_8) }
                .orEmpty()
            if (code >= 400 && !body.trimStart().startsWith("{")) {
                throw IOException("HTTP $code from the server")
            }
            return parseResponse(body)
        } finally {
            c.disconnect()
        }
    }

    fun ping() {
        call("ping")
    }

    /**
     * Fetches the pre-built catalogue index in a single HTTP request with ETag
     * support (`304 Not Modified` on warm launches). Falls back automatically to
     * paged `getAlbumList2` + `search3` if the server doesn't have `localbeatIndex`.
     */
    fun fetchIndex(etag: String? = null, onTiming: ((String) -> Unit)? = null): IndexResult {
        val t0 = System.nanoTime()
        val c = open(URL(url("getLocalBeatIndex")))
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 30_000
            if (!etag.isNullOrBlank()) {
                c.setRequestProperty("If-None-Match", etag)
            }
            val code = c.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                onTiming?.invoke("getLocalBeatIndex=304 Not Modified (${(System.nanoTime() - t0) / 1_000_000}ms)")
                return IndexResult.NotModified
            }
            val body = (if (code >= 400) c.errorStream else c.inputStream)
                ?.use { String(readLimited(it, MAX_JSON_BYTES), Charsets.UTF_8) }
                .orEmpty()
            val tHttp = System.nanoTime()
            if (code in 200..299 && body.trimStart().startsWith("{")) {
                val parsed = runCatching { parseResponse(body) }.getOrNull()
                val idx = parsed?.optJSONObject("localbeatIndex")
                if (idx != null) {
                    val out = parseIndexTracks(serverKey, idx)
                    val newEtag = c.getHeaderField("ETag")
                        ?: idx.optString("revision").takeIf { it.isNotBlank() }?.let { "\"$it\"" }
                    val tParse = System.nanoTime()
                    onTiming?.invoke(
                        "getLocalBeatIndex=200 http=${(tHttp - t0) / 1_000_000}ms " +
                            "parse=${(tParse - tHttp) / 1_000_000}ms (${out.size} tracks, ${body.length / 1024}KB)",
                    )
                    return IndexResult.Updated(out, newEtag)
                }
            }
        } catch (_: IOException) {
            // Fall through to legacy paged fetch if the endpoint is unsupported or failed mid-stream.
        } finally {
            c.disconnect()
        }
        return IndexResult.Updated(tracks(onTiming), null)
    }

    /** Fetches the full song library from the server. */
    fun tracks(onTiming: ((String) -> Unit)? = null): List<Track> {
        val t0 = System.nanoTime()
        var albumPages = 0
        val albums = paged("getAlbumList2", "albumList2", "album", listOf("type" to "alphabeticalByName")) { offset ->
            albumPages++
            listOf("size" to PAGE.toString(), "offset" to offset.toString())
        }
        val t1 = System.nanoTime()
        var songPages = 0
        val songs = paged("search3", "searchResult3", "song", listOf("query" to "", "artistCount" to "0", "albumCount" to "0")) { offset ->
            songPages++
            listOf("songCount" to PAGE.toString(), "songOffset" to offset.toString())
        }
        val t2 = System.nanoTime()
        val out = toTracks(serverKey, albums, songs)
        val t3 = System.nanoTime()
        onTiming?.invoke(
            "getAlbumList2=${(t1 - t0) / 1_000_000}ms (${albumPages}p, ${albums.size} albums) | " +
                "search3=${(t2 - t1) / 1_000_000}ms (${songPages}p, ${songs.size} songs) | " +
                "toTracks=${(t3 - t2) / 1_000_000}ms (${out.size} tracks)",
        )
        return out
    }

    /** Fetches all visible server playlists with their song lists (view/play only on TV v1). */
    fun playlists(): List<TvPlaylist> {
        val list = call("getPlaylists").optJSONObject("playlists")?.optJSONArray("playlist") ?: return emptyList()
        val out = ArrayList<TvPlaylist>(list.length())
        for (i in 0 until list.length()) {
            val summary = list.optJSONObject(i) ?: continue
            val id = summary.optString("id").ifEmpty { continue }
            val detail = runCatching { call("getPlaylist", listOf("id" to id)).optJSONObject("playlist") }.getOrNull()
            toPlaylist(serverKey, username, detail ?: summary)?.let { out += it }
        }
        return out
    }

    private fun paged(
        method: String,
        wrapperKey: String,
        itemKey: String,
        baseParams: List<Pair<String, String>>,
        pageParams: (offset: Int) -> List<Pair<String, String>>,
    ): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val seen = HashSet<String>()
        var pages = 0
        while (pages < MAX_PAGES) {
            val r = call(method, baseParams + pageParams(out.size))
            val a = r.optJSONObject(wrapperKey)?.optJSONArray(itemKey) ?: break
            var added = 0
            for (i in 0 until a.length()) {
                val obj = a.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                if (id.isNotEmpty() && seen.add(id)) {
                    out += obj
                    added++
                }
            }
            pages++
            if (a.length() < PAGE || added == 0) break
        }
        return out
    }

    companion object {
        const val API_VERSION = "1.16.1"
        const val CLIENT = "LocalBeatTV"
        private const val PAGE = 500
        private const val MAX_PAGES = 1_000
        private const val MAX_JSON_BYTES = 32 * 1024 * 1024
        private val random = SecureRandom()

        fun trackId(serverKey: String, songId: String): String = "s" + shortHash("$serverKey|$songId")

        private val HEX = charArrayOf('0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f')

        fun md5Hex(s: String): String {
            val d = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            val chars = CharArray(d.size * 2)
            for (i in d.indices) {
                val b = d[i].toInt() and 0xFF
                chars[i * 2] = HEX[b ushr 4]
                chars[i * 2 + 1] = HEX[b and 0x0F]
            }
            return String(chars)
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw IOException("Response too large")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        fun parseResponse(body: String): JSONObject {
            val r = JSONObject(body).optJSONObject("subsonic-response")
                ?: throw IOException("Not a Subsonic server")
            if (r.optString("status") != "ok") {
                val e = r.optJSONObject("error")
                throw SubsonicException(
                    e?.optInt("code") ?: 0,
                    e?.optString("message").orEmpty().ifEmpty { "The server refused" },
                )
            }
            return r
        }

        fun parseIndexTracks(serverKey: String, indexObj: JSONObject): List<Track> {
            val arr = indexObj.optJSONArray("tracks") ?: return emptyList()
            val out = ArrayList<Track>(arr.length())
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val id = s.optString("id").ifEmpty { continue }
                val suffix = s.optString("suffix")
                if (suffix.equals("m4p", ignoreCase = true)) continue
                val path = s.optString("path", id)
                val coverArt = s.optString("coverArt")
                out += Track(
                    id = trackId(serverKey, id),
                    mediaStoreId = -1,
                    path = "server:$path",
                    modified = 0,
                    size = s.optLong("size"),
                    durationMs = s.optLong("durationMs"),
                    dateAdded = s.optLong("dateAdded"),
                    title = s.optString("title").ifBlank { path.substringAfterLast('/').substringBeforeLast('.') },
                    artist = s.optString("artist"),
                    albumArtist = s.optString("albumArtist"),
                    album = s.optString("album"),
                    trackNumber = s.optInt("track"),
                    discNumber = s.optInt("disc", 1).coerceAtLeast(1),
                    discTotal = 1,
                    year = s.optInt("year"),
                    genre = s.optString("genre"),
                    musicBrainzAlbumId = s.optString("mbAlbumId"),
                    hasEmbeddedArt = coverArt.isNotEmpty(),
                    serverSongId = id,
                    serverCoverArt = coverArt,
                    mood = s.optString("mood"),
                    cdRip = if (s.has("cdRip")) s.optBoolean("cdRip") else suffix.equals("flac", ignoreCase = true),
                )
            }
            return out
        }

        fun toTracks(serverKey: String, albums: List<JSONObject>, songs: List<JSONObject>): List<Track> {
            val albumsById = albums.associateBy { it.optString("id") }
            return songs.mapNotNull { s ->
                val id = s.optString("id").ifEmpty { return@mapNotNull null }
                val suffix = s.optString("suffix")
                // Skip DRM-protected .m4p files.
                if (suffix.equals("m4p", ignoreCase = true)) return@mapNotNull null
                val album = albumsById[s.optString("albumId")]
                val genres = s.optJSONArray("genres")
                    ?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name") } }
                    ?.filter { it.isNotBlank() }
                    ?.takeIf { it.isNotEmpty() }
                    ?: listOfNotNull(s.optString("genre").takeIf { it.isNotBlank() })
                val moods = s.optJSONArray("moods")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        a.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
                            ?: a.optString(i).takeIf { it.isNotBlank() }
                    }
                }.orEmpty()
                Track(
                    id = trackId(serverKey, id),
                    mediaStoreId = -1,
                    path = "server:" + s.optString("path", id),
                    modified = 0,
                    size = s.optLong("size"),
                    durationMs = s.optLong("duration") * 1000,
                    dateAdded = isoSeconds(s.optString("created")),
                    title = s.optString("title").ifBlank {
                        s.optString("path").substringAfterLast('/').substringBeforeLast('.')
                    },
                    artist = s.optString("artist"),
                    albumArtist = s.optString("displayAlbumArtist").ifBlank { album?.optString("artist").orEmpty() },
                    album = s.optString("album"),
                    trackNumber = s.optInt("track"),
                    discNumber = s.optInt("discNumber", 1).coerceAtLeast(1),
                    discTotal = 1,
                    year = album?.optJSONObject("originalReleaseDate")?.optInt("year")?.takeIf { it > 0 }
                        ?: s.optInt("year").takeIf { it > 0 }
                        ?: album?.optInt("year")
                        ?: 0,
                    genre = genres.joinToString("; "),
                    musicBrainzAlbumId = album?.optString("musicBrainzId").orEmpty(),
                    hasEmbeddedArt = s.optString("coverArt").isNotEmpty(),
                    serverSongId = id,
                    serverCoverArt = s.optString("coverArt"),
                    mood = moods.joinToString("; "),
                    cdRip = suffix.equals("flac", ignoreCase = true),
                )
            }
        }

        fun toPlaylist(serverKey: String, username: String, p: JSONObject): TvPlaylist? {
            val id = p.optString("id").ifEmpty { return null }
            val entries = p.optJSONArray("entry")
            val owner = p.optString("owner")
            val readOnly = if (p.has("readonly")) p.optBoolean("readonly") else owner.isNotEmpty() && owner != username
            val ids = if (entries != null) {
                (0 until entries.length()).mapNotNull { i ->
                    entries.optJSONObject(i)?.optString("id")?.takeIf { it.isNotEmpty() }?.let { trackId(serverKey, it) }
                }
            } else {
                emptyList()
            }
            return TvPlaylist(
                id = id,
                name = p.optString("name").ifBlank { "Playlist" },
                owner = owner,
                readOnly = readOnly,
                comment = p.optString("comment"),
                trackIds = ids,
            )
        }

        /** Zero-allocation API-25-safe ISO-8601 UTC timestamp parser ("2026-11-08T21:37:01.123Z" -> epoch seconds). */
        fun isoSeconds(s: String): Long {
            val clean = s.trim()
            if (clean.length < 19 || clean[4] != '-' || clean[7] != '-' || clean[10] != 'T' || clean[13] != ':' || clean[16] != ':') {
                return 0L
            }
            val year = parseDigits(clean, 0, 4) ?: return 0L
            val month = parseDigits(clean, 5, 2) ?: return 0L
            val day = parseDigits(clean, 8, 2) ?: return 0L
            val hour = parseDigits(clean, 11, 2) ?: return 0L
            val minute = parseDigits(clean, 14, 2) ?: return 0L
            val second = parseDigits(clean, 17, 2) ?: return 0L
            if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return 0L
            val days = daysFromCivil(year, month, day)
            return days * 86_400L + hour * 3_600L + minute * 60L + second
        }

        private fun parseDigits(s: String, start: Int, count: Int): Int? {
            var acc = 0
            for (i in start until start + count) {
                val d = s[i] - '0'
                if (d !in 0..9) return null
                acc = acc * 10 + d
            }
            return acc
        }

        /** Howard Hinnant's civil-from-days inverse: UTC days since 1970-01-01. */
        private fun daysFromCivil(yIn: Int, m: Int, d: Int): Long {
            val y = (if (m <= 2) yIn - 1 else yIn).toLong()
            val era = (if (y >= 0) y else y - 399) / 400
            val yoe = y - era * 400
            val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146_097 + doe - 719_468
        }
    }
}
