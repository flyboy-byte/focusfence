package app.focusfence.dns

/**
 * How a picture is prepared for the second model, from its published config: the shorter side to 384 with a centre
 * crop, then (v / 255 - 0.5) / 0.5. Fixed before evaluating it, because the preparation changes its answers. (The
 * published resize is bicubic; Android's is bilinear.)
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
}
