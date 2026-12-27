package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Stelle, an der die Bildspur abknickt (Schlag oder Aufsprung). Geschwindigkeiten in px/s bei 720 Zeilen. */
class Knick(
    val t: Double, val vorU: Double, val vorV: Double, val nachU: Double, val nachV: Double, val kosten: Double,
    val fehlerPx: Double, // Unsicherheit des Orts; wächst mit der Lücke in der Spur
    val bodenT: Double, val bodenU: Double, val bodenV: Double, // wo sich nur die Höhen treffen (genauer beim Aufsprung)
    val u: Double, val v: Double, // Ort im Bild
) {
    val sprung get() = hypot2(nachU - vorU, nachV - vorV)
}

/** Aufsprung oder Landung: Zeit, Ort und Unsicherheit im Bild. */
class Ziel(val t: Double, val ort: DoubleArray, val fehlerPx: Double = 0.0)

/** Schlag und Aufsprung genau aus der Bildspur, dazu die Flugbahn ab dem Spieler (Port aus shots.py, dort erklärt). */
class Bildknicke(private val kam: Kamera) {
    private val px = kam.hoehe / 720.0
    private val zentrum = kam.zentrum

    /** Kurve je Achse: c0 + c1·x + c2·x². */
    private class Kurve(val u: DoubleArray, val v: DoubleArray, val fehler: Double) {
        fun u(x: Double) = u[0] + x * (u[1] + x * u[2])
        fun v(x: Double) = v[0] + x * (v[1] + x * v[2])
    }

    private fun kurve(r: Reihe, k: IntRange, t0: Double, fall: Double): Kurve {
        val x = DoubleArray(k.count()) { r.t[k.first + it] - t0 }
        val u = DoubleArray(x.size) { r.u[k.first + it] }
        val v = DoubleArray(x.size) { r.v[k.first + it] }
        val cu: DoubleArray
        val cv: DoubleArray
        if (x.size >= 6 && x.last() - x.first() > 0.12) {
            cu = ausgleich(x, u, 0.0, 2); cv = ausgleich(x, v, 0.0, 2)
        } else { // zu wenige Punkte für eine Krümmung: Schwerkraft annehmen
            cu = ausgleich(x, u, 0.0, 1) + 0.0
            cv = ausgleich(x, DoubleArray(x.size) { v[it] - fall * x[it] * x[it] }, 0.0, 1) + fall
        }
        val z = Kurve(cu, cv, 0.0)
        val s = x.indices.sumOf { val a = z.u(x[it]) - u[it]; val b = z.v(x[it]) - v[it]; a * a + b * b }
        return Kurve(cu, cv, sqrt(s / x.size) / px)
    }

