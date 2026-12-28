package app.ballistic.kern

import kotlin.math.abs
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
    private const val NACH_BALL = 1.0 // s; so lange nach einem knappen Ball läuft das Video mindestens weiter
    private const val NACH_FEHLER = 0.5 // s nach einem Aufschlag, dem noch einer folgt; dazu kommt der Nachlauf
    private const val NACH_STAND = 1.5; private const val VOR_NAECHSTEM = 1.5 // s um den neuen Stand, siehe spannend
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

    /** Eine Sekunde nach dem letzten Schlag, auch wenn der schon nach dem Punkt war: Dann ist der Ball aufgesprungen. */
    private fun ende(zeilen: List<Punktzeile>, nr: Int, ball: List<Ballkontakt>): Double =
        max(zeilen[nr].ausgang.t, letzter(schlaege(ball), zeilen[nr].punkt.aufschlaege.last(), zeilen.getOrNull(nr + 1)?.punkt?.t ?: Double.MAX_VALUE)) + AUFSPRUNG

    /** Nummern der knappen Bälle dieses Punkts, auch die der Fehlversuche; nicht die zwischen den Punkten. */
    fun knappe(zeilen: List<Punktzeile>, nr: Int, ball: List<Ballkontakt>): List<Int> {
        val von = zeilen[nr].punkt.aufschlaege.first() - GLEICH
        val bis = min(ende(zeilen, nr, ball), (zeilen.getOrNull(nr + 1)?.punkt?.t ?: Double.MAX_VALUE) - GLEICH)
        return ball.indices.filter { ball[it].knapp && ball[it].t in von..bis }
    }

    /** Wann die Animation zum Aufsprung bei t [s] laufen soll: nach dem Ballwechsel oder, bei einem Fehlversuch, vor dem nächsten Aufschlag. */
    fun einschub(zeilen: List<Punktzeile>, ball: List<Ballkontakt>, t: Double): Double {
        val nr = zeilen.indexOfLast { it.punkt.aufschlaege.first() - GLEICH <= t }
        if (nr < 0) return t + NACH_BALL
        val nochmal = zeilen[nr].punkt.aufschlaege.firstOrNull { it > t }
        val ruhe = if (nochmal != null) t + NACH_BALL else max(ende(zeilen, nr, ball), t + NACH_BALL)
        return max(t + 0.3, min(ruhe, (nochmal ?: zeilen.getOrNull(nr + 1)?.punkt?.t ?: Double.MAX_VALUE) - 0.5))
    }

    /**
     * Ab wann [s] jeder Stand auf der Tafel zu sehen ist, wenn sie nichts verraten soll: der neue erst nach dem letzten Schlag, nicht schon ab dem
     * vermuteten Ende. Das liegt oft davor, weil der Ball noch einmal zurückkommt, und manchmal falsch. Spätestens steht er da, wenn der nächste Punkt beginnt.
     */
    fun spannend(zeilen: List<Punktzeile>, ball: List<Ballkontakt>, tafel: List<Tafelstand>): List<Double> {
        val schlaege = schlaege(ball)
        var bisher = 0.0
        return tafel.map { s ->
            val bis = zeilen.getOrNull(s.zeile + 1)?.punkt?.t ?: Double.MAX_VALUE
            val ab = if (!s.danach) s.ab else max(s.ab, min(letzter(schlaege, zeilen[s.zeile].punkt.aufschlaege.last(), bis) + NACH_STAND, bis - VOR_NAECHSTEM))
            max(ab, bisher).also { bisher = it }
        }
    }

    /** Ein einzelner Punkt ab dem Aufschlag, mit dem er gespielt wurde. */
    fun punkt(zeilen: List<Punktzeile>, nr: Int, ball: List<Ballkontakt>, dauer: Double, regel: Schnittregel = Schnittregel()): ClosedFloatingPointRange<Double> {
        val p = zeilen[nr].punkt
        val t = p.aufschlaege.last()
        val bis = zeilen.getOrNull(nr + 1)?.punkt?.t ?: dauer
        val ende = ende(zeilen, nr, ball) + regel.nachlauf
        return max(0.0, t - regel.vorlauf)..min(ende, min(dauer, max(t + 1, bis - 0.5)))
    }

    /** Ab wann ein Punkt mit [ohnePausen] zu sehen ist. */
    fun beginn(z: Punktzeile, regel: Schnittregel): Double = max(0.0, z.punkt.aufschlaege.run { if (regel.fehlaufschlaege) first() else last() } - regel.vorlauf)

    /** Punkt für Punkt. nur: Nummern in der Punkteliste; null: alle, dazu Ballwechsel, deren Aufschlag nicht erkannt wurde. */
    fun ohnePausen(zeilen: List<Punktzeile>, ball: List<Ballkontakt>, dauer: Double, regel: Schnittregel = Schnittregel(), nur: Collection<Int>? = null): List<ClosedFloatingPointRange<Double>> {
        val teile = ArrayList<ClosedFloatingPointRange<Double>>()
        for ((i, z) in zeilen.withIndex()) if (if (nur != null) i in nur else z.gewertet != null) {
            if (regel.fehlaufschlaege) for (t in z.punkt.aufschlaege.dropLast(1)) teile += max(0.0, t - regel.vorlauf)..min(dauer, t + NACH_FEHLER + regel.nachlauf)
            teile += punkt(zeilen, i, ball, dauer, regel)
        }
        if (nur == null) {
            // Beim Zuspielen der Bälle ist das Tempo nicht messbar, deshalb zählt nur, was eines hat (auch ein unglaubwürdiges). Was der Nutzer nicht zählt,
            // bleibt weg, ebenso die Fehlversuche, wenn sie nicht gewünscht sind.
            val weg = zeilen.indices.filter { zeilen[it].gewertet == null }.map { punkt(zeilen, it, ball, dauer) } +
                zeilen.flatMap { z -> z.punkt.aufschlaege.map { it - 0.1..it + NACH_FEHLER + 2 } }
            var rest = schlaege(ball.filter { it.kmh != null || it.verworfen }).filter { t -> (teile + weg).none { t in it } }
            while (rest.isNotEmpty()) {
                val n = Gewinnersuche.bisPause(rest)
                if (n >= BALLWECHSEL) teile += max(0.0, rest[0] - 2 - regel.vorlauf)..min(dauer, rest[n - 1] + AUFSPRUNG + regel.nachlauf)
                rest = rest.drop(n)
            }
        }
        return verbinde(teile, LUECKE)
    }

    /** Welche Schläge? */
    enum class Schlaege(val text: String) { ALLE("Alle"), AUFSCHLAG("Aufschlag"), RETURN("Return"), VORHAND("Vorhand"), RUECKHAND("Rückhand"), VOLLEY("Volley") }

    /** Ein Schlag in einem Punkt: Nummer in der Punkteliste, Stelle unter den Ballkontakten, Spieler (siehe [Punktzeile.werVorn]). */
    internal class Fund(val zeile: Int, val stelle: Int, val spieler: Int)

    /** fehler: auch Aufschläge, nach denen es noch einmal losging. Die übrigen Angaben wie bei [schlaege]. */
    internal fun suche(
        zeilen: List<Punktzeile>, ball: List<Ballkontakt>, fehler: Boolean, spieler: Int?, nur: Collection<Int>?, welche: Schlaege, linkshaender: List<Boolean>,
    ): List<Fund> {
        val aus = ArrayList<Fund>()
        for ((i, z) in zeilen.withIndex()) if (if (nur != null) i in nur else z.gewertet != null) {
            val auf = z.punkt.aufschlaege
            val bis = max(z.ausgang.t, auf.last()) + GLEICH
            for ((k, b) in ball.withIndex()) {
                if (b.aufsprung || b.t < auf.first() - GLEICH || b.t > bis) continue
                // Zwischen Fehlversuch und nächstem Aufschlag wird nur zugespielt
                if (b.t < auf.last() - GLEICH && !(fehler && auf.any { abs(it - b.t) < GLEICH })) continue
                val wer = z.spieler(b.seite)
                if (spieler != null && wer != spieler) continue
                val art = b.art(linkshaender[wer])
                if (when (welche) {
                        Schlaege.ALLE -> true
                        Schlaege.AUFSCHLAG -> b.aufschlag
                        // Der erste Schlag nach dem gültigen Aufschlag, wenn er vom Gegner kommt
                        Schlaege.RETURN -> b.seite != z.punkt.seite && ball.none { !it.aufsprung && it.t > auf.last() + GLEICH && it.t < b.t } && b.t > auf.last() + GLEICH
                        Schlaege.VORHAND -> art == Schlagart.VORHAND
                        Schlaege.RUECKHAND -> art == Schlagart.RUECKHAND
                        Schlaege.VOLLEY -> b.volley
                    }) aus += Fund(i, k, wer)
            }
        }
        return aus
    }

    /**
     * Schlag für Schlag, vom Treffen bis zum Aufsprung. spieler: 0 oder 1, siehe [Punktzeile.werVorn]; null: beide. nur: Nummern in
     * der Punkteliste; null: alle gezählten. linkshaender: je Spieler, für Vorhand und Rückhand. schnellste: nur so viele, siehe [Schnellste].
     */
    fun schlaege(
        zeilen: List<Punktzeile>, ball: List<Ballkontakt>, dauer: Double, regel: Schnittregel, spieler: Int? = null, nur: Collection<Int>? = null,
        welche: Schlaege = Schlaege.ALLE, linkshaender: List<Boolean> = listOf(false, false), schnellste: Int? = null,
    ): List<ClosedFloatingPointRange<Double>> {
        val stellen = if (schnellste != null) Schnellste.finde(zeilen, ball, welche, schnellste, spieler, nur, linkshaender).map { it.stelle }
        else suche(zeilen, ball, regel.fehlaufschlaege, spieler, nur, welche, linkshaender).map { it.stelle }
        return verbinde(stellen.map { k ->
            val b = ball[k]
            val ende = ball.getOrNull(k + 1)?.t?.coerceIn(b.t + MIND_FLUG, b.t + MAX_FLUG) ?: (b.t + MAX_FLUG)
            max(0.0, b.t - regel.vorlauf)..min(dauer, ende + regel.nachlauf)
        }, 0.1)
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
