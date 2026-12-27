package app.ballistic.kern

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class Ereignis(
    val aufsprung: Boolean, val t: Double, val ort: DoubleArray, val kmh: Double,
    val seite: Seite, // Schlag: Seite des Schlägers, Aufsprung: Seite des Aufsprungs
    val haelfte: Haelfte? = null, // Aufschlag: Hälfte, von der aus aufgeschlagen wird; sonst null
    val geschaetzt: Boolean = false, // Schlag: Aufsprung nicht genau gesehen
    val werte: Schlagwerte? = null, // Schlag: null, wenn das Tempo nicht messbar war; dann ist meist auch ort leer (0, 0, 0)
    val urteil: Linienurteil? = null, val feld: String = "",
    val fehlerPx: Double = 0.0, // Aufsprung: Unsicherheit des Orts im Bild
) {
    val aufschlag get() = haelfte != null

    /** Schlag: Glaubwürdig? Sonst widersprechen sich zwei Rechnungen ([Gegenprobe]), oder beim Aufschlag war Treffen oder Aufsprung nicht zu sehen. */
    var tempoGilt = werte != null; internal set

    /** Schlag im Ballwechsel: War der Ball rechts vom Körper, vom Spieler aus? null: nicht zu sehen; siehe [Schlagart]. */
    var rechts: Boolean? = null; internal set
    /** Schlag im Ballwechsel, wenn das Gelenknetz hingesehen hat. */
    var haltung: Haltung? = null; internal set

    /** Schlag im Ballwechsel: vorn am Netz aus der Luft getroffen, siehe [Schlagart]. */
    var volley = false; internal set
}

/** Unsicherheit des Abstands zur nächsten Linie [m]: Fehler im Bild plus halbe Kontaktfläche. */
internal fun Kamera.unsicherheit(x: Double, y: Double, f: Rechteck, fehlerPx: Double): Double {
    val e = bodenfehler(x, y)
    val d = f.abstand(x, y)
    val ex = fehlerPx * e[0]; val ey = fehlerPx * e[1]
    return 0.02 + maxOf(
        max(abs(f.abstand(x + ex, y) - d), abs(f.abstand(x - ex, y) - d)),
        max(abs(f.abstand(x, y + ey) - d), abs(f.abstand(x, y - ey) - d)),
    )
}

/**
 * Ballspur -> Schläge und Aufsprünge mit In/Out (Port von shots.py). Schläge kommen aus der Flugrichtung ([Flugstuecke]), das
 * Tempo aus Treffpunkt, Aufsprung und Flugzeit. Der Aufsprung kommt, je nachdem was zu sehen war, aus zwei 3D-Bahnen
 * ([Flugsuche]), dem Knick der Bildspur oder der Flugbahn ab dem Spieler ([Bildknicke]; letzteres nur für das Tempo).
 * Welche Schläge Aufschläge sind, sagt [Aufschlagsuche].
 */
class Schlagauswertung(private val kam: Kamera, private val doppel: Boolean = false, private val standort: Standort? = null, private val spielerY: (Double, Seite) -> Double? = { _, _ -> null }) {
    val protokoll = ArrayList<String>()
    var aufschlaege: List<Aufschlag> = emptyList(); private set
    /** Versatz des Tons, falls er die Trefferzeiten der Aufschläge liefert. */ var ton: Tonversatz? = null; private set
    private val zentrum = kam.zentrum
    private val bild = Bildknicke(kam)
    private val gegenprobe = Gegenprobe(kam)
    private val px = kam.hoehe / 720.0

    /** Die Bahn ist bis zum Schläger nur verlängert, nicht gesehen: entlang des Sehstrahls dorthin schieben, wo ein Spieler treffen kann. */
    private fun treffpunkt(p: DoubleArray, s: Int, aufschlag: Boolean, tiefe: Double?): DoubleArray {
        val y = s * if (aufschlag) (s * p[1]).coerceIn(Platz.HALBE_LAENGE, Platz.HALBE_LAENGE + 0.6)
        else if (tiefe == null) (s * p[1]).coerceIn(-3.0, 15.0) else (s * p[1]).coerceIn(tiefe - 1.5, tiefe + 0.3)
        val d = p[1] - zentrum[1]
        val f = (y - zentrum[1]) / d
        val q = if (d > 0.5) DoubleArray(3) { zentrum[it] + (p[it] - zentrum[it]) * f } else doubleArrayOf(p[0], y, p[2])
        return doubleArrayOf(q[0], q[1], if (aufschlag) 2.7 else q[2].coerceIn(0.2, 3.6))
    }

