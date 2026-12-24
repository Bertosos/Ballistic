package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Welcher der beiden Spieler steht bei welchem Punkt vorn? Unterschieden werden sie an der Farbe des Oberteils (Port von
 * players.py). Nach einem ungeraden Spiel wechseln Aufschläger und Seiten zugleich: Von der Kamera aus schlägt weiter dieselbe
 * Seite auf. Nur an den Spielern selbst ist zu sehen, dass ein neues Spiel begonnen hat.
 */
object Kleidung {
    private val MINDESTENS = doubleArrayOf(12.0, 4.0, 4.0) // so stark schwankt derselbe Spieler auf derselben Seite mindestens
    private const val DECKEL = 4.0 // höchstens so viel zählt eine Messung: Ein verrutschter Ausschnitt soll nichts entscheiden
    private const val FENSTER = 6 // so viele gemessene Punkte davor und danach werden verglichen; über ein ganzes Match ändert sich das Licht
    private const val KLAR = 9.0 // so viel muss ein Wechsel erklären: mehr als zwei Messungen
    private const val ZWEIFEL = 4.000001 // ab hier ist auch "kein Wechsel" nicht mehr sicher
    private const val KNAPP = 2.000001 // liegt eine Lücke daneben höchstens so weit zurück, kann der Wechsel auch dort gewesen sein
    private const val WEIT = 4.0 // Streuungen; so weit müssen die Farben vor und nach dem Wechsel auseinanderliegen
    private const val SPIEGEL = 0.2 // was hinten heller wird, muss vorn dunkler werden; sonst war es das Licht oder ein neues Hemd
    private const val KUERZESTENS = 4 // Punkte; so lange bleibt jeder mindestens auf seiner Seite
    private val ANDERS = intArrayOf(20, 8, 8) // so weit weicht ein Pixel ab, das nicht zum leeren Platz gehört
    private val UNGLEICH = doubleArrayOf(75.0, 15.0, 15.0) // so verschieden müssen beide aussehen, damit auch "kein Wechsel" etwas aussagt

    /** Ist das ein ganzer Mensch? soll: Höhe in Pixeln, die jemand mit 1,80 m an dieser Stelle hätte. */
    fun ganzerMensch(k: Kasten, soll: Double) = k.h > 0.75 * soll && k.h < 1.45 * soll && k.h > 1.3 * k.b && k.h < 4.5 * k.b

    /**
     * Farbe (Y, U, V) zwischen Schultern und Hüfte, aber nur dort, wo sich das Bild vom leeren Platz unterscheidet. Sonst zählt
     * bei ausgestrecktem Schläger oder Bein die Wand daneben. drehung: vom leeren Platz zu diesem Bild, f: Brennweite im Vollbild.
     */
    fun farbe(bild: YuvBild, leer: YuvBild, k: Kasten, drehung: DoubleArray?, f: Double): DoubleArray? {
        val hh = bild.h / 2; val ww = bild.w / 2
        val z0 = max(0, ((k.y + 0.2 * k.h) / 2).toInt()); val z1 = min(hh, ((k.y + 0.45 * k.h) / 2).toInt())
        val s0 = max(0, (k.x / 2).toInt()); val s1 = min(ww, ((k.x + k.b) / 2).toInt())
        if (z1 <= z0 || s1 <= s0) return null
        val r = Drehung.matrix(drehung?.let { Drehung.minus(it) } ?: DoubleArray(3))
        val g = f / 2
        val zahl = Array(3) { IntArray(256) }
        var n = 0
        val p = IntArray(3)
        for (z in z0 until z1) for (s in s0 until s1) {
            val a = (s - ww / 2.0) / g; val b = (z - hh / 2.0) / g
            val t = r[6] * a + r[7] * b + r[8]
            val gs = floor(g * (r[0] * a + r[1] * b + r[2]) / t + ww / 2.0 + 0.5).toInt()
            val gz = floor(g * (r[3] * a + r[4] * b + r[5]) / t + hh / 2.0 + 0.5).toInt()
            if (gs !in 0 until ww || gz !in 0 until hh) continue
            val hier = z * ww + s; val dort = gz * ww + gs
            fun wert(e: ByteArray, i: Int) = e[i].toInt() and 255
            p[0] = wert(bild.y, 2 * z * bild.w + 2 * s); p[1] = wert(bild.u, hier); p[2] = wert(bild.v, hier)
            if (abs(p[0] - wert(leer.y, 2 * gz * bild.w + 2 * gs)) > ANDERS[0] || abs(p[1] - wert(leer.u, dort)) > ANDERS[1] || abs(p[2] - wert(leer.v, dort)) > ANDERS[2]) {
                for (e in 0..2) zahl[e][p[e]]++
                n++
            }
        }
        if (n < max(20.0, 0.1 * (z1 - z0) * (s1 - s0))) return null
        fun stelle(h: IntArray, i: Int): Int { var summe = 0; var w = -1; while (summe <= i) summe += h[++w]; return w }
        return DoubleArray(3) { (stelle(zahl[it], (n - 1) / 2) + stelle(zahl[it], n / 2)) / 2.0 }
    }

