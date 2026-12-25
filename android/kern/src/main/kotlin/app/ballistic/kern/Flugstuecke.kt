package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Freies Flugstück. q: Ort relativ zur Kamera, Geschwindigkeit und Spin zur Zeit t0. */
class Flugstueck(
    val t0: Double, val von: Double, val bis: Double, val n: Int,
    val richtung: Int, // +1 von der Kamera weg, -1 auf sie zu, 0 langsam
    val q: DoubleArray, private val zentrum: DoubleArray, var kosten: Double, private val streuung: DoubleArray,
) {
    private val a = DoubleArray(3)
    private val j = DoubleArray(3)

    init {
        val k = DoubleArray(12)
        Flugstuecke.kurve(q[3], q[4], q[5], k)
        for (i in 0..2) { a[i] = k[i] + q[6] * k[6 + i]; j[i] = k[3 + i] + q[6] * k[9 + i] }
    }

    fun ort(t: Double, i: Int): Double { val s = t - t0; return zentrum[i] + q[i] + s * (q[3 + i] + s * (a[i] / 2 + s * j[i] / 6)) }
    fun ort(t: Double) = DoubleArray(3) { ort(t, it) }
    fun tempo(t: Double, i: Int): Double { val s = t - t0; return q[3 + i] + s * (a[i] + s * j[i] / 2) }
    fun varY(t: Double): Double { val s = t - t0; return max(0.0, streuung[0] + 2 * s * streuung[1] + s * s * streuung[2]) }
}

/** Schlag aus der Umkehr der Flugrichtung. davor: Stück vor dem Schlag, falls gesehen. */
class Richtungsschlag(
    var t: Double, val seite: Int, var stueck: Flugstueck, val danach: ArrayList<Flugstueck>, val davor: Flugstueck?, var erschlossen: Boolean = false,
)

/** Ballspur in freie Flugstücke zerlegen; wo sich die Richtung umkehrt, war ein Schlag (Port von arcs.py, dort erklärt). */
class Flugstuecke(private val kam: Kamera, private val spielerTiefe: (Double, Int) -> Double? = { _, _ -> null }) {
    private val zentrum = kam.zentrum
    private val rauschen = RAUSCHEN_PX * kam.breite / 1920

    fun schlaege(r: Reihe, schnitte: List<Double> = emptyList()): List<Richtungsschlag> {
        val s = r.nur { true }
        val n = s.t.size
        if (n < MIN_PUNKTE) return emptyList()
        // Sehstrahlen im waagerecht gedrehten System: quer und hoch je Meter Tiefe
        val u = DoubleArray(n); val w = DoubleArray(n)
        for (i in 0 until n) { val d = kam.strahl(s.u[i], s.v[i]); u[i] = d[0] / d[1]; w[i] = d[2] / d[1] }
        val teile = teile(s.t, u, w, kam.f / rauschen, schnitte)
        if (teile.isEmpty()) return emptyList()
        val stuecke = besteRichtungen(nebeneinander(teile) { (i, j) ->
            val t = s.t.copyOfRange(i, j); val uu = u.copyOfRange(i, j); val ww = w.copyOfRange(i, j)
            RICHTUNGEN.map { passe(t, uu, ww, it) }
        })
        val aus = ArrayList<Richtungsschlag>()
        var vor: Flugstueck? = null // Stück davor
        var letztes: Flugstueck? = null // letztes Stück mit klarer Richtung
        for (b in stuecke) {
            val a = vor
            vor = b
            if (b.richtung == 0) continue
            val m = letztes
            letztes = b
            if (m != null && m.richtung == b.richtung && b.von - m.bis < NEUER_PUNKT) {
                val luecke = b.von - m.bis
                if (luecke > 1.5 || (luecke > 0.4 && b.richtung * (m.ort(m.bis, 1) - b.ort(b.von, 1)) > 8)) {
                    // Rückflug nicht gesehen: zwei Schläge dazwischen
                    val t2 = schlagzeit(null, b, -b.richtung)
                    val frueh = schlagzeit(m, null, m.richtung)
                    val t1 = (frueh + max(frueh, t2 - MIN_FLUGZEIT)) / 2
                    aus += Richtungsschlag(t1, m.richtung, m, ArrayList(), m, true)
                    aus += Richtungsschlag(max(t2, t1 + 0.3), -b.richtung, b, arrayListOf(b), null, true)
                } else {
                    aus.lastOrNull()?.danach?.add(b)
                }
                continue
            }
            val nah = a != null && b.von - a.bis < 1.5
            val t = when {
                a == null -> b.von
                nah && a.richtung == 0 -> (a.bis + b.von) / 2
                else -> schlagzeit(if (nah) a else null, b, -b.richtung)
            }
            aus += Richtungsschlag(t, -b.richtung, b, arrayListOf(b), if (nah) a else null)
        }
        fun halt(h: Richtungsschlag) = h.danach.sumOf { it.bis - it.von }
        while (aus.isNotEmpty() && halt(aus.first()) < MIN_FLUG) aus.removeAt(0) // Ballwurf, Kappen: am Rand nicht glauben
        while (aus.isNotEmpty() && halt(aus.last()) < MIN_FLUG) aus.removeAt(aus.size - 1)
        return aus
    }

