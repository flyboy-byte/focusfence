package app.focusfence.monitor

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import app.focusfence.data.CaptureStats
import app.focusfence.dns.VerifierInput
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * A second opinion on candidates (plan 21): when it scores a finding under [app.focusfence.dns.Incident.VERIFY] the
 * finding goes to quiet review instead of an alert. It runs only on candidates (a few a day), not on every capture.
 * Model: Marqo nsfw-image-detection-384, Apache-2.0, built by `tools/convert_marqo_model.py`. If it can't load, every
 * call returns null and the finding stays in quiet review.
 */
object Verifier {
    private const val TAG = "FocusFenceVerifier"
    private const val ASSET = "classifier/marqo_384_f16.tflite"
    private const val SIZE = VerifierInput.SIZE

    private var interpreter: Interpreter? = null
    private var missing = false
    private val input by lazy { ByteBuffer.allocateDirect(4 * SIZE * SIZE * 3).order(ByteOrder.nativeOrder()) }
    private val output = Array(1) { FloatArray(2) }

    /** The NSFW score of [bitmap], or null when there is no model or it fails. Call from the capture thread. */
    @Synchronized
    fun score(context: Context, bitmap: Bitmap): Double? {
        val model = interpreter ?: load(context) ?: return null
        return try {
            val cpu0 = android.os.Debug.threadCpuTimeNanos()
            val c = VerifierInput.centerSquare(bitmap.width, bitmap.height)
            val square = Bitmap.createBitmap(bitmap, c.left, c.top, c.width, c.height)
            val source = IntArray(c.width * c.height)
            square.getPixels(source, 0, c.width, 0, 0, c.width, c.height)
            if (square !== bitmap) square.recycle()
            val pixels = VerifierInput.resize(source, c.width)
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
            VerifierInput.probability(output[0][0], output[0][1]).also {
                if (it == null) Monitor.perf.count("ver_fail")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "verifier failed", e)
            Monitor.perf.count("ver_fail")
            null
        }
    }

    private var checked = false

    /**
     * Once per process: can the model load at all? Without this a broken one is only found when the first candidate
     * needs it. A model already in use is left alone; one loaded just for this is closed again.
     */
    @Synchronized
    fun check(context: Context) {
        if (checked) return
        checked = true
        if (interpreter != null) return
        val model = load(context) ?: return
        model.close()
        interpreter = null
    }

    private fun load(context: Context): Interpreter? {
        if (missing) return null
        return try {
            context.assets.openFd(ASSET).use { fd ->
                FileInputStream(fd.fileDescriptor).use { stream ->
                    Interpreter(stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength))
                }
            }.also {
                interpreter = it
                CaptureStats.setVerifierFailed(context, false)
            }
        } catch (e: Throwable) {
            Monitor.perf.count("ver_load_fail")
            CaptureStats.setVerifierFailed(context, true)
            missing = true
            null
        }
    }
}
