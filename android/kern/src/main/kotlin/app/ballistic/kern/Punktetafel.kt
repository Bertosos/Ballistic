package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max

/**
 * Was der Nutzer zu einem Punkt sagt. t: Zeit des 1. Aufschlags; danach findet sich der Punkt auch nach einer neuen Auswertung
 * wieder. eigen: von ihm hinzugefügt, weil der Aufschlag nicht erkannt wurde. wechsel: Haben die Spieler vor diesem Punkt die
 * Seiten gewechselt? zweiter: Lief der Punkt mit dem 2. Aufschlag? null: wie erkannt. favorit: als Highlight markiert.
 */
data class Angabe(
    val t: Double, val seite: Seite, val haelfte: Haelfte, val gewinner: Seite? = null, val zaehlt: Boolean = true, val eigen: Boolean = false,
    val wechsel: Boolean? = null, val zweiter: Boolean? = null, val favorit: Boolean = false,
) {
    /** Sagt sie überhaupt etwas? */
    val leer get() = gewinner == null && zaehlt && !eigen && wechsel == null && zweiter == null && !favorit
}

/** Eine Zeile der Punkteliste: Vorschlag, Angabe des Nutzers und der Spielstand aus allen Punkten zusammen. */
class Punktzeile(
    val punkt: Punktvorschlag, val angabe: Angabe?, /** null: zählt nicht */ val gewertet: Gewertet?,
    /** Welcher der beiden Spieler vorn steht: 0 ist der, der beim ersten Punkt vorn war. */ val werVorn: Int = 0,
    /** Vor diesem Punkt wurden die Seiten gewechselt. */ val wechsel: Boolean = false,
) {
    val bestaetigt get() = angabe?.gewinner != null
    val eigen get() = angabe?.eigen == true

    /** Lief der Punkt mit dem 2. Aufschlag? null: unbekannt, weil der Nutzer ihn ohne die Fehlversuche davor hinzugefügt hat. */
    val zweiter: Boolean? get() = angabe?.zweiter ?: if (eigen && punkt.offen) null else punkt.aufschlaege.size > 1

    val favorit get() = angabe?.favorit == true

    /** War der i-te erkannte Aufschlag ein zweiter? null: unbekannt. Nach mehr als zwei gab es eine Wiederholung: Welcher war dann der erste? */
    fun zweiterVersuch(i: Int): Boolean? {
        val n = punkt.aufschlaege.size
        return if (i == n - 1 && (n < 3 || angabe?.zweiter != null)) zweiter else if (i == 0) false else null
    }

    /** Spieler 0 oder 1, der bei diesem Punkt auf dieser Seite steht. */
    fun spieler(s: Seite) = if (s == Seite.VORN) werVorn else 1 - werVorn

    /**
     * Über alle möglichen Spielstände deutlich der wahrscheinlichste Gewinner, oder der Nutzer hat es gesagt. Muss der Spielstand
     * irgendeinen Punkt eines Spiels umdrehen, werden damit alle unsicher, die es gewesen sein können.
     */
    val sicher get() = gewertet == null || bestaetigt || gewertet.wahrscheinlich >= 0.9

    /** Stand nach dem Punkt, Aufschläger zuerst. */
    val stand get() = stand(::wer)

    /** Mit anderen Bezeichnungen als vorn und hinten, etwa Namen. */
    fun stand(wer: (Seite) -> String) = when {
        gewertet == null -> "zählt nicht"
        !gewertet.bekannt -> "?"
        gewertet.nachher.vorbei -> "Spiel"
        else -> text(gewertet.nachher, gewertet.seite, wer)
    }

    companion object {
        internal val ZAHL = listOf("0", "15", "30", "40")

        fun text(s: Stand, auf: Seite, wer: (Seite) -> String = ::wer) = when {
            s.auf == 4 -> "Vorteil ${wer(auf)}"
            s.rueck == 4 -> "Vorteil ${wer(auf.andere)}"
            else -> "${ZAHL[s.auf]}:${ZAHL[s.rueck]}"
        }

        fun wer(s: Seite) = if (s == Seite.VORN) "vorn" else "hinten"
    }
}

