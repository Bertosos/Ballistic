package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Punkte im Spiel, Aufschläger zuerst: 0 bis 3 = 0, 15, 30, 40; 4:3 und 3:4 = Vorteil; 3:3 = Einstand. Im Tiebreak einfach
 * gezählt, bis 7 mit zwei Punkten Vorsprung.
 */
data class Stand(val auf: Int, val rueck: Int, val tiebreak: Boolean = false) {
    val vorbei get() = max(auf, rueck) >= (if (tiebreak) 7 else 4) && abs(auf - rueck) >= 2

    fun nach(aufschlaeger: Boolean): Stand {
        val a = if (aufschlaeger) auf + 1 else auf
        val b = if (aufschlaeger) rueck else rueck + 1
        return if (!tiebreak && a == b && a >= 3) Stand(3, 3) else Stand(a, b, tiebreak)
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
) {
    val gewinner get() = if (aufschlaeger) seite else seite.andere
    val nachher get() = vorher.nach(aufschlaeger)
}

/** Alle Punkte zusammen müssen einen gültigen Spielstand ergeben; das korrigiert unsichere (Port von fit_score in points.py). */
object Spielstand {
    private data class Zustand(val stand: Stand, /** seit dem letzten Seitenwechsel des Aufschlags schon ein Spiel? */ val verdeckt: Boolean)
    private class Schritt(val von: Zustand, val nach: Zustand, val gewonnen: Boolean, val p: Double)
    private class Weg(val kosten: Double, val vorher: Zustand?, val gewonnen: Boolean)

    private fun passt(s: Stand, h: Haelfte) = ((s.auf + s.rueck) % 2 == 0) == (h == Haelfte.EINSTAND)

