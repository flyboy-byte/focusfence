package app.focusfence.dns

import java.util.Locale

/**
 * Builders for every log record type, so the schema lives in one place
 * (documented in docs/specs/event-log.md). Each returns a flat field map for
 * [LogJson]; the Android-side store stamps `seq` on append.
 *
 * Two channels, deliberately separate:
 *
 * - **activity** — the accountability/detection record: what happened on the
 *   phone ([dns], [url], [app], [enforce]) and when protection itself changed
 *   state ([service]). Allowed traffic is logged as well as blocked, and a rule
 *   match that did not block (budget not used up, outside a schedule window,
 *   section rule) carries its rule, so the record answers "what happened", not
 *   only "what was stopped". This is what a partner report is built from.
 * - **diag** — how well the app itself is working: [battery] samples, [perf]
 *   windows (latency percentiles, failure counts, event volumes) and [error]s.
 *   Never needed by a partner; needed to decide what to build next.
 */
object LogEvents {

    /** Schema version written into every export header. Bump on breaking changes. */
    const val SCHEMA_VERSION = 1

    const val TYPE_DNS = "dns"
    const val TYPE_URL = "url"
    const val TYPE_APP = "app"
    const val TYPE_SCREEN = "screen"
    /** Experimental: visible text captured from a watched app. */
    const val TYPE_TEXT = "text"
    /** Experimental: a classified screenshot (score; image only if retained). */
    const val TYPE_SHOT = "shot"
    /** The owner reviewed a risky screenshot: "wrong" (not a problem) or "ok" (a real hit). */
    const val TYPE_REVIEW = "rev"
    const val TYPE_ENFORCE = "enforce"
    const val TYPE_SERVICE = "svc"
    const val TYPE_INTEGRITY = "integ"
    const val TYPE_BATTERY = "bat"
    const val TYPE_PERF = "perf"
    const val TYPE_THREADS = "thr"
    const val TYPE_NET = "net"
    const val TYPE_ERROR = "err"
    const val TYPE_META = "meta"
    const val TYPE_CRASH = "crash"
    const val TYPE_EXIT = "exit"

    const val DECISION_ALLOWED = "allowed"
    const val DECISION_BLOCKED = "blocked"
    /** Every upstream resolver failed; the client got no answer. */
    const val DECISION_FAILED = "failed"

    const val REASON_RULE = "rule"
    const val REASON_ADS = "ads"
    const val REASON_GUARD = "guard"
    /** Matched a content category (blocked only under a BLOCK policy). */
    const val REASON_CATEGORY = "cat"
    /** Allowed because the user allowlisted it over an imported list. */
    const val REASON_ALLOW = "allow"

    fun ruleMode(rule: BlockRule): String = when {
        rule.hasPathExceptions -> "section"
        rule.hasBudget -> "budget"
        rule.isScheduled -> "window"
        else -> "always"
    }

    /**
     * A DNS query. [reason] says which layer matched ([REASON_RULE], [REASON_ADS],
     * [REASON_GUARD]) or null for no match; [rule] is set whenever a user rule
     * covers the host, even if it did not block. Resolver latency is not
     * per-line here — it is aggregated into diag [perf] windows.
     */
    fun dns(
        t: Long,
        host: String,
        qtype: Int,
        decision: String,
        reason: String? = null,
        rule: BlockRule? = null,
        categories: List<String> = emptyList(),
        /** Requesting app, when known (Device Owner network logs only). */
        pkg: String? = null,
        /** Plan 30: blocking was paused, so [reason] says what would have blocked it and it was let through. */
        paused: Boolean = false,
    ): Map<String, Any?> = linkedMapOf<String, Any?>(
        "t" to t, "type" to TYPE_DNS, "host" to host, "qtype" to qtypeName(qtype),
        "decision" to decision,
    ).apply {
        if (reason != null) put("reason", reason)
        if (categories.isNotEmpty()) put("cat", categories.joinToString(","))
        if (pkg != null) put("pkg", pkg)
        if (paused) put("paused", true)
        if (rule != null) {
            put("rule", rule.domain)
            put("mode", ruleMode(rule))
        }
    }

    /** A browser address seen by the accessibility service. Query/fragment are dropped. */
    /** [cat]: bundle categories the address-bar host matches (a second detection path to DNS). */
    fun url(t: Long, pkg: String, host: String, path: String, cat: String? = null): Map<String, Any?> =
        linkedMapOf<String, Any?>("t" to t, "type" to TYPE_URL, "pkg" to pkg, "host" to host, "path" to path)
            .apply { if (cat != null) put("cat", cat) }

