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
import android.util.Log
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Ballnetz
import app.ballistic.kern.Netzdatei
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
class Modell private constructor(
    private val sitzung: OrtSession, val chip: String, val schnell: Boolean, val hinweis: String,
    /** Bildgröße */ val breite: Int, val hoehe: Int, /** dasselbe Modell für eine andere Größe */ private val andere: (Int, Int) -> Modell,
) : Ballnetz, Closeable {
    private val env = OrtEnvironment.getEnvironment()
    private val ein = ByteBuffer.allocateDirect(9 * breite * hoehe).order(ByteOrder.nativeOrder())
    private val aus = ByteArray(3 * breite * hoehe)
    private val tensor = OnnxTensor.createTensor(env, ein, longArrayOf(1, 9, hoehe.toLong(), breite.toLong()), OnnxJavaType.UINT8)
    private val geschwister = HashMap<Pair<Int, Int>, Modell?>()

    /** Geht es nicht, rechnet der Auswerter eben das ganze Bild. */
    override fun fuer(breite: Int, hoehe: Int): Ballnetz? = geschwister.getOrPut(breite to hoehe) {
        runCatching { andere(breite, hoehe) }.onFailure { Log.w("Modell", "$breite x $hoehe geht nicht", it) }.getOrNull()
    }

    /** Das Ergebnis gilt nur bis zum nächsten Aufruf. */
    override fun rechne(eingabe: ByteArray): ByteArray {
        ein.rewind()
        ein.put(eingabe)
        ein.rewind()
        sitzung.run(mapOf("input" to tensor)).use { (it.get(0) as OnnxTensor).byteBuffer.get(aus) }
        return aus
    }

    override fun close() {
        geschwister.values.forEach { it?.close() }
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
        private const val U16 = "wasb_u16.onnx"
        private const val U8 = "wasb_u8.onnx"
        const val BILDER = "testbilder.bin"
        const val BAELLE = "testbaelle.csv"
        const val ZIP = "ballistic-modell-2.zip"
        val NAMEN = setOf(U16, U8, BILDER, BAELLE)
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
         * Speicher. Nach einem Absturz versucht dieselbe App-Version die Art nicht noch einmal. zusatz: weitere Einstellungen für den Chip.
         * merken: Der KI-Test führt selbst Buch. Stürzt er ab, etwa mit zwei Sitzungen zugleich, soll das die Auswertung nicht umstellen.
         */
        fun oeffne(ctx: Context, a: Art, hinweis: String = "", breite: Int = Auswerter.B, hoehe: Int = Auswerter.H, zusatz: Map<String, String> = emptyMap(), merken: Boolean = true): Modell {
            val env = OrtEnvironment.getEnvironment()
            val ganz = breite == Auswerter.B && hoehe == Auswerter.H
            val datei = if (ganz) File(ordner(ctx), a.datei) else umgeschrieben(ctx, a.datei, breite, hoehe)
            fun andere(b: Int, h: Int) = oeffne(ctx, a, hinweis, b, h, zusatz, merken)
            if (!a.npu) return Modell(OrtSession.SessionOptions().use { it.setIntraOpNumThreads(4); env.createSession(datei.path, it) }, a.titel, false, hinweis, breite, hoehe, ::andere)

            val prefs = ctx.getSharedPreferences("modell", Context.MODE_PRIVATE)
            val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode
            val name = a.name + (if (ganz) "" else "_${breite}x$hoehe") + zusatz.entries.joinToString("") { "_${it.key}_${it.value}" }
            val merker = "versuch_${name}_$version"
            val letzter = if (merken) prefs.getLong(merker, 0) else 0L
            check(letzter == 0L || !abgestuerztSeit(ctx, letzter)) { "die App ist dabei abgestürzt" }
            if (merken) prefs.edit().putLong(merker, System.currentTimeMillis()).commit()
            try {
                // Hier suchen Qualcomms Bibliotheken den Teil, der auf dem Chip selbst läuft.
                Os.setenv("ADSP_LIBRARY_PATH", ctx.applicationInfo.nativeLibraryDir, true)
                val m = Modell(npuSitzung(env, datei, name, a.ganz, NPU_OPTIONEN + zusatz, version), a.titel, true, hinweis, breite, hoehe, ::andere)
                runCatching { m.rechne(ByteArray(9 * breite * hoehe)) }.onFailure { m.close(); throw it }
                return m
            } finally {
                if (merken) prefs.edit().remove(merker).commit()
            }
        }

        /** Das Modell für eine andere Bildgröße, neben dem Original aufgehoben. Kommt eine neue ZIP-Datei, verschwindet es mit den übrigen. */
        private fun umgeschrieben(ctx: Context, name: String, breite: Int, hoehe: Int): File {
            val datei = File(ordner(ctx), "${breite}x${hoehe}_$name")
            val neu = Netzdatei.mitGroesse(File(ordner(ctx), name).readBytes(), breite, hoehe)
            if (!datei.exists() || !datei.readBytes().contentEquals(neu)) { // sonst stehen lassen: Am Datum hängt die Übersetzung für den Chip
                val halb = File(datei.path + ".neu")
                halb.writeBytes(neu)
                check(halb.renameTo(datei)) { "Speichern fehlgeschlagen" }
            }
            return datei
        }

        /** Übersetzte Modelle mit besonderen Einstellungen braucht nur der KI-Test. */
        fun vergissVersuche(ctx: Context, zusatz: Collection<String>) {
            ordner(ctx).listFiles { f -> zusatz.any { it in f.name } }.orEmpty().forEach { it.delete() }
        }

        /** Unterscheidet einen Absturz davon, dass jemand die App beim Laden einfach geschlossen hat. */
        private fun abgestuerztSeit(ctx: Context, zeit: Long): Boolean {
            if (Build.VERSION.SDK_INT < 30) return true
            val art = setOf(ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_SIGNALED)
            return ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 0).any { it.timestamp >= zeit && it.reason in art }
        }

        /** Das Übersetzen für den Chip dauert rund 20 s, deshalb das Ergebnis aufheben. Es gilt nur für genau dieses System. */
        private fun npuSitzung(env: OrtEnvironment, datei: File, name: String, ganz: Boolean, einstellungen: Map<String, String>, version: Long): OrtSession {
            fun optionen() = OrtSession.SessionOptions().apply {
                addQnn(einstellungen)
                if (ganz) addConfigEntry("session.disable_cpu_ep_fallback", "1")
            }
            if (!ganz) return optionen().use { env.createSession(datei.path, it) }
            val kennung = Integer.toHexString("$version ${datei.length()} ${datei.lastModified()} ${Build.FINGERPRINT}".hashCode())
            val fertig = File(datei.parentFile, "fertig_${name}_$kennung.onnx")
            if (fertig.length() > 0) {
                runCatching { optionen().use { env.createSession(fertig.path, it) } }.onSuccess { return it }
                fertig.delete()
            }
            val alt = Regex("fertig_${name}_[0-9a-f]+\\.onnx")
            datei.parentFile!!.listFiles { f -> alt.matches(f.name) }.orEmpty().forEach { it.delete() }
            val halb = File(datei.parentFile, "halb_$name.onnx")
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
        val leer = ByteArray(9 * breite * hoehe)
        val t = System.nanoTime()
        repeat(3) { rechne(leer) }
        return (System.nanoTime() - t) / 3e6
    }
}
