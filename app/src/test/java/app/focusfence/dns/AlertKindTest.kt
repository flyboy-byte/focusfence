package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AlertKindTest {
    /** The same lines run through `report-model.js` in node, so the app and the report page can't disagree. */
    @Test fun sameAnswersAsTheReportPage() {
        val rows = Regex("""\["(.+)", "(\w+)"]""").findAll(File("../server/src/test/js/alert-kinds.json").readText()).toList()
        assertTrue(rows.size >= 20)
        for (r in rows) assertEquals(r.groupValues[1], r.groupValues[2], AlertKind.of(r.groupValues[1]).name.lowercase())
    }
}
