package app.focusfence.dns

/**
 * A shared screenshot is sealed once and every attempt sends the same ciphertext and report time with fresh request authentication, so a server that stored it and
 * lost its reply sees the retry as the same picture (plan 21, R7). A new report key seals again: partners left after a
 * key change must not be able to open it.
 */
object ShareSeal {
    data class Sealed(val t: Long, val keyId: String, val blob: String) {
        fun encode() = "$t\t$keyId\t$blob"
    }

    fun decode(s: String?): Sealed? {
        val p = s?.split('\t') ?: return null
        if (p.size != 3 || p[2].isEmpty()) return null
        return Sealed(p[0].toLongOrNull() ?: return null, p[1], p[2])
    }

    /** [existing] when it was sealed with [keyId], else a new one made by [seal] at [now]. */
    fun reuse(existing: String?, keyId: String, now: Long, seal: () -> String): Sealed =
        decode(existing)?.takeIf { it.keyId == keyId } ?: Sealed(now, keyId, seal())
}
