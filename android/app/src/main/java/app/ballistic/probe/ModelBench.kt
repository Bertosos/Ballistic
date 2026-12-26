package app.ballistic.probe

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Messreihe
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Vergleicht am Handy alle Wege, die Ballerkennung schneller zu machen: weniger Zeilen, kleiner Ausschnitt, 8 statt 16 Bit, andere
 * Einstellungen des KI-Chips und zwei Durchläufe überlappend. Dazu jedes Mal, ob derselbe Ball herauskommt wie am PC. Der heutige
 * Stand wird am Anfang und am Ende gemessen: Weichen die beiden ab, war das Handy zuletzt wärmer, und die Werte dazwischen auch.
 * Was am Chip nicht lädt oder die App beendet, bekommt eine Zeile mit dem Grund, siehe [Messreihe].
 */
class ModelBench(private val ctx: Context, private val log: (String) -> Unit) {
    /** groessen: Breite und Höhe der Bilder; mehrere wechseln sich ab, bei zwei Fäden hat jeder seine eigene. */
    private class Fassung(val titel: String, val art: Modell.Art, val groessen: List<Pair<Int, Int>>, val zusatz: Map<String, String> = emptyMap(), val faeden: Int = 1, val muss: Boolean = false)

    private val bilder by lazy(::testbilder)
    /** Fenster, Bild, x, y: wo das Original am PC den Ball sieht */
    private val baelle by lazy { File(Modell.ordner(ctx), Modell.BAELLE).readLines().filter { it.isNotBlank() }.map { z -> z.split(";").map { it.toDouble() } } }

    fun run() {
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        log("\n=== KI-Test: Was macht die Auswertung schneller? ===")
        log("${Build.MANUFACTURER} ${Build.MODEL}, $soc, Android ${Build.VERSION.RELEASE}, App ${Ergebnis.fassung(ctx)}")
        val vorher = pruefsumme()
        val reihe = Messreihe(File(ctx.filesDir, "ki-test-lauf.txt"), "${Ergebnis.fassung(ctx)} ${Build.FINGERPRINT} $vorher", HOECHSTENS_MS)
        if (reihe.schon.isEmpty()) log("Dauert beim ersten Mal rund 5 Minuten, danach etwa 2. Bitte die App vorn lassen und das Handy nicht laden.\nSchließt sich die App dabei von selbst: wieder öffnen und noch einmal \"KI-Test starten\" antippen, dann geht es hinter der Stelle weiter.\n")
        else log("Der letzte Test wurde unterbrochen, es geht dahinter weiter (${reihe.schon.size} Zeilen sind schon da).\n")
        val start = SystemClock.elapsedRealtime()
        val fassungen = fassungen()
        val zeilen = reihe.laufe(
            fassungen.map { f -> Messreihe.Messung(f.titel, f.muss) { try { miss(f) } finally { Thread.sleep(PAUSE_MS) } } }, // kurz abkühlen, damit die Fassungen vergleichbar bleiben
            { k, m -> log("▶ ${k + 1} von ${fassungen.size}: ${m.titel}") }, { log("  $it") },
        )
        Modell.vergissVersuche(ctx, listOf(SPEICHER, CHIP, WARTEN))
        log("\n=== Übersicht (${(SystemClock.elapsedRealtime() - start) / 1000} s) ===")
        zeilen.forEach(log)
        log(if (pruefsumme() == vorher) "Modelldatei unverändert." else "⚠ Die Modelldatei hat sich verändert, bitte die ZIP-Datei neu laden.")
        log("✓ Fertig. Bitte \"Bericht teilen\" und den Text zurückschicken.")
    }

