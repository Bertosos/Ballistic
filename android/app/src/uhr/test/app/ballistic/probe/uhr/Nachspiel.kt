package app.ballistic.probe.uhr

import app.ballistic.core.CourtHalf
import app.ballistic.core.Match
import app.ballistic.core.Side
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktende
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Seite
import java.io.File
import java.util.Random
import kotlin.math.exp
import kotlin.math.max
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Spielt ein echtes Match nach: wer jeden Punkt gewann, wie lange er dauerte und wie viel Zeit dazwischen lag, stammt aus Videos mit
 * bekanntem Ergebnis. Erfunden ist, wie sich der Nutzer an der Uhr vertut und was das Video falsch erkennt. Echte Aufnahmen mit Uhr
 * und Video zugleich gibt es noch nicht; die Häufigkeiten sind Annahmen.
 */
internal class Nachspiel(gewinner: List<Int>, dauern: List<Double>, pausen: List<Double>, saat: Long, val fehler: Fehler = Fehler(), erster: Int = 0) {
    /** vergisst: so oft vergisst der Nutzer einen Punkt; vertippt: so oft drückt er falsch; versatz: So viele Sekunden geht die Uhr falsch;
     * knopf: so oft drückt er bei einem Aufschlagfehler; netz: So oft geht vorher ein Netzroller, der wiederholt wird; dafür drückt er nichts. */
    class Fehler(val vergisst: Double = 0.04, val vertippt: Double = 0.03, val video: Boolean = true, val versatz: Double = 1.5, /** null: gemischt */ val art: Nachtrag? = null, val knopf: Double = 0.6, val netz: Double = 0.0)
    enum class Nachtrag { GLEICH_DER_REIHE_NACH, GLEICH_NEUER_ZUERST, SPAETER, ZURUECK_UND_NEU, NIE }

    class Punkt(val t: Double, val zweiter: Double?, val ende: Double, val ich: Boolean, val ichAuf: Boolean, val vorn: Seite /* Aufschlagseite */, val haelfte: Haelfte, val ichVorn: Boolean, /** Wann der 1. wiederholt wurde */ val netz: Double? = null) {
        val gewinner get() = if (ich == ichVorn) Seite.VORN else Seite.HINTEN
        var vergessen: Nachtrag? = null
    }

    private val r = Random(saat)
    /** So viele Sekunden geht die Uhr vor. */
    val vor = fehler.versatz * (2 * Random(saat + 1000).nextDouble() - 1)
    private fun ja(p: Double) = r.nextDouble() < p
    val punkte: List<Punkt>
    val eingaben = ArrayList<Eingabe>()
    val video = ArrayList<Punktvorschlag>()
    /** Je Punkt im Video der wahre; null: Fehlalarm */
    val wahr = ArrayList<Punkt?>()
    val dauer: Double

    init {
        var m = Match(Uhrpost.REGELN.copy(firstServer = erster))
        var t = 60.0; var verdreht = r.nextBoolean(); var letzteSeite: Side? = null; var letzterAuf = -1
        val l = ArrayList<Punkt>()
        for ((k, g) in gewinner.withIndex()) {
            if (m.isOver) break
            if (letzteSeite != null && letzterAuf >= 0 && m.nearPlayer != letzterAuf && ja(0.04)) verdreht = !verdreht // vergisst zu wechseln
            letzterAuf = m.nearPlayer; letzteSeite = m.sideOf(m.server)
            val zweiter = if (ja(0.35)) 8 + 4 * r.nextDouble() else null
            val netz = if (fehler.netz > 0 && ja(fehler.netz)) 8 + 4 * r.nextDouble() else null
            val ichVorn = (m.nearPlayer == 0) != verdreht
            val ende = t + (netz ?: 0.0) + (zweiter ?: 0.0) + max(1.5, dauern[k])
            l += Punkt(t, zweiter?.let { t + (netz ?: 0.0) + it }, ende, g == 0, m.server == 0, if ((m.server == 0) == ichVorn) Seite.VORN else Seite.HINTEN, if (m.serveSide == CourtHalf.DEUCE) Haelfte.EINSTAND else Haelfte.VORTEIL, ichVorn, netz?.let { t + it })
            m = m.point(g)
            t = ende + max(9.0, pausen[k])
        }
        punkte = l
        dauer = t
        druecke(erster)
        erkenne()
    }

