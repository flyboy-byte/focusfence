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
}
