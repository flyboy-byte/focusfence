package app.focusfence.dns

import app.focusfence.dns.FilterCheck.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterCheckTest {
    /** Even when everything is allowed, the test name goes through the real decision and is blocked. */
    @Test fun theFilterAlwaysStopsTheTestName() {
        val name = FilterCheck.name(12345)
        val d = Categories.decide(name, null, { false }, setOf("invalid"), emptyMap(), emptyMap(), emptySet(), Blocklist.DOH_BYPASS_GUARDS)
        assertTrue(d.blocks)
        assertNotEquals(name, FilterCheck.name(12346))
    }

    @Test fun saysWhatIsInTheWay() {
        fun r(running: Boolean = true, other: Boolean = false, lockdown: Boolean = false, dns: Boolean = false, stopped: Boolean = false) =
            FilterCheck.result(running, other, lockdown, dns, stopped)
        assertEquals(Result.WORKS, r(stopped = true))
        assertEquals(Result.OFF, r(running = false))
        assertEquals(Result.OTHER_VPN, r(running = false, other = true))
        assertEquals(Result.LOCKDOWN, r(lockdown = true, stopped = true))
        assertEquals(Result.PRIVATE_DNS, r(dns = true))
        assertEquals(Result.NOT_REACHED, r())
    }
}
