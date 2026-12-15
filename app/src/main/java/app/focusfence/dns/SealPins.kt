package app.focusfence.dns

/**
 * Which key each partner device had when this phone first gave it the report key. The server names the devices, so
 * without this it could put its own key under a known device's id and be given the report key with nobody told. A device
 * never changes its key (a new one gets a new id), so a different key for a known id is refused, not asked about.
 *
 * Pins are `id:hash`; a bare `id` is from before 4.6.0 and takes the first key it's seen with.
 */
object SealPins {
    enum class Verdict { NEW, KNOWN, CHANGED }

    /** More than every partner's devices together (20 partners, 4 devices each). */
    private const val KEEP = 200

    fun check(pins: Set<String>, device: String, keyHash: String): Verdict {
        val pinned = pins.firstOrNull { it.startsWith("$device:") }
        return when {
            pinned != null -> if (pinned == "$device:$keyHash") Verdict.KNOWN else Verdict.CHANGED
            device in pins -> Verdict.KNOWN
            else -> Verdict.NEW
        }
    }

    fun add(pins: Set<String>, device: String, keyHash: String): Set<String> =
        (pins - device + "$device:$keyHash").toList().takeLast(KEEP).toSet()
}
