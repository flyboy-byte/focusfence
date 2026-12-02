package app.focusfence.dns

/**
 * Plan 20: how sure a weak body-check finding must be before it counts, by where the picture was. Platforms that remove
 * nudity themselves make a weak match there more likely a mistake (the first model calls faces and skin "porn", and the
 * body check can read a man's chest as a woman's), so their weak findings need more. Only weak findings are affected:
 * nudity at [FlagPolicy.SURE], explicit words and alert-level words ([FlagPolicy.inContext]) flag everywhere.
 *
 * Browsers are judged by the site in the address bar, read at most [FRESH_MS] before the shot and while the browser
 * stayed in front ([browserSite]); otherwise they get today's rules, so a tab switch never inherits YouTube's bar.
 * Bars are untuned starting values (2026-12-01): judge them from exports (`tools/analyze_logs.py --tiers`), and record
 * any change with its date and reason in `docs/research/ai-detection.md`. Pure, so it is tested on the JVM.
 */
object SiteTier {

    /**
     * [weakBar]: a nudity finding under [FlagPolicy.SURE] counts only at or above it. [suggestive]: whether covered parts
     * ("suggestive") can flag here.
     */
    enum class Tier(val key: String, val weakBar: Double, val suggestive: Boolean) {
        /** YouTube removes nudity hard: the highest bar (the maintainer's call, 2026-12-01). */
        YOUTUBE("youtube", 0.50, false),
        /** Moderated feeds with unmoderated private messages in the same app: a little above today's rules. */
        MEDIUM("medium", 0.40, false),
        /** Today's rules: Reddit, X, Telegram, Discord, Snapchat, messaging, unknown apps and every other site. */
        STANDARD("standard", BodyCheck.CONFIRM, true),
        /**
         * Android's game category, declared by the game's developer (many leave it blank, an adult game can claim it): a
         * hint, so weak nudity never flags but sure nudity still does.
         */
        GAMES("games", FlagPolicy.SURE, false),
    }

    /** The official app and the patched builds of it (Morphe, ReVanced), which show the same moderated videos. */
    private val YOUTUBE_APPS = setOf(
        "com.google.android.youtube", "app.morphe.android.youtube", "app.revanced.android.youtube",
    )
    private val MEDIUM_APPS = setOf(
        "com.instagram.android", "com.facebook.katana", "com.facebook.lite",
        "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    )
    private val YOUTUBE_SITES = setOf("youtube.com", "youtu.be")
    private val MEDIUM_SITES = setOf("instagram.com", "facebook.com", "tiktok.com")

    /** An address read this long before the shot still names the page, if the browser stayed in front. */
    const val FRESH_MS = 3 * 60_000L

    /** [host] or a subdomain of it is in [sites] (m.youtube.com, www.youtube.com), never a substring match. */
    private fun under(host: String, sites: Set<String>): Boolean {
        val h = host.lowercase().trim('.')
        return sites.any { h == it || h.endsWith(".$it") }
    }

    fun forSite(host: String?): Tier = when {
        host.isNullOrBlank() -> Tier.STANDARD
        under(host, YOUTUBE_SITES) -> Tier.YOUTUBE
        under(host, MEDIUM_SITES) -> Tier.MEDIUM
        else -> Tier.STANDARD
    }

    /** [group] from [WatchScope.group]; [site] the browser's fresh address host ([browserSite]), null if none. */
    fun of(pkg: String, group: WatchScope.Group, site: String?): Tier = when {
        group == WatchScope.Group.BROWSERS -> forSite(site)
        pkg in YOUTUBE_APPS -> Tier.YOUTUBE
        pkg in MEDIUM_APPS -> Tier.MEDIUM
        group == WatchScope.Group.GAMES -> Tier.GAMES
        else -> Tier.STANDARD
    }

    /**
     * The host a browser's shot is judged by: the last address read in [pkg], if it was read after the browser came to
     * the front ([frontSince]) and at most [FRESH_MS] before [now]. YouTube in a browser hides its address bar while a
     * video plays, so a read at the moment of the shot is often impossible; an older read from before the browser was
     * left, or from long ago, could name a page that is gone.
     */
    fun browserSite(pkg: String, readPkg: String?, host: String?, readAt: Long, frontSince: Long, now: Long): String? =
        host?.takeIf { readPkg == pkg && readAt >= frontSince && now - readAt in 0..FRESH_MS }

    /**
     * Whether [tier] stops this body-check result from counting: weak nudity under the tier's bar, or suggestive where
     * suggestive doesn't flag. Sure nudity always counts.
     */
    fun discounts(tier: Tier, body: BodyCheck.Result?): Boolean = when (body?.kind) {
        BodyCheck.Kind.NUDITY -> body.score < FlagPolicy.SURE && body.score < tier.weakBar
        BodyCheck.Kind.SUGGESTIVE -> !tier.suggestive
        else -> false
    }
}