    private fun druecke(erster: Int) {
        fun taste(t: Double, a: Art) { val s = (t + UHR + vor).toLong(); eingaben += Eingabe(eingaben.size + 1, a.nr, s, 1000 * s + 800) }
        fun p(x: Punkt) = if (x.ich) Art.PUNKT_ICH else Art.PUNKT_GEGNER
        fun falsch(x: Punkt) = if (x.ich) Art.PUNKT_GEGNER else Art.PUNKT_ICH
        taste(20.0, if (erster == 0) Art.START_ICH else Art.START_GEGNER)
        val offen = ArrayList<Punkt>()
        // Der Nutzer kennt den Spielstand und schaut nach dem Nachtragen auf die Uhr
        val soll = punkte.runningFold(Match(Uhrpost.REGELN.copy(firstServer = erster))) { m, x -> m.point(if (x.ich) 0 else 1) }
        fun uhr() = Uhrpost.staende(eingaben).last()!!
        fun stand(m: Match) = Triple(m.sets, m.currentGames, m.currentPoints.let { (a, b) -> if (!m.inTiebreak && minOf(a, b) >= 3) a - b else listOf(a, b) })
        fun stimmt(k: Int) = stand(uhr()) == stand(soll[k + 1])
        var zuletztFalsch: Punkt? = null
        for ((k, x) in punkte.withIndex()) {
            val bis = punkte.getOrNull(k + 1)?.t ?: (x.ende + 30)
            var t = x.ende + minOf(1.0 + exp(1.0 + 0.7 * r.nextGaussian()), bis - x.ende - 1.0) // meist 2 bis 8 s danach
            fun naechste(a: Art) { taste(t, a); t += 0.6 + 1.2 * r.nextDouble() }
            if (x.zweiter != null && ja(fehler.knopf)) taste(x.zweiter - 5, Art.FEHLER)
            if (zuletztFalsch != null) { // Vertippt, erst jetzt gemerkt: zurück und beide neu
                naechste(Art.ZURUECK); naechste(p(zuletztFalsch)); naechste(p(x)); zuletztFalsch = null
                continue
            }
            // Mehr als einer auf einmal, oder ganz am Ende eines Spiels: Das ist mit einer Uhr nicht mehr sicher zu klären
            if (offen.isEmpty() && k < punkte.size - 4 && ja(fehler.vergisst)) {
                x.vergessen = fehler.art ?: r.nextDouble().let { if (it < 0.5) Nachtrag.GLEICH_DER_REIHE_NACH else if (it < 0.7) Nachtrag.GLEICH_NEUER_ZUERST else if (it < 0.85) Nachtrag.SPAETER else if (it < 0.97) Nachtrag.ZURUECK_UND_NEU else Nachtrag.NIE }
                if (x.vergessen != Nachtrag.NIE) offen += x
                continue
            }
            val alt = offen.firstOrNull()
            when {
                alt == null -> if (ja(fehler.vertippt)) { naechste(falsch(x)); if (ja(0.7)) { t += 1; naechste(Art.ZURUECK); naechste(p(x)) } else if (k < punkte.size - 1) zuletztFalsch = x else { naechste(Art.ZURUECK); naechste(p(x)) } } else naechste(p(x))
                alt.vergessen == Nachtrag.GLEICH_DER_REIHE_NACH -> { naechste(p(alt)); naechste(p(x)); offen.clear() }
                alt.vergessen == Nachtrag.GLEICH_NEUER_ZUERST -> { naechste(p(x)); t += 2; naechste(p(alt)); offen.clear() }
                punkte.indexOf(alt) < k - 1 -> {
                    if (alt.vergessen == Nachtrag.SPAETER) { naechste(p(x)); t += 2; naechste(p(alt)) }
                    else { val dazwischen = punkte.subList(punkte.indexOf(alt) + 1, k); for (y in dazwischen) naechste(Art.ZURUECK); naechste(p(alt)); for (y in dazwischen) naechste(p(y)); naechste(p(x)) }
                    offen.clear()
                }
                else -> naechste(p(x))
            }
            // Nach dem Nachtragen, und sobald die Uhr ein Spiel anders zählt, stimmt etwas nicht: zurück bis dorthin und der Reihe nach
            val jetzt = uhr()
            if (if (alt != null && offen.isEmpty()) !stimmt(k) else jetzt.sets != soll[k + 1].sets || jetzt.currentGames != soll[k + 1].currentGames) {
                val davor = jetzt.points.runningFold(soll[0]) { m, x -> m.point(x.winner) }.map(::stand)
                val richtig = soll.subList(0, k + 2).map(::stand)
                val bis2 = davor.indices.last { davor[it] in richtig }
                t += 3
                while (uhr().points.size > bis2) naechste(Art.ZURUECK)
                for (y in punkte.subList(richtig.lastIndexOf(davor[bis2]), k + 1)) naechste(p(y))
                offen.clear()
            }
        }
        taste(dauer - 1, Art.ENDE)
    }

