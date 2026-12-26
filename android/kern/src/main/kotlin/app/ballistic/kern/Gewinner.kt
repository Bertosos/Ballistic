package app.ballistic.kern

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Was über einen Schlag bekannt ist. Alle Abstände in Metern. */
class Schlagbild(
    val t: Double, val seite: Seite,
    var echt: Boolean = true, // Flugbahn oder Spieler passen zu einem Schlag (sonst Ausrollen, zweiter Aufsprung ...)
    var linie: DoubleArray? = null, // gesehener Aufsprung: Abstand zur Linie (+ = drin) und Unsicherheit
    var netz: Boolean = false, // am Netz hängen geblieben
    var landung: DoubleArray? = null, // vorhergesagte Landung: |x| und Abstand hinter dem Netz
    var ueberNetz: Double? = null, // vorhergesagte Höhe über der Netzkante
    var grenze: Double? = null, // so weit hinter dem Netz stand der Gegner, als er zurückschlug: Davor ist der Ball gelandet
)

/**
 * So endete der Punkt, falls eine bestimmte Seite gewonnen hat. t: letzter gültiger Schlag. schlaege: Länge des Ballwechsels mit
 * Aufschlag und letztem Schlag, auch wenn der ein Fehler war; 0: unbekannt. winner: Wahrscheinlichkeit, dass der Gewinner den letzten
 * Ball schlug und der andere ihn nicht erreichte; sonst machte der andere den Fehler. null: unbekannt.
 */
class Ausgang(val t: Double, val grund: String, val schlaege: Int = 0, val winner: Double? = null)

/** vorn: Wahrscheinlichkeit, dass der vordere Spieler gewonnen hat. falls: der Ausgang, je nachdem, wer gewonnen hat. */
class Punktende(val vorn: Double, private val fallsVorn: Ausgang, private val fallsHinten: Ausgang) {
    /** Nur ein Ausgang bekannt, der zum wahrscheinlichen Gewinner passt: Mit dem Aufschlag allein endete der Punkt sonst nicht. */
    constructor(vorn: Double, t: Double, grund: String, schlaege: Int = 0) :
        this(vorn, Ausgang(t, grund, if (schlaege == 1 && vorn <= 0.5) 0 else schlaege), Ausgang(t, grund, if (schlaege == 1 && vorn > 0.5) 0 else schlaege))

    val gewinner get() = if (vorn > 0.5) Seite.VORN else Seite.HINTEN
    fun falls(gewinner: Seite) = if (gewinner == Seite.VORN) fallsVorn else fallsHinten
    val t get() = falls(gewinner).t
    val grund get() = falls(gewinner).grund
    val schlaege get() = falls(gewinner).schlaege
}

/** Ein erkannter Punkt mit dem Urteil allein aus dem Ball; den Spielstand dazu rechnet [Spielstand]. */
class Punktvorschlag(
    val aufschlaege: List<Double>, val seite: Seite, val haelfte: Haelfte, val ende: Punktende,
    /** Farbe des Oberteils (Y, U, V) des Spielers hinten und vorn beim letzten Aufschlag, siehe [Kleidung]; null: nicht gemessen. */
    val hemdHinten: DoubleArray? = null, val hemdVorn: DoubleArray? = null,
) {
    val t get() = aufschlaege.first()

    /** Von Hand hinzugefügt: Über das Ende ist nichts bekannt. */
    val offen get() = ende.grund == OFFEN
    fun mit(hinten: DoubleArray?, vorn: DoubleArray?) = Punktvorschlag(aufschlaege, seite, haelfte, ende, hinten, vorn)

    companion object { const val OFFEN = "kein Vorschlag" }
}

/** Kleinster Abstand Ball - Spieler in Körperhöhen und |y| seiner Füße; null: nicht zu sehen. */
typealias Spielernaehe = (Double, Seite) -> Pair<Double?, Double?>

/** Wer hat den Punkt gewonnen? Vorschlag aus den Schlägen eines Ballwechsels (Port von points.py). */
class Gewinnersuche(private val kam: Kamera, private val doppel: Boolean = false, private val naehe: Spielernaehe = { _, _ -> null to null }) {
    private val px = kam.breite / 1920.0
    private val bild = Bildknicke(kam)
    private val oben = netzkante { Platz.netzhoehe(it) }
    private val unten = netzkante { 0.0 }

