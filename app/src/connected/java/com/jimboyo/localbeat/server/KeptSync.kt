package com.jimboyo.localbeat.server

import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.playlists.Playlist
import org.json.JSONArray
import org.json.JSONObject

/** A device's Kept intent on the music server: albums (by shared album ID) and playlists (by server ID). */
data class KeptSnapshot(
    val albums: Set<String> = emptySet(),
    val playlists: Set<String> = emptySet(),
)

/** One item-level Kept change, queued while offline and sent in order to `updateKept`. */
sealed interface KeptOp {
    val paramName: String
    val value: String

    data class AddAlbum(val albumId: String) : KeptOp {
        override val paramName = "addAlbum"
        override val value get() = albumId
    }
    data class RemoveAlbum(val albumId: String) : KeptOp {
        override val paramName = "removeAlbum"
        override val value get() = albumId
    }
    data class AddPlaylist(val playlistId: String) : KeptOp {
        override val paramName = "addPlaylist"
        override val value get() = playlistId
    }
    data class RemovePlaylist(val playlistId: String) : KeptOp {
        override val paramName = "removePlaylist"
        override val value get() = playlistId
    }
}

/**
 * Pure logic for per-device Kept sync (ADR-0002):
 * - applies queued offline edits on top of the server's last-seen snapshot
 * - resolves Kept albums + playlists into the target set of song IDs
 * - computes per-track revision fingerprints so re-rips replace stale audio
 * - serializes snapshot, edit queue, and downloaded revisions to JSON
 */
object KeptSync {

    fun applyOps(base: KeptSnapshot, ops: List<KeptOp>): KeptSnapshot {
        if (ops.isEmpty()) return base
        val albums = LinkedHashSet(base.albums)
        val playlists = LinkedHashSet(base.playlists)
        for (op in ops) {
            when (op) {
                is KeptOp.AddAlbum -> albums += op.albumId
                is KeptOp.RemoveAlbum -> albums -= op.albumId
                is KeptOp.AddPlaylist -> playlists += op.playlistId
                is KeptOp.RemovePlaylist -> playlists -= op.playlistId
            }
        }
        return KeptSnapshot(albums, playlists)
    }

    /** Appends [op], dropping any earlier queued op for the same album or playlist. */
    fun enqueue(queue: List<KeptOp>, op: KeptOp): List<KeptOp> {
        val filtered = when (op) {
            is KeptOp.AddAlbum, is KeptOp.RemoveAlbum ->
                queue.filterNot { (it is KeptOp.AddAlbum || it is KeptOp.RemoveAlbum) && it.value == op.value }
            is KeptOp.AddPlaylist, is KeptOp.RemovePlaylist ->
                queue.filterNot { (it is KeptOp.AddPlaylist || it is KeptOp.RemovePlaylist) && it.value == op.value }
        }
        return filtered + op
    }

    /**
     * Resolves Kept albums and playlists against the current catalogue into the
     * ordered set of server track IDs that should be stored offline on the phone.
     */
    fun resolveTargetTracks(
        kept: KeptSnapshot,
        library: Library,
        playlists: List<Playlist>,
    ): Set<String> {
        if (kept.albums.isEmpty() && kept.playlists.isEmpty()) return emptySet()
        val out = LinkedHashSet<String>()
        for (albumId in kept.albums) {
            library.album(albumId)?.tracks?.forEach { if (it.onServer) out += it.id }
        }
        if (kept.playlists.isNotEmpty()) {
            val byId = playlists.associateBy { it.id }
            for (playlistId in kept.playlists) {
                byId[playlistId]?.entries?.forEach { trackId ->
                    val t = library.track(trackId)
                    if (t != null && t.onServer) out += t.id
                }
            }
        }
        return out
    }

    /**
     * Fingerprint of a server song's audio content. If a song is re-ripped or
     * replaced on the server (even under the same ID), this changes and triggers
     * a fresh download.
     */
    fun trackRevision(t: Track): String =
        "${t.serverSongId}|${t.size}|${t.dateAdded}|${if (t.cdRip) 1 else 0}"

    /** One-time migration: albums whose songs are all in [legacyPinned] become Kept albums. */
    fun migrateLegacyPins(legacyPinned: Set<String>, library: Library): Set<String> {
        if (legacyPinned.isEmpty()) return emptySet()
        return library.albums
            .filter { a -> a.tracks.isNotEmpty() && a.tracks.all { it.onServer && it.id in legacyPinned } }
            .mapTo(LinkedHashSet()) { it.id }
    }

    fun snapshotToJson(s: KeptSnapshot): String = JSONObject()
        .put("albums", JSONArray(s.albums.toList()))
        .put("playlists", JSONArray(s.playlists.toList()))
        .toString()

    fun snapshotFromJson(text: String): KeptSnapshot {
        val o = JSONObject(text)
        fun strSet(key: String): Set<String> {
            val a = o.optJSONArray(key) ?: return emptySet()
            return LinkedHashSet<String>().apply {
                for (i in 0 until a.length()) a.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
        return KeptSnapshot(strSet("albums"), strSet("playlists"))
    }

    fun opsToJson(ops: List<KeptOp>): String = JSONArray().apply {
        for (op in ops) put(JSONObject().put("op", op.paramName).put("id", op.value))
    }.toString()

    fun opsFromJson(text: String): List<KeptOp> {
        val a = JSONArray(text)
        val out = ArrayList<KeptOp>(a.length())
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("id").ifEmpty { continue }
            when (o.optString("op")) {
                "addAlbum" -> out += KeptOp.AddAlbum(id)
                "removeAlbum" -> out += KeptOp.RemoveAlbum(id)
                "addPlaylist" -> out += KeptOp.AddPlaylist(id)
                "removePlaylist" -> out += KeptOp.RemovePlaylist(id)
            }
        }
        return out
    }

    fun revisionsToJson(revs: Map<String, String>): String = JSONObject().apply {
        for ((k, v) in revs) put(k, v)
    }.toString()

    fun revisionsFromJson(text: String): MutableMap<String, String> {
        val o = JSONObject(text)
        val out = HashMap<String, String>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            o.optString(k).takeIf { it.isNotEmpty() }?.let { out[k] = it }
        }
        return out
    }
}