    /** App moved to foreground ("fg") or background ("bg"), from UsageStats. */
    fun app(t: Long, pkg: String, state: String): Map<String, Any?> =
        linkedMapOf("t" to t, "type" to TYPE_APP, "pkg" to pkg, "state" to state)

    /** Experimental: visible text from [pkg], already length-capped by the capturer. */
    /**
     * [hits]: hostnames in the text that match a category bundle, "host:cat,cat;…";
     * [cat]: those categories, comma-joined. Both absent when nothing matched.
     */
    fun text(
        t: Long, pkg: String, text: String, hits: String? = null, cat: String? = null,
        /** Risky words found ([RiskTerms.encode]): "adult:nsfw;gambling:casino". */
        terms: String? = null,
    ): Map<String, Any?> =
        linkedMapOf<String, Any?>("t" to t, "type" to TYPE_TEXT, "pkg" to pkg, "text" to text).apply {
            if (hits != null) put("hits", hits)
            if (cat != null) put("cat", cat)
            if (terms != null) put("terms", terms)
        }

    /**
     * Experimental: one screenshot was classified. [score] is the top risky
     * class probability (null without a model), [label] its class, [kept]
     * whether an encrypted image was retained, under id [shotId].
     */
    fun shot(
        t: Long, pkg: String?, score: Double?, label: String?, kept: Boolean, shotId: String?, model: String?,
        /** Every label's score ([Signals.scoresCompact]) — for tuning the threshold from real data. */
        scores: String? = null,
        flagged: Boolean? = null,
        /** Inference wall time. */
        ms: Long? = null,
        /** "timer" or "event": what triggered the capture. */
        trigger: String? = null,
        /** True when the screen matched the previous capture and the AI was skipped. */
        same: Boolean? = null,
        /** D-038: the body-part check's result when it ran ("none found" or "FEMALE_BREAST_EXPOSED 82%"). */
        body: String? = null,
        /** Plan 17: pictures checked on their own ("n=2,src=pictures,best=porn:0.812@0,body=1"). */
        regions: String? = null,
        /** [ShotContext]: the front screen's name, and "call" or "media" while there is one. */
        win: String? = null,
        audio: String? = null,
        /** Why it was flagged ("body", "context", …), and whether explicit words had just been read in the app. */
        why: String? = null,
        context: Boolean? = null,
        /** Every body part scored ([ShotContext.parts]), and where the finding came from ("screen" or "part"). */
        parts: String? = null,
        foundIn: String? = null,
        /**
         * 3.3.0, for replaying rule and model changes offline: the capture's own time (the `shot_t` of a review answer and
         * the time on a queued send; `t` is when this record was written), whether a weak finding was waiting for its
         * second look, and the body parts found by each input on its own: the whole screen, the pictures, the screen squares.
         */
        capT: Long? = null,
        held: Boolean? = null,
        partsScreen: String? = null,
        partsPics: String? = null,
        partsSquares: String? = null,
        /**
         * Plan 20: the browser's site when the owner records addresses, the tier the shot was judged in
         * ([SiteTier.Tier.key]), true when that tier stopped a body-check finding from counting, and on a second look
         * whether it saw the same picture as the held capture.
         */
        site: String? = null,
        tier: String? = null,
        tierDrop: Boolean? = null,
        sameFrame: Boolean? = null,
        /** Plan 21: which input gave the headline risk score and the deciding body finding ([ImageRegions.sourceOf]). */
        srcRisk: String? = null,
        srcBody: String? = null,
        /** Plan 21, 6d: the verifier's deciding score and how long inference took. */
        ver: Double? = null,
        verMs: Long? = null,
        /** A flag from an incident whose picture was already queued. */
        sameScene: Boolean? = null,
        /** The part of the frame [srcBody] looked at ("l,t,w,h/framew x frameh"), absent for the whole screen. */
        srcBox: String? = null,
        /** [ver] was taken on a screen that wasn't a candidate (a small random share). */
        verOutside: Boolean? = null,
        verWhole: Double? = null,
        verUnavailable: Boolean? = null,
    ): Map<String, Any?> =
        linkedMapOf<String, Any?>("t" to t, "type" to TYPE_SHOT, "pkg" to pkg, "score" to score, "label" to label, "kept" to kept).apply {
            if (shotId != null) put("id", shotId)
            if (model != null) put("model", model)
            if (scores != null) put("scores", scores)
            if (flagged != null) put("flagged", flagged)
            if (ms != null) put("ms", ms)
            if (trigger != null) put("trigger", trigger)
            if (same != null) put("same", same)
            if (body != null) put("body", body)
            if (regions != null) put("regions", regions)
            if (win != null) put("win", win)
            if (audio != null) put("audio", audio)
            if (why != null) put("why", why)
            if (context != null) put("context", context)
            if (parts != null) put("parts", parts)
            if (foundIn != null) put("found_in", foundIn)
            if (capT != null) put("cap_t", capT)
            if (held != null) put("held", held)
            if (partsScreen != null) put("parts_screen", partsScreen)
            if (partsPics != null) put("parts_pics", partsPics)
            if (partsSquares != null) put("parts_sq", partsSquares)
            if (site != null) put("site", site)
            if (tier != null) put("tier", tier)
            if (tierDrop != null) put("tier_drop", tierDrop)
            if (sameFrame != null) put("same_frame", sameFrame)
            if (srcRisk != null) put("src_risk", srcRisk)
            if (srcBody != null) put("src_body", srcBody)
            if (ver != null) put("ver", ver)
            if (verMs != null) put("ver_ms", verMs)
            if (srcBox != null) put("src_box", srcBox)
            if (verOutside != null) put("ver_outside", verOutside)
            if (verWhole != null) put("ver_whole", verWhole)
            if (verUnavailable != null) put("ver_unavailable", verUnavailable)
            if (sameScene != null) put("same_scene", sameScene)
        }

