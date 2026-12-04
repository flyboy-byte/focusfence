package app.focusfence.sync

import android.content.Context
import android.graphics.Bitmap
import app.focusfence.data.EventLog
import app.focusfence.dns.AutoShare
import app.focusfence.dns.LogEvents
import app.focusfence.dns.ShareSeal
import app.focusfence.dns.ShareState
import app.focusfence.dns.ShotBlur
import org.json.JSONObject
import java.io.File

/**
 * Screenshots the owner chose to share (Phase 2, level B). Only the 48-pixel [ShotBlur] thumbnail is ever written here or
 * sent, never the original; [SyncWorker] seals each one with the report key and posts it as its own report slice, so
 * the server holds ciphertext only (D-023) and the partner's browser decrypts it next to the report.
 */
object ShareQueue {
    private fun dir(ctx: Context) = File(ctx.filesDir, "shares").apply { mkdirs() }

    fun thumbnail(bitmap: Bitmap): ShotBlur.Thumb {
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return ShotBlur.thumbnail(px, bitmap.width, bitmap.height)
    }

    /** A bitmap of the thumbnail, scaled up with smoothing, exactly what the partner will see. */
    fun preview(t: ShotBlur.Thumb, width: Int): Bitmap {
        val px = IntArray(t.w * t.h) { i ->
            (0xff shl 24) or ((t.rgb[i * 3].toInt() and 0xff) shl 16) or ((t.rgb[i * 3 + 1].toInt() and 0xff) shl 8) or (t.rgb[i * 3 + 2].toInt() and 0xff)
        }
        val small = Bitmap.createBitmap(px, t.w, t.h, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(small, width, maxOf(1, width * t.h / t.w), true)
    }

    /**
     * Queues a thumbnail and returns its id. [auto] (D-037): a flagged shot nobody chose to send. It waits
     * [AutoShare.DELAY_MS] so the owner can add a note, is labelled "sent automatically" for the partner, and its
     * partner alert is logged when it actually goes ([sent]), so the alert never arrives before the picture.
     */
    fun enqueue(ctx: Context, t: ShotBlur.Thumb, shotT: Long, app: String, label: String, percent: Int, note: String, auto: Boolean = false): String {
        val now = System.currentTimeMillis()
        val sendAt = AutoShare.sendAt(now, auto)
        val env = JSONObject().apply {
            put("kind", "shot"); put("v", 1); put("t", now); put("shot_t", shotT)
            put("app", app); put("label", label); put("pct", percent); put("note", note.take(200))
            put("w", t.w); put("h", t.h)
            put("rgb", java.util.Base64.getEncoder().encodeToString(t.rgb))
            if (auto) { put("auto", true); put("send_at", sendAt) }
        }
        // Two shares in one millisecond must not write the same file.
        val id = "$now-" + java.util.UUID.randomUUID().toString().take(4)
        File(dir(ctx), "$id.json").writeText(env.toString())
        if (auto) {
            EventLog.activity(LogEvents.service(now, "partner", "shot_auto_queued", "$label $percent%"), urgent = true)
            Sync.kickAfter(ctx, id, AutoShare.DELAY_MS)
        } else {
            Sync.kick(ctx)
        }
        return id
    }

    /** Adds an owner note before the first upload attempt freezes the payload. */
    fun addNote(ctx: Context, id: String, note: String): Boolean = synchronized(this) {
        val f = File(dir(ctx), "$id.json")
        if (!f.exists() || sealedFile(f).exists()) return false
        val env = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return false
        env.put("note", note.take(200))
        val tmp = File(dir(ctx), "$id.tmp")
        tmp.writeText(env.toString())
        tmp.renameTo(f)
    }

    private fun sealedFile(f: File) = File(f.parentFile, f.name.substringBeforeLast('.') + ".sealed")

    /** The bytes to send for [f]: sealed at its first attempt and kept until it is on the server ([ShareSeal]). */
    fun sealed(f: File, keyId: String, seal: () -> String): ShareSeal.Sealed {
        val kept = sealedFile(f)
        val old = kept.takeIf { it.exists() }?.readText()
        val s = ShareSeal.reuse(old, keyId, System.currentTimeMillis(), seal)
        if (s.encode() != old) {
            val tmp = File(f.parentFile, kept.name + ".tmp")
            tmp.writeText(s.encode())
            check(tmp.renameTo(kept)) { "Could not persist the sealed share" }
        }
        return s
    }

    private const val LEDGER = "focusfence_shares"
    private const val LEDGER_KEEP = 200

    /** Where the share [id] is now ([ShareState]), and when it reached the server if it has. */
    fun state(ctx: Context, id: String, now: Long): Pair<ShareState.State, Long> {
        val json = File(dir(ctx), "$id.json")
        val sending = File(dir(ctx), "$id.sending")
        val ledger = ctx.getSharedPreferences(LEDGER, Context.MODE_PRIVATE)
        fun at(key: String) = ledger.getLong(key, 0).takeIf { it > 0 }
        val sentMs = at(id)
        val sendAt = if (json.exists()) runCatching { JSONObject(json.readText()).optLong("send_at") }.getOrDefault(0) else 0L
        val file = if (sending.exists()) "sending" else if (json.exists()) "json" else null
        val failed = at(FAILED + id)
        val state = ShareState.of(file, sendAt, sentMs, now, failed, at(EXPIRED + id))
        return state to (sentMs ?: sendAt)
    }

    private const val FAILED = "failed:"
    private const val EXPIRED = "expired:"

    private fun remember(ctx: Context, key: String, now: Long) {
        val p = ctx.getSharedPreferences(LEDGER, Context.MODE_PRIVATE)
        val old = p.all.entries.sortedBy { it.value as? Long ?: 0 }.dropLast(LEDGER_KEEP - 1)
        p.edit().apply { old.forEach { remove(it.key) }; putLong(key, now) }.apply()
    }

    /** Called after an upload: an automatic share's partner alert goes now that the picture is there. */
    fun sent(ctx: Context, f: File) {
        val env = runCatching { JSONObject(f.readText()) }.getOrNull()
        remember(ctx, f.name.substringBeforeLast('.'), System.currentTimeMillis())
        synchronized(this) { f.delete(); sealedFile(f).delete() }
        if (env != null) {
            val auto = env.optBoolean("auto")
            val label = env.optString("label")
            val percent = env.optInt("pct")
            val state = if (auto) "shot_auto_sent" else "shot_manual_sent"
            val detail = if (auto) AutoShare.sentText(label, percent) else "$label $percent%"
            EventLog.activity(LogEvents.service(System.currentTimeMillis(), "partner", state, detail), urgent = true)
        }
    }

    /**
     * Marks a due share as being uploaded, so a note arriving mid-upload is refused ("already sent") rather than
     * accepted and lost. A file left `.sending` by a crash is picked up again by [due]; only one sync runs at a time.
     */
    fun claim(ctx: Context, f: File): File? = synchronized(this) {
        if (f.name.endsWith(".sending")) return f
        val to = File(dir(ctx), f.name.removeSuffix(".json") + ".sending")
        if (f.renameTo(to)) to else null
    }

    /** An upload failed: put it back so notes can still be added until the next try. */
    fun release(ctx: Context, f: File) = synchronized(this) {
        remember(ctx, FAILED + f.name.substringBeforeLast('.'), System.currentTimeMillis())
        if (f.name.endsWith(".sending")) f.renameTo(File(dir(ctx), f.name.removeSuffix(".sending") + ".json"))
    }

    fun pending(ctx: Context): List<File> = dir(ctx).listFiles { f -> f.name.endsWith(".json") || f.name.endsWith(".sending") }.orEmpty().sortedBy { it.name }

    /** Gives up on a picture that has waited [ShareState.EXPIRE_MS], and says so in the report. */
    private fun expire(ctx: Context, f: File, now: Long): Boolean {
        val id = f.name.substringBeforeLast('.')
        if (!ShareState.expired(id.substringBefore('-').toLongOrNull() ?: 0, now)) return false
        synchronized(this) { f.delete(); sealedFile(f).delete() }
        remember(ctx, EXPIRED + id, now)
        EventLog.activity(LogEvents.service(now, "partner", "shot_expired", "never reached the server"), urgent = true)
        return true
    }

    /** The queued shares whose time has come (manual ones at once, automatic ones after the delay). */
    fun due(ctx: Context, now: Long): List<File> {
        val ledger = ctx.getSharedPreferences(LEDGER, Context.MODE_PRIVATE)
        return pending(ctx).filterNot { expire(ctx, it, now) }.filter { f ->
            val sendAt = runCatching { JSONObject(f.readText()).optLong("send_at") }.getOrDefault(0)
            AutoShare.isDue(sendAt, now)
        }.sortedBy { ledger.getLong(FAILED + it.name.substringBeforeLast('.'), 0L) }
    }
}
