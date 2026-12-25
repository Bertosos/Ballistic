package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Punkte im Spiel, Aufschläger zuerst: 0 bis 3 = 0, 15, 30, 40; 4:3 und 3:4 = Vorteil; 3:3 = Einstand. Im Tiebreak einfach
 * gezählt. ziel: So viele Punkte braucht der Sieger mindestens, mit zwei Vorsprung; im Tiebreak 7, im Match-Tiebreak 10.
 */
data class Stand(val auf: Int, val rueck: Int, val tiebreak: Boolean = false, val ziel: Int = if (tiebreak) 7 else 4) {
    val vorbei get() = max(auf, rueck) >= ziel && abs(auf - rueck) >= 2

    val matchTiebreak get() = tiebreak && ziel == 10

    /** Aus der Sicht des anderen. */
    val umgekehrt get() = copy(auf = rueck, rueck = auf)

    fun nach(aufschlaeger: Boolean): Stand {
        val a = if (aufschlaeger) auf + 1 else auf
        val b = if (aufschlaeger) rueck else rueck + 1
        return if (!tiebreak && a == b && a >= 3) Stand(3, 3) else Stand(a, b, tiebreak, ziel)
    }

    companion object {
        /** Alle Stände, die es vor einem Punkt geben kann. */
        val ALLE = (0..4).flatMap { a -> (0..4).map { b -> Stand(a, b) } }.filter { !it.vorbei && (max(it.auf, it.rueck) < 4 || min(it.auf, it.rueck) == 3) }
    }
}

/** Ein Punkt nach dem Abgleich mit dem Spielstand. */
class Gewertet(
    val seite: Seite, // Aufschlagseite
    val aufschlaeger: Boolean, // hat er gewonnen?
    val spiel: Int, // laufende Nummer des Spiels ab 0
    val vorher: Stand,
    val bekannt: Boolean, // sonst ist vorher nur einer von mehreren möglichen Ständen
    val wahrscheinlich: Double, // so sicher ist der Gewinner über alle möglichen Spielstände
    val zaehlt: Boolean = true, // sonst war es wohl kein Punkt, sondern ein Fehlalarm der Aufschlagerkennung
    val fehlalarm: Double = 0.0, // Wahrscheinlichkeit dafür
    val fehlt: Int = 0, // so viele Punkte fehlen wohl direkt davor
    val vorn: Int? = null, // welcher Spieler nach dem Spielstand vorn steht; nur, wenn passe nach Spielern zählt
) {
    val gewinner get() = if (aufschlaeger) seite else seite.andere
    val nachher get() = vorher.nach(aufschlaeger)

    fun abSpiel(n: Int) = Gewertet(seite, aufschlaeger, spiel + n, vorher, bekannt, wahrscheinlich, zaehlt, fehlalarm, fehlt, vorn)
}

/**
 * Alle Punkte zusammen müssen einen gültigen Spielstand ergeben; das korrigiert unsichere (Port von fit_score in points.py).
 * Einzelne Punkte dürfen dabei Fehlalarme sein oder fehlen: Ein vermeintlicher Aufschlag von der anderen Seite beendet kein
 * Spiel, wenn er nicht dazu passt.
 */
object Spielstand {
    private const val P_FEHLT = 0.03 // so oft wird ein Punkt übersehen
    private const val P_REGEL = 0.02 // so oft wechseln die Seiten anders als nach jedem ungeraden Spiel, etwa am Satzende
    private const val P_KLEIDUNG = 1e-3 // so oft irrt sich die Kleidung, wenn sie sich festlegt
    private const val P_GESAGT = 1e-9 // der Nutzer dagegen praktisch nie
    private const val P_EINZELN = 0.3 // so oft ist ein einzelner Aufschlag, auf den kein Schlag folgt, ein Fehlalarm
    private const val P_FEHLALARM = 0.01 // sonst
    private const val AM_STUECK = 6 // mehr fehlen nie nacheinander; das reicht von jedem Spielstand bis in jede Hälfte des nächsten Spiels

    /** Wie wahrscheinlich ist dieser Punkt ein Fehlalarm, bevor der Spielstand mitredet? */
    fun verdacht(p: Punktvorschlag) = if (p.aufschlaege.size == 1 && p.ende.schlaege == 1) P_EINZELN else P_FEHLALARM