    /** Wählt zu diesen Punkten „Highlight“, so viele Sekunden nach dem Ende und vor dem nächsten Aufschlag. */
    fun mitHighlights(nach: Map<Int, Double>) = (eingaben + nach.map { (k, s) ->
        val t = (UHR + vor + minOf(punkte[k].ende + s, (punkte.getOrNull(k + 1)?.t ?: dauer) - 1)).toLong()
        Eingabe(0, Art.HIGHLIGHT.nr, t, 1000 * t + 800)
    }).sortedBy { it.zeit }.mapIndexed { i, e -> e.copy(nr = i + 1) }

    private fun erkenne() {
        fun vorn(x: Punkt): Double { val q = 0.55 + 0.43 * r.nextDouble(); val richtig = ja(q); return if ((x.gewinner == Seite.VORN) == richtig) q else 1 - q }
        fun dazu(t: List<Double>, s: Seite, h: Haelfte, p: Double, ende: Double, schlaege: Int, x: Punkt?) { video += Punktvorschlag(t, s, h, Punktende(p, ende, "Ball", schlaege)); wahr += x }
        for ((k, x) in punkte.withIndex()) {
            val bis = punkte.getOrNull(k + 1)?.t ?: dauer
            if (!fehler.video || !ja(0.04)) {
                val h = if (fehler.video && ja(0.03)) (if (x.haelfte == Haelfte.EINSTAND) Haelfte.VORTEIL else Haelfte.EINSTAND) else x.haelfte
                val s = if (fehler.video && ja(0.01)) x.vorn.andere else x.vorn
                val ende = if (fehler.video && ja(0.2)) minOf(x.ende + 8 * r.nextDouble(), bis - 1) else x.ende + 0.6 * r.nextGaussian()
                dazu(listOfNotNull(x.t.takeIf { x.zweiter == null || !ja(0.15) }, x.netz, x.zweiter), s, h, vorn(x), ende, 3, x)
            }
            if (fehler.video && ja(0.07) && bis - x.ende > 12) { // aufgetippt oder zurückgespielt
                val t = x.ende + 3 + r.nextDouble() * (bis - x.ende - 8)
                dazu(listOf(t), if (r.nextBoolean()) Seite.VORN else Seite.HINTEN, if (r.nextBoolean()) Haelfte.EINSTAND else Haelfte.VORTEIL, 0.3 + 0.4 * r.nextDouble(), t + 1, if (ja(0.7)) 1 else 3, null)
            }
        }
    }

    companion object {
        const val UHR = 1_798_000_000.0

        private val ordner = File("../../python/tools/prototyp/pruefdaten")
        private fun punkte(name: String) = Json.parseToJsonElement(File(ordner, "${name}_punkte.json").readText()).jsonObject.getValue("punkte").jsonArray.map { it.jsonObject }

        /** Wer gewann: 0 für Spieler A */
        val MATCHES: Map<String, List<Int>> by lazy { listOf("halle_74min", "halle_21min", "sand_17min", "sand_24min").associateWith { n -> punkte(n).map { if (it.getValue("gewinner").jsonPrimitive.content == "A") 0 else 1 } } }
        /** Ballwechsel aus den geschnittenen Videos, 0 bis 40 s */
        private val DAUERN by lazy { listOf("halle_21min", "sand_17min", "sand_24min").flatMap { n -> punkte(n).map { it.getValue("bis").jsonPrimitive.double - it.getValue("von").jsonPrimitive.double } }.map { it.coerceIn(1.5, 40.0) } }
        /** Aufschlag zu Aufschlag im ungeschnittenen Match */
        private val ABSTAENDE by lazy { punkte("halle_74min").map { it.getValue("t").jsonPrimitive.double }.zipWithNext { a, b -> b - a } }

        fun von(match: String, saat: Long, fehler: Fehler = Fehler()): Nachspiel {
            val r = Random(saat * 31 + match.hashCode())
            val g = MATCHES.getValue(match)
            val d = g.map { DAUERN[r.nextInt(DAUERN.size)] }
            return Nachspiel(g, d, d.map { ABSTAENDE[r.nextInt(ABSTAENDE.size)] - it }, saat, fehler, (saat % 2).toInt())
        }
    }
}
