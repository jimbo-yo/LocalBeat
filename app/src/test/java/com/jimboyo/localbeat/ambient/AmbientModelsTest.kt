package com.jimboyo.localbeat.ambient

import com.jimboyo.localbeat.server.ServerAmbientMix
import com.jimboyo.localbeat.server.ServerSoundFontPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientModelsTest {
    @Test
    fun genreFromIdFallsBackToClassical() {
        assertEquals(AmbientGenre.CLASSICAL, AmbientGenre.fromId(0))
        assertEquals(AmbientGenre.JAZZ, AmbientGenre.fromId(1))
        assertEquals(AmbientGenre.ROCK, AmbientGenre.fromId(2))
        assertEquals(AmbientGenre.ELECTRONIC, AmbientGenre.fromId(3))
        assertEquals(AmbientGenre.NATURE, AmbientGenre.fromId(4))
        assertEquals(AmbientGenre.CLASSICAL, AmbientGenre.fromId(99))
    }

    @Test
    fun parseStatusJsonExtractsFieldsAndHandlesInvalidInput() {
        val raw = """
            {
              "genre_id": 2,
              "intensity": 0.72,
              "intensity_label": "Driving",
              "key_name": "E minor",
              "bpm": 116.5,
              "section": "MainA",
              "sound_engine": "Orchestral_HG + GeneralUser",
              "soundfont_loaded": "GeneralUser.sf2",
              "using_soundfont": true
            }
        """.trimIndent()
        val status = parseStatusJson(raw)
        assertEquals(AmbientGenre.ROCK, status.genre)
        assertEquals(0.72f, status.intensity, 0.001f)
        assertEquals("Driving", status.intensityLabel)
        assertEquals("E minor", status.keyName)
        assertEquals(116.5f, status.bpm, 0.01f)
        assertEquals("MainA", status.section)
        assertEquals("Orchestral_HG + GeneralUser", status.soundEngine)
        assertEquals("GeneralUser.sf2", status.soundFontLoaded)
        assertTrue(status.usingSoundFont)

        val fallback = parseStatusJson("not-json", AmbientGenre.JAZZ, 0.55f)
        assertEquals(AmbientGenre.JAZZ, fallback.genre)
        assertEquals(0.55f, fallback.intensity, 0.001f)
    }

    @Test
    fun parseInspectJsonSeparatesDrumAndMelodicPresets() {
        val raw = """
            {
              "ok": true,
              "catalog": {
                "is_gm": true,
                "short_tag": "GM · 4 presets",
                "summary": "General MIDI bank",
                "matched": {
                  "piano": {"bank": 0, "patch": 0, "name": "Concert Grand"},
                  "rock_drums": {"bank": 128, "patch": 16, "name": "Power Kit"}
                },
                "presets": [
                  {"bank": 0, "patch": 0, "name": "Concert Grand"},
                  {"bank": 0, "patch": 4, "name": "Rhodes EP"},
                  {"bank": 128, "patch": 0, "name": "Standard Kit"},
                  {"bank": 128, "patch": 16, "name": "Power Kit"}
                ]
              }
            }
        """.trimIndent()
        val cat = parseInspectJson(raw).getOrThrow()
        assertTrue(cat.isGm)
        assertEquals(0, cat.defaultPresetFor(AmbientInstrument.PIANO)?.patch)
        assertEquals(16, cat.defaultPresetFor(AmbientInstrument.ROCK_DRUMS)?.patch)

        val melodic = cat.presetsFor(AmbientInstrument.JAZZ_PIANO)
        assertEquals(listOf("Concert Grand", "Rhodes EP"), melodic.map { it.name })

        val drums = cat.presetsFor(AmbientInstrument.JAZZ_DRUMS)
        assertEquals(listOf("Standard Kit", "Power Kit"), drums.map { it.name })

        val err = parseInspectJson("""{"ok":false,"error":"bad phdr"}""")
        assertTrue(err.isFailure)
        assertEquals("bad phdr", err.exceptionOrNull()?.message)
    }

    @Test
    fun formatPresetLabelFormatsBanksCleanly() {
        assertEquals("004: Rhodes EP", formatPresetLabel(0, 4, "Rhodes EP"))
        assertEquals("Kit 040: Brush", formatPresetLabel(128, 40, "Brush"))
        assertEquals("8:005 Detuned EP", formatPresetLabel(8, 5, "Detuned EP"))
        assertNotNull(AmbientInstrument.fromKey("rock_lead"))
        assertNull(AmbientInstrument.fromKey("unknown"))
        assertFalse(AmbientInstrument.ROCK_LEAD.isDrum)
        assertTrue(AmbientInstrument.ROCK_DRUMS.isDrum)
    }

    @Test
    fun ambientStateDefaultsAutoSyncWifiOn() {
        val state = AmbientState()
        assertTrue(state.autoSyncWifi)
        assertTrue(state.serverPacks.isEmpty())
        val mix = ServerAmbientMix(defaultSoundFont = "GM.sf2")
        val pack = ServerSoundFontPack("GM.sf2", 1024L, "abc", 10L)
        assertEquals("GM.sf2", mix.defaultSoundFont)
        assertEquals(1024L, pack.size)
    }

    @Test
    fun natureGenreLayersPresetsAndSubtitleWork() {
        assertEquals(8, AmbientSoundLayer.NATURE.size)
        assertEquals(3, AmbientSoundLayer.NOISE.size)
        for (layer in AmbientSoundLayer.entries) {
            assertEquals(layer, AmbientSoundLayer.fromKey(layer.key))
        }
        assertEquals(AmbientSoundLayer.ROOF_RAIN, AmbientSoundLayer.fromKey("roof_rain"))
        assertEquals(AmbientSoundLayer.TIN_ROOF_RAIN, AmbientSoundLayer.fromKey("tin_roof_rain"))
        assertNull(AmbientSoundLayer.fromKey("unknown"))

        for (preset in AmbientSoundscapePreset.entries) {
            assertEquals(preset, AmbientSoundscapePreset.fromKey(preset.key))
            assertEquals(preset, AmbientSoundscapePreset.matchingPreset(preset.levels))
            assertEquals(preset.label, AmbientSoundscapePreset.describeMix(preset.levels))
        }
        assertEquals(AmbientSoundscapePreset.RAIN_ON_ROOF, AmbientSoundscapePreset.fromKey("rain_on_roof"))
        assertEquals(AmbientSoundscapePreset.INDOOR_STORM, AmbientSoundscapePreset.fromKey("indoor_storm"))
        assertEquals(AmbientSoundscapePreset.TIN_ROOF_RAIN, AmbientSoundscapePreset.fromKey("tin_roof_rain"))
        assertEquals("Silent", AmbientSoundscapePreset.describeMix(emptyMap()))
        assertEquals("Outdoor Rain", AmbientSoundscapePreset.describeMix(mapOf("rain" to 0.8f)))
        assertEquals(
            "Rain + Fireplace",
            AmbientSoundscapePreset.describeMix(mapOf("rain" to 0.8f, "fireplace" to 0.5f)),
        )
        assertEquals(
            "Rain + Fireplace +2",
            AmbientSoundscapePreset.describeMix(
                mapOf("rain" to 0.8f, "fireplace" to 0.5f, "wind" to 0.4f, "thunder" to 0.3f)
            ),
        )

        val natureStatus = AmbientStatus(
            genre = AmbientGenre.NATURE,
            intensityLabel = "Calm",
            section = "Natural",
            keyName = "Ocean Waves",
            bpm = 0f,
        )
        assertEquals("Calm · Ocean Waves", natureStatus.subtitle())
        assertEquals("Natural · Ocean Waves", natureStatus.subtitle(showSection = true))

        val musicStatus = AmbientStatus(
            genre = AmbientGenre.CLASSICAL,
            intensityLabel = "Calm",
            section = "MainA",
            keyName = "D minor",
            bpm = 84.2f,
        )
        assertEquals("Calm · D minor · 84 BPM", musicStatus.subtitle())
        assertEquals("MainA · D minor · 84 BPM", musicStatus.subtitle(showSection = true))
    }

    @Test
    fun parseSoundscapeJsonParsesPresetBackdropAndLayers() {
        val raw = """
            {
              "preset": "thunderstorm",
              "summary": "Thunderstorm",
              "backdrop": 0.45,
              "layers": {
                "rain": 0.85,
                "thunder": 0.85,
                "wind": 0.32
              }
            }
        """.trimIndent()
        val snap = parseSoundscapeJson(raw)
        assertNotNull(snap)
        assertEquals("thunderstorm", snap!!.preset)
        assertEquals("Thunderstorm", snap.summary)
        assertEquals(0.45f, snap.backdrop, 0.001f)
        assertEquals(0.85f, snap.layers["rain"] ?: 0f, 0.001f)
        assertNull(parseSoundscapeJson("not-json"))
    }
}
