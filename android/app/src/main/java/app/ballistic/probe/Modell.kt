package app.ballistic.probe

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import android.os.Build
import android.system.Os
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Ballnetz
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream

/**
 * Ballerkennung WASB. Die Modelle (python/tools/prototyp/handy_paket.py) liegen nicht in der App, sondern kommen aus
 * einer ZIP-Datei. Sie rechnen mit Bytes statt Kommazahlen, damit sie ganz auf dem KI-Chip laufen. Fassungen mit
 * Kommazahlen dort nicht versuchen: Das S23 stürzt dabei im Treiber ab.
 */
class Modell private constructor(private val sitzung: OrtSession, val chip: String, val schnell: Boolean, val hinweis: String) : Ballnetz, Closeable {
    private val env = OrtEnvironment.getEnvironment()
    private val ein = ByteBuffer.allocateDirect(9 * N).order(ByteOrder.nativeOrder())
    private val aus = ByteArray(3 * N)
    private val tensor = OnnxTensor.createTensor(env, ein, longArrayOf(1, 9, Auswerter.H.toLong(), Auswerter.B.toLong()), OnnxJavaType.UINT8)

    /** Das Ergebnis gilt nur bis zum nächsten Aufruf. */
    override fun rechne(eingabe: ByteArray): ByteArray {
        ein.rewind()
        ein.put(eingabe)
        ein.rewind()
        sitzung.run(mapOf("input" to tensor)).use { (it.get(0) as OnnxTensor).byteBuffer.get(aus) }
        return aus
    }

    override fun close() {
        tensor.close()
        sitzung.close()
    }

    enum class Art(val titel: String, val datei: String, val npu: Boolean, val ganz: Boolean) {
        NPU16("KI-Chip, 16 Bit", U16, true, true),
        NPU8("KI-Chip, 8 Bit", U8, true, true),
        NPU8_TEIL("KI-Chip, 8 Bit, teilweise", U8, true, false), // was der Chip nicht kann, rechnet der Prozessor
        CPU("Prozessor", U8, false, false),
    }