    /** Aufsprung nicht zu sehen: Bahn bis zum Boden verlängern. Das erste Stück, das vor dem nächsten unten ankommt, zählt. */
    private fun landung(stuecke: List<Flugstueck>, tNaechster: Double): Ziel? {
        for ((k, a) in stuecke.withIndex()) {
            val ende = min(tNaechster, if (k + 1 < stuecke.size) stuecke[k + 1].von + 0.1 else a.bis + 1.0)
            var i = 0
            while (a.t0 + 0.01 * i < ende) {
                val t = a.t0 + 0.01 * i++
                if (a.ort(t, 2) <= Platz.BALLRADIUS) return Ziel(t, a.ort(t))
            }
        }
        return null
    }

    /** (Ende des Flugs bis zum Aufsprung, Beginn des nächsten Stücks), soweit gesehen. */
    private fun ersterFlug(stuecke: List<Flugstueck>): Pair<Double, Double> {
        for ((a, b) in stuecke.zipWithNext()) {
            if (b.von - a.bis > 0.3 || (a.tempo(a.bis, 2) < -1 && b.tempo(b.von, 2) > 1)) return a.bis to b.von
        }
        return stuecke.last().bis to Double.POSITIVE_INFINITY
    }

    private fun imBild(a: Flugstueck, t: Double) = kam.projiziere(a.ort(t, 0), a.ort(t, 1), a.ort(t, 2))

    /**
     * Aufschlag: Der fallende Ballwurf sieht aus wie das erste Flugstück. Knickt die Bahn über Kamerahöhe ab, kann das kein
     * Aufsprung sein, sondern erst dort wurde geschlagen.
     */
    private fun nachBallwurf(h: Richtungsschlag) {
        if (h.danach.size < 2) return
        val (a, b) = h.danach
        if (b.von - a.bis > 0.35 || a.bis - h.t > 0.8) return
        val a0 = imBild(a, a.bis - 0.01); val a1 = imBild(a, a.bis); val b0 = imBild(b, b.von); val b1 = imBild(b, b.von + 0.01)
        val sprung = hypot2(b1[0] - b0[0] - a1[0] + a0[0], b1[1] - b0[1] - a1[1] + a0[1]) / 0.01 / (kam.hoehe / 720.0)
        if (sprung <= 400 || listOf(a1, b0).any { kam.strahl(it[0], it[1]).let { d -> d[2] / d[1] } <= 0 }) return
        h.t = (0 until 40).map { a.bis + (b.von - a.bis) * it / 39 }.minBy { val p = imBild(a, it); val q = imBild(b, it); hypot2(p[0] - q[0], p[1] - q[1]) }
        h.stueck = b
        h.danach.removeAt(0)
    }

    /**
     * Beginnt die Spur erst mitten im Aufschlag, sieht dessen Aufsprung wie der Schlag aus. Der Schlag war dann vor Beginn der
     * Spur; wann genau, ist nicht zu sehen, also gibt es kein Tempo.
     */
    private fun spaeterBeginn(s: Reihe, h: Richtungsschlag) {
        val v = h.davor?.takeIf { it.richtung == 0 } ?: return
        val b = bild.aufsprung(s, v.von - 0.01, h.stueck.bis, -h.seite) ?: return
        if (abs(b.t - h.t) < 0.15) { h.t = v.von; h.erschlossen = true; h.danach.clear() }
    }