    private class Kante(val u: DoubleArray, val v: DoubleArray) {
        fun bei(x: Double): Double {
            if (x <= u.first()) return v.first()
            if (x >= u.last()) return v.last()
            val i = u.indexOfFirst { it > x }
            return v[i - 1] + (v[i] - v[i - 1]) * (x - u[i - 1]) / (u[i] - u[i - 1])
        }
    }

    private fun netzkante(hoehe: (Double) -> Double): Kante {
        val p = List(60) { val x = -5.4 + 10.8 * it / 59; kam.projiziere(x, 0.0, hoehe(x)) }
        return Kante(DoubleArray(60) { p[it][0] }, DoubleArray(60) { p[it][1] })
    }

    private fun verdeckt(u: Double, v: Double): Boolean {
        val m = 5 * px
        return u > oben.u.first() - m && u < oben.u.last() + m && v >= oben.bei(u) - m && v <= unten.bei(u) + m
    }

    /** Die Ballspur mit schnellem Zugriff auf Zeitabschnitte, denn Videos können Stunden lang sein. */
    private class Ball(val s: Spur, val fps: Double) {
        fun t(i: Int) = i / fps
        fun da(von: Double, bis: Double, passt: (Double) -> Boolean): IntArray =
            (max(0, (von * fps).toInt() - 1)..min(s.u.size - 1, (bis * fps).toInt() + 1)).filter { s.da(it) && passt(t(it)) }.toIntArray()
        fun reihe(von: Double, bis: Double): Reihe {
            val k = da(von, bis) { it in von..bis }
            return Reihe(DoubleArray(k.size) { t(k[it]) }, DoubleArray(k.size) { s.u[k[it]] }, DoubleArray(k.size) { s.v[k[it]] })
        }
    }

    private fun steigung(b: Ball, k: IntArray, y: DoubleArray): Double {
        val t0 = k.sumOf { b.t(it) } / k.size; val y0 = k.sumOf { y[it] } / k.size
        return k.sumOf { (b.t(it) - t0) * (y[it] - y0) } / k.sumOf { (b.t(it) - t0) * (b.t(it) - t0) }
    }

    /** Verliert der Ball vor oder hinter dem Netz schlagartig sein Tempo quer? Beim Aufsprung bliebe es erhalten. */
    private fun imNetz(b: Ball, von: Double, bis: Double): Boolean = b.da(von, bis) { it in von..bis }.any { i ->
        if (!verdeckt(b.s.u[i], b.s.v[i])) return@any false
        val t = b.t(i)
        val vor = b.da(t - 0.18, t) { it > t - 0.18 && it <= t }
        val nach = b.da(t, t + 0.21) { it >= t && it < t + 0.21 }
        if (vor.size < 4 || nach.size < 4) return@any false
        val au = steigung(b, vor, b.s.u); val av = steigung(b, vor, b.s.v)
        val bu = steigung(b, nach, b.s.u); val bv = steigung(b, nach, b.s.v)
        av > 0 && abs(au) > STOPP_PX * px && abs(bu) < 0.4 * abs(au) && hypot2(bu, bv) < 0.5 * hypot2(au, av)
    }

    /** Stellen (x, y), an denen der Ball im Bild fällt und gleich wieder steigt, als Punkt auf dem Boden. */
    private fun amBoden(b: Ball, von: Double, bis: Double): List<DoubleArray> = b.da(von, bis) { it in von..bis }.toList().mapNotNull { i ->
        val t = b.t(i)
        val vor = b.da(t - 0.18, t) { it > t - 0.18 && it < t }
        val nach = b.da(t, t + 0.18) { it > t && it < t + 0.18 }
        if (vor.size < 3 || nach.size < 2) return@mapNotNull null
        val u = b.s.u[i]; val v = b.s.v[i]
        if (v < max(vor.maxOf { b.s.v[it] }, nach.maxOf { b.s.v[it] }) || min(v - b.s.v[vor.first()], v - b.s.v[nach.last()]) <= 6 * px) return@mapNotNull null
        val folge = vor + i + nach
        if ((1 until folge.size).maxOf { abs(b.s.u[folge[it]] - b.s.u[folge[it - 1]]) } > 60 * px) return@mapNotNull null
        if (kam.strahl(u, v)[2] < 0) kam.aufHoehe(u, v, Platz.BALLRADIUS) else null
    }

