package app.focusfence.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.UserManager
import androidx.core.content.ContextCompat
import app.focusfence.data.EventLog
import app.focusfence.data.StrictStore
import app.focusfence.dns.UserSwitch
import app.focusfence.sync.SyncWorker
import kotlin.concurrent.thread

/**
 * Logs the phone being switched to another user and back ([UserSwitch]). Registered for the whole process rather than
 * with [Monitor]'s receiver, which goes away when no service runs: a switch may take the accessibility service down
 * before the broadcast arrives.
 */
object UserSwitchWatch {
    private const val KEY_AWAY_SINCE = "user_away_since"
    private const val PUSH_WAIT_MS = 8_000L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_BACKGROUND -> note(context, false)
                Intent.ACTION_USER_FOREGROUND -> {
                    Monitor.restartA11yGrace(context)
                    note(context, true)
                }
                else -> return
            }
            // Hold the process until the alert is out (or a few seconds pass), rather than leave it to a job Android
            // may defer for a user in the background.
            val pending = if (isOrderedBroadcast) goAsync() else null
            val push = push(context)
            if (pending != null) thread { push.join(PUSH_WAIT_MS); pending.finish() }
        }
    }

    /** Call once per process, after [EventLog.init]. Also catches up on a switch that happened while we weren't running. */
    fun start(context: Context) {
        val app = context.applicationContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_BACKGROUND)
            addAction(Intent.ACTION_USER_FOREGROUND)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        note(app, inFront(app))
    }

    /** Whether the phone is on another user, as far as this one knows. */
    fun isAway(): Boolean = EventLog.prefs().getLong(KEY_AWAY_SINCE, UserSwitch.NOT_AWAY) != UserSwitch.NOT_AWAY

    private fun push(context: Context): Thread {
        val app = context.applicationContext
        return thread { runCatching { SyncWorker.pushAlertsNow(app) } }
    }

    /** One of our screens is showing, so this user is in front: the only catch-up there is before Android 12. */
    fun onScreenShown(context: Context) = note(context, true)

    private fun inFront(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val users = context.getSystemService(UserManager::class.java) ?: return null
        // A work profile is never the front user itself, so for an install in one the answer would always be "away".
        return runCatching {
            val profile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) users.isProfile else users.isManagedProfile
            if (profile) null else users.isUserForeground
        }.getOrNull()
    }

    @Synchronized
    private fun note(context: Context, foreground: Boolean?) {
        val prefs = EventLog.prefs()
        val change = UserSwitch.change(prefs.getLong(KEY_AWAY_SINCE, UserSwitch.NOT_AWAY), foreground, System.currentTimeMillis()) ?: return
        prefs.edit().putLong(KEY_AWAY_SINCE, change.awaySince).apply()
        StrictStore.noteComponent(context, UserSwitch.COMP, change.state, change.detail)
    }
}
