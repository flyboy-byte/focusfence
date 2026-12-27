package app.focusfence.monitor

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import app.focusfence.dns.AppWeek

/**
 * Launchable apps first installed in the last week, from Android's own install dates: nothing new is recorded.
 * Apps that came with the phone are left out (their dates are the factory's or the last system update's).
 */
object AppInstalls {
    private const val FRESH_MS = 3_600_000L
    private var cached: Pair<Long, List<AppWeek.Install>>? = null

    /** Asking Android about every launchable app is many calls, and the report does it every 15 minutes. */
    @Synchronized
    fun recent(ctx: Context, now: Long = System.currentTimeMillis()): List<AppWeek.Install> {
        cached?.let { (at, list) -> if (now - at in 0 until FRESH_MS) return list }
        return query(ctx, now).also { cached = now to it }
    }

    private fun query(ctx: Context, now: Long): List<AppWeek.Install> {
        val pm = ctx.packageManager
        val launchable = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.distinct()
        }.getOrDefault(emptyList())
        val all = launchable.mapNotNull { pkg ->
            runCatching {
                val info = pm.getPackageInfo(pkg, 0)
                val app = info.applicationInfo ?: return@runCatching null
                if (app.flags and ApplicationInfo.FLAG_SYSTEM != 0) return@runCatching null
                AppWeek.Install(pkg, pm.getApplicationLabel(app).toString(), info.firstInstallTime)
            }.getOrNull()
        }
        return AppWeek.newInstalls(all, now, skip = setOf(ctx.packageName))
    }
}