    /**
     * auf: je Punkt Seite und Hälfte des Aufschlags. vorn: Wahrscheinlichkeit, dass der vordere Spieler gewonnen hat; 0 oder 1 steht
     * fest und wird nie überstimmt. anfang: Stand beim ersten Punkt; null, wenn unbekannt.
     *
     * Nach einem ungeraden Spiel wechseln Aufschläger und Seiten zugleich: Von der Kamera aus schlägt weiter dieselbe Seite auf,
     * das Spielende ist unsichtbar. Nach einem geraden Spiel wechselt die Aufschlagseite.
     *
     * gewechselt: je Lücke zwischen zwei Punkten, ob die Spieler die Seiten gewechselt haben (siehe [Kleidung]); null, wenn unklar.
     */
    fun passe(auf: List<Pair<Seite, Haelfte>>, vorn: List<Double>, anfang: Stand? = Stand(0, 0), gewechselt: List<Boolean?>? = null): List<Gewertet> {
        val n = auf.size
        if (n == 0) return emptyList()
        val erste = LinkedHashMap<Zustand, Weg>()
        for (s in Stand.ALLE) if (passt(s, auf[0].second) && (anfang == null || s == anfang)) for (v in listOf(false, true)) erste[Zustand(s, v)] = Weg(0.0, null, false)
        if (erste.isEmpty()) return passe(auf, vorn, null, gewechselt)
        val tafel = arrayListOf(erste)
        val schritte = ArrayList<List<Schritt>>()
        for (k in 0 until n) {
            val seite = auf[k].first
            var p = if (seite == Seite.VORN) vorn[k] else 1 - vorn[k]
            if (p > 0 && p < 1) p = p.coerceIn(1e-3, 1 - 1e-3)
            val folgt = auf.getOrNull(k + 1)
            val gleich = folgt == null || folgt.first == seite
            val wechsel = gewechselt?.getOrNull(k)
            val erlaubte = ArrayList<Schritt>()
            val schritt = LinkedHashMap<Zustand, Weg>()
            for ((z, w) in tafel.last()) for (gewonnen in listOf(true, false)) {
                val q = if (gewonnen) p else 1 - p
                if (q == 0.0) continue
                val kosten = w.kosten - ln(q)
                val s = z.stand.nach(gewonnen)
                val neu: Zustand
                val erlaubt: Boolean
                if (s.vorbei) {
                    neu = Zustand(Stand(0, 0), gleich)
                    // gleiche Seite: erst ein Spiel seit dem Wechsel; andere Seite: das zweite ist zu Ende. Sind die Spieler zu
                    // erkennen, zählt nur, wer jetzt aufschlägt: der andere, also gleiche Seite und Seitenwechsel oder keins von beiden
                    erlaubt = folgt == null || folgt.second == Haelfte.EINSTAND && (if (wechsel == null) z.verdeckt != gleich else wechsel == gleich)
                } else {
                    neu = Zustand(s, z.verdeckt)
                    erlaubt = folgt == null || gleich && wechsel != true && passt(s, folgt.second)
                }
                if (erlaubt) erlaubte += Schritt(z, neu, gewonnen, q)
                val bisher = schritt[neu]
                if (erlaubt && (bisher == null || kosten < bisher.kosten)) schritt[neu] = Weg(kosten, z, gewonnen)
            }
            if (schritt.isEmpty()) { // passt nicht zum nächsten Punkt (einer übersehen oder zu viel): dort neu beginnen
                val neuesSpiel = !gleich || wechsel == true // andere Seite oder anderer Spieler: Da beginnt auf jeden Fall ein Spiel
                val kopf = passe(auf.subList(0, k + 1), vorn.subList(0, k + 1), anfang, gewechselt?.subList(0, k))
                val rest = passe(auf.subList(k + 1, n), vorn.subList(k + 1, n), if (neuesSpiel) Stand(0, 0) else null, gewechselt?.subList(k + 1, n - 1))
                return kopf + rest.map { Gewertet(it.seite, it.aufschlaeger, it.spiel + kopf.last().spiel + 1, it.vorher, it.bekannt, it.wahrscheinlich) }
            }
            tafel += schritt
            schritte += erlaubte
        }
        var z = tafel.last().minBy { it.value.kosten }.key
        val weg = ArrayList<Pair<Stand, Boolean>>()
        for (k in n downTo 1) {
            val w = tafel[k].getValue(z)
            z = w.vorher!!
            weg += z.stand to w.gewonnen
        }
        weg.reverse()
        val p = gewonnen(erste.keys, schritte)
        var spiel = 0
        var bekannt = anfang != null
        return weg.mapIndexed { k, (vorher, gewonnen) ->
            if (k > 0 && vorher == Stand(0, 0)) spiel++
            bekannt = bekannt || k > 0 && auf[k].first != auf[k - 1].first // neues Spiel, also 0:0
            Gewertet(auf[k].first, gewonnen, spiel, vorher, bekannt, if (gewonnen) p[k] else 1 - p[k])
        }
    }

    /** Vorwärts und rückwärts über alle erlaubten Folgen: Wie wahrscheinlich hat der Aufschläger jeden Punkt gewonnen? */
    private fun gewonnen(erste: Set<Zustand>, schritte: List<List<Schritt>>): DoubleArray {
        fun normiert(m: Map<Zustand, Double>, durch: Double) = m.mapValues { it.value / durch }
        val hin = arrayListOf(erste.associateWith { 1.0 })
        for (e in schritte) {
            val neu = HashMap<Zustand, Double>()
            for (s in e) neu.merge(s.nach, (hin.last()[s.von] ?: 0.0) * s.p, Double::plus)
            hin += normiert(neu, neu.values.sum())
        }
        var her: Map<Zustand, Double> = hin.last().mapValues { 1.0 }
        val aus = DoubleArray(schritte.size)
        for (k in schritte.indices.reversed()) {
            var ja = 0.0; var nein = 0.0
            val neu = HashMap<Zustand, Double>()
            for (s in schritte[k]) {
                val v = s.p * (her[s.nach] ?: 0.0)
                neu.merge(s.von, v, Double::plus)
                val w = (hin[k][s.von] ?: 0.0) * v
                if (s.gewonnen) ja += w else nein += w
            }
            her = normiert(neu, neu.values.max())
            aus[k] = ja / (ja + nein)
        }
        return aus
    }
}
