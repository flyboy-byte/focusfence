package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Test

class AlertBatchTest {
    private fun items(n: Int) = (1..n).map { AlertBatch.Item(it.toLong(), "change $it", true) }

    @Test
    fun nothingPendingSendsNothing() = assertEquals(emptyList<AlertBatch.Batch>(), AlertBatch.plan(emptyList(), 50))

    @Test
    fun theLastBatchMovesTheCursorPastEverythingScanned() {
        val one = AlertBatch.plan(items(1), 9).single()
        assertEquals(listOf("change 1"), one.lines)
        assertEquals(9L, one.cursorAfter)
        assertEquals(1, AlertBatch.plan(items(20), 25).size)
    }

    @Test
    fun aBacklogOverTheCapGoesInSeveralCallsOldestFirst() {
        val b = AlertBatch.plan(items(21), 30)
        assertEquals(2, b.size)
        assertEquals("change 1", b[0].lines.first())
        assertEquals(20L, b[0].cursorAfter)
        assertEquals(listOf("change 21"), b[1].lines)
        assertEquals(30L, b[1].cursorAfter)
        assertEquals(items(45).map { it.text }, AlertBatch.plan(items(45), 45).flatMap { it.lines })
    }

    @Test
    fun aRunOfTheSameLineCollapsesWithItsCount() {
        val x = { seq: Long, important: Boolean -> AlertBatch.Item(seq, "Filter turned off", important) }
        val b = AlertBatch.plan(listOf(x(1, true), x(2, true), x(3, true)), 3).single()
        assertEquals(listOf("Filter turned off (×3)"), b.lines)
        // Different importance, or not next to each other: kept apart.
        assertEquals(2, AlertBatch.plan(listOf(x(1, true), x(2, false)), 2).single().lines.size)
        val apart = listOf(x(1, true), AlertBatch.Item(2, "other", true), x(3, true))
        assertEquals(3, AlertBatch.plan(apart, 3).single().lines.size)
    }

    @Test
    fun housekeepingIndicesArePerBatch() {
        val list = (1..22).map { AlertBatch.Item(it.toLong(), "change $it", it != 2 && it != 22) }
        val b = AlertBatch.plan(list, 22)
        assertEquals(setOf(1), b[0].minor)
        assertEquals(setOf(1), b[1].minor)
    }
}
