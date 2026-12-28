package app.ballistic.kern

import kotlin.math.min

/** Besondere Spielstände vor einem Punkt. */
enum class Lage(val text: String) {
    BREAKBALL("Breakball"), SPIELBALL("Spielball"), SATZBALL("Satzball"), DRUCK("Druckpunkt");

    /** Ohne Satzbälle, für die es die gewonnenen Spiele braucht. Bei unbekanntem Spielstand gilt keine. */
    internal fun gilt(g: Gewertet): Boolean {
        val s = g.vorher
        return g.bekannt && when (this) {
            BREAKBALL -> !s.tiebreak && s.nach(false).vorbei
            SPIELBALL -> !s.tiebreak && s.nach(true).vorbei
            SATZBALL -> false
            // Der Aufschläger liegt hinten oder es ist eng: 0:30, 15:30, 30:30, Einstand, jeder Breakball und jeder Punkt im Tiebreak
            DRUCK -> s.tiebreak || s.rueck >= 2 && s.rueck >= s.auf
        }
    }
}

/** Wie ein Punkt begann. */
enum class Eroeffnung(val text: String) {
    ERSTER("1. Aufschlag drin"), ZWEITER("2. Aufschlag"), ASS("Ass"), DOPPELFEHLER("Doppelfehler");

    internal fun gilt(z: Punktzeile) = when (this) {
        ERSTER -> z.zweiter == false
        ZWEITER -> z.zweiter == true
        ASS -> z.schlaege == 1
        DOPPELFEHLER -> z.doppelfehler
    }
}

/**
 * Sucht Punkte aus der Punkteliste aus. Alle Angaben müssen zutreffen; bei [lagen], [eroeffnungen] und [abschluesse] genügt je eine der gewählten.
 * Spieler sind 0 oder 1, siehe [Punktzeile.werVorn]; null heißt überall: egal.
 */
data class Punktfilter(
    val satz: Int? = null, val aufschlaeger: Int? = null, val gewinner: Int? = null, val lagen: Set<Lage> = emptySet(), val eroeffnungen: Set<Eroeffnung> = emptySet(),
    /** Schläge mit dem Aufschlag; siehe [Punktzeile.schlaege] */ val abSchlaege: Int = 0, /** nur so viele, die längsten von allen, die sonst passen */ val laengste: Int? = null,
    val favoriten: Boolean = false, /** Winner und Fehler; Asse und Doppelfehler siehe [eroeffnungen] */ val abschluesse: Set<Abschluss> = emptySet(),
    /** zuletzt, unter allen, die sonst passen */ val tempo: Tempowahl? = null, /** mit einem Ball knapp an der Linie, siehe [Ballkontakt.knapp] */ val knapp: Boolean = false,
) {
    /** Nummern in der Punkteliste, aufsteigend. spiele: gewonnene Spiele vor dem ersten Punkt. ball, linkshaender: nur für [tempo] und [knapp]. */
    fun finde(zeilen: List<Punktzeile>, spiele: List<Int> = listOf(0, 0), ball: List<Ballkontakt> = emptyList(), linkshaender: List<Boolean> = listOf(false, false)): List<Int> {
        val saetze = Punktetafel.saetze(zeilen, spiele)
        val davor = Punktetafel.tafel(zeilen, spiele).filter { !it.danach }.associateBy { it.zeile }
        val passend = zeilen.indices.filter { i ->
            val z = zeilen[i]; val g = z.gewertet
            g != null && (satz == null || saetze[i] == satz) &&
                (aufschlaeger == null || z.spieler(g.seite) == aufschlaeger) && (gewinner == null || z.spieler(g.gewinner) == gewinner) &&
                (lagen.isEmpty() || lagen.any { it.gilt(g) || it == Lage.SATZBALL && satzballVon(z, g, davor.getValue(i)) != null }) &&
                (eroeffnungen.isEmpty() || eroeffnungen.any { it.gilt(z) }) &&
                (abschluesse.isEmpty() || z.abschluss in abschluesse) && (abSchlaege == 0 || (z.schlaege ?: 0) >= abSchlaege) && (!favoriten || z.favorit) && (!knapp || Schnitt.knappe(zeilen, i, ball).isNotEmpty())
        }
        val lange = if (laengste == null) passend
        else passend.filter { (zeilen[it].schlaege ?: 0) > 0 }.sortedByDescending { zeilen[it].schlaege }.let { it.subList(0, min(laengste, it.size)) }.sorted()
        return if (tempo == null) lange else tempo(zeilen, lange, ball, linkshaender).map { it.zeile }.sorted()
    }

    /** Je Punkt der Schlag, der zu [tempo] passt, der schnellste zuerst. nur: Nummern in der Punkteliste. */
    fun tempo(zeilen: List<Punktzeile>, nur: List<Int>, ball: List<Ballkontakt>, linkshaender: List<Boolean>): List<Schnellschlag> =
        tempo?.run { Schnellste.finde(zeilen, ball, welche, anzahl, spieler, nur, linkshaender, jePunkt = true) } ?: emptyList()
}

/** Welcher Spieler (siehe [Punktzeile.werVorn]) könnte mit diesem Punkt den Satz gewinnen? null: keiner. davor: der Stand vor dem Punkt. */
internal fun satzballVon(z: Punktzeile, g: Gewertet, davor: Tafelstand): Int? = if (!g.bekannt) null else listOf(true, false).filter { g.vorher.nach(it).vorbei }
    .map { aufschlaeger -> z.spieler(if (aufschlaeger) g.seite else g.seite.andere) }.firstOrNull { Punktetafel.satzgewinn(davor, it, g.vorher.tiebreak) }
