package com.jimboyo.localbeat.ambient

import org.json.JSONObject
import java.io.File
import java.util.Locale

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
        }
    }

    companion object {
        fun fromId(id: Int): AmbientGenre = entries.firstOrNull { it.id == id } ?: CLASSICAL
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
