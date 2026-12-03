package app.focusfence.dns

import app.focusfence.dns.ShareState.State
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareStateTest {
    @Test
    fun eachStageOfAShare() {
        assertEquals(State.NOTE_WINDOW, ShareState.of("json", 100, null, 50))
        assertEquals(State.WAITING, ShareState.of("json", 100, null, 200))
        assertEquals(State.SENDING, ShareState.of("sending", 100, null, 200))
        assertEquals(State.ON_SERVER, ShareState.of(null, 0, 150, 200))
        assertEquals(State.UNKNOWN, ShareState.of(null, 0, null, 200))
    }
}
