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
