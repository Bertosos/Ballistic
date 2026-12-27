package app.ballistic.kern

import kotlin.math.max
import kotlin.math.min

/** Weshalb eine Szene ins Kurzvideo kommt; was zuerst steht, ist wichtiger. */
enum class Anlass(val text: String) {
    LAENGSTER("Längster Ballwechsel"), HIGHLIGHT("Highlight"), AUFSCHLAG("Härtester Aufschlag"), KNAPP("Knapper Ball"),
    ZWEITER("Zweitlängster Ballwechsel"), VORHAND("Schnellste Vorhand"), RUECKHAND("Schnellste Rückhand"),
}

/** zeile: Nummer in der Punkteliste; teil [s]; stelle: um diesen Ballkontakt geht es, sonst -1; ganz: Der ganze Punkt ist zu sehen. */
class Kurzszene(val anlass: Anlass, val zeile: Int, val teil: ClosedFloatingPointRange<Double>, val stelle: Int = -1, val ganz: Boolean = true) {
    val dauer get() = teil.endInclusive - teil.start
}

/**
 * auswahl: je Anlass, der vorkommt, die Szene, die an der Reihe ist, und ob sie dabei ist. teile [s]: aufsteigend, ohne Überlappung.
 * animationen: Stelle des knappen Balls und ab wann [s] sie läuft. dauer: mit den Animationen.
 */
class Kurzplan(val auswahl: List<Pair<Kurzszene, Boolean>>, val teile: List<ClosedFloatingPointRange<Double>>, val animationen: List<Pair<Int, Double>>) {
    val szenen get() = auswahl.filter { it.second }.map { it.first }
    val dauer get() = teile.sumOf { it.endInclusive - it.start } + animationen.size * KnapperBall.DAUER
}

/**
 * Schlägt ein kurzes Video vom Match vor: der längste Ballwechsel, ein Highlight (sonst der zweitlängste), der härteste Aufschlag, ein
 * knapper Ball mit Animation, und wenn noch Platz ist, die schnellste Vorhand und Rückhand. Alles in der Reihenfolge des Matches, damit
 * der eingeblendete Spielstand stimmt.
 */
class Kurzvideo(private val zeilen: List<Punktzeile>, private val ball: List<Ballkontakt>, private val dauer: Double, private val linkshaender: List<Boolean> = listOf(false, false)) {
    private val moegliche = Anlass.entries.associateWith(::suche)

    /** So viele Szenen gibt es dafür zur Wahl. */
    fun anzahl(a: Anlass) = moegliche.getValue(a).size

    private fun ganz(a: Anlass, i: Int, stelle: Int = -1) = Kurzszene(a, i, Schnitt.punkt(zeilen, i, ball, dauer, REGEL), stelle)

    /** Nur dieser Schlag, bis der Ball aufgesprungen ist. */
    private fun schlag(a: Anlass, i: Int, k: Int): Kurzszene {
        val t = ball[k].t
        val auf = ball.drop(k + 1).firstOrNull()?.t?.coerceIn(t + 0.3, t + 2.0) ?: (t + 2.0)
        return Kurzszene(a, i, max(0.0, t - VOR_SCHLAG)..min(dauer, auf + NACH_SCHLAG), k, ganz = false)
    }

    private fun suche(a: Anlass): List<Kurzszene> {
        val gezaehlt = zeilen.indices.filter { zeilen[it].gewertet != null }
        val lange = gezaehlt.filter { (zeilen[it].schlaege ?: 0) > 1 }.sortedByDescending { zeilen[it].schlaege }
        fun schnell(w: Schnitt.Schlaege) = Schnellste.finde(zeilen, ball, w, ZUR_WAHL, linkshaender = linkshaender, jePunkt = true)
        return when (a) {
            Anlass.LAENGSTER, Anlass.ZWEITER -> lange.take(ZUR_WAHL).map { ganz(a, it) }
            Anlass.HIGHLIGHT -> gezaehlt.filter { zeilen[it].favorit }.sortedByDescending { zeilen[it].schlaege ?: 0 }.map { ganz(a, it) }
            Anlass.AUFSCHLAG -> schnell(Schnitt.Schlaege.AUFSCHLAG).map { s -> ganz(a, s.zeile, s.stelle).takeIf { it.dauer <= AUFSCHLAG_GANZ } ?: schlag(a, s.zeile, s.stelle) }
            Anlass.VORHAND -> schnell(Schnitt.Schlaege.VORHAND).map { schlag(a, it.zeile, it.stelle) }
            Anlass.RUECKHAND -> schnell(Schnitt.Schlaege.RUECKHAND).map { schlag(a, it.zeile, it.stelle) }
            Anlass.KNAPP -> gezaehlt.flatMap { i -> Schnitt.knappe(zeilen, i, ball).map { i to it } }.sortedBy { (i, k) -> rang(i, k) }.take(ZUR_WAHL).map { (i, k) -> knapp(i, k) }
        }
    }

    /** Kam auf diesen Aufsprung nichts mehr zurück? */
    private fun letzter(i: Int, k: Int) = ball[k].t > zeilen[i].punkt.aufschlaege.last() && ball.none { !it.aufsprung && it.t > ball[k].t && it.t < zeilen[i].ausgang.t + 1 }

