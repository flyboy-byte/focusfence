package app.focusfence.dns

/**
 * The owner's own look at risky screenshots. Separate from what partners get (a
 * blurred thumbnail of a flag, `sync/ShareQueue`):
 *
 *  - **Review copies** are kept of what was flagged, and of what the body check
 *    matched at or over an owner-chosen percentage, so the owner can mark each
 *    "not a problem" or "real". The first model alone calls too much risky for its
 *    score to earn a place in the list. Copies live only on this phone (not in
 *    backups), expire after [MAX_AGE_MS], and never leave the device.
 *
 * Marking a review "not a problem" does not touch partner evidence and does not
 * change what the partner is sent; it only feeds tuning (a `rev` log record).
 * Pure so the keep/prune/filename rules are tested.
 */
object ReviewPolicy {

    const val DEFAULT_PERCENT = 50
    val PERCENT_CHOICES = listOf(10, 20, 30, 40, 50, 60, 70, 80)

    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
    const val MAX_COUNT = 40

    fun shouldKeep(enabled: Boolean, score: Double?, percent: Int, flagged: Boolean, body: BodyCheck.Kind?): Boolean =
        enabled && score != null && (flagged || (body != null && body != BodyCheck.Kind.NONE && score * 100 >= percent))

    /** [scores] is the compact all-label string (`neutral=0.944,porn=0.007,…`), empty on older files. */
    data class Entry(val t: Long, val pkg: String, val label: String, val percent: Int, val scores: String = "")

    private const val SEP = "~"

    /** Filename carries the metadata, so listing needs no index file to keep in sync. */
    fun fileName(e: Entry): String =
        (listOf(e.t, e.pkg, e.label, e.percent) + listOfNotNull(e.scores.ifEmpty { null })).joinToString(SEP) + ".jpg"

    fun parse(name: String): Entry? {
        if (!name.endsWith(".jpg")) return null
        val p = name.removeSuffix(".jpg").split(SEP)
        if (p.size != 4 && p.size != 5) return null
        val t = p[0].toLongOrNull() ?: return null
        val pct = p[3].toIntOrNull() ?: return null
        return Entry(t, p[1], p[2], pct, p.getOrElse(4) { "" })
    }

    private const val FROM_PART = "from.part"
    private const val QUEUED = "q"
    private const val FLAGGED = "f"
    private const val SHARE = "s"
    private const val WHY = "w"
    private const val SCENE = "c"
    private const val SECOND = "v"

    /** The plain reason a card is there (plan 21 follow-up); null on a card with no rule behind it, and on older ones. */
    enum class Reason { SURE_NUDITY, WORDS, SEEN_TWICE, PICTURE_ONLY }

    fun reason(scores: String): Reason? = when (scores.split(',').firstOrNull { it.startsWith("$WHY=") }?.substringAfter('=')) {
        null -> null
        "body" -> Reason.SURE_NUDITY
        "context" -> Reason.WORDS
        "repeat" -> Reason.SEEN_TWICE
        else -> Reason.PICTURE_ONLY
    }

    /** A card's scores once the owner has sent its picture by hand, so the card follows that share too. */
    fun shared(scores: String, shareId: String): String =
        (scores.split(',').filter { it.isNotEmpty() && !it.startsWith("$QUEUED=") && !it.startsWith("$SHARE=") } +
            "$QUEUED=1" + "$SHARE=$shareId").joinToString(",")

    /** Why the second model held a finding back from partners (plan 21): it disagreed, or couldn't score it. */
    enum class Second(val key: String) { DISAGREED("no"), UNAVAILABLE("none") }

    fun second(scores: String): Second? =
        scores.split(',').firstOrNull { it.startsWith("$SECOND=") }?.substringAfter('=').let { k -> Second.values().firstOrNull { it.key == k } }

    /** The queued share behind a card (plan 21); null when none, and on older cards. */
    fun shareId(scores: String): String? = scores.split(',').firstOrNull { it.startsWith("$SHARE=") }?.substringAfter('=')

    /**
     * The scores stored with a review card: [part]'s when one part of the screen scored highest and so gave the
     * headline, else the [whole] screen's; then the body check, which covers everything that was looked at; whether a
     * blurred copy was [queued] for partners; and (plan 20) whether it was [flagged] at all.
     */
    fun cardScores(
        whole: Map<String, Double>, part: Map<String, Double>?, body: Map<String, Double>?, queued: Boolean, flagged: Boolean? = null,
        shareId: String? = null,
        why: String? = null,
        sameScene: Boolean = false,
        second: Second? = null,
    ): String =
        listOfNotNull(
            Signals.scoresCompact(part ?: whole),
            part?.let { "$FROM_PART=1" },
            "$QUEUED=${if (queued) 1 else 0}",
            flagged?.let { "$FLAGGED=${if (it) 1 else 0}" },
            body?.let(BodyCheck::compact),
            shareId?.let { "$SHARE=$it" },
            why?.let { "$WHY=$it" },
            if (sameScene) "$SCENE=1" else null,
            second?.let { "$SECOND=${it.key}" },
        ).joinToString(",")

