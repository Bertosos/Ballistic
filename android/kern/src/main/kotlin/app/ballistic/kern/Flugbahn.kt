package app.ballistic.kern

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/** Zeitreihe der (entzerrten) Ballposition im Bild; NaN = nicht gesehen. */
class Reihe(val t: DoubleArray, val u: DoubleArray, val v: DoubleArray) {
    /** Stellen mit von <= Zeit <= bis. Ein ganzes Match hat über 100 000 Bilder: nie alle durchsehen, wenn eine Umgebung genügt. */
    fun zwischen(von: Double, bis: Double) = erste { it >= von } until erste { it > bis }

    /** Erste Stelle, deren Zeit die Bedingung erfüllt; dahinter muss sie überall gelten. */
    inline fun erste(ab: (Double) -> Boolean): Int {
        var a = 0; var b = t.size
        while (a < b) { val m = (a + b) ushr 1; if (ab(t[m])) b = m else a = m + 1 }
        return a
    }

    /** Nur die gesehenen Punkte. */
    val gesehen by lazy { nur { true } }

    fun nur(wo: IntRange = t.indices, wahl: (Int) -> Boolean): Reihe {
        val k = wo.filter { !u[it].isNaN() && wahl(it) }
        return Reihe(DoubleArray(k.size) { t[k[it]] }, DoubleArray(k.size) { u[k[it]] }, DoubleArray(k.size) { v[k[it]] })
    }
}

/** Flug durch den Ankerpunkt p0 zur Zeit t0 mit Geschwindigkeit v0 dort, gültig in [von, bis]. */
class Flugbahn(
    val t0: Double, val p0: DoubleArray, val v0: DoubleArray, val spin: Double, val von: Double, val bis: Double,
    val sicht: Reihe, val fehlerPx: Double = 0.0,
) {
    /** Je Zeit (aufsteigend) x, y, z, vx, vy, vz. */
    fun zustand(zeiten: DoubleArray): DoubleArray {
        val vorher = zeiten.count { it < t0 }
        val aus = DoubleArray(6 * zeiten.size)
        if (vorher < zeiten.size) {
            Flug.bahn(p0, v0, DoubleArray(zeiten.size - vorher) { zeiten[vorher + it] - t0 }, spin).copyInto(aus, 6 * vorher)
        }
        if (vorher > 0) {
            // Zeitumkehr: v -> -v, der Luftwiderstand treibt dann an; der Spin-Term behält sein Vorzeichen.
            val z = Flug.bahn(p0, DoubleArray(3) { -v0[it] }, DoubleArray(vorher) { t0 - zeiten[vorher - 1 - it] }, spin, -Flug.CD)
            for (i in 0 until vorher) for (q in 0..5) {
                aus[6 * (vorher - 1 - i) + q] = if (q < 3) z[6 * i + q] else -z[6 * i + q]
            }
        }
        return aus
    }

    fun zustand(t: Double) = zustand(doubleArrayOf(t))

    fun abweichung(k: Kamera): DoubleArray {
        val z = zustand(sicht.t)
        val p = DoubleArray(2)
        return DoubleArray(sicht.t.size) {
            k.projiziere(z[6 * it], z[6 * it + 1], z[6 * it + 2], p)
            hypot2(p[0] - sicht.u[it], p[1] - sicht.v[it])
        }
    }

    fun mitFehler(k: Kamera): Flugbahn {
        val e = abweichung(k)
        return Flugbahn(t0, p0, v0, spin, von, bis, sicht, sqrt(e.sumOf { it * it } / (2 * e.size)))
    }
}

/** Kennzahlen vom Treffpunkt bis zum Aufsprung. abflug = Tempo direkt nach dem Schläger (wie Radar). */
class Schlagwerte(
    val abflugKmh: Double, val landungKmh: Double, val mittelKmh: Double, val flugzeit: Double, val weite: Double,
    val treffhoehe: Double, val hinterGrundlinie: Double, val scheitel: Double, val netzabstand: Double?, val spin: Double,
) {
    /** Nur Topspin ist verlässlich zu erkennen (siehe docs/UEBERGABE.md), alles andere bleibt leer. */
    val spinText get() = if (spin > 0.06) "Topspin" else ""
}

