package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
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
    private const val NEU = 3.0 // so viel kostet die erste Messung eines Spielers auf einer Seite: Womit sie zu vergleichen wäre, fehlt noch
    private const val ZULETZT = 3 // so viele Messungen davor oder danach zeigen, wie ein Spieler auf einer Seite gerade aussieht; das Licht ändert sich
    private const val FENSTER = 6 // so viele gemessene Punkte vor und nach einem Wechsel werden verglichen, ob wirklich beide getauscht haben
    private const val WEIT = 3.0 // Streuungen; so weit müssen die Farben vor und nach dem Wechsel auseinanderliegen
    private const val GLEICH = 1.0 // Streuungen; so nah beieinander sehen beide gleich aus
    private const val SPIEGEL = 0.2 // was hinten heller wird, muss vorn dunkler werden; sonst war es das Licht oder ein neues Hemd
    /** Kosten vor einem Punkt für Bleiben und Wechseln: wo ein neues Spiel beginnen kann und sonst (ein Punkt fehlt, Tiebreak). */
    private val MOEGLICH = doubleArrayOf(-ln(0.8), -ln(0.2))
    private val SELTEN = doubleArrayOf(0.0, 6.0)
    private const val KUERZESTENS = 4 // Punkte; so lange bleibt jeder mindestens auf seiner Seite
    private const val SICHER = 0.95 // so wahrscheinlich muss sein, wer vorn steht und ob gewechselt wurde, sonst bleibt es offen
    private const val FEST = 1000.0 // was der Nutzer gezeigt hat, wiegt schwerer als alle Farben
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
    private fun mal(a: DoubleArray, b: DoubleArray) = (0..2).sumOf { a[it] * b[it] }
    private fun mitteAus(l: List<DoubleArray>) = if (l.size == 1) l[0] else DoubleArray(3) { e -> median(DoubleArray(l.size) { l[it][e] }) }
    private fun halb(a: DoubleArray, b: DoubleArray): Double { var s = 0.0; for (e in 0..2) { val d = a[e] - b[e]; s += d * d }; return 0.5 * s }
    private fun abHier(wer: IntArray, k: Int) = IntArray(wer.size) { if (it < k) wer[it] else 1 - wer[it] }

    /** Vom Nutzer gezeigt: bei diesem Punkt steht dieser vorn. */
    private class Gezeigt(val punkt: Int, val wer: Int)

    /**
     * Wie schlecht passen die Farben dazu, dass wer(k) bei Punkt k vorn steht? Jede wird aus den letzten desselben Spielers auf
     * derselben Seite vorhergesagt. So kostet ein Wechsel wenig, wenn danach alles wieder aussieht wie schon einmal.
     */
    private fun kosten(farben: List<List<DoubleArray?>>, wechsel: List<DoubleArray>, wer: IntArray, gezeigt: List<Gezeigt>): Double {
        var summe = FEST * gezeigt.count { wer[it.punkt] != it.wer }
        for (k in 1 until wer.size) summe += wechsel[k][if (wer[k] != wer[k - 1]) 1 else 0]
        for (x in farben) {
            val davor = Array(2) { ArrayList<DoubleArray>() }
            for (k in wer.indices) {
                val c = x[k] ?: continue
                val l = davor[wer[k]]
                summe += if (l.isEmpty()) NEU else min(DECKEL, halb(c, mitteAus(l)))
                if (l.size == ZULETZT) l.removeAt(0)
                l += c
            }
        }
        return Math.rint(summe * 1e6) / 1e6
    }

    /** Haben beide getauscht, als vor Punkt k gewechselt wurde? Sonst war es das Licht oder ein neues Hemd. */
    private fun beideGetauscht(farben: List<List<DoubleArray?>>, wer: IntArray, k: Int): Boolean {
        val von = (k - 1 downTo 1).firstOrNull { wer[it] != wer[it - 1] } ?: 0
        val bis = (k + 1 until wer.size).firstOrNull { wer[it] != wer[it - 1] } ?: wer.size
        val bewegt = farben.mapIndexedNotNull { i, x ->
            val a = x.subList(von, k).filterNotNull().takeLast(FENSTER); val b = x.subList(k, bis).filterNotNull().take(FENSTER)
            if (a.isEmpty() || b.isEmpty()) null else { val ma = mitteAus(a); val mb = mitteAus(b); DoubleArray(3) { (if (i == 0) 1 else -1) * (mb[it] - ma[it]) } }
        }
        if (bewegt.isEmpty()) return true
        val klein = bewegt.minBy(::laenge); val gross = bewegt.maxBy(::laenge)
        // Wer vorher vorn war, ist jetzt hinten: Beide Unterschiede zeigen in dieselbe Richtung
        return laenge(gross) >= WEIT && (bewegt.size < 2 || mal(gross, klein) >= SPIEGEL * mal(gross, gross))
    }

    /** Womit die Suche beginnt: alle Punkte gleich, oder nach der Richtung geteilt, in der sich die Farben am meisten unterscheiden. */
    private fun anfaenge(farben: List<List<DoubleArray?>>): List<IntArray> {
        val n = farben[0].size
        val aus = arrayListOf(IntArray(n))
        val x = farben.mapIndexed { i, l ->
            val da = l.filterNotNull()
            if (da.isEmpty()) l else mitteAus(da).let { m -> l.map { c -> c?.let { DoubleArray(3) { e -> (if (i == 0) 1 else -1) * (it[e] - m[e]) } } } }
        }
        val alle = x.flatMap { it.filterNotNull() }
        if (alle.size < 2) return aus
        var v = DoubleArray(3) { 1.0 }
        repeat(50) { // Hauptrichtung
            val w = DoubleArray(3)
            for (c in alle) { val p = mal(c, v); for (e in 0..2) w[e] += c[e] * p }
            val l = laenge(w)
            if (l < 1e-12) return aus
            v = DoubleArray(3) { w[it] / l }
        }
        val wert = List(n) { k -> x.mapNotNull { l -> l[k]?.let { mal(it, v) } }.let { if (it.isEmpty()) null else it.sum() / it.size } }
        val s = wert.filterNotNull().sorted()
        if (s.size < 2) return aus
        fun streut(l: List<Double>): Double { val m = l.sum() / l.size; return l.sumOf { (it - m) * (it - m) } }
        val teil = (1 until s.size).minBy { streut(s.subList(0, it)) + streut(s.subList(it, s.size)) }
        val grenze = (s[teil - 1] + s[teil]) / 2
        var letzter = 0
        aus += IntArray(n) { k -> wert[k]?.let { letzter = if (it > grenze) 1 else 0 }; letzter }
        return aus
    }

    /** Je Punkt, wie schlecht seine Farben zu Spieler 0 und 1 vorn passen, verglichen mit denselben kurz davor und kurz danach. */
    private fun belege(farben: List<List<DoubleArray?>>, wer: IntArray, gezeigt: List<Gezeigt>): Array<DoubleArray> {
        val aus = Array(wer.size) { DoubleArray(2) }
        for (x in farben) for (g in 0..1) {
            val i = wer.indices.filter { x[it] != null && wer[it] == g }
            for (k in wer.indices) {
                val c = x[k] ?: continue
                val davor = i.filter { it < k }.takeLast(ZULETZT); val danach = i.filter { it > k }.take(ZULETZT)
                val nah = listOf(davor, danach).filter { it.isNotEmpty() }.map { l -> mitteAus(l.map { x[it]!! }) }
                aus[k][g] += if (nah.isEmpty()) NEU else min(DECKEL, nah.minOf { halb(c, it) })
            }
        }
        for (z in gezeigt) aus[z.punkt][1 - z.wer] += FEST
        return aus
    }

    private fun plus(a: Double, b: Double): Double { val m = max(a, b); return m + ln(exp(a - m) + exp(b - m)) }
    private fun anteil(a: Double, b: Double) = 1 / (1 + exp((a - b).coerceIn(-700.0, 700.0))) // von b

    /** Über alle Möglichkeiten: je Punkt, wie wahrscheinlich 1 vorn steht, und je Lücke, wie wahrscheinlich gewechselt wurde. */
    private fun wahrscheinlich(beleg: Array<DoubleArray>, wechsel: List<DoubleArray>): Pair<DoubleArray, DoubleArray> {
        val n = beleg.size
        val hin = Array(n) { k -> DoubleArray(2) { -beleg[k][it] } }; val her = Array(n) { DoubleArray(2) }
        for (k in 1 until n) for (g in 0..1) hin[k][g] += plus(hin[k - 1][g] - wechsel[k][0], hin[k - 1][1 - g] - wechsel[k][1])
        fun ab(k: Int, g: Int) = her[k][g] - beleg[k][g]
        for (k in n - 2 downTo 0) for (g in 0..1) her[k][g] = plus(ab(k + 1, g) - wechsel[k + 1][0], ab(k + 1, 1 - g) - wechsel[k + 1][1])
        val eins = DoubleArray(n) { anteil(hin[it][0] + her[it][0], hin[it][1] + her[it][1]) }
        fun luecke(k: Int, g: Int) = plus(hin[k][0] + ab(k + 1, g) - wechsel[k + 1][g], hin[k][1] + ab(k + 1, 1 - g) - wechsel[k + 1][g])
        return eins to DoubleArray(n - 1) { anteil(luecke(it, 0), luecke(it, 1)) }
    }

    /** Wer bei welchem Punkt vorn steht (0 oder 1), damit die Farben am besten passen. bisher: So sah es ohne die Bilder aus. */
    private fun suche(farben: List<List<DoubleArray?>>, wechsel: List<DoubleArray>, gezeigt: List<Gezeigt>, bisher: IntArray? = null): IntArray {
        val n = farben[0].size
        var bester = IntArray(n); var wenigste = Double.POSITIVE_INFINITY
        for (anfang in listOfNotNull(bisher) + anfaenge(farben)) {
            var wer = anfang; var preis: Double; var frei = wechsel
            val verboten = HashSet<Int>()
            while (true) {
                preis = Double.POSITIVE_INFINITY
                while (true) { // Punkte neu zuordnen, dann alles ab einem Punkt vertauschen, solange es besser passt
                    val neu = wahrscheinlich(belege(farben, wer, gezeigt), frei).first.let { p -> IntArray(n) { if (p[it] > 0.5) 1 else 0 } }
                    var gut = wer; var klein = kosten(farben, frei, wer, gezeigt)
                    for (k in -1 until n) { val w = if (k < 0) neu else abHier(wer, k); val c = kosten(farben, frei, w, gezeigt); if (c < klein) { klein = c; gut = w } }
                    if (klein >= preis - 1e-6) break
                    wer = gut; preis = klein
                }
                val falsch = if (gezeigt.isNotEmpty()) null else (1 until n).firstOrNull { wer[it] != wer[it - 1] && it !in verboten && !beideGetauscht(farben, wer, it) }
                if (falsch == null) break
                verboten += falsch
                frei = wechsel.mapIndexed { k, w -> if (k in verboten) doubleArrayOf(0.0, FEST) else w }
                wer = abHier(wer, falsch)
            }
            if (preis < wenigste - 1e-6) { bester = wer; wenigste = preis }
        }
        return bester
    }

    /**
     * hinten, vorn: Farbe des Oberteils je Punkt, null wenn nicht zu sehen. spielbeginn: Kann mit diesem Punkt ein Spiel beginnen
     * (Aufschlag von der Einstandseite, und die Spieler haben gewechselt, also von derselben Seite wie zuletzt)? Entscheidet, wenn
     * Punkte am Wechsel nicht messbar sind. gezeigt: Der Nutzer hat auf Bildern gezeigt, ob Spieler A bei diesem Punkt vorn steht.
     * Das gilt immer, auch gegen die Farbe.
     */
    fun seiten(hinten: List<DoubleArray?>, vorn: List<DoubleArray?>, spielbeginn: List<Boolean>, gezeigt: List<Boolean?>? = null): Seiten {
        val n = hinten.size
        if (n == 0) return Seiten(emptyList(), emptyList())
        val gesagt = gezeigt.orEmpty().withIndex().filter { it.value != null }.map { Gezeigt(it.index, if (it.value!!) 1 else 0) }
        var wechsel = List(n) { if (spielbeginn[it]) MOEGLICH else SELTEN }
        val farben = listOf(hinten, vorn).map { l -> val s = streuung(l); l.map { c -> c?.let { DoubleArray(3) { e -> it[e] / s[e] } } } }
        var wer = suche(farben, wechsel, emptyList())
        if (wer.all { it == wer[0] }) { // Kein Wechsel zu sehen: Das sagt nur etwas aus, wenn beide deutlich verschieden aussehen
            val (f, m) = listOf(hinten, vorn).map { l -> l.filterNotNull().let { if (it.isEmpty()) null else mitteAus(it) } }
            if (f == null || m == null || (0..2).none { abs(f[it] - m[it]) > UNGLEICH[it] }) // an der Farbe nicht zu unterscheiden: Es gilt nur, was gezeigt ist
                return Seiten(List(n) { k -> gesagt.find { it.punkt == k }?.let { if (it.wer == gesagt[0].wer) 0 else 1 } }, List(n - 1) { null })
        }
        if (gesagt.isNotEmpty()) {
            wer = suche(farben, wechsel, gesagt, wer)
            val gleich = farben.all { x ->
                val (a, b) = List(2) { g -> x.filterIndexed { k, c -> c != null && wer[k] == g }.filterNotNull() }
                a.isEmpty() || b.isEmpty() || mitteAus(a).let { ma -> mitteAus(b).let { mb -> laenge(DoubleArray(3) { ma[it] - mb[it] }) } } < GLEICH
            }
            if (gleich) wechsel = List(n) { SELTEN } // Die Farben zeigen nichts von dem, was der Nutzer sagt: Gewechselt wurde nur, wo er es zeigt
        }
        val (eins, getauscht) = wahrscheinlich(belege(farben, wer, gesagt), wechsel)
        fun klar(p: Double) = if (p > 1 - SICHER && p < SICHER) null else p > 0.5
        val aus = MutableList(n) { klar(eins[it])?.let { q -> if (q) 1 else 0 } }
        val gewechselt = MutableList(n - 1) { klar(getauscht[it]) }
        val bekannt = (0 until n).filter { k -> hinten[k] != null || vorn[k] != null || gesagt.any { it.punkt == k } }
        for ((a, b) in bekannt.zipWithNext()) { // dazwischen ist niemand gemessen
            if (b == a + 1 || aus[a] == null || aus[b] == null) continue
            if (aus[a] == aus[b] && b - a <= KUERZESTENS) for (k in a until b) { aus[k] = aus[a]; gewechselt[k] = false }
            else if (aus[a] != aus[b] && (a until b).none { gewechselt[it] == true }) for (k in a until b) { if (k > a) aus[k] = null; gewechselt[k] = null } // irgendwo hier, aber wo?
        }
        // Vor dem ersten und nach dem letzten Punkt, von dem man etwas weiß, ist alles möglich
        val von = bekannt.firstOrNull() ?: n; val bis = bekannt.lastOrNull() ?: -1
        for (k in 0 until n) if (k !in von..bis) aus[k] = null
        for (k in 0 until n - 1) if (k !in von until bis) gewechselt[k] = null
        val erster = aus.firstNotNullOfOrNull { it } ?: 0
        return Seiten(aus.map { it?.xor(erster) }, gewechselt)
    }
}