    companion object {
        private const val N = Auswerter.B * Auswerter.H
        private const val U16 = "wasb_u16.onnx"
        private const val U8 = "wasb_u8.onnx"
        const val BILDER = "testbilder.bin"
        const val BAELLE = "testbaelle.csv"
        const val ZIP = "ballistic-modell-2.zip"
        private val NAMEN = setOf(U16, U8, BILDER, BAELLE)
        private const val LANGSAM_MS = 150.0

        fun ordner(ctx: Context) = File(ctx.filesDir, "ki-test").apply { mkdirs() }
        fun vorhanden(ctx: Context) = NAMEN.all { File(ordner(ctx), it).length() > 0 }

        /** Nur die bekannten Dateien übernehmen, alles andere im ZIP ignorieren. */
        fun importiere(ctx: Context, uri: Uri) {
            val dir = ordner(ctx)
            val neu = mutableMapOf<String, File>()
            ctx.contentResolver.openInputStream(uri).use { roh ->
                ZipInputStream(requireNotNull(roh) { "Datei nicht lesbar" }).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.name !in NAMEN) continue
                        val f = File(dir, e.name + ".neu")
                        f.outputStream().use { zip.copyTo(it) }
                        neu[e.name] = f
                    }
                }
            }
            if (neu.keys != NAMEN) {
                neu.values.forEach { it.delete() }
                error("Das ist nicht die richtige Datei. Bitte $ZIP auswählen.")
            }
            dir.listFiles().orEmpty().filter { it !in neu.values }.forEach { it.delete() } // Modelle früherer Versionen
            neu.forEach { (name, f) -> check(f.renameTo(File(dir, name))) { "Speichern fehlgeschlagen" } }
        }

        /** Die schnellste Art, die auf diesem Gerät läuft. */
        fun lade(ctx: Context): Modell {
            val gruende = ArrayList<String>()
            for (a in Art.entries) {
                try {
                    val m = oeffne(ctx, a, gruende.joinToString("\n"))
                    if (!a.npu) return m
                    // Stillschweigend auf dem Prozessor gelandet? Dann lieber gleich richtig dort.
                    val ms = runCatching { m.dauer() }.getOrElse { m.close(); throw it }
                    if (ms < LANGSAM_MS) return m
                    m.close()
                    gruende += "${a.titel}: zu langsam (%.0f ms)".format(ms)
                } catch (t: Throwable) {
                    if (!a.npu) throw t
                    gruende += "${a.titel}: ${t.message?.take(200) ?: t}"
                }
            }
            error("unerreichbar")
        }

        /**
         * Eine bestimmte Art öffnen. Ein Fehler im Treiber beendet die ganze App; deshalb steht vorher ein Merker im
         * Speicher. Nach einem Absturz versucht dieselbe App-Version die Art nicht noch einmal.
         */
        fun oeffne(ctx: Context, a: Art, hinweis: String = ""): Modell {
            val env = OrtEnvironment.getEnvironment()
            val datei = File(ordner(ctx), a.datei)
            if (!a.npu) return Modell(OrtSession.SessionOptions().use { it.setIntraOpNumThreads(4); env.createSession(datei.path, it) }, a.titel, false, hinweis)

            val prefs = ctx.getSharedPreferences("modell", Context.MODE_PRIVATE)
            val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
            val merker = "versuch_${a.name}_$version"
            val letzter = prefs.getLong(merker, 0)
            check(letzter == 0L || !abgestuerztSeit(ctx, letzter)) { "die App ist dabei abgestürzt" }
            prefs.edit().putLong(merker, System.currentTimeMillis()).commit()
            try {
                // Hier suchen Qualcomms Bibliotheken den Teil, der auf dem Chip selbst läuft.
                Os.setenv("ADSP_LIBRARY_PATH", ctx.applicationInfo.nativeLibraryDir, true)
                val m = Modell(npuSitzung(env, datei, a, version), a.titel, true, hinweis)
                runCatching { m.rechne(ByteArray(9 * N)) }.onFailure { m.close(); throw it }
                return m
            } finally {
                prefs.edit().remove(merker).commit()
            }
        }

        /** Unterscheidet einen Absturz davon, dass jemand die App beim Laden einfach geschlossen hat. */
        private fun abgestuerztSeit(ctx: Context, zeit: Long): Boolean {
            if (Build.VERSION.SDK_INT < 30) return true
            val art = setOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_SIGNALED)
            return ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 0).any { it.timestamp >= zeit && it.reason in art }
        }

        /** Das Übersetzen für den Chip dauert rund 20 s, deshalb das Ergebnis aufheben. Es gilt nur für genau dieses System. */
        private fun npuSitzung(env: OrtEnvironment, datei: File, a: Art, version: Long): OrtSession {
            fun optionen() = OrtSession.SessionOptions().apply {
                addQnn(NPU_OPTIONEN)
                if (a.ganz) addConfigEntry("session.disable_cpu_ep_fallback", "1")
            }
            if (!a.ganz) return optionen().use { env.createSession(datei.path, it) }
            val kennung = Integer.toHexString("$version ${datei.length()} ${datei.lastModified()} ${Build.FINGERPRINT}".hashCode())
            val fertig = File(datei.parentFile, "fertig_${a.name}_$kennung.onnx")
            if (fertig.length() > 0) {
                runCatching { optionen().use { env.createSession(fertig.path, it) } }.onSuccess { return it }
                fertig.delete()
            }
            datei.parentFile!!.listFiles { f -> f.name.startsWith("fertig_${a.name}_") }.orEmpty().forEach { it.delete() }
            val halb = File(datei.parentFile, "fertig_${a.name}_halb.onnx")
            val s = optionen().use {
                it.addConfigEntry("ep.context_enable", "1")
                it.addConfigEntry("ep.context_embed_mode", "1")
                it.addConfigEntry("ep.context_file_path", halb.path)
                env.createSession(datei.path, it)
            }
            if (halb.length() > 0) halb.renameTo(fertig)
            return s
        }

        private val NPU_OPTIONEN = mapOf(
            "backend_path" to "libQnnHtp.so",
            "htp_performance_mode" to "burst",
            "htp_graph_finalization_optimization_mode" to "3",
        )
    }

    /** Mittlere Dauer eines Durchlaufs in ms. */
    private fun dauer(): Double {
        val leer = ByteArray(9 * N)
        val t = System.nanoTime()
        repeat(3) { rechne(leer) }
        return (System.nanoTime() - t) / 3e6
    }
}