    /**
     * Ballspur nach einem Schlag (von bis bis), am Ende mit den einzelnen Treffern des Netzes verlängert. Beim Verknüpfen fehlt oft
     * gerade das Ende: Wo der Ball ins Netz geht oder weit hinten aufspringt, knickt seine Bahn, danach ist er langsam.
     */
    private fun verlaengert(b: Ball, baelle: (Int) -> List<DoubleArray>, von: Double, bis: Double): Reihe {
        val k = b.da(von, bis) { it > von && it <= bis }.toMutableList()
        val u = k.mapTo(ArrayList()) { b.s.u[it] }; val v = k.mapTo(ArrayList()) { b.s.v[it] }
        fun tempo(y: List<Double>): Double {
            val n = min(6, k.size); val t = k.takeLast(n).map { b.t(it) }; val z = y.takeLast(n)
            val t0 = t.sum() / n; val z0 = z.sum() / n
            return t.indices.sumOf { (t[it] - t0) * (z[it] - z0) } / t.sumOf { (it - t0) * (it - t0) }
        }
        while (k.size >= 4) {
            val f = k.last(); val du = tempo(u); val dv = tempo(v)
            val weiter = (f + 1 until b.s.groesse).asSequence().takeWhile { b.t(it) - b.t(f) <= LUECKE + 1e-6 && b.t(it) <= bis }.firstNotNullOfOrNull { i ->
                val g = b.t(i) - b.t(f)
                fun fehlt(p: DoubleArray) = hypot2(p[0] - u.last() - du * g, p[1] - v.last() - dv * g)
                // Auch ein Knick auf dem Weg ist erlaubt
                baelle(i).minByOrNull { fehlt(it) }?.takeIf { fehlt(it) < (8 + 90 * g) * px + 1.2 * hypot2(du, dv) * g }?.let { i to it }
            } ?: break
            k += weiter.first; u += weiter.second[0]; v += weiter.second[1]
        }
        return Reihe(DoubleArray(k.size) { b.t(k[it]) }, u.toDoubleArray(), v.toDoubleArray())
    }

    /** Ergänzt beim letzten Schlag den Aufsprung oder das Netz, wenn die Ballspur vorher abbricht. */
    private fun siehNochmal(b: Ball, baelle: (Int) -> List<DoubleArray>, q: Schlagbild, bis: Double) {
        val s = if (q.seite == Seite.VORN) 1 else -1
        val ende = min(bis, q.t + LANDET_BIS) - 0.02
        val auf = bild.aufsprung(verlaengert(b, baelle, q.t, ende), q.t + 0.15, ende, s) ?: return
        val x = auf.ort[0]; val y = auf.ort[1]
        q.echt = true
        if (s * y < AM_NETZ) q.netz = true
        else {
            val feld = halbfeld(q.seite.andere, doppel)
            q.linie = doubleArrayOf(feld.abstand(x, y), kam.unsicherheit(x, y, feld, auf.fehlerPx))
        }
    }

    private class Vorhersage(val landung: DoubleArray, val ueberNetz: Double?, val gesehen: Double)

    /** Landung ohne gesehenen Aufsprung. */
    private fun sageVorher(b: Ball, h: Ereignis, bis: Double, tiefe: Double?): Vorhersage? {
        val da = b.da(h.t + 0.05, bis) { it > h.t + 0.05 && it < bis }
        if (da.size < 5) return null
        val s = if (h.seite == Seite.HINTEN) 1 else -1
        val r = b.reihe(h.t - 0.5, bis + 0.5)
        val ende = min(r.verfolge(b.t(da[4]), 1, kam.hoehe / 720.0), bis)
        val f = bild.flugAbSpieler(r, h.t, s, tiefe ?: Schlagauswertung.SCHLAGTIEFE, h.aufschlag, ende, null) ?: return null
        val n = 580
        val z = f.zustand(DoubleArray(n) { h.t + 0.1 + 0.005 * it })
        val unten = (0 until n).firstOrNull { z[6 * it + 2] <= Platz.BALLRADIUS } ?: return null
        val drueber = (0 until n).firstOrNull { s * z[6 * it + 1] <= 0 }
        return Vorhersage(doubleArrayOf(abs(z[6 * unten]), -s * z[6 * unten + 1]),
            drueber?.let { z[6 * it + 2] - Platz.netzhoehe(z[6 * it]) }, ende - h.t)
    }

