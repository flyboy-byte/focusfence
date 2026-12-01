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
