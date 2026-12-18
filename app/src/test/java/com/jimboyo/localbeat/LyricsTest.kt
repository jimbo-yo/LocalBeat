package com.jimboyo.localbeat

import com.jimboyo.localbeat.tags.Lyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsTest {
    @Test fun syncedLinesHaveTimes() {
        val l = Lyrics.parse("[ar:Radiohead]\n[ti:Karma Police]\n[00:26.78]Karma police\n[00:31.00]Arrest this man\n[00:33.4]He talks in maths\n[01:02.123] \n")!!
        assertTrue(l.synced)
        assertEquals(listOf(26_780L, 31_000L, 33_400L, 62_123L), l.lines.map { it.startMs })
        assertEquals(listOf("Karma police", "Arrest this man", "He talks in maths", ""), l.lines.map { it.text })
    }

    @Test fun aLineWithSeveralTimesIsSungAtEach() {
        val l = Lyrics.parse("[00:10.00][00:40.00]Chorus\r\n[00:20.00]Verse")!!
        assertEquals(listOf(10_000L to "Chorus", 20_000L to "Verse", 40_000L to "Chorus"), l.lines.map { it.startMs to it.text })
    }

    @Test fun offsetMovesTheLyricsSooner() {
        val l = Lyrics.parse("[offset:+500]\n[00:01.00]One\n[00:00.20]Zero")!!
        assertEquals(listOf(0L, 500L), l.lines.map { it.startMs })
    }

    @Test fun plainTextIsKeptAsItIs() {
        val l = Lyrics.parse("\nFirst line\n\nSecond: [not a time]\n\n")!!
        assertFalse(l.synced)
        assertEquals(listOf("First line", "", "Second: [not a time]"), l.lines.map { it.text })
        assertEquals(-1, l.currentLine(10_000))
    }

    @Test fun nothingIsNull() {
        assertNull(Lyrics.parse(null))
        assertNull(Lyrics.parse("  \n "))
        assertNull(Lyrics.parse("[ar:Someone]\n[ti:Something]"))
    }

    @Test fun currentLineIsTheLastStarted() {
        val l = Lyrics.parse("[00:05.00]a\n[00:10.00]b\n[00:15.00]c")!!
        assertEquals(-1, l.currentLine(4_999))
        assertEquals(0, l.currentLine(5_000))
        assertEquals(1, l.currentLine(14_999))
        assertEquals(2, l.currentLine(600_000))
    }
}
