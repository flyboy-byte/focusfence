package app.focusfence.sync

import android.content.Context
import app.focusfence.data.EventLog
import app.focusfence.data.MonitorSettings
import app.focusfence.dns.B64
import app.focusfence.dns.Ecies
import app.focusfence.dns.InviteLink
import app.focusfence.dns.LogEvents
import app.focusfence.dns.LogJson
import app.focusfence.dns.PhoneMove
import org.json.JSONObject

/**
 * Plan 28 (D-054): the phone's side of moving to a new phone, for the old phone, the new one and a partner who approves.
 * All blocking: run off the main thread. The rules and what is signed are in [PhoneMove].
 */
/*
 * commit(), not apply() (lint ApplySharedPref): a process killed in between would lose the only key that opens the old
 * phone's list, or forget a move the server has already made.
 */
@android.annotation.SuppressLint("ApplySharedPref")
object PhoneMover {
    private const val PENDING = "move_pending"
    private const val FOLLOW = "move_follow"
    private const val KNOWN = "move_known_devices"
    private const val WAITING = "move_waiting"
    private const val MOVED_TO = "moved_to"

    class Offer(val moveId: String, val code: String, val expiresMs: Long, val qrUrl: String)
    class Claim(val state: String, val label: String, val newSpki: String, val listSpki: String)
    /** A move this phone asked for. [code] is empty when the old phone made it; [byMs] when the old phone's hour ends. */
    class Pending(val server: String, val moveId: String, val code: String, val wrapped: String, val listSpki: String, val expiresMs: Long,
                  val state: String = PhoneMove.OPEN, val by: String = "", val byMs: Long = 0) {
        val lost: Boolean get() = code.isNotEmpty()
    }
    /** A partner approved another phone in this one's place; it can still be stopped. */
    class Stoppable(val moveId: String, val label: String, val by: String, val atMs: Long)
    class Checked(val moveId: String, val label: String, val lastSeenMs: Long, val waits: Boolean, val answer: String)

    fun label(): String = android.os.Build.MODEL?.take(40).orEmpty().ifEmpty { "Phone" }

    private fun say(r: Api.Response): Nothing {
        // A server from before 2.10.0 has no such page, so its 404 carries no explanation.
        if (r.code == 404 && r.body == null) error("Your server needs updating first. Ask whoever runs it to update to 2.10.0 or later.")
        error(r.body?.optString("error")?.takeIf { it.isNotEmpty() } ?: "The server said no (HTTP ${r.code}).")
    }

    // ---- the old phone ----------------------------------------------------------

    fun offer(ctx: Context): Offer {
        val r = Accountability.api(ctx).post("/v1/move/offer", Accountability.signed(ctx, PhoneMove.OFFER))
        val b = r.body
        if (r.code != 200 || b == null) say(r)
        return Offer(b.getString("moveId"), InviteLink.normalizeCode(b.getString("code")), b.getLong("expiresMs"), b.getString("qrUrl"))
    }

    fun claim(ctx: Context, moveId: String): Claim {
        val r = Accountability.api(ctx).post("/v1/move/status", Accountability.signed(ctx, PhoneMove.STATUS, moveId).put("moveId", moveId))
        val b = r.body
        if (r.code != 200 || b == null) say(r)
        return Claim(b.getString("state"), b.optString("label"), b.optString("publicKeySpki"), b.optString("listSpki"))
    }

    /** The person checked the digits and said yes. Hands over the list of followed reports, sealed to the new phone. */
    fun confirm(ctx: Context, moveId: String, c: Claim) {
        runCatching { SyncWorker.pushAlertsNow(ctx) } // the old phone's last alerts can't follow once its key is replaced
        val followed = SyncStore.seen(ctx).filter { !it.linkGone }.mapNotNull { s ->
            InviteLink.server(s.server)?.let { PhoneMove.Followed(it, s.token, s.owner, s.id, s.deviceId, s.group) }
        }
        val list = PhoneMove.encode(PhoneMove.Handover(followed, pins(ctx)))
        val sealed = B64.encodeUrl(Ecies.encrypt(list.toByteArray(), Ecies.publicKeyFromSpki(B64.decode(c.listSpki)), PhoneMove.INFO_LIST))
        val r = Accountability.api(ctx).post("/v1/move/confirm",
            Accountability.signed(ctx, PhoneMove.CONFIRM, PhoneMove.confirmExtra(moveId, c.newSpki, c.listSpki, sealed))
                .put("moveId", moveId).put("publicKeySpki", c.newSpki).put("listSpki", c.listSpki).put("sealed", sealed))
        if (r.code != 200) say(r)
        movedAway(ctx, c.label, byPartner = false)
    }

