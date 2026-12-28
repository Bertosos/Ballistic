package app.ballistic.kern

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Schlag oder Aufsprung, soweit ihn die Statistik braucht. seite: die des Schlägers oder die, auf der der Ball aufsprang. */
class Ballkontakt(
    val aufsprung: Boolean, val t: Double, val seite: Seite, val x: Double, val y: Double,
    val aufschlag: Boolean = false, /** Tempo gleich nach dem Schlag; null: nicht messbar */ val kmh: Double? = null, val geschaetzt: Boolean = false,
    /** Aufsprung: neben dem Feld */ val aus: Boolean = false, /** Schlag: siehe [Ereignis.rechts] */ val rechts: Boolean? = null,
    /** Schlag: siehe [Ereignis.volley] */ val volley: Boolean = false, /** Schlag: Höhe des Treffpunkts [m] */ val hoehe: Double = 0.0,
    /** Schlag: Das gemessene Tempo war unglaubwürdig, deshalb fehlt es, siehe [Ereignis.tempoGilt] */ val verworfen: Boolean = false,
    /** Schlag: siehe [Ereignis.haltung] */ val haltung: Haltung? = null,
    /** Aufsprung: siehe [KnapperBall.knapp] */ val knapp: Boolean = false,
    /** Aufschlag: gemessen, siehe [Abschlaghoehe]; hoehe ist dort nur angenommen */ val abschlaghoehe: Double? = null,
) {
    /** Bei Schlägen ohne messbares Tempo ist meist auch der Treffpunkt unbekannt (0, 0). */
    val ortBekannt get() = x != 0.0 || y != 0.0
    fun art(linkshaender: Boolean) = Schlagart.aus(rechts, haltung, linkshaender)
}

/** Wie oft von wie vielen Malen. */
data class Quote(val ja: Int = 0, val von: Int = 0) {
    operator fun plus(treffer: Boolean) = Quote(ja + if (treffer) 1 else 0, von + 1)
}

/** Gemessene Tempi in km/h, jeweils mit der Angabe, ob nur geschätzt. */
class Tempo {
    private val alle = ArrayList<Pair<Double, Boolean>>()
    operator fun plusAssign(b: Ballkontakt) { b.kmh?.let { alle += it to b.geschaetzt } }
    val anzahl get() = alle.size
    val mittel get() = if (alle.isEmpty()) null else alle.map { it.first }.average()
    val geschaetzt get() = alle.count { it.second } * 2 >= alle.size
    /** So weit läge das Mittel bei gleich vielen anderen Schlägen etwa daneben [km/h] (Standardfehler). */
    val zufall: Double get() {
        val m = mittel ?: return Double.POSITIVE_INFINITY
        return if (alle.size < 2) Double.POSITIVE_INFINITY else sqrt(alle.sumOf { (it.first - m) * (it.first - m) } / (alle.size - 1) / alle.size)
    }
}

enum class Zone(val text: String) { AUSSEN("außen"), KOERPER("Körper"), MITTE("Mitte") }

/**
 * Wohin ein Aufschlag ging, vom Aufschläger aus gesehen: Netz bei y = 0, das Aufschlagfeld dahinter; x nach rechts. Von der
 * Einstandseite geht er ins linke Feld (x < 0). Ein Aufschlag, mit dem weitergespielt wurde, war drin, auch wenn der gemessene
 * Aufsprung knapp daneben liegt.
 */
class Aufschlagort(
    val t: Double, x: Double, y: Double, val haelfte: Haelfte, /** null: unbekannt */ val zweiter: Boolean?, val drin: Boolean,
    /** Punkt gewonnen? Nur bei Aufschlägen, die drin waren. */ val gewonnen: Boolean, val kmh: Double?, val geschaetzt: Boolean,
) {
    private val feld = if (haelfte == Haelfte.EINSTAND) -Platz.EINZEL..0.0 else 0.0..Platz.EINZEL
    val x = if (drin) x.coerceIn(feld) else x
    val y = if (drin) y.coerceIn(0.0, Platz.AUFSCHLAGLINIE) else y
    val zone get() = Zone.entries[2 - (abs(x) / (Platz.EINZEL / 3)).toInt().coerceIn(0, 2)]
}

/**
 * Wo ein Schlag im Ballwechsel getroffen wurde oder aufsprang, vom Schläger aus gesehen: Netz bei y = 0, das eigene Feld davor
 * (y < 0), das des Gegners dahinter; x nach rechts. drin: kein Fehler.
 */
