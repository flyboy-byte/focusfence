package app.focusfence.dns

import app.focusfence.dns.Upstreams.Entry
import org.junit.Assert.assertEquals
import org.junit.Test

class UpstreamsTest {

    private val network = listOf<Entry>(Entry.Udp("192.168.1.1", 53))
    private val families = Upstreams.Config(Upstreams.Mode.PRESET, "cloudflare_family")

    @Test
    fun threeChoices() {
        assertEquals(listOf("cloudflare_family", "quad9"), Upstreams.PRESETS.map { it.id })
        assertEquals(Upstreams.Mode.AUTO, Upstreams.DEFAULT.mode)
    }

    @Test
    fun autoIsNetworkThenPublic() {
        assertEquals(network + Upstreams.PUBLIC_FALLBACK, Upstreams.order(Upstreams.DEFAULT, network, null))
    }

    @Test
    fun chosenResolverFirstThenAutomatic() {
        val chosen = Upstreams.PRESETS.first().entries
        assertEquals(chosen + network + Upstreams.PUBLIC_FALLBACK, Upstreams.order(families, network, null))
    }

    @Test
    fun workingFallbackNeverDisplacesChosenResolver() {
        val order = Upstreams.order(families, network, Upstreams.PUBLIC_FALLBACK[1].key)
        assertEquals(Upstreams.PRESETS.first().entries.single(), order.first())
        assertEquals(Upstreams.PUBLIC_FALLBACK[1], order[1])
    }

    /** One slow moment must not send every later lookup to public DNS. */
    @Test
    fun publicDnsGivesWayToTheNetworkAgain() {
        val public = Upstreams.Preferred(Upstreams.PUBLIC_FALLBACK[0].key, sinceMs = 1_000, generation = 4)
        val hold = Upstreams.PUBLIC_HOLD_MS
        fun first(now: Long, gen: Long) =
            Upstreams.order(Upstreams.DEFAULT, network, Upstreams.preferredKey(public, now, gen)).first()
        assertEquals(Upstreams.PUBLIC_FALLBACK[0], first(1_000 + hold - 1, 4))
        assertEquals(network.single(), first(1_000 + hold, 4))
        assertEquals("another network", network.single(), first(2_000, 5))
    }

    @Test
    fun theNetworksOwnServerStaysPreferred() {
        val own = Upstreams.Preferred("udp:192.168.1.2:53", sinceMs = 0, generation = 1)
        assertEquals(own.key, Upstreams.preferredKey(own, Long.MAX_VALUE / 2, 9))
        assertEquals(null, Upstreams.preferredKey(null, 0, 0))
    }

    @Test
    fun removedAndUnknownChoicesBecomeAutomatic() {
        for ((mode, preset) in listOf("CUSTOM" to null, "PRESET" to "google", "PRESET" to "cloudflare", "PRESET" to null, null to null, "junk" to "quad9")) {
            assertEquals(Upstreams.DEFAULT, Upstreams.fromPrefs(mode, preset))
        }
    }

    @Test
    fun prefsRoundTripAndDescribe() {
        val c = Upstreams.fromPrefs("PRESET", "quad9")
        assertEquals("quad9", c.presetId)
        assertEquals("Block malware (Quad9)", Upstreams.describe(c))
        assertEquals("Automatic (network DNS, then Cloudflare/Google)", Upstreams.describe(Upstreams.DEFAULT))
    }
}