    /** Kurz vor dem Stück b, so früh, dass der Ball beim Spieler ist (ohne b: kurz nach a). */
    private fun schlagzeit(a: Flugstueck?, b: Flugstueck?, seite: Int): Double {
        val r = b ?: a!!
        val rand = b?.von ?: a!!.bis
        val x0 = if (b == null) rand else if (a != null) max(a.bis, rand - 1.2) else rand - 1.2
        val x1 = if (b == null) rand + 1.2 else rand
        val tiefe = min(spielerTiefe(rand, seite) ?: SCHLAGTIEFE, 13.0)
        val treffen = a != null && b != null && b.von - a.bis < 0.35
        var best = Double.POSITIVE_INFINITY
        var t = rand
        for (k in 0 until 80) {
            val x = x0 + (x1 - x0) * k / 79
            val y = max(0.0, tiefe - 1 - seite * r.ort(x, 1)) / 2.5
            val z = r.ort(x, 2)
            val tief = max(0.0, 0.2 - z) / 0.3; val hoch = max(0.0, z - 3) / 0.5
            var c = abs(x - rand) / 0.15 + y * y + tief * tief + hoch * hoch
            if (treffen) { // kurze Lücke: dort, wo sich beide Bahnen treffen
                val ya = a!!.ort(x, 1) - zentrum[1]; val yb = b!!.ort(x, 1) - zentrum[1]
                val d = kam.f * hypot2((a.ort(x, 0) - zentrum[0]) / ya - (b.ort(x, 0) - zentrum[0]) / yb,
                    (a.ort(x, 2) - zentrum[2]) / ya - (b.ort(x, 2) - zentrum[2]) / yb)
                val e = min(d / (25 * kam.f / 1280), 4.0)
                c += e * e
            }
            if (c < best) { best = c; t = x }
        }
        return t
    }

    // ------------------------------------------------ Zerlegung
    private fun teile(t: DoubleArray, u: DoubleArray, w: DoubleArray, g: Double, schnitte: List<Double>): List<IntArray> {
        val aus = ArrayList<IntArray>()
        val grenzen = arrayListOf(0)
        for (k in 0 until t.size - 1) if (t[k + 1] - t[k] > MAX_LUECKE || schnitte.any { t[k] < it && it <= t[k + 1] }) grenzen += k + 1
        grenzen += t.size
        for ((a, b) in grenzen.zipWithNext()) {
            val idx = arrayListOf(a) // bei hoher Bildrate genügt ein Teil der Punkte
            for (k in a + 1 until b) if (t[k] - t[idx.last()] >= 1 / RATE - 1e-6) idx += k
            if (idx.size < MIN_PUNKTE) continue
            fun nimm(x: DoubleArray) = DoubleArray(idx.size) { x[idx[it]] }
            for ((p, q) in zerlege(nimm(t), nimm(u), nimm(w), g)) aus += intArrayOf(idx[p], idx[q - 1] + 1)
        }
        return aus
    }

    /** Beste Zerlegung in Flugstücke [i, j) (dynamische Programmierung); schlechte Punkte bleiben außen vor. */
    private fun zerlege(t: DoubleArray, u: DoubleArray, w: DoubleArray, g: Double): List<IntArray> {
        val n = t.size
        val best = DoubleArray(n + 1) { if (it == 0) 0.0 else Double.POSITIVE_INFINITY }
        val vor = IntArray(n + 1) { -1 }
        for (j in 1..n) {
            best[j] = best[j - 1] + KOSTEN_AUS
            var aussichtslos = 0
            var i = j - MIN_PUNKTE
            while (i >= 0 && t[j - 1] - t[i] <= MAX_STUECK && aussichtslos <= 5) {
                val e = stueckfehler(t, u, w, i, j, g)
                if (e != null) {
                    var s = 0.0; var gekappt = 0.0
                    for (x in e) { s += x * x; gekappt += min(x, KAPPE) * min(x, KAPPE) }
                    val mittel = s / (j - i)
                    aussichtslos = if (mittel > 30) aussichtslos + 1 else 0
                    val c = best[i] + gekappt + KOSTEN_STUECK
                    if (mittel < 9 && c < best[j]) { best[j] = c; vor[j] = i }
                }
                i--
            }
        }
        val aus = ArrayList<IntArray>()
        var j = n
        while (j > 0) if (vor[j] >= 0) { aus += intArrayOf(vor[j], j); j = vor[j] } else j--
        return aus.reversed()
    }

