package com.jimboyo.localbeat.ambient

import com.jimboyo.localbeat.server.ServerSoundFontPack
import org.json.JSONObject
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AmbientInstrument(
    val key: String,
    val label: String,
    val isDrum: Boolean = false,
) {
    PIANO("piano", "Piano"),
    STRINGS("strings", "Strings"),
    CELLO("cello", "Cello"),
    HARP("harp", "Harp"),
    JAZZ_PIANO("jazz_piano", "Jazz Piano"),
    UPRIGHT_BASS("upright_bass", "Upright Bass"),
    VIBRAPHONE("vibraphone", "Vibraphone"),
    JAZZ_DRUMS("jazz_drums", "Brushed Drums", isDrum = true),
    ROCK_GUITAR("rock_guitar", "Rhythm Guitar"),
    ROCK_LEAD("rock_lead", "Lead Guitar"),
    ROCK_BASS("rock_bass", "Electric Bass"),
    ROCK_DRUMS("rock_drums", "Rock Drums", isDrum = true);

    companion object {
        fun fromKey(key: String): AmbientInstrument? = entries.firstOrNull { it.key == key }
    }
}

enum class AmbientGenre(
    val id: Int,
    val label: String,
    val description: String,
    val instruments: List<AmbientInstrument>,
) {
    CLASSICAL(
        0,
        "Classical",
        "Piano, strings & cello · Voice-led chamber to minimalist",
        listOf(AmbientInstrument.PIANO, AmbientInstrument.STRINGS, AmbientInstrument.CELLO, AmbientInstrument.HARP),
    ),
    JAZZ(
        1,
        "Jazz",
        "Piano, upright bass, vibraphone & brushes · Swung standards to cool lounge",
        listOf(AmbientInstrument.JAZZ_PIANO, AmbientInstrument.UPRIGHT_BASS, AmbientInstrument.VIBRAPHONE, AmbientInstrument.JAZZ_DRUMS),
    ),
    ROCK(
        2,
        "Rock",
        "Clean & overdriven guitar, bass & drums · Post-rock to driving grooves",
        listOf(AmbientInstrument.ROCK_GUITAR, AmbientInstrument.ROCK_LEAD, AmbientInstrument.ROCK_BASS, AmbientInstrument.ROCK_DRUMS),
    ),
    ELECTRONIC(
        3,
        "Electronic",
        "Warm pads, arpeggios & groove · Pure DSP synthesis",
        emptyList(),
    ),
    NATURE(
        4,
        "Nature & Noise",
        "White, pink & brown noise, ocean waves, rain, wind, stream & fireplace",
        emptyList(),
    );

    fun intensityHint(intensity: Float): String {
        val i = intensity.coerceIn(0f, 1f)
        return when (this) {
            CLASSICAL -> when {
                i < 0.30f -> "Sparse solo piano & soft cello · Slow Adagio with open breathing space"
                i < 0.68f -> "Flowing piano arpeggios, warm strings & lyrical melody · Moderato chamber feel"
                else -> "Energetic minimalist ostinatos, harp accents & full string swells · Allegro"
            }
            JAZZ -> when {
                i < 0.30f -> "Late-night solo piano, sparse upright bass & dreamy vibraphone · Slow ballad"
                i < 0.68f -> "Swung cool jazz trio · Rootless comping, walking bass & brushed ride groove"
                else -> "Upbeat swing quartet · Energetic walking bass, syncopated comping & active vibes"
            }
            ROCK -> when {
                i < 0.30f -> "Atmospheric post-rock · Clean delayed guitar arpeggios & warm bass swells"
                i < 0.66f -> "Classic & indie rock groove · Steady backbeat, driving 8th bass & melodic riffs"
                else -> "Driving rock · Overdriven riffs, energetic drum fills & pentatonic lead guitar"
            }
            ELECTRONIC -> when {
                i < 0.30f -> "Beatless drifting analog pads, warm sub drone & spaced plucks"
                i < 0.65f -> "Soft downtempo groove, gentle sidechain pads & delayed pluck arpeggios"
                else -> "Driving melodic four-on-the-floor pulse, bright resonant sweeps & crisp hats"
            }
            NATURE -> when {
                i < 0.30f -> "Hushed & distant · Mellow warmth with gentle air and soft horizons"
                i < 0.68f -> "Natural acoustic balance · Rolling surf, steady rainfall & organic detail"
                else -> "Rich & lively atmosphere · Brisk wind, vivid crests, crackles & deep storm presence"
            }
        }
    }

    companion object {
        fun fromId(id: Int): AmbientGenre = entries.firstOrNull { it.id == id } ?: CLASSICAL
    }
}

