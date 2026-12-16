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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import com.jimboyo.localbeat.ambient.AmbientState
import com.jimboyo.localbeat.ambient.SoundFontInfo
import com.jimboyo.localbeat.ambient.formatPresetLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AmbientScreen(ui: Ui) {
    val ctrl = ui.app.ambient
    val state by ctrl.state.collectAsStateWithLifecycle()
    var pendingRemove by remember { mutableStateOf<SoundFontInfo?>(null) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { ctrl.ensureInitialized() }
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

        item {
            SectionTitle("SoundFonts & instrument mix (${state.genre.label})")
            Spacer(Modifier.height(6.dp))
            SoundFontCard(
                state = state,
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
            )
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
                        "${st.section} · ${st.keyName} · ${st.bpm.roundToInt()} BPM",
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
    val presets = listOf(
        "Ambient" to 0.15f,
        "Calm" to 0.35f,
        "Steady" to 0.55f,
        "Driving" to 0.75f,
        "Energized" to 0.92f,
    )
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
    pendingRemove: SoundFontInfo?,
    onRequestRemove: (SoundFontInfo) -> Unit,
    onCancelRemove: () -> Unit,
    onConfirmRemove: (SoundFontInfo) -> Unit,
    onImport: () -> Unit,
    onSelectDefault: (String?) -> Unit,
    onSetRoute: (AmbientInstrument, AmbientRoute) -> Unit,
    onSetPreset: (AmbientInstrument, Pair<Int, Int>?) -> Unit,
    onResetMix: () -> Unit,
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