    /** Fehler [Sigma] je Punkt für die beste freie Flugbahn, direkt gelöst (ohne Vorwissen, etwas ungenau). */
    private fun stueckfehler(t: DoubleArray, u: DoubleArray, w: DoubleArray, i: Int, j: Int, g: Double): DoubleArray? {
        val n = j - i
        var t0 = 0.0
        for (k in i until j) t0 += t[k]
        t0 /= n
        val k = DoubleArray(12).also { it[2] = -Flug.G }
        val gew = DoubleArray(n) { 1.0 }
        var e: DoubleArray? = null
        val z = DoubleArray(7)
        repeat(3) {
            val a = Array(7) { DoubleArray(7) }
            val b = DoubleArray(7)
            for (p in 0 until n) {
                val s = t[i + p] - t0; val s2 = s * s / 2; val s3 = s * s * s / 6
                for (c in 0..2 step 2) {
                    val r = if (c == 0) u[i + p] else w[i + p]
                    val m = gew[p]
                    z.fill(0.0)
                    z[c] = m; z[c + 3] = s * m; z[1] = -r * m; z[4] = -r * s * m
                    z[6] = (s2 * k[6 + c] + s3 * k[9 + c] - r * (s2 * k[7] + s3 * k[10])) * m
                    val y = -(s2 * k[c] + s3 * k[3 + c] - r * (s2 * k[1] + s3 * k[4])) * m
                    for (f in 0..6) { if (z[f] == 0.0) continue; for (h in f..6) a[f][h] += z[f] * z[h]; b[f] += z[f] * y }
                }
            }
            a[6][6] += 1 / (STREUUNG[6] * STREUUNG[6])
            for (f in 0..6) { for (h in 0 until f) a[f][h] = a[h][f] }
            for (f in 0..6) a[f][f] += 1e-10 * a[f][f] + 1e-12
            val x = loese(a, b) ?: return e
            x[6] = x[6].coerceIn(-0.6, 0.6)
            val neu = DoubleArray(n)
            for (p in 0 until n) {
                val s = t[i + p] - t0; val s2 = s * s / 2; val s3 = s * s * s / 6
                fun ort(c: Int) = x[c] + s * x[3 + c] + s2 * (k[c] + x[6] * k[6 + c]) + s3 * (k[3 + c] + x[6] * k[9 + c])
                val y = ort(1)
                if (!(y > 0.3)) return e
                neu[p] = g * hypot2(ort(0) / y - u[i + p], ort(2) / y - w[i + p])
                gew[p] = g / y
            }
            e = neu
            kurve(x[3], x[4], x[5], k)
        }
        return e
    }

    // ------------------------------------------------ Flugbahn mit Vorwissen
    private class Stand(val kosten: Double, val y: DoubleArray, val u: DoubleArray, val w: DoubleArray, val m: DoubleArray, val e: DoubleArray)

    /** Wahrscheinlichste Flugbahn in der angenommenen Richtung (zwei Startwerte: vorn und hinten). */
    private fun passe(t: DoubleArray, u: DoubleArray, w: DoubleArray, richtung: Int): Flugstueck? {
        var best: Flugstueck? = null
        for (y in if (richtung != 0) doubleArrayOf(-8.0, 8.0) else doubleArrayOf(-12.0, 12.0)) {
            val a = passe(t, u, w, richtung, y) ?: continue
            if (richtung != 0 && richtung * a.q[4] < 1.5) a.kosten += FALSCHE_RICHTUNG
            if (best == null || a.kosten < best.kosten) best = a
        }
        return best
    }

