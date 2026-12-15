package app.focusfence.dns

import java.security.MessageDigest

/**
 * Plan 28 (D-054): the same person on a new phone. The server keeps the phone's id and changes its public key, so partners,
 * groups and reports stay where they are. Shared by the app and the server: what is signed, what both phones show, and
 * what partners read.
 *
 * Two proofs. With the old phone in hand it signs the change itself ([CONFIRM]). Without it, one partner's device shows
 * it still holds its own key: the server seals a random number to that key ([INFO]) and gets it back. A browser's key can
 * only decrypt, so it couldn't sign an approval.
 */
object PhoneMove {
    /** A code is typed within this. */
    const val CODE_TTL_MS = 30 * 60_000L
    /** A finished or waiting move is kept this long after, so the new phone can fetch the answer late. */
    const val KEEP_MS = 24 * 3_600_000L
    /** An old phone that checked in this recently gets [WAIT_MS] to stop a move a partner approved. */
    const val RECENT_MS = 3_600_000L
    const val WAIT_MS = 3_600_000L
    /** A partner's device has this long to answer with the number. */
    const val PROOF_MS = 10 * 60_000L
    /** The sealed list, as text: proxies in front of a server often stop a request at 16 KB (`nginx.conf.example` does). */
    const val MAX_SEALED = 14 * 1024
    /** The same list before sealing and base64. */
    private const val MAX_PLAIN = 10_000

    /** The [Ecies] label for the number a partner's device opens, and for the list the old phone hands over. */
    val INFO_PROOF = "focusfence-move-proof-v1".toByteArray()
    val INFO_LIST = "focusfence-move-list-v1".toByteArray()

    /** Signed actions: `action|id|t|extra`, as every phone request. */
    const val OFFER = "move_offer"
    const val STATUS = "move_status"
    const val CONFIRM = "move_confirm"
    const val STOP = "move_stop"
    /** Signed by the new phone's key over the move's id. */
    const val RESULT = "move_result"

    const val OPEN = "open"
    const val CLAIMED = "claimed"
    const val WAITING = "waiting"
    const val DONE = "done"
    const val STOPPED = "stopped"

    fun sha(s: String): String = B64.encodeUrl(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))

    /** What [CONFIRM] signs: this move, to exactly this phone, with exactly this list. */
    fun confirmExtra(moveId: String, newSpki: String, listSpki: String, sealed: String) = "$moveId|${sha(newSpki)}|${sha(listSpki)}|${sha(sealed)}"

    /** The 4 digits both phones show, so the old one can't be pointed at somebody else's phone by mistake. */
    fun digits(moveId: String, newSpki: String, listSpki: String): String {
        val h = MessageDigest.getInstance("SHA-256").digest("move-digits|$moveId|$newSpki|$listSpki".toByteArray())
        val n = ((h[0].toInt() and 0xff) shl 16) or ((h[1].toInt() and 0xff) shl 8) or (h[2].toInt() and 0xff)
        return (n % 10_000).toString().padStart(4, '0')
    }

    private val LINK = Regex("""(https://[A-Za-z0-9.-]+(?::\d+)?)/m/([A-Za-z0-9-]{8,12})""")

    /** The old phone's QR code (`https://server/m/CODE`) or that page's button (`focusfence://move?server=…&code=…`), as server and code. */
    fun parseLink(text: String): Pair<String, String>? =
        if (text.startsWith("focusfence://move?")) InviteLink.fromOpened(text.replaceFirst("://move?", "://join?"))
            ?.takeIf { it.code.isNotEmpty() }?.let { it.server to it.code }
        else LINK.find(text)?.let { m -> InviteLink.normalizeCode(m.groupValues[2]).takeIf { it.length == 8 }?.let { m.groupValues[1] to it } }

    // ---- what partners read ---------------------------------------------------

    /** Starts every line that says the move happened: what the old phone last said about its filter no longer counts. */
    const val MOVED = "Moved to a new phone"
    const val ARRIVED_OFF = "New phone: website filter off"
    const val ARRIVED_ON = "New phone: website filter on"

    fun movedLine(label: String, by: String) = MOVED + " ($label)" + if (by.isEmpty()) "" else ". $by approved it, because the old phone is gone"

    fun waitingLine(label: String, by: String) =
        "$by approved a new phone ($label). The old phone was online in the last hour, so it has an hour to stop this"

    fun stoppedLine(label: String) = "The old phone stopped the move to $label. Nothing changed"

    fun waitingNotice(label: String, by: String) =
        "$by approved moving your partners to another phone ($label). It happens in an hour. If that isn't you, open Partners and stop it."

    fun arrivedLine(filterOn: Boolean, checksOn: Boolean) =
        (if (filterOn) ARRIVED_ON else ARRIVED_OFF) + ", screen checks " + if (checksOn) "on" else "off"

    // ---- the list the old phone hands over ------------------------------------

    /** A report the old phone follows: enough for the new one to add itself with its own key, then remove the old one. */
    data class Followed(val server: String, val token: String, val owner: String, val partnerId: String, val oldDeviceId: String, val group: String)

    class Handover(val followed: List<Followed>, val pins: Set<String>)

    /** Reports first; remembered keys only as far as they fit. A key left out is remembered again at its first use. */
    fun encode(h: Handover): String = rows(h).let { rows ->
        var size = 0
        rows.takeWhile { size += it.toByteArray().size + 1; size <= MAX_PLAIN }.joinToString("\n")
    }

    private fun rows(h: Handover): List<String> = h.followed.map {
        LogJson.encode(linkedMapOf("k" to "report", "server" to it.server, "token" to it.token, "owner" to it.owner,
            "partner" to it.partnerId, "device" to it.oldDeviceId, "group" to it.group))
    } + h.pins.map { LogJson.encode(linkedMapOf("k" to "pin", "v" to it)) }

    /** Lines it can't read are skipped, so a newer app's list still works. */
    fun decode(text: String): Handover {
        val rows = text.lineSequence().filter { it.isNotBlank() }.mapNotNull { LogJson.decode(it) }.toList()
        fun Map<String, Any?>.s(k: String) = this[k] as? String ?: ""
        return Handover(
            rows.filter { it["k"] == "report" }.map { Followed(it.s("server"), it.s("token"), it.s("owner"), it.s("partner"), it.s("device"), it.s("group")) }
                .filter { InviteLink.server(it.server) == it.server && it.token.length in 20..64 && it.partnerId.isNotEmpty() },
            rows.filter { it["k"] == "pin" }.map { it.s("v") }.filter { it.isNotEmpty() }.toSet(),
        )
    }
}