    /** Schnitt zweier kurzer Kurven davor und danach, auch über kleine Lücken. seite: ungefähre Entfernung (+1 hinten). */
    fun knicke(spur: Reihe, von: Double, bis: Double, seite: Int): List<Knick> {
        val r = spur.nur(spur.zwischen(von, bis)) { spur.t[it] > von && spur.t[it] < bis }
        val n = r.t.size
        if (n < 7) return emptyList()
        val dt = (1 until n).minOf { r.t[it] - r.t[it - 1] }
        val fall = 0.5 * Flug.G * kam.f / abs(seite * 7.0 - zentrum[1])
        val aus = ArrayList<Knick>()
        for (m in 4 until n - 2) {
            val i = m - 1
            var a = i
            while (a > 0 && r.t[a - 1] > r.t[i] - 0.22) a--
            if (i - a + 1 < 4) continue
            for (weg in 0..3) { // gleich nach dem Knick liegen manchmal falsche Punkte (Netz, Linie, Schuh)
                val j = min(m + weg, n - 1)
                var b = m + weg
                while (b < n && r.t[b] < r.t[j] + 0.18) b++
                if (r.t[j] - r.t[i] > 0.35 || b - (m + weg) < 3) break
                val t0 = (r.t[i] + r.t[j]) / 2
                val ka = kurve(r, a..i, t0, fall); val kb = kurve(r, j until b, t0, fall)
                if (max(ka.fehler, kb.fehler) > 1.8) continue
                val x0 = r.t[i] - dt - t0; val x1 = r.t[j] + dt - t0
                val xs = DoubleArray(60) { x0 + (x1 - x0) * it / 59 }
                var x = xs[0]
                var fehl = Double.POSITIVE_INFINITY
                for (q in xs) { val e = hypot2(ka.u(q) - kb.u(q), ka.v(q) - kb.v(q)); if (e < fehl) { fehl = e; x = q } }
                fehl /= px
                val blind = max(0.0, r.t[j] - r.t[i] - 2 * dt)
                if (fehl > 6 + 60 * blind) continue
                var z = x
                var nah = Double.POSITIVE_INFINITY
                for (k in 0 until 59) {
                    val h0 = ka.v(xs[k]) - kb.v(xs[k]); val h1 = ka.v(xs[k + 1]) - kb.v(xs[k + 1])
                    if (h0 * h1 >= 0) continue
                    val q = xs[k] + (xs[k + 1] - xs[k]) * h0 / (h0 - h1)
                    if (abs(q - x) < nah) { nah = abs(q - x); z = q }
                }
                aus += Knick(
                    x + t0, (ka.u[1] + 2 * x * ka.u[2]) / px, (ka.v[1] + 2 * x * ka.v[2]) / px,
                    (kb.u[1] + 2 * x * kb.u[2]) / px, (kb.v[1] + 2 * x * kb.v[2]) / px,
                    ka.fehler + kb.fehler + fehl / 3 + 8 * (r.t[j] - r.t[i]) + weg / 2.0, (2.5 + 150 * blind) * px,
                    z + t0, (ka.u(z) + kb.u(z)) / 2, (ka.v(z) + kb.v(z)) / 2, (ka.u(x) + kb.u(x)) / 2, (ka.v(x) + kb.v(x)) / 2,
                )
                break
            }
        }
        return aus
    }

    /** Knicke, die Aufsprünge auf dieser Seite sein können, mit dem Ort am Boden. */
    private fun amBoden(knicke: List<Knick>, seite: Int): List<Pair<Knick, DoubleArray>> = knicke.mapNotNull { k ->
        val o = kam.aufHoehe(k.bodenU, k.bodenV, Platz.BALLRADIUS)
        val p = doubleArrayOf(o[0], o[1], Platz.BALLRADIUS)
        if (!p.all { it.isFinite() } || !aufPlatz(p, seite)) return@mapNotNull null
        val weite = sqrt((0..2).sumOf { (p[it] - zentrum[it]) * (p[it] - zentrum[it]) })
        val meter = kam.f / weite / px // Bildpunkte je Meter dort
        // Wer übers Netz kam, fällt schneller als 2,5 m/s. Steigt er danach kaum, fiel er ins Netz.
        if (k.vorV >= 2.5 * meter && k.nachV <= -max(30.0, 0.35 * k.vorV)) k to p else null
    }

    /** Aufsprung auf dieser Seite: Der Ball fällt und steigt sofort wieder. */
    fun aufsprung(spur: Reihe, von: Double, bis: Double, seite: Int): Ziel? =
        amBoden(knicke(spur, von, bis, seite), seite).minByOrNull { it.first.kosten }?.let { (k, p) -> Ziel(k.bodenT, p, k.fehlerPx) }

    /** Genaue Schlagzeit nahe t. Liegt dort in Wahrheit der Aufsprung kurz vor dem Schlag, zählt der nächste Knick. */
    fun schlag(spur: Reihe, t: Double, seite: Int): Double? {
        val ks = knicke(spur, t - 0.45, t + 0.8, seite)
        val boden = amBoden(ks, seite).map { it.first }
        val erster = boden.filter { abs(it.t - t) < 0.15 }.minOfOrNull { it.t }
        val von = if (erster == null) t - 0.2 else erster + 0.1
        val bis = if (erster == null) t + 0.2 else erster + 0.6
        // im Zweifel der schärfere Knick
        return ks.filter { it.t > von && it.t < bis && it !in boden && it.sprung > 150 }.minByOrNull { it.kosten - min(it.sprung, 3000.0) / 300 }?.t
    }

