package app.focusfence

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * The three screen-check models must score the same after a change of image runtime. Inputs are generated numbers, not
 * pictures. Each output is boiled down to its sum, largest value and the place of the largest; the golden values were
 * recorded on the previous runtime on CI's emulator.
 */
@RunWith(AndroidJUnit4::class)
class ModelParityTest {

    /** TensorFlow Lite 2.14.0, CI's x86_64 emulator, 2026-12-07. */
    private val golden: Map<String, DoubleArray> = mapOf(
        "nsfw_mobilenet_v2_f16:0" to doubleArrayOf(0.9999999199062586, 0.4861314296722412, 2.0),
        "nsfw_mobilenet_v2_f16:1" to doubleArrayOf(1.0000000102445483, 0.946609377861023, 2.0),
        "nudenet_320n_f16:0" to doubleArrayOf(958878.5906783927, 316.8604736328125, 3673.0),
        "nudenet_320n_f16:1" to doubleArrayOf(1063370.5851055777, 319.7489013671875, 6234.0),
        "marqo_384_f16:0" to doubleArrayOf(2.4400777220726013, 2.1211273670196533, 1.0),
        "marqo_384_f16:1" to doubleArrayOf(1.7337796837091446, 1.913203477859497, 1.0),
    )

    @Test
    fun modelsScoreAsRecorded() {
        val got = linkedMapOf<String, DoubleArray>()
        for (model in listOf("nsfw_mobilenet_v2_f16", "nudenet_320n_f16", "marqo_384_f16")) {
            val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
            val mapped = assets.openFd("classifier/$model.tflite").use { fd ->
                fd.createInputStream().channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
            Interpreter(mapped).use { interpreter ->
                val inBytes = interpreter.getInputTensor(0).numBytes()
                val outBytes = interpreter.getOutputTensor(0).numBytes()
                for (pattern in 0..1) {
                    val input = ByteBuffer.allocateDirect(inBytes).order(ByteOrder.nativeOrder())
                    for (i in 0 until inBytes / 4) input.putFloat(if (pattern == 0) (i % 256) / 255f else ((i * 7919) % 1000) / 1000f)
                    input.rewind()
                    val output = ByteBuffer.allocateDirect(outBytes).order(ByteOrder.nativeOrder())
                    interpreter.run(input, output)
                    output.rewind()
                    val values = FloatArray(outBytes / 4).also { output.asFloatBuffer().get(it) }
                    var at = 0
                    for (i in values.indices) if (values[i] > values[at]) at = i
                    got["$model:$pattern"] = doubleArrayOf(values.sumOf { it.toDouble() }, values[at].toDouble(), at.toDouble())
                }
            }
        }
        val record = got.entries.joinToString("; ") { "${it.key}=${it.value.joinToString(",")}" }
        if (golden.isEmpty()) fail("PARITY-RECORD $record")
        for ((key, want) in golden) {
            val have = got.getValue(key)
            for (i in want.indices) assertEquals("$key[$i] in $record", want[i], have[i], maxOf(1e-3, Math.abs(want[i]) * 1e-3))
        }
    }
}
