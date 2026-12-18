package com.jimboyo.localbeat.server

import org.junit.Assert.assertEquals
import org.junit.Test

class SubsonicSoundFontsTest {
    @Test
    fun ambientMixRoundTripsThroughJson() {
        val mix = ServerAmbientMix(
            defaultSoundFont = "WarmGrand.sf2",
            routes = mapOf("strings" to "builtin", "piano" to "WarmGrand.sf2"),
            presets = mapOf("jazz_piano" to (0 to 4), "rock_drums" to (128 to 16)),
            changed = 1700000123L,
        )
        val json = SubsonicApi.encodeAmbientMix(mix)
        val parsed = SubsonicApi.parseAmbientMix(json)
        assertEquals(mix, parsed)
    }
}
