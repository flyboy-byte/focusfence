package app.focusfence.monitor

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.focusfence.dns.VerifierInput
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * A second opinion on candidates, **recorded only** (plan 21, 6d): its score goes into the shot record and changes
 * nothing about flags, holds or what partners get. It may only ever do more after the gate in docs/models.md.
 *
 * The model (Marqo nsfw-image-detection-384, Apache-2.0; `tools/convert_marqo_model.py`) is in debug builds only until
 * its phone cost is measured. Without it every call returns null.
 */
object Verifier {
    private const val TAG = "FocusFenceVerifier"
    private const val ASSET = "classifier/marqo_384_f16.tflite"
    private const val SIZE = VerifierInput.SIZE

    private var interpreter: Interpreter? = null
    private var missing = false
    private val input by lazy { ByteBuffer.allocateDirect(4 * SIZE * SIZE * 3).order(ByteOrder.nativeOrder()) }
    private val pixels by lazy { IntArray(SIZE * SIZE) }
    private val output = Array(1) { FloatArray(2) }

    /** The NSFW score of [bitmap], or null when there is no model or it fails. Call from the capture thread. */
    @Synchronized
    fun score(context: Context, bitmap: Bitmap): Double? {
        val model = interpreter ?: load(context) ?: return null
        return try {
            val cpu0 = android.os.Debug.threadCpuTimeNanos()
            val c = VerifierInput.centerSquare(bitmap.width, bitmap.height)
            val square = Bitmap.createBitmap(bitmap, c.left, c.top, c.width, c.height)
            val scaled = Bitmap.createScaledBitmap(square, SIZE, SIZE, true)
            scaled.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
            if (scaled !== square) scaled.recycle()
            if (square !== bitmap) square.recycle()
            input.clear()
            for (p in pixels) {
                input.putFloat(VerifierInput.normalize((p shr 16) and 0xFF))
                input.putFloat(VerifierInput.normalize((p shr 8) and 0xFF))
                input.putFloat(VerifierInput.normalize(p and 0xFF))
            }
            input.rewind()
            model.run(input, output)
            Monitor.perf.count("ver_runs")
            Monitor.perf.count("ver_cpu_us", (android.os.Debug.threadCpuTimeNanos() - cpu0) / 1000)
            output[0][0].toDouble()
        } catch (e: Throwable) {
            Log.w(TAG, "verifier failed", e)
            Monitor.perf.count("ver_fail")
            null
        }
    }

    private fun load(context: Context): Interpreter? {
        if (missing) return null
        return try {
            context.assets.openFd(ASSET).use { fd ->
                FileInputStream(fd.fileDescriptor).use { stream ->
                    Interpreter(stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength))
                }
            }.also { interpreter = it }
        } catch (e: Throwable) {
            missing = true
            null
        }
    }
}