enum class AmbientSoundLayer(
    val key: String,
    val label: String,
    val shortLabel: String,
    val description: String,
    val isNoise: Boolean,
) {
    OCEAN(
        "ocean",
        "Ocean Waves",
        "Ocean",
        "Rolling surf swells, crests, and receding shoreline foam",
        isNoise = false,
    ),
    RAIN(
        "rain",
        "Outdoor Rain",
        "Rain",
        "Open-air rainfall with crisp foreground droplet splashes",
        isNoise = false,
    ),
    ROOF_RAIN(
        "roof_rain",
        "Roof & Window Rain",
        "Roof Rain",
        "Cozy indoor rain with glass windowpane taps, shingled roof knocks & eaves drips",
        isNoise = false,
    ),
    TIN_ROOF_RAIN(
        "tin_roof_rain",
        "Tin Roof Rain",
        "Tin Roof",
        "Rhythmic raindrop patter drumming on a resonant metal porch roof",
        isNoise = false,
    ),
    THUNDER(
        "thunder",
        "Distant Thunder",
        "Thunder",
        "Rolling storm booms, branched sky cracks, and staggered horizon echoes",
        isNoise = false,
    ),
    WIND(
        "wind",
        "Forest Wind",
        "Wind",
        "Sweeping gusts through canopy foliage without harsh whistling",
        isNoise = false,
    ),
    STREAM(
        "stream",
        "Mountain Stream",
        "Stream",
        "Flowing creek water with subtle natural bubbles",
        isNoise = false,
    ),
    FIREPLACE(
        "fireplace",
        "Fireplace",
        "Fireplace",
        "Warm hearth flame roar with crisp ember crackles",
        isNoise = false,
    ),
    WHITE_NOISE(
        "white_noise",
        "White Noise",
        "White",
        "Flat-spectrum noise for crisp acoustic masking",
        isNoise = true,
    ),
    PINK_NOISE(
        "pink_noise",
        "Pink Noise",
        "Pink",
        "Natural -3 dB/octave balanced noise (warm & even)",
        isNoise = true,
    ),
    BROWN_NOISE(
        "brown_noise",
        "Brown Noise",
        "Brown",
        "Deep -6 dB/octave low-frequency rumble",
        isNoise = true,
    );

    companion object {
        val NATURE: List<AmbientSoundLayer> = entries.filter { !it.isNoise }
        val NOISE: List<AmbientSoundLayer> = entries.filter { it.isNoise }
        fun fromKey(key: String): AmbientSoundLayer? = entries.firstOrNull { it.key == key }
    }
}

enum class AmbientSoundscapePreset(
    val key: String,
    val label: String,
    val levels: Map<String, Float>,
) {
    OCEAN_WAVES("ocean_waves", "Ocean Waves", mapOf("ocean" to 1.0f, "wind" to 0.16f)),
    STEADY_RAIN("steady_rain", "Steady Rain", mapOf("rain" to 1.0f, "wind" to 0.14f)),
    RAIN_ON_ROOF("rain_on_roof", "Rain on Roof", mapOf("roof_rain" to 1.0f, "wind" to 0.14f)),
    INDOOR_STORM("indoor_storm", "Indoor Storm", mapOf("roof_rain" to 0.90f, "thunder" to 0.95f, "wind" to 0.22f)),
    TIN_ROOF_RAIN("tin_roof_rain", "Tin Roof Rain", mapOf("tin_roof_rain" to 1.0f, "thunder" to 0.30f, "wind" to 0.12f)),
    THUNDERSTORM("thunderstorm", "Thunderstorm", mapOf("rain" to 0.85f, "thunder" to 0.85f, "wind" to 0.30f)),
    FOREST_BREEZE("forest_breeze", "Forest Breeze", mapOf("wind" to 0.90f, "stream" to 0.32f)),
    MOUNTAIN_STREAM("mountain_stream", "Mountain Stream", mapOf("stream" to 1.0f, "wind" to 0.18f)),
    COZY_FIREPLACE("cozy_fireplace", "Cozy Fireplace", mapOf("fireplace" to 1.0f, "wind" to 0.10f)),
    RAIN_AND_FIREPLACE("rain_and_fireplace", "Rain & Fire", mapOf("roof_rain" to 0.72f, "fireplace" to 0.78f, "thunder" to 0.28f)),
    WHITE_NOISE("white_noise", "White Noise", mapOf("white_noise" to 1.0f)),
    PINK_NOISE("pink_noise", "Pink Noise", mapOf("pink_noise" to 1.0f)),
    BROWN_NOISE("brown_noise", "Brown Noise", mapOf("brown_noise" to 1.0f));

    companion object {
        fun fromKey(key: String): AmbientSoundscapePreset? = entries.firstOrNull { it.key == key }

        fun matchingPreset(layers: Map<String, Float>): AmbientSoundscapePreset? =
            entries.firstOrNull { preset ->
                AmbientSoundLayer.entries.all { layer ->
                    abs((layers[layer.key] ?: 0f) - (preset.levels[layer.key] ?: 0f)) <= 0.025f
                }
            }

        fun describeMix(layers: Map<String, Float>): String {
            matchingPreset(layers)?.let { return it.label }
            val active = AmbientSoundLayer.entries
                .mapNotNull { layer ->
                    val v = layers[layer.key] ?: 0f
                    if (v > 0.015f) layer to v else null
                }
                .sortedWith(
                    compareByDescending<Pair<AmbientSoundLayer, Float>> { it.second }
                        .thenBy { it.first.ordinal }
                )
            return when (active.size) {
                0 -> "Silent"
                1 -> active[0].first.label
                2 -> "${active[0].first.shortLabel} + ${active[1].first.shortLabel}"
                else -> "${active[0].first.shortLabel} + ${active[1].first.shortLabel} +${active.size - 2}"
            }
        }
    }
}