    /**
     * Genaue Trefferzeit eines Aufschlags, wenn der Ballwurf bis zum Treffen zu sehen ist: Der Ball fällt fast senkrecht und schießt
     * dann weg. Die Flugbahn allein sagt es weniger genau; von hoch oben gefilmt passt sie auch, wenn sie schon im Wurf beginnt (74 ms zu
     * früh, 162 statt 188 km/h). Jeder andere Knick (angeflogener Ball, Auftippen) zählt nicht, dann bleibt die Zeit, wie sie ist.
     */
    fun treffen(spur: Reihe, a: Aufschlag): Double? {
        val s = if (a.seite == Seite.HINTEN) 1 else -1
        val tiefe = s * (Platz.HALBE_LAENGE - Aufschlagsuche.VOR_LINIE) - zentrum[1]
        val meter = kam.f / abs(tiefe) / px // Bildpunkte je Meter an der Grundlinie
        return knicke(spur, a.t - 0.45, a.t + 0.45, s).filter { k ->
            val d = kam.strahl(k.u, k.v)
            abs(k.t - a.t) <= WURF_NAH && k.kosten <= WURF_KOSTEN && abs(k.vorU / meter) <= WURF_TREIBT &&
                k.vorV / meter > WURF_FAELLT.start && k.vorV / meter < WURF_FAELLT.endInclusive && k.sprung / meter >= WURF_SPRUNG &&
                abs(d[0] / d[1] * tiefe + zentrum[0] - a.ort[0]) <= WURF_NEBEN &&
                (d[2] / d[1] * tiefe + zentrum[2]).let { it > Aufschlagsuche.TREFFHOEHE.start && it < Aufschlagsuche.TREFFHOEHE.endInclusive + 0.2 } && a.passtAb(k.t)
        }.minByOrNull { it.kosten }?.t
    }

