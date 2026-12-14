package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppWeekTest {
    private val day = 86_400_000L
    private val now = 100 * day

    @Test fun newInstallsKeepsTheLastWeekNewestFirst() {
        val all = listOf(
            AppWeek.Install("old", "Old", now - 8 * day),
            AppWeek.Install("a", "A", now - 2 * day),
            AppWeek.Install("b", "B", now - 1 * day),
            AppWeek.Install("me", "Focus Fence", now - day),
            AppWeek.Install("future", "F", now + day),
        )
        assertEquals(listOf("b", "a"), AppWeek.newInstalls(all, now, skip = setOf("me")).map { it.pkg })
    }

    @Test fun usualSkipsDaysWithNoDataAndCountsMissingAppsAsZero() {
        val u = AppWeek.usual(listOf(mapOf("x" to 60L, "y" to 20L), emptyMap(), mapOf("y" to 40L)))!!
        assertEquals(30L, u["x"])
        assertEquals(30L, u["y"])
        assertNull(AppWeek.usual(listOf(emptyMap(), mapOf("x" to 0L))))
    }

    @Test fun changeIgnoresSmallDifferences() {
        val usual = mapOf("x" to 30 * 60_000L)
        assertNull(AppWeek.change(35 * 60_000L, usual, "x"))
        assertEquals(40 * 60_000L, AppWeek.change(70 * 60_000L, usual, "x"))
        assertEquals(-20 * 60_000L, AppWeek.change(10 * 60_000L, usual, "x"))
        assertEquals(15 * 60_000L, AppWeek.change(15 * 60_000L, usual, "new"))
        assertNull(AppWeek.change(60 * 60_000L, null, "x"))
    }

    @Test fun namesAndInstallLinesAreTabLines() {
        assertEquals("com.a\tApp A", AppWeek.names(mapOf("com.a" to "App\tA", "com.b" to "com.b", "com.c" to "")))
        assertEquals("b\t5\na\t3", AppWeek.installLines(listOf(AppWeek.Install("b", "B", 5), AppWeek.Install("a", "A", 3))))
    }
}
