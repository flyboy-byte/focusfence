package app.focusfence.server

import app.focusfence.dns.BodyCheck
import app.focusfence.dns.FeedCursor
import app.focusfence.dns.FlagPolicy
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Historical baseline probes, not desired behavior. See the audit README before running or copying. */
class ReassessmentProbe {
    @Test fun failedHeldEmailLosesPendingState() = runBlocking {
        withStore { store, id, now ->
            store.updateDevice(id) { d -> d.partners = listOf(partner(now).copy(
                held = listOf(Store.AlertEntry(now - 1_000, "Synthetic status change")))) }
            var attempts = 0
            val notifier = object : Notifier {
                override suspend fun email(to: String, subject: String, html: String): Boolean { attempts++; return false }
            }
            val alerts = Alerts(store, notifier, Config("https://example.invalid", now = { now }))
            alerts.sweep()
            assertEquals(1, attempts)
            assertTrue(store.device(id)!!.partners.single().held.isEmpty())
            alerts.sweep()
            assertEquals(1, attempts, "failed mail is not pending for another attempt")
        }
    }

    @Test fun failedWeeklyEmailAdvancesSchedule() = runBlocking {
        withStore { store, id, now ->
            store.updateDevice(id) { it.partners = listOf(partner(now)); it.lastReportMs = now - 8 * DAY }
            var attempts = 0
            val notifier = object : Notifier {
                override suspend fun email(to: String, subject: String, html: String): Boolean { attempts++; return false }
            }
            val alerts = Alerts(store, notifier, Config("https://example.invalid", now = { now }))
            alerts.sweep()
            assertEquals(now, store.device(id)!!.lastReportMs)
            alerts.sweep()
            assertEquals(1, attempts)
        }
    }

    @Test fun separateAppendsAtSameTimeFallBehindCursor() {
        val first = FeedCursor.read(listOf(1000L to "A"), 900) { it.first }
        val next = FeedCursor.read(listOf(1000L to "A", 1000L to "B"), first.cursor) { it.first }
        assertTrue(next.rows.isEmpty())
        assertTrue(FeedCursor.read(listOf(999L to "new after clock rollback"), first.cursor) { it.first }.rows.isEmpty())
    }

    @Test fun differentFindingInSameAppConfirmsHold() {
        val p = FlagPolicy()
        val a = BodyCheck.Result(BodyCheck.Kind.NUDITY, "BUTTOCKS_EXPOSED", 0.4)
        val b = BodyCheck.Result(BodyCheck.Kind.NUDITY, "MALE_GENITALIA_EXPOSED", 0.4)
        assertEquals(FlagPolicy.RECHECK, p.decide("synthetic.app", a, 0.8, 0.8, true, 1000))
        assertEquals("repeat", p.decide("synthetic.app", b, 0.8, 0.8, true, 5000))
    }

    @Test fun contextCanFlagWithoutBodyFinding() {
        val p = FlagPolicy()
        p.noteStrongSignal("synthetic.app", 1000)
        assertEquals("context", p.decide("synthetic.app", BodyCheck.Result(BodyCheck.Kind.NONE), 0.4, 0.4, false, 2000))
    }

    @Test fun zeroLengthSlicesAreNotIdempotent() = runBlocking {
        withStore { store, id, now ->
            val shot = Store.SealedReport(now, now, now, "synthetic-ciphertext")
            store.saveReport(id, shot, now)
            store.saveReport(id, shot, now)
            assertEquals(2, store.readReports(id).size)
        }
    }

    @Test fun screenshotsConsumeHourlyHistoryCapacity() = runBlocking {
        withStore { store, id, now ->
            repeat(168) { i ->
                val from = now - (168 - i) * HOUR
                store.saveReport(id, Store.SealedReport(from, from, from + HOUR, "synthetic-hour"), now)
            }
            repeat(73) { i ->
                val t = now + i
                store.saveReport(id, Store.SealedReport(t, t, t, "synthetic-shot"), t)
            }
            val rows = store.readReports(id)
            assertEquals(240, rows.size)
            assertEquals(167, rows.count { it.to > it.from })
        }
    }

    @Test fun feedReadSelectsAppWithoutNotificationCapabilityInput() {
        val now = Instant.parse("2026-12-02T08:00:00Z").toEpochMilli()
        val p = partner(now)
        assertTrue(p.emailsAlerts(now))
        p.devices = p.devices.map { it.copy(kind = Store.KIND_APP, lastFeedMs = now) }
        assertFalse(p.emailsAlerts(now))
    }

    private fun partner(now: Long) = Store.Partner("p", "Example", "synthetic-token", now,
        email = "test@example.invalid", devices = listOf(Store.PartnerDevice("pd", Store.KIND_WEB,
            "Example browser", "synthetic-key", now, sealed = "synthetic-seal")))

    private suspend fun withStore(block: suspend (Store, String, Long) -> Unit) {
        val dir = Files.createTempDirectory("ff-audit-probe").toFile()
        try {
            val now = Instant.parse("2026-12-02T08:00:00Z").toEpochMilli()
            val store = Store(dir)
            block(store, store.createDevice("synthetic-key", now).id, now)
        } finally { dir.deleteRecursively() }
    }

    companion object { private const val HOUR = 3_600_000L; private const val DAY = 24 * HOUR }
}
