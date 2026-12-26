package app.ballistic.probe

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Hält während einer langen Auswertung fest, was das Handy bremst: Energiesparmodus, Wärme, Laden und wie viele Prozessorkerne Android
 * der App gerade erlaubt (im Hintergrund oft nur die kleinen). Dasselbe Video dauerte schon 164 und 279 s, ohne dass man sah, warum.
 */
class Bremsen(private val ctx: Context) {
    private val strom = ctx.getSystemService(PowerManager::class.java)
    private val kerne = LinkedHashMap<String, Int>()
    private val waerme = IntArray(7)
    private var proben = 0
    private var sparsam = 0
    private var zuletzt = 0L
    private var laedt = 0
    private var akku: Pair<Int, Int>? = null // Stand am Anfang und jetzt [%]
    private var grad = 0.0 // höchste Temperatur des Akkus

    /** Ist der Energiesparmodus gerade an? Stand der letzten Probe. */
    var spart = false; private set

    /** Darf bei jedem Bild gerufen werden, sieht aber nur alle 5 s nach. */
    fun probe() {
        val jetzt = SystemClock.elapsedRealtime()
        if (proben > 0 && jetzt - zuletzt < 5000) return
        zuletzt = jetzt
        proben++
        spart = strom.isPowerSaveMode
        if (spart) sparsam++
        waerme[strom.currentThermalStatus.coerceIn(0, waerme.size - 1)]++
        val erlaubt = runCatching { File("/proc/self/status").useLines { l -> l.first { it.startsWith("Cpus_allowed_list:") }.substringAfter(':').trim() } }.getOrDefault("?")
        kerne[erlaubt] = (kerne[erlaubt] ?: 0) + 1
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.run { // nur der letzte Stand, kein Empfänger
            val stand = 100 * getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / maxOf(1, getIntExtra(BatteryManager.EXTRA_SCALE, 100))
            akku = (akku?.first ?: stand) to stand
            grad = maxOf(grad, getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0)
            if (getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) laedt++
        }
    }

    private val bilder = IntArray(2) // mit offener App und im Hintergrund
    private val ms = LongArray(2)
    private var seit = SystemClock.elapsedRealtime()
    private var verdeckt = 0L

    /** So viele Bilder sind seit dem letzten Aufruf fertig, und so lange war die App bisher nicht zu sehen. */
    fun zaehle(n: Int, hintergrundMs: Long) {
        val jetzt = SystemClock.elapsedRealtime()
        val k = if (2 * (hintergrundMs - verdeckt) > jetzt - seit) 1 else 0
        bilder[k] += n
        ms[k] += jetzt - seit
        seit = jetzt
        verdeckt = hintergrundMs
    }

    /** Wie viel schneller geht es mit offener App? Leer, wenn eines von beiden zu kurz lief. */
    fun vergleich() = if (ms.any { it < 5000 }) "" else
        String.format(Locale.GERMANY, ": dort %.0f Bilder je Sekunde, mit offener App %.0f", 1000.0 * bilder[1] / ms[1], 1000.0 * bilder[0] / ms[0])

    /** Zwei oder drei Zeilen für den Bericht. */
    fun text(): String {
        if (proben == 0) return ""
        fun anteil(n: Int) = if (n == proben) "" else String.format(Locale.GERMANY, " (%d %%)", (100.0 * n / proben).roundToInt())
        val warm = waerme.withIndex().filter { it.value > 0 }.joinToString { (i, n) -> STUFEN[i] + anteil(n) }
        return "\nHandy: Kerne " + kerne.entries.sortedByDescending { it.value }.joinToString { it.key + anteil(it.value) } + "; Wärme: $warm" +
            (akku?.let { (von, bis) -> "\nAkku $von → $bis %, höchstens ${grad.roundToInt()} °C" + if (laedt > 0) ", am Ladegerät${anteil(laedt)}" else "" } ?: "") +
            (if (sparsam > 0) "\nEnergiesparmodus war an${anteil(sparsam)}: ohne ihn geht es schneller" else "")
    }

    private companion object {
        val STUFEN = listOf("normal", "leicht", "mäßig", "stark", "kritisch", "Notfall", "Abschaltung") // PowerManager.THERMAL_STATUS_*
    }
}
