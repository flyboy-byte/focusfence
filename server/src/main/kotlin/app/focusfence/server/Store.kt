package app.focusfence.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Flat-file store, on purpose. Activity records are appended as JSON Lines in
 * the *same format the phone writes and exports* (docs/specs/event-log.md), one
 * file per device, so there is one schema end to end and an operator can read
 * the data with the same tools/analyze_logs.py. Device metadata (partners,
 * invites) is a small JSON file per device. Reports and sealed keys are opaque ciphertext.
 * Prototype: swap in Postgres + object storage before anything but personal or
 * small-group use.
 */
class Store(private val root: File) {

    private val json = Json { prettyPrint = false; ignoreUnknownKeys = true; encodeDefaults = true }
    private val locks = ConcurrentHashMap<String, Any>()
    val dir: File get() = root

    init {
        File(root, "devices").mkdirs()
        File(root, "groups").mkdirs()
    }

    /** Mail waiting to be sent; one per data directory, shared by everything that sends. */
    val outbox = Outbox(File(root, "outbox.json"))

    /**
     * Plan 13: one kind of partner, a person with one or more devices (their app, or a browser). Each device made its own
     * key pair; the owner's phone seals the report key to each device's public key ([PartnerDevice.sealed]), so the
     * server relays only public keys and ciphertext (D-023). Email or app only decides how alerts reach them.
     */
    @Serializable
    data class Partner(
        val id: String,
        var name: String,
        /** Secret in the partner's report link (/p/{token}), the same for all their devices. Alert emails carry it. */
        val token: String,
        val linkedMs: Long,
        /** Set only when they joined through the emailed link, so the address is proven theirs. Empty: alerts go to their app. */
        var email: String = "",
        var devices: List<PartnerDevice> = emptyList(),
        /** The invite they joined with: a partner of the owner's own choosing. Empty for a pair made only by a group. */
        val inviteId: String = "",
        /** Plan 12 §2: when they last opened the report (its data, fetched by the page's script). The owner sees it. */
        var lastViewMs: Long = 0,
        /** Plan 12 §5: their choice of how alerts reach them ([app.focusfence.dns.AlertPrefs]), set on their page. */
        var alertLevel: String = "all",
        var quiet: Boolean = false,
        var zone: String = "UTC",
        var quietFrom: Int = app.focusfence.dns.AlertPrefs.QUIET_FROM_HOUR,
        var quietTo: Int = app.focusfence.dns.AlertPrefs.QUIET_TO_HOUR,
        /** Alerts waiting for quiet hours to end or for the daily message, oldest first (email only; the app holds its own). */
        var held: List<AlertEntry> = emptyList(),
        var lastFlushDay: Long = 0,
        /** The phone this partner's token enrolled (one per partner), so a partner's own phone is on the server too. */
        var enrolledDeviceId: String = "",
        /** Plan 14: the member phone this pair reads from, and the groups that made it. Kept while any reason remains. */
        var memberDeviceId: String = "",
        var groupIds: List<String> = emptyList(),
        /** Plan 21, R6: email when their app can't show alerts or stopped reading. Their own choice, on their page. */
        var emailFallback: Boolean = true,
        /** Outbox jobs whose housekeeping was already moved to the daily hold. */
        var dailyTransfers: Map<String, Long> = emptyMap(),
    ) {
        /** The owner chose this partner (an invite), not only a group. */
        val chosen: Boolean get() = inviteId.isNotEmpty()

        /** This partner is the reading side of [deviceId]'s phone (by a group, or that phone enrolled with their token). */
        fun isPhone(deviceId: String) = memberDeviceId == deviceId || enrolledDeviceId == deviceId

        private fun PartnerDevice.reads(now: Long) = kind == KIND_APP && canNotify && now - lastFeedMs < APP_QUIET_MS

        fun prefs() = app.focusfence.dns.AlertPrefs.Prefs(app.focusfence.dns.AlertPrefs.Level.fromKey(alertLevel), quiet, zone, quietFrom, quietTo)

        /** At least one of their devices has the report key: they can read it, and their answers to asks count. */
        val ready: Boolean get() = devices.any { it.sealed != null }

        /**
         * Email alerts go out only when no app of theirs reads the alert feed: one path, never two (plan 12 §8). An app
         * that stopped reading for [APP_QUIET_MS] (uninstalled, signed out) hands alerts back to email.
         */
        fun emailsAlerts(now: Long): Boolean = email.isNotEmpty() && devices.none { it.reads(now) } &&
            (emailFallback || devices.none { it.kind == KIND_APP })
    }

