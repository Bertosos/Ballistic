package app.ballistic.kern

/** Ein Schlag mit verlässlichem Tempo. zeile: Nummer in der Punkteliste; stelle: unter den Ballkontakten; spieler: siehe [Punktzeile.werVorn]. */
class Schnellschlag(val zeile: Int, val stelle: Int, val spieler: Int, val t: Double, val kmh: Double, val geschaetzt: Boolean)

/** Nur Ballwechsel mit den schnellsten Schlägen. spieler: wessen Schläge; null: beide. */
data class Tempowahl(val welche: Schnitt.Schlaege, val anzahl: Int, val spieler: Int? = null)

/**
 * Die schnellsten Schläge. Ein einziger Messfehler stünde sonst ganz oben, deshalb zählt nur, was sich nicht widerspricht: Der
 * Aufsprung war rechtzeitig und nicht im Aus zu sehen. In einem ganzen Match lagen sechs der sieben schnellsten Aufschläge ohne
 * diese Probe bei 169 bis 210 km/h, alle mit einem Aufsprung weit neben dem Aufschlagfeld.
 */
object Schnellste {
    private const val UEBER_KOPF = 2.3 // m; höher trifft niemand mit Vorhand oder Rückhand
    private const val UNERREICHBAR = 3.5 // m

    /**
     * Die schnellsten zuerst, ohne Fehler; Aufschläge nur, wenn mit ihnen gespielt wurde. anzahl: höchstens so viele. jePunkt: aus
     * jedem Punkt nur den schnellsten. Übrige Angaben wie bei [Schnitt.schlaege].
     */
    fun finde(
        zeilen: List<Punktzeile>, ball: List<Ballkontakt>, welche: Schnitt.Schlaege, anzahl: Int, spieler: Int? = null, nur: Collection<Int>? = null,
        linkshaender: List<Boolean> = listOf(false, false), jePunkt: Boolean = false,
    ): List<Schnellschlag> {
        val hoechstens = if (welche == Schnitt.Schlaege.ALLE || welche == Schnitt.Schlaege.VOLLEY) UNERREICHBAR else UEBER_KOPF
        val alle = Schnitt.suche(zeilen, ball, false, spieler, nur, welche, linkshaender).filter { f ->
            val b = ball[f.stelle]
            verlaesslich(ball, f.stelle) && if (b.aufschlag) !zeilen[f.zeile].doppelfehler else b.hoehe < hoechstens
        }.sortedByDescending { ball[it.stelle].kmh }
        return (if (jePunkt) alle.distinctBy { it.zeile } else alle).take(anzahl)
            .map { f -> ball[f.stelle].run { Schnellschlag(f.zeile, f.stelle, f.spieler, t, kmh!!, geschaetzt) } }
    }

    private fun verlaesslich(ball: List<Ballkontakt>, k: Int): Boolean {
        val b = ball[k]
        if (b.kmh == null || Statistik.landung(ball, k)?.aus != false) return false
        // Zweimal derselbe Spieler, ehe der Ball zurück sein kann: Das ist derselbe Schlag noch einmal, mit falscher Zeit
        val davor = (k - 1 downTo 0).firstOrNull { !ball[it].aufsprung }?.let { ball[it] }
        return davor == null || davor.seite != b.seite || b.t - davor.t > Gewinnersuche.HIN_UND_ZURUECK
    }
}
