package app.ballistic.probe

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.system.Os
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Misst, wie schnell die Ballerkennung (WASB) auf Prozessor, Grafikchip und KI-Chip (NPU) läuft
 * und ob dabei dasselbe herauskommt. Modelle liegen nicht in der App, sondern kommen aus einer
 * ZIP-Datei (python/tools/prototyp/handy_paket.py), die man einmal auswählt.
 */
class ModelBench(private val ctx: Context, private val log: (String) -> Unit) {

    private enum class Chip { CPU, XNNPACK, NPU, GPU }

    private class Variant(val title: String, val file: String, val chip: Chip)

    private val variants = listOf(
        Variant("Prozessor, 4 Kerne", FP32, Chip.CPU),
        Variant("Prozessor, 4 Kerne (XNNPACK)", FP32, Chip.XNNPACK),
        Variant("Prozessor, 4 Kerne, INT8", INT8, Chip.CPU),
        Variant("KI-Chip (NPU), FP16", FP32, Chip.NPU),
        Variant("KI-Chip (NPU), INT8", INT8, Chip.NPU),
        Variant("Grafikchip (GPU)", FP32, Chip.GPU),
    )

    private val dir = File(ctx.filesDir, "ki-test").apply { mkdirs() }
    private val prefs = ctx.getSharedPreferences("ki-test", Context.MODE_PRIVATE)

    fun hasModels() = NAMES.all { File(dir, it).length() > 0 }