    /** Fällt der Ball im Bild nach tb einfach weiter? Dann war dort kein Aufsprung. */
    private fun faelltWeiter(s: Reihe, tb: Double): Boolean {
        val t = s.t; val v = s.v
        val da = s.zwischen(tb - 0.12, tb + 0.15).filter { !s.u[it].isNaN() && t[it] > tb - 0.12 && t[it] < tb + 0.15 }
        val (a, b) = da.partition { t[it] <= tb }
        if (a.size < 2 || b.size < 2) return false
        fun tempo(k: List<Int>) = (v[k.last()] - v[k.first()]) / (t[k.last()] - t[k.first()])
        return tempo(a) > 0 && tempo(b) > 0.5 * tempo(a)
    }

    /**
     * Hat der Aufschläger vorn den Ball nur aufgetippt? Dann fällt er an der Grundlinie fast senkrecht aus der Hand und springt
     * fast senkrecht zurück. Diese Bahn wird an die Bilder rund um den Aufsprung gelegt; ein Ball des Gegners kommt schräg und
     * passt nicht. Hinten ist der Ball dafür zu klein.
     */
    internal fun ausDerHand(s: Reihe, tb: Double, ort: DoubleArray): Boolean {
        if (-ort[1] <= Platz.HALBE_LAENGE - 1.3 || -ort[1] >= Platz.HALBE_LAENGE + 2.5) return false
        val da = s.zwischen(tb - 0.2, tb + 0.2).filter { !s.u[it].isNaN() && s.t[it] >= tb - 0.2 && s.t[it] <= tb + 0.2 }
        val (alle, nach) = da.partition { s.t[it] <= tb }
        var ab = alle.size // ohne Lücke bis zum Aufsprung
        while (ab > 0 && (if (ab < alle.size) s.t[alle[ab]] else tb) - s.t[alle[ab - 1]] <= 0.1) ab--
        val k = alle.drop(ab) + nach
        if (alle.size - ab < 3 || nach.size < 3) return false
        val gewicht = min(1.0, sqrt(12.0 / k.size))
        val p = DoubleArray(2)
        fun fehler(q: DoubleArray): DoubleArray {
            val r = DoubleArray(2 * k.size + 9)
            for ((i, bild) in k.withIndex()) {
                val d = s.t[bild] - tb - q[8]
                val v = if (d < 0) 2 else 5
                kam.projiziere(q[0] + q[v] * d, q[1] + q[v + 1] * d, Platz.BALLRADIUS + q[v + 2] * d - Flug.G / 2 * d * d, p)
                for (a in 0..1) {
                    val e = (p[a] - (if (a == 0) s.u else s.v)[bild]) / (kam.hoehe / 720.0)
                    r[2 * i + a] = gewicht * e / sqrt(1 + (e / 6) * (e / 6))
                }
            }
            val n = 2 * k.size
            r[n] = (q[0] - ort[0]) / 0.5; r[n + 1] = (q[1] - ort[1]) / 0.5
            for ((i, a) in QUER.withIndex()) r[n + 2 + i] = q[a] / 0.7
            r[n + 6] = (q[4] + 4.5) / 1.5; r[n + 7] = (q[7] - 3.5) / 1.2; r[n + 8] = q[8] / 0.02
            return r
        }
        val q = levenbergMarquardt(doubleArrayOf(ort[0], ort[1], 0.0, 0.0, -4.5, 0.0, 0.0, 3.5, 0.0)) { fehler(it) }
        return fehler(q).sumOf { it * it } / (2 * min(k.size, 12)) < 4.0 && QUER.all { abs(q[it]) < 1.0 }
    }

    /** Kennzahlen aus Treffpunkt, Ziel und Flugzeit allein. */
    private fun ballistisch(t: Double, p: DoubleArray, ziel: Ziel, spin: Double): Schlagwerte? {
        val dauer = ziel.t - t
        val v = DoubleArray(3) { (ziel.ort[it] - p[it] + if (it == 2) 0.5 * Flug.G * dauer * dauer else 0.0) / dauer }
        val v0 = levenbergMarquardt(v) { x -> Flug.bahn(p, x, doubleArrayOf(dauer), spin).let { z -> DoubleArray(3) { z[it] - ziel.ort[it] } } }
        if (!(sqrt(v0.sumOf { it * it }) * 3.6 <= MAX_SCHLAG)) return null // auch NaN
        val leer = Reihe(DoubleArray(0), DoubleArray(0), DoubleArray(0))
        return schlagwerte(Flugbahn(t, p, v0, spin, t, ziel.t, leer), t, ziel.t)
    }