fun schlagwerte(f: Flugbahn, tTreff: Double, tAufsprung: Double): Schlagwerte {
    val n = 120
    val z = f.zustand(DoubleArray(n) { tTreff + (tAufsprung - tTreff) * it / (n - 1) })
    fun p(i: Int, k: Int) = z[6 * i + k]
    fun tempo(i: Int) = sqrt(p(i, 3) * p(i, 3) + p(i, 4) * p(i, 4) + p(i, 5) * p(i, 5)) * 3.6
    val weg = (1 until n).sumOf {
        val a = p(it, 0) - p(it - 1, 0); val b = p(it, 1) - p(it - 1, 1); val c = p(it, 2) - p(it - 1, 2)
        sqrt(a * a + b * b + c * c)
    }
    val dauer = max(tAufsprung - tTreff, 1e-6)
    val i = (0 until n - 1).firstOrNull { sign(p(it, 1)) * sign(p(it + 1, 1)) < 0 }
    val netz = i?.let {
        val a = p(it, 1) / (p(it, 1) - p(it + 1, 1))
        val x = p(it, 0) + a * (p(it + 1, 0) - p(it, 0))
        p(it, 2) + a * (p(it + 1, 2) - p(it, 2)) - Platz.netzhoehe(x)
    }
    return Schlagwerte(
        tempo(0), tempo(n - 1), weg / dauer * 3.6, dauer, hypot2(p(n - 1, 0) - p(0, 0), p(n - 1, 1) - p(0, 1)),
        p(0, 2), abs(p(0, 1)) - Platz.HALBE_LAENGE, (0 until n).maxOf { p(it, 2) }, netz, f.spin,
    )
}

class Rohereignis(
    val aufsprung: Boolean, val t: Double, val ort: DoubleArray, val kmh: Double, val werte: Schlagwerte? = null,
    val zwischen: Boolean = false, // Schlag zwischen zwei Aufsprüngen: Schnittpunkt zweier 3D-Bahnen, sehr genau
)

class AufsprungTest(
    val bild: Int, val t: Double, val ort: DoubleArray, val an: Flugbahn, val ab: Flugbahn?, val grund: String,
) {
    val ok get() = grund.isEmpty()
}

/** Bildspur -> Aufsprünge und Schläge über den "Aufsprung-Anker" (Port von trajectory.py, dort ausführlich erklärt). */
class Flugsuche(private val kam: Kamera) {
    class Ergebnis(val ereignisse: List<Rohereignis>, val tests: List<AufsprungTest>, val bereinigt: Reihe)

    // ------------------------------------------------------------ Bereinigung und Knicke
    fun bereinige(r: Reihe, ausreisserPx: Double = 40.0, win: Int = 3): Reihe {
        val t = r.t; val u = r.u.copyOf(); val v = r.v.copyOf()
        val n = t.size
        fun weg(i: Int, a: Int, b: Int): Double {
            val f = (t[i] - t[a]) / (t[b] - t[a])
            return hypot2(u[a] + f * (u[b] - u[a]) - u[i], v[a] + f * (v[b] - v[a]) - v[i])
        }
        for (runde in 0 until 10) {
            val err = DoubleArray(n)
            for (i in 0 until n) {
                if (u[i].isNaN()) continue
                val links = (max(0, i - win) until i).filter { !u[it].isNaN() }
                val rechts = (i + 1 until min(n, i + win + 1)).filter { !u[it].isNaN() }
                if (links.isEmpty() && rechts.isEmpty()) { err[i] = Double.POSITIVE_INFINITY; continue }
                var best = Double.POSITIVE_INFINITY
                if (links.isNotEmpty() && rechts.isNotEmpty()) best = weg(i, links.last(), rechts.first())
                for (s in listOf(links, rechts)) for (a in s.indices) for (b in a + 1 until s.size) best = min(best, weg(i, s[a], s[b]))
                err[i] = if (best.isFinite()) best else 0.0
            }
            val raus = (0 until n).filter { i -> err[i] > ausreisserPx && (max(0, i - win)..min(n - 1, i + win)).all { err[it] <= err[i] } }
            if (raus.isEmpty()) break
            for (i in raus) { u[i] = Double.NaN; v[i] = Double.NaN }
        }
        for (i in einzelfehler(Reihe(t, u, v), win)) { u[i] = Double.NaN; v[i] = Double.NaN }
        return Reihe(t, u, v)
    }