/** Spielstand nach Spielern statt nach Seiten, wie auf einer Anzeigetafel. Spieler 0 stand beim ersten Punkt vorn. */
class Tafelstand(
    val ab: Double, // gilt von dieser Zeit [s] an
    val zeile: Int, // in der Punkteliste
    val danach: Boolean, // Stand nach diesem Punkt, sonst davor
    val vorn: Int, // dieser Spieler steht vorn
    val aufschlag: Int, // dieser schlägt auf
    val saetze: List<List<Int>>, // beendete Sätze
    val spiele: List<Int>,
    val punkte: List<String>?, // null: unbekannt
)

object Punktetafel {
    private const val DERSELBE = 1.5 // s; so weit kann ein Aufschlag nach einer neuen Auswertung verschoben sein

    private fun gehoert(a: Angabe, p: Punktvorschlag) = p.hatAufschlag(a.t, a.seite)

    /** Gehört ein Aufschlag zur Zeit t schon zu diesem Punkt? */
    fun Punktvorschlag.hatAufschlag(t: Double, von: Seite) = von == seite && aufschlaege.any { abs(it - t) < DERSELBE }

    /** anfang: Spielstand beim ersten Punkt des Videos; null, wenn unbekannt. */
    fun zeilen(vorschlaege: List<Punktvorschlag>, angaben: List<Angabe>, anfang: Stand? = Stand(0, 0)): List<Punktzeile> {
        val punkte = vorschlaege.toMutableList()
        // Ein eigener Punkt zwischen zwei Aufschlägen trennt sie: Der spätere gehört dann zum übernächsten Punkt
        for (a in angaben.filter { it.eigen && vorschlaege.none { p -> gehoert(it, p) } }) {
            val i = punkte.indexOfFirst { it.t < a.t && it.aufschlaege.last() > a.t }
            if (i >= 0) {
                val p = punkte[i]
                val (vor, nach) = p.aufschlaege.partition { it < a.t }
                punkte[i] = Punktvorschlag(vor, p.seite, p.haelfte, offen(vor.last()))
                punkte.add(i + 1, Punktvorschlag(nach, p.seite, p.haelfte, p.ende, p.hemdHinten, p.hemdVorn))
            }
            punkte += Punktvorschlag(listOf(a.t), a.seite, a.haelfte, offen(a.t))
            punkte.sortBy { it.t }
        }
        val sagt = arrayOfNulls<Angabe>(punkte.size)
        // Hinzugefügte zuerst: Wird ihr Aufschlag später doch erkannt, gilt, was der Nutzer zu dem erkannten sagt
        for (a in angaben.sortedBy { !it.eigen }) {
            val i = punkte.indices.filter { gehoert(a, punkte[it]) }.minByOrNull { q -> punkte[q].aufschlaege.minOf { abs(it - a.t) } } ?: continue
            sagt[i] = a
        }
        val zaehlen = punkte.indices.filter { sagt[it]?.zaehlt != false }
        val kleidung = Kleidung.seiten(zaehlen.map { punkte[it].hemdHinten }, zaehlen.map { punkte[it].hemdVorn }, zaehlen.map { punkte[it].haelfte == Haelfte.EINSTAND })
        val gesagt = zaehlen.map { sagt[it]?.wechsel }
        val stand = Spielstand.passe(
            zaehlen.map { punkte[it].seite to punkte[it].haelfte },
            zaehlen.map { i -> when (sagt[i]?.gewinner) { Seite.VORN -> 1.0; Seite.HINTEN -> 0.0; null -> punkte[i].ende.vorn.coerceIn(1e-3, 1 - 1e-3) } },
            anfang,
            kleidung.gewechselt.mapIndexed { k, w -> gesagt[k + 1] ?: w },
        )
        val vorn = werVorn(stand, gesagt, kleidung.vorn)
        var k = -1 // zuletzt gezählter Punkt; wer nicht zählt, steht wie dabei
        return punkte.indices.map { i ->
            val zaehlt = sagt[i]?.zaehlt != false
            if (zaehlt) k++
            Punktzeile(punkte[i], sagt[i], if (zaehlt) stand[k] else null, vorn.getOrElse(max(k, 0)) { 0 }, zaehlt && k > 0 && vorn[k] != vorn[k - 1])
        }
    }