    /**
     * Flugbahn ab dem Schlag von `seite`. Wo der Spieler steht (tiefe = |y| der Füße), ist bekannt; das legt die Entfernung viel
     * besser fest als die Krümmung eines kurzen Bahnstücks. boden: gesehener Aufsprung.
     */
    fun flugAbSpieler(spur: Reihe, tSchlag: Double, seite: Int, tiefe: Double, aufschlag: Boolean, bis: Double, boden: Ziel?): Flugbahn? {
        val r = spur.nur(spur.zwischen(tSchlag, bis)) { spur.t[it] > tSchlag + 1e-6 }
        val n = r.t.size
        if (n < 5) return null
        val y = seite * if (aufschlag) Platz.HALBE_LAENGE + 0.3 else tiefe - 0.6
        val sdY = if (aufschlag) 0.4 else 0.7
        val z = if (aufschlag) 2.7 else 1.1
        val sdZ = if (aufschlag) 0.25 else 0.7
        val m = min(6, n)
        val zeit = DoubleArray(n) { r.t[it] - tSchlag }
        val quer = DoubleArray(m); val hoch = DoubleArray(m)
        for (i in 0 until m) { val s = kam.strahl(r.u[i], r.v[i]); quer[i] = s[0] / s[1]; hoch[i] = s[2] / s[1] }
        val ku = ausgleich(zeit.copyOf(m), quer, 0.0, 1); val kw = ausgleich(zeit.copyOf(m), hoch, 0.0, 1)
        val d = y - zentrum[1]
        if (d < 0.5) return null
        val zeiten = if (boden == null) zeit else zeit + (boden.t - tSchlag)
        val raster = DoubleArray(30) { 0.1 + 0.05 * it }
        val p = DoubleArray(2)

        /** So weit [m] flöge der Ball unter der Netzkante durch: Bei tiefer Kamera verrät erst das die Entfernung. */
        fun unterNetz(x: DoubleArray): Double {
            val b = Flug.bahn(x, x.copyOfRange(3, 6), raster, x[6])
            val k = raster.indices.firstOrNull { seite * b[6 * it + 1] <= 0 } ?: return 0.0
            if (k == 0) return 0.0
            val ya = b[6 * k - 5]; val yb = b[6 * k + 1]
            val f = ya / (ya - yb)
            val netzX = b[6 * k - 6] + f * (b[6 * k] - b[6 * k - 6])
            val netzZ = b[6 * k - 4] + f * (b[6 * k + 2] - b[6 * k - 4])
            return max(0.0, Platz.netzhoehe(netzX) + Platz.BALLRADIUS - netzZ)
        }

        fun rest(x: DoubleArray): DoubleArray {
            val b = Flug.bahn(x, x.copyOfRange(3, 6), zeiten, x[6])
            val e = DoubleArray(2 * n + 7) { 1e3 }
            for (i in zeiten.indices) if (!b[6 * i].isFinite() || kam.tiefe(b[6 * i], b[6 * i + 1], b[6 * i + 2]) < 0.5) return e
            var tief = Double.POSITIVE_INFINITY
            for (i in 0 until n) {
                kam.projiziere(b[6 * i], b[6 * i + 1], b[6 * i + 2], p)
                val a = (p[0] - r.u[i]) / px; val c = (p[1] - r.v[i]) / px
                val w = max(hypot2(a, c), 1e-9)
                val g = if (w > 2.5) sqrt(max(5 * w - 6.25, 0.0)) / w else 1.0 // Huber ab 2,5 px
                e[2 * i] = a * g; e[2 * i + 1] = c * g
                tief = min(tief, b[6 * i + 2])
            }
            e[2 * n] = (x[1] - y) / sdY
            e[2 * n + 1] = (x[2] - z) / sdZ
            e[2 * n + 2] = x[6] / 0.15
            e[2 * n + 3] = (sqrt(x[3] * x[3] + x[4] * x[4] + x[5] * x[5]) - 22) / 12
            e[2 * n + 4] = if (boden == null) 0.0 else (b[b.size - 4] - Platz.BALLRADIUS) / 0.05
            e[2 * n + 5] = unterNetz(x) / 0.05
            e[2 * n + 6] = max(0.0, Platz.BALLRADIUS - tief) / 0.02 // bis zum letzten Bild noch in der Luft
            return e
        }

        val x = doubleArrayOf(15.0, 28.0).map { v ->
            val vy = -seite * v
            levenbergMarquardt(doubleArrayOf(zentrum[0] + ku[0] * d, y, (zentrum[2] + kw[0] * d).coerceIn(0.3, 3.0),
                ku[1] * d + ku[0] * vy, vy, (kw[1] * d + kw[0] * vy).coerceIn(-8.0, 12.0), 0.0), iters = 40, ftol = 1e-5, fehler = ::rest)
        }.minBy { q -> rest(q).sumOf { it * it } }
        val f = Flugbahn(tSchlag, x.copyOf(3), x.copyOfRange(3, 6), x[6], tSchlag, r.t.last(), r)
        val fehler = median(f.abweichung(kam)) / px
        return if (!(fehler < 3) || seite * x[4] > -5) null else f
    }

    companion object {
        // Knick zwischen Ballwurf und Flug beim Aufschlag, siehe [treffen]
        private const val WURF_NAH = 0.2 // s neben der Zeit aus der Flugbahn
        private const val WURF_TREIBT = 4.0 // m/s; schneller treibt ein Ballwurf nicht zur Seite
        private val WURF_FAELLT = -2.0..9.0 // m/s nach unten kurz vor dem Treffen
        private const val WURF_SPRUNG = 6.0 // m/s; so stark ändert sich die Geschwindigkeit im Bild mindestens
        private const val WURF_KOSTEN = 6.0 // des Knicks; unschärfer ist seine Zeit nicht genauer als die der Flugbahn
        private const val WURF_NEBEN = 1.2 // m neben dem Treffpunkt der Flugbahn

        /** Grob: Aufsprung auf dieser Seite, höchstens ein paar Meter im Aus. */
        fun aufPlatz(p: DoubleArray, seite: Int) = abs(p[0]) < 9 && seite * p[1] > -1 && seite * p[1] < Platz.HALBE_LAENGE + 4
    }
}
