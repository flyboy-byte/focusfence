package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PartnerViewTest {
    private val day = 86_400_000L
    private val now = 100 * day

    @Test fun partnerScreenOnlyForPhonesThatDontProtectThemselves() {
        assertTrue(PartnerView.show(ownDevice = false, filterOn = false, choseFull = false, reports = 1, choseSupport = false))
        assertTrue(PartnerView.show(ownDevice = false, filterOn = false, choseFull = false, reports = 0, choseSupport = true))
        // Someone setting up their own protection never loses the full app.
        assertFalse(PartnerView.show(ownDevice = true, filterOn = false, choseFull = false, reports = 1, choseSupport = true))
        assertFalse(PartnerView.show(ownDevice = false, filterOn = true, choseFull = false, reports = 1, choseSupport = true))
        assertFalse(PartnerView.show(ownDevice = false, filterOn = false, choseFull = true, reports = 1, choseSupport = true))
        assertFalse(PartnerView.show(ownDevice = false, filterOn = false, choseFull = false, reports = 0, choseSupport = false))
        // Turned on in Settings: shown even on a protected phone, but only while it follows someone.
        assertTrue(PartnerView.show(ownDevice = true, filterOn = true, choseFull = false, reports = 1, choseSupport = false, chosePartner = true))
        assertFalse(PartnerView.show(ownDevice = true, filterOn = true, choseFull = false, reports = 0, choseSupport = false, chosePartner = true))
    }

    private val zone = java.time.ZoneOffset.UTC
    private val h = 3_600_000L
    private val noon = now + 12 * h
    private val words = "Explicit words on screen in Chrome"
    private fun person(vararg alerts: Pair<Long, String>, ready: Boolean = true, gone: Boolean = false, added: Long = 0,
                       fetched: Long = noon - 60_000, online: Boolean = true, seen: Long = noon - 360_000) =
        PartnerView.person(PartnerView.Input("Sam", alerts.toList(), ready, gone, added, fetched, online, seen), noon, zone)

    @Test fun neverFineOnOldNews() {
        assertEquals(PartnerView.State.CLEAR, person().state)
        assertEquals(PartnerView.State.UNREACHED, person(fetched = noon - 2 * h).state)
        assertEquals(PartnerView.State.UNREACHED, person(fetched = 0).state)
        assertEquals(PartnerView.State.SILENT, person(online = false, seen = noon - 11 * h).state)
        assertEquals(PartnerView.Day.NONE, person(fetched = noon - 2 * h).days.last())
        assertEquals(PartnerView.State.WAITING, person(ready = false).state)
        assertEquals(PartnerView.State.GONE, person(gone = true).state)
    }

    @Test fun recentNewsNeedsALookAndOlderNewsIsStillNamed() {
        val p = person(noon - 2 * h to words, noon - 13 * h to "Explicit words on screen in Reddit")
        assertEquals(PartnerView.State.LOOK, p.state)
        assertEquals("Explicit words in Chrome", p.top?.title)
        assertEquals(2, p.sameThisWeek)
        val old = person(noon - 4 * day to words)
        assertEquals(PartnerView.State.CLEAR, old.state)
        assertEquals("Explicit words in Chrome", old.top?.title)
        assertEquals(PartnerView.Day.LOOK, old.days[2])
    }

    @Test fun goodNewsIsNotAProblem() {
        val p = person(noon - h to "A goal reached 14 days in a row", noon - 2 * h to "App updated (1.0)")
        assertEquals(PartnerView.State.CLEAR, p.state)
        assertEquals(1, p.items.size)
        assertTrue(p.days.all { it == PartnerView.Day.CLEAR })
    }

    @Test fun aFilterThatCameBackIsOneLineWithHowLong() {
        val t = noon - 2 * day
        val p = person(t to Digest.FILTER_STOPPED, t + 20 * 60_000 to "Website filter is still off after 15 min", t + 40 * 60_000 to Digest.FILTER_RUNNING)
        assertEquals(1, p.items.size)
        assertEquals(40, p.items[0].offMin)
        assertEquals(PartnerView.State.CLEAR, p.state)
        assertEquals(PartnerView.Day.OFF, p.days[4])
        assertEquals(PartnerView.Day.CLEAR, p.days[5])
    }

    @Test fun offNowMarksEveryDaySince() {
        val p = person(noon - 2 * day to Digest.FILTER_STOPPED)
        assertEquals(PartnerView.State.OFF, p.state)
        assertEquals(listOf(PartnerView.Day.OFF, PartnerView.Day.OFF, PartnerView.Day.OFF), p.days.takeLast(3))
    }

    @Test fun daysThisPhoneCannotKnowAreBlank() {
        assertEquals(5, person(added = noon - day).days.count { it == PartnerView.Day.NONE })
        assertEquals(PartnerView.Day.NONE, person(fetched = noon - day).days.last())
        val silent = person(online = false, seen = noon - 13 * h)
        assertEquals(PartnerView.Day.NONE, silent.days.last())
        assertEquals(PartnerView.Day.CLEAR, silent.days[5])
        val full = (1..PartnerView.KEPT).map { noon - 2 * day + it * 60_000L to "App updated ($it)" }.toTypedArray()
        assertEquals(PartnerView.Day.NONE, person(*full).days[3])
    }

    @Test fun repeatsOnOneDayAreCounted() {
        val p = person(noon - h to words, noon - 2 * h to words)
        assertEquals(1, p.items.size)
        assertEquals(2, p.items[0].count)
    }

    @Test fun titlesSayWhatHappened() {
        assertEquals("Tried blocked adult sites 3 times", PartnerView.title("Tried to open blocked Adult sites 3 times in 10 minutes"))
        assertEquals("Flagged picture (Reddit)", PartnerView.title("A screenshot was flagged and sent to you blurred (Reddit). Open the report to see it."))
        assertEquals("Phone went quiet for 3 h", PartnerView.title("The phone hasn't checked in for 3 h. Protection may be off."))
        assertEquals("Strict mode turned off", PartnerView.title("Strict mode turned off"))
    }

    @Test fun whoNeedsSomethingComesFirst() {
        val clear = person(); val look = person(noon - h to words); val off = person(noon - h to Digest.FILTER_STOPPED)
        assertEquals(listOf(off, look, clear), PartnerView.sorted(listOf(clear, look, off)))
        val older = person(noon - 4 * day to words) // also clear, with news: sorts ahead of one without
        assertEquals(listOf(older, clear), PartnerView.sorted(listOf(clear, older)))
    }

    @Test fun parsesStoredAlerts() {
        assertEquals(listOf(5L to "a\tb", 7L to "c"), PartnerView.parseAlerts("5\ta\tb\nbad\n7\tc\n"))
    }
}