    /**
     * Trefferzeit der Aufschläge aus dem Schlagton; ohne Knall war es keiner. Den Versatz zum Bild verraten am besten die Aufschläge,
     * bei denen Ballwurf und Flug zu sehen sind (Knick); ohne Wurf beginnt die Spur oft zu spät. waehle: Auswahl mit einer weiteren
     * Bedingung wiederholen.
     */
    private fun hoere(s: Reihe, knalle: Knalle, treffer: MutableList<Richtungsschlag>, waehle: ((Aufschlag) -> Boolean) -> List<Aufschlag>) {
        fun weg(a: Aufschlag) = sqrt((0..2).sumOf { (a.ort[it] - zentrum[it]) * (a.ort[it] - zentrum[it]) })
        val v = Schlagton.versatz(knalle, aufschlaege.map { a -> (bild.schlag(s, a.t, if (a.seite == Seite.HINTEN) 1 else -1) ?: a.t) to weg(a) })
        ton = v
        if (v == null) { protokoll += "Ton: passt nicht zu den Aufschlägen, bleibt außen vor"; return }
        fun knall(a: Aufschlag) = Schlagton.treffer(knalle, v, a.t, weg(a), a.passtAb)
        fun lauschte(a: Aufschlag) = Schlagton.lauschte(knalle, v, a.t, weg(a))
        val gehoert = aufschlaege.filter { lauschte(it) }.map { it to knall(it)?.db }
        val deutlich = if (knalle.ab > Schlagton.LEISE) emptyList() else Seite.entries.filter { q -> Schlagton.hoerbar(gehoert.filter { it.first.seite == q }.map { it.second }) }
        val vorher = aufschlaege
        if (deutlich.isNotEmpty()) aufschlaege = waehle { it.seite !in deutlich || !lauschte(it) || knall(it) != null }
        val weniger = vorher.count { a -> aufschlaege.none { it.t == a.t } }
        for (a in aufschlaege) knall(a)?.takeIf { it.db >= Schlagton.LAUT }?.let { a.verschiebe(it.t, treffer) }
        protokoll += "Ton: %+.0f ms neben dem Bild (%d von %d Aufschlägen, ± %.0f ms)".de(v.s * 1000, v.zeugen, v.von, v.streuung * 1000) +
            if (weniger > 0) ", $weniger ohne Knall verworfen" else ""
    }

    /** Beim Aufschlag zählt das Tempo, wenn das Treffen zu sehen oder zu hören und der Aufsprung zu sehen war und der Ball nicht unglaubhaft weit hinter der Aufschlaglinie landet. */
    private fun gilt(a: Aufschlag, gesehen: DoubleArray?) = (!a.unterwegs || a.gehoert) && gesehen != null && abs(gesehen[1]) < Platz.AUFSCHLAGLINIE + ZU_LANG

    /**
     * Aufschläge mit den Schlägen aus der Flugrichtung zusammenführen: Der nächstliegende Schlag desselben Spielers bekommt die
     * genaue Zeit, weitere kurz davor waren Ballwurf oder Auftippen und fallen weg.
     */
    private fun ordneZu(treffer: MutableList<Richtungsschlag>): Map<Richtungsschlag, Aufschlag> {
        val aus = HashMap<Richtungsschlag, Aufschlag>() // Richtungsschlag hat kein equals: jeder Schlag für sich
        for (a in aufschlaege) {
            val nah = treffer.filter { (it.seite > 0) == (a.seite == Seite.HINTEN) && it.t > a.t - AUFSCHLAG_DAVOR && it.t < a.t + AUFSCHLAG_DANACH && it !in aus }
            val h = nah.minByOrNull { abs(it.t - a.t) } ?: continue
            h.t = a.t
            aus[h] = a
            treffer.removeAll { it !== h && it in nah }
        }
        treffer.sortBy { it.t }
        return aus
    }

