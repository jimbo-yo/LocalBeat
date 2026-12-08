package com.jimboyo.localbeat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.server.DeviceStorage
import com.jimboyo.localbeat.server.KeptItemKind
import com.jimboyo.localbeat.server.KeptItemStat
import com.jimboyo.localbeat.server.KeptSort
import com.jimboyo.localbeat.server.KeptStorageStats
import com.jimboyo.localbeat.server.KeptSummary

/** Stacked horizontal phone storage bar: Other + Kept (Prism accent) + Free space. */
@Composable
fun PhoneStorageBar(
    keptBytes: Long,
    storage: DeviceStorage,
    modifier: Modifier = Modifier,
) {
    val total = storage.totalBytes.coerceAtLeast(1L).toDouble()
    val otherRaw = (storage.otherUsedBytes(keptBytes) / total).toFloat().coerceIn(0f, 1f)
    val keptRaw = (keptBytes.coerceAtLeast(0L) / total).toFloat().coerceIn(0f, 1f)
    // Keep a small visible Prism sliver whenever keptBytes > 0 so small collections still show clearly.
    val keptFrac = if (keptBytes > 0L) keptRaw.coerceAtLeast(0.03f) else 0f
    val otherFrac = otherRaw.coerceAtMost((1f - keptFrac).coerceAtLeast(0f))
    val freeFrac = (1f - otherFrac - keptFrac).coerceAtLeast(0f)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (otherFrac > 0f) {
                Box(
                    Modifier
                        .weight(otherFrac)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                )
            }
            if (keptFrac > 0f) {
                val mod = Modifier.weight(keptFrac).fillMaxHeight()
                Box(
                    if (LocalPrism.current) mod.background(Prism.gradient)
                    else mod.background(MaterialTheme.colorScheme.primary),
                )
            }
            if (freeFrac > 0f) {
                Spacer(Modifier.weight(freeFrac))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (LocalPrism.current) Prism.accent else MaterialTheme.colorScheme.primary),
                )
                Text(
                    "Kept ${KeptStorageStats.formatBytes(keptBytes)}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (storage.totalBytes > 0L) {
                Text(
                    "${KeptStorageStats.formatBytes(storage.freeBytes)} free of ${KeptStorageStats.formatBytes(storage.totalBytes)}",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun keptCountLine(summary: KeptSummary, queued: Int, waiting: String?): String =
    listOfNotNull(
        summary.albumCount.takeIf { it > 0 }?.let { plural(it, "album") },
        summary.playlistCount.takeIf { it > 0 }?.let { plural(it, "playlist") },
        plural(summary.readySongs, "song"),
        queued.takeIf { it > 0 }?.let { "$it to download" },
        waiting,
    ).joinToString(" · ")

/**
 * Compact tappable Kept storage strip shown in Library while viewing "On this phone"
 * or while downloads are queued. Tapping opens the full management screen.
 */
@Composable
fun KeptStorageSummaryBar(ui: Ui, lib: Library, modifier: Modifier = Modifier, horizontalPadding: Dp = 16.dp) {
    val server = ui.app.server ?: return
    val off by server.offline.collectAsStateWithLifecycle()
    val onPhone by ui.app.library.onPhoneOnly.collectAsStateWithLifecycle()
    if (!onPhone && off.queued == 0) return

    val playlists = ui.app.allPlaylists()
    val summary = remember(off, lib, playlists) { KeptStorageStats.build(off, lib, playlists) }
    val detail = if (summary.isEmpty) {
        "Nothing kept yet"
    } else {
        listOfNotNull(
            plural(summary.readySongs, "song"),
            KeptStorageStats.formatBytes(summary.keptBytes),
            off.queued.takeIf { it > 0 }?.let { "$it queued" },
        ).joinToString(" · ")
    }

    Surface(
        onClick = { ui.open(Screen.KeptStorage) },
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 4.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.PhoneAndroid,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("Kept on this phone", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.width(8.dp))
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Manage kept music",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Full storage summary card used in Settings and at the top of the Kept management screen. */
@Composable
fun KeptStorageCard(
    ui: Ui,
    lib: Library,
    showManageButton: Boolean,
    modifier: Modifier = Modifier,
) {
    val server = ui.app.server ?: return
    val off by server.offline.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val playlists = ui.app.allPlaylists()
    val summary = remember(off, lib, playlists) { KeptStorageStats.build(off, lib, playlists) }
    val storage = remember(off.bytes) { DeviceStorage.of(context.filesDir) }
    var confirmRemoveAll by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Kept on this phone", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                if (summary.isEmpty) "No albums or playlists kept on this phone yet."
                else keptCountLine(summary, off.queued, off.waiting),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            PhoneStorageBar(keptBytes = summary.keptBytes, storage = storage)

            if (showManageButton || !summary.isEmpty) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (showManageButton) {
                        OutlinedButton(onClick = { ui.open(Screen.KeptStorage) }) {
                            Text("Manage kept")
                        }
                    }
                    if (!summary.isEmpty) {
                        OutlinedButton(onClick = { confirmRemoveAll = true }) {
                            Text("Remove all")
                        }
                    }
                }
            }
        }
    }

    if (confirmRemoveAll) {
        ConfirmDialog(
            title = "Remove all from this phone?",
            text = "The songs stay on the music server; they just won't play without it.",
            confirm = "Remove all",
            onDismiss = { confirmRemoveAll = false },
        ) {
            server.clearAllKept()
            ui.toast("Removed all kept music from this phone")
        }
    }
}