    @Serializable
    data class PartnerDevice(
        val id: String,
        /** [KIND_APP] or [KIND_WEB]. */
        val kind: String,
        /** What the partner called it, or "Pixel 8" / "Firefox on Linux" from the device; shown to the owner. */
        val label: String,
        /** The device's own P-256 public key (SPKI, base64). The report key is sealed to it with [app.focusfence.dns.Ecies]. */
        val publicKeySpki: String,
        val addedMs: Long,
        /** The report key sealed to this device by the owner's phone, and which key it is ([Device.reportKeyId]). */
        var sealed: String? = null,
        var keyId: String = "",
        var sealedMs: Long = 0,
        /** An app device's last read of the alert feed. */
        var lastFeedMs: Long = 0,
        /** Plan 21: whether that app said it can show notifications. Older apps don't say: true. */
        var canNotify: Boolean = true,
    )

    /**
     * Plan 13: an invite, single use. [codeHash] is the short code (typed, or in the QR code's link); [linkHash] the long
     * secret in an emailed link, which proves the address when used.
     */
    @Serializable
    data class Invite(
        val id: String, val codeHash: String, val expiresMs: Long,
        val linkHash: String = "", val email: String = "", val createdMs: Long = 0,
    )

    @Serializable
    data class Device(
        val id: String,
        var publicKeySpki: String,
        var expectedNextSeq: Long = 1,
        var lastHash: String = "GENESIS",
        var lastSeenMs: Long = 0,
        var enrolledMs: Long = 0,
        var lastReportMs: Long = 0,
        var staleAlerted: Boolean = false,
        var missingRecords: Long = 0,
        var partners: List<Partner> = emptyList(),
        var invites: List<Invite> = emptyList(),
        /** Plan 13: 1 for devices from before the partner rebuild; [migrateToV2] clears their partner data. */
        var schema: Int = 1,
        /** What the owner calls themselves in invites ("Alex wants you as a partner"). Set by the phone. */
        var ownerName: String = "",
        /** Short id of the report key the phone uses now (sent with each heartbeat). Devices sealed to another key are re-sealed. */
        var reportKeyId: String = "",
        /** A partner left or removed a device: the phone should start a new report key, so they can't read on. */
        var rotateKey: Boolean = false,
        /** Which enrollment code let this phone in (EnrollCodes id; empty for the bootstrap token). Admin page only. */
        var codeId: String = "",
        /** A name the operator gave the device on the admin page. */
        var label: String = "",
        /**
         * What partners were told, newest last (2026-11-25): app partners read it from /p/{token}/alerts, so they hear
         * the same things as email partners, as fast. Alert lines only, the text emails already carry (D-023).
         */
        var alerts: List<AlertEntry> = emptyList(),
        /**
         * Things the owner's own phone should hear about (plan 12): a partner who left, so nobody believes they're
         * still watched. Read back in the heartbeat response; kept like [alerts].
         */
        var ownerNotices: List<AlertEntry> = emptyList(),
        /** Plan 12 §3: the owner's latest "ask a partner" request, open or answered. One at a time. */
        var unlockRequest: UnlockRequest? = null,
        /** The next [AlertEntry.seq] for [alerts] and for [ownerNotices] (plan 21): order that no clock can upset. */
        var nextSeq: Long = 1,
        var nextNoticeSeq: Long = 1,
        // Latest ordered phone upload. Mail is staged in the same file as its feed entries.
        var alertCursor: Long = 0,
        var alertFingerprint: String = "",
        var stagedAlertMail: List<Outbox.MailJob> = emptyList(),
        /** Plan 28: phones this one replaced, newest last, only so they can be told. */
        var movedFrom: List<MovedKey> = emptyList(),
        /** How often the phone changed. In mail ids, because a new phone's log numbers start again. */
        var moves: Int = 0,
    )

    /** A replaced phone's key, which phone took over ([label]), and the partner who approved it (empty: the phone itself). */
    @Serializable
    data class MovedKey(val publicKeySpki: String, val label: String, val by: String, val t: Long)

    /** [state] as stored; [app.focusfence.dns.UnlockAsk.state] adds "lapsed". [by] is the answering partner's name. */
    @Serializable
    data class UnlockRequest(
        val id: String, val action: String, val askedMs: Long,
        val state: String = app.focusfence.dns.UnlockAsk.PENDING, val by: String = "", val decidedMs: Long = 0,
    )