    /**
     * Je gezähltem Punkt, welcher Spieler vorn steht. Zuerst gilt, was der Nutzer sagt, dann die Kleidung; ist sie nicht zu
     * unterscheiden, der Spielstand: Ein neues Spiel mit Aufschlag von derselben Seite heißt Seitenwechsel.
     */
    private fun werVorn(stand: List<Gewertet>, gesagt: List<Boolean?>, kleidung: List<Int?>): List<Int> {
        var jetzt = 0
        var bezug: Int? = null // so übersetzt sich die Zählung der Kleidung in unsere
        return stand.indices.map { k ->
            val g = gesagt[k]; val h = kleidung[k]; val b = bezug
            if (k > 0) {
                val neuesSpiel = stand[k].spiel != stand[k - 1].spiel && stand[k].seite == stand[k - 1].seite
                if (g != null) { if (g) jetzt = 1 - jetzt; bezug = null }
                else if (h != null && b != null) jetzt = h xor b
                else if (neuesSpiel) jetzt = 1 - jetzt
            }
            if (h != null && bezug == null) bezug = h xor jetzt
            jetzt
        }
    }

    private fun offen(t: Double) = Punktende(0.5, t, Punktvorschlag.OFFEN)

    /** Welcher Spieler hat mit diesem Punkt ein Spiel gewonnen? null: Es geht weiter. naechste: der nächste gezählte Punkt. */
    internal fun spielsieger(z: Punktzeile, naechste: Punktzeile?): Int? {
        val g = z.gewertet!!; val n = g.nachher
        if (if (naechste == null) !(g.bekannt && n.vorbei) else naechste.gewertet!!.spiel == g.spiel) return null
        // Fehlt der letzte Punkt eines Spiels, hat es wohl gewonnen, wer vorn lag
        return z.spieler(if (!g.bekannt || n.vorbei || n.auf == n.rueck) g.gewinner else if (n.auf > n.rueck) g.seite else g.seite.andere)
    }

    /**
     * Was wann auf der Anzeigetafel steht: Während des Ballwechsels der Stand davor, kurz nach seinem Ende der neue.
     * anfang: gewonnene Spiele vor dem ersten Punkt.
     */
    fun tafel(zeilen: List<Punktzeile>, anfang: List<Int> = listOf(0, 0)): List<Tafelstand> {
        val aus = ArrayList<Tafelstand>()
        val zaehlen = zeilen.indices.filter { zeilen[it].gewertet != null }
        val saetze = ArrayList<List<Int>>()
        var spiele = anfang
        fun punkte(s: Stand, auf: Int) = listOf(s.auf, s.rueck).map { if (it == 4) "AD" else Punktzeile.ZAHL[it] }.let { if (auf == 0) it else it.reversed() }
        for ((k, i) in zaehlen.withIndex()) {
            val z = zeilen[i]; val g = z.gewertet!!; val auf = z.spieler(g.seite)
            val start = if (k == 0) 0.0 else max(aus.last().ab, z.punkt.t - 2)
            aus += Tafelstand(start, i, false, z.werVorn, auf, saetze.toList(), spiele, if (g.bekannt) punkte(g.vorher, auf) else null)

            val naechste = zaehlen.getOrNull(k + 1)?.let { zeilen[it] }
            val sieger = spielsieger(z, naechste)
            val spielEnde = sieger != null
            if (spielEnde) {
                spiele = spiele.mapIndexed { s, x -> if (s == sieger) x + 1 else x }
                val (a, b) = spiele
                if (max(a, b) >= 6 && abs(a - b) >= 2 || max(a, b) == 7) { saetze += spiele; spiele = listOf(0, 0) }
            }
            val ende = if (z.punkt.offen) z.punkt.aufschlaege.last() + 8 else z.punkt.ende.t + 1.5
            val dann = naechste?.let { it.spieler(it.gewertet!!.seite) } ?: if (spielEnde) 1 - auf else auf
            aus += Tafelstand(
                max(start, minOf(ende, (naechste?.punkt?.t ?: Double.POSITIVE_INFINITY) - 2)), i, true, z.werVorn, dann, saetze.toList(), spiele,
                if (spielEnde) listOf("0", "0") else if (g.bekannt) punkte(g.nachher, auf) else null,
            )
        }
        return aus
    }