    private fun flag(scores: String, key: String): Boolean? =
        scores.split(',').firstOrNull { it.startsWith("$key=") }?.let { it.endsWith("=1") }

    /** Whether a card's picture was queued for partners; null on cards saved before that was recorded. */
    fun queued(scores: String): Boolean? = flag(scores, QUEUED)

    /** Whether a card was a partner flag; null on cards saved before 3.4 (plan 20). */
    fun flagged(scores: String): Boolean? = flag(scores, FLAGGED)

    /** What the card says about partners (plan 20): the first model's word on an unflagged card reads as a flag. */
    enum class Status { QUEUED, SAME_SCENE, FLAGGED_NOT_SENT, UNCERTAIN, NOT_FLAGGED, UNKNOWN }

    fun status(scores: String): Status {
        val q = queued(scores)
        val f = flagged(scores)
        return when {
            q == true -> Status.QUEUED
            flag(scores, SCENE) == true -> Status.SAME_SCENE
            reason(scores) != null && f == false -> Status.UNCERTAIN
            f == true -> Status.FLAGGED_NOT_SENT
            f == false -> Status.NOT_FLAGGED
            else -> Status.UNKNOWN // older card: whether it flagged wasn't recorded
        }
    }

    /**
     * The card's title word and percent: on a flag, what partners were told ([FlagPolicy.partnerLabel]: the body
     * check's finding when it found one); null on a card that didn't flag, which shows no label at all. Older cards keep
     * the first model's word.
     */
    fun title(e: Entry): Pair<String, Int>? {
        val s = status(e.scores)
        if (s == Status.NOT_FLAGGED || s == Status.UNCERTAIN) return null
        if (s == Status.UNKNOWN) return e.label to e.percent
        val body = e.scores.split(',').firstOrNull { it.startsWith("body.") }?.split('=')
        val part = body?.getOrNull(0)?.removePrefix("body.")
        val score = body?.getOrNull(1)?.toDoubleOrNull()
        return when {
            part == null || score == null || part == "none" -> e.label to e.percent
            part in BodyCheck.SUGGESTIVE -> "suggestive" to Math.round(score * 100).toInt()
            else -> BodyCheck.words(part) to Math.round(score * 100).toInt()
        }
    }

    /** `neutral 94% · hentai 3% · …`, highest first, then the body check (D-038) when it ran. */
    fun breakdown(scores: String): String {
        val all = scores.split(',').mapNotNull { kv ->
            val p = kv.split('=')
            val v = p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null
            p[0] to v
        }
        val (body, rest) = all.partition { it.first.startsWith("body.") }
        val labels = rest.filter { it.first != FROM_PART && it.first != QUEUED && it.first != FLAGGED && it.first != SHARE && it.first != WHY && it.first != SCENE && it.first != SECOND }
        val joined = labels.sortedByDescending { it.second }.joinToString(" · ") { "${it.first} ${Math.round(it.second * 100)}%" }
        val main = if (rest.any { it.first == FROM_PART } && joined.isNotEmpty()) "part of the screen: $joined" else joined
        val check = body.firstOrNull()?.let { (k, v) ->
            val part = k.removePrefix("body.")
            when {
                part == "none" -> "body check: nothing exposed"
                part in BodyCheck.SUGGESTIVE -> "body check: suggestive (${BodyCheck.words(part)} ${Math.round(v * 100)}%)"
                else -> "body check: ${BodyCheck.words(part)} ${Math.round(v * 100)}%"
            }
        }
        return listOfNotNull(main.ifEmpty { null }, check).joinToString("\n")
    }

    /** Names to delete: anything past [maxAgeMs], then the oldest beyond [maxCount]. Unparseable names are removed too. */
    fun toPrune(names: List<String>, now: Long, maxAgeMs: Long = MAX_AGE_MS, maxCount: Int = MAX_COUNT): List<String> {
        val parsed = names.map { it to parse(it) }
        val junk = parsed.filter { it.second == null }.map { it.first }
        val live = parsed.mapNotNull { (n, e) -> e?.let { n to it } }
        val expired = live.filter { now - it.second.t > maxAgeMs }.map { it.first }
        val rest = live.filter { it.first !in expired }.sortedByDescending { it.second.t }
        val overflow = rest.drop(maxCount).map { it.first }
        return junk + expired + overflow
    }
}
