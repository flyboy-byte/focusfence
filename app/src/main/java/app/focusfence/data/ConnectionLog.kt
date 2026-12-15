package app.focusfence.data

import android.content.Context
import android.content.SharedPreferences
import app.focusfence.dns.Connections.Kind
import java.util.concurrent.atomic.AtomicLongArray

/**
 * When each kind of connection was last opened, for the Connections screen: one time per kind, never an address or a
 * name looked up. [mark] sits on the DNS relay path, so it is a memory write; the time reaches disk at most every
 * [SAVE_MS] per kind. Own prefs file: no service listens to it, and it is never sent anywhere.
 */
object ConnectionLog {
    private const val PREFS = "focusfence_connections"
    private const val SAVE_MS = 10 * 60_000L
    private val last = AtomicLongArray(Kind.values().size)
    private val saved = AtomicLongArray(Kind.values().size)
    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun mark(kind: Kind) {
        val now = System.currentTimeMillis()
        val i = kind.ordinal
        last.set(i, now)
        val before = saved.get(i)
        val p = prefs ?: return
        // before > now: the clock was set back.
        if ((now - before >= SAVE_MS || before > now) && saved.compareAndSet(i, before, now)) p.edit().putLong(kind.name, now).apply()
    }

    /** 0 if none was recorded. */
    fun lastAt(kind: Kind): Long = maxOf(last.get(kind.ordinal), prefs?.getLong(kind.name, 0) ?: 0)
}
