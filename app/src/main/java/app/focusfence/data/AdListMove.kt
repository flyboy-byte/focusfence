package app.focusfence.data

import android.content.Context
import app.focusfence.dns.Categories
import app.focusfence.dns.LogEvents
import java.io.File

/**
 * Plan 29 C: there used to be two ad blockers, a switch in Settings with its own list and the "Ads, trackers & malware"
 * block list. Only the block list is left. A phone with the old switch on gets that list on Block with downloads on, so
 * ads stay blocked; the old list's file and settings are deleted. Must run before [ListRefresh.schedule], which fetches
 * the list, and before the filter starts.
 */
object AdListMove {
    private const val OLD_ENABLED = "adblock_enabled"
    private val OLD_KEYS = listOf(OLD_ENABLED, "adblock_updated_at", "adblock_count")
    private val OLD_FILES = listOf("adblock_hosts.txt", "adblock_hosts.txt.tmp")

    fun runOnce(context: Context) {
        val prefs = BlocklistStore.prefs(context)
        if (OLD_KEYS.none { prefs.contains(it) }) return
        if (prefs.getBoolean(OLD_ENABLED, false)) {
            if (CategoryStore.policy(context, Categories.ADS) != Categories.Policy.BLOCK) {
                CategoryStore.setPolicy(context, Categories.ADS, Categories.Policy.BLOCK)
            }
            ListDownloads.setOn(context, true)
            EventLog.diag(LogEvents.service(System.currentTimeMillis(), "adlist", "moved", "list=${Categories.ADS}"))
        }
        for (name in OLD_FILES) File(context.filesDir, name).delete()
        prefs.edit().apply { OLD_KEYS.forEach { remove(it) } }.apply()
    }
}
