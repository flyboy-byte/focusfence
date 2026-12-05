package app.focusfence.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class EventLogTailTest {
    private fun tail(text: String): Long? {
        val file = File.createTempFile("event-log-tail", ".jsonl")
        return try {
            file.writeText(text)
            EventLogTail.newestSequence(file)
        } finally {
            file.delete()
        }
    }

    @Test fun readsTheSequenceBeforeALongFinalPayload() {
        val longLine = "{\"seq\":42,\"text\":\"${"a".repeat(24_000)}\"}"
        assertEquals(42L, tail("{\"seq\":41,\"t\":0}\n$longLine\n"))
        assertEquals(42L, tail(longLine))
    }

    @Test fun skipsAnIncompleteNumberButReservesADelimitedNumber() {
        assertEquals(41L, tail("{\"seq\":41,\"t\":0}\n{\"seq\":4"))
        assertEquals(42L, tail("{\"seq\":41,\"t\":0}\n{\"seq\":42,"))
        assertNull(tail("\n"))
    }

    @Test fun readsASequenceAtTheBoundaryOfATailBlock() {
        val prefix = "{\"seq\":${Long.MAX_VALUE},"
        val tailLength = 8192
        val padding = "a".repeat(tailLength - prefix.length + 3)
        assertEquals(Long.MAX_VALUE, tail("{\"seq\":41,\"t\":0}\n$prefix$padding"))
    }
}
