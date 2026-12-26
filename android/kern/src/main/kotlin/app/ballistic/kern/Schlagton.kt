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

/** Stück des Videos von..bis [s] */
typealias Stueck = ClosedFloatingPointRange<Double>

/**
 * Alle Knalle eines Videos (Port von sound.py, dort erklärt): Zeit [s] in der Zeit der Ballspur (Bildnummer durch Bildrate) und
 * Anstieg der Lautstärke [dB] gegenüber den 20 ms davor; leisere als ab fehlen. Mehr bleibt vom Ton nicht übrig, Sprache ist
 * daraus nicht zu gewinnen. gehoert: Nur dort wurde hingehört; null: überall.
 */
class Knalle(val t: DoubleArray, val anstieg: DoubleArray, val ab: Double = Schlagton.LEISE, val gehoert: List<Stueck>? = null) {
    /** Von der echten Zeit in die der Ballspur; fehlt im Video ein Bild, läuft sie der echten davon. zeiten: echte Zeit jedes Bilds [s]. */
    fun aufBilder(zeiten: DoubleArray, fps: Double) = Knalle(DoubleArray(t.size) {
        val i = zeiten.binarySearch(t[it]).let { i -> if (i < 0) -i - 1 else i } // erstes Bild, das nicht davor liegt
        val k = (i - 1).coerceIn(0, zeiten.size - 2)
        (k + (t[it] - zeiten[k]) / (zeiten[k + 1] - zeiten[k])) / fps
    }, anstieg, ab, gehoert)

    /** Knalle von..bis, mindestens so laut [dB], der stärkste zuerst. */
    fun zwischen(von: Double, bis: Double, mindestens: Double = Schlagton.LAUT): List<Knall> =
        t.indices.filter { t[it] in von..bis && anstieg[it] >= mindestens }.sortedByDescending { anstieg[it] }.map { Knall(t[it], anstieg[it]) }

    /** Wurde von..bis hingehört? Nur dann heißt „kein Knall“, dass es dort still war. */
    fun lauschte(von: Double, bis: Double) = gehoert == null || gehoert.any { von >= it.start && bis <= it.endInclusive }

    /** So genau stehen sie in den Messdaten. */
    fun gerundet(): Knalle {
        fun fein(x: Double) = Math.round(x * 1e4) / 1e4
        return Knalle(DoubleArray(t.size) { fein(t[it]) }, DoubleArray(t.size) { Math.round(anstieg[it] * 10) / 10.0 }, ab, gehoert?.map { fein(it.start)..fein(it.endInclusive) })
    }
}

/** t: Zeit [s], db: Anstieg der Lautstärke */
class Knall(val t: Double, val db: Double)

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
    private var gehoert = 0L // Abtastwerte seitdem
    private var schritte = 0
    private val laut = DoubleArray(3) // der letzten drei Schritte

    private var stumm = 0 // so viele Schritte hintereinander

    /** Irgendwo fehlte Ton oder war länger völlig stumm: Dass dort nichts knallt, sagt dann nichts. */
    var luecke = false; private set

    /** Zeit des ersten Abtastwerts [s] */
    var beginn = Double.NaN; private set

    /** Zeit nach dem letzten [s] */
    val ende get() = beginn + gehoert.toDouble() / rate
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
            luecke = true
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
        if (summe / jeSchritt >= STILLE) stumm = 0 else if (++stumm * SCHRITT >= STUMM) luecke = true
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
        if (anstieg >= Schlagton.LEISE) { stelle += k; steil += anstieg }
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
        const val STUMM = 0.1 // s; so lange am Stück ist es in einer echten Aufnahme nie so leise. Einzelne Schritte schon, in jedem dritten Stück von 2 s
        const val ABSTAND = 0.04 // s zwischen zwei Knallen
        const val RUCK = 0.05 // s; so ungenau dürfen Zeitstempel sein, ohne dass etwas fehlt
    }
}

/** Wie weit Ton und Bild auseinanderliegen; zeugen von allen Aufschlägen passen genau dazu, im Mittel auf streuung [s]. */
class Tonversatz(val s: Double, val streuung: Double, val zeugen: Int, val von: Int)

