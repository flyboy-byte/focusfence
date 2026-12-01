package app.focusfence.dns

/**
 * The only form in which a screenshot ever leaves the phone (Phase 2, level B; decided 2026-11-23: a partner never
 * receives a clear image of explicit content, whoever chooses to send it). The picture is area-averaged down to at
 * most [MAX_EDGE] pixels on its long edge, so what travels is about a thousand colour patches: enough to show the
 * shape of what was on screen ("a chat screen", "two people in a room"), never enough to recognise a body or a
 * face. Raised from 24 px and two blurs on 2026-11-24 (D-025): that showed colours only, too little for a partner to
 * judge a flag. The 3×3 box blur on top was dropped on 2026-12-01 (plan 20, option A, maintainer's choice from a
 * comparison sheet): at 48 px it only smeared the shapes a partner needs to tell a wrong flag. 64 px was compared and
 * kept on file; 96 px unblurred was rejected as too close to a clear image. The size is the ceiling, not the blur.
 * Sent as raw RGB, not JPEG, so the partner's browser paints pixels onto a canvas and needs no image decoder (and the
 * report page's CSP stays without img-src). Pure, so the size ceiling is unit-tested.
 */
object ShotBlur {
    const val MAX_EDGE = 48

    class Thumb(val w: Int, val h: Int, val rgb: ByteArray)

    /** [argb] is [w]×[h] packed ARGB (Android's Bitmap.getPixels layout). */
    fun thumbnail(argb: IntArray, w: Int, h: Int, maxEdge: Int = MAX_EDGE): Thumb {
        require(w > 0 && h > 0 && argb.size >= w * h)
        val edge = minOf(maxEdge.coerceIn(1, MAX_EDGE), maxOf(w, h)) // never above the ceiling, whatever the caller asks; never upscaled
        val scale = maxOf(w, h).toDouble() / edge
        val tw = maxOf(1, Math.round(w / scale).toInt()).coerceAtMost(edge)
        val th = maxOf(1, Math.round(h / scale).toInt()).coerceAtMost(edge)
        // Area average: every source pixel lands in exactly one output cell.
        val sum = Array(3) { LongArray(tw * th) }
        val n = LongArray(tw * th)
        for (y in 0 until h) {
            val ty = (y.toLong() * th / h).toInt()
            for (x in 0 until w) {
                val c = argb[y * w + x]
                val i = ty * tw + (x.toLong() * tw / w).toInt()
                sum[0][i] = sum[0][i] + ((c shr 16) and 0xff); sum[1][i] = sum[1][i] + ((c shr 8) and 0xff)
                sum[2][i] = sum[2][i] + (c and 0xff); n[i]++
            }
        }
        val px = Array(3) { ch -> IntArray(tw * th) { i -> if (n[i] == 0L) 0 else (sum[ch][i] / n[i]).toInt() } }
        val out = ByteArray(tw * th * 3)
        for (i in 0 until tw * th) for (ch in 0 until 3) out[i * 3 + ch] = px[ch][i].toByte()
        return Thumb(tw, th, out)
    }
}
