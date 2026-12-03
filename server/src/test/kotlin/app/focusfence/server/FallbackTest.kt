package app.focusfence.server

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FallbackTest {
    private fun partner(fallback: Boolean, app: Boolean) =
        Store.Partner(
            id = "p", name = "A", token = "t", linkedMs = 0, email = "a@example.com",
            devices = if (app) listOf(Store.PartnerDevice("d", Store.KIND_APP, "phone", "k", 0, canNotify = false, lastFeedMs = 0)) else emptyList(),
            emailFallback = fallback,
        )

    @Test fun fallbackIsThePartnersChoiceOnlyWhenTheyHaveAnApp() {
        assertTrue(partner(fallback = true, app = true).emailsAlerts(1))
        assertFalse(partner(fallback = false, app = true).emailsAlerts(1))
        assertTrue(partner(fallback = false, app = false).emailsAlerts(1))
    }
}
