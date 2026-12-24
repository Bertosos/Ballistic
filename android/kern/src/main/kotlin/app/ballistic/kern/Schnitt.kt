package app.ballistic.kern

import kotlin.math.max
import kotlin.math.min

/**
 * Was ins geschnittene Video kommt. vorlauf: Sekunden vor dem Aufschlag oder Schlag; nachlauf: Sekunden nach dem Ende, bei
 * Punkten eine Sekunde nach dem letzten Schlag (dann ist der Ball aufgesprungen), bei Schlägen der Aufsprung.
 */
data class Schnittregel(val vorlauf: Double = 2.0, val nachlauf: Double = 2.0, /** auch Fehlversuche vor dem Aufschlag, mit dem gespielt wurde */ val fehlaufschlaege: Boolean = true)

/**
 * Welche Teile des Videos übrig bleiben, in Sekunden. Im Zweifel länger: Ein verlorener Punkt ist schlimmer als ein paar
 * Sekunden zu viel. Deshalb zählt nicht das vermutete Punktende, sondern der letzte Schlag, auch wenn er schon nach dem Punkt war.
 */
object Schnitt {
    private const val AUFSPRUNG = 1.0 // s nach dem letzten Schlag
    private const val NACH_FEHLER = 0.5 // s nach einem Aufschlag, dem noch einer folgt; dazu kommt der Nachlauf
    private const val LUECKE = 1.5 // s; kürzere Pausen bleiben drin
    private const val BALLWECHSEL = 4 // Schläge ohne erkannten Aufschlag: Das war wohl trotzdem ein Punkt
    private const val MAX_FLUG = 2.0 // s; so lange dauert ein Schlag höchstens, wenn weder Aufsprung noch Rückschlag zu sehen ist
    private const val MIND_FLUG = 0.3 // s, für Bälle ins Netz

    private fun schlaege(ball: List<Ballkontakt>) = ball.filter { !it.aufsprung }.map { it.t }

    /** Letzter Schlag des Ballwechsels, der bei t beginnt; danach ist länger Ruhe. */
    private fun letzter(schlaege: List<Double>, t: Double, bis: Double): Double {
        val s = listOf(t) + schlaege.filter { it > t && it < bis - 0.05 }
        return s[Gewinnersuche.bisPause(s) - 1]
    }

    /** Ein einzelner Punkt ab dem Aufschlag, mit dem er gespielt wurde. */
    fun punkt(zeilen: List<Punktzeile>, nr: Int, ball: List<Ballkontakt>, dauer: Double, regel: Schnittregel = Schnittregel()): ClosedFloatingPointRange<Double> {
        val p = zeilen[nr].punkt
        val t = p.aufschlaege.last()
        val bis = zeilen.getOrNull(nr + 1)?.punkt?.t ?: dauer
        val ende = max(p.ende.t, letzter(schlaege(ball), t, bis)) + AUFSPRUNG + regel.nachlauf
        return max(0.0, t - regel.vorlauf)..min(ende, min(dauer, max(t + 1, bis - 0.5)))
    }

    /** Punkt für Punkt. nur: Nummern in der Punkteliste; null: alle, dazu Ballwechsel, deren Aufschlag nicht erkannt wurde. */
    fun ohnePausen(zeilen: List<Punktzeile>, ball: List<Ballkontakt>, dauer: Double, regel: Schnittregel = Schnittregel(), nur: Collection<Int>? = null): List<ClosedFloatingPointRange<Double>> {
        val teile = ArrayList<ClosedFloatingPointRange<Double>>()
        for ((i, z) in zeilen.withIndex()) if (if (nur != null) i in nur else z.gewertet != null) {
            if (regel.fehlaufschlaege) for (t in z.punkt.aufschlaege.dropLast(1)) teile += max(0.0, t - regel.vorlauf)..min(dauer, t + NACH_FEHLER + regel.nachlauf)
            teile += punkt(zeilen, i, ball, dauer, regel)
        }
        if (nur == null) {
            // Beim Zuspielen der Bälle ist das Tempo nicht messbar, deshalb zählt nur, was eines hat. Was der Nutzer nicht zählt,
            // bleibt weg, ebenso die Fehlversuche, wenn sie nicht gewünscht sind.
            val weg = zeilen.indices.filter { zeilen[it].gewertet == null }.map { punkt(zeilen, it, ball, dauer) } +
                zeilen.flatMap { z -> z.punkt.aufschlaege.map { it - 0.1..it + NACH_FEHLER + 2 } }
            var rest = schlaege(ball.filter { it.kmh != null }).filter { t -> (teile + weg).none { t in it } }
            while (rest.isNotEmpty()) {
                val n = Gewinnersuche.bisPause(rest)
                if (n >= BALLWECHSEL) teile += max(0.0, rest[0] - 2 - regel.vorlauf)..min(dauer, rest[n - 1] + AUFSPRUNG + regel.nachlauf)
                rest = rest.drop(n)
            }
        }
        return verbinde(teile, LUECKE)
    }

    /**
     * Schlag für Schlag, vom Treffen bis zum Aufsprung. spieler: 0 oder 1, siehe [Punktzeile.werVorn]; null: beide. nur: Nummern in
     * der Punkteliste; null: alle gezählten.
     */
    fun schlaege(zeilen: List<Punktzeile>, ball: List<Ballkontakt>, dauer: Double, regel: Schnittregel, spieler: Int? = null, nur: Collection<Int>? = null): List<ClosedFloatingPointRange<Double>> {
        val teile = ArrayList<ClosedFloatingPointRange<Double>>()
        for ((i, z) in zeilen.withIndex()) if (if (nur != null) i in nur else z.gewertet != null) {
            val auf = z.punkt.aufschlaege
            val bis = max(z.punkt.ende.t, auf.last()) + GLEICH
            for ((k, b) in ball.withIndex()) {
                if (b.aufsprung || b.t < auf.first() - GLEICH || b.t > bis) continue
                // Zwischen Fehlversuch und nächstem Aufschlag wird nur zugespielt
                if (b.t < auf.last() - GLEICH && !(regel.fehlaufschlaege && auf.any { kotlin.math.abs(it - b.t) < GLEICH })) continue
                if (spieler != null && z.spieler(b.seite) != spieler) continue
                val ende = ball.getOrNull(k + 1)?.t?.coerceIn(b.t + MIND_FLUG, b.t + MAX_FLUG) ?: (b.t + MAX_FLUG)
                teile += max(0.0, b.t - regel.vorlauf)..min(dauer, ende + regel.nachlauf)
            }
        }
        return verbinde(teile, 0.1)
    }

    private const val GLEICH = 0.05 // s; Punkteliste und Schläge nennen dieselbe Zeit

    internal fun verbinde(teile: List<ClosedFloatingPointRange<Double>>, luecke: Double): List<ClosedFloatingPointRange<Double>> {
        val aus = ArrayList<ClosedFloatingPointRange<Double>>()
        for (t in teile.sortedBy { it.start }) {
            val vor = aus.lastOrNull()
            if (vor != null && t.start - vor.endInclusive < luecke) aus[aus.size - 1] = vor.start..max(vor.endInclusive, t.endInclusive)
            else aus += t
        }
        return aus
    }
}
