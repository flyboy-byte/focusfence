package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderExitTest {
    @Test
    fun theCurrentReaderEndingWhileRunningIsAFailure() = assertEquals(ReaderExit.Action.FAILED, ReaderExit.decide(2, 2, true))

    @Test
    fun aStopOrAReplacedReaderIsNot() {
        assertEquals(ReaderExit.Action.IGNORE, ReaderExit.decide(2, 2, false))
        assertEquals(ReaderExit.Action.IGNORE, ReaderExit.decide(1, 2, true))
    }
}
