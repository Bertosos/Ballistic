package app.ballistic.probe

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import app.ballistic.kern.Mensch
import app.ballistic.kern.Personen
import app.ballistic.kern.Streifen
import app.ballistic.kern.YuvBild
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Findet alle Menschen im Streifen an der hinteren Grundlinie: YOLOX-nano auf dem Prozessor. Auch dieses Netz lädt app/build.gradle.kts beim Bauen in die App. */
class Personenfinder(ctx: Context) : Closeable {
    private val env = OrtEnvironment.getEnvironment()
    private val netz = OrtSession.SessionOptions().use { o -> o.setIntraOpNumThreads(4); env.createSession(ctx.assets.open(DATEI).use { it.readBytes() }, o) }
    private val ein = ByteBuffer.allocateDirect(4 * 3 * Personen.KANTE * Personen.KANTE).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val tensor = OnnxTensor.createTensor(env, ein, longArrayOf(1, 3, Personen.KANTE.toLong(), Personen.KANTE.toLong()))
    private val eingang = mapOf(netz.inputNames.first() to tensor)
    var ausschnittNs = 0L; private set
    var netzNs = 0L; private set
    var laeufe = 0; private set

    fun leute(b: YuvBild, s: Streifen): List<Mensch> = s.leute(s.kacheln().flatMap { k ->
        val t0 = System.nanoTime()
        Personen.ausschnitt(b, k, ein)
        val t1 = System.nanoTime()
        netz.run(eingang).use { aus -> Personen.lies((aus.get(0) as OnnxTensor).floatBuffer, k) }
            .also { ausschnittNs += t1 - t0; netzNs += System.nanoTime() - t1; laeufe++ }
    })

    override fun close() { tensor.close(); netz.close() }

    private companion object { const val DATEI = "personen.onnx" }
}
