package app.ballistic.probe.uhr

import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Angabe
import app.ballistic.kern.Punktende
import app.ballistic.kern.Punktetafel
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Seite
import app.ballistic.kern.Spielstand
import app.ballistic.kern.Uhrteil
import kotlin.math.abs

/**
 * Das Match der Uhr, das zu einem Video gehört, und was damit in der Punkteliste steht. Es geht immer vor, was der Nutzer dort selbst
 * angegeben hat. Alles von der Uhr trägt [Angabe.uhr] und lässt sich damit wieder entfernen. Fragliches steht mit „?“ da, bis der Nutzer es ansieht.
 * Übernommen werden:
 *  - Gewinner, 2. Aufschlag, von wo aufgeschlagen und wann gewechselt wurde: Damit stehen Spielstand und Namen richtig.
 *  - Was das Video zu viel erkannt hat, zählt nicht mehr.
 *  - „Highlight“ an der Uhr gibt dem letzten Punkt davor den Stern.
 *  - Punkte, die nur die Uhr kennt, sind hinzugefügt ([Angabe.eigen]) und immer fraglich, denn ihre Zeit ist geschätzt.
 */
internal class Uhrangaben private constructor(
    val match: List<Eingabe>, /** Beginn des Videos [s seit 1970, nach der Uhr] */ val beginn: Double, val abgleich: Abgleich, private val zeilen: List<Punktzeile>, dauer: Double,
) {
    private fun punkt(j: Int) = zeilen[j].punkt
    private val gestartet = match.first().zeit - beginn
    private val zuletzt = match.last { Art.von(it.art) in ZAEHLT }.zeit - beginn

    /** Erkannt, bevor an der Uhr gestartet wurde, also wohl Einspielen */
    val vorher = abgleich.nurVideo.filter { punkt(it).t < gestartet }
    /** Während des Matches erkannt, an der Uhr aber nicht gezählt. Nach dem letzten Druck weiß die Uhr nichts mehr. */
    val ungezaehlt = abgleich.nurVideo.filter { it !in vorher && punkt(it).t < zuletzt + NACHLAUF }
    val ergaenzt = abgleich.nurUhr.filter { it.t != null }

    /**
     * So heißen die Punkte mit Stern: wann sie im Video beginnen. Es zählt das Video und nicht, was an der Uhr zuletzt gedrückt war, denn der
     * Nutzer kann das Highlight vor oder nach dem Punkt wählen. Was er nach dem Ende des Videos wählt, gehört nicht hierher.
     */
    val highlights: Set<Double> = (abgleich.paare.map { punkt(it.video).run { t to aufschlaege.last() } } + ergaenzt.map { it.t!! to it.t }).sortedBy { it.first }.let { punkte ->
        match.filter { it.art == Art.HIGHLIGHT.nr }.map { it.zeit + 0.5 - beginn }.filter { it < dauer + SPAET }.mapNotNull { h -> punkte.lastOrNull { it.second + GESPIELT <= h }?.first }.toSet()
    }

    /**
     * Zwei Aufschläge im Video, aber an der Uhr kein Fehler: Er wurde vergessen, oder es war ein Netzroller und der 1. wurde wiederholt.
     * Gibt der Nutzer Fehler sonst fast immer ein, ist das Zweite wahrscheinlicher.
     */
    val glaubtFehlern = abgleich.paare.filter { punkt(it.video).aufschlaege.size == 2 }.let { zwei -> zwei.count { it.zweiter == true }.let { it >= 5 && it >= VERLAESSLICH * zwei.size } }

    private fun zweiter(p: Abgleich.Paar): Boolean? {
        val n = punkt(p.video).aufschlaege.size
        return p.zweiter.takeIf { it != false || n > 1 } ?: if (glaubtFehlern && n == 2) false else null
    }

    fun auf(alt: List<Angabe>): List<Angabe> {
        val neu = LinkedHashMap<Int, Angabe>()
        fun angabe(j: Int) = zeilen[j].angabe ?: punkt(j).run { Angabe(t, seite, haelfte) }
        fun Angabe.mit(gewinner: Seite, zweiter: Boolean?, wechsel: Boolean?, sicher: Boolean): Angabe {
            val s = t in highlights && !favorit
            val g = this.gewinner == null; val z = zweiter != null && this.zweiter == null; val w = wechsel != null && this.wechsel == null
            return copy(gewinner = this.gewinner ?: gewinner, zweiter = this.zweiter ?: zweiter, wechsel = this.wechsel ?: wechsel, favorit = favorit || s, uhr = Uhrteil(if (g) sicher else null, w, z, stern = s))
        }
        // Stand der Nutzer beim Punkt davor auf der anderen Seite?
        val alle = (abgleich.paare.map { punkt(it.video).t to it.ichVorn } + ergaenzt.map { it.t!! to it.ichVorn }).sortedBy { it.first }
        val wechsel = alle.zipWithNext().associate { (a, b) -> b.first to (a.second != b.second) }
        for (p in abgleich.paare) angabe(p.video).let { a -> val v = punkt(p.video)
            neu[p.video] = a.mit(p.gewinner, zweiter(p), wechsel[v.t], p.sicher || a.eigen).run { copy(uhr = uhr!!.copy(seite = p.seite.takeIf { it != v.seite }, haelfte = p.haelfte.takeIf { it != v.haelfte })) }
        }
        for (j in vorher + ungezaehlt) angabe(j).let { a -> if (!a.istPunkt) neu[j] = a.copy(zaehlt = false, uhr = Uhrteil(j in vorher || Spielstand.verdacht(punkt(j)) >= 0.5)) }
        val ersetzt = neu.keys.mapNotNull { zeilen[it].angabe }
        return ohne(alt).filter { a -> ersetzt.none { it == a } } + neu.values + ergaenzt.map { Angabe(it.t!!, it.seite, it.haelfte, eigen = true).mit(it.gewinner, it.zweiter, wechsel[it.t], false) }
    }

    /** null: Der Nutzer hat selbst einen angegeben, der bleibt. */
    fun anfang(jetzt: Anfangsstand, schonUebernommen: Boolean) = if (jetzt.angegeben && !schonUebernommen) null else abgleich.anfang.copy(vorsprung = jetzt.vorsprung)

    /** Was an der Uhr in der Zeit des Videos gezählt wurde. von, bis: Uhrzeit der ersten und letzten Eingabe [s seit 1970]. stand: ändert sich, wenn von der Uhr noch etwas kommt. */
    class Gezaehlt(val punkte: Int, val von: Long, val bis: Long, val stand: String)

    companion object {
        private val ZAEHLT = setOf(Art.PUNKT_ICH, Art.PUNKT_GEGNER, Art.FEHLER, Art.ZURUECK)
        private const val NACHLAUF = 60.0 // s
        private const val SPAET = 20 // s; gedrückt wird erst nach dem Punkt
        private const val GESPIELT = 3.0 // s; so lange dauern der kürzeste Punkt und der Weg durchs Menü mindestens
        private const val UHRZEIT = 30_000L // ms; weiter gehen Uhr und Handy nicht auseinander, beide stellen sich nach dem Netz oder GPS
        private const val VERLAESSLICH = 0.85 // an nachgespielten Matches: hilft dem, der jeden eingibt, und schadet kaum dem, der manchen vergisst; mit 0,75 schadete es schon bei jedem zehnten vergessenen
        private const val PASST = 0.7 // so viele Zuordnungen müssen sicher sein; an nachgespielten Matches waren es sonst mindestens 84 %, bei falscher Uhrzeit höchstens 67 %

        /** Jedes Match, das an der Uhr begonnen wurde. */
        fun matches(eingaben: List<Eingabe>): List<List<Eingabe>> {
            val start = eingaben.indices.filter { Art.von(eingaben[it].art).let { a -> a == Art.START_ICH || a == Art.START_GEGNER } }
            return start.mapIndexed { k, i -> eingaben.subList(i, start.getOrElse(k + 1) { eingaben.size }) }.filter { m -> m.any { it.art == Art.PUNKT_ICH.nr || it.art == Art.PUNKT_GEGNER.nr } }
        }

        /** gerueckt: dasselbe Match nach [ohnePausen]. beginn: des Videos [s seit 1970, nach der Uhr]. null: Da wurde nichts gezählt. */
        fun gezaehlt(match: List<Eingabe>, gerueckt: List<Eingabe>, beginn: Double, dauer: Double): Gezaehlt? {
            fun drin(zeit: Double) = zeit - beginn in 0.0..dauer + SPAET
            val e = match.indices.filter { Art.von(match[it].art) in ZAEHLT && drin(gerueckt[it].zeit.toDouble()) }.map { match[it] }
            val n = Uhrpunkt.aus(gerueckt).count { drin(it.zeit) }
            return if (n == 0 || e.isEmpty()) null else Gezaehlt(n, e.first().zeit, e.last().zeit, "${match.first().zeit};${match.size}")
        }

        /** So viele Millisekunden ist das Handy voraus. Kam alles erst später an, ist das unbekannt, und es gilt 0. */
        internal fun voraus(match: List<Eingabe>) = match.minOf { it.angekommen - 1000 * it.zeit }.let { if (abs(it) < UHRZEIT) it else 0 }

        /**
         * Besteht das Video aus mehreren Aufnahmen, fehlen darin die Pausen. Dann rücken die Eingaben so zusammen, als wäre es am Stück
         * aufgenommen. stelle: Uhrzeit am Handy [ms seit 1970] → Stelle im Video [s], beginn: Uhrzeit des ersten Bildes.
         */
        fun ohnePausen(match: List<Eingabe>, stelle: (Long) -> Double?, beginn: Long?): List<Eingabe> {
            val voraus = voraus(match)
            return match.map { e ->
                val t = beginn?.let { stelle(1000 * e.zeit + voraus) } ?: return match
                val weg = Math.round((1000 * e.zeit + voraus - beginn) / 1000.0 - t)
                e.copy(zeit = e.zeit - weg, angekommen = e.angekommen - 1000 * weg)
            }
        }

        /**
         * beginne: Zu diesen Zeiten kann das Video begonnen haben [ms seit 1970, nach dem Handy], die wahrscheinlichste zuerst. angaben: wie sie
         * jetzt sind. Es zählt, womit die meisten Punkte sicher zusammenpassen. null: keins passt.
         */
        fun suche(matches: List<List<Eingabe>>, beginne: List<Long>, video: List<Punktvorschlag>, angaben: List<Angabe>, dauer: Double): Uhrangaben? {
            val zeilen = Punktetafel.zeilen(video, ohne(angaben)).filter { it.angabe?.zaehlt != false }
            // Was der Nutzer sagt, ist mehr wert als das Video
            val punkte = zeilen.map { z -> z.angabe?.gewinner?.let { g -> z.punkt.run { Punktvorschlag(aufschlaege, seite, haelfte, Punktende(if (g == Seite.VORN) 0.97 else 0.03, ende.t, ende.grund, ende.schlaege)) } } ?: z.punkt }
            return matches.flatMap { m -> beginne.map { m to (it - voraus(m)) / 1000.0 } }.mapNotNull { (m, b) -> Abgleich.rechne(m, punkte, b, dauer)?.let { Uhrangaben(m, b, it, zeilen, dauer) } }
                .filter { u -> u.abgleich.paare.count { it.sicher } >= PASST * u.abgleich.paare.size }.maxByOrNull { u -> u.abgleich.paare.count { it.sicher } }
        }

        fun da(angaben: List<Angabe>) = angaben.any { it.uhr != null }

        /** Nur, was der Nutzer selbst sagt. */
        fun ohne(angaben: List<Angabe>) = angaben.filter { !(it.eigen && it.uhr?.sicher == false) }
            .map { a -> a.uhr?.let { u -> a.copy(gewinner = a.gewinner.takeIf { u.sicher == null }, zaehlt = a.zaehlt || u.sicher != null, zweiter = a.zweiter.takeIf { !u.zweiter }, wechsel = a.wechsel.takeIf { !u.wechsel }, favorit = a.favorit && !u.stern, uhr = null) } ?: a }
            .filter { !it.leer }
    }
}
