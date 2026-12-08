package com.jimboyo.localbeat

import com.jimboyo.localbeat.ui.totalTime
import org.junit.Assert.assertEquals
import org.junit.Test

class TotalTimeTest {
    private fun hms(h: Long, m: Long, s: Long) = ((h * 60 + m) * 60 + s) * 1000

    @Test fun readsAtAGlance() {
        assertEquals("0 min", totalTime(0))
        assertEquals("46 min", totalTime(hms(0, 45, 36)))
        assertEquals("1 h 1 min", totalTime(hms(1, 1, 21)))
        assertEquals("2 h", totalTime(hms(2, 0, 10)))
        assertEquals("4 h 53 min", totalTime(hms(4, 53, 20)))
        assertEquals("25 h", totalTime(hms(24, 49, 26)))
        assertEquals("116 h", totalTime(hms(115, 58, 44)))
        assertEquals("1,000 h", totalTime(hms(1000, 0, 0)))
    }
}
