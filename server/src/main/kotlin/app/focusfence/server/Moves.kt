package app.focusfence.server

import app.focusfence.dns.Ecies
import app.focusfence.dns.PhoneMove
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64

@Serializable data class MoveCodeResponse(val moveId: String, val code: String, val expiresMs: Long, val qrUrl: String = "")
/** The new phone. [code] is the old phone's; without one the old phone is gone and a partner types ours. [listSpki] opens the old phone's list. */
@Serializable data class MoveStartRequest(val publicKeySpki: String, val label: String = "", val code: String = "", val listSpki: String = "")
@Serializable data class MoveSignedRequest(val deviceId: String, val t: Long, val signature: String, val moveId: String = "",
    val publicKeySpki: String = "", val listSpki: String = "", val sealed: String = "")
/** What the old phone sees while it waits for the new one. */
@Serializable data class MoveStatusResponse(val state: String, val label: String = "", val publicKeySpki: String = "", val listSpki: String = "")
@Serializable data class MoveResultRequest(val moveId: String, val t: Long, val signature: String)
/** [deviceId] only when done. [sealed] is the old phone's list, for this phone's key. [noticeSeq]: the newest owner notice already given out. */
@Serializable data class MoveResultResponse(val state: String, val deviceId: String = "", val ownerName: String = "", val noticeSeq: Long = 0,
    val sealed: String = "", val by: String = "", val atMs: Long = 0)
@Serializable data class MoveCheckRequest(val code: String, val device: String)
@Serializable data class MoveCheckResponse(val moveId: String, val label: String, val lastSeenMs: Long, val waits: Boolean, val proof: String)
@Serializable data class MoveApproveRequest(val moveId: String, val device: String, val answer: String)
@Serializable data class MoveApproveResponse(val state: String, val atMs: Long = 0)
/** In the heartbeat answer: a move a partner approved, which this phone can still stop. */
@Serializable data class MoveNotice(val id: String, val label: String, val by: String, val atMs: Long)
/** A replaced phone's check-in. Older apps know "unknown device" and forget their enrollment. */
@Serializable data class MovedResponse(val error: String, val moved: Boolean, val label: String, val by: String)

/** A refusal the phone or page shows as is. */
class MoveError(message: String, val status: Int = 409) : Exception(message)

/**
 * Plan 28 (D-054): moving to a new phone. A move is a short-lived record in `moves.json`; the change itself is one write to
 * the phone's own file ([Store.replaceKey]). See [PhoneMove] for the two proofs.
 */
class Moves(private val store: Store, private val cfg: Config) {

    @Serializable
    data class Move(
        val id: String, val codeHash: String, val createdMs: Long,
        /** The phone being replaced. Empty until a partner approves, when the old phone is gone. */
        var deviceId: String = "",
        val lost: Boolean = false,
        var state: String = PhoneMove.OPEN,
        var newSpki: String = "", var listSpki: String = "", var label: String = "",
        var sealed: String = "", var by: String = "", var atMs: Long = 0,
        /** The number a partner's device was asked to open, for that device only. */
        var proofFor: String = "", var proofHash: String = "", var proofMs: Long = 0,
    )

    class Done(val deviceId: String, val label: String, val by: String)

    private val file = File(store.dir, "moves.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun load(now: Long): MutableList<Move> {
        val all = if (file.exists()) json.decodeFromString(ListSerializer(Move.serializer()), file.readText()) else emptyList()
        return all.filter { live(it, now) }.toMutableList()
    }

    private fun live(m: Move, now: Long) = when (m.state) {
        PhoneMove.OPEN, PhoneMove.CLAIMED -> now - m.createdMs < PhoneMove.CODE_TTL_MS
        else -> now - m.atMs < PhoneMove.KEEP_MS
    }

