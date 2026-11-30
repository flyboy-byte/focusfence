package app.focusfence.dns

/**
 * Turns a classifier's raw per-label scores into a risk verdict. Pure, so the thresholds are tested independently of
 * any model. What happens to a flagged screenshot is [FlagPolicy] and [ReviewPolicy].
 */
object Classification {

    /** Labels a NSFW image classifier emits that count as risky (Déchaîner/MobileNet-style). */
    val RISK_LABELS = setOf("porn", "hentai", "sexy")

    const val DEFAULT_THRESHOLD = 0.70

    data class Verdict(val label: String, val score: Double, val flagged: Boolean)

    /** Highest-scoring risky label and its probability; null if none of the risk labels are present. */
    fun riskVerdict(scores: Map<String, Double>, threshold: Double = DEFAULT_THRESHOLD): Verdict? {
        val top = scores.entries
            .filter { it.key in RISK_LABELS }
            .maxByOrNull { it.value } ?: return null
        return Verdict(top.key, top.value, top.value >= threshold)
    }
}