    /** Alle Aufschläge: Zeit [s] und ob es der zweite war (null: unbekannt). */
    fun aufschlaege(zeilen: List<Punktzeile>): List<Pair<Double, Boolean?>> = zeilen.flatMap { z -> z.punkt.aufschlaege.mapIndexed { i, t -> t to z.zweiterVersuch(i) } }

    /** Von wann bis wann [s] dauert jedes Spiel? Das erste ab 0, jedes bis zum Beginn des nächsten. */
    fun spiele(zeilen: List<Punktzeile>): List<ClosedFloatingPointRange<Double>> {
        val beginn = zeilen.filter { it.gewertet != null }.groupBy { it.gewertet!!.spiel }.values.map { g -> g.minOf { it.punkt.t } }.sorted()
        return beginn.indices.map { (if (it == 0) 0.0 else beginn[it])..(beginn.getOrNull(it + 1) ?: Double.POSITIVE_INFINITY) }
    }

    /**
     * Eine Zeile je Punkt für die Messdaten-Datei: Vorschläge und Angaben, damit sich die Erkennung am PC messen lässt.
     * vorher: Stand vor dem Punkt als Zahl der Punkte, Aufschläger zuerst; leer, wenn unbekannt.
     */
    fun datei(zeilen: List<Punktzeile>): String = buildString {
        fun s(x: Seite?) = when (x) { Seite.VORN -> "vorn"; Seite.HINTEN -> "hinten"; null -> "" }
        append("punkt;zeit_s;aufschlag;haelfte;ball_vorn;ende_s;grund;vorher;gewertet;stand;angabe;eigen;spieler_vorn;wechsel_angabe;schlaege;zweiter_angabe;favorit\n")
        for ((i, z) in zeilen.withIndex()) {
            val p = z.punkt
            append(listOf(i + 1, "%.2f".format(java.util.Locale.US, p.t), s(p.seite), if (p.haelfte == Haelfte.EINSTAND) "einstand" else "vorteil",
                "%.3f".format(java.util.Locale.US, p.ende.vorn), "%.2f".format(java.util.Locale.US, p.ende.t), p.ende.grund,
                z.gewertet?.takeIf { it.bekannt }?.vorher?.let { "${it.auf}:${it.rueck}" } ?: "", s(z.gewertet?.gewinner), z.stand,
                if (z.angabe?.zaehlt == false) "zählt nicht" else s(z.angabe?.gewinner), if (z.eigen) 1 else 0, z.werVorn, z.angabe?.wechsel?.let { if (it) 1 else 0 } ?: "",
                p.ende.schlaege, z.angabe?.zweiter?.let { if (it) 1 else 0 } ?: "", if (z.favorit) 1 else 0).joinToString(";")).append('\n')
        }
    }

    /** Gemessene Farben der Oberteile für die Messdaten-Datei, damit sich auch die Seitenwechsel am PC nachrechnen lassen. */
    fun farben(vorschlaege: List<Punktvorschlag>): String = buildString {
        append("zeit_s;seite;y;u;v\n")
        for (p in vorschlaege) for ((seite, h) in listOf("hinten" to p.hemdHinten, "vorn" to p.hemdVorn)) if (h != null) {
            append("%.2f;%s;%s\n".format(java.util.Locale.US, p.t, seite, h.joinToString(";")))
        }
    }
}