    /** Das Wichtigste zuerst: Dauert es zu lange, fallen die letzten weg. */
    private fun fassungen(): List<Fassung> {
        val n16 = Modell.Art.NPU16; val n8 = Modell.Art.NPU8
        val ganz = Auswerter.B to Auswerter.H; val z224 = Auswerter.B to 224; val z192 = Auswerter.B to 192; val klein = Auswerter.KLEIN_B to Auswerter.KLEIN_H
        val heute = "heute: ganzes Bild, 16 Bit"
        return listOfNotNull(
            Fassung(heute, n16, listOf(ganz), muss = true),
            Fassung("192 Zeilen, 16 Bit", n16, listOf(z192)),
            Fassung("kleiner Ausschnitt, 16 Bit", n16, listOf(klein)),
            Fassung("192 Zeilen und kleiner Ausschnitt im Wechsel, 16 Bit", n16, listOf(z192, klein)),
            Fassung("224 Zeilen, 16 Bit", n16, listOf(z224)),
            Fassung("ganzes Bild, 16 Bit, zwei überlappend", n16, listOf(ganz), faeden = 2),
            Fassung("192 Zeilen und kleiner Ausschnitt überlappend, 16 Bit", n16, listOf(z192, klein), faeden = 2),
            Fassung("192 Zeilen, 8 Bit", n8, listOf(z192)),
            Fassung("kleiner Ausschnitt, 8 Bit", n8, listOf(klein)),
            // Nummer und Bauart des Chips aus Qualcomms Tabelle (ExecuTorch, qc_schema.py: SM8550 = 43, V73, 8 MB)
            if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL == "SM8550") Fassung("ganzes Bild, 16 Bit, Chip genau benannt", n16, listOf(ganz), mapOf(CHIP to "43", "htp_arch" to "73")) else null,
            Fassung("ganzes Bild, 16 Bit, 8 MB Chipspeicher", n16, listOf(ganz), mapOf(SPEICHER to "8")),
            Fassung("ganzes Bild, 16 Bit, kurze Wartezeit", n16, listOf(ganz), mapOf(WARTEN to "100")),
            Fassung("noch einmal $heute", n16, listOf(ganz), muss = true),
        )
    }

    /** Ein Netz mit seinen Testbildern, so ausgeschnitten, dass der Ball darin liegt, auf Achterschritten wie in der Auswertung. */
    private inner class Bereit(val modell: Modell) {
        val b = modell.breite; val h = modell.hoehe
        val ecken = bilder.indices.map { i ->
            val p = baelle.filter { it[0].toInt() == i }
            fun ab(m: Double, laenge: Int, voll: Int) = 8 * (min(max(m - laenge / 2, 0.0), (voll - laenge).toDouble()) / 8).toInt()
            ab(p.map { it[2] }.average(), b, Auswerter.B) to ab(p.map { it[3] }.average(), h, Auswerter.H)
        }
        val ein = bilder.indices.map { schneide(bilder[it], ecken[it].first, ecken[it].second, b, h) }

        fun gleicheBaelle() = baelle.count { (i, k, x, y) ->
            val (x0, y0) = ecken[i.toInt()]
            val p = spitze(modell.rechne(ein[i.toInt()]), k.toInt(), b, h)
            p != null && hypot(p.first + x0 - x, p.second + y0 - y) < 2
        }
    }

    private fun miss(f: Fassung): String {
        val t0 = SystemClock.elapsedRealtime()
        val modelle = ArrayList<Modell>()
        try {
            repeat(max(f.faeden, f.groessen.size)) { val (b, h) = f.groessen[it % f.groessen.size]; modelle += Modell.oeffne(ctx, f.art, "", b, h, f.zusatz, merken = false) }
            val laden = (SystemClock.elapsedRealtime() - t0) / 1000.0
            val bereit = modelle.map(::Bereit)
            val gleich = bereit.take(f.groessen.size).sumOf { it.gleicheBaelle() }
            val ms = List(f.faeden) { ArrayList<Double>() }
            val pool = Executors.newFixedThreadPool(f.faeden)
            val anfang = System.nanoTime()
            try {
                ms.mapIndexed { m, liste ->
                    pool.submit {
                        val meine = if (f.faeden == 1) bereit else listOf(bereit[m])
                        while (liste.size < DURCHLAEUFE / f.faeden && System.nanoTime() - anfang < MAX_NS) {
                            val x = meine[liste.size % meine.size]; val q = System.nanoTime()
                            x.modell.rechne(x.ein[liste.size / meine.size % x.ein.size])
                            liste += (System.nanoTime() - q) / 1e6
                        }
                    }
                }.forEach { it.get() }
            } finally { pool.shutdown() }
            val zahl = ms.sumOf { it.size }
            val je = (System.nanoTime() - anfang) / 1e6 / zahl
            val s = ms.flatten().sorted()
            return String.format(
                Locale.GERMANY, "%.1f ms je Durchlauf (Median %.1f, langsamste 10 %% ab %.1f; %d Durchläufe), Laden %.1f s, gleicher Ball wie am PC: %d von %d, %s",
                je, s[s.size / 2], s[s.size * 9 / 10], zahl, laden, gleich, baelle.size * f.groessen.size, waerme(),
            )
        } finally { modelle.forEach { it.close() } }
    }

    /** Über alle Dateien des Nutzers: Der Test darf sie nur lesen. */
    private fun pruefsumme(): String {
        val m = MessageDigest.getInstance("SHA-256")
        for (n in Modell.NAMEN.sorted()) m.update(File(Modell.ordner(ctx), n).readBytes())
        return m.digest().take(8).joinToString("") { "%02x".format(it) }
    }

    private fun schneide(q: ByteArray, x: Int, y: Int, b: Int, h: Int): ByteArray {
        if (b == Auswerter.B && h == Auswerter.H) return q
        val z = ByteArray(9 * b * h)
        for (e in 0 until 9) for (r in 0 until h) { val von = (e * Auswerter.H + y + r) * Auswerter.B + x; q.copyInto(z, (e * h + r) * b, von, von + b) }
        return z
    }

    /** Hellster Punkt eines Bildes, wenn er über 50 % liegt. */
    private fun spitze(w: ByteArray, k: Int, b: Int, h: Int): Pair<Int, Int>? {
        val n = b * h
        var best = k * n
        for (i in best until best + n) if ((w[i].toInt() and 255) > (w[best].toInt() and 255)) best = i
        return if ((w[best].toInt() and 255) < 128) null else (best - k * n) % b to (best - k * n) / b
    }

    private fun testbilder(): List<ByteArray> {
        val roh = File(Modell.ordner(ctx), Modell.BILDER).readBytes()
        val n = 9 * Auswerter.B * Auswerter.H
        check(roh.isNotEmpty() && roh.size % n == 0) { "${Modell.BILDER} ist beschädigt" }
        return List(roh.size / n) { roh.copyOfRange(it * n, (it + 1) * n) }
    }

    private fun waerme(): String {
        val stufe = when (ctx.getSystemService(PowerManager::class.java).currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "kühl"
            PowerManager.THERMAL_STATUS_LIGHT -> "leicht warm"
            PowerManager.THERMAL_STATUS_MODERATE -> "warm"
            else -> "heiß, wird gedrosselt"
        }
        val akku = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        return "$stufe, Akku ${akku / 10} °C"
    }

    private companion object {
        const val DURCHLAEUFE = 200
        const val MAX_NS = 10_000_000_000L
        const val PAUSE_MS = 3000L
        const val HOECHSTENS_MS = 240_000L // danach nur noch die Kontrollmessung
        const val SPEICHER = "vtcm_mb"; const val CHIP = "soc_model"; const val WARTEN = "rpc_control_latency"
    }
}
