package app.focusfence.dns

/**
 * Every kind of network connection the app can make, one per row of docs/network.md. The Connections screen draws this
 * list and `NetworkContactsTest` compares it with the page and with the code, so none of the three can say something the
 * others don't. A new connection needs an entry here, a row there, and a `ConnectionLog.mark` where it is opened.
 */
object Connections {
    /** [hosts]: fixed addresses; empty when they depend on the phone's network or on the server someone chose. */
    enum class Kind(val hosts: List<String>, val onTapOnly: Boolean = false) {
        LOOKUPS(emptyList()),
        BACKUP(listOf("1.1.1.1", "8.8.8.8", "family.cloudflare-dns.com", "dns.quad9.net")),
        LISTS(listOf("raw.githubusercontent.com")),
        UPDATE_CHECK(listOf("api.github.com")),
        PARTNERS(emptyList()),
        CHECK(emptyList(), onTapOnly = true),
        UPDATE_DOWNLOAD(listOf("github.com"), onTapOnly = true),
        WEB(listOf("github.com", "flyboy-byte.github.io"), onTapOnly = true),
    }

    enum class State { ON, OFF, IF_NEEDED, ON_TAP, NOT_SET_UP }

    data class Phone(
        val filterRunning: Boolean, val ownResolver: Boolean, val lists: Boolean, val updates: Boolean, val partners: Boolean,
    )

    fun state(kind: Kind, p: Phone): State = when (kind) {
        // A chosen resolver goes first and the network's own servers stand in for it; in Automatic it's the other way round.
        Kind.LOOKUPS -> if (!p.filterRunning) State.OFF else if (p.ownResolver) State.IF_NEEDED else State.ON
        Kind.BACKUP -> if (!p.filterRunning) State.OFF else if (p.ownResolver) State.ON else State.IF_NEEDED
        Kind.LISTS -> if (p.lists) State.ON else State.OFF
        Kind.UPDATE_CHECK -> if (p.updates) State.ON else State.OFF
        Kind.PARTNERS -> if (p.partners) State.ON else State.NOT_SET_UP
        Kind.CHECK, Kind.UPDATE_DOWNLOAD, Kind.WEB -> State.ON_TAP
    }

    /** What the app connects to for itself right now, without a tap: everything that is on except passing lookups along. */
    fun ownNow(p: Phone): List<Kind> =
        Kind.values().filter { it != Kind.LOOKUPS && it != Kind.BACKUP && state(it, p) == State.ON }

    /** The hosts [kind] can reach right now: a chosen resolver still has the public two behind it. */
    fun hosts(kind: Kind, chosenHost: String?): List<String> =
        if (kind != Kind.BACKUP) kind.hosts else listOfNotNull(chosenHost) + listOf("1.1.1.1", "8.8.8.8")
}