    /**
     * Plan 14: a group is a set of member phones that all watch each other. Each member is an ordinary partner on every
     * other member's phone ([Partner.groupIds]); the group itself only says who belongs and holds its one open code.
     */
    @Serializable
    data class Group(
        val id: String,
        var name: String,
        var members: List<GroupMember> = emptyList(),
        var codeHash: String = "",
        var codeExpiresMs: Long = 0,
        val createdMs: Long = 0,
        /** Last code made or member joined: keys are being handed round, so members check in every minute for a while. */
        var lastChangeMs: Long = 0,
    ) {
        fun codeOpen(now: Long) = codeHash.isNotEmpty() && codeExpiresMs > now
    }

    @Serializable
    data class GroupMember(val deviceId: String, var name: String, val joinedMs: Long)

    /** [kind] tells the owner's phone what a notice is about ("left", "device", "joined", "reply"); free text otherwise. */
    @Serializable
    data class AlertEntry(
        val t: Long, val text: String, val important: Boolean = true, val kind: String = "",
        /** Position in its list, counting up for good; 0 on entries stored before there were numbers. */
        val seq: Long = 0,
        /** A partner's reply (plan 22 step 3; kind "reply"): what it answers (`alert:<t>`, `goal:<id>` or empty). */
        val about: String = "",
        /** The reply's note, sealed in the partner's browser with the report key; the server can't open it. */
        val note: String = "",
        /** The partner who replied (their id), for the daily limit. Never shown. */
        val by: String = "",
    )

    private fun deviceFile(id: String) = File(root, "devices/$id.json")
    private fun recordsFile(id: String) = File(root, "devices/$id.activity.jsonl")
    fun lock(id: String): Any = locks.computeIfAbsent(id) { Any() }

    fun createDevice(publicKeySpki: String, now: Long): Device {
        val id = java.util.UUID.randomUUID().toString()
        val d = Device(id, publicKeySpki, enrolledMs = now, lastSeenMs = now, lastReportMs = now, schema = 2)
        saveDevice(d)
        return d
    }

    fun device(id: String): Device? {
        if (!SAFE_ID.matches(id)) return null
        return deviceFile(id).takeIf { it.exists() }?.let { json.decodeFromString(Device.serializer(), it.readText()) }
    }

    fun saveDevice(d: Device) = synchronized(lock(d.id)) {
        writeAtomic(deviceFile(d.id), json.encodeToString(Device.serializer(), d))
    }