    /** Mittlere Farbe aus mehreren Bildern desselben Punkts; null bei zu wenigen. */
    fun mitte(farben: List<DoubleArray>): DoubleArray? = if (farben.size < 3) null else DoubleArray(3) { e -> median(DoubleArray(farben.size) { farben[it][e] }) }

    /** Wer bei welchem Punkt vorn steht, soweit es an der Kleidung zu sehen ist. */
    class Seiten(
        /** Je Punkt 0 oder 1; 0 steht beim ersten Punkt vorn. null: nicht zu erkennen. */ val vorn: List<Int?>,
        /** Je Lücke zwischen Punkt k und k+1: Seiten gewechselt? null: unklar. */ val gewechselt: List<Boolean?>,
    )

    private fun streuung(x: List<DoubleArray?>): DoubleArray {
        val da = x.filterNotNull()
        if (da.size < 3) return MINDESTENS
        return DoubleArray(3) { e -> max(MINDESTENS[e], 1.05 * median(DoubleArray(da.size - 1) { abs(da[it + 1][e] - da[it][e]) })) }
    }

    private fun laenge(a: DoubleArray) = sqrt(a.sumOf { it * it })

    /**
     * Wie viel besser zwei verschiedene Farben vor und ab Punkt k passen als eine, und ob dabei beide Spieler getauscht haben.
     * Verglichen werden die Punkte von bis k mit den Punkten k bis bis (jeweils ausschließlich).
     */
    private fun gewinn(hinten: List<DoubleArray?>, vorn: List<DoubleArray?>, streu: Pair<DoubleArray, DoubleArray>, k: Int, von: Int, bis: Int): Pair<Double, Boolean> {
        var summe = 0.0; var weit = 0.0
        val bewegt = ArrayList<DoubleArray>()
        for ((x, s, richtung) in listOf(Triple(hinten, streu.first, 1), Triple(vorn, streu.second, -1))) {
            val a = x.subList(von, k).filterNotNull(); val b = x.subList(k, bis).filterNotNull()
            if (a.isEmpty() || b.isEmpty()) continue
            fun mitte(l: List<DoubleArray>) = DoubleArray(3) { e -> median(DoubleArray(l.size) { l[it][e] }) }
            fun kosten(l: List<DoubleArray>, m: DoubleArray) = l.sumOf { c -> min(DECKEL, 0.5 * (0..2).sumOf { e -> ((c[e] - m[e]) / s[e]).let { it * it } }) }
            val ma = mitte(a); val mb = mitte(b)
            summe += min(kosten(a, ma) + kosten(b, ma), kosten(a, mb) + kosten(b, mb)) - kosten(a, ma) - kosten(b, mb)
            weit = max(weit, laenge(DoubleArray(3) { (mb[it] - ma[it]) / s[it] }))
            bewegt += DoubleArray(3) { richtung * (mb[it] - ma[it]) / MINDESTENS[it] }
        }
        var getauscht = weit >= WEIT
        if (bewegt.size == 2) { // wer vorher vorn war, ist jetzt hinten: Beide Unterschiede zeigen in dieselbe Richtung
            val (klein, gross) = bewegt.sortedBy(::laenge)
            getauscht = getauscht && (0..2).sumOf { gross[it] * klein[it] } >= SPIEGEL * gross.sumOf { it * it }
        }
        return summe to getauscht
    }

