package app.focusfence.dns

/**
 * Decides which classifier hits become a partner flag. A "raw hit" is a risky label at or above the owner's
 * threshold; on its own that is NOT evidence: the only real flag so far (2026-11-20) was a photo with no nudity
 * scored `porn` 0.82 (`docs/research/ai-detection.md`). A raw hit is reported and its image kept for the
 * partner only when one of these holds:
 *
 *  - [STRONG]: the score is very high on its own;
 *  - persistence: the same app had another raw hit within [WINDOW_MS] (a photo scrolled past once is dropped,
 *    sustained viewing is not);
 *  - corroboration: a lower but real score ([CORROBORATED]) while adult words were on screen in the same app
 *    within [WINDOW_MS] ([RiskTerms]).
 *
 * Plan 17, context: right after words clear enough to alert partners ([RiskTerms.alertable]) in an app, its pictures
 * are judged at a lower bar ([inContext]): the body check runs from [CONTEXT_CHECK_FROM], and a picture at
 * [CONTEXT_FLAG] or found suggestive is a flag ([contextFlag]). Pictures shown next to explicit text can score well
 * under the usual bars and should be flagged along with the text.
 *
 * Nudity at [SURE] or more is a flag at once. Weaker nudity, and covered intimate parts ("suggestive") on a picture
 * judged at [SUGGESTIVE_FLAG] or more, are held ([RECHECK]) and flag only if the app's next look, [RECHECK_MS] later,
 * finds something too ("repeat"). Partners are told "suggestive", not the first model's word. [decide] is the whole rule.
 *
 * Pure and clock-free (the caller passes `now`), so it is tested on the JVM. Costs nothing at runtime: a
 * couple of map lookups per classified screenshot. The owner's review screen is separate and unchanged.
 * Thresholds here are untuned guesses until the `rev` answers show a real false-alarm rate: don't retune
 * quietly (record why, with the date, in `docs/research/ai-detection.md`).
 */
class FlagPolicy(private val windowMs: Long = WINDOW_MS) {

    enum class Why { STRONG, PERSISTENT, CORROBORATED }

    private val lastHit = HashMap<String, Long>()
    private val lastSignal = HashMap<String, Long>()
    private val lastStrong = HashMap<String, Long>()

    /** Words clear enough to alert partners were on screen in [pkg] (from text capture). */
    @Synchronized
    fun noteStrongSignal(pkg: String, now: Long) {
        lastStrong[pkg] = now
        if (lastStrong.size > MAX_APPS) prune(lastStrong, now)
    }

    /** Whether [pkg] showed alert-level words within [WINDOW_MS]: its pictures then face the lower bars. */
    @Synchronized
    fun inContext(pkg: String, now: Long): Boolean = lastStrong[pkg]?.let { now - it in 0..windowMs } == true

    /** A picture in context that is a flag: risky at [CONTEXT_FLAG] or more, or found suggestive by the body check. */
    fun contextFlag(pkg: String, score: Double, suggestive: Boolean, now: Long): Boolean =
        inContext(pkg, now) && (suggestive || score >= CONTEXT_FLAG)

    /**
     * Why this screenshot goes to partners, or null. [body] is the body check's result (null when it didn't run),
     * [score] the first model's risk score, [judged] that score as rated for context ([BodyCheck.judged]), and [rawHit]
     * whether the score reached the first model's own bar, which decides only when there is no body check.
     */
    fun decide(
        pkg: String, body: BodyCheck.Result?, score: Double?, judged: Double?, rawHit: Boolean, now: Long,
        tier: SiteTier.Tier = SiteTier.Tier.STANDARD,
    ): String? {
        val found = body?.kind == BodyCheck.Kind.NUDITY || body?.kind == BodyCheck.Kind.SUGGESTIVE
        // Plan 20: where weak findings need more (SiteTier), one under the bar counts for neither the hold nor the second
        // look, so a scene that lasts a few seconds can't turn it into a "repeat". Words in context still lower the bar.
        val counts = found && !SiteTier.discounts(tier, body)
        // A held finding is settled by this app's next screenshot: found again soon after, or dropped.
        val heldAt = synchronized(this) { held.remove(pkg) }
        val repeated = counts && heldAt != null && now - heldAt in 0..RECHECK_WINDOW_MS
        val weak = counts && (body?.kind == BodyCheck.Kind.NUDITY ||
            (body?.kind == BodyCheck.Kind.SUGGESTIVE && judged != null && judged >= SUGGESTIVE_FLAG))
        return when {
            body?.kind == BodyCheck.Kind.NUDITY && body.score >= SURE -> "body"
            judged != null && contextFlag(pkg, judged, found, now) -> "context"
            repeated -> "repeat"
            weak -> { synchronized(this) { held[pkg] = now }; RECHECK }
            body != null -> null
            rawHit && score != null -> onRawHit(pkg, score, now)?.name?.lowercase()
            else -> null
        }
    }