    /**
     * Einzelne Punkte, die ein paar Pixel neben einer sonst glatten Bahn liegen, z. B. wenn der Ball vor dem Kopf eines
     * Spielers vorbeifliegt. Schon ein solcher Punkt kann eine ganze Flugbahn zerreißen.
     *
     * faktor: An einem echten Knick (Aufsprung, Schlag) streuen auch die Nachbarn um die Parabel. Dort weicht der Punkt
     * höchstens 8,5-mal so weit ab wie sie, darüber ist es ein Fehler.
     */
    private fun einzelfehler(r: Reihe, win: Int, minPx: Double = 3.0, faktor: Double = 10.0): List<Int> {
        val t = r.t; val n = t.size
        return (0 until n).filter { i ->
            if (r.u[i].isNaN()) return@filter false
            val j = (max(0, i - win)..min(n - 1, i + win)).filter { it != i && !r.u[it].isNaN() }
            val k = j.count { it < i }
            if (j.size < 5 || k < 2 || j.size - k < 2) return@filter false
            val ts = DoubleArray(j.size) { t[j[it]] }
            val cu = ausgleich(ts, DoubleArray(j.size) { r.u[j[it]] }, t[i], 2)
            val cv = ausgleich(ts, DoubleArray(j.size) { r.v[j[it]] }, t[i], 2)
            val quadrate = j.sumOf {
                val d = t[it] - t[i]
                val a = cu[0] + d * (cu[1] + d * cu[2]) - r.u[it]; val b = cv[0] + d * (cv[1] + d * cv[2]) - r.v[it]
                a * a + b * b
            }
            if (hypot2(r.u[i] - cu[0], r.v[i] - cv[0]) <= max(minPx, faktor * sqrt(quadrate / (2 * (j.size - 3))))) return@filter false
            // Ein Knickpunkt liegt außerdem auf der Verlängerung einer Seite
            listOf(j[k - 2] to j[k - 1], j[k + 1] to j[k]).all { (a, b) ->
                val f = (t[i] - t[b]) / (t[b] - t[a])
                hypot2(r.u[b] + f * (r.u[b] - r.u[a]) - r.u[i], r.v[b] + f * (r.v[b] - r.v[a]) - r.v[i]) > minPx
            }
        }
    }

    private fun abstandMedian(t: DoubleArray) = median(DoubleArray(t.size - 1) { t[it + 1] - t[it] })
    private fun ratenfaktor(t: DoubleArray) = max(0.6, 1 / ((if (t.size > 1) abstandMedian(t) else 1 / 60.0) * 60))

    fun knicke(r: Reihe, w: Int): List<Int> {
        val t = r.t
        val n = t.size
        if (n < 2) return emptyList()
        val dt = abstandMedian(t) * ratenfaktor(t)
        val noetig = -Math.floorDiv(-3 * w, 4)
        val wert = DoubleArray(n)
        for (i in w until n - w) {
            fun steigung(von: Int, bis: Int): DoubleArray? {
                val k = (von..bis).filter { !r.u[it].isNaN() }
                if (k.size < noetig) return null
                val ts = DoubleArray(k.size) { t[k[it]] }
                val m = ts.average()
                return doubleArrayOf(
                    ausgleich(ts, DoubleArray(k.size) { r.u[k[it]] }, m, 1)[1],
                    ausgleich(ts, DoubleArray(k.size) { r.v[k[it]] }, m, 1)[1],
                )
            }
            val a = steigung(i - w, i) ?: continue
            val b = steigung(i, i + w) ?: continue
            wert[i] = hypot2(b[0] - a[0], b[1] - a[1]) * dt
        }
        val positiv = wert.filter { it > 0 }
        if (positiv.isEmpty()) return emptyList()
        val schwelle = max(1.0, 2.5 * median(positiv.toDoubleArray()))
        val aus = ArrayList<Int>()
        for (i in wert.indices.sortedByDescending { wert[it] }) {
            if (wert[i] < schwelle) break
            if (aus.all { abs(i - it) > w }) aus += i
        }
        return aus.sorted()
    }

