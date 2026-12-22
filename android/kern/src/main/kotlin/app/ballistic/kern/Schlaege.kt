package app.ballistic.kern

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class Ereignis(
    val aufsprung: Boolean, val t: Double, val ort: DoubleArray, val kmh: Double,
    val seite: Seite, // Schlag: Seite des Schlägers, Aufsprung: Seite des Aufsprungs
    val aufschlag: Boolean = false,
    val geschaetzt: Boolean = false, // Schlag: Aufsprung nicht genau gesehen
    val werte: Schlagwerte? = null, // Schlag: null, wenn das Tempo nicht messbar war; dann ist auch ort leer (0, 0, 0)
    val urteil: Linienurteil? = null, val feld: String = "",
)

/**
 * Ballspur -> Schläge und Aufsprünge mit In/Out (Port von shots.py). Aufsprünge kommen aus [Flugsuche], Schläge aus der
 * Flugrichtung ([Flugstuecke]), das Tempo aus Treffpunkt, Aufsprung und Flugzeit.
 */
class Schlagauswertung(private val kam: Kamera, private val doppel: Boolean = false, private val spielerY: (Double, Seite) -> Double? = { _, _ -> null }) {
    val protokoll = ArrayList<String>()

    /** Unsicherheit des Abstands zur nächsten Linie [m]: 1,5 px im Bild plus halbe Kontaktfläche. */
    private fun unsicherheit(x: Double, y: Double, f: Rechteck): Double {
        val e = kam.bodenfehler(x, y)
        val d = f.abstand(x, y)
        val ex = 1.5 * e[0]; val ey = 1.5 * e[1]
        return 0.02 + maxOf(
            max(abs(f.abstand(x + ex, y) - d), abs(f.abstand(x - ex, y) - d)),
            max(abs(f.abstand(x, y + ey) - d), abs(f.abstand(x, y - ey) - d)),
        )
    }

    private class Ziel(val t: Double, val ort: DoubleArray)

