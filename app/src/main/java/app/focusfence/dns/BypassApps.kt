package app.focusfence.dns

/**
 * Apps whose traffic never meets the DNS filter: they carry their own lookups through Tor, a tunnel or a rendering
 * server. Nothing is blocked (blocking an app is the owner's own rule); partners hear when one is opened, and its words
 * are read often, since many also block screenshots. A short list of well-known ones, not every VPN: a VPN app that
 * takes over the phone's VPN already shows as the filter being replaced.
 */
object BypassApps {
    val PACKAGES = setOf(
        "org.torproject.torbrowser", "org.torproject.torbrowser_alpha", "org.torproject.torbrowser_nightly",
        "org.torproject.android", // Orbot
        "pan.alexander.tordnscrypt.stable", "pan.alexander.tordnscrypt", // InviZible
        "com.psiphon3", "com.psiphon3.subscription",
        "org.getlantern.lantern",
        "com.aloha.browser",
        "com.cloudmosa.puffinFree",
    )

    fun isOne(pkg: String) = pkg in PACKAGES

    /** At most one alert per app in this long. */
    const val ALERT_EVERY_MS = 60 * 60_000L
}