    /**
     * Another phone took this one's place. Moved from here, the reports it followed went along. Approved by a partner, this
     * phone keeps following those: the new phone never got them.
     */
    @Synchronized
    fun movedAway(ctx: Context, label: String, byPartner: Boolean) {
        if (SyncStore.deviceId(ctx) == null) return
        SyncStore.clearEnrollment(ctx)
        SyncStore.setServerUrl(ctx, "")
        SyncStore.setEnrollCode(ctx, "")
        SyncStore.setPartnerCount(ctx, 0)
        if (!byPartner) SyncStore.seen(ctx).forEach { SyncStore.removeSeen(ctx, it) }
        SyncStore.prefs(ctx).edit().putString(MOVED_TO, label.ifEmpty { "another phone" }).remove(WAITING).commit()
        EventLog.activity(LogEvents.service(System.currentTimeMillis(), "partner", "moved_out", label), urgent = true)
        Sync.schedule(ctx)
    }

    /** The phone that took over, until this one joins a server again. */
    fun movedTo(ctx: Context): String? = SyncStore.prefs(ctx).getString(MOVED_TO, null)

    /** The heartbeat's `move`: null when there is none. */
    fun saveStoppable(ctx: Context, o: JSONObject?) {
        val p = SyncStore.prefs(ctx)
        if (o == null) { if (p.contains(WAITING)) p.edit().remove(WAITING).apply() } else p.edit().putString(WAITING, o.toString()).apply()
    }

