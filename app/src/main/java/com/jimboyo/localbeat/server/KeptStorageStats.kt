package com.jimboyo.localbeat.server

import android.os.StatFs
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.library.SortKey
import com.jimboyo.localbeat.library.Track
import com.jimboyo.localbeat.playlists.Playlist
import java.io.File

/** Phone storage totals from Android's [StatFs] for the app's storage volume. */
data class DeviceStorage(
    val totalBytes: Long,
    val freeBytes: Long,
) {
    /** Bytes occupied by everything other than Kept music (clamped to >= 0). */
    fun otherUsedBytes(keptBytes: Long): Long =
        (totalBytes - freeBytes - keptBytes.coerceAtLeast(0L)).coerceAtLeast(0L)

    companion object {
        fun of(dir: File): DeviceStorage = runCatching {
            val sf = StatFs(dir.path)
            DeviceStorage(totalBytes = sf.totalBytes, freeBytes = sf.availableBytes)
        }.getOrDefault(DeviceStorage(totalBytes = 0L, freeBytes = 0L))
    }
}

enum class KeptItemKind { ALBUM, PLAYLIST }

enum class KeptSort(val label: String) {
    LARGEST("Largest"),
    NAME("A–Z"),
}

/** One Kept album or playlist with its downloaded song count and on-disk byte size. */
data class KeptItemStat(
    val id: String,
    val kind: KeptItemKind,
    val title: String,
    val subtitle: String,
    val totalSongs: Int,
    val readySongs: Int,
    val bytes: Long,
    val coverTrack: Track?,
)

/** Summary of everything Kept on this phone. */
data class KeptSummary(
    val albumCount: Int,
    val playlistCount: Int,
    val readySongs: Int,
    val totalSongs: Int,
    val keptBytes: Long,
    val items: List<KeptItemStat>,
) {
    val isEmpty: Boolean get() = albumCount == 0 && playlistCount == 0 && totalSongs == 0

    fun sortedItems(sort: KeptSort): List<KeptItemStat> = when (sort) {
        KeptSort.LARGEST -> items.sortedWith(compareByDescending<KeptItemStat> { it.bytes }.thenBy { SortKey.of(it.title) })
        KeptSort.NAME -> items.sortedBy { SortKey.of(it.title) }
    }
}

/** Pure-Kotlin builder for Kept storage stats and formatting (unit-tested off-device). */
object KeptStorageStats {
    fun build(
        offline: OfflineState,
        library: Library,
        playlists: List<Playlist>,
    ): KeptSummary {
        val items = ArrayList<KeptItemStat>(offline.keptAlbums.size + offline.keptPlaylists.size)

        for (albumId in offline.keptAlbums) {
            val album = library.album(albumId) ?: continue
            val serverTracks = album.tracks.filter { it.onServer }
            val readyCount = serverTracks.count { it.id in offline.ready }
            val bytes = serverTracks.sumOf { offline.trackBytes[it.id] ?: 0L }
            items += KeptItemStat(
                id = album.id,
                kind = KeptItemKind.ALBUM,
                title = album.title,
                subtitle = album.artist,
                totalSongs = serverTracks.size,
                readySongs = readyCount,
                bytes = bytes,
                coverTrack = album.tracks.firstOrNull(),
            )
        }

        val playlistsById = playlists.associateBy { it.id }
        for (playlistId in offline.keptPlaylists) {
            val pl = playlistsById[playlistId] ?: continue
            val resolved = pl.entries.mapNotNull { library.track(it) }.filter { it.onServer }.distinctBy { it.id }
            val readyCount = resolved.count { it.id in offline.ready }
            val bytes = resolved.sumOf { offline.trackBytes[it.id] ?: 0L }
            items += KeptItemStat(
                id = pl.id,
                kind = KeptItemKind.PLAYLIST,
                title = pl.name,
                subtitle = "Playlist",
                totalSongs = resolved.size,
                readySongs = readyCount,
                bytes = bytes,
                coverTrack = resolved.firstOrNull(),
            )
        }

        // Overall keptBytes uses offline.bytes directly so songs shared between an album
        // and a playlist are never double-counted.
        return KeptSummary(
            albumCount = offline.keptAlbums.size,
            playlistCount = offline.keptPlaylists.size,
            readySongs = offline.ready.size,
            totalSongs = offline.pinned.size,
            keptBytes = offline.bytes,
            items = items,
        )
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b >= 1L shl 30 -> "%.1f GB".format(b / (1L shl 30).toDouble())
            b >= 1L shl 20 -> "${b shr 20} MB"
            b > 0L -> "< 1 MB"
            else -> "0 MB"
        }
    }
}