sealed interface AmbientRoute {
    data object Default : AmbientRoute
    data object Builtin : AmbientRoute
    data class SoundFont(val fileName: String) : AmbientRoute
}

data class AmbientPreset(
    val bank: Int,
    val patch: Int,
    val name: String,
)

fun formatPresetLabel(bank: Int, patch: Int, name: String): String = when (bank) {
    0 -> String.format(Locale.US, "%03d: %s", patch, name)
    128 -> String.format(Locale.US, "Kit %03d: %s", patch, name)
    else -> String.format(Locale.US, "%d:%03d %s", bank, patch, name)
}

data class SoundFontCatalogData(
    val isGm: Boolean,
    val shortTag: String,
    val summary: String,
    val matched: Map<String, AmbientPreset>,
    val presets: List<AmbientPreset>,
) {
    fun matchedFor(inst: AmbientInstrument): AmbientPreset? = matched[inst.key]

    fun defaultPresetFor(inst: AmbientInstrument): AmbientPreset? {
        matched[inst.key]?.let { return it }
        return if (inst.isDrum) {
            presets.firstOrNull { it.bank == 128 }
        } else {
            presets.firstOrNull { it.bank != 128 } ?: presets.firstOrNull()
        }
    }

    fun presetsFor(inst: AmbientInstrument): List<AmbientPreset> {
        val filtered = presets.filter { if (inst.isDrum) it.bank == 128 else it.bank != 128 }
        return filtered.ifEmpty { presets }
    }
}

data class SoundFontInfo(
    val file: File,
    val fileName: String,
    val displayName: String,
    val sizeBytes: Long,
    val catalog: SoundFontCatalogData?,
) {
    fun matchedFor(inst: AmbientInstrument): AmbientPreset? = catalog?.matchedFor(inst)
    fun defaultPresetFor(inst: AmbientInstrument): AmbientPreset? = catalog?.defaultPresetFor(inst)
    fun presetsFor(inst: AmbientInstrument): List<AmbientPreset> = catalog?.presetsFor(inst).orEmpty()
}

data class AmbientStatus(
    val genre: AmbientGenre = AmbientGenre.CLASSICAL,
    val intensity: Float = 0.40f,
    val intensityLabel: String = "Calm",
    val keyName: String = "D minor",
    val bpm: Float = 84f,
    val section: String = "Intro",
    val soundEngine: String = "Built-in Synth",
    val soundFontLoaded: String? = null,
    val usingSoundFont: Boolean = false,
) {
    fun subtitle(showSection: Boolean = false): String {
        val lead = if (showSection) section else intensityLabel
        return if (bpm > 0f) {
            "$lead · $keyName · ${bpm.roundToInt()} BPM"
        } else {
            "$lead · $keyName"
        }
    }
}

data class SoundscapeSnapshot(
    val preset: String?,
    val summary: String,
    val backdrop: Float,
    val layers: Map<String, Float>,
)

