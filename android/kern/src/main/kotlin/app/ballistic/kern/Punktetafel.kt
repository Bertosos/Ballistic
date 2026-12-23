package app.ballistic.kern

import kotlin.math.abs

/**
 * Was der Nutzer zu einem Punkt sagt. t: Zeit des 1. Aufschlags; danach findet sich der Punkt auch nach einer neuen Auswertung
 * wieder. eigen: von ihm hinzugefügt, weil der Aufschlag nicht erkannt wurde.
 */
data class Angabe(
    val t: Double, val seite: Seite, val haelfte: Haelfte, val gewinner: Seite? = null, val zaehlt: Boolean = true, val eigen: Boolean = false,
)

/** Eine Zeile der Punkteliste: Vorschlag, Angabe des Nutzers und der Spielstand aus allen Punkten zusammen. */
class Punktzeile(val punkt: Punktvorschlag, val angabe: Angabe?, /** null: zählt nicht */ val gewertet: Gewertet?) {
    val bestaetigt get() = angabe?.gewinner != null
    val eigen get() = angabe?.eigen == true

    /**
     * Über alle möglichen Spielstände deutlich der wahrscheinlichste Gewinner, oder der Nutzer hat es gesagt. Muss der Spielstand
     * irgendeinen Punkt eines Spiels umdrehen, werden damit alle unsicher, die es gewesen sein können.
     */
    val sicher get() = gewertet == null || bestaetigt || gewertet.wahrscheinlich >= 0.9

    /** Stand nach dem Punkt, Aufschläger zuerst. */
    val stand get() = when {
        gewertet == null -> "zählt nicht"
        !gewertet.bekannt -> "?"
        gewertet.nachher.vorbei -> "Spiel"
        else -> text(gewertet.nachher, gewertet.seite)
    }

    companion object {
        private val ZAHL = listOf("0", "15", "30", "40")

        fun text(s: Stand, auf: Seite) = when {
            s.auf == 4 -> "Vorteil ${wer(auf)}"
            s.rueck == 4 -> "Vorteil ${wer(auf.andere)}"
            else -> "${ZAHL[s.auf]}:${ZAHL[s.rueck]}"
        }

        fun wer(s: Seite) = if (s == Seite.VORN) "vorn" else "hinten"
    }
}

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
                punkte.add(i + 1, Punktvorschlag(nach, p.seite, p.haelfte, p.ende))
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
        val stand = Spielstand.passe(
            zaehlen.map { punkte[it].seite to punkte[it].haelfte },
            zaehlen.map { i -> when (sagt[i]?.gewinner) { Seite.VORN -> 1.0; Seite.HINTEN -> 0.0; null -> punkte[i].ende.vorn.coerceIn(1e-3, 1 - 1e-3) } },
            anfang,
        )
        val je = zaehlen.withIndex().associate { (k, i) -> i to stand[k] }
        return punkte.indices.map { Punktzeile(punkte[it], sagt[it], je[it]) }
    }

    private fun offen(t: Double) = Punktende(0.5, t, "kein Vorschlag")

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
        append("punkt;zeit_s;aufschlag;haelfte;ball_vorn;ende_s;grund;vorher;gewertet;stand;angabe;eigen\n")
        for ((i, z) in zeilen.withIndex()) {
            val p = z.punkt
            append(listOf(i + 1, "%.2f".format(java.util.Locale.US, p.t), s(p.seite), if (p.haelfte == Haelfte.EINSTAND) "einstand" else "vorteil",
                "%.3f".format(java.util.Locale.US, p.ende.vorn), "%.2f".format(java.util.Locale.US, p.ende.t), p.ende.grund,
                z.gewertet?.takeIf { it.bekannt }?.vorher?.let { "${it.auf}:${it.rueck}" } ?: "", s(z.gewertet?.gewinner), z.stand,
                if (z.angabe?.zaehlt == false) "zählt nicht" else s(z.angabe?.gewinner), if (z.eigen) 1 else 0).joinToString(";")).append('\n')
        }
    }
}