    /** Schnitt der Bildparabeln vor und nach dem Knick: Zeit, u, v. */
    private fun knickGenau(r: Reihe, i: Int, w: Int): DoubleArray? {
        val l = (max(0, i - w)..i).filter { !r.u[it].isNaN() }
        val q = (i..min(r.t.size - 1, i + w)).filter { !r.u[it].isNaN() }
        if (l.size < 3 || q.size < 3) return null
        val t0 = r.t[i]
        fun parabel(k: List<Int>, y: DoubleArray) =
            ausgleich(DoubleArray(k.size) { r.t[k[it]] }, DoubleArray(k.size) { y[k[it]] }, t0, 2)
        val c = arrayOf(parabel(l, r.u), parabel(q, r.u), parabel(l, r.v), parabel(q, r.v))
        fun p(k: Int, x: Double) = c[k][0] + x * (c[k][1] + x * c[k][2])
        val a = r.t[l[l.size - 2]] - t0; val b = r.t[q[1]] - t0
        val x = (0 until 200).map { a + (b - a) * it / 199 }
            .minBy { val du = p(0, it) - p(1, it); val dv = p(2, it) - p(3, it); du * du + dv * dv }
        return doubleArrayOf(t0 + x, (p(0, x) + p(1, x)) / 2, (p(2, x) + p(3, x)) / 2)
    }

    // ------------------------------------------------------------ 3D-Anpassung
    /** Schreibt Bildfehler (2 je Bild) und Strafe für "unter dem Boden" (1 je Bild); false = unmöglich. */
    private fun bildfehler(f: Flugbahn, r: DoubleArray, ab: Int, abBoden: Int, tiefePruefen: Boolean): Boolean {
        val z = f.zustand(f.sicht.t)
        val p = DoubleArray(2)
        for (i in f.sicht.t.indices) {
            val x = z[6 * i]; val y = z[6 * i + 1]; val h = z[6 * i + 2]
            if (!(x + y + h).isFinite() || (tiefePruefen && kam.tiefe(x, y, h) < 0.5)) return false
            kam.projiziere(x, y, h, p)
            r[ab + 2 * i] = p[0] - f.sicht.u[i]
            r[ab + 2 * i + 1] = p[1] - f.sicht.v[i]
            r[abBoden + i] = max(0.0, Platz.BALLRADIUS - 0.01 - h) * 50
        }
        return true
    }

    /** Flugbahn durch den bekannten Punkt p zur Zeit tb; Beobachtungen alle davor oder alle danach. */
    fun passeAn(s: Reihe, tb: Double, p: DoubleArray, start: Flugbahn? = null): Flugbahn? {
        val r = s.nur { true }
        val n = r.t.size
        if (n < 4) return null
        val davor = r.t[n - 1] <= tb + 1e-9
        fun flug(x: DoubleArray) =
            Flugbahn(tb, p, x.copyOf(3), x[3], if (davor) r.t[0] else tb, if (davor) tb else r.t[n - 1], r)

        fun rest(x: DoubleArray): DoubleArray {
            val e = DoubleArray(3 * n + 1)
            if (betrag(x) > 90 || abs(x[3]) > 1 || !bildfehler(flug(x), e, 0, 2 * n, true)) return e.apply { fill(1e4) }
            e[3 * n] = x[3] / 0.15
            return e
        }

        val fern = if (davor) 0 else n - 1
        val tau = r.t[fern] - tb
        val anfaenge = ArrayList<DoubleArray>()
        if (start != null) anfaenge += start.v0 + start.spin
        val d = kam.strahl(r.u[fern], r.v[fern])
        val c = kam.zentrum
        for (z in doubleArrayOf(1.0, 2.5, 0.4)) {
            var w = if (abs(d[2]) > 1e-6) (z - c[2]) / d[2] else -1.0
            if (!(w > 0 && w < 60)) w = 15.0
            anfaenge += doubleArrayOf(
                (c[0] + w * d[0] - p[0]) / tau, (c[1] + w * d[1] - p[1]) / tau,
                (c[2] + w * d[2] - p[2] + 0.5 * Flug.G * tau * tau) / tau, 0.0,
            )
        }
        var best: DoubleArray? = null
        var kosten = Double.POSITIVE_INFINITY
        for (x0 in anfaenge) {
            val x = levenbergMarquardt(x0, 30, ftol = FTOL, fehler = ::rest)
            val k = rest(x).sumOf { it * it }
            if (best == null || k < kosten) { best = x; kosten = k }
            if (k / n < 4) break
        }
        return flug(best!!).mitFehler(kam)
    }