data class AmbientState(
    val available: Boolean = true,
    val active: Boolean = false,
    val playing: Boolean = false,
    val genre: AmbientGenre = AmbientGenre.CLASSICAL,
    val intensity: Float = 0.40f,
    val status: AmbientStatus = AmbientStatus(),
    val soundFonts: List<SoundFontInfo> = emptyList(),
    val defaultSoundFont: String? = null,
    val routes: Map<String, AmbientRoute> = emptyMap(),
    val presets: Map<String, Pair<Int, Int>> = emptyMap(),
    val natureLayers: Map<String, Float> = AmbientSoundscapePreset.OCEAN_WAVES.levels,
    val backdropLevel: Float = 0f,
    val autoSyncWifi: Boolean = true,
    val serverPacks: List<ServerSoundFontPack> = emptyList(),
    val syncing: Boolean = false,
    val downloadingPack: String? = null,
    val downloadProgress: Float = 0f,
    val error: String? = null,
    val notice: String? = null,
)

fun parseStatusJson(raw: String, fallbackGenre: AmbientGenre = AmbientGenre.CLASSICAL, fallbackIntensity: Float = 0.40f): AmbientStatus {
    if (raw.isBlank()) return AmbientStatus(genre = fallbackGenre, intensity = fallbackIntensity)
    val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return AmbientStatus(genre = fallbackGenre, intensity = fallbackIntensity)
    if (obj.length() == 0) return AmbientStatus(genre = fallbackGenre, intensity = fallbackIntensity)
    val genre = if (obj.has("genre_id")) AmbientGenre.fromId(obj.optInt("genre_id", fallbackGenre.id)) else fallbackGenre
    val loaded = obj.optString("soundfont_loaded", "").ifBlank { null }
    return AmbientStatus(
        genre = genre,
        intensity = obj.optDouble("intensity", fallbackIntensity.toDouble()).toFloat(),
        intensityLabel = obj.optString("intensity_label", "Calm"),
        keyName = obj.optString("key_name", "D minor"),
        bpm = obj.optDouble("bpm", 84.0).toFloat(),
        section = obj.optString("section", "Intro"),
        soundEngine = obj.optString("sound_engine", "Built-in Synth"),
        soundFontLoaded = loaded,
        usingSoundFont = obj.optBoolean("using_soundfont", false),
    )
}

fun parseInspectJson(raw: String): Result<SoundFontCatalogData> {
    val obj = runCatching { JSONObject(raw) }.getOrElse { return Result.failure(it) }
    if (!obj.optBoolean("ok", false)) {
        return Result.failure(IllegalStateException(obj.optString("error", "Couldn't inspect SoundFont")))
    }
    val cat = obj.optJSONObject("catalog") ?: return Result.failure(IllegalStateException("Missing catalog"))
    val matchedObj = cat.optJSONObject("matched")
    val matched = buildMap {
        if (matchedObj != null) {
            for (k in matchedObj.keys()) {
                val p = matchedObj.optJSONObject(k) ?: continue
                put(k, AmbientPreset(p.optInt("bank"), p.optInt("patch"), p.optString("name")))
            }
        }
    }
    val presetsArr = cat.optJSONArray("presets")
    val presets = buildList {
        if (presetsArr != null) {
            for (i in 0 until presetsArr.length()) {
                val p = presetsArr.optJSONObject(i) ?: continue
                add(AmbientPreset(p.optInt("bank"), p.optInt("patch"), p.optString("name")))
            }
        }
    }
    return Result.success(
        SoundFontCatalogData(
            isGm = cat.optBoolean("is_gm", false),
            shortTag = cat.optString("short_tag", ""),
            summary = cat.optString("summary", ""),
            matched = matched,
            presets = presets,
        )
    )
}

fun parseKeyResultJson(raw: String): Result<String> {
    val obj = runCatching { JSONObject(raw) }.getOrElse { return Result.failure(it) }
    return if (obj.optBoolean("ok", false)) {
        Result.success(obj.optString("key", ""))
    } else {
        Result.failure(IllegalStateException(obj.optString("error", "SoundFont error")))
    }
}

fun parseSoundscapeJson(raw: String): SoundscapeSnapshot? {
    if (raw.isBlank()) return null
    val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    if (obj.length() == 0) return null
    val preset = if (obj.isNull("preset")) null else obj.optString("preset", "").ifBlank { null }
    val summary = obj.optString("summary", "")
    val backdrop = obj.optDouble("backdrop", 0.0).toFloat().coerceIn(0f, 1f)
    val layersObj = obj.optJSONObject("layers")
    val layers = buildMap {
        if (layersObj != null) {
            for (k in layersObj.keys()) {
                val v = layersObj.optDouble(k, 0.0).toFloat()
                if (v.isFinite()) {
                    put(k, v.coerceIn(0f, 1f))
                }
            }
        }
    }
    return SoundscapeSnapshot(
        preset = preset,
        summary = summary,
        backdrop = backdrop,
        layers = layers,
    )
}
