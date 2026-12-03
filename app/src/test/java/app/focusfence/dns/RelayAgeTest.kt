package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayAgeTest {
    @Test
    fun onlyAQueryThatWaitedPastTheLimitIsStale() {
        assertFalse(RelayAge.stale(1_000, 1_000 + RelayAge.STALE_MS))
        assertTrue(RelayAge.stale(1_000, 1_001 + RelayAge.STALE_MS))
    }

    @Test
    fun aPerfWindowKeepsTheLargestValueAndStartsOver() {
        val w = PerfWindow(startedAt = 0)
        w.max("q", 3); w.max("q", 9); w.max("q", 4)
        assertEquals(9L, w.snapshot(10).second["q"])
        assertEquals(null, w.snapshot(20).second["q"])
    }
}
