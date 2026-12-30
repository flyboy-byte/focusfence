package app.focusfence.data

import app.focusfence.dns.LogJson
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

    @Test fun aTornPayloadDoesNotSwallowTheNextRecord() {
        val intact = "{\"seq\":41,\"t\":0}"
        val torn = "{\"seq\":42,\"t\":"
        val next = "{\"seq\":43,\"t\":1}"
        assertNull(LogJson.decode(torn + next))

        val file = File.createTempFile("event-log-append", ".jsonl")
        try {
            EventLogTail.appendRecords(file, listOf(intact))
            file.appendText(torn)
            assertEquals(42L, EventLogTail.newestSequence(file))
            EventLogTail.appendRecords(file, listOf(next))
            assertEquals(listOf(intact, torn, next), file.readLines())
            assertEquals(listOf(41L, 43L), file.readLines().mapNotNull { LogJson.decode(it)?.get("seq") })
            assertEquals(43L, EventLogTail.newestSequence(file))
        } finally {
            file.delete()
        }
    }

    @Test fun readsASequenceAtTheBoundaryOfATailBlock() {
        val prefix = "{\"seq\":${Long.MAX_VALUE},"
        val tailLength = 8192
        val padding = "a".repeat(tailLength - prefix.length + 3)
        assertEquals(Long.MAX_VALUE, tail("{\"seq\":41,\"t\":0}\n$prefix$padding"))
    }
}

class EventLogOffsetTest {
    @Test fun skipsOnlyWhatIsAtOrBelowTheNumber() {
        val file = File.createTempFile("event-log-offset", ".jsonl")
        try {
            file.writeText((1..5_000).joinToString("") { "{\"seq\":$it,\"t\":$it,\"x\":\"${"a".repeat(it % 90)}\"}\n" })
            for (after in listOf(0L, 1L, 2_500L, 4_999L, 5_000L, 9_000L)) {
                val rest = file.readText().substring(EventLogTail.offsetAfter(file, after).toInt())
                val first = Regex("^\\{\"seq\":(\\d+)").find(rest)!!.groupValues[1].toLong()
                org.junit.Assert.assertTrue("$after starts at $first", first <= minOf(after + 1, 5_000L) && first > minOf(after, 5_000L) - 200)
            }
        } finally {
            file.delete()
        }
    }
}

class EventLogBrokenCharTest {
    @Test fun halfAnEmojiDoesNotCostTheBatch() {
        val file = File.createTempFile("event-log-surrogate", ".jsonl")
        try {
            EventLogTail.appendRecords(file, listOf("{\"seq\":1,\"text\":\"a\uD835\"}", "{\"seq\":2}"))
            org.junit.Assert.assertEquals(listOf("{\"seq\":1,\"text\":\"a?\"}", "{\"seq\":2}"), file.readLines())
        } finally {
            file.delete()
        }
    }
}
