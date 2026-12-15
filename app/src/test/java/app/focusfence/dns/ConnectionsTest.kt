package app.focusfence.dns

import app.focusfence.dns.Connections.Kind
import app.focusfence.dns.Connections.State
import org.junit.Assert.assertEquals
import org.junit.Test

class ConnectionsTest {
    private val fresh = Connections.Phone(filterRunning = true, ownResolver = false, lists = false, updates = false, partners = false)

    @Test fun aFreshInstallOnlyPassesLookupsOn() {
        assertEquals(emptyList<Kind>(), Connections.ownNow(fresh))
        assertEquals(State.ON, Connections.state(Kind.LOOKUPS, fresh))
        assertEquals(State.IF_NEEDED, Connections.state(Kind.BACKUP, fresh))
        assertEquals(State.NOT_SET_UP, Connections.state(Kind.PARTNERS, fresh))
        assertEquals(State.OFF, Connections.state(Kind.LOOKUPS, fresh.copy(filterRunning = false)))
        assertEquals(State.OFF, Connections.state(Kind.BACKUP, fresh.copy(filterRunning = false)))
    }

    @Test fun aChosenResolverGoesFirst() {
        val p = fresh.copy(ownResolver = true)
        assertEquals(State.IF_NEEDED, Connections.state(Kind.LOOKUPS, p))
        assertEquals(State.ON, Connections.state(Kind.BACKUP, p))
        assertEquals(listOf("dns.quad9.net", "1.1.1.1", "8.8.8.8"), Connections.hosts(Kind.BACKUP, "dns.quad9.net"))
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), Connections.hosts(Kind.BACKUP, null))
    }

    @Test fun whatTheOwnerTurnedOnIsNamed() {
        assertEquals(listOf(Kind.LISTS, Kind.UPDATE_CHECK, Kind.PARTNERS),
            Connections.ownNow(fresh.copy(lists = true, updates = true, partners = true)))
        for (k in Kind.values().filter { it.onTapOnly }) assertEquals(State.ON_TAP, Connections.state(k, fresh))
    }
}