    /** The owner's verdict on a reviewed screenshot; [shotT] is that capture's `t`. Feeds threshold tuning. */
    fun review(t: Long, shotT: Long, pkg: String, label: String, percent: Int, verdict: String): Map<String, Any?> =
        linkedMapOf("t" to t, "type" to TYPE_REVIEW, "shot_t" to shotT, "pkg" to pkg, "label" to label, "pct" to percent, "verdict" to verdict)

    /** Screen became interactive ("on") or not ("off"), from UsageStats. */
    fun screen(t: Long, state: String): Map<String, Any?> =
        linkedMapOf("t" to t, "type" to TYPE_SCREEN, "state" to state)

    /** An enforcement action taken outside DNS (app bounce, section Back press). */
    fun enforce(
        t: Long,
        action: String,
        pkg: String,
        host: String? = null,
        path: String? = null,
    ): Map<String, Any?> = linkedMapOf<String, Any?>(
        "t" to t, "type" to TYPE_ENFORCE, "action" to action, "pkg" to pkg,
    ).apply {
        if (host != null) put("host", host)
        if (path != null) put("path", path)
    }

    /**
     * A protection/monitoring component changed state. These are the integrity
     * trail: a gap in coverage must be visible in the log, never silent.
     */
    fun service(t: Long, component: String, state: String, detail: String? = null): Map<String, Any?> =
        linkedMapOf<String, Any?>(
            "t" to t, "type" to TYPE_SERVICE, "comp" to component, "state" to state,
        ).apply { if (detail != null) put("detail", detail) }

    /** Diag: one battery/CPU sample. See [BatteryPolicy] for when they are taken. */
    /**
     * A protection component's observed state changed: [key] (e.g. "vpn",
     * "a11y_enabled", "private_dns") moved from [was] (null = first observation)
     * to [value]. Activity channel — this is exactly what a partner must see.
     */
    fun integrity(t: Long, key: String, value: String, was: String?): Map<String, Any?> =
        linkedMapOf("t" to t, "type" to TYPE_INTEGRITY, "key" to key, "value" to value, "was" to was)

    fun battery(t: Long, s: BatterySample): Map<String, Any?> =
        linkedMapOf<String, Any?>(
            "t" to t, "type" to TYPE_BATTERY,
            "level" to s.levelPct, "plugged" to s.plugged, "screen" to s.screenOn,
            "cpu" to s.cpuMs, "up" to s.uptimeMs, "pid" to s.pid,
        ).apply {
            if (s.chargeUah != null) put("uah", s.chargeUah)
            if (s.currentUa != null) put("ua", s.currentUa)
            if (s.tempDeciC != null) put("temp", s.tempDeciC)
            if (s.powerSave != null) put("power_save", s.powerSave)
        }

    /** Diag: counters and latency percentiles accumulated since the previous window. */
    /**
     * Per-thread CPU since the previous battery sample: [top] is
     * [ThreadCpu.encodeTop] ("name=ms;…;other=ms"), [totalMs] the sum, [screen]
     * the screen state the window started in. Diag channel.
     */
    fun threads(t: Long, top: String, totalMs: Long, screen: Boolean): Map<String, Any?> =
        linkedMapOf("t" to t, "type" to TYPE_THREADS, "top" to top, "total" to totalMs, "screen" to screen)