    /** Write to a temp file and rename, so a crash or full disk can't leave half a JSON file. */
    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    }

    // ---- quotas: the data dir shares a disk with other services, so growth is bounded ----

    @Volatile private var usedCache = 0L
    @Volatile private var usedAt = 0L

    /** Bytes under the data dir, recomputed at most every 30 s (a handful of files per device). */
    fun usedBytes(nowMs: Long = System.currentTimeMillis()): Long {
        if (nowMs - usedAt > 30_000 || nowMs < usedAt) {
            usedCache = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            usedAt = nowMs
        }
        return usedCache
    }

    fun deviceCount(): Int = File(root, "devices").listFiles { f -> f.name.endsWith(".json") }?.size ?: 0

    /** Read-modify-write under the device lock. */
    fun <T> updateDevice(id: String, block: (Device) -> T): T? = synchronized(lock(id)) {
        val d = device(id) ?: return null
        val r = block(d)
        saveDevice(d)
        r
    }

    /** Bytes a device occupies (reports and anything older versions left), for the admin page. */
    fun deviceBytes(id: String): Long {
        if (!SAFE_ID.matches(id)) return 0
        return File(root, "devices").listFiles { f -> f.name.startsWith("$id.") }.orEmpty().sumOf { it.length() }
    }

    // ---- groups (plan 14) ----

    private fun groupFile(id: String) = File(root, "groups/$id.json")

    fun group(id: String): Group? {
        if (!SAFE_ID.matches(id)) return null
        return groupFile(id).takeIf { it.exists() }?.let { runCatching { json.decodeFromString(Group.serializer(), it.readText()) }.getOrNull() }
    }

    fun saveGroup(g: Group) = synchronized(lock("g:" + g.id)) { writeAtomic(groupFile(g.id), json.encodeToString(Group.serializer(), g)) }

    fun <T> updateGroup(id: String, block: (Group) -> T): T? = synchronized(lock("g:$id")) {
        val g = group(id) ?: return null
        val r = block(g)
        if (g.members.isEmpty()) groupFile(id).delete() else saveGroup(g)
        r
    }

    fun allGroups(): List<Group> =
        File(root, "groups").listFiles { f -> f.name.endsWith(".json") }
            ?.mapNotNull { runCatching { json.decodeFromString(Group.serializer(), it.readText()) }.getOrNull() }
            ?: emptyList()

    fun groupsOf(deviceId: String): List<Group> = allGroups().filter { g -> g.members.any { it.deviceId == deviceId } }

    /** The group whose open code hashes to [hash]. */
    fun groupByCode(hash: String, now: Long): Group? = allGroups().firstOrNull {
        it.codeOpen(now) && java.security.MessageDigest.isEqual(it.codeHash.toByteArray(), hash.toByteArray())
    }

    /**
     * Ends pairs a group made when the group is gone or either phone is no longer in it: the reader's link stops, and the
     * owner's phone starts a new report key and hears about it. Leaving a group does this itself; a phone the operator
     * deleted never leaves. Safe at any time: joining writes the group before its pairs. Returns how many ended.
     */
    fun dropOrphanPairs(now: Long): Int {
        var n = 0
        for (seen in allDevices()) {
            if (seen.partners.none { it.groupIds.isNotEmpty() }) continue
            val gone = ArrayList<Partner>()
            updateDevice(seen.id) { d ->
                for (p in d.partners) {
                    if (p.groupIds.isEmpty()) continue
                    val live = p.groupIds.filter { g ->
                        val members = group(g)?.members?.map { it.deviceId }
                        // A group file that is there but can't be read proves nothing: leave its pairs.
                        if (members == null) SAFE_ID.matches(g) && groupFile(g).exists() else d.id in members && p.memberDeviceId in members
                    }
                    if (live.size == p.groupIds.size) continue
                    p.groupIds = live
                    if (live.isEmpty() && !p.chosen) gone += p
                }
                if (gone.isNotEmpty()) {
                    d.partners = d.partners - gone.toSet()
                    d.rotateKey = true
                }
            }
            for (p in gone) addOwnerNotice(seen.id, "${p.name}'s phone was removed from the server, so they no longer see your report.", now, "group_left")
            n += gone.size
        }
        return n
    }

    /** Removes a device and everything stored for it. Only the admin page calls this, then [dropOrphanPairs]. */
    fun deleteDevice(id: String): Boolean = synchronized(lock(id)) {
        if (!SAFE_ID.matches(id) || !deviceFile(id).exists()) return false
        for (g in groupsOf(id)) updateGroup(g.id) { it.members = it.members.filter { m -> m.deviceId != id } }
        deviceFile(id).delete(); recordsFile(id).delete()
        File(root, "devices").listFiles { f -> f.name.startsWith("$id.") }?.forEach { it.delete() }
        true
    }

    fun allDevices(): List<Device> =
        File(root, "devices").listFiles { f -> f.name.endsWith(".json") }
            ?.mapNotNull { runCatching { json.decodeFromString(Device.serializer(), it.readText()) }.getOrNull() }
            ?: emptyList()

    /** The device and partner a report-link token belongs to (constant-time compare). */
    fun partnerByToken(token: String): Pair<Device, Partner>? {
        if (token.length < 20) return null
        for (d in allDevices()) d.partners.firstOrNull { java.security.MessageDigest.isEqual(it.token.toByteArray(), token.toByteArray()) }?.let { return d to it }
        return null
    }

    /** The live invite whose short code or emailed-link secret hashes to [hash], and the phone that made it. */
    fun inviteByHash(hash: String, now: Long): Pair<Device, Invite>? {
        if (hash.isEmpty()) return null
        fun same(x: String) = x.isNotEmpty() && java.security.MessageDigest.isEqual(x.toByteArray(), hash.toByteArray())
        for (d in allDevices()) d.invites.firstOrNull { it.expiresMs > now && (same(it.codeHash) || same(it.linkHash)) }?.let { return d to it }
        return null
    }

    /**
     * Plan 13 clean cut: partner data from before the rebuild (email partners, app partners, pairing mailboxes, groups)
     * is deleted, not converted, so no old path lingers. Runs at every start; returns how many devices it cleared.
     */
    fun migrateToV2(): Int {
        // Pairing mailboxes and the pairing partners' encrypted screenshots: nothing reads either any more.
        for (old in listOf("mailbox", "blobs")) File(root, old).takeIf { it.isDirectory }?.deleteRecursively()
        var n = 0
        for (d in allDevices()) if (d.schema < 2) {
            updateDevice(d.id) { it.partners = emptyList(); it.invites = emptyList(); it.alerts = emptyList(); it.ownerNotices = emptyList(); it.unlockRequest = null; it.schema = 2 }
            n++
        }
        return n
    }

    /**
     * Plan 28: the phone [id] is now the one holding [newSpki]. One write. Partners, groups, reports and the alert feed stay.
     * What counted the old phone's log starts again: the alert cursor only rises, so left alone it would take the new
     * phone's first alerts for old ones and drop them.
     */
    fun replaceKey(id: String, newSpki: String, label: String, by: String, now: Long): Device? = updateDevice(id) { d ->
        if (d.publicKeySpki != newSpki) {
            d.movedFrom = (d.movedFrom + MovedKey(d.publicKeySpki, label, by, now)).takeLast(MOVED_KEEP)
            d.publicKeySpki = newSpki
            d.moves++
            d.expectedNextSeq = 1
            d.lastHash = "GENESIS"
            d.alertCursor = 0
            d.alertFingerprint = ""
            d.unlockRequest = null
            d.invites = emptyList()
            d.lastSeenMs = now
            d.staleAlerted = false
        }
        d
    }

    /**
     * Plan 28: a lost phone stops reading its groups' reports, and the new one is asked for a key for each
     * ([Groups.pending]). The pair gets a new link, and the member's phone a new report key.
     */
    fun resetGroupReaders(id: String) {
        for (seen in allDevices()) {
            if (seen.partners.none { it.memberDeviceId == id && it.groupIds.isNotEmpty() }) continue
            updateDevice(seen.id) { d ->
                d.partners = d.partners.map { p ->
                    if (p.memberDeviceId == id && p.groupIds.isNotEmpty()) p.copy(token = newToken(), devices = emptyList()) else p
                }
                d.rotateKey = true
            }
        }
    }

    /**
     * D-023: activity records are never written. An older app still uploading batches only advances the cursor here;
     * its records are checked for alerts in memory and dropped.
     */
    fun advanceCursor(id: String, lastSeq: Long, newHash: String, gap: Long, now: Long) =
        synchronized(lock(id)) {
            val d = device(id) ?: return@synchronized
            d.expectedNextSeq = lastSeq + 1
            d.lastHash = newHash
            d.missingRecords += gap
            saveDevice(d)
        }

    /**
     * The phone checked in. Returns when it went quiet if partners had been told it was silent, so the caller can tell
     * them it is back; null otherwise.
     */
    fun markSeen(id: String, now: Long): Long? = updateDevice(id) { d ->
        val silentSince = d.lastSeenMs.takeIf { d.staleAlerted }
        d.lastSeenMs = now
        d.staleAlerted = false
        silentSince
    }

    /** Entries without a number get one in list order, then [new] ones. Returns them and the next free number. */
    private fun numbered(old: List<AlertEntry>, new: List<AlertEntry>, next: Long): Pair<List<AlertEntry>, Long> {
        var n = next
        val all = (old + new).map { if (it.seq == 0L) it.copy(seq = n++) else it }
        return all to n
    }

    /** Keeps the newest [ALERTS_KEEP] within [ALERTS_MAX_AGE_MS]. */
    fun addAlerts(id: String, lines: List<String>, now: Long, minor: Set<Int> = emptySet()) {
        if (lines.isEmpty()) return
        updateDevice(id) { d -> appendAlertEntries(d, lines, now, minor) }
    }

    internal fun appendAlertEntries(d: Device, lines: List<String>, now: Long, minor: Set<Int>) {
        val (all, next) = numbered(d.alerts, lines.mapIndexed { i, l -> AlertEntry(now, l, i !in minor) }, d.nextSeq)
        d.nextSeq = next
        d.alerts = all.filter { now - it.t <= ALERTS_MAX_AGE_MS }.takeLast(ALERTS_KEEP)
    }


    /**
     * Plan 12 §2: a partner opened the report. Written at most every [VIEW_EVERY_MS], so a page left open or reloaded
     * doesn't rewrite the device file each time.
     */
    fun markViewed(deviceId: String, partnerId: String, now: Long) {
        val last = device(deviceId)?.partners?.firstOrNull { it.id == partnerId }?.lastViewMs ?: return
        if (now - last < VIEW_EVERY_MS) return
        updateDevice(deviceId) { dev -> dev.partners.firstOrNull { it.id == partnerId }?.lastViewMs = now }
    }

    /** An app device read its partner's alert feed. Written at most hourly: only "is it still reading" matters. */
    fun markFeedRead(deviceId: String, partnerId: String, partnerDeviceId: String, now: Long, canNotify: Boolean = true) {
        val pd = device(deviceId)?.partners?.firstOrNull { it.id == partnerId }?.devices?.firstOrNull { it.id == partnerDeviceId && it.kind == KIND_APP } ?: return
        // A change in whether it can notify counts at once; otherwise at most hourly.
        if (now - pd.lastFeedMs < 3_600_000L && pd.canNotify == canNotify) return
        updateDevice(deviceId) { dev ->
            dev.partners.firstOrNull { it.id == partnerId }?.devices?.firstOrNull { it.id == partnerDeviceId }
                ?.let { it.lastFeedMs = now; it.canNotify = canNotify }
        }
    }

    fun addOwnerNotice(id: String, text: String, now: Long, kind: String = "", about: String = "", note: String = "", by: String = "") = updateDevice(id) { d ->
        val (all, next) = numbered(d.ownerNotices, listOf(AlertEntry(now, text, kind = kind, about = about, note = note, by = by)), d.nextNoticeSeq)
        d.nextNoticeSeq = next
        d.ownerNotices = all.filter { now - it.t <= ALERTS_MAX_AGE_MS }.takeLast(ALERTS_KEEP)
    }

    @Serializable
    data class SealedReport(val t: Long, val from: Long, val to: Long, val blob: String)

    private fun reportsFile(id: String) = File(root, "devices/$id.reports.jsonl")

    /**
     * Stores one sealed report slice (ciphertext only, D-023). Hourly summaries and shared screenshots are counted apart,
     * [SUMMARIES_KEEP] and [SHOTS_KEEP], so a burst of pictures can't push hours out of the report; both within
     * [REPORTS_MAX_AGE_MS].
     */
    fun saveReport(id: String, r: SealedReport, now: Long) = synchronized(lock(id)) {
        val stored = readReports(id)
        // The phone re-sends the slice it's still filling (same `from`, later `to`) at every sync: replace, don't add.
        // A shared screenshot is a zero-length slice (from == to): the same one again (a lost reply) is already here.
        val open = r.to > r.from
        if (!open && stored.any { it.from == r.from && it.to == r.to && it.blob == r.blob }) return@synchronized
        val all = (stored.filterNot { open && it.from == r.from && it.to > it.from } + r)
            .filter { now - it.to <= REPORTS_MAX_AGE_MS }.sortedBy { it.to }
        val (summaries, shots) = all.partition { it.to > it.from }
        val kept = (summaries.takeLast(SUMMARIES_KEEP) + shots.takeLast(SHOTS_KEEP)).sortedBy { it.to }
        writeAtomic(reportsFile(id), kept.joinToString("") { json.encodeToString(SealedReport.serializer(), it) + "\n" })
    }

    fun readReports(id: String): List<SealedReport> {
        if (!SAFE_ID.matches(id)) return emptyList()
        val f = reportsFile(id)
        if (!f.exists()) return emptyList()
        return f.useLines { seq -> seq.filter { it.isNotBlank() }.mapNotNull { runCatching { json.decodeFromString(SealedReport.serializer(), it) }.getOrNull() }.toList() }
    }

    /** D-023 migration: delete readable activity records left by earlier versions. Returns how many files went. */
    fun purgeLegacyRecords(): Int =
        File(root, "devices").listFiles { f -> f.name.contains(".activity.jsonl") }.orEmpty().count { it.delete() }

    companion object {
        const val SUMMARIES_KEEP = 240
        const val SHOTS_KEEP = 100
        const val ALERTS_KEEP = 100
        const val VIEW_EVERY_MS = 5 * 60_000L
        const val ALERTS_MAX_AGE_MS = 14L * 24 * 3_600_000
        const val REPORTS_MAX_AGE_MS = 9L * 24 * 3_600_000
        const val REPORT_MAX_CHARS = 64 * 1024
        val SAFE_ID = Regex("^[A-Za-z0-9_-]{1,80}$")
        const val MOVED_KEEP = 5
        const val KIND_APP = "app"
        const val KIND_WEB = "web"
        /** Plan 13: a partner's devices, phones and browsers together. */
        const val DEVICES_PER_PARTNER = 4
        /** An app that hasn't read the feed for this long no longer counts as where alerts go. */
        const val APP_QUIET_MS = 3L * 24 * 3_600_000
    }
}
