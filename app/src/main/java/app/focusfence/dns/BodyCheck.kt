package app.focusfence.dns

/**
 * D-038: the second check on a risky screenshot, NudeNet's body-part detector. The first model (MobileNet) scores the
 * whole picture and calls close-up faces, skin and wood "porn" (2026-11-25: video-call frames at 65–83%); this one
 * looks for exposed body parts, so a face or a family photo has nothing to find. A partner flag, and so an automatic
 * send (D-037), needs this to find one.
 *
 * Pure, so it is tested on the JVM: [best] reads the raw output, [confirm] decides.
 */
object BodyCheck {
    /** NudeNet 320n output order (nudenet 3.4.2). */
    val LABELS = listOf(
        "FEMALE_GENITALIA_COVERED", "FACE_FEMALE", "BUTTOCKS_EXPOSED", "FEMALE_BREAST_EXPOSED",
        "FEMALE_GENITALIA_EXPOSED", "MALE_BREAST_EXPOSED", "ANUS_EXPOSED", "FEET_EXPOSED", "BELLY_COVERED",
        "FEET_COVERED", "ARMPITS_COVERED", "ARMPITS_EXPOSED", "FACE_MALE", "BELLY_EXPOSED",
        "MALE_GENITALIA_EXPOSED", "ANUS_COVERED", "FEMALE_BREAST_COVERED", "BUTTOCKS_COVERED",
    )

    /** What counts. Feet, armpits, bellies and male chests are exposed in ordinary photos. */
    val EXPLICIT = setOf(
        "FEMALE_BREAST_EXPOSED", "FEMALE_GENITALIA_EXPOSED", "MALE_GENITALIA_EXPOSED", "BUTTOCKS_EXPOSED", "ANUS_EXPOSED",
    )

    /**
     * Covered intimate parts: the shapes of a bra, a bikini or lingerie. Not nudity, but what the owner wants captured
     * as "suggestive" (2026-11-25). On their own they also fire on ordinary tops, so they count only when the first
     * model already found the picture risky (the body check runs only then).
     */
    val SUGGESTIVE = setOf("FEMALE_BREAST_COVERED", "BUTTOCKS_COVERED", "FEMALE_GENITALIA_COVERED")

    /**
     * A covered part this sure makes a risky picture "suggestive". Briefly 0.55 on 2026-11-30, back to 0.45 the same day:
     * on the full bench (`docs/models.md`) 0.55 dropped 13% of swimwear catches to remove 11% of wrong findings, a trade
     * of catches for quiet that the project doesn't make.
     */
    const val SUGGEST_AT = 0.45

    enum class Kind { NUDITY, SUGGESTIVE, NONE }

    data class Result(val kind: Kind, val part: String? = null, val score: Double = 0.0)

    /** Nudity beats suggestive; either needs its part at or over its bar. */
    fun classify(best: Map<String, Double>): Result {
        confirm(best)?.let { return Result(Kind.NUDITY, it.first, it.second) }
        best.filterKeys { it in SUGGESTIVE }.maxByOrNull { it.value }?.takeIf { it.value >= SUGGEST_AT }
            ?.let { return Result(Kind.SUGGESTIVE, it.key, it.value) }
        return Result(Kind.NONE)
    }

    /** "female breast covered" for people. */
    fun words(part: String): String = part.lowercase().replace('_', ' ')

    /**
     * A detection this sure confirms. NudeNet's own default keeps boxes from 0.2; 0.4 is stricter because a false
     * confirm now sends a picture. On the five false alarms the highest explicit score was 0.11, so 0.40 was lowered
     * to 0.30 on 2026-11-27 (still well clear of them).
     */
    const val CONFIRM = 0.30

    /**
     * The body check runs only when the first model's risky score is at least this. 0.50 until 2026-11-27, then 0.30:
     * very few screenshots score between the two, so the cost is small, and middling pictures (covers, thumbnails) get
     * looked at for nudity too.
     */
    const val CHECK_FROM = 0.30

    /** A woman in the picture: her face or a female body part, at least this sure. */
    val FEMALE = setOf(
        "FACE_FEMALE", "FEMALE_BREAST_EXPOSED", "FEMALE_BREAST_COVERED", "FEMALE_GENITALIA_EXPOSED", "FEMALE_GENITALIA_COVERED",
    )
    const val FEMALE_AT = 0.40

    /** Added to a picture's risk score when a woman is in it (2026-11-27). Never alone a flag. */
    /** Was 0.10 to 3.4.1. Off since plan 21: a woman in a picture is not evidence of anything (2026-12-02 proposal). */
    const val FEMALE_BOOST = 0.0

    fun female(best: Map<String, Double>): Boolean = best.any { it.key in FEMALE && it.value >= FEMALE_AT }