    /** ende: Beginn des nächsten Punkts (oder Ende des Videos). */
    private fun schlagbild(b: Ball, h: Ereignis, aufsprung: Ereignis?, folgt: Ereignis?, ende: Double): Schlagbild {
        val hinten = h.seite == Seite.HINTEN
        val s = if (hinten) 1 else -1
        val bis = min(folgt?.t ?: ende, ende)
        val (amBall, tiefe) = naehe(h.t, h.seite)
        val q = Schlagbild(h.t, h.seite)
        val urteil = aufsprung?.urteil
        if (urteil != null && aufsprung.t <= bis && aufsprung.ort[1] * s < 0) q.linie = doubleArrayOf(urteil.abstandM, urteil.unsicherM)
        else q.netz = imNetz(b, h.t + 0.2, bis + 0.4)
        val f = sageVorher(b, h, bis, tiefe)
        if (f != null) {
            q.landung = f.landung
            q.ueberNetz = f.ueberNetz
            q.echt = f.gesehen > MIN_FLUG && (f.ueberNetz == null || f.ueberNetz > -0.6 || q.netz)
        } else q.echt = q.linie != null || q.netz
        var zurueck = false
        if (folgt != null && folgt.seite != h.seite) {
            val (d, y) = naehe(folgt.t, folgt.seite)
            zurueck = d != null && d < AM_BALL
            q.grenze = if (zurueck) y else null
        }
        if (q.linie == null && !q.netz) {
            val eigene = amBoden(b, h.t + 0.25, min(bis - 0.1, h.t + 3)).any { it[1] * s > EIGENE_SEITE && abs(it[0]) < 6 }
            if (eigene) {
                q.netz = true
                q.echt = true
            } else if (hinten && !zurueck && !(f?.ueberNetz != null && f.ueberNetz > DRUEBER)) {
                // Vorn ist der Ball groß und immer zu sehen: Kommt er dort nie an, blieb er im Netz
                val kam = b.da(h.t, bis + 0.5) { it >= h.t && it < bis + 0.5 }.any { b.s.v[it] > unten.bei(b.s.u[it]) + 12 * px }
                val traf = amBall != null && amBall < AM_BALL
                if (!kam && (traf || bis - h.t > 2.5)) { q.netz = true; q.echt = q.echt || traf }
            }
        }
        if (!hinten && !h.aufschlag && amBall != null && amBall > WEIT_WEG) q.echt = false
        return q
    }

    /**
     * spur: dieselbe entzerrte Ballspur wie für [Schlagauswertung.werteAus]. schnitte [s]: Herausgeschnitten wird zwischen den Punkten,
     * hinter einem Schnitt läuft also schon der nächste, auch wenn dessen Aufschlag fehlt. baelle: alle Treffer des Netzes in einem Bild,
     * wie die Spur ohne Verzeichnung und Kamerabewegung.
     */
    fun finde(spur: Spur, fps: Double, ereignisse: List<Ereignis>, punkte: List<Punktbeginn>, schnitte: List<Double> = emptyList(),
              baelle: ((Int) -> List<DoubleArray>)? = null): List<Punktvorschlag> {
        val b = Ball(spur, fps)
        val schlaege = ereignisse.indices.filter { !ereignisse[it].aufsprung }.map { ereignisse[it] to ereignisse.getOrNull(it + 1)?.takeIf { n -> n.aufsprung } }
        val belege = nebeneinander(punkte.indices.toList()) { n ->
            val p = punkte[n]
            val von = p.aufschlaege.last().t
            val naechster = punkte.getOrNull(n + 1)?.t ?: ((spur.u.size - 1) / fps)
            val schnitt = schnitte.filter { it > von }.minOrNull()
            val bis = min(naechster, schnitt ?: Double.POSITIVE_INFINITY)
            val alle = schlaege.filter { (h, _) -> h.t >= von - 0.05 && h.t < bis - 0.05 }
            val eigene = alle.take(bisPause(alle.map { it.first.t }))
            val ende = if (eigene.isEmpty()) bis else min(bis, eigene.last().first.t + MAX_PAUSE)
            val bilder = eigene.mapIndexed { i, (h, q) -> schlagbild(b, h, q, eigene.getOrNull(i + 1)?.first, ende) }
            val letzter = bilder.indexOfLast { it.echt }
            if (baelle != null && letzter > 0 && bilder[letzter].let { it.linie == null && !it.netz })
                siehNochmal(b, baelle, bilder[letzter], bilder.getOrNull(letzter + 1)?.t ?: ende)
            Ballwechsel(bilder.ifEmpty { listOf(Schlagbild(von, p.seite)) }, p.aufschlaege.size, schnitt?.takeIf { it <= naechster })
        }
        return punkte.zip(beurteileAlle(belege)).map { (p, ende) -> Punktvorschlag(p.aufschlaege.map { it.t }, p.seite, p.haelfte, ende) }
    }

