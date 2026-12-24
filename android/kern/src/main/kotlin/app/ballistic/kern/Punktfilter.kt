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
) {
    /** Nummern in der Punkteliste, aufsteigend. spiele: gewonnene Spiele vor dem ersten Punkt. */
    fun finde(zeilen: List<Punktzeile>, spiele: List<Int> = listOf(0, 0)): List<Int> {
        val saetze = Punktetafel.saetze(zeilen, spiele)
        val davor = Punktetafel.tafel(zeilen, spiele).filter { !it.danach }.associate { it.zeile to it.spiele }
        val passend = zeilen.indices.filter { i ->
            val z = zeilen[i]; val g = z.gewertet
            g != null && (satz == null || saetze[i] == satz) &&
                (aufschlaeger == null || z.spieler(g.seite) == aufschlaeger) && (gewinner == null || z.spieler(g.gewinner) == gewinner) &&
                (lagen.isEmpty() || lagen.any { it.gilt(g) || it == Lage.SATZBALL && satzball(z, g, davor.getValue(i)) }) &&
                (eroeffnungen.isEmpty() || eroeffnungen.any { it.gilt(z) }) &&
                (abschluesse.isEmpty() || z.abschluss in abschluesse) && (abSchlaege == 0 || (z.schlaege ?: 0) >= abSchlaege) && (!favoriten || z.favorit)
        }
        if (laengste == null) return passend
        return passend.filter { (zeilen[it].schlaege ?: 0) > 0 }.sortedByDescending { zeilen[it].schlaege }.let { it.subList(0, min(laengste, it.size)) }.sorted()
    }

    /** Könnte einer der beiden mit diesem Punkt den Satz gewinnen? */
    private fun satzball(z: Punktzeile, g: Gewertet, spiele: List<Int>) = g.bekannt && listOf(true, false).any { aufschlaeger ->
        val wer = z.spieler(if (aufschlaeger) g.seite else g.seite.andere)
        g.vorher.nach(aufschlaeger).vorbei && Punktetafel.nachSpiel(spiele, wer) == null
    }
}
