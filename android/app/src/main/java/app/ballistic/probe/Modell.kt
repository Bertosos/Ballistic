package app.ballistic.probe

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.system.Os
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Ballnetz
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Ballerkennung WASB für die Auswertung: KI-Chip, wenn er das ganze Modell kann, sonst Prozessor. */
class Modell(ctx: Context) : Ballnetz, Closeable {
    private val env = OrtEnvironment.getEnvironment()
    private val sitzung: OrtSession
    val chip: String

    private val ein = ByteBuffer.allocateDirect(4 * 9 * N).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val aus = FloatArray(3 * N)
    private val tensor = OnnxTensor.createTensor(env, ein, longArrayOf(1, 9, Auswerter.H.toLong(), Auswerter.B.toLong()))

    init {
        val datei = datei(ctx).path
        val prefs = ctx.getSharedPreferences("modell", Context.MODE_PRIVATE)
        var npu: OrtSession? = null
        // Ein Absturz im Treiber beendet die ganze App; beim nächsten Mal dann gleich den Prozessor nehmen.
        if (!prefs.getBoolean(NPU_ABSTURZ, false)) {
            prefs.edit().putBoolean(NPU_ABSTURZ, true).commit()
            npu = runCatching {
                Os.setenv("ADSP_LIBRARY_PATH", ctx.applicationInfo.nativeLibraryDir, true)
                OrtSession.SessionOptions().use { o ->
                    o.addQnn(ModelBench.NPU_OPTIONEN)
                    o.addConfigEntry("session.disable_cpu_ep_fallback", "1")
                    env.createSession(datei, o).also { probe(it) }
                }
            }.getOrNull()
            prefs.edit().putBoolean(NPU_ABSTURZ, false).commit()
        }
        chip = if (npu != null) "KI-Chip" else "Prozessor"
        sitzung = npu ?: OrtSession.SessionOptions().use { o ->
            o.setIntraOpNumThreads(4)
            env.createSession(datei, o)
        }
    }

    private fun probe(s: OrtSession) = s.run(mapOf("input" to tensor)).close()

    override fun rechne(eingabe: FloatArray): FloatArray {
        ein.rewind()
        ein.put(eingabe)
        ein.rewind()
        sitzung.run(mapOf("input" to tensor)).use { (it.get(0) as OnnxTensor).floatBuffer.get(aus) }
        return aus
    }

    override fun close() {
        tensor.close()
        sitzung.close()
    }

    companion object {
        private const val N = Auswerter.B * Auswerter.H
        private const val NPU_ABSTURZ = "npu_absturz"
        private fun datei(ctx: Context) = File(ctx.filesDir, "ki-test/wasb_fp32.onnx")
        fun vorhanden(ctx: Context) = datei(ctx).length() > 0
    }
}