    /** schlaege ab dem letzten Aufschlag, aufschlaege: so viele waren es. schnitt: der erste danach [s], falls er vor dem nächsten Punkt kommt. */
    class Ballwechsel(val schlaege: List<Schlagbild>, val aufschlaege: Int, val schnitt: Double?)

    /** Der Schnitt nach dem Punkt. ueblich: so viele Sekunden nach dem Ende wird in diesem Video geschnitten. */
    class Nachlauf(val schnitt: Double, val ueblich: Double) {
        /** Wie gut passt ein Ende zur Zeit t? 1: genau wie üblich. */
        fun passt(t: Double): Double {
            val x = ln(max(schnitt - t, 0.2) / ueblich) / NACHLAUF_SD
            return NACHLAUF_SOCKEL + exp(-0.5 * x * x)
        }
    }

    companion object {
        /**
         * Anteil der Schläge, die ein Fehler sind, wenn sonst nichts bekannt ist, je Seite des Schlägers. Von hinten ist es mehr: Dort
         * sind Ball und Spieler klein, und oft fehlt der letzte Schlag. An 106 Punkten eines Matches eingestellt.
         */
        private val FEHLER = mapOf(Seite.HINTEN to 0.45, Seite.VORN to 0.12)
        private const val AUFSCHLAEGER = 0.6 // so oft gewinnt er den Punkt, wenn sonst nichts bekannt ist (in dem Match 67 von 106)
        private const val GUT_ZURUECK = 0.85 // so oft kommt ein guter Ball zurück
        private const val NACH_FEHLER = 0.35 // so oft wird ein Ball noch geschlagen, der schon im Aus war
        /** Nach einem Ball ins Netz viel seltener: Beim Gegner kommt er nicht an. Folgt doch ein Schlag, war es meist kein Netzball. */
        private const val NACH_NETZ = 0.1
        private const val NACH_GEWINN = 0.15 // so oft wird ein Ball noch geschlagen, der schon zweimal aufgesprungen ist
        private const val NACH_MEHR = 0.3 // und so oft danach noch einmal
        /**
         * Kam der letzte Ball von vorn an? Rührt sich der Gegner danach noch, war er so viel seltener ein Fehler, sonst so viel häufiger.
         * An drei Matches geprüft (226 Punkte): Zwischen 1,25 und 1,75 wird jedes davon besser.
         */
        private const val REGUNG = 1.5
        /**
         * Mit einem einzelnen Fehlaufschlag endet kein Punkt. Nur ein Aufschlag erkannt, und niemand sah ihn im Aus aufkommen: Dann
         * wurde eher der Ball nach dem Netz übersehen als der 1. Aufschlag. An fünf Videos gewann der Aufschläger 19 von 24 solcher
         * Punkte, mit zwei erkannten Aufschlägen 3 von 12.
         */
        private const val EINZELN = 0.3
        // In Videos, die zwischen den Punkten geschnitten sind, kommt der Schnitt fast immer gleich lange nach dem Ende (in vier Videos meist
        // nach 1,7 bis 4,5 s). Liegt ein mögliches Ende weit davor oder dicht dran, war es wohl keines.
        private const val NACHLAUF_SD = 0.35 // Streuung (logarithmisch)
        private const val NACHLAUF_SOCKEL = 0.05 // so viel zählt ein Ende mindestens noch, das gar nicht passt
        private const val NACHLAUF_PUNKTE = 5 // so viele deutliche Punkte müssen den üblichen Nachlauf zeigen, …
        private const val NACHLAUF_ANTEIL = 0.75 // … und nach diesem Anteil aller Punkte muss geschnitten sein
        private const val UNGESEHEN = 1.65 // Vergeht vom letzten Schlag bis zum Schnitt so viel mehr als üblich, fehlt wohl noch einer: Dann ist offen, wer gewonnen hat
        private const val ZWEIFELHAFT = 0.3 // so oft waren auch die zweifelhaften Schläge echt
        private const val DEUTLICH = 0.8 // ab dieser Wahrscheinlichkeit gilt ein Gewinner nur aus dem Ball als deutlich
        private const val WEITESTENS = 2 * Platz.HALBE_LAENGE // m hinter dem Netz; weiter fliegt kein Ball, da stimmt die Bahn nicht
        private const val SICHER = 0.03 // sicherer wird kein einzelnes Merkmal
        private const val UNSICHER = 0.3 // m; ab dieser Unsicherheit zählt mehr, wo der Gegner den Ball zurückschlug
        private const val ZWEIFEL = 0.03 // m; im Zweifel gilt der Ball als gut, so zählen auch die Spieler
        private const val NETZ_SD = 0.35 // m; Streuung der vorhergesagten Höhe über dem Netz

        /** Vorhergesagte Landung gegen gesehene gemessen: Streuung quer, Streuung längs, längs zu kurz vorhergesagt (m), je Seite des Schlägers. */
        private val LANDUNG = mapOf(Seite.HINTEN to doubleArrayOf(0.35, 2.5, 0.0), Seite.VORN to doubleArrayOf(0.35, 4.0, 2.5))

        private const val AM_BALL = 0.7 // Körperhöhen; so nah ist der Spieler beim Schlag am Ball
        private const val WEIT_WEG = 1.5 // so weit weg kann er ihn nicht getroffen haben
        private const val MIN_FLUG = 0.25 // s; kürzer gesehene Bahnen beweisen keinen Schlag
        private const val EIGENE_SEITE = 0.25 // m; so weit vor dem Netz liegt ein Aufsprung sicher auf der eigenen Seite
        private const val DRUEBER = 0.7 // m über dem Netz: Dann hängt der Ball nicht im Netz, nur die Spur fehlt
        private const val LUECKE = 0.24 // s; so lange darf der Ball beim Verlängern der Spur fehlen
        private const val LANDET_BIS = 1.4 // s nach dem Schlag; was später am Netz herunterfällt, kam schon vom Gegner zurück
        private const val AM_NETZ = 1.0 // m; wer so kurz hinter dem Netz aufkommt, fiel am Netz herunter
        private const val STOPP_PX = 200.0 // px/s bei 1920 px Bildbreite; so schnell war der Ball quer, bevor ihn das Netz stoppt

        internal const val HIN_UND_ZURUECK = 1.5 // s; so lange braucht der Ball mindestens hin und zurück
        private const val MAX_PAUSE = 5.0 // s; länger dauert es im Ballwechsel nie bis zum nächsten Schlag, auch nicht bei einem hohen Lob und einem übersehenen Schlag

        /** So viele Schläge gehören zum Ballwechsel. Danach wird der Ball oft noch zurückgespielt oder eingesammelt. */
        internal fun bisPause(zeiten: List<Double>) = (1 until zeiten.size).firstOrNull { zeiten[it] - zeiten[it - 1] > MAX_PAUSE } ?: zeiten.size

        /** Verteilungsfunktion der Normalverteilung. */
        internal fun phi(x: Double): Double {
            if (abs(x) > 8) return if (x > 0) 1.0 else 0.0
            var glied = x; var summe = x
            var k = 1
            while (abs(glied) > 1e-17 * abs(summe) && k < 300) { glied *= x * x / (2 * k + 1); summe += glied; k++ }
            return 0.5 + summe * exp(-x * x / 2) / sqrt(2 * PI)
        }

        private fun begrenzt(p: Double) = min(1 - SICHER, max(SICHER, p))

        /** Wie wahrscheinlich war dieser Schlag ein Fehler, und woran sieht man das? */
        internal fun fehler(s: Schlagbild): Pair<Double, String> {
            if (s.netz) return 1 - SICHER to "Netz"
            val grenze = s.grenze
            s.linie?.let { (d, sd) ->
                if (sd > UNSICHER && grenze != null && grenze < Platz.HALBE_LAENGE) return 2 * SICHER to "gut" // vor der Grundlinie zurückgeschlagen
                val p = begrenzt(phi(-(d + ZWEIFEL) / max(sd, 0.03)))
                return p to if (p > 0.5) "aus" else "gut"
            }
            val l = s.landung?.takeIf { it[1] < WEITESTENS } ?: return FEHLER.getValue(s.seite) to "unbekannt"
            val (sdX, sdY, kurz) = LANDUNG.getValue(s.seite)
            val y = l[1] + kurz
            var tief = phi((Platz.HALBE_LAENGE - y) / sdY)
            if (grenze != null) tief = if (grenze <= Platz.HALBE_LAENGE) 1.0 else min(1.0, tief / max(phi((grenze - y) / sdY), 1e-3))
            val gut = phi((Platz.EINZEL - l[0]) / sdX) * tief
            val drueber = s.ueberNetz?.let { phi(it / NETZ_SD) } ?: 1.0
            // Vorhersage gegen Vorwissen abwägen: Eine Landung mitten im Feld macht den Fehler seltener, nicht unmöglich
            val sonst = FEHLER.getValue(s.seite)
            val chance = sonst / (1 - sonst) * (1 - gut * drueber + 0.1) / (gut * drueber + 0.1) / ((0.3 + 0.1) / (0.7 + 0.1))
            val p = begrenzt(chance / (1 + chance))
            return p to if (p > 0.5) (if (drueber < gut) "Netz" else "aus") + " (vorhergesagt)" else "wohl gut"
        }

        private class Moeglich(val gewicht: Double, val gewinner: Seite, val winner: Boolean, val t: Double, val grund: String, val schlaege: Int) {
            fun mal(x: Double) = Moeglich(gewicht * x, gewinner, winner, t, grund, schlaege)
        }

        /** Die Schläge des Ballwechsels, abwechselnd von beiden Seiten. auchZweifelhafte: auch die, bei denen nicht sicher jemand geschlagen hat. */
        private fun kette(schlaege: List<Schlagbild>, auchZweifelhafte: Boolean): List<Schlagbild> {
            val kette = ArrayList<Schlagbild>()
            for ((i, s) in schlaege.withIndex()) {
                if (!auchZweifelhafte && !s.echt && i > 0) continue
                if (kette.isEmpty() || kette.last().seite != s.seite) kette += s
                // zweimal derselbe Spieler: der erste Schlag war keiner oder der Gegner fehlt; der spätere zählt
                else if (kette.size > 1) kette[kette.size - 1] = s
                // Der Aufschläger schlägt wieder, also kam der Aufschlag zurück: Der Return wurde übersehen
                else if (s.t - kette[0].t > HIN_UND_ZURUECK) { kette += Schlagbild((kette[0].t + s.t) / 2, s.seite.andere); kette += s }
            }
            return kette
        }

        /** Alle möglichen Enden und das Gewicht dafür, dass nach dem letzten Schlag noch einer fehlt. */
        private fun enden(schlaege: List<Schlagbild>, aufschlaege: Int, nachlauf: Nachlauf?, auchZweifelhafte: Boolean): Pair<List<Moeglich>, Double> {
            val kette = kette(schlaege, auchZweifelhafte)
            val letzter = kette.last()
            val offen = letzter.seite == Seite.VORN && letzter.linie == null && !letzter.netz
            val geruehrt = schlaege.any { it.t > letzter.t && it.seite != letzter.seite }
            /** Wahrscheinlichkeit, dass nach dem Punktende noch m Schläge folgen. */
            fun danach(m: Int, etwas: Double): Double {
                if (m == 0) return 1 - etwas
                var p = etwas * (1 - NACH_MEHR)
                repeat(m - 1) { p *= NACH_MEHR }
                return p
            }
            val alle = ArrayList<Moeglich>()
            var laeuft = 1.0
            for ((k, s) in kette.withIndex()) {
                val (roh, warum) = fehler(s)
                val chance = roh / (1 - roh) * if (geruehrt) 1 / REGUNG else REGUNG
                var f = if (s === letzter && offen) chance / (1 + chance) else roh
                if (k == 0 && aufschlaege < 2 && s.linie == null) f = (min(1.0, f / (1 - f)) * EINZELN).let { it / (1 + it) }
                val m = kette.size - 1 - k
                val wer = if (s.seite == Seite.VORN) "vorn" else "hinten"
                val passt = nachlauf?.passt(s.t) ?: 1.0
                // Kein Schlag danach macht den Netzball nicht sicherer, einer danach aber viel unwahrscheinlicher
                val nachFehler = if (s.netz && m > 0) NACH_NETZ else NACH_FEHLER
                alle += Moeglich(laeuft * f * danach(m, nachFehler) * passt, s.seite.andere, false, s.t, if (f > 0.5) "Fehler $wer: $warum" else "Fehler $wer vermutet, nicht gesehen", k + 1)
                alle += Moeglich(laeuft * (1 - f) * (1 - GUT_ZURUECK) * danach(m, NACH_GEWINN) * passt, s.seite, true, s.t, "Ball von $wer kommt nicht zurück", k + 1)
                laeuft *= (1 - f) * GUT_ZURUECK
            }
            return alle to if (nachlauf != null && nachlauf.schnitt - letzter.t > UNGESEHEN * nachlauf.ueblich) laeuft else 0.0
        }

        /**
         * schlaege: zeitlich sortiert ab dem letzten Aufschlag des Punkts, aufschlaege: so viele waren es. Der Punkt endet mit dem
         * ersten Fehler oder einem Ball, der nicht zurückkommt. nachlauf: Schnitt danach, falls zwischen den Punkten geschnitten ist. Dann
         * verrät er, ob ein mögliches Ende zu früh kommt und ob am Schluss noch Schläge fehlen.
         */
        fun beurteile(schlaege: List<Schlagbild>, aufschlaege: Int = 2, nachlauf: Nachlauf? = null): Punktende {
            var (alle, fehlt) = enden(schlaege, aufschlaege, nachlauf, false)
            if (nachlauf != null) {
                val (mehr, fehltDort) = enden(schlaege, aufschlaege, nachlauf, true)
                alle = alle.map { it.mal(1 - ZWEIFELHAFT) } + mehr.map { it.mal(ZWEIFELHAFT) }
                fehlt = (1 - ZWEIFELHAFT) * fehlt + ZWEIFELHAFT * fehltDort
            }
            /** Erst Winner oder Fehler, dann der wahrscheinlichste Schlag dazu. */
            fun falls(sieger: Seite): Ausgang {
                val seine = alle.filter { it.gewinner == sieger }
                val winner = seine.filter { it.winner }.sumOf { it.gewicht } / seine.sumOf { it.gewicht }
                val b = seine.filter { it.winner == winner > 0.5 }.maxBy { it.gewicht }
                return Ausgang(b.t, b.grund, b.schlaege, winner)
            }
            val vorn = (alle.filter { it.gewinner == Seite.VORN }.sumOf { it.gewicht } + fehlt / 2) / (alle.sumOf { it.gewicht } + fehlt)
            val sonst = if (schlaege[0].seite == Seite.VORN) AUFSCHLAEGER else 1 - AUFSCHLAEGER
            return Punktende(vorn * sonst / (vorn * sonst + (1 - vorn) * (1 - sonst)), falls(Seite.VORN), falls(Seite.HINTEN))
        }

        /** Wie lange nach dem Ende geschnitten wird, zeigen die deutlichen Punkte. Wo oft kein Schnitt folgt, etwa in eigenen Aufnahmen, sagt er nichts. */
        fun beurteileAlle(punkte: List<Ballwechsel>): List<Punktende> {
            val enden = punkte.map { beurteile(it.schlaege, it.aufschlaege) }
            val nachlaeufe = enden.zip(punkte).mapNotNull { (e, p) -> p.schnitt?.takeIf { max(e.vorn, 1 - e.vorn) >= DEUTLICH }?.let { it - e.t } }
            if (nachlaeufe.size < NACHLAUF_PUNKTE || punkte.count { it.schnitt != null } < NACHLAUF_ANTEIL * punkte.size) return enden
            val ueblich = max(0.5, median(nachlaeufe.toDoubleArray()))
            return enden.zip(punkte).map { (e, p) -> if (p.schnitt == null) e else beurteile(p.schlaege, p.aufschlaege, Nachlauf(p.schnitt, ueblich)) }
        }
    }
}
