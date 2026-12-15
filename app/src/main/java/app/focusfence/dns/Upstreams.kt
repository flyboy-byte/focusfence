package app.focusfence.dns

/**
 * Where allowed lookups are forwarded after the filter has decided. Choosing a
 * resolver never weakens filtering: blocking happens on the phone *before*
 * forwarding, so any resolver only answers what the filter already allowed.
 * (A filtering resolver such as Cloudflare Families just adds a second layer.)
 *
 * Modes:
 *  - [Mode.AUTO]: the network's own DNS servers, then Cloudflare/Google DoH.
 *    The default, because every network allows its own resolver (see the
 *    relay history in docs/architecture.md).
 *  - [Mode.PRESET]: a filtering public resolver ([PRESETS]). AUTO's servers are
 *    tried after it fails, so an unreachable resolver means "slower", not
 *    "offline".
 *
 * A resolver of the owner's own was removed (plan 19). Pure, so ordering is
 * unit-tested.
 */
object Upstreams {

    enum class Mode { AUTO, PRESET }

    sealed class Entry(val key: String) {
        /** Plain DNS over UDP to an IP address: the network's own servers. */
        data class Udp(val host: String, val port: Int) : Entry("udp:$host:$port")
        /** DNS-over-HTTPS (RFC 8484). */
        data class Doh(val url: String) : Entry("doh:$url")
    }

    data class Preset(val id: String, val label: String, val entries: List<Entry>)

    val PRESETS = listOf(
        Preset(
            "cloudflare_family", "Block adult sites and malware (Cloudflare for Families)",
            listOf(Entry.Doh("https://family.cloudflare-dns.com/dns-query")),
        ),
        Preset("quad9", "Block malware (Quad9)", listOf(Entry.Doh("https://dns.quad9.net/dns-query"))),
    )

    /** AUTO's public fallback after the network's own servers. */
    val PUBLIC_FALLBACK: List<Entry> = listOf(Entry.Doh("https://1.1.1.1/dns-query"), Entry.Doh("https://8.8.8.8/dns-query"))

    data class Config(val mode: Mode, val presetId: String?)

    val DEFAULT = Config(Mode.AUTO, null)

    /** The chosen preset, or null in AUTO (or for a preset that no longer exists). */
    fun chosen(config: Config): Preset? =
        if (config.mode == Mode.PRESET) PRESETS.firstOrNull { it.id == config.presetId } else null

    /**
     * The order to try upstreams for one query. [network] is the real network's
     * own DNS servers (AUTO's first choice). [preferredKey] (the last upstream
     * that answered) goes first *within its group*, so a working fallback never
     * permanently displaces the owner's chosen resolver.
     */
    fun order(config: Config, network: List<Entry>, preferredKey: String?): List<Entry> {
        val auto = network + PUBLIC_FALLBACK
        val first = chosen(config)?.entries ?: return prefer(auto, preferredKey)
        val rest = auto.filter { a -> first.none { it.key == a.key } }
        return prefer(first, preferredKey) + prefer(rest, preferredKey)
    }

    /** The resolver that last took over, when ([sinceMs]) and on which network ([generation] changes with it). */
    data class Preferred(val key: String, val sinceMs: Long, val generation: Long)

    /** How long public DNS may stay ahead of the network's own servers after taking over from them. */
    const val PUBLIC_HOLD_MS = 10 * 60_000L

    /**
     * The key to try first, or null for the normal order. One of the network's own servers stays preferred; public DNS
     * only for [PUBLIC_HOLD_MS] and on the same network, so one slow moment never sends lookups there for good. The
     * price is one hedged lookup each time, about half a second, where the network's DNS really is down.
     */
    fun preferredKey(p: Preferred?, nowMs: Long, generation: Long): String? = when {
        p == null -> null
        p.key.startsWith("udp:") -> p.key
        generation == p.generation && nowMs - p.sinceMs < PUBLIC_HOLD_MS -> p.key
        else -> null
    }

    private fun prefer(list: List<Entry>, key: String?): List<Entry> =
        if (key == null) list else list.sortedBy { if (it.key == key) 0 else 1 }

    /** From prefs. Anything else, including a choice that was removed, is AUTO. */
    fun fromPrefs(mode: String?, presetId: String?): Config {
        val c = Config(Mode.PRESET, presetId)
        return if (mode == Mode.PRESET.name && chosen(c) != null) c else DEFAULT
    }

    fun describe(config: Config): String = chosen(config)?.label ?: "Automatic (network DNS, then Cloudflare/Google)"
}
