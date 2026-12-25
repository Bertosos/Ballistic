package app.ballistic.kern

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Alle Knalle eines Videos (Port von sound.py, dort erklärt): Zeit [s] in der Zeit der Ballspur (Bildnummer durch Bildrate) und
 * Anstieg der Lautstärke [dB] gegenüber den 20 ms davor. Mehr bleibt vom Ton nicht übrig, Sprache ist daraus nicht zu gewinnen.
 */
class Knalle(val t: DoubleArray, val anstieg: DoubleArray) {
    /** Von der echten Zeit in die der Ballspur; fehlt im Video ein Bild, läuft sie der echten davon. zeiten: echte Zeit jedes Bilds [s]. */
    fun aufBilder(zeiten: DoubleArray, fps: Double) = Knalle(DoubleArray(t.size) {
        val i = zeiten.binarySearch(t[it]).let { i -> if (i < 0) -i - 1 else i } // erstes Bild, das nicht davor liegt
        val k = (i - 1).coerceIn(0, zeiten.size - 2)
        (k + (t[it] - zeiten[k]) / (zeiten[k + 1] - zeiten[k])) / fps
    }, anstieg)

    /** Zeiten der Knalle von..bis, der stärkste zuerst. */
    fun zwischen(von: Double, bis: Double): List<Double> = t.indices.filter { t[it] in von..bis }.sortedByDescending { anstieg[it] }.map { t[it] }
}

/**
 * Tonspur Stück für Stück anhören und die Knalle darin merken: Bandpass 1,5 bis 6 kHz, Lautstärke alle 2 ms, davon die steilen
 * Anstiege. Braucht kaum Speicher, auch bei einem ganzen Match. rate: Abtastwerte je Sekunde.
 */
class Tonhoerer(private val rate: Int) {
    private val sprung = max(1, rate / 16000) // der Filter lässt nur bis 6 kHz durch, mehr als 16000 Werte je Sekunde braucht es danach nicht
    private val jeSchritt = rundeGanz(SCHRITT * rate / sprung)
    private val halb = jeSchritt * sprung
    private val filter = FloatArray(2 * halb + 1).also { f ->
        fun tief(hz: Double, n: Int) = 2 * hz / rate * (PI * 2 * hz / rate * n).let { if (n == 0) 1.0 else sin(it) / it }
        for (i in f.indices) f[i] = ((tief(min(6000.0, 0.45 * rate), i - halb) - tief(1500.0, i - halb)) * (0.54 - 0.46 * cos(2 * PI * i / (f.size - 1)))).toFloat()
    }
    private val puffer = FloatArray(2 * halb + halb) // für einen Schritt; der nächste beginnt halb Werte später
    private var voll = 0
    private var beginn = Double.NaN // Zeit des ersten Abtastwerts
    private var gehoert = 0L // Abtastwerte seitdem
    private var schritte = 0
    private val laut = DoubleArray(3) // der letzten drei Schritte
    private val glatt = DoubleArray(DAVOR + 1) // Ring
    private val stelle = ArrayList<Int>()
    private val steil = ArrayList<Double>()

    /** Die ersten n Werte (−1 bis 1); zeit: Zeitstempel des ersten [s]. Lücken im Ton füllt Stille, doppelte Werte fallen weg. */
    fun hoere(werte: FloatArray, n: Int, zeit: Double) {
        if (beginn.isNaN()) beginn = zeit
        val fehlt = Math.round((zeit - beginn) * rate) - gehoert
        var ab = 0
        if (fehlt > RUCK * rate) {
            check(fehlt < 4L * 3600 * rate) { "Zeitstempel im Ton unbrauchbar" }
            for (i in 0 until fehlt) nimm(0f)
        } else if (fehlt < -RUCK * rate) ab = min(n.toLong(), -fehlt).toInt()
        for (i in ab until n) nimm(werte[i])
    }

    private fun nimm(x: Float) {
        puffer[voll++] = x
        gehoert++
        if (voll < puffer.size) return
        var summe = 0.0
        for (k in 0 until jeSchritt) {
            var y = 0f
            for (i in filter.indices) y += filter[i] * puffer[k * sprung + i]
            summe += y.toDouble() * y
        }
        puffer.copyInto(puffer, 0, halb, voll)
        voll -= halb
        schritt(10 * log10(summe / jeSchritt + STILLE))
    }

    private fun schritt(db: Double) {
        laut[schritte++ % 3] = db
        if (schritte < 3) return
        val k = schritte - 3
        val jetzt = laut.sum() / 3
        glatt[k % glatt.size] = jetzt
        if (k < DAVOR) return
        val anstieg = jetzt - (glatt.sum() - jetzt) / DAVOR
        if (anstieg >= MIN_ANSTIEG) { stelle += k; steil += anstieg }
    }

