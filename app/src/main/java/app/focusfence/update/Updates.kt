package app.focusfence.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.focusfence.R
import app.focusfence.data.EventLog
import app.focusfence.dns.LogEvents
import app.focusfence.dns.UpdateCheck
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Self-update, notify-and-tap (decided 2026-11-24): ask GitHub for the latest release on every launch, and at
 * most every 20 minutes otherwise: when the screen comes on (the VPN service is always running), and from a WorkManager backstop.
 * If it's newer, Home shows a banner and one notification goes out per version. Timing copied from Tokalot after
 * 2.16 sat unnoticed: a once-a-day background job alone wasn't enough. Nothing downloads until the owner taps it ([UpdateActivity]), and Android's own install
 * screen still asks. Automatic checks are off until the owner turns them on (2026-12-14): GitHub sees the phone's IP, the
 * download skips any app store's checks, and F-Droid requires opt-in (docs/plans/11-fdroid.md).
 *
 * Own prefs file: nothing in the VPN or accessibility listeners depends on it.
 */
object Updates {
    private const val PREFS = "focusfence_update"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SOURCE_TOLD = "source_told"
    private const val KEY_ASK = "ask_once"
    private const val KEY_IGNORES = "ignores"
    private const val KEY_IGNORED_TAG = "ignored_tag"
    private const val KEY_LAST_CHECK = "last_check"
    private const val KEY_NOTIFIED_TAG = "notified_tag"
    private const val KEY_OFFER = "offer"
    private const val KEY_DISMISSED_TAG = "dismissed_tag"
    private const val WORK = "focusfence_update_check"
    private const val CHANNEL = "app_updates"
    private const val NOTIFICATION_ID = 0x0FF0_0001
    private const val RETRY_MS = 30 * 60_000L

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var lastAttempt = 0L
    @Volatile private var launchChecked = false

    /**
     * FocusFenceApp calls this each time the app comes to the foreground (cold start or back from another app, not
     * a rotation or a move between our screens), so Home's next check always runs.
     */
    fun launched() { launchChecked = false }

    /**
     * Checks on a background thread if one is due, then calls [onDone] (on that thread) with the offer, if any.
     * Cheap to call often: it returns at once unless the last successful check is 20 minutes old, and a failed one
     * (offline) waits 30 minutes before the next try. [opened] from Home: the first call after a launch
     * ([launched]) always checks.
     */
    fun checkInBackground(c: Context, opened: Boolean = false, onDone: ((UpdateCheck.Offer?) -> Unit)? = null) {
        val app = c.applicationContext
        val now = System.currentTimeMillis()
        if (!isEnabled(app)) return
        val launch = opened && !launchChecked && !UpdateCheck.slowed(ignores(app))
        if (!launch && (!isDue(app) || now - lastAttempt < RETRY_MS)) return
        if (!running.compareAndSet(false, true)) return
        if (opened) launchChecked = true
        lastAttempt = now
        Thread {
            try {
                val offer = fetchQuietly(app)
                offer?.let { notifyOnce(app, it) }
                onDone?.invoke(offer)
            } finally {
                running.set(false)
            }
        }.start()
    }

    /** The same check, on the caller's thread (WorkManager's), so the process stays up until it's done. */
    fun checkBlocking(c: Context) {
        val app = c.applicationContext
        if (!isEnabled(app) || !isDue(app)) return
        if (!running.compareAndSet(false, true)) return
        lastAttempt = System.currentTimeMillis()
        try {
            fetchQuietly(app)?.let { notifyOnce(app, it) }
        } finally {
            running.set(false)
        }
    }

    /** A background check: a failure goes to diag (once until it changes), and the next one tries again. */
    private fun fetchQuietly(app: Context): UpdateCheck.Offer? = runCatching { fetchOffer(app) }
        .onFailure { EventLog.errorOnce("update", "check", "${it.javaClass.simpleName}: ${it.message}") }
        .getOrNull()