/** Genaue Trefferzeiten aus dem Schlagton (Port von sound.py, dort erklärt und gemessen). */
object Schlagton {
    internal const val LAUT = 12.0 // dB; Aufschläge 13 bis 28, anderes gleich daneben höchstens 12
    const val LEISE = 9.0 // dB; leiser war kein Aufschlag. Dazwischen könnte es einer sein, seine Zeit ist aber nicht sicher genug
    // Ein Knick kann 0,2 s vor bis 0,75 s nach dem Aufschlag liegen, der Versatz ist noch unbekannt, dazu die Laufzeit des Schalls
    private const val HOERE_VOR = 0.7
    private const val HOERE_NACH = 1.3
    private const val ZU_FRUEH = 0.1 // s; so viel früher als im Bild knallt es nur, wenn die Flugbahn auch von dort aus passt
    private const val MIN_GEHOERT = 4 // so viele Aufschläge einer Seite müssen zu hören sein …
    private const val MIN_GEHOERT_ANTEIL = 0.7
    private const val STREUUNGEN = 2.5 // … und im Mittel so viele Streuungen lauter als LEISE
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
    private const val MIN_ANTEIL = 0.5 // Halle: 59 bis 100 % Zeugen; wo es dauernd knallt (Sandplatz im Freien), passen auch zufällig 38 %
    private const val MIN_ERKLAERT = 0.7
    private const val VOR = 0.25 // s; so weit vor …
    private const val NACH = 0.1 // … und nach der Zeit im Bild darf der Knall liegen
    private const val WEIT_VOR = 0.35 // s; wenn näher dran nichts knallt. Bei einem echten Aufschlag setzte die Spur erst 0,27 s nach dem Treffen ein
    private const val SCHALL = 343.0 // m/s

    /**
     * Versatz zwischen Ton und Bild, bei dem viele Treffer genau passen und die übrigen im Bild nur zu spät erscheinen; null, wenn es
     * keinen klaren gibt. alle: Treffer, Zeit im Bild und Entfernung zur Kamera [m]. Wo niemand hingehört hat, zählen sie nicht mit.
     */
    fun versatz(knalle: Knalle, alle: List<Pair<Double, Double>>): Tonversatz? {
        val treffer = alle.filter { (t, weg) -> (t + weg / SCHALL).let { knalle.lauschte(it + VERSATZ_VON - VERSPAETET, it + VERSATZ_BIS) } }
        if (treffer.size < MIN_ZEUGEN) return null
        val raster = DoubleArray(rundeGanz((VERSATZ_BIS - VERSATZ_VON) / SCHRITT) + 1) { VERSATZ_VON + it * SCHRITT }
        val punkte = DoubleArray(raster.size)
        val abstaende = treffer.mapNotNull { (t, weg) ->
            val da = t + weg / SCHALL
            knalle.zwischen(da + VERSATZ_VON - VERSPAETET, da + VERSATZ_BIS).map { it.t - da }.takeIf { it.isNotEmpty() }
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

    /** Hier müsste man hinhören, um über Aufschläge zu diesen Zeiten Bescheid zu wissen: so weit, wie [versatz] und [treffer] suchen. */
    fun hoerstellen(zeiten: List<Double>): List<Stueck> {
        val aus = ArrayList<Stueck>()
        for (t in zeiten.sorted()) {
            val von = max(0.0, t - HOERE_VOR)
            if (aus.isNotEmpty() && von <= aus.last().endInclusive) aus[aus.size - 1] = aus.last().start..t + HOERE_NACH else aus += von..t + HOERE_NACH
        }
        return aus
    }

    /** Wäre der Knall eines Treffers um diese Zeit aufgefallen? */
    fun lauschte(knalle: Knalle, versatz: Tonversatz, t: Double, weg: Double) =
        (t + versatz.s + weg / SCHALL).let { knalle.lauschte(it - WEIT_VOR, it + NACH) }

    /**
     * Knall des Treffers, der im Bild etwa bei t liegt, mit der genauen Zeit des Treffers; null, wenn dort nichts knallt.
     * passtAb: Passt die Flugbahn auch, wenn schon zu dieser Zeit getroffen wurde? Gefragt nur, wenn es deutlich vorher knallt.
     */
    fun treffer(knalle: Knalle, versatz: Tonversatz, t: Double, weg: Double, passtAb: (Double) -> Boolean = { true }): Knall? {
        val spaeter = versatz.s + weg / SCHALL
        fun suche(von: Double, bis: Double) =
            knalle.zwischen(t + spaeter + von, t + spaeter + bis, LEISE).map { Knall(it.t - spaeter, it.db) }.firstOrNull { it.t >= t - ZU_FRUEH || passtAb(it.t) }
        return suche(-VOR, NACH) ?: suche(-WEIT_VOR, -VOR)
    }

    /** Wäre ein Aufschlag auf dieser Seite sicher zu hören? db: Lautstärke aller gemeldeten, null: nichts gehört. */
    fun hoerbar(db: List<Double?>): Boolean {
        val da = db.filterNotNull()
        if (da.size < max(MIN_GEHOERT.toDouble(), MIN_GEHOERT_ANTEIL * db.size)) return false
        val mittel = da.average()
        return mittel - STREUUNGEN * sqrt(da.sumOf { (it - mittel) * (it - mittel) } / (da.size - 1)) > LEISE
    }
}