class Schlagort(val t: Double, val x: Double, val y: Double, val drin: Boolean, /** Punkt gewonnen? */ val gewonnen: Boolean, /** null: nicht erkannt */ val art: Schlagart? = null, val volley: Boolean = false)

class Spielerwerte {
    var asse = 0; internal set
    var doppelfehler = 0; internal set
    var ersterDrin = Quote(); internal set
    var punkteErster = Quote(); internal set
    var punkteZweiter = Quote(); internal set
    var breakAbgewehrt = Quote(); internal set
    var breakGenutzt = Quote(); internal set
    var aufschlagspiele = Quote(); internal set
    var returnErster = Quote(); internal set
    var returnZweiter = Quote(); internal set
    var punkte = Quote(); internal set
    var serie = 0; internal set
    /** Ohne Asse und Doppelfehler, soweit das Ende klar ist; siehe [Punktzeile.abschluss]. */
    var winner = 0; internal set
    var fehler = 0; internal set
    /** Gewonnene Punkte nach Länge des Ballwechsels, siehe [Statistik.LAENGEN]. */
    val laengen = Array(Statistik.LAENGEN.size) { Quote() }
    /** Nur Aufschläge, mit denen gespielt wurde: Fehler zählen wie bei der ATP nicht mit. */
    val tempoErster = Tempo()
    val tempoZweiter = Tempo()
    val tempoSchlaege = Tempo()
    val tempoVorhand = Tempo()
    val tempoRueckhand = Tempo()
    /** Weder als Vorhand noch als Rückhand erkannt; im ganzen Match war das vor der Körperhaltung (0.24.0) jeder zweite Schlag. */
    val tempoOffen = Tempo()
    /** Einzelne Werte liegen weit daneben, das Mittel nicht: siehe [Schnellste]. */
    var schnellste: Map<Schnitt.Schlaege, Schnellschlag> = emptyMap(); internal set

    /** Vorhände unter den Schlägen im Ballwechsel, deren Art erkannt ist. */
    var vorhand = Quote(); internal set
    var volleys = 0; internal set
    /** Punkte, in denen er mindestens einen Volley schlug. */
    var volleyPunkte = Quote(); internal set
    /** Alle Aufschläge, auch die Fehler; [orte] nur, wenn der Aufsprung zu sehen war. */
    var aufschlaege = 0; internal set
    val orte = ArrayList<Aufschlagort>()
    /** Alle Aufschläge, bei denen sie messbar war [m]. */
    val abschlaghoehen = ArrayList<Double>()
    /** Die mittlere davon: Von hinten liegen einzelne weit daneben, das zöge einen Durchschnitt mit. */
    val abschlaghoehe get() = if (abschlaghoehen.isEmpty()) null else median(abschlaghoehen.toDoubleArray())

    /** Schläge im Ballwechsel ohne Aufschläge; [platzierung] nur, wenn der Aufsprung, [position] nur, wenn der Treffpunkt bekannt ist. */
    var schlaege = 0; internal set
    val platzierung = ArrayList<Schlagort>()
    val position = ArrayList<Schlagort>()
}

/** Ein Wert zum Anzeigen. menge: zum Vergleichen; null: keine Angabe. anteil: menge ist ein Anteil von 0 bis 1. zufall: bei Mittelwerten [Tempo.zufall]. */
class Statistikwert(val text: String, val zusatz: String, val menge: Double?, val anteil: Boolean, val zufall: Double = 0.0)

/** mehrIstBesser null: Der Unterschied sagt nichts darüber, wer besser spielt. */
class Statistikzeile(val titel: String, val werte: List<Statistikwert>, private val mehrIstBesser: Boolean? = true) {
    /** Hat dieser Spieler den besseren Wert? Keiner, wenn beide gleich dastehen oder der Unterschied von Mittelwerten Zufall sein kann. */
    fun besser(spieler: Int): Boolean {
        if (mehrIstBesser == null) return false
        val a = werte[spieler].menge ?: return false
        val b = werte[1 - spieler].menge ?: return false
        if (werte[0].text.removePrefix("~") == werte[1].text.removePrefix("~") || abs(a - b) < 2 * hypot(werte[0].zufall, werte[1].zufall)) return false
        return if (mehrIstBesser) a > b else a < b
    }
}

class Statistikgruppe(val titel: String, val zeilen: List<Statistikzeile>)