    /** vermutet: mögliche Schnitte, siehe [Aufschlagsuche.vermuteteSchnitte]. ton: siehe [Messdaten.werteAus]. */
    fun werteAus(
        s: Spur, fps: Double, abschnitte: List<IntRange>, schnitte: List<Int> = emptyList(), vermutet: List<Int> = emptyList(),
        ton: (List<Stueck>) -> Knalle? = { null },
    ): List<Ereignis> {
        val t = DoubleArray(s.u.size) { it / fps }
        val u = DoubleArray(t.size) { Double.NaN }
        val v = DoubleArray(t.size) { Double.NaN }
        val spruenge = ArrayList<AufsprungTest>()
        val genau = ArrayList<Rohereignis>()
        val sauber = Reihe(t, u, v)
        val suche = Flugsuche(kam)
        val funde = nebeneinander(abschnitte) { a -> suche.werteAus(Reihe(t.copyOfRange(a.first, a.last + 1), s.u.copyOfRange(a.first, a.last + 1), s.v.copyOfRange(a.first, a.last + 1))) }
        for ((a, erg) in abschnitte.zip(funde)) {
            protokoll += "Abschnitt %.1f–%.1f s (%d Ballbilder)".de(a.first / fps, (a.last + 1) / fps, a.count { !s.u[it].isNaN() })
            erg.bereinigt.u.copyInto(u, a.first); erg.bereinigt.v.copyInto(v, a.first)
            genau += erg.ereignisse.filter { it.zwischen }
            for (b in erg.tests) if (b.ok) {
                val kmh = kmh(b)
                if (b.ab == null && faelltWeiter(sauber, b.t)) protokoll += "   %.2f s (Aufsprung verworfen: Ball fällt danach weiter)".de(b.t)
                else if (kmh !in 35.0..160.0) protokoll += "   %.2f s (Aufsprung verworfen: %.0f km/h, %s)".de(b.t, kmh, if (kmh < 35) "aufgetippt" else "eher Schlag")
                else if (ausDerHand(sauber, b.t, b.ort)) protokoll += "   %.2f s (Aufsprung verworfen: fällt senkrecht aus der Hand, aufgetippt)".de(b.t)
                else spruenge += b
            }
        }
        fun tiefe(q: Double, seite: Int) = spielerY(q, if (seite > 0) Seite.HINTEN else Seite.VORN)?.let { abs(it) }

        val treffer = Flugstuecke(kam, ::tiefe).schlaege(sauber, schnitte.map { it / fps }).toMutableList()
        for (h in treffer) genau.filter { abs(it.t - h.t) < 0.35 && it.ort[1] * h.seite > 0 && it.ort[2] in 0.2..3.6 }
            .minByOrNull { abs(it.t - h.t) }?.let { h.t = it.t }

        for ((k, h) in treffer.withIndex()) {
            if (k == 0 || h.t - treffer[k - 1].t > PAUSE) { nachBallwurf(h); spaeterBeginn(sauber, h) }
            val luecke = h.davor == null || h.stueck.von - h.davor.bis > 0.35
            // Schläger nicht gesehen: gleich vor dem ersten Ballbild
            if (luecke && h.seite < 0 && h.stueck === h.danach.firstOrNull()) h.t = min(h.t, sauber.verfolge(h.stueck.von, -1, px) - 0.5 / fps)
            if (!luecke) bild.schlag(sauber, h.t, h.seite)?.let { h.t = it }
        }

        val aufschlagsuche = Aufschlagsuche(kam)
        val stellen = aufschlagsuche.kandidaten(sauber, schnitte.map { it / fps })
        val gesehen = treffer.map { it.t to if (it.seite > 0) Seite.HINTEN else Seite.VORN }
        fun waehle(gilt: (Aufschlag) -> Boolean): List<Aufschlag> {
            val gewaehlt = aufschlagsuche.waehle(stellen, sauber, gesehen, schnitte.map { it / fps }, vermutet.map { it / fps }, gilt)
            val ergaenzt = aufschlagsuche.nachSchnitten(gewaehlt, stellen, sauber, gesehen, schnitte.map { it / fps }, standort, gilt)
            return aufschlagsuche.haelftenAmStand(ergaenzt, standort, (schnitte + vermutet).map { it / fps })
        }
        aufschlaege = waehle { true }
        ton(Schlagton.hoerstellen(stellen.map { it.t }))?.let { hoere(sauber, it, treffer, ::waehle) }
        // Der Ton ist genauer als das Bild
        for (a in aufschlaege) if (!a.gehoert && !a.erschlossen) bild.treffen(sauber, a)?.let { a.verschiebe(it, treffer, ton = false) }
        aufschlaege.filter { it.erschlossen }.takeIf { it.isNotEmpty() }?.let { q ->
            protokoll += "Aufschlag nur aus Standort und Return erschlossen, ohne Tempo und In/Out: " + q.joinToString { "%.1f s".de(it.t) }
        }
        val zugeordnet = ordneZu(treffer)

        /** Schlag k mit Tempo und, falls nur im Bild gesehen, seinem Aufsprung. */
        fun schlag(k: Int): Pair<Ereignis, Boden?> {
            val h = treffer[k]
            var dazu: Boden? = null
            val folgt = treffer.getOrNull(k + 1)
            val tNaechster = folgt?.t ?: Double.POSITIVE_INFINITY
            val b = spruenge.firstOrNull { it.t > h.t + 0.1 && it.t < tNaechster && it.ort[1] * h.seite < 0 }
            val tiefe = tiefe(h.t, h.seite)
            val aufschlag = zugeordnet[h]
            var start = h.stueck.ort(h.t)
            var spin = h.stueck.q[6].coerceIn(-0.25, 0.25)
            var ziel: Ziel? = null
            var gesehen: Ziel? = null // Aufsprung nur im Bild gesehen
            if (b != null) {
                val sicht = sauber.nur(sauber.zwischen(h.t, b.t)) { t[it] > h.t && t[it] < b.t }
                val f = (if (sicht.t.size >= 6) suche.passeAn(sicht, b.t, b.ort, b.an) else null)
                    ?.takeIf { it.fehlerPx <= max(1.5 * b.an.fehlerPx, b.an.fehlerPx + 0.5) } ?: b.an
                f.zustand(h.t).copyOf(3).let { p -> if (p.all { it.isFinite() }) start = p }
                spin = f.spin
                ziel = Ziel(b.t, b.ort)
            } else if (h.danach.isNotEmpty()) {
                val geraten = folgt?.erschlossen == true
                gesehen = bild.aufsprung(sauber, h.t + 0.15, tNaechster - 0.05, -h.seite)?.takeIf { !ausDerHand(sauber, it.t, it.ort) }
                ziel = gesehen
                val (ende0, wieder) = ersterFlug(h.danach)
                val ende = min(sauber.verfolge(ende0, 1, px), wieder)
                val f = bild.flugAbSpieler(sauber, h.t, h.seite, tiefe ?: SCHLAGTIEFE, aufschlag != null, ziel?.t ?: ende, ziel)
                if (f != null) {
                    start = f.p0
                    spin = f.spin.coerceIn(-0.25, 0.25)
                    if (ziel == null) {
                        val n = ceil((minOf(tNaechster, wieder + 0.05, ende + 1.0) - h.t - 0.15) / 0.005).toInt()
                        val zeiten = DoubleArray(max(0, n)) { h.t + 0.15 + 0.005 * it }
                        val z = f.zustand(zeiten)
                        val i = zeiten.indices.firstOrNull { z[6 * it + 2] <= Platz.BALLRADIUS }
                        if (i != null) ziel = Ziel(zeiten[i], z.copyOfRange(6 * i, 6 * i + 3))
                        else if (tNaechster - ende < 0.4 && !geraten) ziel = Ziel(tNaechster, f.zustand(tNaechster).copyOf(3)) // aus der Luft genommen
                    }
                }
                if (ziel == null) ziel = landung(h.danach, if (geraten) folgt!!.stueck.von else tNaechster)
                val letztes = h.danach.last()
                if (ziel == null && !geraten && tNaechster - letztes.bis > 0 && tNaechster - letztes.bis < 0.4) {
                    ziel = Ziel(tNaechster, letztes.ort(tNaechster))
                }
            }
            var werte: Schlagwerte? = null
            var ort = DoubleArray(3)
            var gilt = false
            if (ziel != null && h.danach.isNotEmpty() && ziel.t - h.t > 0.15 && Bildknicke.aufPlatz(ziel.ort, -h.seite) && aufschlag?.erschlossen != true) {
                val p = treffpunkt(start, h.seite, aufschlag != null, tiefe)
                werte = ballistisch(h.t, p, ziel, spin)?.takeIf { it.mittelKmh >= MIN_SCHLAG }
                if (werte != null) {
                    ort = p
                    gilt = if (aufschlag != null) gilt(aufschlag, b?.ort ?: gesehen?.ort) else {
                        // Ein Aufsprung in einer Lücke der Spur ist zu ungenau, um die Bahn daran festzumachen
                        val fest = b?.let { Ziel(it.t, it.ort, 2 * px) } ?: gesehen?.takeIf { it.fehlerPx < 2.6 * px }
                        gegenprobe.passt(werte.abflugKmh, b != null, gegenprobe.tempo(sauber, h.t, h.seite, tiefe, p, ziel, fest))
                    }
                    // Ungenauer als eine 3D-Bahn, das sagt die Unsicherheit. Direkt am Netz bleibt die Seite offen.
                    gesehen?.takeIf { -h.seite * it.ort[1] > 0 }?.let { dazu = Boden(it.t, it.ort, werte.landungKmh, it.fehlerPx) }
                }
            }
            return Ereignis(false, h.t, ort, werte?.abflugKmh ?: 0.0, if (h.seite > 0) Seite.HINTEN else Seite.VORN,
                aufschlag?.haelfte, h.erschlossen || b == null, werte).also { it.tempoGilt = gilt } to dazu
        }
        val aus = ArrayList<Ereignis>()
        val boden = spruenge.mapTo(ArrayList()) { Boden(it.t, it.ort, kmh(it), 1.5) }
        for ((e, b) in nebeneinander(treffer.indices.toList(), ::schlag)) { aus += e; if (b != null) boden += b }
        for (a in aufschlaege) if (a !in zugeordnet.values) { // zu denen die Flugrichtung keinen Schlag ergab
            val q = if (a.seite == Seite.HINTEN) 1 else -1
            val ziel = boden.filter { it.t > a.t + 0.15 && it.t < a.t + 1.3 && it.ort[1] * q < 0 }.minByOrNull { it.t }
            val werte = ziel?.takeIf { !a.erschlossen }?.let { ballistisch(a.t, treffpunkt(a.ort, q, true, null), Ziel(it.t, it.ort), 0.0) }?.takeIf { it.mittelKmh >= MIN_SCHLAG }
            aus += Ereignis(false, a.t, a.ort, werte?.abflugKmh ?: 0.0, a.seite, a.haelfte, true, werte).also { it.tempoGilt = werte != null && gilt(a, ziel?.ort) }
        }

        val schlaege = aus.sortedBy { it.t }
        for (b in boden) {
            val x = b.ort[0]; val y = b.ort[1]
            val seite = if (y < 0) Seite.VORN else Seite.HINTEN
            var feld = halbfeld(seite, doppel)
            var name = "Feld"
            val letzter = schlaege.lastOrNull { it.t < b.t }
            val h = letzter?.haelfte
            if (h != null && letzter.seite != seite && boden.none { it.t > letzter.t && it.t < b.t }) {
                if (aufschlaege.any { it.erschlossen && it.t == letzter.t }) continue // Wann und wo getroffen wurde, ist nur erschlossen
                feld = aufschlagfeld(seite, h)
                name = if (h == Haelfte.EINSTAND) "Aufschlagfeld Einstand" else "Aufschlagfeld Vorteil"
            }
            val unsicher = kam.unsicherheit(x, y, feld, b.fehlerPx)
            if (unsicher < MAX_UNSICHER) aus += Ereignis(true, b.t, b.ort, b.kmh, seite, urteil = Linienurteil(feld.abstand(x, y), unsicher), feld = name, fehlerPx = b.fehlerPx)
        }
        aus.sortBy { it.t }
        aus.forEach { protokoll += "   " + beschreibe(it) }
        return aus
    }