/** Dedicated "Kept on this phone" screen: phone storage bar + per-item list with Remove buttons. */
@Composable
fun KeptStorageScreen(ui: Ui, lib: Library) {
    val server = ui.app.server ?: run {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "Connect to a music server to keep music on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val off by server.offline.collectAsStateWithLifecycle()
    val playlists = ui.app.allPlaylists()
    val summary = remember(off, lib, playlists) { KeptStorageStats.build(off, lib, playlists) }
    var sort by rememberSaveable { mutableStateOf(KeptSort.LARGEST) }
    val sorted = remember(summary, sort) { summary.sortedItems(sort) }

    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "header") {
            KeptStorageCard(ui = ui, lib = lib, showManageButton = false)
        }
        if (sorted.isNotEmpty()) {
            item(key = "sort") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KeptSort.entries.forEach { option ->
                        FilterChip(
                            selected = sort == option,
                            onClick = { sort = option },
                            label = { Text(option.label) },
                        )
                    }
                }
            }
            items(sorted, key = { "${it.kind}:${it.id}" }) { item ->
                KeptItemRow(
                    item = item,
                    lib = lib,
                    onOpen = {
                        when (item.kind) {
                            KeptItemKind.ALBUM -> ui.open(Screen.AlbumPage(item.id))
                            KeptItemKind.PLAYLIST -> ui.open(Screen.PlaylistPage(item.id))
                        }
                    },
                    onRemove = {
                        when (item.kind) {
                            KeptItemKind.ALBUM -> server.unkeepAlbums(listOf(item.id))
                            KeptItemKind.PLAYLIST -> server.unkeepPlaylist(item.id)
                        }
                        ui.showMessage("Removed ${item.title} from this phone", actionLabel = "Undo", duration = SnackbarDuration.Long) {
                            when (item.kind) {
                                KeptItemKind.ALBUM -> server.keepAlbums(listOf(item.id))
                                KeptItemKind.PLAYLIST -> server.keepPlaylist(item.id)
                            }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
        } else {
            item(key = "empty") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Albums and playlists you keep on this phone will appear here with their size.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun KeptItemRow(
    item: KeptItemStat,
    lib: Library,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val coverAlbum = remember(item.id, item.coverTrack) {
        when (item.kind) {
            KeptItemKind.ALBUM -> lib.album(item.id)
            KeptItemKind.PLAYLIST -> item.coverTrack?.let { lib.albumOf(it) }
        }
    }
    val songLine = if (item.readySongs < item.totalSongs) {
        "${item.readySongs}/${item.totalSongs} songs downloaded"
    } else {
        plural(item.totalSongs, "song")
    }
    val sub = listOfNotNull(
        item.subtitle.takeIf { it.isNotBlank() },
        songLine,
    ).joinToString(" · ")

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
    ) {
        AlbumArt(album = coverAlbum, modifier = Modifier.size(48.dp), maxPx = 192)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            KeptStorageStats.formatBytes(item.bytes),
            style = MaterialTheme.typography.labelLarge.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(onClick = onRemove) {
            Icon(
                Icons.Default.DeleteOutline,
                contentDescription = "Remove ${item.title} from phone",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