    fun isEnabled(c: Context): Boolean = prefs(c).getBoolean(KEY_ENABLED, false)

    /**
     * Starts the download the owner tapped. Check now works with automatic checks off, so someone may never have been told
     * that updates skip any app store's checks: they are, once, before the first download.
     */
    fun install(activity: android.app.Activity, offer: UpdateCheck.Offer) {
        if (isEnabled(activity) || prefs(activity).getBoolean(KEY_SOURCE_TOLD, false)) return Installer.start(activity, offer)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_source_title)
            .setMessage(R.string.update_source_body)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.update_source_yes) { _, _ ->
                prefs(activity).edit().putBoolean(KEY_SOURCE_TOLD, true).apply()
                Installer.start(activity, offer)
            }
            .show()
    }

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply { if (!on) remove(KEY_OFFER) }.remove(KEY_IGNORES).apply()
        schedule(c)
    }

    /** An install that used to check on its own and never chose: ask it once ([setEnabled] is the answer). */
    fun shouldAsk(c: Context): Boolean = prefs(c).getBoolean(KEY_ASK, false) && !prefs(c).contains(KEY_ENABLED)

    /** Decided at the first start of a version with opt-in checks, before Check now can record a check. */
    private fun decideAsk(c: Context) {
        val p = prefs(c)
        if (p.contains(KEY_ASK)) return
        val ask = UpdateCheck.askOnce(p.contains(KEY_ENABLED), p.getLong(KEY_LAST_CHECK, 0) > 0)
        p.edit().putBoolean(KEY_ASK, ask).apply { if (ask) remove(KEY_OFFER) }.apply()
    }

    fun schedule(c: Context) {
        decideAsk(c)
        val wm = WorkManager.getInstance(c)
        if (!isEnabled(c)) {
            wm.cancelUniqueWork(WORK)
            return
        }
        // A backstop for when the app is not opened: the 20-minute limit (UpdateCheck.isDue) still applies. UPDATE so phones that scheduled the old 12-hour period pick up the new one.
        wm.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build(),
        )
    }

    fun installedVersion(c: Context): String = try {
        c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    /**
     * Asks GitHub for the latest release. Blocking; call off the main thread. Null when nothing newer; throws when
     * GitHub can't be reached. The answer is remembered for Home's update banner ([pendingOffer]).
     */
    fun fetchOffer(c: Context): UpdateCheck.Offer? {
        val offer = UpdateCheck.offer(parse(get(UpdateCheck.LATEST_URL)), installedVersion(c))
        prefs(c).edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).putString(KEY_OFFER, offer?.let { toJson(it) }).apply()
        return offer
    }

    /** The last few releases, newest first, for the What's new screen: (version, plain notes). Blocking. */
    fun recentReleases(count: Int = 6): List<Pair<String, String>> {
        val arr = org.json.JSONArray(get(UpdateCheck.RELEASES_URL + "?per_page=$count"))
        return (0 until arr.length()).map { parse(arr.getJSONObject(it).toString()) }
            .filter { !it.draft && !it.prerelease && UpdateCheck.isAppTag(it.tag) }
            .map { UpdateCheck.versionOf(it.tag) to UpdateCheck.userNotes(it.body) }
    }

    private fun get(url: String): String {
        app.focusfence.data.ConnectionLog.mark(app.focusfence.dns.Connections.Kind.UPDATE_CHECK)
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "FocusFenceAC")
        return try {
            check(conn.responseCode == 200) { "GitHub answered ${conn.responseCode}" }
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect() // a one-off request; nothing to keep alive
        }
    }

    /** The newer version found by the last check, unless the owner dismissed its banner or already has it. */
    fun pendingOffer(c: Context): UpdateCheck.Offer? {
        val o = prefs(c).getString(KEY_OFFER, null)?.let { runCatching { fromJson(it) }.getOrNull() } ?: return null
        if (app.focusfence.dns.Digest.compareVersions(o.version, installedVersion(c)) <= 0) return null
        if (prefs(c).getString(KEY_DISMISSED_TAG, null) == o.tag) return null
        return o
    }

    /**
     * The banner's Ignore: hides it until the next version. With automatic checks on, each ignored version counts
     * ([UpdateCheck.slowed], [UpdateCheck.turnsOff]). True when this one turned the checks off.
     */
    fun dismissBanner(c: Context, tag: String): Boolean {
        val p = prefs(c)
        p.edit().putString(KEY_DISMISSED_TAG, tag).apply()
        if (!isEnabled(c) || p.getString(KEY_IGNORED_TAG, null) == tag) return false
        val n = ignores(c) + 1
        p.edit().putString(KEY_IGNORED_TAG, tag).putInt(KEY_IGNORES, n).apply()
        if (!UpdateCheck.turnsOff(n)) return false
        setEnabled(c, false)
        return true
    }

    /** Asked for the update (notification, Check now): show the banner again even if it was dismissed. */
    fun undismiss(c: Context) {
        prefs(c).edit().remove(KEY_DISMISSED_TAG).apply()
    }

    /** Home, with the update banner showing: where the update happens since 2.24. */
    fun homeIntent(c: Context): android.content.Intent = android.content.Intent(c, app.focusfence.MainActivity::class.java)
        .putExtra(app.focusfence.MainActivity.EXTRA_SHOW_UPDATE, true)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun toJson(o: UpdateCheck.Offer) = JSONObject()
        .put("version", o.version).put("tag", o.tag).put("apk", o.apkUrl).put("size", o.size)
        .put("page", o.pageUrl).put("notes", o.notes).toString()

    private fun fromJson(s: String): UpdateCheck.Offer = JSONObject(s).let {
        UpdateCheck.Offer(it.getString("version"), it.getString("tag"), it.getString("apk"), it.optLong("size"), it.optString("page"), it.optString("notes"))
    }

    private fun parse(body: String): UpdateCheck.Release {
        val o = JSONObject(body)
        val arr = o.optJSONArray("assets")
        val assets = (0 until (arr?.length() ?: 0)).map { i ->
            val a = arr!!.getJSONObject(i)
            UpdateCheck.Asset(a.optString("name"), a.optString("browser_download_url"), a.optLong("size"))
        }
        return UpdateCheck.Release(
            o.optString("tag_name"), o.optBoolean("draft"), o.optBoolean("prerelease"), assets, o.optString("html_url"),
            o.optString("body"),
        )
    }

    /** When GitHub was last asked; 0 if never. */
    fun lastCheck(c: Context): Long = prefs(c).getLong(KEY_LAST_CHECK, 0)

    fun isDue(c: Context): Boolean =
        UpdateCheck.isDue(prefs(c).getLong(KEY_LAST_CHECK, 0), System.currentTimeMillis(), ignores(c))

    private fun ignores(c: Context): Int = prefs(c).getInt(KEY_IGNORES, 0)

    /** An update was taken: start the count of ignored ones again. */
    fun resetIgnores(c: Context) {
        prefs(c).edit().remove(KEY_IGNORES).apply()
    }

    /** One notification per new version, so a dismissed one doesn't come back every day. */
    fun notifyOnce(c: Context, offer: UpdateCheck.Offer) {
        val p = prefs(c)
        if (p.getString(KEY_NOTIFIED_TAG, null) == offer.tag) return
        p.edit().putString(KEY_NOTIFIED_TAG, offer.tag).apply()
        EventLog.activity(LogEvents.service(System.currentTimeMillis(), "update", "available", offer.version))
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, c.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            c, 0, homeIntent(c),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_shield)
                .setContentTitle(c.getString(R.string.update_available_title, UpdateCheck.shortVersion(offer.version)))
                .setContentText(c.getString(R.string.update_available_text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelNotification(c: Context) {
        c.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }
}

class UpdateWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        // Offline, rate-limited or GitHub down: try again at the next wake, no noise.
        Updates.checkBlocking(applicationContext)
        return Result.success()
    }
}