    private fun kmh(b: AufsprungTest) = sqrt(b.an.v0.sumOf { it * it }) * 3.6

    /** Aufsprung für In/Out. fehlerPx: Unsicherheit des Orts im Bild. */
    private class Boden(val t: Double, val ort: DoubleArray, val kmh: Double, val fehlerPx: Double)

    internal companion object {
        private const val MAX_SCHLAG = 260.0
        private const val MIN_SCHLAG = 25.0
        private const val PAUSE = 3.0 // s ohne Schlag davor: Der Ballwurf kann als Flugstück erscheinen
        private const val AUFSCHLAG_DAVOR = 1.0 // s; Schläge desselben Spielers so kurz vor …
        private const val AUFSCHLAG_DANACH = 0.45 // … und nach dem Aufschlag sind Wurf oder Aufschlag selbst
        const val SCHLAGTIEFE = 11.5 // m; Standort des Spielers, wenn er nicht zu sehen ist
        private const val ZU_LANG = 1.5 // m; so weit hinter der Aufschlaglinie landet noch ein Aufschlag, danach stimmt meist der Aufsprung nicht
        private val QUER = intArrayOf(2, 3, 5, 6) // [ausDerHand]: Tempo seitlich und längs, vor und nach dem Aufsprung
        private const val MAX_UNSICHER = 3.0 // m; ungenauere Aufsprünge zählen nur für das Tempo
    }
}

