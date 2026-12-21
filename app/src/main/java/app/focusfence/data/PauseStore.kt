package app.focusfence.data

import android.content.Context
import android.os.SystemClock
import app.focusfence.dns.LogEvents
import app.focusfence.dns.Pause

/**
 * Plan 30: the pause's state, in the `focusfence` prefs file because the filter's own listener is how it hears of a change
 * ([KEY_REV] is bumped last, like the category reload). The end time is on the boot clock ([Pause.running]).
 */
/*
 * commit(), not apply() (lint ApplySharedPref): a pause that didn't reach disk before the process died would end with no
 * record, and the starts list is what the free pauses are counted from.
 */
@android.annotation.SuppressLint("ApplySharedPref")
object PauseStore {
    const val KEY_REV = "pause_rev"
    private const val KEY_UNTIL = "pause_until_elapsed"
    private const val KEY_BOOT = "pause_boot"
    private const val KEY_STARTED = "pause_started"
    private const val KEY_STARTS = "pause_starts"
    private const val KEY_FLAGGED = "pause_flagged"
    private const val KEY_UNCONFIRMED = "pause_unconfirmed"

    @Volatile private var bootCache = -1L

    fun boot(ctx: Context): Long {
        if (bootCache < 0) bootCache = android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 0).toLong()
        return bootCache
    }

    fun until(ctx: Context): Long = BlocklistStore.prefs(ctx).getLong(KEY_UNTIL, 0)
    fun savedBoot(ctx: Context): Long = BlocklistStore.prefs(ctx).getLong(KEY_BOOT, -1)

    fun running(ctx: Context, nowElapsed: Long = SystemClock.elapsedRealtime()): Boolean =
        Pause.running(until(ctx), savedBoot(ctx), nowElapsed, boot(ctx))

    fun remainingMs(ctx: Context): Long = if (running(ctx)) Pause.remainingMs(until(ctx), SystemClock.elapsedRealtime()) else 0

    private fun starts(ctx: Context): List<Long> =
        BlocklistStore.prefs(ctx).getString(KEY_STARTS, "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }

    fun freeLeft(ctx: Context, now: Long = System.currentTimeMillis()): Int = Pause.freeLeft(starts(ctx), now)

    /** The callers put a pause beyond the free ones behind the PAUSE_BLOCKING guard; the tunnel restart is theirs too. */
    @Synchronized
    fun start(ctx: Context, now: Long = System.currentTimeMillis()) {
        endIfOver(ctx)
        if (running(ctx)) return
        val kept = Pause.recent(starts(ctx), now) + now
        BlocklistStore.prefs(ctx).edit()
            .putString(KEY_STARTS, kept.takeLast(10).joinToString(","))
            .putLong(KEY_STARTED, now).putInt(KEY_FLAGGED, 0).putInt(KEY_UNCONFIRMED, 0)
            .putLong(KEY_UNTIL, SystemClock.elapsedRealtime() + Pause.DURATION_MS).putLong(KEY_BOOT, boot(ctx))
            .putLong(KEY_REV, now) // last: the filter reloads on this
            .commit()
        EventLog.activity(LogEvents.service(now, "pause", "started", "min=${Pause.DURATION_MS / 60_000}"), urgent = true)
    }

    /** Ends a pause the owner ended or that ran out. Returns whether one was open, so only the first caller restarts the tunnel. */
    @Synchronized
    fun end(ctx: Context, early: Boolean, now: Long = System.currentTimeMillis()): Boolean {
        val p = BlocklistStore.prefs(ctx)
        if (p.getLong(KEY_UNTIL, 0) <= 0) return false
        val flagged = p.getInt(KEY_FLAGGED, 0)
        val unconfirmed = p.getInt(KEY_UNCONFIRMED, 0)
        val minutes = ((now - p.getLong(KEY_STARTED, now)) / 60_000).toInt().coerceIn(1, (Pause.DURATION_MS / 60_000).toInt())
        p.edit().putLong(KEY_UNTIL, 0).putInt(KEY_FLAGGED, 0).putInt(KEY_UNCONFIRMED, 0).putLong(KEY_REV, now).commit()
        EventLog.activity(LogEvents.service(now, "pause", "ended", "min=$minutes,flagged=$flagged,early=$early,unconfirmed=$unconfirmed"), urgent = true)
        app.focusfence.BlockedNotice.showPauseOver(ctx, flagged)
        app.focusfence.sync.Sync.kick(ctx)
        return true
    }

    /** A pause that ran out while nothing was watching the clock (process killed, phone restarted). */
    fun endIfOver(ctx: Context): Boolean = until(ctx) > 0 && !running(ctx) && end(ctx, early = false)

    /** A risky front door was looked up and the address bar never showed it (an app's own web view, say): said in the end line, not an alert. */
    @Synchronized
    fun noteUnconfirmed(ctx: Context) {
        val p = BlocklistStore.prefs(ctx)
        p.edit().putInt(KEY_UNCONFIRMED, p.getInt(KEY_UNCONFIRMED, 0) + 1).commit()
    }

    /** A risky site opened during the pause: counted for the end line, and told to partners at once. */
    @Synchronized
    fun noteOpened(ctx: Context, category: String, how: String, now: Long = System.currentTimeMillis()) {
        val p = BlocklistStore.prefs(ctx)
        p.edit().putInt(KEY_FLAGGED, p.getInt(KEY_FLAGGED, 0) + 1).commit()
        // The category only: a site's name never goes in an alert.
        EventLog.activity(LogEvents.service(now, "pause", how, "cat=$category"), urgent = true)
        app.focusfence.sync.Sync.kick(ctx)
    }
}