    /**
     * Diag: the real (non-VPN) network at a battery sample, so slow lookups can be lined up with what the link was.
     * [tr] cell / wifi / other, [validated] Android's internet check passed, [roaming], [metered], [downKbps] / [upKbps]
     * the modem's own estimate (not a measured speed), [sig] signal strength in dBm when Android reports one.
     */
    fun net(
        t: Long, tr: String, validated: Boolean, roaming: Boolean, metered: Boolean, downKbps: Int, upKbps: Int, sig: Int?,
        /** Null for the sample taken with each battery record; "up" / "change" / "lost" when Android reports a switch. */
        ev: String? = null,
    ): Map<String, Any?> =
        linkedMapOf<String, Any?>("t" to t, "type" to TYPE_NET, "tr" to tr, "val" to validated, "roam" to roaming,
            "metered" to metered, "down" to downKbps, "up" to upKbps).apply {
            if (sig != null) put("sig", sig)
            if (ev != null) put("ev", ev)
        }

    /** Diag: the app crashed. [ex] and [at] come from [Faults] (class names and frames, never messages). */
    fun crash(t: Long, thread: String, ex: String, at: String): Map<String, Any?> =
        linkedMapOf("t" to t, "type" to TYPE_CRASH, "thread" to thread, "ex" to ex, "at" to at)

    /** Diag: Android's own record of why an earlier process of this app ended, read at the next start (Android 11+). */
    fun exit(t: Long, reason: String, status: Int, importance: Int, rssKb: Long, note: String?): Map<String, Any?> =
        linkedMapOf<String, Any?>("t" to t, "type" to TYPE_EXIT, "reason" to reason, "status" to status,
            "importance" to importance, "rss_kb" to rssKb).apply { if (note != null) put("note", note) }

    fun perf(t: Long, windowMs: Long, fields: Map<String, Any?>): Map<String, Any?> =
        linkedMapOf<String, Any?>("t" to t, "type" to TYPE_PERF, "win" to windowMs).apply {
            putAll(fields)
        }

    /** Diag: something went wrong that does not by itself stop protection. */
    fun error(t: Long, component: String, what: String, detail: String? = null): Map<String, Any?> =
        linkedMapOf<String, Any?>(
            "t" to t, "type" to TYPE_ERROR, "comp" to component, "what" to what,
        ).apply { if (detail != null) put("detail", Faults.scrub(detail).take(300)) }

    fun qtypeName(qtype: Int): String = when (qtype) {
        1 -> "A"
        28 -> "AAAA"
        5 -> "CNAME"
        12 -> "PTR"
        15 -> "MX"
        16 -> "TXT"
        33 -> "SRV"
        64 -> "SVCB"
        65 -> "HTTPS"
        else -> qtype.toString()
    }

    /**
     * Splits a raw address-bar string into (host, path) for logging, dropping
     * scheme, port, query and fragment — query strings carry search terms and
     * session tokens that add privacy cost and little accountability value.
     * Returns null for text that isn't URL-like (e.g. a half-typed search).
     */
    fun splitUrl(raw: String): Pair<String, String>? {
        val url = raw.trim().lowercase(Locale.ROOT)
        if (url.isEmpty() || url.any { it.isWhitespace() }) return null
        val noScheme = url.substringAfter("://")
        val hostEnd = noScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val hostPart = if (hostEnd >= 0) noScheme.substring(0, hostEnd) else noScheme
        val host = hostPart.substringBefore(':').trim('.')
        if (host.isEmpty() || !host.contains('.')) return null
        if (!host.all { it.isLetterOrDigit() || it == '.' || it == '-' }) return null
        val rest = if (hostEnd >= 0 && noScheme[hostEnd] == '/') noScheme.substring(hostEnd) else "/"
        val path = rest.substringBefore('?').substringBefore('#').ifEmpty { "/" }
        return host to path
    }
}

/** Collapses repeated reads of the same address bar into one log line per page. */
class UrlDeduper {
    private var lastPkg: String? = null
    private var lastKey: String? = null

    /** True if ([pkg], [host], [path]) differs from the previously accepted URL. */
    @Synchronized
    fun accept(pkg: String, host: String, path: String): Boolean {
        val key = "$host$path"
        if (pkg == lastPkg && key == lastKey) return false
        lastPkg = pkg
        lastKey = key
        return true
    }
}
