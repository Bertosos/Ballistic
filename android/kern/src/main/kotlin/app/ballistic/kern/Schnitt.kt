package app.ballistic.kern

import kotlin.math.max
import kotlin.math.min

/**
 * Welche Teile des Videos ohne Pausen übrig bleiben, in Sekunden. Im Zweifel länger: Ein verlorener Punkt ist schlimmer als ein
 * paar Sekunden zu viel. Deshalb zählt nicht das vermutete Punktende, sondern der letzte Schlag, auch wenn er schon nach dem Punkt war.
 */
object Schnitt {
    private const val VORLAUF = 2.0 // s vor dem Aufschlag
    private const val NACHLAUF = 3.0 // s nach dem letzten Schlag
    private const val NACH_FEHLER = 2.5 // s nach einem Aufschlag, dem noch einer folgt
    private const val LUECKE = 1.5 // s; kürzere Pausen bleiben drin
    private const val BALLWECHSEL = 4 // Schläge ohne erkannten Aufschlag: Das war wohl trotzdem ein Punkt

    private fun schlaege(ball: List<Ballkontakt>) = ball.filter { !it.aufsprung }.map { it.t }

    /** Letzter Schlag des Ballwechsels, der bei t beginnt; danach ist länger Ruhe. */
    private fun letzter(schlaege: List<Double>, t: Double, bis: Double): Double {
        val s = listOf(t) + schlaege.filter { it > t && it < bis - 0.05 }
        return s[Gewinnersuche.bisPause(s) - 1]
    }

    /** Ein einzelner Punkt ab dem Aufschlag, mit dem er gespielt wurde. */
    fun punkt(zeilen: List<Punktzeile>, nr: Int, ball: List<Ballkontakt>, dauer: Double): ClosedFloatingPointRange<Double> {
        val p = zeilen[nr].punkt
        val t = p.aufschlaege.last()
        val bis = zeilen.getOrNull(nr + 1)?.punkt?.t ?: dauer
        val ende = max(p.ende.t, letzter(schlaege(ball), t, bis)) + NACHLAUF
        return max(0.0, t - VORLAUF)..min(ende, min(dauer, max(t + 1, bis - 0.5)))
    }

    fun ohnePausen(zeilen: List<Punktzeile>, ball: List<Ballkontakt>, dauer: Double): List<ClosedFloatingPointRange<Double>> {
        val teile = ArrayList<ClosedFloatingPointRange<Double>>()
        for ((i, z) in zeilen.withIndex()) if (z.gewertet != null) {
            for (t in z.punkt.aufschlaege.dropLast(1)) teile += max(0.0, t - VORLAUF)..min(dauer, t + NACH_FEHLER)
            teile += punkt(zeilen, i, ball, dauer)
        }
        // Ballwechsel ohne erkannten Aufschlag. Beim Zuspielen der Bälle ist das Tempo nicht messbar, deshalb zählt nur, was eines
        // hat. Was der Nutzer nicht zählt, bleibt weg.
        val weg = zeilen.indices.filter { zeilen[it].gewertet == null }.map { punkt(zeilen, it, ball, dauer) }
        var rest = schlaege(ball.filter { it.kmh != null }).filter { t -> (teile + weg).none { t in it } }
        while (rest.isNotEmpty()) {
            val n = Gewinnersuche.bisPause(rest)
            if (n >= BALLWECHSEL) teile += max(0.0, rest[0] - 2 * VORLAUF)..min(dauer, rest[n - 1] + NACHLAUF)
            rest = rest.drop(n)
        }
        return verbinde(teile)
    }

    internal fun verbinde(teile: List<ClosedFloatingPointRange<Double>>): List<ClosedFloatingPointRange<Double>> {
        val aus = ArrayList<ClosedFloatingPointRange<Double>>()
        for (t in teile.sortedBy { it.start }) {
            val vor = aus.lastOrNull()
            if (vor != null && t.start - vor.endInclusive < LUECKE) aus[aus.size - 1] = vor.start..max(vor.endInclusive, t.endInclusive)
            else aus += t
        }
        return aus
    }
}
