package app.focusfence.update

import android.content.Context
import app.focusfence.dns.UpdateCheck

/**
 * The F-Droid build's updater: none. F-Droid installs updates itself (plan 11, plan 23), so this build has no update
 * checks, no download code and no install permission. Same calls as the GitHub build's `Updates`, all doing nothing,
 * so shared screens compile unchanged; [SELF_UPDATE] lets them hide the update rows.
 */
object Updates {
    const val SELF_UPDATE = false

    fun launched() {}
    fun checkInBackground(c: Context, opened: Boolean = false, onDone: ((UpdateCheck.Offer?) -> Unit)? = null) { onDone?.invoke(null) }
    fun isEnabled(c: Context): Boolean = false
    fun setEnabled(c: Context, on: Boolean) {}
    fun schedule(c: Context) {}
    fun installedVersion(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }
    fun fetchOffer(c: Context): UpdateCheck.Offer? = null
    fun recentReleases(count: Int = 6): List<Pair<String, String>> = emptyList()
    fun pendingOffer(c: Context): UpdateCheck.Offer? = null
    fun dismissBanner(c: Context, tag: String) {}
    fun undismiss(c: Context) {}
    fun homeIntent(c: Context): android.content.Intent = android.content.Intent(c, app.focusfence.MainActivity::class.java)
}