    private fun betrag(v: DoubleArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

    /** Größtes Zeitfenster, dessen Fehler nicht schlechter ist als der eines kleinen. */
    private fun passendesFenster(r: Reihe, i: Int, tb: Double, p: DoubleArray, vorwaerts: Boolean): Flugbahn? {
        val rf = ratenfaktor(r.t)
        val fits = ArrayList<Flugbahn>()
        for (n in FENSTER.map { max(4, rundeGanz(it * rf)) }.toSortedSet()) {
            val s = if (vorwaerts) r.nur { it in i..i + n && r.t[it] > tb } else r.nur { it in i - n..i && r.t[it] < tb }
            if (s.t.size < 4) continue
            val f = passeAn(s, tb, p) ?: continue
            if (fits.isNotEmpty() && fits.last().sicht.t.size == f.sicht.t.size) continue
            fits += f
        }
        if (fits.isEmpty()) return null
        fun rauschen(f: Flugbahn): Double { val m = 2.0 * f.sicht.t.size; return f.fehlerPx * sqrt(m / max(m - 4, 1.0)) }
        val ref = rauschen(fits[0])
        return fits.lastOrNull {
            rauschen(it) <= max(1.25 * ref, ref + 0.25) && it.fehlerPx <= GRENZE_PX && betrag(it.v0) <= MAX_AUFSPRUNG
        } ?: fits[0]
    }

    /** Anteil des Tempos nach dem Aufsprung: senkrecht, waagerecht in Anflugrichtung. */
    private fun behalten(e: DoubleArray, a: DoubleArray): DoubleArray {
        val h = max(hypot2(e[0], e[1]), 0.5)
        return doubleArrayOf(a[2] / max(-e[2], 0.3), (a[0] * e[0] + a[1] * e[1]) / (h * h))
    }

    private class Paar(val t: Double, val p: DoubleArray, val an: Flugbahn, val ab: Flugbahn, val neu: Boolean)

    private fun gemeinsam(an: Flugbahn, ab: Flugbahn, tb: Double, pb: DoubleArray): Paar {
        val si = an.sicht; val so = ab.sicht
        val ni = si.t.size; val no = so.t.size
        val m = 3 * (ni + no) + 4
        fun fluege(x: DoubleArray): Pair<Flugbahn, Flugbahn> {
            val p = doubleArrayOf(x[0], x[1], Platz.BALLRADIUS)
            return Flugbahn(x[2], p, x.copyOfRange(3, 6), x[6], si.t[0], x[2], si) to
                Flugbahn(x[2], p, x.copyOfRange(7, 10), x[10], x[2], so.t[no - 1], so)
        }
        fun rest(x: DoubleArray): DoubleArray {
            val r = DoubleArray(m)
            if (!(si.t[ni - 1] < x[2] && x[2] < so.t[0]) || abs(x[6]) > 1 || abs(x[10]) > 1) return r.apply { fill(1e4) }
            val (a, b) = fluege(x)
            val boden = 2 * (ni + no)
            if (!bildfehler(a, r, 0, boden, false) || !bildfehler(b, r, 2 * ni, boden + ni, false)) return r.apply { fill(1e4) }
            r[m - 4] = x[6] / 0.15
            r[m - 3] = x[10] / 0.15
            val k = behalten(a.v0, b.v0)
            r[m - 2] = (k[0] - 0.8) / 0.15 // was ein Aufsprung an Tempo übrig lässt, siehe BOUNCE_KEEP
            r[m - 1] = (k[1] - 0.65) / 0.2
            return r
        }
        val x0 = doubleArrayOf(pb[0], pb[1], tb) + an.v0 + an.spin + ab.v0 + ab.spin
        val anfaenge = arrayListOf(x0)
        if (an.v0[0] * ab.v0[0] + an.v0[1] * ab.v0[1] < 0) {
            // Bei tiefer Kamera sehen "fliegt weg" und "kommt zurück" fast gleich aus: beide Deutungen mitrechnen.
            anfaenge += x0.copyOf().also { it[7] = 0.65 * x0[3]; it[8] = 0.65 * x0[4] }
            anfaenge += x0.copyOf().also { it[3] = x0[7] / 0.65; it[4] = x0[8] / 0.65 }
        }
        val x = anfaenge.filter { s -> rest(s).let { r -> r.all { it.isFinite() } && r.last() < 1e3 } }
            .map { levenbergMarquardt(it, 40, ftol = FTOL, fehler = ::rest) }
            .minByOrNull { s -> rest(s).sumOf { it * it } } ?: return Paar(tb, pb, an, ab, false)
        val (a, b) = fluege(x)
        return Paar(x[2], a.p0, a.mitFehler(kam), b.mitFehler(kam), true)
    }

    /** Gemeinsamer Fit; grobe Ausreißer direkt am Aufsprung werden erkannt und weggelassen. */
    private fun verfeinere(an: Flugbahn, ab: Flugbahn, tb: Double, pb: DoubleArray): Paar {
        val erst = gemeinsam(an, ab, tb, pb)
        val a = erst.an; val b = erst.ab
        if (max(a.fehlerPx, b.fehlerPx) < 1) return erst
        val ea = a.abweichung(kam); val eb = b.abweichung(kam)
        val grenze = max(2.0, 3 * median(ea + eb))
        val na = ea.size; val nb = eb.size
        fun mittel(x: DoubleArray) = sqrt(x.sumOf { it * it } / x.size)
        var best = erst
        var rausch = mittel(ea + eb)
        val ka = BooleanArray(na) { it < na - 2 || ea[it] <= grenze }
        val kb = BooleanArray(nb) { it >= 2 || eb[it] <= grenze }
        val wahl = ArrayList<Pair<BooleanArray, BooleanArray>>()
        if (ka.any { !it } || kb.any { !it }) wahl += ka to kb
        for ((i, j) in listOf(0 to 1, 0 to 2, 1 to 0, 1 to 1)) wahl += BooleanArray(na) { it < na - i } to BooleanArray(nb) { it >= j }
        for ((sa, sb) in wahl) {
            if (sa.count { it } < 5 || sb.count { it } < 3) continue
            val fa = Flugbahn(a.t0, a.p0, a.v0, a.spin, a.von, a.bis, a.sicht.nur { sa[it] })
            val fb = Flugbahn(b.t0, b.p0, b.v0, b.spin, b.von, b.bis, b.sicht.nur { sb[it] })
            val k = gemeinsam(fa, fb, erst.t, erst.p)
            if (!k.neu) continue
            val e = mittel(k.an.abweichung(kam) + k.ab.abweichung(kam))
            if (e < 0.5 * rausch) { best = k; rausch = e }
        }
        return best
    }

    fun pruefeAufsprung(r: Reihe, i: Int): AufsprungTest? {
        val g = knickGenau(r, i, rundeGanz(5 * ratenfaktor(r.t))) ?: return null
        var tb = g[0]
        var pb = kam.aufHoehe(g[1], g[2], Platz.BALLRADIUS) + Platz.BALLRADIUS
        var an = passendesFenster(r, i, tb, pb, false)
        var ab = passendesFenster(r, i, tb, pb, true)
        if (an == null) return null
        if (ab != null) {
            val q = verfeinere(an, ab, tb, pb)
            tb = q.t; pb = q.p; an = q.an; ab = q.ab
        }
        val gr = ArrayList<String>()
        if (abs(pb[0]) > 9 || abs(pb[1]) > Platz.HALBE_LAENGE + 8) gr += "weit außerhalb des Platzes"
        if (an.fehlerPx > GRENZE_PX) gr += "Anflug passt nicht (%.1f px)".format(an.fehlerPx)
        if (betrag(an.v0) > MAX_AUFSPRUNG) gr += "unmöglich schnell"
        if (an.v0[2] > -1.5) gr += "Ball kommt nicht von oben"
        if (ab != null) {
            if (ab.fehlerPx > GRENZE_PX) gr += "Absprung passt nicht (%.1f px)".format(ab.fehlerPx)
            if (ab.v0[2] <= 0) gr += "Ball springt nicht hoch"
            val k = behalten(an.v0, ab.v0)
            if (sign(ab.v0[1]) != sign(an.v0[1])) gr += "Richtung kehrt um (eher Schlag)"
            else if (k[0] > 1.4 || k[1] > 1.2) gr += "Ball wird schneller (eher Schlag)"
            else if (an.v0[0] * ab.v0[0] + an.v0[1] * ab.v0[1] <
                cos(35 * PI / 180) * hypot2(an.v0[0], an.v0[1]) * hypot2(ab.v0[0], ab.v0[1])
            ) gr += "seitlicher Knick (eher Schlag)"
        }
        if (tb - 0.02 > an.von) {
            val von = an.von
            val z = an.zustand(DoubleArray(8) { von + (tb - 0.02 - von) * it / 7 })
            if ((0..7).any { z[6 * it + 2] < -0.05 }) gr += "Anflug unter dem Boden"
        }
        return AufsprungTest(i, tb, pb, an, ab, gr.joinToString("; "))
    }

    // ------------------------------------------------------------ Ereignisse
    private fun treffer(f: Flugbahn, t: Double, tb: Double, ort: DoubleArray? = null): Rohereignis {
        val z = f.zustand(t)
        return Rohereignis(false, t, ort ?: z.copyOf(3), betrag(z.copyOfRange(3, 6)) * 3.6, schlagwerte(f, t, tb), ort != null)
    }

    private fun ersterIndex(t: DoubleArray, x: Double): Int = t.indexOfFirst { it >= x }.let { if (it < 0) t.size else it }

    fun werteAus(roh: Reihe): Ergebnis {
        val r = bereinige(roh)
        val t = r.t
        val kn = knicke(r, rundeGanz(5 * ratenfaktor(t)))
        val tests = kn.mapNotNull { pruefeAufsprung(r, it) }
        val auf = tests.filter { it.ok }
        val aus = auf.mapTo(ArrayList()) { Rohereignis(true, it.t, it.ort, betrag(it.an.v0) * 3.6) }
        val da = t.indices.filter { !r.u[it].isNaN() }
        for ((k, b) in auf.withIndex()) {
            if (k == 0) {
                // Erster Schlag: frühester Beginn, ab dem alles bis zum Aufsprung zu einer Flugbahn passt.
                val sigma = median(DoubleArray(auf.size) { auf[it].an.fehlerPx })
                val grenze = max(1.3 * sigma, sigma + 0.4)
                val anfaenge = kn.filter { i -> t[i] < b.t - 0.05 && auf.none { it.bild == i } }.toSortedSet()
                for (q in 1 until da.size) if (t[da[q]] - t[da[q - 1]] > 0.12 && t[da[q]] < b.t - 0.15) anfaenge += da[q]
                val alle = listOf(da[0]) + anfaenge
                var st = alle.last()
                var an = b.an
                for (s in alle) {
                    val f = passeAn(r.nur { it in s..b.bild && t[it] < b.t }, b.t, b.ort) ?: continue
                    if (f.fehlerPx <= grenze) { st = s; an = f; break }
                }
                aus += treffer(an, t[st], b.t)
                continue
            }
            val vor = auf[k - 1]
            if (sign(vor.ort[1]) == sign(b.ort[1]) || vor.ab == null) continue // zweiter Aufsprung: Punktende
            // Schlagzeit: bis dahin gilt die Bahn nach dem ersten, danach die vor dem zweiten Aufsprung.
            val s = r.nur { it in vor.bild..b.bild && t[it] > vor.t && t[it] < b.t }
            val n = s.t.size
            if (n < 8) continue
            var fa: Flugbahn = vor.ab
            var fb: Flugbahn = b.an
            var teil = -1
            for (runde in 0 until 8) {
                fun quad(f: Flugbahn) = Flugbahn(f.t0, f.p0, f.v0, f.spin, f.von, f.bis, s).abweichung(kam)
                    .map { if (it < 30) it * it else 900.0 } // auch entgleiste Bahnen (NaN)
                val ea = quad(fa); val eb = quad(fb)
                var kosten = ea[0] + ea[1] + eb.drop(2).sum()
                var bestK = kosten
                var neu = 2
                for (i in 3..n - 2) {
                    kosten += ea[i - 1] - eb[i - 1]
                    if (kosten < bestK) { bestK = kosten; neu = i }
                }
                if (neu == teil) break
                teil = neu
                fa = passeAn(s.nur { it < teil }, vor.t, vor.ort, fa) ?: fa
                fb = passeAn(s.nur { it >= teil }, b.t, b.ort, fb) ?: fb
            }
            val dt = abstandMedian(t)
            val von = s.t[teil - 1] - dt; val bis = s.t[teil] + dt
            val ts = DoubleArray(40) { von + (bis - von) * it / 39 }
            val za = fa.zustand(ts); val zb = fb.zustand(ts)
            val i = ts.indices.minBy { q -> (0..2).sumOf { val d = za[6 * q + it] - zb[6 * q + it]; d * d } }
            aus += treffer(fb, ts[i], b.t, DoubleArray(3) { (za[6 * i + it] + zb[6 * i + it]) / 2 })
        }
        return Ergebnis(aus.sortedBy { it.t }, tests, r)
    }

    private companion object {
        const val FTOL = 1e-4
        const val GRENZE_PX = 2.5
        const val MAX_AUFSPRUNG = 55.0 // m/s
        val FENSTER = intArrayOf(30, 20, 13, 8, 6)
    }
}
