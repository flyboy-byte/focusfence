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

    private val golden: Map<String, DoubleArray> = emptyMap()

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