/** Zeit des letzten Punkts, der von `start` aus ohne Lücke und Knick erreichbar ist (ein Ausreißer wird übersprungen). px: Bildhöhe / 720. */
internal fun Reihe.verfolge(start: Double, d: Int, px: Double): Double {
    val r = gesehen
    val k = r.erste { it >= start }.let { if (it > 0 && (it == r.t.size || start - r.t[it - 1] <= r.t[it] - start)) it - 1 else it } // der nächste
    val weg = arrayListOf(k - 3 * d, k).filterTo(ArrayList()) { it in r.t.indices }
    while (weg.size > 1) {
        val b = weg.last()
        val vor = weg[weg.size - 2]
        val c = if (b - vor != d || weg.size < 3) vor else weg[weg.size - 3]
        val vu = (r.u[b] - r.u[c]) / (r.t[b] - r.t[c]); val vv = (r.v[b] - r.v[c]) / (r.t[b] - r.t[c])
        weg += (1..2).map { b + it * d }.firstOrNull { m ->
            if (m !in r.t.indices) return@firstOrNull false
            val dt = r.t[m] - r.t[b]
            abs(dt) < 0.08 && hypot2(r.u[m] - r.u[b] - vu * dt, r.v[m] - r.v[b] - vv * dt) < 3 * px + 0.3 * hypot2(vu, vv) * abs(dt)
        } ?: break
    }
    return r.t[weg.last()]
}

