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

    @Test fun personStates() {
        val stopped = Digest.FILTER_STOPPED
        assertEquals(PartnerView.State.CLEAR, PartnerView.person(listOf(now - 8 * day to "old news"), now, true, false).state)
        val look = PartnerView.person(listOf(now - day to "Explicit words on screen in an app", now - 2 * day to "x"), now, true, false)
        assertEquals(PartnerView.State.LOOK, look.state)
        assertEquals(2, look.alertsThisWeek)
        assertEquals("Explicit words on screen in an app", look.latest)
        assertEquals(PartnerView.State.OFF, PartnerView.person(listOf(now - 3_600_000L to stopped), now, true, false).state)
        assertEquals(PartnerView.State.WAITING, PartnerView.person(emptyList(), now, false, false).state)
        assertEquals(PartnerView.State.GONE, PartnerView.person(emptyList(), now, true, true).state)
    }

    @Test fun parsesStoredAlerts() {
        assertEquals(listOf(5L to "a\tb", 7L to "c"), PartnerView.parseAlerts("5\ta\tb\nbad\n7\tc\n"))
    }
}
