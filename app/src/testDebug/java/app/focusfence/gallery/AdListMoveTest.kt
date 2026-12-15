package app.focusfence.gallery

import app.focusfence.data.AdListMove
import app.focusfence.data.BlocklistStore
import app.focusfence.data.CategoryStore
import app.focusfence.data.ListDownloads
import app.focusfence.dns.Categories
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The old ad switch becomes the "Ads, trackers & malware" list (plan 29 C): nobody's ad blocking may quietly stop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AdListMoveTest {
    private val c: android.content.Context = RuntimeEnvironment.getApplication()
    private val prefs = BlocklistStore.prefs(c)
    private val file = File(c.filesDir, "adblock_hosts.txt")

    /** The manifest's start-up provider does this in the app. */
    @org.junit.Before fun workManager() {
        if (!androidx.work.WorkManager.isInitialized()) androidx.work.WorkManager.initialize(c, androidx.work.Configuration.Builder().build())
    }

    private fun old(on: Boolean) {
        prefs.edit().putBoolean("adblock_enabled", on).putInt("adblock_count", 1).putLong("adblock_updated_at", 1L).commit()
        file.writeText("0.0.0.0 ads.example\n")
    }

    private fun nothingOldIsLeft() {
        assertFalse(file.exists())
        assertTrue(prefs.all.keys.none { it.startsWith("adblock") })
    }

    @Test fun switchedOnMovesToTheListWithDownloadsOn() {
        old(on = true)
        CategoryStore.setPolicy(c, Categories.ADS, Categories.Policy.OFF)
        AdListMove.runOnce(c)
        assertEquals(Categories.Policy.BLOCK, CategoryStore.policy(c, Categories.ADS))
        assertTrue(ListDownloads.isOn(c))
        assertFalse("no list yet, so ads must not be shown as blocked", CategoryStore.adsBlocked(c))
        assertTrue(CategoryStore.waitingForDownload(c))
        nothingOldIsLeft()

        // Only once: a later choice by the owner stays.
        ListDownloads.setOn(c, false)
        AdListMove.runOnce(c)
        assertFalse(ListDownloads.isOn(c))
    }

    @Test fun switchedOffChangesNothingElse() {
        old(on = false)
        CategoryStore.setPolicy(c, Categories.ADS, Categories.Policy.OFF)
        AdListMove.runOnce(c)
        assertEquals(Categories.Policy.OFF, CategoryStore.policy(c, Categories.ADS))
        assertFalse(ListDownloads.isOn(c))
        nothingOldIsLeft()
    }
}
