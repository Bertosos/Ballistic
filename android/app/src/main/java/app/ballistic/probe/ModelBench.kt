package app.ballistic.probe

import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import app.ballistic.kern.Auswerter
import java.io.File
import kotlin.math.hypot

/** Misst, wie schnell die Ballerkennung auf Prozessor und KI-Chip läuft und ob dabei dasselbe herauskommt wie am PC. */
class ModelBench(private val ctx: Context, private val log: (String) -> Unit) {

    fun run() {
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        log("\n=== KI-Geschwindigkeitstest ===")
        log("${Build.MANUFACTURER} ${Build.MODEL}, $soc, Android ${Build.VERSION.RELEASE}")
        log("Dauert etwa 2 Minuten. Bitte die App im Vordergrund lassen.\n")
        val bilder = testbilder()
        val baelle = File(Modell.ordner(ctx), Modell.BAELLE).readLines().filter { it.isNotBlank() }.map { z -> z.split(";").map { it.toDouble() } }
        for (a in Modell.Art.entries) {
            log("▶ ${a.titel}")
            try {
                miss(a, bilder, baelle)
            } catch (t: Throwable) {
                log("  geht nicht: ${t.message?.take(400) ?: t}\n")
            }
            Thread.sleep(3000) // kurz abkühlen, damit die Varianten vergleichbar bleiben
        }
        log("✓ Fertig. Bitte \"Bericht teilen\" und den Text zurückschicken.")
    }

    private fun miss(a: Modell.Art, bilder: List<ByteArray>, baelle: List<List<Double>>) {
        val t0 = SystemClock.elapsedRealtime()
        var m = Modell.oeffne(ctx, a)
        val erst = (SystemClock.elapsedRealtime() - t0) / 1000.0
        var wieder = ""
        if (a.npu && a.ganz) {
            m.close()
            val t1 = SystemClock.elapsedRealtime()
            m = Modell.oeffne(ctx, a)
            wieder = ", beim nächsten Mal %.1f s".format((SystemClock.elapsedRealtime() - t1) / 1000.0)
        }
        m.use {
            var gleich = 0
            for ((f, k, x, y) in baelle) {
                val p = spitze(it.rechne(bilder[f.toInt()]), k.toInt()) ?: continue
                if (hypot(p.first - x, p.second - y) < 2) gleich++
            }
            val ms = ArrayList<Double>()
            val start = SystemClock.elapsedRealtime()
            while (ms.size < DURCHLAEUFE && SystemClock.elapsedRealtime() - start < MAX_MS) {
                val q = SystemClock.elapsedRealtimeNanos()
                it.rechne(bilder[ms.size % bilder.size])
                ms += (SystemClock.elapsedRealtimeNanos() - q) / 1e6
            }
            val s = ms.sorted()
            log("  %.1f ms je Durchlauf (Median %.1f, langsamste 10 %% ab %.1f), Laden %.1f s%s".format(
                ms.average(), s[s.size / 2], s[s.size * 9 / 10], erst, wieder))
            log("  Anfang → Ende: %.1f → %.1f ms (%d Durchläufe)".format(ms.take(20).average(), ms.takeLast(20).average(), ms.size))
            log("  Gleicher Ball wie am PC: $gleich von ${baelle.size}")
            log("  Wärmestufe: ${waerme()}\n")
        }
    }

    /** Hellster Punkt eines Bildes, wenn er über 50 % liegt. */
    private fun spitze(h: ByteArray, k: Int): Pair<Int, Int>? {
        val n = Auswerter.B * Auswerter.H
        var best = k * n
        for (i in best until best + n) if ((h[i].toInt() and 255) > (h[best].toInt() and 255)) best = i
        return if ((h[best].toInt() and 255) < 128) null else (best - k * n) % Auswerter.B to (best - k * n) / Auswerter.B
    }

    private fun testbilder(): List<ByteArray> {
        val roh = File(Modell.ordner(ctx), Modell.BILDER).readBytes()
        val n = 9 * Auswerter.B * Auswerter.H
        check(roh.isNotEmpty() && roh.size % n == 0) { "${Modell.BILDER} ist beschädigt" }
        return List(roh.size / n) { roh.copyOfRange(it * n, (it + 1) * n) }
    }

    private fun waerme() = when (ctx.getSystemService(PowerManager::class.java).currentThermalStatus) {
        PowerManager.THERMAL_STATUS_NONE -> "kühl"
        PowerManager.THERMAL_STATUS_LIGHT -> "leicht warm"
        PowerManager.THERMAL_STATUS_MODERATE -> "warm"
        else -> "heiß, wird gedrosselt"
    }

    private companion object {
        const val DURCHLAEUFE = 300
        const val MAX_MS = 20_000L
    }
}