/** Statistik je Spieler wie bei der ATP, aus der Punkteliste und den Schlägen. Spieler 0 stand beim ersten Punkt vorn. */
class Statistik private constructor(val spieler: List<Spielerwerte>, val punkte: Int, /** Gewinner nur vermutet */ val unsicher: Int, val laengster: Int,
    /** Winner oder Fehler? */ val offenesEnde: Int = 0) {
    val gruppen: List<Statistikgruppe> by lazy {
        fun zahl(titel: String, mehr: Boolean? = true, w: (Spielerwerte) -> Int) =
            Statistikzeile(titel, spieler.map { Statistikwert("${w(it)}", "", w(it).toDouble(), false) }, mehr)
        fun quote(titel: String, mehr: Boolean? = true, w: (Spielerwerte) -> Quote) = Statistikzeile(titel, spieler.map { s ->
            val q = w(s)
            if (q.von == 0) Statistikwert("–", "", null, true)
            else Statistikwert(String.format(Locale.GERMANY, "%.0f %%", 100.0 * q.ja / q.von), "${q.ja}/${q.von}", q.ja.toDouble() / q.von, true)
        }, mehr)
        fun tempo(titel: String, w: (Spielerwerte) -> Double?, ungefaehr: (Spielerwerte) -> Boolean, zufall: (Spielerwerte) -> Double = { 0.0 }) = Statistikzeile(titel, spieler.map { s ->
            val v = w(s)
            if (v == null) Statistikwert("–", "", null, false)
            else Statistikwert(String.format(Locale.GERMANY, "%s%.0f km/h", if (ungefaehr(s)) "~" else "", v), "", v, false, zufall(s))
        })
        fun mittel(titel: String, w: (Spielerwerte) -> Tempo) = tempo(titel, { w(it).mittel }, { w(it).geschaetzt }, { w(it).zufall })
        fun spitze(titel: String, art: Schnitt.Schlaege) = tempo(titel, { it.schnellste[art]?.kmh }, { it.schnellste[art]?.geschaetzt == true })
        listOf(
            Statistikgruppe("Aufschlag", listOf(
                zahl("Asse") { it.asse },
                zahl("Doppelfehler", false) { it.doppelfehler },
                quote("1. Aufschlag im Feld") { it.ersterDrin },
                quote("Punkte mit 1. Aufschlag") { it.punkteErster },
                quote("Punkte mit 2. Aufschlag") { it.punkteZweiter },
                quote("Breakbälle abgewehrt") { it.breakAbgewehrt },
                quote("Aufschlagspiele gewonnen") { it.aufschlagspiele },
                // Auf mehr als 10 cm genau ist sie nicht. Wer größer ist, trifft höher; besser ist das nicht
                Statistikzeile("Mittlere Abschlaghöhe", spieler.map { s ->
                    val z = s.abschlaghoehe
                    if (z == null) Statistikwert("–", "", null, false)
                    else Statistikwert(String.format(Locale.GERMANY, "%s%.1f m", if (s.abschlaghoehen.size < WENIGE) "~" else "", z), "", z, false)
                }, null),
            )),
            Statistikgruppe("Return", listOf(
                quote("Punkte gegen 1. Aufschlag") { it.returnErster },
                quote("Punkte gegen 2. Aufschlag") { it.returnZweiter },
                quote("Breakbälle genutzt") { it.breakGenutzt },
            )),
            Statistikgruppe("Punkte", listOf(
                quote("Punkte gewonnen") { it.punkte },
                zahl("Längste Punkteserie") { it.serie },
            ) + if (spieler.all { it.winner + it.fehler == 0 }) emptyList() else listOf(
                zahl("Winner (ohne Asse)") { it.winner },
                zahl("Fehler (ohne Doppelfehler)", false) { it.fehler },
            )),
            Statistikgruppe("Gewonnen nach Länge des Ballwechsels", LAENGEN.mapIndexed { i, l ->
                quote("${l.first}${if (l.last == Int.MAX_VALUE) "+" else "–${l.last}"} Schläge") { it.laengen[i] }
            }),
            Statistikgruppe("Tempo", listOf(
                spitze("Schnellster Aufschlag", Schnitt.Schlaege.AUFSCHLAG),
                spitze("Schnellste Vorhand", Schnitt.Schlaege.VORHAND),
                spitze("Schnellste Rückhand", Schnitt.Schlaege.RUECKHAND),
                mittel("1. Aufschlag Ø") { it.tempoErster },
                mittel("2. Aufschlag Ø") { it.tempoZweiter },
                mittel("Schläge im Ballwechsel Ø") { it.tempoSchlaege },
                mittel("Vorhand Ø") { it.tempoVorhand },
                mittel("Rückhand Ø") { it.tempoRueckhand },
            ) + if (spieler.all { it.vorhand.von == 0 }) emptyList() else listOf(mittel("Übrige Ø (Art nicht erkannt)") { it.tempoOffen })),
            Statistikgruppe("Schläge im Ballwechsel, soweit erkannt", listOf(
                quote("Vorhand", null) { it.vorhand },
                quote("Rückhand", null) { Quote(it.vorhand.von - it.vorhand.ja, it.vorhand.von) },
                quote("Art nicht erkannt", null) { Quote(it.schlaege - it.vorhand.von, if (it.vorhand.von == 0) 0 else it.schlaege) },
            ) + if (spieler.all { it.volleys == 0 }) emptyList() else listOf(
                zahl("Volleys", null) { it.volleys },
                quote("Punkte mit Volley gewonnen") { it.volleyPunkte },
            )),
        ).map { g -> Statistikgruppe(g.titel, g.zeilen.filter { z -> z.werte.any { it.menge != null } }) }.filter { it.zeilen.isNotEmpty() }
    }

    /** Das Wichtigste für eine Tafel im Video: Aufschlag, Return und gewonnene Punkte. */
    val kurz get() = gruppen.flatMap { it.zeilen }.filter { it.titel in KURZ }

    /** Als Text für den Bericht und zum Teilen. reihe: Spieler von links nach rechts mit ihren Namen. */
    fun text(reihe: List<Pair<Int, String>>): String = buildString {
        append("Statistik: ").append(reihe.joinToString(" | ") { it.second })
        append("\n").append(kopf)
        for (g in gruppen) {
            append("\n\n").append(g.titel)
            for (z in g.zeilen) append("\n  ").append(z.titel).append(": ").append(reihe.joinToString(" | ") { (s, _) ->
                z.werte[s].run { if (zusatz.isEmpty()) text else "$text ($zusatz)" }
            })
        }
    }

    val kopf get() = "$punkte ${if (punkte == 1) "Punkt" else "Punkte"}" + (if (unsicher > 0) ", davon $unsicher unsicher" else "") +
        (if (offenesEnde > 0 && spieler.any { it.winner + it.fehler > 0 }) " · $offenesEnde mal offen, ob Winner oder Fehler" else "") + if (laengster > 0) " · längster Ballwechsel $laengster ${if (laengster == 1) "Schlag" else "Schläge"}" else ""

    companion object {
        internal val KURZ = listOf("Asse", "Doppelfehler", "1. Aufschlag im Feld", "Punkte mit 1. Aufschlag", "Punkte mit 2. Aufschlag", "Breakbälle genutzt", "Punkte gewonnen")

        /** Schläge je Ballwechsel, mit Aufschlag und dem letzten Schlag. */
        val LAENGEN = listOf(0..4, 5..8, 9..Int.MAX_VALUE)
        private const val GLEICH = 0.05 // s; Punkteliste und Schläge nennen dieselbe Zeit
        private const val WENIGE = 5 // Aufschläge; darunter ist die mittlere Abschlaghöhe nur ungefähr
        private const val MAX_FLUG = 1.5 // s; länger ist kein Aufschlag unterwegs
        private const val MAX_FLUG_SCHLAG = 3.5 // s, für hohe Bälle

        /** Aufsprung dieses Schlags drüben, wenn er zu sehen war. */
        internal fun landung(ball: List<Ballkontakt>, schlag: Int): Ballkontakt? {
            val b = ball[schlag]
            return ball.getOrNull(schlag + 1)?.takeIf { it.aufsprung && it.seite != b.seite && it.t - b.t < if (b.aufschlag) MAX_FLUG else MAX_FLUG_SCHLAG }
        }

        /** linkshaender: je Spieler. nur: Nummern in der Punkteliste, etwa die eines Satzes; null: alle. */
        fun aus(zeilen: List<Punktzeile>, ball: List<Ballkontakt>, linkshaender: List<Boolean> = listOf(false, false), nur: Set<Int>? = null): Statistik {
            val w = listOf(Spielerwerte(), Spielerwerte())
            val alle = zeilen.filter { it.gewertet != null }
            val gezaehlt = if (nur == null) alle else zeilen.filterIndexed { i, z -> z.gewertet != null && i in nur }
            val folgt = alle.zipWithNext().toMap()
            var laengster = 0
            var offen = 0
            var serie = 0 to -1
            for (z in gezaehlt) {
                val p = z.punkt; val g = z.gewertet!!
                val auf = z.spieler(g.seite); val sieger = z.spieler(g.gewinner)
                val a = w[auf]; val r = w[1 - auf]
                val zweiter = z.zweiter

                val doppelfehler = z.doppelfehler
                val schlaege = z.schlaege
                if (doppelfehler) a.doppelfehler++
                if (schlaege == 1) a.asse++
                if (zweiter != null) {
                    a.ersterDrin += !zweiter
                    if (zweiter) { a.punkteZweiter += sieger == auf; r.returnZweiter += sieger != auf }
                    else { a.punkteErster += sieger == auf; r.returnErster += sieger != auf }
                }
                if (Lage.BREAKBALL.gilt(g)) { a.breakAbgewehrt += sieger == auf; r.breakGenutzt += sieger != auf }
                for (s in 0..1) w[s].punkte += s == sieger
                when (z.abschluss) {
                    Abschluss.WINNER -> w[sieger].winner++
                    Abschluss.FEHLER -> w[1 - sieger].fehler++
                    null -> offen++
                    else -> {}
                }
                if (schlaege != null) {
                    laengster = maxOf(laengster, schlaege)
                    val l = LAENGEN.indexOfFirst { schlaege in it }
                    for (s in 0..1) w[s].laengen[l] += s == sieger
                }
                serie = if (serie.second == sieger) serie.first + 1 to sieger else 1 to sieger
                w[sieger].serie = maxOf(w[sieger].serie, serie.first)
                if (!g.vorher.tiebreak) Punktetafel.spielsieger(z, folgt[z])?.let { a.aufschlagspiele += it == auf }

                val n = p.aufschlaege.size
                a.aufschlaege += n
                for ((i, t) in p.aufschlaege.withIndex()) {
                    val b = ball.indexOfFirst { it.aufschlag && abs(it.t - t) < GLEICH }.takeIf { it >= 0 } ?: continue
                    ball[b].abschlaghoehe?.let { a.abschlaghoehen += it }
                    val letzter = i == n - 1
                    val drin = letzter && !doppelfehler // mit ihm wurde gespielt, auch wenn er knapp im Aus gemessen ist
                    val zweiterVersuch = z.zweiterVersuch(i)
                    if (drin) when (zweiterVersuch) { true -> a.tempoZweiter += ball[b]; false -> a.tempoErster += ball[b]; null -> {} }
                    val o = landung(ball, b) ?: continue
                    val s = if (g.seite == Seite.VORN) 1 else -1
                    a.orte += Aufschlagort(t, s * o.x, s * o.y, p.haelfte, zweiterVersuch, drin, drin && sieger == auf, ball[b].kmh, ball[b].geschaetzt)
                }
                val schlagfolge = ball.indices.filter { ball[it].run { !aufsprung && !aufschlag && t > p.aufschlaege.last() && t < z.ausgang.t + GLEICH } }
                for (i in schlagfolge) {
                    val b = ball[i]
                    val wer = z.spieler(b.seite)
                    val art = b.art(linkshaender[wer])
                    w[wer].tempoSchlaege += b
                    if (art == null) w[wer].tempoOffen += b else {
                        w[wer].vorhand += art == Schlagart.VORHAND
                        (if (art == Schlagart.VORHAND) w[wer].tempoVorhand else w[wer].tempoRueckhand) += b
                    }
                    w[wer].schlaege++
                    if (b.volley) w[wer].volleys++
                    val gut = i != schlagfolge.last() || wer == sieger // sonst war es der Fehler zum Punktende
                    val s = if (b.seite == Seite.VORN) 1 else -1
                    if (b.ortBekannt && s * b.y < 0) w[wer].position += Schlagort(b.t, s * b.x, s * b.y, gut, wer == sieger, art, b.volley)
                    val o = landung(ball, i) ?: continue
                    w[wer].platzierung += Schlagort(b.t, s * o.x, s * o.y, gut || !o.aus, wer == sieger, art, b.volley)
                }
                for (s in schlagfolge.filter { ball[it].volley }.map { z.spieler(ball[it].seite) }.distinct()) w[s].volleyPunkte += s == sieger
            }
            for (i in 0..1) w[i].schnellste = listOf(Schnitt.Schlaege.AUFSCHLAG, Schnitt.Schlaege.VORHAND, Schnitt.Schlaege.RUECKHAND).mapNotNull { x ->
                Schnellste.finde(zeilen, ball, x, 1, i, nur?.filter { zeilen[it].gewertet != null }, linkshaender).firstOrNull()?.let { x to it }
            }.toMap()
            return Statistik(w, gezaehlt.size, gezaehlt.count { !it.sicher }, laengster, offen)
        }
    }
}
