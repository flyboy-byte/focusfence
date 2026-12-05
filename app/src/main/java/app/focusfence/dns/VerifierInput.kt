package app.focusfence.dns

/**
 * How a picture is prepared for the second model, from its published config: the shorter side to 384 with a centre
 * crop, then (v / 255 - 0.5) / 0.5, resized bicubically as the reference does (Pillow's filter, which Android has no
 * equivalent of). Fixed before evaluating it, because the preparation changes its answers.
 */
object VerifierInput {
    const val SIZE = 384

    /** The centred square of a [width] x [height] picture. */
    fun centerSquare(width: Int, height: Int): ImageRegions.Box {
        val side = minOf(width, height)
        val left = (width - side) / 2
        val top = (height - side) / 2
        return ImageRegions.Box(left, top, left + side, top + side)
    }

    fun normalize(channel: Int): Float = (channel / 255f - 0.5f) / 0.5f

    /** Marqo emits two logits, NSFW first. Compare their normalized probability to the policy threshold. */
    fun probability(nsfw: Float, normal: Float): Double? {
        if (!nsfw.isFinite() || !normal.isFinite()) return null
        return 1.0 / (1.0 + kotlin.math.exp(normal.toDouble() - nsfw.toDouble()))
    }

    /** Crop decisions need the whole-screen score only for debug comparison. */
    fun needsWholeScore(bodySource: String?, debug: Boolean): Boolean = bodySource == "whole" || debug

    /** Pick the probability for the same input as the body finding. */
    fun decidingScore(bodySource: String?, whole: Double?, crop: Double?): Double? = when {
        bodySource == "whole" -> whole
        bodySource == null -> null
        else -> crop
    }

    /**
     * [pixels] (ARGB, [side] square) resized to [SIZE] square with Pillow's antialiased bicubic filter (a = -0.5),
     * one pass across and one down. Returns ARGB.
     */
    fun resize(pixels: IntArray, side: Int, size: Int = SIZE): IntArray {
        if (side == size) return pixels.copyOf()
        val scale = side.toDouble() / size
        val stretch = maxOf(scale, 1.0)
        val starts = IntArray(size)
        val weights = Array(size) { i ->
            val center = (i + 0.5) * scale
            val from = maxOf(0, (center - 2 * stretch + 0.5).toInt())
            val to = minOf(side, (center + 2 * stretch + 0.5).toInt())
            starts[i] = from
            val w = DoubleArray(to - from) { cubic((it + from - center + 0.5) / stretch) }
            val sum = w.sum()
            DoubleArray(w.size) { w[it] / sum }
        }
        fun mix(at: Int, from: Int, w: DoubleArray, source: IntArray, step: Int): Int {
            var r = 0.0
            var g = 0.0
            var b = 0.0
            for (k in w.indices) {
                val p = source[at + (from + k) * step]
                r += ((p shr 16) and 0xFF) * w[k]
                g += ((p shr 8) and 0xFF) * w[k]
                b += (p and 0xFF) * w[k]
            }
            fun byte(x: Double) = Math.round(x).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
        }
        val across = IntArray(size * side)
        for (y in 0 until side) for (x in 0 until size) across[y * size + x] = mix(y * side, starts[x], weights[x], pixels, 1)
        return IntArray(size * size) { mix(it % size, starts[it / size], weights[it / size], across, size) }
    }

    private fun cubic(x: Double): Double {
        val a = -0.5
        val d = Math.abs(x)
        return when {
            d < 1 -> ((a + 2) * d - (a + 3)) * d * d + 1
            d < 2 -> (((d - 5) * d + 8) * d - 4) * a
            else -> 0.0
        }
    }
}
