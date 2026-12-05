package app.focusfence.server

import app.focusfence.dns.AlertBatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OutboxTest {
    private var clock = 1_800_000_000_000L
    private val dir: File = Files.createTempDirectory("ff-outbox").toFile()
    private val store = Store(dir)
    private val notifier = FakeNotifier()
    private val alerts = Alerts(store, notifier, Config("https://ff.test", now = { clock }))
    private val id = store.createDevice("synthetic-key", clock).id

    private fun partner(held: List<Store.AlertEntry> = emptyList()) = Store.Partner(
        "p", "Example", "synthetic-token-of-enough-length", clock, email = "test@example.invalid",
        devices = listOf(Store.PartnerDevice("pd", Store.KIND_WEB, "Browser", "k", clock, sealed = "s")), held = held,
    )

    private fun setUp(p: Store.Partner = partner()) = store.updateDevice(id) { it.partners = listOf(p) }
    private fun pending() = store.outbox.stats(clock).pending

    @Test
    fun aRefusedHeldMessageIsRetried() = runBlocking {
        setUp(partner(listOf(Store.AlertEntry(clock - 1000, "Synthetic change"))))
        notifier.failEmails = true
        alerts.sweep()
        assertTrue(notifier.emails.isEmpty())
        assertEquals(1, pending())
        notifier.failEmails = false
        clock += 2 * 60_000
        store.updateDevice(id) { it.lastSeenMs = clock }
        alerts.sweep()
        assertTrue(notifier.emails.single().third.contains("Synthetic change"))
        assertEquals(0, pending())
    }

    @Test
    fun aRefusedWeeklyMessageIsRetried() = runBlocking {
        setUp()
        store.updateDevice(id) { it.lastReportMs = clock - 8L * 24 * 3_600_000 }
        notifier.failEmails = true
        alerts.sweep()
        notifier.failEmails = false
        clock += 2 * 60_000
        store.updateDevice(id) { it.lastSeenMs = clock }
        alerts.sweep()
        assertEquals(1, notifier.emails.count { it.second.contains("weekly") })
    }

    @Test
    fun pendingMailSurvivesARestart() = runBlocking {
        setUp()
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed", listOf("Filter turned off"))
        assertEquals(1, Outbox(File(dir, "outbox.json")).stats(clock).pending)
    }

    @Test
    fun alertsPutOffByTheRateLimitGoTogetherAndAreNotCountedAsTries() = runBlocking {
        setUp()
        alerts.toPartners(store.device(id)!!, "protection changed", listOf("one"))
        for (line in listOf("two", "three", "four")) alerts.toPartners(store.device(id)!!, "protection changed", listOf(line))
        assertEquals(1, notifier.emails.size)
        assertTrue(store.outbox.due(clock + 120_000).all { it.attempts == 0 })
        clock += 2 * 60_000
        alerts.drain()
        assertEquals(2, notifier.emails.size)
        val second = notifier.emails.last().third
        assertTrue(listOf("two", "three", "four").all { second.contains("<li>$it</li>") }, second)
    }

    @Test
    fun mailTooOldToMatterExpiresVisibly() = runBlocking {
        setUp()
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed", listOf("Filter turned off"))
        clock += Outbox.EXPIRE_MS + 1
        alerts.drain()
        assertEquals(0 to 1, store.outbox.stats(clock).let { it.pending to it.expired })
    }

    @Test
    fun aFullOutboxDropsTheOldestAlertNeverANotice() {
        val box = store.outbox
        box.add(Outbox.MailJob(id = "n", to = "a@example.invalid", subject = "s", kind = "notice", createdMs = clock))
        repeat(Outbox.MAX_PENDING) { box.add(Outbox.MailJob(id = "a$it", to = "a@example.invalid", subject = "s", kind = "alert", createdMs = clock)) }
        val due = box.due(clock).map { it.id }.toSet()
        assertEquals(Outbox.MAX_PENDING, due.size)
        assertTrue("n" in due && "a0" !in due)
    }

    @Test
    fun aRemovedPartnerGetsNothingThatWasStillWaiting() = runBlocking {
        setUp()
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed", listOf("Filter turned off"))
        store.updateDevice(id) { it.partners = emptyList() }
        notifier.failEmails = false
        clock += 2 * 60_000
        alerts.drain()
        assertTrue(notifier.emails.isEmpty())
        assertEquals(0, pending())
    }

    @Test
    fun nothingPersonalStaysOnDiskOnceSent() = runBlocking {
        setUp()
        alerts.toPartners(store.device(id)!!, "protection changed", listOf("Filter turned off"))
        val kept = File(dir, "outbox.json").readText()
        assertTrue(listOf("test@example.invalid", "Filter turned off", "synthetic-token").none { it in kept }, kept)
    }

    @Test
    fun turningOffEmailBackupCancelsPendingMailForAnAppPartner() = runBlocking {
        val browser = partner()
        setUp(browser.copy(devices = browser.devices + Store.PartnerDevice(
            "app", Store.KIND_APP, "Phone", "k", clock, canNotify = false,
        )))
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed", listOf("Synthetic event"))
        assertEquals(1, pending())
        store.updateDevice(id) { it.partners.single().emailFallback = false }
        notifier.failEmails = false
        clock += 2 * 60_000
        alerts.drain()
        assertTrue(notifier.emails.isEmpty())
        assertEquals(0, pending())
    }

    @Test
    fun importantOnlyFiltersQueuedLinesAfterRestart() = runBlocking {
        setUp()
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed",
            listOf("Synthetic housekeeping", "Synthetic important change"), minor = setOf(0))
        assertEquals(1, pending())
        store.updateDevice(id) { it.partners.single().alertLevel = "important" }

        notifier.failEmails = false
        clock += 2 * 60_000L
        val reopened = Store(dir)
        Alerts(reopened, notifier, Config("https://ff.test", now = { clock })).drain()

        val body = notifier.emails.single().third
        assertTrue("Synthetic important change" in body)
        assertTrue("Synthetic housekeeping" !in body)
        assertEquals(0, reopened.outbox.stats(clock).pending)
        assertEquals(2, reopened.device(id)!!.alerts.size)
    }

    @Test
    fun dailyHoldsWaitingHousekeeping() = runBlocking {
        setUp()
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed",
            listOf("Synthetic housekeeping", "Synthetic important change"), minor = setOf(0))
        store.updateDevice(id) { it.partners.single().alertLevel = "daily" }

        notifier.failEmails = false
        clock += 2 * 60_000L
        alerts.drain()

        val body = notifier.emails.single().third
        assertTrue("Synthetic important change" in body)
        assertTrue("Synthetic housekeeping" !in body)
        assertEquals(listOf("Synthetic housekeeping"), store.device(id)!!.partners.single().held.map { it.text })
        assertEquals(0, pending())
    }

    @Test
    fun dailyTransferSurvivesFailureBetweenDeviceAndOutboxWrites() = runBlocking {
        setUp()
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed",
            listOf("Synthetic housekeeping", "Synthetic important change"), minor = setOf(0))
        store.updateDevice(id) { it.partners.single().alertLevel = "daily" }
        clock += 2 * 60_000L

        val blockedTemp = File(dir, "outbox.json.tmp")
        assertTrue(blockedTemp.mkdir())
        assertFailsWith<java.io.IOException> { alerts.drain() }
        assertEquals(1, store.device(id)!!.partners.single().held.size)
        assertTrue(blockedTemp.delete())

        notifier.failEmails = false
        val reopened = Store(dir)
        Alerts(reopened, notifier, Config("https://ff.test", now = { clock })).drain()
        assertEquals(listOf("Synthetic housekeeping"), reopened.device(id)!!.partners.single().held.map { it.text })
        val body = notifier.emails.single().third
        assertTrue("Synthetic important change" in body)
        assertTrue("Synthetic housekeeping" !in body)
    }

    @Test
    fun aDueDigestIsStagedWithItsHeldLinesClearedBeforeOutboxTransfer() = runBlocking {
        setUp(partner(listOf(Store.AlertEntry(clock - 1000, "Synthetic held change"))))
        val blockedTemp = File(dir, "outbox.json.tmp")
        assertTrue(blockedTemp.mkdir())
        assertFailsWith<java.io.IOException> { alerts.sweep() }
        assertTrue(store.device(id)!!.partners.single().held.isEmpty())
        assertEquals(1, store.device(id)!!.stagedAlertMail.size)
        assertTrue(blockedTemp.delete())

        val reopened = Store(dir)
        val restarted = Alerts(reopened, notifier, Config("https://ff.test", now = { clock }))
        restarted.sweep()
        restarted.sweep()
        assertTrue("Synthetic held change" in notifier.emails.single().third)
        assertTrue(reopened.device(id)!!.stagedAlertMail.isEmpty())
    }

    @Test
    fun importantOnlyCancelsQueuedDailyHousekeeping() = runBlocking {
        setUp(partner().apply { alertLevel = "daily" })
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "phone is back", listOf("Synthetic housekeeping"), minor = setOf(0))
        assertEquals(false, store.device(id)!!.partners.single().held.single().important)
        clock = (clock / 86_400_000L + 1) * 86_400_000L + 8 * 3_600_000L
        store.updateDevice(id) { it.lastSeenMs = clock }
        alerts.sweep()
        assertEquals(1, pending())

        store.updateDevice(id) { it.partners.single().alertLevel = "important" }
        notifier.failEmails = false
        clock += 2 * 60_000L
        alerts.drain()

        assertTrue(notifier.emails.isEmpty())
        assertEquals(0, pending())
    }

    @Test
    fun aReceiptRecoversMailAfterAWriteFailureAndConcurrentReplay() = runBlocking {
        setUp()
        notifier.failEmails = true
        val batch = AlertBatch.Batch(listOf("Synthetic change"), emptySet(), 42)
        val blockedTemp = File(dir, "outbox.json.tmp")
        assertTrue(blockedTemp.mkdir())
        assertFailsWith<java.io.IOException> { alerts.receiveBatch(id, batch, "payload") }
        assertEquals(listOf(1L), store.device(id)!!.alerts.map { it.seq })
        assertEquals(1, store.device(id)!!.stagedAlertMail.size)
        assertEquals(0, pending())
        assertTrue(blockedTemp.delete())

        val reopened = Store(dir)
        val restarted = Alerts(reopened, notifier, Config("https://ff.test", now = { clock }))
        val retries = List(2) { async(Dispatchers.Default) { restarted.receiveBatch(id, batch, "payload") } }
        assertEquals(List(2) { Alerts.Receipt.ACCEPTED }, retries.map { it.await() })
        assertEquals(listOf(1L), reopened.device(id)!!.alerts.map { it.seq })
        assertEquals(0, reopened.device(id)!!.stagedAlertMail.size)
        assertEquals(1, reopened.outbox.stats(clock).pending)

        notifier.failEmails = false
        clock += 120_000
        restarted.sweep()
        assertEquals(1, notifier.emails.size)
        assertEquals(0, reopened.outbox.stats(clock).pending)
    }

    @Test
    fun aQueuedAlertWaitsWhenQuietHoursNowApply() = runBlocking {
        setUp()
        notifier.failEmails = true
        alerts.toPartners(store.device(id)!!, "protection changed", listOf("Synthetic event"))
        clock += 2 * 60_000
        store.updateDevice(id) { d ->
            d.partners.single().apply {
                quietFrom = app.focusfence.dns.AlertPrefs.hour(prefs(), clock)
                quietTo = (quietFrom + 1) % 24
                quiet = true
            }
        }
        notifier.failEmails = false
        alerts.drain()
        assertTrue(notifier.emails.isEmpty())
        assertEquals(1, pending())
        clock += 3_600_000
        alerts.drain()
        assertEquals(1, notifier.emails.size)
        assertEquals(0, pending())
    }
}
