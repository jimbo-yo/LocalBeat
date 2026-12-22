package com.jimboyo.localbeat.server

import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.library.shortHash
import com.jimboyo.localbeat.playlists.Playlist
import com.jimboyo.localbeat.tags.Lyrics
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The OpenSubsonic calls LocalBeat uses: the standard subset that both Navidrome
 * and LocalBeat's own server implement. Blocking: call off the main thread.
 *
 * Auth is Subsonic's token scheme: `t = md5(password + salt)` with a fresh salt
 * per request; the password itself is never sent. (It still travels inside
 * WireGuard, and over plain HTTP only on the home network while developing.)
 */
internal class SubsonicApi(
    address: String,
    val username: String,
    private val password: String,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    val base: String = normalize(address)

    class SubsonicException(val code: Int, message: String) : IOException(message)

    class Ping(val type: String, val version: String, val openSubsonic: Boolean)

    // ---- URLs ----

    fun url(method: String, params: List<Pair<String, String>> = emptyList()): String {
        val salt = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        val token = md5Hex(password + salt)
        val all = params + listOf("u" to username, "t" to token, "s" to salt, "v" to API_VERSION, "c" to CLIENT, "f" to "json")
        return "$base/rest/$method?" + all.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
    }

    /** A song as 160 kbps Opus (the server converts FLAC on the fly). */
    fun streamUrl(songId: String) = url("stream", listOf("id" to songId, "format" to "opus", "maxBitRate" to "160"))

    fun coverUrl(coverArtId: String, size: Int) = url("getCoverArt", listOf("id" to coverArtId, "size" to size.toString()))

    // ---- calls ----

    /** The `subsonic-response` object; throws [SubsonicException] for an error response. */
    fun call(method: String, params: List<Pair<String, String>> = emptyList()): JSONObject {
        val c = open(URL(url(method, params)))
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 30_000
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { String(readLimited(it, MAX_JSON_BYTES), Charsets.UTF_8) }.orEmpty()
            if (code >= 400 && !body.trimStart().startsWith("{")) throw IOException("HTTP $code from the server")
            return parseResponse(body)
        } finally {
            c.disconnect()
        }
    }

    /**
     * Like [call], with [params] in a form POST body (OpenSubsonic `formPost`:
     * a long song list doesn't fit a URL). The login stays in the URL.
     */
    fun post(method: String, params: List<Pair<String, String>>): JSONObject {
        val c = open(URL(url(method)))
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 30_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(params.joinToString("&") { (k, v) -> "$k=${enc(v)}" }.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { String(readLimited(it, MAX_JSON_BYTES), Charsets.UTF_8) }.orEmpty()
            if (code >= 400 && !body.trimStart().startsWith("{")) throw IOException("HTTP $code from the server")
            return parseResponse(body)
        } finally {
            c.disconnect()
        }
    }

    /** Song lists by POST when the server takes it, else in the URL. */
    private fun send(method: String, params: List<Pair<String, String>>, formPost: Boolean) =
        if (formPost) post(method, params) else call(method, params)

    /** One playlist with its songs, or null if it's gone (or no longer visible). */
    fun playlist(id: String): JSONObject? = try {
        call("getPlaylist", listOf("id" to id)).optJSONObject("playlist")
    } catch (e: SubsonicException) {
        if (e.code == 70) null else throw e
    }

    /** A new playlist; returns it (with its ID). */
    fun createPlaylist(name: String, songIds: List<String>, formPost: Boolean): JSONObject =
        send("createPlaylist", listOf("name" to name) + songIds.map { "songId" to it }, formPost).optJSONObject("playlist")
            ?: throw IOException("The server didn't return the new playlist")

    /** Replaces a playlist's songs (how a reorder is sent). */
    fun setPlaylistSongs(id: String, songIds: List<String>, formPost: Boolean) {
        send("createPlaylist", listOf("playlistId" to id) + songIds.map { "songId" to it }, formPost)
    }

    fun updatePlaylist(id: String, name: String? = null, add: List<String> = emptyList(), remove: List<Int> = emptyList(), formPost: Boolean) {
        send(
            "updatePlaylist",
            listOf("playlistId" to id) + listOfNotNull(name?.let { "name" to it }) +
                remove.map { "songIndexToRemove" to it.toString() } + add.map { "songIdToAdd" to it },
            formPost,
        )
    }

    fun deletePlaylist(id: String) {
        call("deletePlaylist", listOf("id" to id))
    }

    fun soundFontDownloadUrl(name: String): String = url("downloadSoundFont", listOf("name" to name))

    fun soundFonts(): ServerSoundFonts {
        val sf = call("getSoundFonts").optJSONObject("soundFonts") ?: return ServerSoundFonts()
        val arr = sf.optJSONArray("pack") ?: JSONArray()
        val packs = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name", "").ifBlank { return@mapNotNull null }
            ServerSoundFontPack(
                name = name,
                size = o.optLong("size"),
                md5 = o.optString("md5"),
                changed = o.optLong("changed"),
            )
        }
        val mix = sf.optJSONObject("mix")?.let(::parseAmbientMix)
        return ServerSoundFonts(packs = packs, mix = mix)
    }

    fun saveAmbientMix(mix: ServerAmbientMix): ServerAmbientMix {
        val ok = post("saveAmbientMix", listOf("mix" to encodeAmbientMix(mix).toString()))
        return ok.optJSONObject("mix")?.let(::parseAmbientMix) ?: mix
    }

    /** This device's Kept albums and playlists (`localbeatKept` extension). */
    fun kept(): KeptSnapshot = parseKept(call("getKept").optJSONObject("kept"))

    /** Applies item-level Kept edits for this device (`localbeatKept` extension). */
    fun updateKept(ops: List<KeptOp>, formPost: Boolean): KeptSnapshot {
        val params = ops.map { it.paramName to it.value }
        return parseKept(send("updateKept", params, formPost).optJSONObject("kept"))
    }

    /** Reports this device's storage and Kept download progress (`localbeatKept` extension). */
    fun reportDeviceStatus(freeBytes: Long, keptBytes: Long, readySongs: Int, totalSongs: Int) {
        call(
            "reportDeviceStatus",
            listOf(
                "freeBytes" to freeBytes.coerceAtLeast(0).toString(),
                "keptBytes" to keptBytes.coerceAtLeast(0).toString(),
                "readySongs" to readySongs.coerceAtLeast(0).toString(),
                "totalSongs" to totalSongs.coerceAtLeast(0).toString(),
            ),
        )
    }

    private fun parseKept(obj: JSONObject?): KeptSnapshot {
        if (obj == null) return KeptSnapshot()
        fun strSet(key: String): Set<String> {
            val a = obj.optJSONArray(key) ?: return emptySet()
            return LinkedHashSet<String>().apply {
                for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
        return KeptSnapshot(strSet("albums"), strSet("playlists"))
    }

    /** A quick "are you there?" for watching the connection: short timeouts, true if the server answered OK. */
    fun quickPing(): Boolean {
        val c = open(URL(url("ping")))
        return try {
            c.connectTimeout = 5_000
            c.readTimeout = 5_000
            c.responseCode == 200 && parseResponse(c.inputStream.use { String(readLimited(it, 1024 * 1024), Charsets.UTF_8) }).let { true }
        } catch (e: Exception) {
            false
        } finally {
            c.disconnect()
        }
    }

    fun ping(): Ping {
        val r = call("ping")
        return Ping(r.optString("type", "subsonic"), r.optString("serverVersion", r.optString("version")), r.optBoolean("openSubsonic"))
    }

    /**
     * A song's lyrics (OpenSubsonic `getLyricsBySongId`): the first synced set, else the
     * first set; null if it has none.
     */
    fun lyrics(songId: String): Lyrics? = lyricsFrom(call("getLyricsBySongId", listOf("id" to songId)))

    /** The OpenSubsonic extensions the server declares (empty for plain Subsonic servers). */
    fun extensions(): Set<String> = runCatching {
        val a = call("getOpenSubsonicExtensions").optJSONArray("openSubsonicExtensions") ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it).optString("name") }.filter { it.isNotEmpty() }.toSet()
    }.getOrDefault(emptySet())

    /** Every album (paged). */
    fun albums(): List<JSONObject> = paged { offset ->
        call("getAlbumList2", listOf("type" to "alphabeticalByName", "size" to PAGE.toString(), "offset" to offset.toString()))
            .optJSONObject("albumList2")?.optJSONArray("album")
    }

    /** Every song (paged): an empty search3 query lists them all (OpenSubsonic). */
    fun songs(): List<JSONObject> = paged { offset ->
        call("search3", listOf("query" to "", "artistCount" to "0", "albumCount" to "0", "songCount" to PAGE.toString(), "songOffset" to offset.toString()))
            .optJSONObject("searchResult3")?.optJSONArray("song")
    }

    /** The user's playlists, those shared with them and public ones, each with its songs (`entry`). */
    fun playlists(): List<JSONObject> {
        val list = call("getPlaylists").optJSONObject("playlists")?.optJSONArray("playlist") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val id = list.getJSONObject(i).optString("id").ifEmpty { return@mapNotNull null }
            playlist(id)
        }
    }

    private fun paged(page: (Int) -> JSONArray?): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        val seen = HashSet<String>()
        var pages = 0
        while (pages < MAX_PAGES) {
            val a = page(out.size) ?: break
            var added = 0
            for (i in 0 until a.length()) {
                val obj = a.getJSONObject(i)
                val id = obj.optString("id")
                if (id.isEmpty() || seen.add(id)) {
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
        /** A [streamUrl] with the server's original file instead (FLAC for a CD rip); it can seek at once. */
        fun originalUrl(streamUrl: String) = streamUrl.replace("&maxBitRate=160", "").replace("format=opus", "format=raw")

        const val API_VERSION = "1.16.1"
        const val CLIENT = "LocalBeat"
        private const val PAGE = 500
        private const val MAX_PAGES = 1_000
        private const val MAX_JSON_BYTES = 32 * 1024 * 1024
        private val random = SecureRandom()

        /** Reads up to [maxBytes] from [input], throwing [IOException] if exceeded. */
        fun readLimited(input: java.io.InputStream, maxBytes: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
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

        /** "10.8.0.1:4533/" -> "http://10.8.0.1:4533" */
        fun normalize(address: String): String {
            val a = address.trim().trimEnd('/')
            return if (a.contains("://")) a else "http://$a"
        }

        fun md5Hex(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        fun parseResponse(body: String): JSONObject {
            val r = JSONObject(body).optJSONObject("subsonic-response") ?: throw IOException("Not a Subsonic server")
            if (r.optString("status") != "ok") {
                val e = r.optJSONObject("error")
                throw SubsonicException(e?.optInt("code") ?: 0, e?.optString("message").orEmpty().ifEmpty { "The server refused" })
            }
            return r
        }

        /**
         * The server's songs as LocalBeat tracks, grouped later by LocalBeat's own
         * rules (not the server's). The album's MusicBrainz release ID and original
         * date come from the album list; [serverKey] keeps IDs apart per server.
         */
        /** LocalBeat's track ID for a server song (kept apart per server and user). */
        fun trackId(serverKey: String, songId: String) = "s" + shortHash("$serverKey|$songId")

        fun toTracks(serverKey: String, albums: List<JSONObject>, songs: List<JSONObject>): List<Track> {
            val albumsById = albums.associateBy { it.optString("id") }
            return songs.mapNotNull { s ->
                val id = s.optString("id").ifEmpty { return@mapNotNull null }
                val album = albumsById[s.optString("albumId")]
                val genres = s.optJSONArray("genres")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("name") } }
                    ?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
                    ?: listOfNotNull(s.optString("genre").takeIf { it.isNotBlank() })
                val moods = s.optJSONArray("moods")?.let { a ->
                    (0 until a.length()).mapNotNull { i ->
                        a.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
                            ?: a.optString(i).takeIf { it.isNotBlank() }
                    }
                }.orEmpty()
                val occasions = s.optJSONArray("occasions")?.let { a ->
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
                    title = s.optString("title").ifBlank { s.optString("path").substringAfterLast('/').substringBeforeLast('.') },
                    artist = s.optString("artist"),
                    albumArtist = s.optString("displayAlbumArtist").ifBlank { album?.optString("artist").orEmpty() },
                    album = s.optString("album"),
                    trackNumber = s.optInt("track"),
                    discNumber = s.optInt("discNumber", 1).coerceAtLeast(1),
                    discTotal = 1,
                    // The album's first release, like ORIGINALDATE on the phone.
                    year = album?.optJSONObject("originalReleaseDate")?.optInt("year")?.takeIf { it > 0 }
                        ?: s.optInt("year").takeIf { it > 0 } ?: album?.optInt("year") ?: 0,
                    genre = genres.joinToString("; "),
                    musicBrainzAlbumId = album?.optString("musicBrainzId").orEmpty(),
                    hasEmbeddedArt = s.optString("coverArt").isNotEmpty(),
                    serverSongId = id,
                    serverCoverArt = s.optString("coverArt"),
                    mood = moods.joinToString("; "),
                    // The server's FLAC library is the verified CD rips (LocalBeatServer serves
                    // an album from its FLAC rip when it also has an older lossy copy).
                    cdRip = s.optString("suffix").equals("flac", ignoreCase = true),
                    energy = s.optString("energy"),
                    tempo = s.optString("tempo"),
                    vocal = s.optString("vocal"),
                    familiarity = s.optString("familiarity"),
                    occasions = occasions.joinToString("; "),
                    songYear = s.optInt("songYear"),
                )
            }
        }

        /**
         * A server playlist (getPlaylist's object, with `entry`) as a LocalBeat
         * playlist of server track IDs. `readonly` is LocalBeat's server's
         * (someone else's playlist); other servers: read only if the owner isn't us.
         */
        fun toPlaylist(serverKey: String, username: String, p: JSONObject): Playlist? {
            val id = p.optString("id").ifEmpty { return null }
            val entries = p.optJSONArray("entry")
            val owner = p.optString("owner")
            return Playlist(
                id = id,
                name = p.optString("name").ifBlank { "Playlist" },
                entries = (0 until (entries?.length() ?: 0)).mapNotNull { i ->
                    entries!!.getJSONObject(i).optString("id").takeIf { it.isNotEmpty() }?.let { trackId(serverKey, it) }
                },
                onServer = true,
                owner = owner,
                readOnly = if (p.has("readonly")) p.optBoolean("readonly") else owner.isNotEmpty() && owner != username,
                comment = p.optString("comment"),
                changed = p.optString("changed"),
            )
        }

        /** "2026-11-08T21:37:01.123Z" -> seconds since 1970 (0 if missing). */
        fun isoSeconds(s: String): Long = runCatching { java.time.Instant.parse(s).epochSecond }.getOrDefault(0)

        fun parseAmbientMix(o: JSONObject): ServerAmbientMix {
            val defaultSf = o.optString("defaultSoundFont", "").ifBlank { null }
            val routesObj = o.optJSONObject("routes")
            val routes = buildMap {
                if (routesObj != null) {
                    for (k in routesObj.keys()) {
                        val v = routesObj.optString(k, "").trim()
                        if (v.isNotEmpty()) put(k, v)
                    }
                }
            }
            val presetsObj = o.optJSONObject("presets")
            val presets = buildMap {
                if (presetsObj != null) {
                    for (k in presetsObj.keys()) {
                        val arr = presetsObj.optJSONArray(k) ?: continue
                        if (arr.length() == 2) put(k, arr.optInt(0) to arr.optInt(1))
                    }
                }
            }
            return ServerAmbientMix(
                defaultSoundFont = defaultSf,
                routes = routes,
                presets = presets,
                changed = o.optLong("changed"),
            )
        }

        fun encodeAmbientMix(mix: ServerAmbientMix): JSONObject = JSONObject().apply {
            if (!mix.defaultSoundFont.isNullOrBlank()) put("defaultSoundFont", mix.defaultSoundFont)
            val routesObj = JSONObject()
            for ((k, v) in mix.routes) routesObj.put(k, v)
            put("routes", routesObj)
            val presetsObj = JSONObject()
            for ((k, p) in mix.presets) {
                presetsObj.put(k, JSONArray().apply { put(p.first); put(p.second) })
            }
            put("presets", presetsObj)
            put("changed", mix.changed)
        }
    }
}

/** The server's playlists as saved on the phone (for when the server is out of reach). */
/**
 * The lyrics in a `getLyricsBySongId` answer (`lyricsList.structuredLyrics`): the first
 * synced set, its `offset` applied, else the first set; null if there are none.
 */
internal fun lyricsFrom(response: JSONObject): Lyrics? {
    val sets = response.optJSONObject("lyricsList")?.optJSONArray("structuredLyrics") ?: return null
    val all = (0 until sets.length()).mapNotNull { sets.optJSONObject(it) }
    val set = all.firstOrNull { it.optBoolean("synced") } ?: all.firstOrNull() ?: return null
    val synced = set.optBoolean("synced")
    val offset = set.optLong("offset", 0)
    val lines = set.optJSONArray("line") ?: return null
    val out = (0 until lines.length()).mapNotNull { lines.optJSONObject(it) }.map { l ->
        val start = if (synced && l.has("start")) (l.optLong("start") + offset).coerceAtLeast(0) else null
        Lyrics.Line(start, l.optString("value"))
    }
    return if (out.none { it.text.isNotBlank() }) null else Lyrics(out)
}

internal fun playlistsToJson(lists: List<Playlist>): String = JSONArray().apply {
    for (p in lists) put(
        JSONObject()
            .put("id", p.id).put("name", p.name).put("owner", p.owner)
            .put("readOnly", p.readOnly).put("comment", p.comment).put("changed", p.changed)
            .put("entries", JSONArray(p.entries))
    )
}.toString()

internal fun playlistsFromJson(text: String): List<Playlist> {
    val a = JSONArray(text)
    return (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        val e = o.optJSONArray("entries") ?: JSONArray()
        Playlist(
            id = o.getString("id"),
            name = o.optString("name"),
            entries = (0 until e.length()).map(e::getString),
            onServer = true,
            owner = o.optString("owner"),
            readOnly = o.optBoolean("readOnly"),
            comment = o.optString("comment"),
            changed = o.optString("changed"),
        )
    }
}