internal fun String.de(vararg a: Any?) = String.format(Locale.GERMANY, this, *a)

fun beschreibe(e: Ereignis): String {
    val wo = if (e.seite == Seite.VORN) "vorn" else "hinten"
    e.urteil?.let {
        return "%.2f s  Aufsprung %s: %s (%s, %+.0f ± %.0f cm), %.0f km/h".de(e.t, wo, it.text, e.feld, it.abstandM * 100, it.unsicherM * 100, e.kmh)
    }
    val art = (if (e.aufschlag) "Aufschlag" else "Schlag") + " " + wo
    val m = e.werte ?: return "%.2f s  %s: Tempo nicht messbar".de(e.t, art)
    if (!e.tempoGilt) return "%.2f s  %s: Tempo unsicher (Abflug %.0f km/h?), Treffpunkt %.1f m hoch".de(e.t, art, m.abflugKmh, m.treffhoehe) + if (e.volley) ", Volley" else ""
    return "%.2f s  %s%s: Ø %.0f km/h, Abflug %.0f km/h, Treffpunkt %.1f m hoch".de(
        e.t, art, if (e.geschaetzt) " (geschätzt)" else "", m.mittelKmh, m.abflugKmh, m.treffhoehe) +
        (if (e.volley) ", Volley" else "") + if (m.spinText.isEmpty()) "" else ", ${m.spinText}"
}
