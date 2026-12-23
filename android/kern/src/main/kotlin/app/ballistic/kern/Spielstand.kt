package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** Punkte im Spiel, Aufschläger zuerst: 0 bis 3 = 0, 15, 30, 40; 4:3 und 3:4 = Vorteil; 3:3 = Einstand. */
data class Stand(val auf: Int, val rueck: Int) {
    val vorbei get() = max(auf, rueck) >= 4 && abs(auf - rueck) >= 2

    fun nach(aufschlaeger: Boolean): Stand {
        val a = if (aufschlaeger) auf + 1 else auf
        val b = if (aufschlaeger) rueck else rueck + 1
        return if (a == b && a >= 3) Stand(3, 3) else Stand(a, b)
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
) {
    val gewinner get() = if (aufschlaeger) seite else seite.andere
    val nachher get() = vorher.nach(aufschlaeger)
}

/** Alle Punkte zusammen müssen einen gültigen Spielstand ergeben; das korrigiert unsichere (Port von fit_score in points.py). */
object Spielstand {
    private data class Zustand(val stand: Stand, /** seit dem letzten Seitenwechsel des Aufschlags schon ein Spiel? */ val verdeckt: Boolean)
    private class Weg(val kosten: Double, val vorher: Zustand?, val gewonnen: Boolean)

    private fun passt(s: Stand, h: Haelfte) = ((s.auf + s.rueck) % 2 == 0) == (h == Haelfte.EINSTAND)

    /**
     * auf: je Punkt Seite und Hälfte des Aufschlags. vorn: Wahrscheinlichkeit, dass der vordere Spieler gewonnen hat; 0 oder 1 steht
     * fest und wird nie überstimmt. anfang: Stand beim ersten Punkt; null, wenn unbekannt.
     *
     * Nach einem ungeraden Spiel wechseln Aufschläger und Seiten zugleich: Von der Kamera aus schlägt weiter dieselbe Seite auf,
     * das Spielende ist unsichtbar. Nach einem geraden Spiel wechselt die Aufschlagseite.
     */
    fun passe(auf: List<Pair<Seite, Haelfte>>, vorn: List<Double>, anfang: Stand? = Stand(0, 0)): List<Gewertet> {
        val n = auf.size
        if (n == 0) return emptyList()
        val erste = LinkedHashMap<Zustand, Weg>()
        for (s in Stand.ALLE) if (passt(s, auf[0].second) && (anfang == null || s == anfang)) for (v in listOf(false, true)) erste[Zustand(s, v)] = Weg(0.0, null, false)
        if (erste.isEmpty()) return passe(auf, vorn, null)
        val tafel = arrayListOf(erste)
        for (k in 0 until n) {
            val seite = auf[k].first
            var p = if (seite == Seite.VORN) vorn[k] else 1 - vorn[k]
            if (p > 0 && p < 1) p = p.coerceIn(1e-3, 1 - 1e-3)
            val folgt = auf.getOrNull(k + 1)
            val schritt = LinkedHashMap<Zustand, Weg>()
            for ((z, w) in tafel.last()) for (gewonnen in listOf(true, false)) {
                val q = if (gewonnen) p else 1 - p
                if (q == 0.0) continue
                val kosten = w.kosten - ln(q)
                val s = z.stand.nach(gewonnen)
                val neu: Zustand
                val erlaubt: Boolean
                if (s.vorbei) {
                    val gleich = folgt == null || folgt.first == seite
                    neu = Zustand(Stand(0, 0), gleich)
                    // gleiche Seite: erst ein Spiel seit dem Wechsel; andere Seite: das zweite ist zu Ende
                    erlaubt = folgt == null || folgt.second == Haelfte.EINSTAND && z.verdeckt != gleich
                } else {
                    neu = Zustand(s, z.verdeckt)
                    erlaubt = folgt == null || folgt.first == seite && passt(s, folgt.second)
                }
                val bisher = schritt[neu]
                if (erlaubt && (bisher == null || kosten < bisher.kosten)) schritt[neu] = Weg(kosten, z, gewonnen)
            }
            if (schritt.isEmpty()) { // passt nicht zum nächsten Punkt (einer übersehen oder zu viel): dort neu beginnen
                val wechsel = folgt!!.first != seite // die andere Seite schlägt auf: Da beginnt auf jeden Fall ein Spiel
                val kopf = passe(auf.subList(0, k + 1), vorn.subList(0, k + 1), anfang)
                val rest = passe(auf.subList(k + 1, n), vorn.subList(k + 1, n), if (wechsel) Stand(0, 0) else null)
                return kopf + rest.map { Gewertet(it.seite, it.aufschlaeger, it.spiel + kopf.last().spiel + 1, it.vorher, it.bekannt) }
            }
            tafel += schritt
        }
        var z = tafel.last().minBy { it.value.kosten }.key
        val weg = ArrayList<Pair<Stand, Boolean>>()
        for (k in n downTo 1) {
            val w = tafel[k].getValue(z)
            z = w.vorher!!
            weg += z.stand to w.gewonnen
        }
        weg.reverse()
        var spiel = 0
        var bekannt = anfang != null
        return weg.mapIndexed { k, (vorher, gewonnen) ->
            if (k > 0 && vorher == Stand(0, 0)) spiel++
            bekannt = bekannt || k > 0 && auf[k].first != auf[k - 1].first // neues Spiel, also 0:0
            Gewertet(auf[k].first, gewonnen, spiel, vorher, bekannt)
        }
    }
}
