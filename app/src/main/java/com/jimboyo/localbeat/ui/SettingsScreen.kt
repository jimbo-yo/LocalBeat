package com.jimboyo.localbeat.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jimboyo.localbeat.AppFont
import com.jimboyo.localbeat.BuildConfig
import com.jimboyo.localbeat.ColorStyle
import com.jimboyo.localbeat.ThemeMode
import com.jimboyo.localbeat.audio.RoadNoise
import com.jimboyo.localbeat.library.Library
import com.jimboyo.localbeat.server.KeptStorageStats
import com.jimboyo.localbeat.server.ServerStatus

@Composable
fun SettingsScreen(ui: Ui, lib: Library) {
    val settings = ui.app.settings
    val theme by settings.theme.collectAsStateWithLifecycle()
    val font by settings.font.collectAsStateWithLifecycle()
    val colors by settings.colors.collectAsStateWithLifecycle()
    val scanning by ui.app.library.scanning.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Section("Appearance")
            ThemeMode.entries.forEach { m -> Choice(m.label, theme == m) { settings.setTheme(m) } }

            Section("Colors")
            ColorStyle.entries.forEach { c -> Choice(c.label, colors == c) { settings.setColors(c) } }

            Section("Font")
            AppFont.entries.forEach { f ->
                val family = remember(f) { fontFamily(f) }
                Choice(f.label, font == f, sample = "Sittin’ on Top of the World", style = TextStyle(fontFamily = family, fontSize = 18.sp)) { settings.setFont(f) }
            }

            Section("Sound")
            val eq by ui.app.equalizer.state.collectAsStateWithLifecycle()
            Row(Modifier.fillMaxWidth().clickable { ui.open(Screen.Equalizer) }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.GraphicEq, null, tint = if (eq.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                    Text("Equalizer", style = MaterialTheme.typography.bodyLarge)
                    Text(eqSummary(ui, eq.enabled, eq.gains), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            RoadNoiseSettings(ui)

            ServerSettingsEntry(ui)

            val serverEnabled = ui.app.server?.settings?.collectAsStateWithLifecycle()?.value?.enabled == true
            Section("Library")
            Text(
                "${plural(lib.tracks.size, "song")}, ${plural(lib.albums.size, "album")}, ${plural(lib.artists.size, "artist")} " +
                    if (serverEnabled) "on the music server." else "in Internal Storage/Music.",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = { if (serverEnabled) ui.app.server?.refresh() else { ui.app.library.rescan(); ui.app.server?.refresh() } },
                enabled = !scanning,
                modifier = Modifier.padding(16.dp),
            ) {
                Text(if (serverEnabled) "Refresh library" else if (scanning) "Scanning…" else "Rescan library")
            }

            Section("About")
            androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                LocalBeatMark(40.dp)
                Column(Modifier.padding(start = 14.dp)) {
                    Text("LocalBeat ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                    Text("With LocalBeat Studio (desktop) and LocalBeatServer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Plays music stored on this phone. " +
                    (if (BuildConfig.CONNECTED) "Connected edition: it can also use network features that talk only to " +
                        "your own devices. No accounts with anyone else, no tracking.\n\n"
                    else "No internet access, no accounts, nothing leaves the phone.\n\n") +
                    "Fonts: Figtree, Inter, Nunito Sans and Atkinson Hyperlegible Next, under the SIL Open Font License.",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RoadNoiseSettings(ui: Ui) {
    val store = ui.app.roadNoise
    val state by store.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Road noise compression", style = MaterialTheme.typography.bodyLarge)
        Text(
            "Lifts the quiet parts of a song and holds the loud ones, so music stays audible in the car.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            RoadNoise.entries.forEachIndexed { i, l ->
                SegmentedButton(
                    selected = state.level == l,
                    onClick = { store.choose(l) },
                    shape = SegmentedButtonDefaults.itemShape(i, RoadNoise.entries.size),
                ) { Text(l.label) }
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable { store.setAuto(!state.auto) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text("Turn on with Android Auto", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Road noise compression comes on (${state.lastOn.label}) when Android Auto connects, and goes off after the drive.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = state.auto, onCheckedChange = store::setAuto)
    }
}

@Composable
private fun ServerSettingsEntry(ui: Ui) {
    val server = ui.app.server ?: return
    val settings by server.settings.collectAsStateWithLifecycle()
    val status by server.status.collectAsStateWithLifecycle()
    val off by server.offline.collectAsStateWithLifecycle()

    Section("Music server")
    val serverSubtitle = when {
        !settings.enabled -> "Off"
        status is ServerStatus.Connecting -> "Connecting…"
        status is ServerStatus.Connected -> "Connected · ${(status as ServerStatus.Connected).name}"
        status is ServerStatus.Failed -> (status as ServerStatus.Failed).message
        else -> "Not connected"
    }
    val serverIcon = when {
        !settings.enabled || status is ServerStatus.Failed -> Icons.Default.CloudOff
        status is ServerStatus.Connected -> Icons.Default.Cloud
        else -> Icons.Outlined.Cloud
    }
    Row(
        Modifier.fillMaxWidth().clickable { ui.open(Screen.ServerSettings) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            serverIcon,
            contentDescription = null,
            tint = if (settings.enabled && status is ServerStatus.Connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text("Music server", style = MaterialTheme.typography.bodyLarge)
            Text(
                serverSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (settings.enabled && status is ServerStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(
        Modifier.fillMaxWidth().clickable { ui.open(Screen.KeptStorage) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
            Text("Kept on this phone", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (off.bytes > 0L) KeptStorageStats.formatBytes(off.bytes) else "Nothing kept yet",
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (settings.enabled) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { server.update(settings.copy(useMobileData = !settings.useMobileData)) }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 8.dp)) {
                Text("Use mobile data", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Off: Wi-Fi only — no streaming, downloads, or server traffic on mobile data.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = settings.useMobileData,
                onCheckedChange = { on -> server.update(settings.copy(useMobileData = on)) },
            )
        }
    }
}

@Composable
internal fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
private fun Choice(label: String, selected: Boolean, sample: String? = null, style: TextStyle? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 16.dp)) {
            Text(label, style = style ?: MaterialTheme.typography.bodyLarge)
            if (sample != null) Text(sample, style = (style ?: MaterialTheme.typography.bodyMedium).copy(fontSize = 14.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