    private fun passe(t: DoubleArray, u: DoubleArray, w: DoubleArray, richtung: Int, y0: Double): Flugstueck? {
        val n = t.size
        val g = kam.f / rauschen
        val t0 = (t[0] + t[n - 1]) / 2
        val mu = DoubleArray(7) { VORWISSEN[it] - if (it < 3) zentrum[it] else 0.0 }
        mu[4] = richtung * TEMPO_Y
        val sd = STREUUNG.copyOf()
        if (richtung == 0) sd[4] = LANGSAM
        var q = mu.copyOf()
        val tiefe = y0 - zentrum[1]
        val ku = ausgleich(t, u, t0, 1); val kw = ausgleich(t, w, t0, 1)
        q[0] = ku[0] * tiefe; q[1] = tiefe; q[2] = kw[0] * tiefe
        q[3] = (ku[1] * tiefe + ku[0] * q[4]).coerceIn(-12.0, 12.0)
        q[5] = (kw[1] * tiefe + kw[0] * q[4]).coerceIn(-12.0, 12.0)
        val k = DoubleArray(12)

        fun rechne(q: DoubleArray): Stand? {
            kurve(q[3], q[4], q[5], k)
            val y = DoubleArray(n); val pu = DoubleArray(n); val pw = DoubleArray(n); val m = DoubleArray(3 * n); val e = DoubleArray(n)
            var c = 0.0
            val o = DoubleArray(3)
            for (i in 0 until n) {
                val s = t[i] - t0; val s2 = s * s / 2; val s3 = s * s * s / 6
                for (a in 0..2) {
                    m[3 * i + a] = s2 * k[6 + a] + s3 * k[9 + a]
                    o[a] = q[a] + s * q[3 + a] + s2 * k[a] + s3 * k[3 + a] + q[6] * m[3 * i + a]
                }
                if (!(o[0] + o[2]).isFinite() || !(o[1] >= 0.5)) return null
                y[i] = o[1]; pu[i] = o[0] / o[1]; pw[i] = o[2] / o[1]
                e[i] = g * hypot2(pu[i] - u[i], pw[i] - w[i])
                c += if (e[i] > 3) 6 * e[i] - 9 else e[i] * e[i]
            }
            for (a in 0..6) { val d = (q[a] - mu[a]) / sd[a]; c += d * d }
            return Stand(c, y, pu, pw, m, e)
        }

        var z = rechne(q) ?: return null
        var lam = 1e-3
        var norm = Array(7) { DoubleArray(7) }
        val r = DoubleArray(7)
        runden@ for (runde in 0 until 12) {
            norm = Array(7) { DoubleArray(7) }
            val grad = DoubleArray(7)
            for (i in 0 until n) {
                val s = t[i] - t0
                val b = g / z.y[i] * if (z.e[i] > 3) sqrt(3 / z.e[i]) else 1.0
                for (c in 0..2 step 2) {
                    val v = if (c == 0) z.u[i] else z.w[i]
                    r.fill(0.0)
                    r[c] = b; r[c + 3] = b * s; r[1] = -v * b; r[4] = -v * b * s
                    r[6] = b * (z.m[3 * i + c] - v * z.m[3 * i + 1])
                    val f = b * z.y[i] * (v - if (c == 0) u[i] else w[i])
                    for (a in 0..6) { if (r[a] == 0.0) continue; for (h in 0..6) norm[a][h] += r[a] * r[h]; grad[a] += r[a] * f }
                }
            }
            for (a in 0..6) { norm[a][a] += 1 / (sd[a] * sd[a]); grad[a] += (q[a] - mu[a]) / (sd[a] * sd[a]) }
            val alt = z.kosten
            var neu: Stand? = null
            var q2 = q
            for (versuch in 0 until 6) {
                val d = loese(Array(7) { a -> norm[a].copyOf().also { it[a] *= 1 + lam } }, grad.copyOf()) ?: break@runden
                q2 = DoubleArray(7) { q[it] - d[it] }
                neu = rechne(q2)?.takeIf { it.kosten < alt }
                if (neu != null) break
                lam *= 6
            }
            if (neu == null) break
            q = q2; z = neu
            lam = max(lam / 5, 1e-7)
            if (alt - z.kosten < 1e-3 * alt + 1e-3) break
        }
        fun spalte(c: Int) = loese(Array(7) { norm[it].copyOf() }, DoubleArray(7) { if (it == c) 1.0 else 0.0 }) ?: DoubleArray(7)
        val s1 = spalte(1); val s4 = spalte(4)
        return Flugstueck(t0, t[0], t[n - 1], n, richtung, q, zentrum, z.kosten, doubleArrayOf(s1[1], s4[1], s4[4]))
    }