    /**
     * Whether [pkg] has a weak finding waiting for its second look. The capture must then run the models even on an
     * unchanged screen: a still picture is exactly what the second look confirms, and skipping it would let the hold
     * expire unseen whenever the dedicated recheck capture is lost (busy, failed, app briefly covered).
     */
    @Synchronized
    fun holding(pkg: String, now: Long): Boolean = held[pkg]?.let { now - it in 0..RECHECK_WINDOW_MS } == true

    /** Apps with a weak finding waiting for its second look, and when it was seen. */
    private val held = HashMap<String, Long>()

    /** Adult words were seen on screen in [pkg] (from text capture). */
    @Synchronized
    fun noteSignal(pkg: String, now: Long) {
        lastSignal[pkg] = now
        if (lastSignal.size > MAX_APPS) prune(lastSignal, now)
    }

    /**
     * A raw hit for [pkg] with [score]; null means "held back, not reported". Always remembers the hit, so a
     * second one soon after is persistent. Callers only pass raw hits (score at or above the owner's threshold).
     */
    @Synchronized
    fun onRawHit(pkg: String, score: Double, now: Long): Why? {
        val prior = lastHit[pkg]
        lastHit[pkg] = now
        if (lastHit.size > MAX_APPS) prune(lastHit, now)
        return when {
            score >= STRONG -> Why.STRONG
            prior != null && now - prior in 0..windowMs -> Why.PERSISTENT
            score >= CORROBORATED && (lastSignal[pkg]?.let { now - it in 0..windowMs } == true) -> Why.CORROBORATED
            else -> null
        }
    }

    private fun prune(m: HashMap<String, Long>, now: Long) {
        m.entries.removeAll { now - it.value > windowMs }
    }

    /** What partners are told about a flagged screenshot. */
    data class Label(val text: String, val percent: Int)

    companion object {
        /**
         * The body check's own finding names the flag when it found something: the first model's "porn" on a picture
         * where only covered parts were found says far more than was seen.
         */
        fun partnerLabel(body: BodyCheck.Result?, label: String, score: Double, why: String? = null): Label = when (body?.kind) {
            BodyCheck.Kind.NUDITY -> Label(BodyCheck.words(body.part!!), Math.round(body.score * 100).toInt())
            BodyCheck.Kind.SUGGESTIVE -> Label("suggestive", Math.round(body.score * 100).toInt())
            // The body check looked and found nothing: what flagged it is the words, and they are what is claimed.
            BodyCheck.Kind.NONE -> if (why == "context") Label(WORDS_LABEL, 0) else Label(label, (score * 100).toInt())
            // It couldn't look at all: don't pass the first model's word off as a checked finding.
            null -> Label("$UNCHECKED_LABEL ($label)", (score * 100).toInt())
        }

        const val WORDS_LABEL = "explicit words on screen"
        const val UNCHECKED_LABEL = "not checked for nudity"

        const val STRONG = 0.90
        const val CORROBORATED = 0.75
        const val WINDOW_MS = 3 * 60_000L
        const val CONTEXT_CHECK_FROM = 0.25
        const val CONTEXT_FLAG = 0.35
        /**
         * Weak findings (nudity under [SURE], or suggestive) are held and the app is looked at again after [RECHECK_MS]:
         * a flag needs the second look to find something too. One frame of moving picture is easy to misread and is gone
         * by the next capture; a picture someone is looking at stays.
         */
        const val RECHECK = "recheck"
        const val RECHECK_MS = 4_000L
        const val RECHECK_WINDOW_MS = 30_000L

        /** Nudity this sure flags at once. Untuned: the wrong nudity flags so far were 42% and 48%. */
        const val SURE = 0.60

        /** A suggestive picture at or over this judged score is held for a second look: 3.1.8's default sensitivity. */
        val SUGGESTIVE_FLAG = Sensitivity.DEFAULT.threshold
        private const val MAX_APPS = 64
    }
}
