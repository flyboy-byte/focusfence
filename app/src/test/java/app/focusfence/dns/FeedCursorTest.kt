package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedCursorTest {
    private fun read(after: Long, vararg rows: Pair<Long, String>) = FeedCursor.read(rows.toList(), after) { it.first }

    @Test
    fun everyLineSentInOneCallIsHandled() {
        val r = read(900, 1000L to "first", 1000L to "second", 1000L to "third")
        assertEquals(listOf("first", "second", "third"), r.rows.map { it.second })
        assertEquals(1000L, r.cursor)
    }

    @Test
    fun twoOwnerNoticesOfTheSameTimeBothShow() {
        val r = read(0, 5L to "Sam left", 5L to "Alex removed a browser")
        assertEquals(2, r.rows.size)
        assertEquals(5L, r.cursor)
    }

    @Test
    fun linesAlreadyReadAreNotRepeated() {
        val r = read(1000, 1000L to "old", 1000L to "old too")
        assertEquals(emptyList<String>(), r.rows.map { it.second })
        assertEquals(1000L, r.cursor)
    }

    @Test
    fun theCursorEndsAtTheNewestLineWhateverTheOrder() {
        val r = read(900, 1200L to "later", 800L to "old", 1100L to "earlier")
        assertEquals(listOf("later", "earlier"), r.rows.map { it.second })
        assertEquals(1200L, r.cursor)
    }

    private data class Row(val seq: Long, val t: Long)
    private fun seqRead(afterSeq: Long, afterT: Long, last: Long, vararg rows: Row) =
        FeedCursor.readSeq(rows.toList(), afterSeq, afterT, last, { it.seq }, { it.t })

    @Test
    fun numbersDecideEvenForEqualOrEarlierTimes() {
        val r = seqRead(2, 1000, 4, Row(3, 1000), Row(4, 900))
        assertEquals(listOf(3L, 4L), r.rows.map { it.seq })
        assertEquals(4L, r.cursor)
    }

    @Test
    fun theFirstReadOnANumberingServerSwitchesOverFromTheTime() {
        val r = seqRead(0, 1000, 7, Row(6, 1000), Row(7, 1100))
        assertEquals(listOf(7L), r.rows.map { it.seq })
        assertEquals(7L, r.cursor)
    }

    @Test
    fun anOlderServerKeepsTheTimeRule() {
        val r = seqRead(0, 1000, 0, Row(0, 1000), Row(0, 1100))
        assertEquals(listOf(1100L), r.rows.map { it.t })
        assertEquals(0L, r.cursor)
    }

    @Test
    fun nothingNewKeepsTheCursor() = assertEquals(5L, seqRead(5, 1000, 5).cursor)

    @Test
    fun aGapIsAHoleBetweenWhatWasReadAndWhatIsLeft() {
        assertEquals(true, FeedCursor.gap(5, 8))
        assertEquals(false, FeedCursor.gap(5, 6))
        assertEquals(false, FeedCursor.gap(0, 8))
        assertEquals(false, FeedCursor.gap(5, 0))
    }
}