    /** Was bisher zu hören war: die stärksten Anstiege, keine zwei näher als 40 ms. */
    fun knalle(): Knalle {
        val dauer = halb.toDouble() / rate
        val abstand = rundeGanz(ABSTAND / dauer)
        val genommen = java.util.TreeMap<Int, Double>()
        for (i in stelle.indices.sortedByDescending { steil[it] }) {
            val k = stelle[i]
            if (genommen.subMap(k - abstand, false, k + abstand, false).isEmpty()) genommen[k] = steil[i]
        }
        // Der erste Schritt gehört zu den Werten um 1,5 halb, der geglättete k zu Schritt k + 1
        return Knalle(genommen.keys.map { beginn + (it + 2.5) * dauer }.toDoubleArray(), genommen.values.toDoubleArray())
    }

    private companion object {
        const val SCHRITT = 0.002 // s
        const val DAVOR = 10 // Schritte; so lange davor muss es leiser gewesen sein
        const val STILLE = 1e-9 // Grundrauschen, damit digitale Stille nicht unendlich leise ist
        const val MIN_ANSTIEG = 12.0 // dB
        const val ABSTAND = 0.04 // s zwischen zwei Knallen
        const val RUCK = 0.05 // s; so ungenau dürfen Zeitstempel sein, ohne dass etwas fehlt
    }
}

/** Wie weit Ton und Bild auseinanderliegen; zeugen von allen Aufschlägen passen genau dazu, im Mittel auf streuung [s]. */
class Tonversatz(val s: Double, val streuung: Double, val zeugen: Int, val von: Int)

/** Genaue Trefferzeiten aus dem Schlagton (Port von sound.py, dort erklärt und gemessen). */
object Schlagton {
    private const val VERSATZ_VON = -0.1
    private const val VERSATZ_BIS = 0.4
    private const val SCHRITT = 0.002
    private const val BREITE = 0.02 // s; so genau ist die Trefferzeit im Bild
    private const val VERSPAETET = 0.2 // s; so viel zu spät erscheint ein Treffer im Bild, wenn danach Bilder fehlen
    private const val GENAU = 0.6 // so oft passt sie genau …
    private const val SPAET = 0.35 // … so oft ist sie zu spät …
    private const val DANEBEN = 0.05 // … und so oft hat der Knall nichts mit ihr zu tun
    private const val NAH = 0.03 // s
    private const val MIN_ZEUGEN = 4
    private const val MIN_ANTEIL = 0.25
    private const val MIN_ERKLAERT = 0.7
    private const val VOR = 0.25 // s; so weit vor …
    private const val NACH = 0.1 // … und nach der Zeit im Bild darf der Knall liegen
    private const val SCHALL = 343.0 // m/s

    /**
     * Versatz zwischen Ton und Bild, bei dem viele Treffer genau passen und die übrigen im Bild nur zu spät erscheinen; null, wenn es
     * keinen klaren gibt. treffer: Zeit im Bild und Entfernung zur Kamera [m].
     */
    fun versatz(knalle: Knalle, treffer: List<Pair<Double, Double>>): Tonversatz? {
        if (treffer.size < MIN_ZEUGEN) return null
        val raster = DoubleArray(rundeGanz((VERSATZ_BIS - VERSATZ_VON) / SCHRITT) + 1) { VERSATZ_VON + it * SCHRITT }
        val punkte = DoubleArray(raster.size)
        val abstaende = treffer.mapNotNull { (t, weg) ->
            val da = t + weg / SCHALL
            knalle.zwischen(da + VERSATZ_VON - VERSPAETET, da + VERSATZ_BIS).map { it - da }.takeIf { it.isNotEmpty() }
        }
        if (abstaende.isEmpty()) return null
        val zufall = DANEBEN / (VERSATZ_BIS - VERSATZ_VON + VERSPAETET)
        for (l in abstaende) for (i in raster.indices) punkte[i] += ln(l.maxOf {
            val r = raster[i] - it // so viel zu spät wäre der Treffer im Bild gesehen
            GENAU * exp(-0.5 * (r / BREITE) * (r / BREITE)) / (BREITE * sqrt(2 * PI)) + if (r > 0 && r < VERSPAETET) SPAET / VERSPAETET else 0.0
        } + zufall)
        val bester = raster[punkte.indices.maxBy { punkte[it] }]
        val nah = abstaende.map { l -> l.minOf { abs(bester - it) } }.filter { it <= NAH }
        val erklaert = abstaende.count { l -> l.any { bester - it > -NAH && bester - it < VERSPAETET } }
        if (nah.size < max(MIN_ZEUGEN.toDouble(), MIN_ANTEIL * treffer.size) || erklaert < MIN_ERKLAERT * treffer.size) return null
        return Tonversatz(bester, nah.average(), nah.size, treffer.size)
    }

    /** Genaue Zeit des Treffers, der im Bild etwa bei t liegt; null, wenn dort nichts knallt. */
    fun treffer(knalle: Knalle, versatz: Tonversatz, t: Double, weg: Double): Double? {
        val spaeter = versatz.s + weg / SCHALL
        return knalle.zwischen(t + spaeter - VOR, t + spaeter + NACH).firstOrNull()?.let { it - spaeter }
    }
}