    /*
     * Knoten der Suche: Spielstand vor dem nächsten Punkt (18), seit dem letzten Wechsel der Aufschlagseite schon ein Spiel? (2),
     * Aufschlagseite (0 vorn), müssten die Spieler seit dem letzten gezählten Punkt gewechselt haben? (2), haben sie es laut
     * Kleidung? (0 nein, 1 ja, 2 unklar). Ist wichtig, welcher Spieler aufschlägt, stehen die für Spieler 1 noch einmal dahinter.
     */
    private val STAENDE = Stand.ALLE
    private val JE = STAENDE.size * 24
    private fun knoten(stand: Int, verdeckt: Int, seite: Int, soll: Int, ist: Int) = (((stand * 2 + verdeckt) * 2 + seite) * 2 + soll) * 3 + ist

    private const val WEG = -1 // Fehlalarm; sonst zwei Bits: Spiel vorbei, Aufschläger gewonnen
    /** Übergänge von einem Knoten: wohin, mit welcher Wahrscheinlichkeit und was dabei geschah. */
    private class Kanten {
        val nach = IntArray(5); val p = DoubleArray(5); val kosten = LongArray(5); val was = IntArray(5); var n = 0
        /** Die Kosten sind ganze Zahlen, damit gleich gute Folgen wirklich gleich gut sind und Python und Kotlin dieselbe wählen. */
        fun dazu(z: Int, w: Double, e: Int) { if (w > 0) { nach[n] = z; p[n] = w; kosten[n] = Math.rint(-ln(w) * 1e6).toLong(); was[n++] = e } }
    }

    private fun interface Netz { fun kanten(v: Int): Kanten }

    /**
     * Ein Punkt wird gespielt. Nach einem ungeraden Spiel wechseln Aufschläger und Seiten zugleich: Von der Kamera aus schlägt
     * weiter dieselbe Seite auf. Nach einem geraden Spiel wechselt die Aufschlagseite.
     */
    private fun Kanten.spiele(stand: Int, verdeckt: Int, seite: Int, soll: Int, ist: Int, wer: Int, spieler: Boolean, vorsprung: Stand?, gewonnen: Int, w: Double) {
        val s = STAENDE[stand].nach(gewonnen == 1)
        if (!s.vorbei) return dazu(wer * JE + knoten(STAENDE.indexOf(s), verdeckt, seite, soll, ist), w, gewonnen)
        val dann = if (spieler) 1 - wer else 0
        val beginn = dann * JE + if (vorsprung == null) 0 else STAENDE.indexOf(if (dann == 0) vorsprung else vorsprung.umgekehrt) * 24
        for (gleich in 0..1) dazu(beginn + knoten(0, gleich, if (gleich == 1) seite else 1 - seite, soll xor gleich, ist), w * if (verdeckt == gleich) P_REGEL else 1 - P_REGEL, gewonnen or 2)
    }

    private fun uebersehen(spieler: Boolean, vorsprung: Stand?) = Array(if (spieler) 2 * JE else JE) { v ->
        Kanten().apply { for (g in 0..1) spiele(v % JE / 24, v / 12 % 2, v / 6 % 2, v / 3 % 2, v % 3, v / JE, spieler, vorsprung, g, P_FEHLT / 2) }
    }
    private val einfach = uebersehen(false, null)
    private val nachSpielern = uebersehen(true, null)

    /** Alle Wege bis hierher: Kosten und Summe je Knoten und woher der beste kommt. */
    private class Schicht(private val knoten: Int) {
        val kosten = LongArray(knoten) { Long.MAX_VALUE }; val summe = DoubleArray(knoten)
        val von = IntArray(knoten); val was = IntArray(knoten); val runde = IntArray(knoten)

        fun weiter(ziel: Schicht, r: Int, netz: Netz) {
            for (v in 0 until knoten) if (kosten[v] != Long.MAX_VALUE) {
                val e = netz.kanten(v)
                for (i in 0 until e.n) {
                    val z = e.nach[i]; val c = kosten[v] + e.kosten[i]
                    if (c < ziel.kosten[z]) { ziel.kosten[z] = c; ziel.von[z] = v; ziel.was[z] = e.was[i]; ziel.runde[z] = r }
                    ziel.summe[z] += summe[v] * e.p[i]
                }
            }
        }
    }

