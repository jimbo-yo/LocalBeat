@file:OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)

package com.jimboyo.localbeat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jimboyo.localbeat.ambient.AmbientGenre
import com.jimboyo.localbeat.ambient.AmbientInstrument
import com.jimboyo.localbeat.ambient.AmbientRoute
import com.jimboyo.localbeat.ambient.AmbientSoundLayer
import com.jimboyo.localbeat.ambient.AmbientSoundscapePreset
import com.jimboyo.localbeat.ambient.AmbientState
import com.jimboyo.localbeat.ambient.SoundFontInfo
import com.jimboyo.localbeat.ambient.formatPresetLabel
import com.jimboyo.localbeat.server.ServerSoundFontPack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AmbientScreen(ui: Ui) {
    val ctrl = ui.app.ambient
    val state by ctrl.state.collectAsStateWithLifecycle()
    val serverSettings = ui.app.server?.settings?.collectAsStateWithLifecycle()?.value
    val serverEnabled = serverSettings?.enabled == true
    var pendingRemove by remember { mutableStateOf<SoundFontInfo?>(null) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { ctrl.ensureInitialized() }
        if (serverEnabled) ctrl.refreshServerSoundFonts()
    }
    LaunchedEffect(state.soundFonts) {
        val current = pendingRemove ?: return@LaunchedEffect
        if (state.soundFonts.none { it.fileName == current.fileName }) {
            pendingRemove = null
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!state.available) {
            item {
                BannerCard(
                    text = "Background native audio library isn't included in this build.",
                    isError = true,
                    onDismiss = null,
                )
            }
        }

        state.error?.let { err ->
            item {
                BannerCard(text = err, isError = true, onDismiss = ctrl::clearError)
            }
        }

        state.notice?.let { note ->
            item {
                BannerCard(text = note, isError = false, onDismiss = ctrl::clearNotice)
            }
        }

        item { HeroCard(state = state, onTogglePlay = ctrl::togglePlay, onVariation = ctrl::nextVariation) }

        item {
            SectionTitle("Genre")
            Spacer(Modifier.height(6.dp))
            GenreGrid(
                selected = state.genre,
                onSelect = ctrl::setGenre,
            )
        }

        item {
            SectionTitle("Intensity")
            Spacer(Modifier.height(6.dp))
            IntensityCard(
                genre = state.genre,
                intensity = state.intensity,
                intensityLabel = state.status.intensityLabel,
                onChange = ctrl::setIntensity,
            )
        }

        if (state.genre == AmbientGenre.NATURE) {
            item {
                SectionTitle("Soundscapes & noise mixer")
                Spacer(Modifier.height(6.dp))
                NatureMixerCard(
                    layers = state.natureLayers,
                    onApplyPreset = ctrl::applySoundscapePreset,
                    onLayerChange = { layer, level -> ctrl.setSoundLayer(layer, level, persist = false) },
                    onLayerToggle = { layer, level -> ctrl.setSoundLayer(layer, level, persist = true) },
                    onSave = ctrl::saveNatureSettings,
                    onReset = { ctrl.applySoundscapePreset(AmbientSoundscapePreset.OCEAN_WAVES) },
                    onClear = ctrl::clearSoundscape,
                )
            }
        } else {
            item {
                SectionTitle("SoundFonts & instrument mix (${state.genre.label})")
                Spacer(Modifier.height(6.dp))
                SoundFontCard(
                    state = state,
                    serverEnabled = serverEnabled,
                    pendingRemove = pendingRemove,
                    onRequestRemove = { pendingRemove = it },
                    onCancelRemove = { pendingRemove = null },
                    onConfirmRemove = { sf ->
                        pendingRemove = null
                        ctrl.removeSoundFont(sf.fileName)
                    },
                    onImport = ui.importSoundFont,
                    onSelectDefault = ctrl::selectDefaultSoundFont,
                    onSetRoute = ctrl::setInstrumentRoute,
                    onSetPreset = ctrl::setInstrumentPreset,
                    onResetMix = { ctrl.resetMix(state.genre) },
                    onSyncServer = { ctrl.syncWithServer(pullMix = true) },
                    onPushMix = ctrl::pushMixToServer,
                    onPullMix = { ctrl.syncWithServer(pullMix = true) },
                    onDownloadPack = ctrl::downloadServerPack,
                    onToggleAutoSync = ctrl::setAutoSyncWifi,
                )
            }

            item {
                SectionTitle("Nature & Noise backdrop (optional)")
                Spacer(Modifier.height(6.dp))
                NatureBackdropCard(
                    backdropLevel = state.backdropLevel,
                    layers = state.natureLayers,
                    onBackdropChange = { ctrl.setBackdropLevel(it, persist = false) },
                    onBackdropSet = { ctrl.setBackdropLevel(it, persist = true) },
                    onApplyPreset = { preset ->
                        val wasOff = state.backdropLevel <= 0.005f
                        ctrl.applySoundscapePreset(preset)
                        if (wasOff) {
                            ctrl.setBackdropLevel(0.35f, persist = true)
                        }
                    },
                    onSave = ctrl::saveNatureSettings,
                    onOpenFullMixer = { ctrl.setGenre(AmbientGenre.NATURE) },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(Locale.ROOT),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = androidx.compose.ui.unit.TextUnit(1.1f, androidx.compose.ui.unit.TextUnitType.Sp),
    )
}

@Composable
private fun BannerCard(text: String, isError: Boolean, onDismiss: (() -> Unit)?) {
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val content = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (onDismiss != null) {
                TextButton(onClick = onDismiss) { Text("Dismiss", color = content) }
            }
        }
    }
}

@Composable
private fun HeroCard(
    state: AmbientState,
    onTogglePlay: () -> Unit,
    onVariation: () -> Unit,
) {
    val st = state.status
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayPauseButton(
                    playing = state.playing,
                    onClick = onTogglePlay,
                    size = 48.dp,
                    iconSize = 28.dp,
                    enabled = state.available,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (state.playing) "Generating · ${state.genre.label}"
                        else if (state.active) "Paused · ${state.genre.label}"
                        else "Ready · ${state.genre.label}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        st.subtitle(showSection = true),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onVariation,
                    enabled = state.available && state.active,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.SkipNext, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Variation")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Sound: ${st.soundEngine}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GenreGrid(selected: AmbientGenre, onSelect: (AmbientGenre) -> Unit) {
    val rows = AmbientGenre.entries.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (genre in row) {
                    val isSelected = genre == selected
                    Surface(
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            if (isSelected) 1.5.dp else 1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelect(genre) },
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                genre.label,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                genre.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                minLines = 2,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IntensityCard(
    genre: AmbientGenre,
    intensity: Float,
    intensityLabel: String,
    onChange: (Float) -> Unit,
) {
    val presets = if (genre == AmbientGenre.NATURE) {
        listOf(
            "Soft" to 0.15f,
            "Calm" to 0.35f,
            "Natural" to 0.55f,
            "Lively" to 0.75f,
            "Full" to 0.92f,
        )
    } else {
        listOf(
            "Ambient" to 0.15f,
            "Calm" to 0.35f,
            "Steady" to 0.55f,
            "Driving" to 0.75f,
            "Energized" to 0.92f,
        )
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(intensityLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(
                    "(${(intensity * 100f).roundToInt()}%)",
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Slider(
                value = intensity,
                onValueChange = onChange,
                valueRange = 0f..1f,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for ((name, value) in presets) {
                    val active = abs(intensity - value) < 0.04f
                    FilterChip(
                        selected = active,
                        onClick = { onChange(value) },
                        label = { Text(name) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                genre.intensityHint(intensity),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SoundFontCard(
    state: AmbientState,
    serverEnabled: Boolean,
    pendingRemove: SoundFontInfo?,
    onRequestRemove: (SoundFontInfo) -> Unit,
    onCancelRemove: () -> Unit,
    onConfirmRemove: (SoundFontInfo) -> Unit,
    onImport: () -> Unit,
    onSelectDefault: (String?) -> Unit,
    onSetRoute: (AmbientInstrument, AmbientRoute) -> Unit,
    onSetPreset: (AmbientInstrument, Pair<Int, Int>?) -> Unit,
    onResetMix: () -> Unit,
    onSyncServer: () -> Unit,
    onPushMix: () -> Unit,
    onPullMix: () -> Unit,
    onDownloadPack: (String) -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Active: ${state.status.soundEngine}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onImport,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import .sf2")
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("Default sound", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val builtinActive = state.defaultSoundFont == null
                SoundFontChip(
                    label = "Built-in Synth",
                    selected = builtinActive,
                    onClick = { if (!builtinActive) onSelectDefault(null) },
                    onRemove = null,
                )
                for (sf in state.soundFonts) {
                    val active = state.defaultSoundFont == sf.fileName
                    val label = sf.catalog?.shortTag?.takeIf { it.isNotEmpty() }?.let { "${sf.displayName} · $it" } ?: sf.displayName
                    SoundFontChip(
                        label = label,
                        selected = active,
                        onClick = { if (!active) onSelectDefault(sf.fileName) },
                        onRemove = { onRequestRemove(sf) },
                    )
                }
            }

            if (pendingRemove != null) {
                Spacer(Modifier.height(10.dp))
                val sizeMb = String.format(Locale.US, "%.1f MB", pendingRemove.sizeBytes / (1024.0 * 1024.0))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(
                            "Remove ${pendingRemove.displayName} ($sizeMb) from LocalBeat's SoundFont library?",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            OutlinedButton(onClick = onCancelRemove) { Text("Cancel") }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { onConfirmRemove(pendingRemove) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                            ) {
                                Text("Remove")
                            }
                        }
                    }
                }
            }

            if (serverEnabled) {
                ServerSyncBlock(
                    state = state,
                    onSyncServer = onSyncServer,
                    onPushMix = onPushMix,
                    onPullMix = onPullMix,
                    onDownloadPack = onDownloadPack,
                    onToggleAutoSync = onToggleAutoSync,
                )
            }

            val genreInsts = state.genre.instruments
            if (genreInsts.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Electronic uses pure-Rust DSP synthesis — SoundFonts apply to Classical, Jazz & Rock.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (state.soundFonts.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(10.dp))
                val anyOverride = genreInsts.any {
                    (state.routes[it.key] ?: AmbientRoute.Default) != AmbientRoute.Default ||
                        state.presets.containsKey(it.key)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Mix instruments",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (anyOverride) {
                        TextButton(onClick = onResetMix) { Text("Reset mix") }
                    }
                }
                Spacer(Modifier.height(6.dp))
                val defaultGm = state.soundFonts.firstOrNull { it.catalog?.isGm == true }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (inst in genreInsts) {
                        InstrumentMixRow(
                            inst = inst,
                            state = state,
                            defaultGm = defaultGm,
                            onSetRoute = { onSetRoute(inst, it) },
                            onSetPreset = { onSetPreset(inst, it) },
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Import one or more .sf2 files above to swap instrument voices (or layer multiple packs).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SoundFontChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    val play = LocalPlayColors.current
    val bg = if (selected) play.fill else MaterialTheme.colorScheme.surfaceContainerHigh
    val fg = if (selected) play.onFill else MaterialTheme.colorScheme.onSurface
    val border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

    Surface(
        color = bg,
        contentColor = fg,
        shape = RoundedCornerShape(16.dp),
        border = border,
    ) {
        Row(
            modifier = Modifier.clickable(onClick = onClick).padding(start = 12.dp, end = if (onRemove != null) 4.dp else 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onRemove != null) {
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(22.dp),
                ) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Remove SoundFont",
                        modifier = Modifier.size(14.dp),
                        tint = fg.copy(alpha = 0.78f),
                    )
                }
            }
        }
    }
}

@Composable
private fun InstrumentMixRow(
    inst: AmbientInstrument,
    state: AmbientState,
    defaultGm: SoundFontInfo?,
    onSetRoute: (AmbientRoute) -> Unit,
    onSetPreset: (Pair<Int, Int>?) -> Unit,
) {
    val route = state.routes[inst.key] ?: AmbientRoute.Default
    val defaultResolved = state.soundFonts.firstOrNull { it.fileName == state.defaultSoundFont }?.let { active ->
        val c = active.catalog
        if (c == null || c.isGm || c.matchedFor(inst) != null) active else defaultGm
    }
    val defaultLabel = defaultResolved?.let { "Default (${it.displayName})" } ?: "Default (Built-in)"
    val effectiveSf = when (route) {
        AmbientRoute.Builtin -> null
        AmbientRoute.Default -> defaultResolved
        is AmbientRoute.SoundFont -> state.soundFonts.firstOrNull { it.fileName == route.fileName }
    }

    val routeLabel = when (route) {
        AmbientRoute.Default -> defaultLabel
        AmbientRoute.Builtin -> "Built-in Synth"
        is AmbientRoute.SoundFont -> state.soundFonts.firstOrNull { it.fileName == route.fileName }?.displayName ?: route.fileName
    }

    var routeExpanded by remember { mutableStateOf(false) }
    var presetExpanded by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(inst.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                SelectorButton(label = routeLabel, enabled = true) { routeExpanded = true }
                DropdownMenu(expanded = routeExpanded, onDismissRequest = { routeExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(defaultLabel) },
                        onClick = {
                            routeExpanded = false
                            onSetRoute(AmbientRoute.Default)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Built-in Synth") },
                        onClick = {
                            routeExpanded = false
                            onSetRoute(AmbientRoute.Builtin)
                        },
                    )
                    val native = state.soundFonts.filter { it.matchedFor(inst) != null }
                    val others = state.soundFonts.filter { it.matchedFor(inst) == null }
                    for (sf in native) {
                        val presetName = sf.matchedFor(inst)?.name.orEmpty()
                        DropdownMenuItem(
                            text = { Text("${sf.displayName} — $presetName") },
                            onClick = {
                                routeExpanded = false
                                onSetRoute(AmbientRoute.SoundFont(sf.fileName))
                            },
                        )
                    }
                    for (sf in others) {
                        DropdownMenuItem(
                            text = { Text("${sf.displayName} (other)") },
                            onClick = {
                                routeExpanded = false
                                onSetRoute(AmbientRoute.SoundFont(sf.fileName))
                            },
                        )
                    }
                }
            }

            Box(Modifier.weight(1.1f)) {
                val presetList = effectiveSf?.presetsFor(inst).orEmpty()
                val autoPreset = effectiveSf?.defaultPresetFor(inst)
                val autoLabel = autoPreset?.let { "Auto (${it.name})" } ?: "Auto"
                val curOverride = state.presets[inst.key]
                val presetLabel = when {
                    effectiveSf == null -> "Built-in Synth"
                    curOverride == null -> autoLabel
                    else -> presetList
                        .firstOrNull { it.bank == curOverride.first && it.patch == curOverride.second }
                        ?.let { formatPresetLabel(it.bank, it.patch, it.name) }
                        ?: formatPresetLabel(curOverride.first, curOverride.second, "Custom")
                }
                SelectorButton(
                    label = presetLabel,
                    enabled = effectiveSf != null,
                    onClick = { presetExpanded = true },
                )
                if (effectiveSf != null) {
                    DropdownMenu(expanded = presetExpanded, onDismissRequest = { presetExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(autoLabel) },
                            onClick = {
                                presetExpanded = false
                                onSetPreset(null)
                            },
                        )
                        for (pr in presetList) {
                            DropdownMenuItem(
                                text = { Text(formatPresetLabel(pr.bank, pr.patch, pr.name)) },
                                onClick = {
                                    presetExpanded = false
                                    onSetPreset(pr.bank to pr.patch)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectorButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (enabled) 1f else 0.5f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (enabled) {
                Icon(
                    Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ServerSyncBlock(
    state: AmbientState,
    onSyncServer: () -> Unit,
    onPushMix: () -> Unit,
    onPullMix: () -> Unit,
    onDownloadPack: (String) -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
) {
    val busy = state.syncing || state.downloadingPack != null
    Spacer(Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text("Auto-sync on Wi-Fi", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                "Fetch the Studio mix on unmetered Wi-Fi. Packs download only when you tap them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = state.autoSyncWifi, onCheckedChange = onToggleAutoSync)
    }
    Spacer(Modifier.height(8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedButton(onClick = onSyncServer, enabled = !busy) {
            Text(if (state.syncing) "Syncing…" else "Sync now")
        }
        OutlinedButton(onClick = onPushMix, enabled = !busy) { Text("Push mix") }
        OutlinedButton(onClick = onPullMix, enabled = !busy) { Text("Pull mix") }
    }
    if (state.downloadingPack != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Downloading ${state.downloadingPack}…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(
            progress = { state.downloadProgress },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val localNames = state.soundFonts.map { it.fileName }.toSet()
    val missing: List<ServerSoundFontPack> = state.serverPacks.filter { it.name !in localNames }
    if (missing.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Available on server",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (pack in missing) {
                val mb = String.format(Locale.US, "%.1f MB", pack.size / (1024.0 * 1024.0))
                val label = "${pack.name.removeSuffix(".sf2").removeSuffix(".SF2")} ($mb)"
                OutlinedButton(
                    onClick = { onDownloadPack(pack.name) },
                    enabled = !busy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(label)
                }
            }
        }
    }
}

@Composable
private fun NatureMixerCard(
    layers: Map<String, Float>,
    onApplyPreset: (AmbientSoundscapePreset) -> Unit,
    onLayerChange: (AmbientSoundLayer, Float) -> Unit,
    onLayerToggle: (AmbientSoundLayer, Float) -> Unit,
    onSave: () -> Unit,
    onReset: () -> Unit,
    onClear: () -> Unit,
) {
    val summary = AmbientSoundscapePreset.describeMix(layers)
    val activePreset = AmbientSoundscapePreset.matchingPreset(layers)
    val anyActive = layers.values.any { it > 0.005f }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Active: $summary",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onClear, enabled = anyActive) {
                    Text("Clear")
                }
                OutlinedButton(
                    onClick = onReset,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Reset")
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "Presets",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (preset in AmbientSoundscapePreset.entries) {
                    FilterChip(
                        selected = activePreset == preset,
                        onClick = { onApplyPreset(preset) },
                        label = { Text(preset.label) },
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            Text(
                "Nature sounds",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (layer in AmbientSoundLayer.NATURE) {
                    NatureLayerRow(
                        layer = layer,
                        level = (layers[layer.key] ?: 0f).coerceIn(0f, 1f),
                        onChange = { onLayerChange(layer, it) },
                        onToggle = { onLayerToggle(layer, it) },
                        onSave = onSave,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            Text(
                "Colored noise",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (layer in AmbientSoundLayer.NOISE) {
                    NatureLayerRow(
                        layer = layer,
                        level = (layers[layer.key] ?: 0f).coerceIn(0f, 1f),
                        onChange = { onLayerChange(layer, it) },
                        onToggle = { onLayerToggle(layer, it) },
                        onSave = onSave,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "Blend multiple layers freely — Intensity shapes brightness, storm activity, and wind energy.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NatureLayerRow(
    layer: AmbientSoundLayer,
    level: Float,
    onChange: (Float) -> Unit,
    onToggle: (Float) -> Unit,
    onSave: () -> Unit,
) {
    val active = level > 0.005f
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FilterChip(
                selected = active,
                onClick = { onToggle(if (active) 0f else 0.75f) },
                label = { Text(layer.label) },
            )
            Text(
                if (active) "${(level * 100f).roundToInt()}%" else "Off",
                style = MaterialTheme.typography.bodyMedium.tabular(),
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            layer.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = level,
            onValueChange = onChange,
            onValueChangeFinished = onSave,
            valueRange = 0f..1f,
        )
    }
}

@Composable
private fun NatureBackdropCard(
    backdropLevel: Float,
    layers: Map<String, Float>,
    onBackdropChange: (Float) -> Unit,
    onBackdropSet: (Float) -> Unit,
    onApplyPreset: (AmbientSoundscapePreset) -> Unit,
    onSave: () -> Unit,
    onOpenFullMixer: () -> Unit,
) {
    val backdropPresets = remember {
        listOf(
            AmbientSoundscapePreset.OCEAN_WAVES,
            AmbientSoundscapePreset.STEADY_RAIN,
            AmbientSoundscapePreset.RAIN_ON_ROOF,
            AmbientSoundscapePreset.INDOOR_STORM,
            AmbientSoundscapePreset.TIN_ROOF_RAIN,
            AmbientSoundscapePreset.THUNDERSTORM,
            AmbientSoundscapePreset.FOREST_BREEZE,
            AmbientSoundscapePreset.MOUNTAIN_STREAM,
            AmbientSoundscapePreset.COZY_FIREPLACE,
            AmbientSoundscapePreset.PINK_NOISE,
            AmbientSoundscapePreset.BROWN_NOISE,
            AmbientSoundscapePreset.WHITE_NOISE,
        )
    }
    val active = backdropLevel > 0.005f
    val summary = AmbientSoundscapePreset.describeMix(layers)
    val activePreset = AmbientSoundscapePreset.matchingPreset(layers)
    val statusText = if (active) {
        "$summary · ${(backdropLevel * 100f).roundToInt()}%"
    } else {
        "Off"
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    statusText,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onOpenFullMixer,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Full mixer")
                }
            }
            Slider(
                value = backdropLevel.coerceIn(0f, 1f),
                onValueChange = onBackdropChange,
                onValueChangeFinished = onSave,
                valueRange = 0f..1f,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = !active,
                    onClick = { onBackdropSet(0f) },
                    label = { Text("Off") },
                )
                for (preset in backdropPresets) {
                    FilterChip(
                        selected = active && activePreset == preset,
                        onClick = { onApplyPreset(preset) },
                        label = { Text(preset.label) },
                    )
                }
            }
        }
    }
}