    /** Nur die drei bekannten Dateien übernehmen, alles andere im ZIP ignorieren. */
    fun import(uri: Uri) {
        val fresh = mutableMapOf<String, File>()
        ctx.contentResolver.openInputStream(uri).use { raw ->
            ZipInputStream(requireNotNull(raw) { "Datei nicht lesbar" }).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name !in NAMES) continue
                    val tmp = File(dir, e.name + ".neu")
                    tmp.outputStream().use { zip.copyTo(it) }
                    fresh[e.name] = tmp
                }
            }
        }
        val missing = NAMES - fresh.keys
        if (missing.isNotEmpty()) {
            fresh.values.forEach { it.delete() }
            error("Das ist nicht die richtige ZIP-Datei, es fehlt: ${missing.joinToString()}")
        }
        fresh.forEach { (name, tmp) -> check(tmp.renameTo(File(dir, name))) { "Speichern fehlgeschlagen" } }
        log("Modelle übernommen.")
    }

    fun run() {
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        log("\n=== KI-Geschwindigkeitstest ===")
        log("${Build.MANUFACTURER} ${Build.MODEL}, $soc, Android ${Build.VERSION.RELEASE}")
        log("Ein Punkt von 8 s bei 120 fps = $WINDOWS Durchläufe (jedes 2. Bild: ${WINDOWS / 2}).")
        log("Dauert ein paar Minuten. Bitte die App im Vordergrund lassen.\n")
        // Hier suchen Qualcomms Bibliotheken den Teil, der auf der NPU selbst läuft.
        Os.setenv("ADSP_LIBRARY_PATH", ctx.applicationInfo.nativeLibraryDir, true)

        val env = OrtEnvironment.getEnvironment()
        val inputs = loadInputs()
        val crashed = prefs.getString(RUNNING, null)
        var reference: List<FloatArray>? = null
        for (v in variants) {
            log("▶ ${v.title}")
            if (v.title == crashed) {
                log("  übersprungen: Die App ist hier beim letzten Mal abgestürzt.\n")
                continue
            }
            // Ein Absturz im Treiber beendet die ganze App; so wissen wir beim nächsten Start, wo.
            prefs.edit().putString(RUNNING, v.title).commit()
            try {
                val out = measure(env, v, inputs, reference)
                if (reference == null) reference = out
            } catch (t: Throwable) {
                log("  geht nicht: ${t.message?.take(400) ?: t}\n")
            }
            prefs.edit().remove(RUNNING).commit()
            Thread.sleep(3000) // kurz abkühlen, damit die Varianten vergleichbar bleiben
        }
        log("✓ Fertig. Bitte \"Bericht teilen\" und den Text zurückschicken.")
    }

    private fun measure(
        env: OrtEnvironment,
        v: Variant,
        inputs: List<FloatBuffer>,
        reference: List<FloatArray>?,
    ): List<FloatArray> {
        val t0 = SystemClock.elapsedRealtime()
        var note = ""
        val session = if (v.chip == Chip.NPU || v.chip == Chip.GPU) {
            try {
                open(env, v, strict = true)
            } catch (t: Throwable) {
                note = "\n  Achtung: läuft nur teilweise dort, der Rest auf dem Prozessor (${t.message?.take(200)})"
                open(env, v, strict = false)
            }
        } else {
            open(env, v, strict = false)
        }
        val loadMs = SystemClock.elapsedRealtime() - t0

        session.use { s ->
            val tensors = inputs.map { OnnxTensor.createTensor(env, it, longArrayOf(1, 9, H.toLong(), W.toLong())) }
            try {
                val outputs = tensors.map { t -> s.run(mapOf("input" to t)).use { heat(it) } } // zugleich Aufwärmen
                val ms = ArrayList<Double>()
                val start = SystemClock.elapsedRealtime()
                while (ms.size < WINDOWS && SystemClock.elapsedRealtime() - start < MAX_MS) {
                    val a = SystemClock.elapsedRealtimeNanos()
                    s.run(mapOf("input" to tensors[ms.size % tensors.size])).close()
                    ms += (SystemClock.elapsedRealtimeNanos() - a) / 1e6
                }
                val mean = ms.average()
                val sorted = ms.sorted()
                val full = mean * WINDOWS / 1000
                log(
                    "  %.1f ms je Durchlauf (Median %.1f, langsamste 10 %% ab %.1f), Laden %.1f s".format(
                        mean, sorted[sorted.size / 2], sorted[sorted.size * 9 / 10], loadMs / 1000.0,
                    ) + note,
                )
                log("  Anfang → Ende: %.1f → %.1f ms (%d Durchläufe)".format(ms.take(20).average(), ms.takeLast(20).average(), ms.size))
                log("  Ein Punkt: %.1f s, mit jedem 2. Bild %.1f s".format(full, full / 2))
                if (reference != null) log("  " + compare(reference, outputs))
                log("  Wärmestufe: ${thermal()}\n")
                return outputs
            } finally {
                tensors.forEach { it.close() }
            }
        }
    }

    private fun open(env: OrtEnvironment, v: Variant, strict: Boolean): OrtSession {
        OrtSession.SessionOptions().use { o ->
            when (v.chip) {
                Chip.CPU -> o.setIntraOpNumThreads(4)
                Chip.XNNPACK -> {
                    o.setIntraOpNumThreads(1)
                    o.addXnnpack(mapOf("intra_op_num_threads" to "4"))
                }
                Chip.NPU -> o.addQnn(NPU_OPTIONEN)
                Chip.GPU -> o.addQnn(mapOf("backend_path" to "libQnnGpu.so"))
            }
            // Sonst rechnet stillschweigend der Prozessor, wenn der Chip etwas nicht kann.
            if (strict) o.addConfigEntry("session.disable_cpu_ep_fallback", "1")
            return env.createSession(File(dir, v.file).path, o)
        }
    }

    private fun heat(r: OrtSession.Result): FloatArray {
        val b = (r.get(0) as OnnxTensor).floatBuffer
        return FloatArray(b.remaining()).also { b.get(it) }
    }

    /** Ballposition (hellster Punkt je Bild) gegen den Prozessor in voller Genauigkeit. */
    private fun compare(ref: List<FloatArray>, out: List<FloatArray>): String {
        var balls = 0
        var same = 0
        var worst = 0f
        for ((a, b) in ref.zip(out)) for (k in 0 until 3) {
            val i = peak(a, k)
            if (a[i] < 0.5f) continue
            val j = peak(b, k)
            balls++
            val d = hypot((i % W - j % W).toDouble(), ((i / W) % H - (j / W) % H).toDouble())
            if (b[j] > 0.5f && d < 2) same++
            worst = max(worst, abs(a[i] - b[j]))
        }
        return "Gleicher Ball gefunden: %d von %d (Sicherheit weicht höchstens %.2f ab)".format(same, balls, worst)
    }

    private fun peak(h: FloatArray, map: Int): Int {
        var best = map * W * H
        for (i in best until best + W * H) if (h[i] > h[best]) best = i
        return best
    }

    private fun loadInputs(): List<FloatBuffer> {
        val raw = File(dir, IMAGES).readBytes()
        val size = 9 * W * H
        check(raw.isNotEmpty() && raw.size % size == 0) { "testbilder.bin ist beschädigt" }
        return List(raw.size / size) { n ->
            val f = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (img in 0 until 3) for (c in 0 until 3) for (p in 0 until W * H) {
                val byte = raw[n * size + (img * W * H + p) * 3 + c].toInt() and 0xff
                f.put((byte / 255f - MEAN[c]) / STD[c])
            }
            f.rewind()
            f
        }
    }

    private fun thermal(): String {
        val pm = ctx.getSystemService(PowerManager::class.java)
        return when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "kühl"
            PowerManager.THERMAL_STATUS_LIGHT -> "leicht warm"
            PowerManager.THERMAL_STATUS_MODERATE -> "warm"
            else -> "heiß, wird gedrosselt"
        }
    }

    companion object {
        /** Einstellungen für Qualcomms KI-Chip, auch für die Videoauswertung (Modell.kt). */
        val NPU_OPTIONEN = mapOf(
            "backend_path" to "libQnnHtp.so",
            "htp_performance_mode" to "burst",
            "htp_graph_finalization_optimization_mode" to "3",
            "enable_htp_fp16_precision" to "1",
            "offload_graph_io_quantization" to "0",
        )
        private const val W = 512
        private const val H = 288
        private const val WINDOWS = 315
        private const val MAX_MS = 30_000L
        private const val FP32 = "wasb_fp32.onnx"
        private const val INT8 = "wasb_int8.onnx"
        private const val IMAGES = "testbilder.bin"
        private const val RUNNING = "laeuft"
        private val NAMES = setOf(FP32, INT8, IMAGES)
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    }
}
