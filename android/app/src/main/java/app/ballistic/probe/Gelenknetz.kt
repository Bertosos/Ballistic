package app.ballistic.probe

import android.content.Context
import app.ballistic.kern.Koerper
import app.ballistic.kern.Kasten
import app.ballistic.kern.YuvBild
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Findet die Körperpunkte eines Spielers in seinem Kasten: das Gelenknetz aus MediaPipe Pose Landmarker „full“ auf dem
 * Prozessor. Es liegt nicht im Repo, app/build.gradle.kts lädt es beim Bauen in die App.
 */
class Gelenknetz(ctx: Context) : Closeable {
    private val netz = ctx.assets.openFd(DATEI).use { f ->
        FileInputStream(f.fileDescriptor).use { Interpreter(it.channel.map(FileChannel.MapMode.READ_ONLY, f.startOffset, f.declaredLength), Interpreter.Options().setNumThreads(4)) }
    }
    private val ein = ByteBuffer.allocateDirect(4 * 3 * Koerper.KANTE * Koerper.KANTE).order(ByteOrder.nativeOrder())
    private val punkte = Array(1) { FloatArray(Koerper.WERTE) }
    private val mensch = Array(1) { FloatArray(1) }
    // Die übrigen Ausgaben (Umriss, Wärmebilder, Punkte in Metern) holt niemand ab
    private val aus = mapOf<Int, Any>(netz.getOutputIndex("Identity") to punkte, netz.getOutputIndex("Identity_1") to mensch)
    var ausschnittNs = 0L; private set
    var netzNs = 0L; private set
    var laeufe = 0; private set

    /** Körperpunkte im Quadrat um den Kasten, siehe [Koerper.drehung]; null: kein Mensch zu erkennen. Gilt bis zum nächsten Aufruf. */
    fun punkte(b: YuvBild, k: Kasten): FloatArray? {
        val t0 = System.nanoTime()
        Koerper.ausschnitt(b, k, ein.asFloatBuffer())
        val t1 = System.nanoTime()
        ein.rewind()
        netz.runForMultipleInputsOutputs(arrayOf(ein), aus)
        ausschnittNs += t1 - t0; netzNs += System.nanoTime() - t1; laeufe++
        return if (mensch[0][0] < 0.5f) null else punkte[0]
    }

    override fun close() = netz.close()

    private companion object { const val DATEI = "gelenke.tflite" }
}
