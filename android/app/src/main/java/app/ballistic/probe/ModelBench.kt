package app.ballistic.probe

import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Fensterwahl
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Vergleicht am Handy alle Wege, die Ballerkennung schneller zu machen: weniger Zeilen, kleiner Ausschnitt, 8 statt 16 Bit, andere
 * Einstellungen des KI-Chips und zwei Durchläufe überlappend. Dazu jedes Mal, ob derselbe Ball herauskommt wie am PC. Der heutige
 * Stand wird am Anfang und am Ende gemessen: Weichen die beiden ab, war das Handy zuletzt wärmer, und die Werte dazwischen auch.
 */
class ModelBench(private val ctx: Context, private val log: (String) -> Unit) {
    private class Fassung(val titel: String, val art: Modell.Art, val b: Int, val h: Int, val zusatz: Map<String, String> = emptyMap(), val faeden: Int = 1)

    private val bilder by lazy(::testbilder)
    /** Fenster, Bild, x, y: wo das Original am PC den Ball sieht */
    private val baelle by lazy { File(Modell.ordner(ctx), Modell.BAELLE).readLines().filter { it.isNotBlank() }.map { z -> z.split(";").map { it.toDouble() } } }

    fun run() {
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        log("\n=== KI-Test: Was macht die Auswertung schneller? ===")
        log("${Build.MANUFACTURER} ${Build.MODEL}, $soc, Android ${Build.VERSION.RELEASE}, App ${Ergebnis.fassung(ctx)}")
        log("Dauert beim ersten Mal etwa 5 Minuten, danach 2. Bitte die App vorn lassen und das Handy nicht laden.\n")
        val start = SystemClock.elapsedRealtime()
        val b = Auswerter.B; val h = Auswerter.H; val n16 = Modell.Art.NPU16; val n8 = Modell.Art.NPU8
        val heute = Fassung("heute: ganzes Bild, 16 Bit", n16, b, h)
        val fassungen = listOf(
            heute,
            Fassung("224 Zeilen, 16 Bit", n16, b, 224),
            Fassung("192 Zeilen, 16 Bit", n16, b, 192),
            Fassung("kleiner Ausschnitt, 16 Bit", n16, Fensterwahl.KLEIN_B, Fensterwahl.KLEIN_H),
            Fassung("ganzes Bild, 8 Bit", n8, b, h),
            Fassung("192 Zeilen, 8 Bit", n8, b, 192),
            Fassung("kleiner Ausschnitt, 8 Bit", n8, Fensterwahl.KLEIN_B, Fensterwahl.KLEIN_H),
            Fassung("ganzes Bild, 16 Bit, zwei überlappend", n16, b, h, faeden = 2),
            Fassung("192 Zeilen, 16 Bit, zwei überlappend", n16, b, 192, faeden = 2),
            Fassung("ganzes Bild, 16 Bit, 8 MB Chipspeicher", n16, b, h, mapOf(SPEICHER to "8")),
            Fassung("ganzes Bild, 16 Bit, Chip genau benannt", n16, b, h, mapOf(CHIP to "43", "htp_arch" to "73")),
            Fassung("ganzes Bild, 16 Bit, kurze Wartezeit", n16, b, h, mapOf(WARTEN to "100")),
            Fassung("noch einmal " + heute.titel, n16, b, h),
        )
        val zeilen = ArrayList<String>()
        for ((k, f) in fassungen.withIndex()) {
            log("▶ ${k + 1} von ${fassungen.size}: ${f.titel}")
            zeilen += try { miss(f) } catch (t: Throwable) { "geht nicht: ${t.message?.take(300) ?: t}" }.also { log("  $it") }.let { "${f.titel}: $it" }
            Thread.sleep(PAUSE_MS) // kurz abkühlen, damit die Fassungen vergleichbar bleiben
        }
        Modell.vergissVersuche(ctx, listOf(SPEICHER, CHIP, WARTEN))
        log("\n=== Übersicht (${(SystemClock.elapsedRealtime() - start) / 1000} s) ===")
        zeilen.forEach(log)
        log("✓ Fertig. Bitte \"Bericht teilen\" und den Text zurückschicken.")
    }

    private fun miss(f: Fassung): String {
        val t0 = SystemClock.elapsedRealtime()
        val modelle = ArrayList<Modell>()
        try {
            repeat(f.faeden) { modelle += Modell.oeffne(ctx, f.art, "", f.b, f.h, f.zusatz) }
            val laden = (SystemClock.elapsedRealtime() - t0) / 1000.0
            // Jede Eingabe so ausschneiden, dass der Ball des mittleren Bildes darin liegt, auf Achterschritten wie in der Auswertung
            val ecken = bilder.indices.map { i ->
                val p = baelle.filter { it[0].toInt() == i }
                fun ab(m: Double, laenge: Int, ganz: Int) = 8 * (min(max(m - laenge / 2, 0.0), (ganz - laenge).toDouble()) / 8).toInt()
                ab(p.map { it[2] }.average(), f.b, Auswerter.B) to ab(p.map { it[3] }.average(), f.h, Auswerter.H)
            }
            val ein = bilder.indices.map { schneide(bilder[it], ecken[it].first, ecken[it].second, f.b, f.h) }
            var gleich = 0
            for ((i, k, x, y) in baelle) {
                val (x0, y0) = ecken[i.toInt()]
                val p = spitze(modelle[0].rechne(ein[i.toInt()]), k.toInt(), f.b, f.h) ?: continue
                if (hypot(p.first + x0 - x, p.second + y0 - y) < 2) gleich++
            }
            val ms = List(f.faeden) { ArrayList<Double>() }
            val pool = Executors.newFixedThreadPool(f.faeden)
            val anfang = System.nanoTime()
            try {
                modelle.mapIndexed { m, modell ->
                    pool.submit {
                        while (ms[m].size < DURCHLAEUFE / f.faeden && System.nanoTime() - anfang < MAX_NS) {
                            val q = System.nanoTime()
                            modell.rechne(ein[ms[m].size % ein.size])
                            ms[m] += (System.nanoTime() - q) / 1e6
                        }
                    }
                }.forEach { it.get() }
            } finally { pool.shutdown() }
            val zahl = ms.sumOf { it.size }
            val je = (System.nanoTime() - anfang) / 1e6 / zahl
            val s = ms.flatten().sorted()
            return String.format(
                Locale.GERMANY, "%.1f ms je Durchlauf (Median %.1f, langsamste 10 %% ab %.1f; %d Durchläufe), Laden %.1f s, gleicher Ball wie am PC: %d von %d, %s",
                je, s[s.size / 2], s[s.size * 9 / 10], zahl, laden, gleich, baelle.size, waerme(),
            )
        } finally { modelle.forEach { it.close() } }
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
        const val SPEICHER = "vtcm_mb"; const val CHIP = "soc_model"; const val WARTEN = "rpc_control_latency"
    }
}