    /**
     * auf: je Punkt Seite und Hälfte des Aufschlags. vorn: Wahrscheinlichkeit, dass der vordere Spieler gewonnen hat; 0 oder 1 steht
     * fest und wird nie überstimmt. anfang: Stand beim ersten Punkt; null, wenn er unbekannt ist oder nicht zur Hälfte passt.
     * gewechselt: je Lücke zwischen zwei Punkten, ob die Spieler die Seiten gewechselt haben (siehe [Kleidung]); null, wenn unklar.
     * verdacht: je Punkt, wie wahrscheinlich er ein Fehlalarm ist (siehe [verdacht]). gesagt: je Lücke, ob gewechselt dort vom Nutzer kommt.
     * vorsprung: Mit diesen Punkten beginnt jedes Spiel. sicher: anfang hat der Nutzer angegeben. Passt er nicht zur Hälfte, fehlt ein
     * Punkt davor. vorne: je Punkt, welcher Spieler vorn steht, etwa auf Bildern gezeigt; null, wo es offen ist. In anfang und
     * vorsprung kommt Spieler 0 zuerst. Ohne vorne ist das, wer den ersten Aufschlag schlägt.
     */
    fun passe(
        auf: List<Pair<Seite, Haelfte>>, vorn: List<Double>, anfang: Stand? = Stand(0, 0), gewechselt: List<Boolean?>? = null, verdacht: List<Double>? = null,
        gesagt: List<Boolean>? = null, vorsprung: Stand? = null, sicher: Boolean = false, vorne: List<Int?>? = null,
    ): List<Gewertet> {
        val n = auf.size
        if (n == 0) return emptyList()
        fun ist(k: Int) = when (gewechselt?.getOrNull(k)) { false -> 0; true -> 1; null -> 2 }
        val start = anfang?.takeIf { it in STAENDE && (sicher || ((it.auf + it.rueck) % 2 == 0) == (auf[0].second == Haelfte.EINSTAND)) }
        val spieler = vorsprung != null || vorne != null // sonst ist nur wichtig, dass der Aufschläger wechselt
        val alle = if (spieler) 2 * JE else JE
        val uebersehen = if (vorsprung != null) uebersehen(true, vorsprung) else if (spieler) nachSpielern else einfach

        val puffer = Kanten()
        /** Dieser Punkt zählt, oder er ist ein Fehlalarm. */
        fun punkt(k: Int): Netz {
            val seite = if (auf[k].first == Seite.VORN) 0 else 1
            val gerade = auf[k].second == Haelfte.EINSTAND
            val f = verdacht?.get(k) ?: 0.0
            val steht = vorne?.get(k)
            var p = if (seite == 0) vorn[k] else 1 - vorn[k]
            if (p > 0 && p < 1) p = p.coerceIn(1e-3, 1 - 1e-3)
            val danach = ist(k)
            val irrtum = if (k > 0 && gesagt?.get(k - 1) == true) P_GESAGT else P_KLEIDUNG
            return Netz { v ->
                puffer.n = 0
                val passt = if (steht == null || steht == (v / JE) xor (v / 6 % 2)) 1.0 else P_GESAGT
                val gesehen = v % 3; val soll = v / 3 % 2; val stand = v % JE / 24
                puffer.dazu(v - gesehen + if (gesehen == 2 || danach == 2) 2 else gesehen xor danach, f * passt, WEG)
                if (v / 6 % 2 == seite && ((STAENDE[stand].auf + STAENDE[stand].rueck) % 2 == 0) == gerade) {
                    val q = (1 - f) * passt * if (gesehen == 2 || gesehen == soll) 1.0 else irrtum
                    for (g in 0..1) puffer.spiele(stand, v / 12 % 2, seite, 0, danach, v / JE, spieler, vorsprung, g, q * if (g == 1) p else 1 - p)
                }
                puffer
            }
        }

        val runden = ArrayList<List<Schicht>>() // je Punkt: davor fehlen 0, 1, 2 ... Punkte
        var letzte = Schicht(alle)
        val erste = if (auf[0].first == Seite.VORN) 0 else 1
        // War der erste Aufschlag ein Fehlalarm von der anderen Seite, schlägt Spieler 1 auf
        for (seite in 0..1) for (wer in if (vorne != null) 0..1 else (seite xor erste).let { it..it }) {
            val beginnt = if (wer == 1) start?.umgekehrt else start
            for ((i, s) in STAENDE.withIndex()) if (beginnt == null || s == beginnt) for (h in 0..1)
                ((if (spieler) wer * JE else 0) + knoten(i, h, seite, 0, 0)).let { letzte.kosten[it] = 0; letzte.summe[it] = 1.0 }
        }
        for (k in 0 until n) {
            val r = arrayListOf(letzte)
            repeat(AM_STUECK) { r += Schicht(alle).also { z -> r.last().weiter(z, 0, { uebersehen[it] }) } }
            letzte = Schicht(alle)
            val netz = punkt(k)
            for ((m, s) in r.withIndex()) s.weiter(letzte, m, netz)
            val summe = letzte.summe.sum()
            for (v in letzte.summe.indices) letzte.summe[v] /= summe
            runden += r
        }

        // Zurück: der beste Weg, und über alle Wege, wie wahrscheinlich jeder Punkt ein Fehlalarm oder gewonnen war
        val stand = IntArray(n); val was = IntArray(n); val fehlt = IntArray(n); val spiele = IntArray(n); val werVorn = IntArray(n)
        val gewonnen = DoubleArray(n); val fehlalarm = DoubleArray(n)
        var v = letzte.kosten.indices.minBy { letzte.kosten[it] }
        var her = DoubleArray(alle) { 1.0 }
        for (k in n - 1 downTo 0) {
            val r = runden[k]
            was[k] = letzte.was[v]; fehlt[k] = letzte.runde[v]; v = letzte.von[v]; stand[k] = v % JE / 24; werVorn[k] = v / JE xor (v / 6 % 2)
            for (m in fehlt[k] downTo 1) { spiele[k] += r[m].was[v] shr 1; v = r[m].von[v] }
            var ja = 0.0; var nein = 0.0; var weg = 0.0
            val netz = punkt(k)
            var dahinter: DoubleArray? = null
            for (m in r.indices.reversed()) {
                val hier = DoubleArray(alle)
                for (q in 0 until alle) if (r[m].kosten[q] != Long.MAX_VALUE) {
                    val e = netz.kanten(q)
                    for (i in 0 until e.n) {
                        val x = e.p[i] * her[e.nach[i]]
                        hier[q] += x
                        if (e.was[i] == WEG) weg += r[m].summe[q] * x else if (e.was[i] and 1 == 1) ja += r[m].summe[q] * x else nein += r[m].summe[q] * x
                    }
                    dahinter?.let { d -> val u = uebersehen[q]; for (i in 0 until u.n) hier[q] += u.p[i] * d[u.nach[i]] }
                }
                dahinter = hier
            }
            val gross = dahinter!!.max()
            her = DoubleArray(alle) { dahinter[it] / gross }
            gewonnen[k] = if (ja + nein > 0) ja / (ja + nein) else 0.5
            fehlalarm[k] = weg / (ja + nein + weg)
            letzte = r[0]
        }

        var spiel = 0
        var bekannt = start != null
        var davor = -1
        return List(n) { k ->
            val zaehlt = was[k] != WEG
            spiel += spiele[k]
            if (zaehlt) {
                bekannt = bekannt || davor >= 0 && auf[davor].first != auf[k].first // neues Spiel, also 0:0
                davor = k
            }
            val sieg = if (zaehlt) was[k] and 1 == 1 else (if (auf[k].first == Seite.VORN) vorn[k] else 1 - vorn[k]) > 0.5
            Gewertet(auf[k].first, sieg, spiel, STAENDE[stand[k]], bekannt, if (sieg) gewonnen[k] else 1 - gewonnen[k], zaehlt, fehlalarm[k], fehlt[k], if (spieler) werVorn[k] else null)
                .also { if (zaehlt) spiel += was[k] shr 1 }
        }
    }
}
