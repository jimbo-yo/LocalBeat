package com.jimboyo.localbeat

import com.jimboyo.localbeat.ui.timeLeft
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeLeftTest {
    private fun min(m: Long) = m * 60_000

    @Test fun minutesRoundUp() {
        assertEquals("1 min", timeLeft(1_000))
        assertEquals("12 min", timeLeft(min(11) + 30_000))
    }

    @Test fun hoursAndMinutes() {
        assertEquals("1 h", timeLeft(min(60)))
        assertEquals("3 h 12 min", timeLeft(min(192)))
        assertEquals("47 h 59 min", timeLeft(min(47 * 60 + 59)))
    }

    @Test fun daysForVeryLongQueues() {
        // Shuffle all on a 5,844-song library: about 398 hours.
        assertEquals("16 days", timeLeft(min(398 * 60 + 40)))
        assertEquals("2 days", timeLeft(min(48 * 60)))
    }
}