    /** Die Bahn ist bis zum Schläger nur verlängert, nicht gesehen: auf Stellen begrenzen, an denen ein Spieler treffen kann. */
    private fun treffpunkt(p: DoubleArray, s: Int, aufschlag: Boolean, tiefe: Double?): DoubleArray {
        val y = s * p[1]
        return if (aufschlag) doubleArrayOf(p[0], s * y.coerceIn(Platz.HALBE_LAENGE, Platz.HALBE_LAENGE + 0.6), 2.7)
        else doubleArrayOf(p[0], s * if (tiefe == null) y.coerceIn(-3.0, 15.0) else y.coerceIn(tiefe - 1.5, tiefe + 0.3), p[2].coerceIn(0.2, 3.6))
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

    /** Aufsprung zwischen zwei Flugstücken: erst fällt der Ball, dann steigt er. Für das Tempo genau genug, für In/Out nicht. */
    private fun knick(stuecke: List<Flugstueck>): Ziel? {
        for ((a, b) in stuecke.zipWithNext()) {
            if (b.von - a.bis > 0.35 || a.tempo(a.bis, 2) > -1 || b.tempo(b.von, 2) < 1) continue
            var best = Double.POSITIVE_INFINITY
            var z: Ziel? = null
            for (k in 0 until 40) {
                val t = a.bis - 0.03 + (b.von - a.bis + 0.06) * k / 39
                val p = kam.projiziere(a.ort(t, 0), a.ort(t, 1), a.ort(t, 2))
                val q = kam.projiziere(b.ort(t, 0), b.ort(t, 1), b.ort(t, 2))
                val d = hypot2(p[0] - q[0], p[1] - q[1])
                if (d < best) {
                    best = d
                    val o = kam.aufHoehe((p[0] + q[0]) / 2, (p[1] + q[1]) / 2, Platz.BALLRADIUS)
                    z = Ziel(t, doubleArrayOf(o[0], o[1], Platz.BALLRADIUS))
                }
            }
            return z
        }
        return null
    }

    /** Grob: Aufsprung auf dieser Seite, höchstens ein paar Meter im Aus. */
    private fun aufPlatz(p: DoubleArray, seite: Int) = abs(p[0]) < 9 && seite * p[1] > -1 && seite * p[1] < Platz.HALBE_LAENGE + 4

    /** Kennzahlen aus Treffpunkt, Ziel und Flugzeit allein. */
    private fun ballistisch(t: Double, p: DoubleArray, ziel: Ziel, spin: Double): Schlagwerte? {
        val dauer = ziel.t - t
        val v = DoubleArray(3) { (ziel.ort[it] - p[it] + if (it == 2) 0.5 * Flug.G * dauer * dauer else 0.0) / dauer }
        val v0 = levenbergMarquardt(v) { x -> Flug.bahn(p, x, doubleArrayOf(dauer), spin).let { z -> DoubleArray(3) { z[it] - ziel.ort[it] } } }
        if (!(sqrt(v0.sumOf { it * it }) * 3.6 <= MAX_SCHLAG)) return null // auch NaN
        val leer = Reihe(DoubleArray(0), DoubleArray(0), DoubleArray(0))
        return schlagwerte(Flugbahn(t, p, v0, spin, t, ziel.t, leer), t, ziel.t)
    }

    fun werteAus(s: Spur, fps: Double, abschnitte: List<IntRange>, schnitte: List<Int> = emptyList()): List<Ereignis> {
        val t = DoubleArray(s.u.size) { it / fps }
        val u = DoubleArray(t.size) { Double.NaN }
        val v = DoubleArray(t.size) { Double.NaN }
        val spruenge = ArrayList<AufsprungTest>()
        val genau = ArrayList<Rohereignis>()
        val suche = Flugsuche(kam)
        for (a in abschnitte) {
            val r = Reihe(t.copyOfRange(a.first, a.last + 1), s.u.copyOfRange(a.first, a.last + 1), s.v.copyOfRange(a.first, a.last + 1))
            protokoll += "Abschnitt %.1f–%.1f s (%d Ballbilder)".de(a.first / fps, (a.last + 1) / fps, r.u.count { !it.isNaN() })
            val erg = suche.werteAus(r)
            erg.bereinigt.u.copyInto(u, a.first); erg.bereinigt.v.copyInto(v, a.first)
            genau += erg.ereignisse.filter { it.zwischen }
            for (b in erg.tests) if (b.ok) {
                val kmh = kmh(b)
                if (kmh in 35.0..160.0) spruenge += b
                else protokoll += "   %.2f s (Aufsprung verworfen: %.0f km/h, %s)".de(b.t, kmh, if (kmh < 35) "aufgetippt" else "eher Schlag")
            }
        }
        val sauber = Reihe(t, u, v)
        fun tiefe(q: Double, seite: Int) = spielerY(q, if (seite > 0) Seite.HINTEN else Seite.VORN)?.let { abs(it) }

        val treffer = Flugstuecke(kam, ::tiefe).schlaege(sauber, schnitte.map { it / fps })
        for (h in treffer) genau.filter { abs(it.t - h.t) < 0.35 && it.ort[1] * h.seite > 0 && it.ort[2] in 0.2..3.6 }
            .minByOrNull { abs(it.t - h.t) }?.let { h.t = it.t }

        val aus = ArrayList<Ereignis>()
        for ((k, h) in treffer.withIndex()) {
            val folgt = treffer.getOrNull(k + 1)
            val tNaechster = folgt?.t ?: Double.POSITIVE_INFINITY
            val b = spruenge.firstOrNull { it.t > h.t + 0.1 && it.t < tNaechster && it.ort[1] * h.seite < 0 }
            val tiefe = tiefe(h.t, h.seite)
            var start = h.stueck.ort(h.t)
            var spin = h.stueck.q[6].coerceIn(-0.25, 0.25)
            var ziel: Ziel?
            if (b != null) {
                val sicht = sauber.nur { t[it] > h.t && t[it] < b.t }
                val f = (if (sicht.t.size >= 6) suche.passeAn(sicht, b.t, b.ort, b.an) else null)
                    ?.takeIf { it.fehlerPx <= max(1.5 * b.an.fehlerPx, b.an.fehlerPx + 0.5) } ?: b.an
                f.zustand(h.t).copyOf(3).let { p -> if (p.all { it.isFinite() }) start = p }
                spin = f.spin
                ziel = Ziel(b.t, b.ort)
            } else {
                val geraten = folgt?.erschlossen == true
                ziel = knick(h.danach)?.takeIf { aufPlatz(it.ort, -h.seite) }
                    ?: landung(h.danach, if (geraten) folgt!!.stueck.von else tNaechster)
                val letztes = h.danach.lastOrNull()
                if (ziel == null && letztes != null && !geraten && tNaechster - letztes.bis > 0 && tNaechster - letztes.bis < 0.4) {
                    ziel = Ziel(tNaechster, letztes.ort(tNaechster)) // aus der Luft genommen
                }
            }
            var aufschlag = false
            var werte: Schlagwerte? = null
            var ort = DoubleArray(3)
            if (ziel != null && !h.erschlossen && ziel.t - h.t > 0.15 && aufPlatz(ziel.ort, -h.seite)) {
                var p = treffpunkt(start, h.seite, false, tiefe)
                if ((k == 0 || h.t - treffer[k - 1].t > 3) && (tiefe == null || tiefe > Platz.HALBE_LAENGE - 2)) {
                    val g = treffpunkt(start, h.seite, true, null)
                    if (sqrt((0..2).sumOf { (ziel.ort[it] - g[it]) * (ziel.ort[it] - g[it]) }) / (ziel.t - h.t) * 3.6 >= 70) { p = g; aufschlag = true }
                }
                werte = ballistisch(h.t, p, ziel, spin)?.takeIf { it.mittelKmh >= 25 }
                if (werte != null) ort = p
            }
            aus += Ereignis(false, h.t, ort, werte?.abflugKmh ?: 0.0, if (h.seite > 0) Seite.HINTEN else Seite.VORN,
                aufschlag, h.erschlossen || b == null, werte)
        }

        val schlaege = aus.toList()
        for (b in spruenge) {
            val x = b.ort[0]; val y = b.ort[1]
            val seite = if (y < 0) Seite.VORN else Seite.HINTEN
            var feld = halbfeld(seite, doppel)
            var name = "Feld"
            val letzter = schlaege.lastOrNull { it.t < b.t }
            if (letzter != null && letzter.aufschlag && letzter.seite != seite && spruenge.none { it.t > letzter.t && it.t < b.t }) {
                val h = if ((letzter.ort[0] > 0) == (letzter.seite == Seite.VORN)) Haelfte.EINSTAND else Haelfte.VORTEIL
                feld = aufschlagfeld(seite, h)
                name = if (h == Haelfte.EINSTAND) "Aufschlagfeld Einstand" else "Aufschlagfeld Vorteil"
            }
            aus += Ereignis(true, b.t, b.ort, kmh(b), seite, urteil = Linienurteil(feld.abstand(x, y), unsicherheit(x, y, feld)), feld = name)
        }
        aus.sortBy { it.t }
        aus.forEach { protokoll += "   " + beschreibe(it) }
        return aus
    }

    private fun kmh(b: AufsprungTest) = sqrt(b.an.v0.sumOf { it * it }) * 3.6

    private companion object { const val MAX_SCHLAG = 260.0 }
}

internal fun String.de(vararg a: Any?) = String.format(Locale.GERMANY, this, *a)

fun beschreibe(e: Ereignis): String {
    val wo = if (e.seite == Seite.VORN) "vorn" else "hinten"
    e.urteil?.let {
        return "%.2f s  Aufsprung %s: %s (%s, %+.0f ± %.0f cm), %.0f km/h".de(e.t, wo, it.text, e.feld, it.abstandM * 100, it.unsicherM * 100, e.kmh)
    }
    val art = (if (e.aufschlag) "Aufschlag" else "Schlag") + " " + wo
    val m = e.werte ?: return "%.2f s  %s: Tempo nicht messbar".de(e.t, art)
    return "%.2f s  %s%s: Ø %.0f km/h, Abflug %.0f km/h, Treffpunkt %.1f m hoch, %s".de(
        e.t, art, if (e.geschaetzt) " (geschätzt)" else "", m.mittelKmh, m.abflugKmh, m.treffhoehe, m.spinText)
}
