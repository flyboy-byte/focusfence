package app.focusfence.dns

/**
 * How each part of the last sync went. A partner side that couldn't be reached must show as that, not as a good sync
 * (plan 21, R12), and must not make the owner's own connection look broken either.
 */
object SyncSteps {
    /** WAITING is expected (the owner's phone hasn't sent the key yet), not a failure. */
    enum class Outcome { OK, WAITING, FAILED }

    /** [atMs] is when this step last ran, or for a failing one when it started failing. */
    data class Step(val name: String, val outcome: Outcome, val detail: String = "", val atMs: Long = 0)

    private const val PARTNER = "partner:"
    fun partnerName(id: String) = PARTNER + id

    /** The owner's own server steps decide whether this phone is connected. */
    fun ownerOk(steps: List<Step>): Boolean = steps.none { !it.name.startsWith(PARTNER) && it.outcome == Outcome.FAILED }

    /** Failing partner reports: their seen-report id and the step. */
    fun failedPartners(steps: List<Step>): Map<String, Step> =
        steps.filter { it.name.startsWith(PARTNER) && it.outcome == Outcome.FAILED }.associateBy { it.name.removePrefix(PARTNER) }

    /** A step that was already failing keeps the time it started. */
    fun carry(previous: List<Step>, now: List<Step>): List<Step> {
        val failing = previous.filter { it.outcome == Outcome.FAILED }.associateBy { it.name }
        return now.map { s -> if (s.outcome == Outcome.FAILED) failing[s.name]?.let { s.copy(atMs = it.atMs) } ?: s else s }
    }

    fun encode(steps: List<Step>): String = steps.joinToString("\n") {
        listOf(it.name, it.outcome.name, it.atMs.toString(), it.detail.replace('\n', ' ').replace('\t', ' ')).joinToString("\t")
    }

    fun decode(s: String?): List<Step> = s.orEmpty().lines().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 4) return@mapNotNull null
        val outcome = Outcome.values().firstOrNull { it.name == p[1] } ?: return@mapNotNull null
        Step(p[0], outcome, p[3], p[2].toLongOrNull() ?: return@mapNotNull null)
    }
}