    fun stoppable(ctx: Context, now: Long = System.currentTimeMillis()): Stoppable? =
        SyncStore.prefs(ctx).getString(WAITING, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { Stoppable(it.optString("id"), it.optString("label"), it.optString("by"), it.optLong("atMs")) }
            ?.takeIf { it.moveId.isNotEmpty() && now < it.atMs + PhoneMove.KEEP_MS }

    fun stop(ctx: Context, s: Stoppable) {
        val r = Accountability.api(ctx).post("/v1/move/stop", Accountability.signed(ctx, PhoneMove.STOP, s.moveId).put("moveId", s.moveId))
        if (r.code != 200) say(r)
        saveStoppable(ctx, null)
        EventLog.activity(LogEvents.service(System.currentTimeMillis(), "partner", "move_stopped", s.label), urgent = true)
    }

    // ---- the new phone ------------------------------------------------------------

    /** With the old phone's [code], or without one when it's gone: then the answer carries a code for a partner to type. */
    fun start(ctx: Context, server: String, code: String): Pending {
        val srv = InviteLink.server(server) ?: error("Type the server's address. Any partner can read it out: it's in the address of your report.")
        val own = SyncStore.serverUrl(ctx).trimEnd('/')
        check(SyncStore.deviceId(ctx) == null || own == srv) {
            "This phone is on ${own.removePrefix("https://")} already. Leave that server first (Partners → Server)."
        }
        val key = PartnerKey.create()
        val r = Api(srv).post("/v1/move/start", JSONObject().put("publicKeySpki", DeviceKey.publicSpkiB64()).put("label", label())
            .put("code", InviteLink.normalizeCode(code)).put("listSpki", key.publicSpkiB64))
        val b = r.body
        if (r.code != 200 || b == null) say(r)
        val p = Pending(srv, b.getString("moveId"), InviteLink.normalizeCode(b.optString("code")), key.wrapped, key.publicSpkiB64, b.getLong("expiresMs"))
        save(ctx, p)
        Sync.schedule(ctx)
        return p
    }

    private fun save(ctx: Context, p: Pending) {
        SyncStore.prefs(ctx).edit().putString(PENDING, LogJson.encode(linkedMapOf("server" to p.server, "move" to p.moveId, "code" to p.code,
            "wrapped" to p.wrapped, "list" to p.listSpki, "expires" to p.expiresMs, "state" to p.state, "by" to p.by, "at" to p.byMs))).commit()
    }

    fun pending(ctx: Context): Pending? {
        val m = SyncStore.prefs(ctx).getString(PENDING, null)?.let(LogJson::decode) ?: return null
        fun s(k: String) = m[k] as? String ?: ""
        return Pending(s("server"), s("move"), s("code"), s("wrapped"), s("list"), m["expires"] as? Long ?: 0, s("state"), s("by"), m["at"] as? Long ?: 0)
    }

    fun digits(p: Pending): String = PhoneMove.digits(p.moveId, DeviceKey.publicSpkiB64(), p.listSpki)

    /** Forgets a move this phone asked for. One a partner already approved still needs the new phone to ask for it. */
    fun cancel(ctx: Context) { SyncStore.prefs(ctx).edit().remove(PENDING).commit() }

    /** Whether sync has something of a move left to do. */
    fun hasWork(ctx: Context): Boolean = SyncStore.prefs(ctx).let { it.contains(PENDING) || it.contains(FOLLOW) }

    /** Asks how the move went and, when it happened, takes over. Returns the state, or null when nothing was asked. */
    @Synchronized
    fun poll(ctx: Context): String? {
        val p = pending(ctx) ?: return null
        val t = System.currentTimeMillis()
        val r = Api(p.server).post("/v1/move/result", JSONObject().put("moveId", p.moveId).put("t", t)
            .put("signature", DeviceKey.sign("${PhoneMove.RESULT}|${p.moveId}|$t|".toByteArray())))
        val b = r.body
        if (r.code == 404 && b != null) { cancel(ctx); say(r) }
        if (r.code != 200 || b == null) say(r)
        val state = b.getString("state")
        when (state) {
            PhoneMove.DONE -> arrive(ctx, p, b)
            PhoneMove.STOPPED -> cancel(ctx)
            else -> if (state != p.state) save(ctx, Pending(p.server, p.moveId, p.code, p.wrapped, p.listSpki, p.expiresMs, state, b.optString("by"), b.optLong("atMs")))
        }
        return state
    }

    private fun arrive(ctx: Context, p: Pending, b: JSONObject) {
        EventLog.init(ctx)
        val now = System.currentTimeMillis()
        val list = b.optString("sealed").takeIf { it.isNotEmpty() }?.let { s ->
            runCatching { PhoneMove.decode(PartnerKey.open(p.wrapped, s, PhoneMove.INFO_LIST)) }
                .onFailure { EventLog.diag(LogEvents.error(now, "move", "list", it.javaClass.simpleName)) }.getOrNull()
        }
        SyncStore.setServerUrl(ctx, p.server)
        SyncStore.setEnrolled(ctx, b.getString("deviceId"), EventLog.currentSeq(EventLog.Channel.ACTIVITY))
        SyncStore.setOwnerNoticeSeq(ctx, b.optLong("noticeSeq"))
        SyncStore.setOwnerNoticeT(ctx, now)
        b.optString("ownerName").takeIf { it.isNotBlank() }?.let { SyncStore.setOwnerName(ctx, it) }
        if (list != null && list.pins.isNotEmpty()) pinPrefs(ctx).edit().putStringSet("sealed_devices", pins(ctx) + list.pins).commit()
        SyncStore.prefs(ctx).edit().remove(PENDING).apply {
            if (list != null && list.followed.isNotEmpty()) putString(FOLLOW, PhoneMove.encode(PhoneMove.Handover(list.followed, emptySet())))
        }.commit()
        // Best effort: devices that read this report before the move are not news when this phone's key goes to them.
        runCatching { Accountability.partners(ctx) }.getOrNull()?.let { ps ->
            SyncStore.prefs(ctx).edit().putStringSet(KNOWN, ps.partners.flatMap { x -> x.devices.map { it.id } }.toSet()).commit()
        }
        val checks = (MonitorSettings.screenshotsEnabled(ctx) || MonitorSettings.textEnabled(ctx)) && app.focusfence.UiUtil.isUrlFilterEnabled(ctx)
        EventLog.activity(LogEvents.service(now, "partner", "moved_in",
            "filter=${if (app.focusfence.vpn.DnsVpnService.isRunning) "on" else "off"},checks=${if (checks) "on" else "off"}"), urgent = true)
        runCatching { follow(ctx) }
        Sync.schedule(ctx)
        Sync.kick(ctx)
    }

    /** Whether a partner device read this report before the move ([SyncWorker] then doesn't announce it as new). */
    fun knew(ctx: Context, device: String): Boolean = device in SyncStore.prefs(ctx).getStringSet(KNOWN, emptySet()).orEmpty()

    /**
     * The reports the old phone followed: this phone adds itself to each with a key of its own, then removes the old one.
     * What fails stays for the next sync.
     */
    @Synchronized
    fun follow(ctx: Context) {
        val left = SyncStore.prefs(ctx).getString(FOLLOW, null)?.let { PhoneMove.decode(it).followed } ?: return
        val keep = left.filterNot { f ->
            runCatching { followOne(ctx, f) }.onFailure { EventLog.diag(LogEvents.error(System.currentTimeMillis(), "move", "follow", it.javaClass.simpleName)) }.getOrDefault(false)
        }
        SyncStore.prefs(ctx).edit().apply {
            if (keep.isEmpty()) remove(FOLLOW) else putString(FOLLOW, PhoneMove.encode(PhoneMove.Handover(keep, emptySet())))
        }.commit()
    }

    /** True when nothing is left to do for [f]. */
    private fun followOne(ctx: Context, f: PhoneMove.Followed): Boolean {
        val api = Api(f.server)
        fun removeOld() = api.post("/p/${f.token}/devices/${f.oldDeviceId}/remove", JSONObject()).code.let { it in 200..399 || it == 404 }
        if (SyncStore.seen(ctx, f.partnerId) == null) {
            val key = PartnerKey.create()
            fun add() = api.post("/p/${f.token}/devices", JSONObject().put("kind", "app").put("label", label()).put("publicKeySpki", key.publicSpkiB64))
            var r = add()
            if (r.code == 404) return true // they removed this partner in the meantime
            if (r.code == 409) { removeOld(); r = add() } // the most devices there can be: the old phone makes room
            val id = r.body?.optString("deviceId").orEmpty()
            if (r.code != 200 || id.isEmpty()) return false
            SyncStore.saveSeen(ctx, SyncStore.Seen(id = f.partnerId, server = f.server, token = f.token, deviceId = id, wrappedKey = key.wrapped,
                owner = f.owner, addedMs = System.currentTimeMillis(), group = f.group))
        }
        return removeOld()
    }

    // ---- a partner approves ---------------------------------------------------------

    /** What the code stands for, with the number only this phone can open ([PhoneMove.INFO_PROOF]). */
    fun check(s: SyncStore.Seen, code: String): Checked {
        val r = Api(s.server).post("/p/${s.token}/move/check", JSONObject().put("code", InviteLink.normalizeCode(code)).put("device", s.deviceId))
        val b = r.body
        if (r.code != 200 || b == null) say(r)
        return Checked(b.getString("moveId"), b.optString("label"), b.optLong("lastSeenMs"), b.optBoolean("waits"),
            PartnerKey.open(s.wrappedKey, b.getString("proof"), PhoneMove.INFO_PROOF))
    }

    /** True when the new phone takes over now, false when the old one has its hour first. */
    fun approve(s: SyncStore.Seen, c: Checked): Boolean {
        val r = Api(s.server).post("/p/${s.token}/move/approve", JSONObject().put("moveId", c.moveId).put("device", s.deviceId).put("answer", c.answer))
        if (r.code != 200) say(r)
        return r.body?.optString("state") != PhoneMove.WAITING
    }

    private fun pinPrefs(ctx: Context) = ctx.getSharedPreferences("focusfence_sync_diag", Context.MODE_PRIVATE)
    private fun pins(ctx: Context): Set<String> = pinPrefs(ctx).getStringSet("sealed_devices", emptySet()).orEmpty()
}
