package app.focusfence.server

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan 21 part 3: numbering, repeated screenshots and what a burst may push out. */
class OrderingTest {
    private val now = 1_800_000_000_000L
    private val store = Store(Files.createTempDirectory("ff-order").toFile())
    private val id = store.createDevice("synthetic-key", now).id
    private val hour = 3_600_000L

    private fun alerts() = store.device(id)!!.alerts

    @Test
    fun appendsAtTheSameTimeOrAfterAClockStepStillCountUp() {
        store.addAlerts(id, listOf("A"), now)
        store.addAlerts(id, listOf("B"), now)
        store.addAlerts(id, listOf("C"), now - 5_000)
        assertEquals(listOf(1L, 2L, 3L), alerts().map { it.seq })
    }

    @Test
    fun entriesStoredWithoutANumberGetOneAtTheNextAppend() {
        store.updateDevice(id) { it.alerts = listOf(Store.AlertEntry(now, "old"), Store.AlertEntry(now, "older")) }
        store.addAlerts(id, listOf("new"), now)
        assertEquals(listOf("old" to 1L, "older" to 2L, "new" to 3L), alerts().map { it.text to it.seq })
        assertEquals(4L, store.device(id)!!.nextSeq)
    }

    @Test
    fun ownerNoticesAreNumberedApartSoAlertsHaveNoHoles() {
        store.addAlerts(id, listOf("A"), now)
        store.addOwnerNotice(id, "Sam left", now)
        store.addAlerts(id, listOf("B"), now)
        assertEquals(listOf(1L, 2L), alerts().map { it.seq })
        assertEquals(1L, store.device(id)!!.ownerNotices.single().seq)
    }

    @Test
    fun theSameScreenshotSentTwiceIsStoredOnce() {
        val shot = Store.SealedReport(now, now, now, "synthetic-ciphertext")
        store.saveReport(id, shot, now)
        store.saveReport(id, shot, now)
        assertEquals(1, store.readReports(id).size)
        store.saveReport(id, shot.copy(blob = "another"), now)
        assertEquals(2, store.readReports(id).size)
    }

    @Test
    fun screenshotsDoNotPushHoursOutOfTheReport() {
        repeat(168) { i ->
            val from = now - (168 - i) * hour
            store.saveReport(id, Store.SealedReport(from, from, from + hour, "hour"), now)
        }
        repeat(150) { i -> store.saveReport(id, Store.SealedReport(now + i, now + i, now + i, "shot$i"), now + i) }
        val rows = store.readReports(id)
        assertEquals(168, rows.count { it.to > it.from })
        assertEquals(Store.SHOTS_KEEP, rows.count { it.to == it.from })
        assertEquals("shot149", rows.last().blob)
    }

    @Test
    fun emailIsOnlyHeldBackForAnAppThatCanNotify() {
        store.updateDevice(id) { d ->
            d.partners = listOf(Store.Partner("p", "Example", "synthetic-token-of-enough-length", now, email = "test@example.invalid",
                devices = listOf(Store.PartnerDevice("pd", Store.KIND_APP, "Phone", "k", now, sealed = "s"))))
        }
        fun emails() = store.device(id)!!.partners.single().emailsAlerts(now)
        store.markFeedRead(id, "p", "pd", now, canNotify = true)
        assertEquals(false, emails())
        // The change counts at once, inside the hourly write limit.
        store.markFeedRead(id, "p", "pd", now + 1000, canNotify = false)
        assertEquals(true, emails())
    }
}
