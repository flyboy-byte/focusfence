package app.focusfence.dns

import app.focusfence.dns.SiteTier.Tier
import app.focusfence.dns.WatchScope.Group
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteTierTest {

    @Test
    fun appsByPackageAndGroup() {
        assertEquals(Tier.YOUTUBE, SiteTier.of("com.google.android.youtube", Group.VIDEO, null))
        // Patched YouTube builds are YouTube too.
        assertEquals(Tier.YOUTUBE, SiteTier.of("app.morphe.android.youtube", Group.VIDEO, null))
        assertEquals(Tier.YOUTUBE, SiteTier.of("app.revanced.android.youtube", Group.OTHER, null))
        assertEquals(Tier.MEDIUM, SiteTier.of("com.instagram.android", Group.SOCIAL, null))
        assertEquals(Tier.MEDIUM, SiteTier.of("com.zhiliaoapp.musically", Group.VIDEO, null))
        assertEquals(Tier.STANDARD, SiteTier.of("com.reddit.frontpage", Group.SOCIAL, null))
        assertEquals(Tier.STANDARD, SiteTier.of("org.telegram.messenger", Group.SOCIAL, null))
        assertEquals(Tier.GAMES, SiteTier.of("com.example.puzzle", Group.GAMES, null))
        assertEquals(Tier.STANDARD, SiteTier.of("com.example.unknown", Group.OTHER, null))
    }

    @Test
    fun browsersGoBySiteOnly() {
        assertEquals(Tier.YOUTUBE, SiteTier.of("com.brave.browser", Group.BROWSERS, "m.youtube.com"))
        assertEquals(Tier.YOUTUBE, SiteTier.of("com.brave.browser", Group.BROWSERS, "youtube.com"))
        assertEquals(Tier.YOUTUBE, SiteTier.of("com.brave.browser", Group.BROWSERS, "youtu.be"))
        assertEquals(Tier.MEDIUM, SiteTier.of("com.brave.browser", Group.BROWSERS, "www.instagram.com"))
        assertEquals(Tier.STANDARD, SiteTier.of("com.brave.browser", Group.BROWSERS, "reddit.com"))
        assertEquals(Tier.STANDARD, SiteTier.of("com.brave.browser", Group.BROWSERS, null))
        // Never a substring: a look-alike host gets today's rules.
        assertEquals(Tier.STANDARD, SiteTier.forSite("notyoutube.com"))
        assertEquals(Tier.STANDARD, SiteTier.forSite("youtube.com.example.net"))
    }

    @Test
    fun browserSiteMustBeFreshAndFromThisVisit() {
        val now = 1_000_000L
        assertEquals("m.youtube.com", SiteTier.browserSite("b", "b", "m.youtube.com", now - 60_000, now - 120_000, now))
        // Read before the browser came back to the front: the page may be gone.
        assertNull(SiteTier.browserSite("b", "b", "m.youtube.com", now - 60_000, now - 30_000, now))
        // Too old.
        assertNull(SiteTier.browserSite("b", "b", "m.youtube.com", now - SiteTier.FRESH_MS - 1, 0, now))
        // Another browser's address.
        assertNull(SiteTier.browserSite("b", "other", "m.youtube.com", now - 1_000, 0, now))
    }

    @Test
    fun discountsOnlyWeakFindings() {
        val weak = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.38)
        val mid = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.52)
        val sure = BodyCheck.Result(BodyCheck.Kind.NUDITY, "FEMALE_BREAST_EXPOSED", 0.60)
        val covered = BodyCheck.Result(BodyCheck.Kind.SUGGESTIVE, "FEMALE_BREAST_COVERED", 0.70)
        assertTrue(SiteTier.discounts(Tier.YOUTUBE, weak))
        assertFalse(SiteTier.discounts(Tier.YOUTUBE, mid))
        assertTrue(SiteTier.discounts(Tier.YOUTUBE, covered))
        assertTrue(SiteTier.discounts(Tier.MEDIUM, weak))
        assertTrue(SiteTier.discounts(Tier.GAMES, mid))
        for (t in Tier.entries) assertFalse(SiteTier.discounts(t, sure))
        assertFalse(SiteTier.discounts(Tier.STANDARD, weak))
        assertFalse(SiteTier.discounts(Tier.STANDARD, covered))
        assertFalse(SiteTier.discounts(Tier.YOUTUBE, null))
    }
}