    /** Folge der Richtungen mit den kleinsten Gesamtkosten (Viterbi). */
    private fun besteRichtungen(wahl: List<List<Flugstueck?>>): List<Flugstueck> {
        fun wechsel(a: Flugstueck?, b: Flugstueck?): Double {
            if (a == null || b == null) return 60.0
            if (a.richtung == 0 || b.richtung == 0) return if (a.richtung == b.richtung) 0.0 else 1.0
            val s = a.richtung
            val ya = a.ort(a.bis, 1); val yb = b.ort(b.von, 1)
            val va = a.varY(a.bis) + 4; val vb = b.varY(b.von) + 4
            if (s == b.richtung) { // weiter in dieselbe Richtung, darf nicht zurückspringen
                val d = max(0.0, s * (ya - yb) - 4)
                return min(d * d / (va + vb), KOSTEN_RUECK)
            }
            val v = 1 / (1 / va + 1 / vb) // Schlag: muss auf der Seite liegen, zu der der Ball flog
            val d = max(0.0, 4 - s * (ya / va + yb / vb) * v)
            return KOSTEN_SCHLAG + min(d * d / (4 + v), KOSTEN_RUECK)
        }

        var summe: DoubleArray? = null
        val zurueck = ArrayList<IntArray>()
        for ((i, o) in wahl.withIndex()) {
            val c = DoubleArray(3) { o[it]?.kosten ?: 1e3 }
            val tief = c.min()
            for (s in 0..2) c[s] = min(c[s] - tief, KOSTEN_MAX) + if (RICHTUNGEN[s] == 0) KOSTEN_LANGSAM else 0.0
            summe?.let { alt ->
                val her = IntArray(3)
                for (b in 0..2) {
                    val w = DoubleArray(3) { alt[it] + wechsel(wahl[i - 1][it], o[b]) }
                    her[b] = w.indices.minBy { w[it] }
                    c[b] += w[her[b]]
                }
                zurueck += her
            }
            summe = c
        }
        val weg = IntArray(wahl.size)
        weg[wahl.size - 1] = summe!!.indices.minBy { summe!![it] }
        for (i in wahl.size - 1 downTo 1) weg[i - 1] = zurueck[i - 1][weg[i]]
        return wahl.indices.mapNotNull { wahl[it][weg[it]] }
    }

    internal companion object {
        /** Beschleunigung (0-2) und ihre Änderung je Sekunde (3-5) ohne Spin, dazu beides je Einheit Spin (6-8, 9-11). */
        fun kurve(x: Double, y: Double, z: Double, aus: DoubleArray) {
            val f = min(1.0, 60 / max(sqrt(x * x + y * y + z * z), 1e-9))
            beschl(x * f, y * f, z * f, aus, 0)
            beschl(x * f + aus[0] * 0.05, y * f + aus[1] * 0.05, z * f + aus[2] * 0.05, aus, 3)
            for (i in intArrayOf(3, 4, 5, 9, 10, 11)) aus[i] = (aus[i] - aus[i - 3]) / 0.05
        }

        private fun beschl(x: Double, y: Double, z: Double, aus: DoubleArray, i: Int) {
            val s = sqrt(x * x + y * y + z * z)
            val h = max(hypot2(x, y), 1e-6)
            val k = Flug.K_LUFT * Flug.CD * s; val m = Flug.K_LUFT * s
            aus[i] = -k * x; aus[i + 1] = -k * y; aus[i + 2] = -Flug.G - k * z
            aus[i + 6] = m * x * z / h; aus[i + 7] = m * y * z / h; aus[i + 8] = -m * h
        }

        private val RICHTUNGEN = intArrayOf(1, -1, 0)
        private val VORWISSEN = doubleArrayOf(0.0, 0.0, 1.6, 0.0, 0.0, 0.0, 0.0)
        private val STREUUNG = doubleArrayOf(3.5, 9.0, 1.5, 4.0, 7.0, 5.0, 0.15)
        private const val TEMPO_Y = 14.0
        private const val LANGSAM = 3.0
        private const val RAUSCHEN_PX = 1.0
        private const val RATE = 32.0
        private const val MAX_LUECKE = 0.3
        private const val MAX_STUECK = 2.4
        private const val MIN_PUNKTE = 5
        private const val KOSTEN_STUECK = 22.0
        private const val KOSTEN_AUS = 11.0
        private const val KAPPE = 4.0
        private const val KOSTEN_SCHLAG = 3.0
        private const val KOSTEN_LANGSAM = 3.0
        private const val KOSTEN_MAX = 30.0
        private const val KOSTEN_RUECK = 9.0
        private const val FALSCHE_RICHTUNG = 15.0
        private const val SCHLAGTIEFE = 11.0
        private const val NEUER_PUNKT = 3.5 // s; danach darf derselbe Spieler wieder schlagen (nächster Aufschlag)
        private const val MIN_FLUGZEIT = 0.7 // s; schneller kommt kein Ball von Spieler zu Spieler
        private const val MIN_FLUG = 0.3
    }
}