    /** Am liebsten ein Ball, der den Punkt gewann, dann einer, der ihn sonst entschied. */
    private fun rang(i: Int, k: Int) = if (!letzter(i, k)) 2 else if (zeilen[i].abschluss in listOf(Abschluss.WINNER, Abschluss.ASS)) 0 else 1

    private fun knapp(i: Int, k: Int): Kurzszene {
        val punkt = Schnitt.punkt(zeilen, i, ball, dauer, REGEL)
        val t = ball[k].t
        val von = max(min(punkt.start, t - VOR_SCHLAG), t - VOR_KNAPP)
        return Kurzszene(Anlass.KNAPP, i, max(0.0, von)..min(dauer, t + NACH_KNAPP), k, ganz = von <= punkt.start)
    }

    private fun gesamt(s: List<Kurzszene>) = Schnitt.verbinde(s.map { it.teil }, LUECKE).sumOf { it.endInclusive - it.start } + s.count { it.anlass == Anlass.KNAPP } * KnapperBall.DAUER

    /** Nur das Ende, höchstens so lang; es beginnt kurz vor einem Schlag. */
    private fun kuerze(s: Kurzszene, laenge: Double): Kurzszene {
        if (s.dauer <= laenge) return s
        val ab = s.teil.endInclusive - laenge
        val t = ball.firstOrNull { !it.aufsprung && it.t - VOR_KURZ >= ab }?.t?.minus(VOR_KURZ)?.takeIf { it < s.teil.endInclusive - laenge / 2 } ?: ab
        return Kurzszene(s.anlass, s.zeile, t..s.teil.endInclusive, s.stelle, ganz = false)
    }

    /**
     * laenge [s]: So lang soll es höchstens werden. welche: je Anlass die wievielte Möglichkeit, sonst die erste. gewuenscht: Das soll dabei sein oder
     * nicht, egal wie lang es wird; was fehlt, entscheidet der Platz.
     */
    fun plane(laenge: Double, welche: Map<Anlass, Int> = emptyMap(), gewuenscht: Map<Anlass, Boolean> = emptyMap()): Kurzplan {
        val kandidat = LinkedHashMap<Anlass, Kurzszene>()
        for (a in Anlass.entries) {
            // Der zweitlängste ist der längste von denen, die noch nicht dabei sind
            val m = moegliche.getValue(a).filter { a != Anlass.ZWEITER || it.zeile != kandidat[Anlass.LAENGSTER]?.zeile }
            if (m.isNotEmpty()) kandidat[a] = m[(welche[a] ?: 0).mod(m.size)].let { if (a == Anlass.LAENGSTER || a == Anlass.ZWEITER || a == Anlass.HIGHLIGHT) kuerze(it, LANG) else it }
        }
        val dabei = LinkedHashMap<Anlass, Kurzszene>()
        for ((a, s) in kandidat) if (gewuenscht[a] == true) dabei[a] = s
        for ((a, s) in kandidat) {
            if (a in gewuenscht) continue
            if (a == Anlass.ZWEITER && Anlass.HIGHLIGHT in dabei) continue
            if (gesamt(dabei.values + s) <= laenge) dabei[a] = s
        }
        // Ist noch Platz, darf ein gekürzter Ballwechsel länger werden
        for (a in listOf(Anlass.LAENGSTER, Anlass.HIGHLIGHT, Anlass.ZWEITER)) {
            val s = dabei[a]?.takeIf { !it.ganz } ?: continue
            val voll = moegliche.getValue(a).first { it.zeile == s.zeile }
            val rest = laenge - gesamt(dabei.values.toList())
            if (rest > 1) kuerze(voll, s.dauer + rest).takeIf { it.dauer > s.dauer && gesamt(dabei.values - s + it) <= laenge }?.let { dabei[a] = it; kandidat[a] = it }
        }
        val teile = Schnitt.verbinde(dabei.values.map { it.teil }, LUECKE)
        val filme = dabei[Anlass.KNAPP]?.let { s ->
            val teil = teile.first { s.teil.start in it }
            // Läuft der Ballwechsel danach weiter, kommt die Animation erst an seinem Ende
            val nach = if (teil.endInclusive > s.teil.endInclusive + 0.1) Schnitt.einschub(zeilen, ball, ball[s.stelle].t) else s.teil.endInclusive
            listOf(s.stelle to nach.coerceIn(ball[s.stelle].t, teil.endInclusive))
        }.orEmpty()
        return Kurzplan(kandidat.map { (a, s) -> s to (a in dabei) }, teile, filme)
    }

    companion object {
        private val REGEL = Schnittregel(vorlauf = 1.5, nachlauf = 1.0, fehlaufschlaege = false)
        private const val ZUR_WAHL = 5
        const val LANG = 25.0 // s; länger wird ein Ballwechsel nur, wenn sonst Platz übrig bleibt
        private const val AUFSCHLAG_GANZ = 10.0 // s; bei längeren Punkten ist nur der Aufschlag zu sehen
        private const val VOR_SCHLAG = 1.5; private const val NACH_SCHLAG = 1.0 // s um einen einzelnen Schlag
        private const val VOR_KNAPP = 5.0; private const val NACH_KNAPP = 1.0 // s um den Aufsprung; dann kommt die Animation
        private const val VOR_KURZ = 0.7 // s; so lange vor einem Schlag beginnt ein gekürzter Ballwechsel
        private const val LUECKE = 1.0 // s; kürzere Lücken bleiben drin
    }
}
