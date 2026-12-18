package com.jimboyo.localbeat.server

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsFromTest {
    @Test fun theSyncedSetWithItsOffset() {
        val r = JSONObject("""{"lyricsList": {"structuredLyrics": [
            {"lang": "xxx", "synced": false, "line": [{"value": "plain"}]},
            {"lang": "xxx", "synced": true, "offset": -100, "line": [{"start": 1100, "value": "One"}, {"start": 62500, "value": "Two"}]}
        ]}}""")
        val l = lyricsFrom(r)!!
        assertTrue(l.synced)
        assertEquals(listOf(1000L to "One", 62_400L to "Two"), l.lines.map { it.startMs to it.text })
    }

    @Test fun plainWhenThatsAllThereIs() {
        val l = lyricsFrom(JSONObject("""{"lyricsList": {"structuredLyrics": [{"synced": false, "line": [{"value": "a"}, {"value": "b"}]}]}}"""))!!
        assertEquals(listOf(null to "a", null to "b"), l.lines.map { it.startMs to it.text })
    }

    @Test fun noneIsNull() {
        assertNull(lyricsFrom(JSONObject("{}")))
        assertNull(lyricsFrom(JSONObject("""{"lyricsList": {}}""")))
        assertNull(lyricsFrom(JSONObject("""{"lyricsList": {"structuredLyrics": []}}""")))
    }
}