    /**
     * hinten, vorn: Farbe des Oberteils je Punkt, null wenn nicht zu sehen. spielbeginn: Kann mit diesem Punkt ein Spiel beginnen
     * (Aufschlag von der Einstandseite)? Entscheidet, wenn Punkte am Wechsel nicht messbar sind. gezeigt: Der Nutzer hat auf
     * Bildern gezeigt, ob Spieler A bei diesem Punkt vorn steht. Das gilt immer, auch gegen die Farbe.
     */
    fun seiten(hinten: List<DoubleArray?>, vorn: List<DoubleArray?>, spielbeginn: List<Boolean>, gezeigt: List<Boolean?>? = null): Seiten {
        val n = hinten.size
        val gesagt = (0 until n).filter { gezeigt?.get(it) != null }
        val streu = streuung(hinten) to streuung(vorn)
        val funde = ArrayList<Int>()
        val gemessen = (0 until n).filter { hinten[it] != null || vorn[it] != null } // nur sie sagen etwas
        /** Vergleichspunkte um Lücke k; hinter dem nächsten Wechsel sind die Farben wieder andere. */
        fun um(k: Int): Pair<Int, Int> {
            val i = gemessen.binarySearch(k).let { if (it < 0) -it - 1 else it } // der erste ab k
            val von = if (i == 0) 0 else gemessen[max(0, i - FENSTER)]
            val bis = if (i == gemessen.size) n else gemessen[min(gemessen.size, i + FENSTER) - 1] + 1
            return max(von, funde.filter { it < k }.maxOrNull() ?: 0) to min(bis, funde.filter { it > k }.minOrNull() ?: n)
        }
        fun gewinn(k: Int, u: Pair<Int, Int> = um(k)) = gewinn(hinten, vorn, streu, k, u.first, u.second)
        while (true) {
            var bester = KLAR; var wo = 0
            for (k in 1 until n) {
                if (funde.any { abs(k - it) < KUERZESTENS }) continue
                val (g, getauscht) = gewinn(k)
                if (getauscht && g > bester) { bester = g; wo = k }
            }
            if (wo == 0) break
            funde += wo
        }
        funde.sort()
        if (funde.isEmpty()) {
            fun mitte(x: List<DoubleArray?>) = x.filterNotNull().let { l -> if (l.isEmpty()) null else DoubleArray(3) { e -> median(DoubleArray(l.size) { l[it][e] }) } }
            val f = mitte(hinten); val m = mitte(vorn)
            // Kein Wechsel gefunden: Das sagt nur etwas aus, wenn beide deutlich verschieden aussehen. Sonst gilt nur, was gezeigt ist
            if (f == null || m == null || (0..2).none { abs(f[it] - m[it]) > UNGLEICH[it] })
                return Seiten(List(n) { k -> gezeigt?.get(k)?.let { if (it == gezeigt[gesagt[0]]) 0 else 1 } }, List(max(0, n - 1)) { null })
        }
        for ((a, b) in gesagt.zipWithNext()) { // Stimmt die Zahl der Wechsel dazwischen nicht, fehlt einer oder ist einer zu viel
            val dazwischen = funde.filter { it in a + 1..b }
            if ((dazwischen.size % 2 == 1) == (gezeigt!![a] != gezeigt[b])) continue
            val frei = (a + 1..b).filter { k -> funde.all { abs(k - it) >= KUERZESTENS } }.ifEmpty { (a + 1..b).filter { it !in funde } }
            val dazu = frei.maxWithOrNull(compareBy({ gewinn(it).first }, { spielbeginn[it] }))
            val weg = dazwischen.minByOrNull { gewinn(it).first }
            if (weg != null && (dazu == null || gewinn(weg).first < KLAR - gewinn(dazu).first)) funde -= weg else funde += dazu!!
            funde.sort()
        }
        // Vor dem ersten und nach dem letzten Punkt, von dem man etwas weiß, ist alles möglich
        val von = min(gemessen.firstOrNull() ?: n, gesagt.firstOrNull() ?: n); val bis = max(gemessen.lastOrNull() ?: -1, gesagt.lastOrNull() ?: -1)
        val gewechselt = MutableList<Boolean?>(max(0, n - 1)) { if (it + 1 !in von + 1..bis || gewinn(it + 1).first > ZWEIFEL) null else false }
        val wer = MutableList<Int?>(n) { i -> if (i in von..bis) funde.count { it <= i } % 2 else null }
        for (k in funde) { // lag der Wechsel genau hier, oder passt er daneben fast genauso gut?
            val u = um(k)
            // Beginnt mit diesem Punkt kein Spiel, ist er vielleicht nur schlecht gemessen, oder der Punkt davor wurde übersehen
            val genug = gewinn(k, u).first - (if (spielbeginn[k]) KNAPP else DECKEL + 1e-6)
            var erste = k; var letzte = k
            while (erste - 1 > u.first && erste - 1 !in gesagt && gewinn(erste - 1, u).first >= genug) erste--
            while (letzte + 1 < u.second && letzte !in gesagt && gewinn(letzte + 1, u).first >= genug) letzte++
            val moeglich = if (erste == letzte) k else (erste..letzte).filter { spielbeginn[it] }.let { if (it.size == 1) it[0] else null }
            for (g in erste..letzte) gewechselt[g - 1] = if (moeglich == null) null else g == moeglich
            val davor = wer[erste - 1]; val danach = wer[letzte]
            for (i in erste until letzte) wer[i] = if (moeglich == null) null else if (i < moeglich) davor else danach
        }
        return Seiten(wer, gewechselt)
    }
}
