package com.jimboyo.localbeat

import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.playlists.Playlist
import com.jimboyo.localbeat.server.DeviceStorage
import com.jimboyo.localbeat.server.KeptItemKind
import com.jimboyo.localbeat.server.KeptSort
import com.jimboyo.localbeat.server.KeptStorageStats
import com.jimboyo.localbeat.server.OfflineState
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptStorageStatsTest {
    private fun serverTrack(id: String, album: String, artist: String) = Track(
        id = id,
        mediaStoreId = -1,
        path = "server:$artist/$album/$id.flac",
        modified = 0,
        size = 10_000_000,
        durationMs = 200_000,
        dateAdded = 0,
        title = id,
        artist = artist,
        albumArtist = artist,
        album = album,
        trackNumber = 1,
        discNumber = 1,
        discTotal = 1,
        year = 1995,
        genre = "Rock",
        musicBrainzAlbumId = "",
        hasEmbeddedArt = false,
        serverSongId = id,
    )

    @Test
    fun buildComputesPerItemSizesWithoutDoubleCountingTotal() {
        val t1 = serverTrack("s1", "Album A", "Artist 1")
        val t2 = serverTrack("s2", "Album A", "Artist 1")
        val t3 = serverTrack("s3", "Album B", "Artist 2")
        val lib = Library(listOf(t1, t2, t3))
        val albumA = lib.albums.first { it.title == "Album A" }
        val pl = Playlist(id = "p1", name = "Road Trip", entries = listOf("s1", "s3"), onServer = true)

        val mb = 1L shl 20
        val trackBytes = mapOf("s1" to 4 * mb, "s2" to 6 * mb, "s3" to 5 * mb)
        val offline = OfflineState(
            pinned = setOf("s1", "s2", "s3"),
            ready = setOf("s1", "s2", "s3"),
            keptAlbums = setOf(albumA.id),
            keptPlaylists = setOf("p1"),
            bytes = 15 * mb, // s1 is in both Album A and Road Trip, stored once on disk
            trackBytes = trackBytes,
        )

        val summary = KeptStorageStats.build(offline, lib, listOf(pl))
        assertEquals(1, summary.albumCount)
        assertEquals(1, summary.playlistCount)
        assertEquals(3, summary.readySongs)
        assertEquals(15 * mb, summary.keptBytes)

        val bySize = summary.sortedItems(KeptSort.LARGEST)
        assertEquals(2, bySize.size)
        assertEquals(KeptItemKind.ALBUM, bySize[0].kind)
        assertEquals(10 * mb, bySize[0].bytes)
        assertEquals(KeptItemKind.PLAYLIST, bySize[1].kind)
        assertEquals(9 * mb, bySize[1].bytes)

        val byName = summary.sortedItems(KeptSort.NAME)
        assertEquals("Album A", byName[0].title)
        assertEquals("Road Trip", byName[1].title)
    }

    @Test
    fun formatBytesAndDeviceStorageWork() {
        assertEquals("0 MB", KeptStorageStats.formatBytes(0))
        assertEquals("< 1 MB", KeptStorageStats.formatBytes(500_000))
        assertEquals("42 MB", KeptStorageStats.formatBytes(42L shl 20))
        assertEquals("1.5 GB", KeptStorageStats.formatBytes((1.5 * (1L shl 30)).toLong()))

        val ds = DeviceStorage(totalBytes = 128L shl 30, freeBytes = 48L shl 30)
        assertEquals(78L shl 30, ds.otherUsedBytes(2L shl 30))
    }
}
