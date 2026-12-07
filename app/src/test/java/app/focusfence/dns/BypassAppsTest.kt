package app.focusfence.dns

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BypassAppsTest {
    private fun record(state: String) =
        mapOf<String, Any?>("type" to LogEvents.TYPE_SERVICE, "comp" to "monitor", "state" to state, "detail" to "Example Browser")

    @Test
    fun knowsTheWellKnownOnes() {
        assertTrue(BypassApps.isOne("org.torproject.torbrowser"))
        assertTrue(BypassApps.isOne("org.torproject.android"))
        assertFalse(BypassApps.isOne("com.android.chrome"))
    }

    @Test
    fun openingOneIsToldAtOnce() =
        assertEquals("Opened Example Browser, which gets around the website filter", Digest.urgentText(record("bypass_app")))

    @Test
    fun aBrowserThatBlocksScreenshotsIsToldAtOnce() = assertEquals(
        "Example Browser blocked screenshots (usually a private tab), so pictures there weren't checked",
        Digest.urgentText(record("blind_browser")),
    )
}
