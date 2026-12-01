package com.jimboyo.localbeat

import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.playlists.Playlist
import com.jimboyo.localbeat.server.KeptOp
import com.jimboyo.localbeat.server.KeptSnapshot
import com.jimboyo.localbeat.server.KeptSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class KeptSyncTest {

    private fun serverTrack(
        id: String,
        title: String,
        album: String,
        artist: String = "Andrew W.K.",
        mbid: String = "",
        size: Long = 5_000_000,
        dateAdded: Long = 1_700_000_000,
        cdRip: Boolean = false,
    ) = Track(
        id = "s_$id",
        mediaStoreId = -1,
        path = "server:$artist/$album/$title",
        modified = 0,
        size = size,
        durationMs = 180_000,
        dateAdded = dateAdded,
        title = title,
        artist = artist,
        albumArtist = artist,
        album = album,
        trackNumber = 1,
        discNumber = 1,
        discTotal = 1,
        year = 2001,
        genre = "Rock",
        musicBrainzAlbumId = mbid,
        hasEmbeddedArt = true,
        serverSongId = id,
        cdRip = cdRip,
    )

    @Test
    fun enqueueCompactsSameTargetAndApplyOpsPreservesConcurrentEdits() {
        var ops = emptyList<KeptOp>()
        ops = KeptSync.enqueue(ops, KeptOp.AddAlbum("a1"))
        ops = KeptSync.enqueue(ops, KeptOp.AddPlaylist("p1"))
        ops = KeptSync.enqueue(ops, KeptOp.RemoveAlbum("a1"))
        assertEquals(listOf(KeptOp.AddPlaylist("p1"), KeptOp.RemoveAlbum("a1")), ops)

        // Server added a2 (from Studio) while phone was offline and queued remove a1 + add p1.
        val serverBase = KeptSnapshot(albums = setOf("a1", "a2"), playlists = emptySet())
        val effective = KeptSync.applyOps(serverBase, ops)
        assertEquals(setOf("a2"), effective.albums)
        assertEquals(setOf("p1"), effective.playlists)
    }

    @Test
    fun resolveTargetTracksUnionsKeptAlbumsAndPlaylists() {
        val t1 = serverTrack("1", "It's Time to Party", "I Get Wet", mbid = "mb-igw")
        val t2 = serverTrack("2", "Party Hard", "I Get Wet", mbid = "mb-igw")
        val t3 = serverTrack("3", "Other Song", "Other Album")
        val lib = Library(listOf(t1, t2, t3))
        val igwId = lib.albumOf(t1)!!.id
        val pl = Playlist(id = "p123", name = "Road Trip", entries = listOf(t3.id), onServer = true)

        val targets = KeptSync.resolveTargetTracks(
            KeptSnapshot(albums = setOf(igwId), playlists = setOf("p123")),
            lib,
            listOf(pl),
        )
        assertEquals(setOf(t1.id, t2.id, t3.id), targets)
    }

    @Test
    fun trackRevisionChangesWhenReripped() {
        val aac = serverTrack("1", "Party Hard", "I Get Wet", size = 3_200_000, cdRip = false)
        val flac = aac.copy(size = 24_000_000, cdRip = true)
        assertNotEquals(KeptSync.trackRevision(aac), KeptSync.trackRevision(flac))
    }

    @Test
    fun migrateLegacyPinsPromotesFullAlbumsOnly() {
        val t1 = serverTrack("1", "Track 1", "Full Album")
        val t2 = serverTrack("2", "Track 2", "Full Album")
        val t3 = serverTrack("3", "Track 1", "Partial Album")
        val t4 = serverTrack("4", "Track 2", "Partial Album")
        val lib = Library(listOf(t1, t2, t3, t4))

        val migrated = KeptSync.migrateLegacyPins(setOf(t1.id, t2.id, t3.id), lib)
        assertEquals(setOf(lib.albumOf(t1)!!.id), migrated)
    }

    @Test
    fun jsonRoundTrips() {
        val snap = KeptSnapshot(setOf("a1", "a2"), setOf("p1"))
        assertEquals(snap, KeptSync.snapshotFromJson(KeptSync.snapshotToJson(snap)))

        val ops = listOf(
            KeptOp.AddAlbum("a1"),
            KeptOp.RemoveAlbum("a2"),
            KeptOp.AddPlaylist("p1"),
            KeptOp.RemovePlaylist("p2"),
        )
        assertEquals(ops, KeptSync.opsFromJson(KeptSync.opsToJson(ops)))

        val revs = mapOf("s_1" to "1|100|200|1", "s_2" to "2|300|400|0")
        assertEquals(revs, KeptSync.revisionsFromJson(KeptSync.revisionsToJson(revs)))
    }
}
