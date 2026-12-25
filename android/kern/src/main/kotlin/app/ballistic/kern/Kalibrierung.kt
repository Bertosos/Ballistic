package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/** Helligkeitsbild, ein Byte je Pixel. */
class Graubild(val w: Int, val h: Int, private val d: ByteArray) {
    fun an(u: Double, v: Double): Double {
        val a = u.coerceIn(0.0, w - 1.001); val b = v.coerceIn(0.0, h - 1.001)
        val x = a.toInt(); val y = b.toInt()
        val fx = a - x; val fy = b - y
        val i = y * w + x
        fun p(k: Int) = STRECKUNG[d[k].toInt() and 255]
        return (p(i) * (1 - fx) + p(i + 1) * fx) * (1 - fy) + (p(i + w) * (1 - fx) + p(i + w + 1) * fx) * fy
    }

    private companion object {
        val STRECKUNG = DoubleArray(256) { ((it - 16) * 255 / 219).coerceIn(0, 255).toDouble() }
    }
}

/** Kamera und Objektiv aus dem Standbild und mindestens 5 groben Linienkreuzungen (Port von autocalib.py). */
class Kalibrierung(
    val kamera: Kamera, val linse: Linse, val fehlerPx: Double, val punkte: Int, val deckung: Double,
    /** Nur aus den getippten Punkten, ohne Abgleich mit den Linien: ungenauer. */ val vonHand: Boolean = false,
) {
    /** false: Die Linien liegen vermutlich neben dem echten Platz; [fehlerPx] zählt nur nahe Punkte und verrät das nicht. */
    val passt get() = deckung >= MIN_DECKUNG

    /** Anteil der sichtbaren Platzlinien, unter denen in diesem Bild eine helle Linie liegt. */
    fun deckungIn(g: Graubild, kam: Kamera = kamera) = deckung(g, kam, linse)

    /** Liegen die Linien auch in diesem Bild richtig, wenn sich die Kamera um w gedreht hat? 15 Pixel daneben sind es höchstens 0,35, am fremden Platz 0,16. */
    fun passtIn(b: YuvBild, w: DoubleArray) = deckungIn(b.grau(), kamera.gedreht(w)) >= max(0.4, 0.6 * deckung)

    companion object {
        /** Anteil der sichtbaren Linienstücke mit heller Linie darunter: richtig 0,61-0,94, falsch höchstens 0,44. */
        const val MIN_DECKUNG = 0.55

        /** Linienmitten; die ITF-Maße gelten für die Außenkanten. */
        val LINIENMITTEN: List<DoubleArray> = buildList {
            val h = 0.025
            val d = Platz.DOPPEL - h; val s = Platz.EINZEL - h; val l = Platz.HALBE_LAENGE - h; val a = Platz.AUFSCHLAGLINIE - h
            for (sg in listOf(-1, 1)) {
                add(doubleArrayOf(-d, sg * l, d, sg * l))
                add(doubleArrayOf(-s, sg * a, s, sg * a))
                add(doubleArrayOf(0.0, 0.0, 0.0, sg * a))
                for (sx in listOf(-1, 1)) {
                    add(doubleArrayOf(sx * s, 0.0, sx * s, sg * l))
                    add(doubleArrayOf(sx * d, 0.0, sx * d, sg * l))
                }
            }
        }

        /** Punkte auf der hellen Linie nahe der vorhergesagten Lage (Originalpixel) und Anzahl der Suchstellen. */
        private fun linienpunkte(g: Graubild, kam: Kamera, linse: Linse, seg: DoubleArray, band: Int): Pair<List<DoubleArray>, Int> {
            val uv = ArrayList<DoubleArray>()
            for (i in 0 until 400) {
                val s = 0.02 + 0.96 * i / 399
                val x = seg[0] + s * (seg[2] - seg[0]); val y = seg[1] + s * (seg[3] - seg[1])
                if (kam.tiefe(x, y, 0.0) <= 0.5) continue
                val ideal = kam.projiziere(x, y)
                val p = linse.verzerre(ideal[0], ideal[1])
                // Weit außerhalb des Bilds ist das Objektivmodell nicht umkehrbar und liefert beliebige Punkte
                val r = linse.entzerre(p[0], p[1])
                if (hypot2(r[0] - ideal[0], r[1] - ideal[1]) < 1) uv += p
            }
            if (uv.size < 5) return Pair(emptyList(), 0)
            val bogen = DoubleArray(uv.size)
            for (i in 1 until uv.size) bogen[i] = bogen[i - 1] + hypot2(uv[i][0] - uv[i - 1][0], uv[i][1] - uv[i - 1][1])
            val p = ArrayList<DoubleArray>()
            var q = 0.0
            var j = 0
            while (q < bogen.last()) {
                while (bogen[j + 1] < q) j++
                val f = if (bogen[j + 1] > bogen[j]) (q - bogen[j]) / (bogen[j + 1] - bogen[j]) else 0.0
                p += DoubleArray(2) { uv[j][it] + f * (uv[j + 1][it] - uv[j][it]) }
                q += 12.0
            }
            if (p.size < 3) return Pair(emptyList(), 0)
            val rand = band + 6
            val n = 4 * band + 21
            val prof = DoubleArray(n)
            val aus = ArrayList<DoubleArray>()
            var stellen = 0
            for (i in p.indices) {
                val (u, v) = p[i]
                if (!(u > rand && u < g.w - rand && v > rand && v < g.h - rand)) continue
                stellen++
                val a = p[max(0, i - 1)]; val b = p[min(p.size - 1, i + 1)]
                val l = hypot2(b[0] - a[0], b[1] - a[1])
                val nu = -(b[1] - a[1]) / l; val nv = (b[0] - a[0]) / l
                fun weg(k: Int) = -band - 5 + 0.5 * k
                for (k in 0 until n) prof[k] = g.an(u + weg(k) * nu, v + weg(k) * nv)
                // Linie muss heller sein als beide Seiten im Abstand von 5 px (Kanten zählen nicht)
                var c = 10
                var best = Double.NEGATIVE_INFINITY
                for (k in 10 until n - 10) {
                    val x = prof[k] - max(prof[k - 10], prof[k + 10])
                    if (x > best) { best = x; c = k }
                }
                if (best < 10) continue
                val lo = max(0, c - 6); val hi = min(n, c + 7)
                val basis = max(prof[lo], prof[hi - 1])
                var sw = 0.0
                var s = 0.0
                for (k in lo until hi) { val w = max(0.0, prof[k] - basis); sw += w; s += w * weg(k) }
                if (sw > 0) aus += doubleArrayOf(u + s / sw * nu, v + s / sw * nv)
            }
            return Pair(aus, stellen)
        }

        private fun deckung(g: Graubild, k: Kamera, l: Linse): Double {
            var gut = 0; var stellen = 0
            for (s in LINIENMITTEN) {
                val (p, zahl) = linienpunkte(g, k, l, s, 4)
                stellen += zahl
                if (p.isEmpty()) continue
                val a = k.projiziere(s[0], s[1]); val b = k.projiziere(s[2], s[3])
                val n = hypot2(b[0] - a[0], b[1] - a[1])
                gut += p.count { val e = l.entzerre(it[0], it[1]); abs((e[1] - a[1]) * (b[0] - a[0]) - (e[0] - a[0]) * (b[1] - a[1])) / n < 1.5 }
            }
            return gut / max(1, stellen).toDouble()
        }

        /** Kamera allein aus den getippten Punkten, wenn sich die Linien nicht automatisch finden lassen. */
        fun ausPunkten(g: Graubild, grob: Map<String, DoubleArray>) = ausLinien(g, grob, nurPunkte = true)

        fun ausLinien(g: Graubild, grob: Map<String, DoubleArray>, nurPunkte: Boolean = false): Kalibrierung {
            val namen = grob.keys.filter { it in Platz.PUNKTE }
            require(namen.size >= 5) { "mindestens 5 Linienkreuzungen nötig" }
            val xy = namen.map { Platz.PUNKTE.getValue(it) }
            val uv = namen.map { grob.getValue(it) }
            val k0 = Kamera.ausHomographie(homographie(xy, uv), g.w, g.h)
                ?: Kamera.blickAuf(doubleArrayOf(0.0, -Platz.HALBE_LAENGE - 7, 3.0), DoubleArray(3), 75.0, g.w, g.h)
            val c0 = k0.zentrum

            fun kamera(x: DoubleArray): Kamera {
                val r = M3.mal(Drehung.matrix(doubleArrayOf(x[1], x[2], x[3])), k0.r)
                return Kamera(k0.f * exp(x[0]), r, Kamera.verschiebung(r, DoubleArray(3) { c0[it] + x[4 + it] }), g.w, g.h)
            }
            fun linse(x: DoubleArray) = Linse(x[7], x[8], g.w, g.h)

            var x = levenbergMarquardt(DoubleArray(7), 60) { q ->
                val k = kamera(q)
                val r = DoubleArray(2 * xy.size + 3)
                for (i in xy.indices) {
                    k.projiziere(xy[i][0], xy[i][1], 0.0, r, 2 * i)
                    r[2 * i] -= uv[i][0]; r[2 * i + 1] -= uv[i][1]
                }
                for (i in 0..2) r[2 * xy.size + i] = q[4 + i] * 0.01
                r
            }.copyOf(9)

            if (nurPunkte) {
                val k = kamera(x); val l = linse(x)
                val quadrat = xy.indices.sumOf { i -> k.projiziere(xy[i][0], xy[i][1]).let { p -> (p[0] - uv[i][0]) * (p[0] - uv[i][0]) + (p[1] - uv[i][1]) * (p[1] - uv[i][1]) } }
                return Kalibrierung(k, l, sqrt(quadrat / xy.size), 0, deckung(g, k, l), vonHand = true)
            }

            var gefunden: List<Pair<DoubleArray, List<DoubleArray>>> = emptyList()
            /** Abstand jedes gefundenen Punkts zu seiner angepassten Linie. */
            fun abstaende(q: DoubleArray): List<DoubleArray> {
                val k = kamera(q); val l = linse(q)
                return gefunden.map { (s, p) ->
                    val a = k.projiziere(s[0], s[1]); val b = k.projiziere(s[2], s[3])
                    val n = hypot2(b[0] - a[0], b[1] - a[1])
                    val tu = (b[0] - a[0]) / n; val tv = (b[1] - a[1]) / n
                    DoubleArray(p.size) { i -> val e = l.entzerre(p[i][0], p[i][1]); (e[1] - a[1]) * tu - (e[0] - a[0]) * tv }
                }
            }
            var stellen = 0
            for (band in intArrayOf(10, 6, 4, 4, 4)) {
                val k = kamera(x); val l = linse(x)
                val alle = LINIENMITTEN.map { it to linienpunkte(g, k, l, it, band) }
                stellen = alle.sumOf { it.second.second }
                gefunden = alle.map { it.first to it.second.first }.filter { it.second.size >= 4 }
                require(gefunden.size >= 5) { "zu wenige Platzlinien gefunden – bitte die Punkte genauer setzen" }
                val stufe = max(1.0, band / 4.0)
                val anzahl = gefunden.sumOf { it.second.size }
                x = levenbergMarquardt(x, 60) { q ->
                    val r = DoubleArray(anzahl + 2)
                    var i = 0
                    for (d in abstaende(q)) {
                        val w = stufe / sqrt(d.size.toDouble()) // jede Linie zählt gleich viel
                        for (e in d) r[i++] = sign(e) * w * sqrt(ln(1 + (e / stufe) * (e / stufe))) // Ausreißer dämpfen
                    }
                    r[i] = q[7] * 0.05; r[i + 1] = q[8] * 0.05
                    r
                }
            }
            val gut = abstaende(x).flatMap { it.asList() }.filter { abs(it) < 3 }
            val deckung = gut.count { abs(it) < 1.5 } / max(1, stellen).toDouble()
            return Kalibrierung(kamera(x), linse(x), sqrt(gut.sumOf { it * it } / gut.size), gut.size, deckung)
        }
    }
}
