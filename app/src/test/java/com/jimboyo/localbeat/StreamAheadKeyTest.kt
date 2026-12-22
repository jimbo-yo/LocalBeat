package com.jimboyo.localbeat

import com.jimboyo.localbeat.playback.StreamAhead
import com.jimboyo.localbeat.playback.StreamFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class StreamAheadKeyTest {
    @Test
    fun differentServersSongsAndFormatsDont() {
        val k = StreamAhead.cacheKey("http://10.8.0.1:4533", "s1", StreamFormat.OPUS)
        assertNotEquals(k, StreamAhead.cacheKey("http://10.8.0.1:4533", "s2", StreamFormat.OPUS))
        assertNotEquals(k, StreamAhead.cacheKey("http://192.168.1.10:4533", "s1", StreamFormat.OPUS))
        assertNotEquals(k, StreamAhead.cacheKey("http://10.8.0.1:4533", "s1", StreamFormat.FLAC))
    }

    @Test
    fun cacheSizeFollowsTheFreeSpace() {
        val gb = 1024L * 1024 * 1024
        assertEquals(StreamAhead.MAX_BYTES, StreamAhead.cacheBytes(free = 60 * gb, used = 0))
        assertEquals(StreamAhead.MIN_BYTES, StreamAhead.cacheBytes(free = gb, used = 0))
        // What it already holds doesn't make it shrink.
        assertEquals(StreamAhead.cacheBytes(5 * gb, 0), StreamAhead.cacheBytes(5 * gb - gb / 2, gb / 2))
    }
}