    /** [score] raised by [FEMALE_BOOST] when [best] shows a woman, at most 1. */
    fun judged(score: Double, best: Map<String, Double>?): Double =
        if (best != null && female(best)) minOf(1.0, score + FEMALE_BOOST) else score

    /** One kept box: its winning label and score; [box] is left, top, right, bottom in model pixels. */
    data class Detection(val label: String, val score: Double, val box: FloatArray)

    /** Below this an anchor is not a candidate: under what the logs record ([ShotContext.parts]). */
    private const val CANDIDATE = 0.10f
    private const val OVERLAP = 0.45f
    /** NudeNet 320n's input side, in model pixels. */
    const val INPUT_SIZE = 320f

    /**
     * NudeNet's own post-processing (plan 21, 6b): each anchor counts only for its winning label, and of boxes that
     * overlap by more than [OVERLAP] only the strongest stays, whatever its label. [out] is laid out
     * [4 + labels][anchors], the first four rows being centre x, centre y, width and height.
     */
    fun detections(out: FloatArray, anchors: Int, size: Float = INPUT_SIZE): List<Detection> {
        require(out.size >= (4 + LABELS.size) * anchors) { "output too small" }
        val candidates = ArrayList<Detection>()
        for (a in 0 until anchors) {
            var top = 0f
            var win = -1
            for (c in LABELS.indices) if (out[(4 + c) * anchors + a] > top) { top = out[(4 + c) * anchors + a]; win = c }
            if (win < 0 || top < CANDIDATE) continue
            val x = out[a]; val y = out[anchors + a]; val w = out[2 * anchors + a]; val h = out[3 * anchors + a]
            // Clipped to the picture, as the reference does before its overlap test.
            val l = (x - w / 2).coerceIn(0f, size); val t = (y - h / 2).coerceIn(0f, size)
            val r = minOf(l + w, size); val b = minOf(t + h, size)
            candidates += Detection(LABELS[win], top.toDouble(), floatArrayOf(l, t, r, b))
        }
        val kept = ArrayList<Detection>()
        for (d in candidates.sortedByDescending { it.score }) if (kept.none { overlap(it.box, d.box) > OVERLAP }) kept += d
        return kept
    }

    private fun overlap(a: FloatArray, b: FloatArray): Float {
        // OpenCV's rule, for parity: two empty boxes (clipped off the picture) count as the same box.
        val areas = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1])
        if (areas <= 1.1920929e-7f) return 1f
        val w = minOf(a[2], b[2]) - maxOf(a[0], b[0])
        val h = minOf(a[3], b[3]) - maxOf(a[1], b[1])
        if (w <= 0 || h <= 0) return 0f
        val both = w * h
        return both / ((a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - both)
    }

    /** Best score per label among the kept [detections]; 0 for a label with none. */
    fun best(out: FloatArray, anchors: Int): Map<String, Double> {
        val found = detections(out, anchors)
        return LABELS.associateWith { label -> found.filter { it.label == label }.maxOfOrNull { it.score } ?: 0.0 }
    }

    /** The rule up to 3.4.1, for replays: each label's highest score over every anchor, winner or not. */
    fun bestRaw(out: FloatArray, anchors: Int): Map<String, Double> {
        require(out.size >= (4 + LABELS.size) * anchors) { "output too small" }
        return LABELS.mapIndexed { c, label ->
            var m = 0f
            val base = (4 + c) * anchors
            for (a in 0 until anchors) if (out[base + a] > m) m = out[base + a]
            label to m.toDouble()
        }.toMap()
    }

    /** The strongest explicit finding at or over [CONFIRM], or null. */
    fun confirm(best: Map<String, Double>): Pair<String, Double>? =
        best.filterKeys { it in EXPLICIT }.maxByOrNull { it.value }?.toPair()?.takeIf { it.second >= CONFIRM }

    /**
     * For the review card's stored scores (they live in a file name, `key=value` joined by commas): `body.none=0` or
     * `body.FEMALE_BREAST_EXPOSED=0.820`. [ReviewPolicy.breakdown] turns it back into words.
     */
    fun compact(best: Map<String, Double>): String {
        val r = classify(best)
        return if (r.part == null) "body.none=0" else "body.${r.part}=${"%.3f".format(java.util.Locale.ROOT, r.score)}"
    }

    /** For logs: "none found" or "FEMALE_BREAST_EXPOSED 82%". */
    fun summary(best: Map<String, Double>): String {
        val r = classify(best)
        return when (r.kind) {
            Kind.NUDITY -> "${r.part} ${Math.round(r.score * 100)}%"
            Kind.SUGGESTIVE -> "suggestive: ${r.part} ${Math.round(r.score * 100)}%"
            Kind.NONE -> "none found"
        }
    }
}