    private fun save(all: List<Move>) {
        val tmp = File(file.parentFile, "moves.json.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(Move.serializer()), all))
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun err(msg: String, status: Int = 409): Nothing = throw MoveError(msg, status)

    private fun same(a: String, b: String) = java.security.MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    private fun List<Move>.byCode(code: String, lost: Boolean): Move? {
        val hash = Integrity.sha256(normalizeCode(code).takeIf { it.length == 8 } ?: return null)
        return firstOrNull { it.lost == lost && it.state == PhoneMove.OPEN && same(it.codeHash, hash) }
    }

    private fun add(all: MutableList<Move>, m: Move) {
        if (all.size >= MAX) err("The server is busy. Try again in half an hour.", 429)
        all += m
        save(all)
    }

    private fun newMove(code: String, now: Long, lost: Boolean) =
        Move(java.util.UUID.randomUUID().toString(), Integrity.sha256(code), now, lost = lost)

    // ---- the old phone is here --------------------------------------------------

    /** The old phone's code for the new one to scan. A new one replaces the last. */
    @Synchronized
    fun offer(device: Store.Device): MoveCodeResponse {
        val now = cfg.now()
        val all = load(now)
        if (all.any { it.deviceId == device.id && it.state == PhoneMove.WAITING }) err("A move a partner approved is waiting. Stop it first.")
        all.removeAll { it.deviceId == device.id && (it.state == PhoneMove.OPEN || it.state == PhoneMove.CLAIMED) }
        val code = newInviteCode()
        val m = newMove(code, now, lost = false).also { it.deviceId = device.id }
        add(all, m)
        return MoveCodeResponse(m.id, code.chunked(4).joinToString("-"), now + PhoneMove.CODE_TTL_MS, "${cfg.publicUrl}/m/$code")
    }

    @Synchronized
    fun status(device: Store.Device, moveId: String): MoveStatusResponse {
        val m = load(cfg.now()).firstOrNull { it.id == moveId && it.deviceId == device.id } ?: err("That code ran out. Start again.", 404)
        return MoveStatusResponse(m.state, m.label, m.newSpki, m.listSpki)
    }

    /** The old phone said yes to exactly this new key. */
    @Synchronized
    fun confirm(device: Store.Device, moveId: String, newSpki: String, listSpki: String, sealed: String): Done {
        val now = cfg.now()
        val all = load(now)
        val m = all.firstOrNull { it.id == moveId && it.deviceId == device.id && !it.lost } ?: err("That code ran out. Start again.", 404)
        if (m.state != PhoneMove.CLAIMED || m.newSpki != newSpki || m.listSpki != listSpki) err("The new phone changed. Start again.")
        m.sealed = sealed
        save(all)
        return finish(all, m, now)
    }

    // ---- the new phone ----------------------------------------------------------

    @Synchronized
    fun start(req: MoveStartRequest, label: String): MoveCodeResponse {
        val now = cfg.now()
        val mine = store.allDevices().filter { req.publicKeySpki == it.publicKeySpki }
        if (mine.any { it.partners.isNotEmpty() || store.groupsOf(it.id).isNotEmpty() })
            err("This phone already has partners of its own. Remove them first, or leave the group.")
        val all = load(now)
        if (req.code.isNotEmpty()) {
            val m = all.byCode(req.code, lost = false) ?: err("That code isn't valid. It may have run out; make a new one on the old phone.", 404)
            m.newSpki = req.publicKeySpki; m.listSpki = req.listSpki; m.label = label; m.state = PhoneMove.CLAIMED
            save(all)
            return MoveCodeResponse(m.id, "", m.createdMs + PhoneMove.CODE_TTL_MS)
        }
        all.removeAll { it.lost && it.state == PhoneMove.OPEN && it.newSpki == req.publicKeySpki }
        val code = newInviteCode()
        val m = newMove(code, now, lost = true).also { it.newSpki = req.publicKeySpki; it.label = label }
        add(all, m)
        return MoveCodeResponse(m.id, code.chunked(4).joinToString("-"), now + PhoneMove.CODE_TTL_MS)
    }

    /** The new phone asks how it went. A move whose hour is over happens here: only the new phone needs it to. */
    @Synchronized
    fun result(moveId: String, signed: (String) -> Boolean): Pair<MoveResultResponse, Done?> {
        val now = cfg.now()
        val all = load(now)
        val m = all.firstOrNull { it.id == moveId } ?: err("That code ran out. Start again.", 404)
        if (m.newSpki.isEmpty() || !signed(m.newSpki)) err("bad signature or stale request", 401)
        // The key already changed but the move wasn't marked: the process died in between.
        val half = m.state != PhoneMove.DONE && m.deviceId.isNotEmpty() && store.device(m.deviceId)?.publicKeySpki == m.newSpki
        val done = if (half || m.state == PhoneMove.WAITING && now >= m.atMs) finish(all, m, now) else null
        if (m.state != PhoneMove.DONE) return MoveResultResponse(m.state, by = m.by, atMs = m.atMs) to done
        val d = store.device(m.deviceId) ?: err("unknown device", 404)
        return MoveResultResponse(m.state, d.id, d.ownerName, d.nextNoticeSeq - 1, m.sealed, m.by, m.atMs) to done
    }

    // ---- a partner, when the old phone is gone ------------------------------------

    /** A partner typed the new phone's code: what they're about to approve, and a number only their device can open. */
    @Synchronized
    fun check(device: Store.Device, partner: Store.Partner, req: MoveCheckRequest): MoveCheckResponse {
        val now = cfg.now()
        // Only a device the old phone gave the report key to. One added since then never got it, so a report link
        // somebody else opened can't approve anything.
        val pd = partner.devices.firstOrNull { it.id == req.device && it.sealed != null }
            ?: err("This device can't approve: it never got the key to the report.", 403)
        val all = load(now)
        val m = all.byCode(req.code, lost = true) ?: err("That code isn't valid. Check it on the new phone; it lasts 30 minutes.", 404)
        if (m.newSpki == device.publicKeySpki) err("That's the phone they already have.")
        val number = newToken()
        m.proofFor = "${device.id}|${partner.id}|${pd.id}"; m.proofHash = Integrity.sha256(number); m.proofMs = now
        save(all)
        val key = Ecies.publicKeyFromSpki(Base64.getDecoder().decode(pd.publicKeySpki))
        val sealed = Base64.getUrlEncoder().withoutPadding().encodeToString(Ecies.encrypt(number.toByteArray(), key, PhoneMove.INFO_PROOF))
        return MoveCheckResponse(m.id, m.label, device.lastSeenMs, recent(device, now), sealed)
    }

    private fun recent(d: Store.Device, now: Long) = now - d.lastSeenMs < PhoneMove.RECENT_MS

    @Synchronized
    fun approve(device: Store.Device, partner: Store.Partner, req: MoveApproveRequest): Pair<Move, Done?> {
        val now = cfg.now()
        val all = load(now)
        val m = all.firstOrNull { it.id == req.moveId && it.lost && it.state == PhoneMove.OPEN } ?: err("That code ran out or was used. Ask for a new one.", 404)
        if (m.proofFor != "${device.id}|${partner.id}|${req.device}" || now - m.proofMs > PhoneMove.PROOF_MS ||
            m.proofHash.isEmpty() || !same(m.proofHash, Integrity.sha256(req.answer))) err("Couldn't confirm this device. Type the code again.", 403)
        if (all.any { it.deviceId == device.id && it.state == PhoneMove.WAITING }) err("Another new phone was already approved and is waiting.")
        m.deviceId = device.id; m.by = partner.name.ifBlank { "A partner" }; m.proofHash = ""
        if (!recent(device, now)) { save(all); return m to finish(all, m, now) }
        m.state = PhoneMove.WAITING
        m.atMs = now + PhoneMove.WAIT_MS
        save(all)
        return m to null
    }

    /** A move this phone can still stop. */
    @Synchronized
    fun waiting(deviceId: String): MoveNotice? = if (!file.exists()) null else
        load(cfg.now()).firstOrNull { it.deviceId == deviceId && it.state == PhoneMove.WAITING }?.let { MoveNotice(it.id, it.label, it.by, it.atMs) }

    @Synchronized
    fun stop(device: Store.Device, moveId: String): Move {
        val now = cfg.now()
        val all = load(now)
        val m = all.firstOrNull { it.id == moveId && it.deviceId == device.id && it.state == PhoneMove.WAITING } ?: err("There's nothing to stop.", 404)
        m.state = PhoneMove.STOPPED
        m.atMs = now
        save(all)
        return m
    }

    /**
     * The change. The phone's file first: if the process dies before the move is marked done, asking again finds the key
     * already changed and only marks it.
     */
    private fun finish(all: List<Move>, m: Move, now: Long): Done {
        store.replaceKey(m.deviceId, m.newSpki, m.label, m.by, now) ?: err("unknown device", 404)
        // The new phone may have been on this server already, followed by nobody: that record is now a second one for the same key.
        for (d in store.allDevices()) if (d.id != m.deviceId && d.publicKeySpki == m.newSpki && d.partners.isEmpty() && store.groupsOf(d.id).isEmpty()) {
            store.deleteDevice(d.id)
        }
        if (m.lost) store.resetGroupReaders(m.deviceId)
        m.state = PhoneMove.DONE
        m.atMs = now
        save(all)
        return Done(m.deviceId, m.label, if (m.lost) m.by else "")
    }

    companion object {
        const val MAX = 200
    }
}
