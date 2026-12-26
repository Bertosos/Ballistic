package app.ballistic.kern

import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * Bewegte Kamera ausgleichen (Port von camera_motion.py). Rutscht oder kippt das Handy in der Halterung, dreht es sich
 * fast nur. Eine reine Drehung verschiebt jeden Bildpunkt unabhängig von seiner Entfernung, deshalb lässt sich die Ballspur
 * exakt in die kalibrierte Stellung zurückrechnen. Wird das Handy versetzt, stimmt das nicht; das zeigt die Kontrolle
 * der Platzlinien ([Linienkontrolle]).
 */

/** Drehvektoren (rad): Blickrichtung im Bezugsbild -> Blickrichtung im anderen Bild. */
object Drehung {
    fun matrix(w: DoubleArray): DoubleArray {
        val th = sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2])
        val e = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        if (th < 1e-12) return e
        val x = w[0] / th; val y = w[1] / th; val z = w[2] / th
        val k = doubleArrayOf(0.0, -z, y, z, 0.0, -x, -y, x, 0.0)
        val kk = M3.mal(k, k)
        return DoubleArray(9) { e[it] + sin(th) * k[it] + (1 - cos(th)) * kk[it] }
    }

    fun vektor(r: DoubleArray): DoubleArray {
        val a = doubleArrayOf((r[7] - r[5]) / 2, (r[2] - r[6]) / 2, (r[3] - r[1]) / 2)
        val s = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        if (s < 1e-9) return a
        val f = atan2(s, (r[0] + r[4] + r[8] - 1) / 2) / s
        return DoubleArray(3) { a[it] * f }
    }

    /** Von Bild a nach Bild b, wenn beide zum selben Bezugsbild bekannt sind. */
    fun relativ(a: DoubleArray, b: DoubleArray): DoubleArray {
        val m = matrix(a)
        return vektor(M3.mal(matrix(b), doubleArrayOf(m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8])))
    }

    /** Entzerrter Bildpunkt des Bezugsbilds -> andere Stellung (Matrix r); rückwärts mit der Matrix von -w. */
    fun punkt(u: Double, v: Double, r: DoubleArray, f: Double, breite: Int, hoehe: Int): DoubleArray {
        val x = (u - breite / 2.0) / f; val y = (v - hoehe / 2.0) / f
        val z = r[6] * x + r[7] * y + r[8]
        return doubleArrayOf(breite / 2.0 + f * (r[0] * x + r[1] * y + r[2]) / z, hoehe / 2.0 + f * (r[3] * x + r[4] * y + r[5]) / z)
    }

    fun minus(w: DoubleArray) = DoubleArray(3) { -w[it] }

    /** Größte Verschiebung eines Bildpunkts (Ecken und Mitte). */
    fun weite(w: DoubleArray, f: Double, breite: Int, hoehe: Int): Double {
        val r = matrix(w)
        val b = breite.toDouble(); val h = hoehe.toDouble()
        return listOf(0.0 to 0.0, b to 0.0, 0.0 to h, b to h, b / 2 to h / 2).maxOf { (u, v) ->
            val p = punkt(u, v, r, f, breite, hoehe)
            hypot2(p[0] - u, p[1] - v)
        }
    }

    /** Bild in die Bezugsstellung drehen (w: Bezug -> dieses Bild), bilinear, Rand wiederholt. */
    fun zurueck(b: YuvBild, w: DoubleArray, f: Double): YuvBild {
        val aus = YuvBild(b.w, b.h)
        val r = matrix(w)
        ebene(b.y, aus.y, b.w, b.h, r, f)
        ebene(b.u, aus.u, b.w / 2, b.h / 2, r, f / 2)
        ebene(b.v, aus.v, b.w / 2, b.h / 2, r, f / 2)
        return aus
    }

    private fun ebene(q: ByteArray, z: ByteArray, w: Int, h: Int, r: DoubleArray, f: Double) {
        val cx = w / 2.0; val cy = h / 2.0
        for (j in 0 until h) {
            val y = (j - cy) / f
            for (i in 0 until w) {
                val x = (i - cx) / f
                val t = r[6] * x + r[7] * y + r[8]
                val u = (f * (r[0] * x + r[1] * y + r[2]) / t + cx).coerceIn(0.0, w - 1.001)
                val v = (f * (r[3] * x + r[4] * y + r[5]) / t + cy).coerceIn(0.0, h - 1.001)
                val a = u.toInt(); val b = v.toInt()
                val p = u - a; val s = v - b
                val k = b * w + a
                z[j * w + i] = rundeGanz(((q[k].toInt() and 255) * (1 - p) + (q[k + 1].toInt() and 255) * p) * (1 - s) +
                    ((q[k + w].toInt() and 255) * (1 - p) + (q[k + w + 1].toInt() and 255) * p) * s).toByte()
            }
        }
    }
}

/** Verkleinertes Helligkeitsbild ohne großflächige Helligkeit (Belichtungsautomatik, Wolken) samt Steigungen. */
internal class Stufe(val q: Int, val w: Int, val h: Int, val d: FloatArray) {
    /** Steigungen; nur an wenigen Stellen gebraucht, deshalb nicht für das ganze Bild vorab. */
    fun gx(x: Int, o: Int) = if (x == 0) d[o + 1] - d[o] else if (x == w - 1) d[o] - d[o - 1] else (d[o + 1] - d[o - 1]) / 2f
    fun gy(y: Int, o: Int) = if (y == 0) d[o + w] - d[o] else if (y == h - 1) d[o] - d[o - w] else (d[o + w] - d[o - w]) / 2f

    /** Felder zum Wiederverwenden. Sie jedes Mal neu anzulegen kostet fast so viel wie das Rechnen. Nur für einen Thread. */
    class Speicher {
        private val felder = HashMap<Int, FloatArray>()
        fun feld(nummer: Int, n: Int) = felder[nummer]?.takeIf { it.size == n } ?: FloatArray(n).also { felder[nummer] = it }
    }

    companion object {
        /** Die drei Verkleinerungen, grob nach fein. Mit speicher gelten sie nur bis zum nächsten Aufruf. */
        fun alle(b: YuvBild, speicher: Speicher = Speicher()): List<Stufe> {
            val fein = LISTE.last()
            var w = b.w / fein; var h = b.h / fein
            var m = speicher.feld(3 * fein, w * h)
            val s = 255f / 219 / (fein * fein)
            val summe = IntArray(w)
            if (Nativ.an && fein == 4 && b.w <= Nativ.BREIT) Nativ.verkleinere(b.y, b.w, s, m, w, h)
            else for (y in 0 until h) {
                summe.fill(0)
                for (j in y * fein until (y + 1) * fein) {
                    var o = j * b.w
                    for (x in 0 until w) { var g = 0; for (i in 0 until fein) g += b.y[o++].toInt() and 255; summe[x] += g }
                }
                for (x in 0 until w) m[y * w + x] = summe[x] * s
            }
            val aus = ArrayList<Stufe>()
            var q = fein
            while (true) {
                aus.add(0, Stufe(q, w, h, ohneMittel(m, w, h, speicher.feld(3 * q + 1, w * h), speicher.feld(3 * q + 2, w * h))))
                if (q == LISTE.first()) return aus
                val w2 = w / 2; val h2 = h / 2
                val alt = m; val wa = w
                m = speicher.feld(6 * q, w2 * h2)
                for (y in 0 until h2) for (x in 0 until w2) { val o = 2 * (y * wa + x); m[y * w2 + x] = (alt[o] + alt[o + 1] + alt[o + wa] + alt[o + wa + 1]) / 4 }
                w = w2; h = h2; q *= 2
            }
        }

        /** Mittel über 13 x 13 Felder abziehen, am Rand wiederholt. z: Zwischenspeicher */
        private fun ohneMittel(a: FloatArray, w: Int, h: Int, z: FloatArray, aus: FloatArray): FloatArray {
            val r = 6
            if (Nativ.an && w <= Nativ.BREIT) return aus.also { Nativ.ohneMittel(a, z, it, w, h) }
            for (y in 0 until h) {
                var s = 0f
                for (k in -r..r) s += a[y * w + k.coerceIn(0, w - 1)]
                for (x in 0 until w) {
                    z[y * w + x] = s
                    s += a[y * w + min(x + r + 1, w - 1)] - a[y * w + max(x - r, 0)]
                }
            }
            val s = FloatArray(w) // je Spalte; zeilenweise, weil das den Speicher schont
            for (k in -r..r) { val o = k.coerceIn(0, h - 1) * w; for (x in 0 until w) s[x] += z[o + x] }
            for (y in 0 until h) {
                val o = y * w; val unten = min(y + r + 1, h - 1) * w; val oben = max(y - r, 0) * w
                for (x in 0 until w) { aus[o + x] = a[o + x] - s[x] / ((2 * r + 1) * (2 * r + 1)); s[x] += z[unten + x] - z[oben + x] }
            }
            return aus
        }

        val LISTE = intArrayOf(16, 8, 4)
    }
}

/** Bezugsbild; [finde] sagt, wie weit ein anderes Bild dagegen gedreht ist. */
class Bezugsbild(b: YuvBild, val f: Double, private val linse: Linse? = null) {
    val w = b.w
    val h = b.h

    /** linien: Das Bild ist sich nicht ähnlich genug, aber die Platzlinien liegen in dieser Stellung richtig. */
    class Fund(val w: DoubleArray, val aehnlich: Double, private val linien: Boolean = false) { val gefunden get() = aehnlich >= GEFUNDEN || linien }

    /** Kräftige Bildstellen, gleichmäßig verteilt: Helligkeit und Blickrichtung. */
    internal class Punkte(val wert: FloatArray, val x: DoubleArray, val y: DoubleArray)
    private val punkte = Stufe.alle(b).map(::waehle)
    internal val feinste get() = punkte.last()

    /** Blickrichtung (x, y, 1) -> Pixel im Videobild. */
    internal fun pixel(x: Double, y: Double): DoubleArray {
        val u = f * x + w / 2.0; val v = f * y + h / 2.0
        return linse?.verzerre(u, v, 6) ?: doubleArrayOf(u, v)
    }

    private fun waehle(s: Stufe): Punkte {
        val wert = ArrayList<Float>(); val x = ArrayList<Double>(); val y = ArrayList<Double>()
        for (r in 0 until ZEILEN) for (c in 0 until SPALTEN) {
            val y0 = r * s.h / ZEILEN; val y1 = (r + 1) * s.h / ZEILEN
            val x0 = c * s.w / SPALTEN; val x1 = (c + 1) * s.w / SPALTEN
            val k = ArrayList<Pair<Float, Int>>()
            for (j in max(2, y0) until min(s.h - 2, y1)) for (i in max(2, x0) until min(s.w - 2, x1)) {
                val o = j * s.w + i
                val gx = s.gx(i, o); val gy = s.gy(j, o)
                val m = sqrt(gx * gx + gy * gy)
                if (m > 0.7f) k += m to o
            }
            k.sortByDescending { it.first }
            for ((_, o) in k.take(JE_FELD)) {
                var u = (o % s.w + 0.5) * s.q; var v = (o / s.w + 0.5) * s.q
                linse?.entzerre(u, v)?.let { u = it[0]; v = it[1] }
                wert += s.d[o]; x += (u - w / 2.0) / f; y += (v - h / 2.0) / f
            }
        }
        return Punkte(wert.toFloatArray(), x.toDoubleArray(), y.toDoubleArray())
    }

    /** Beste Drehung auf einem groben Raster (160 Pixel, rund 6 Grad Rollen), für Rucke. */
    private fun grob(s: Stufe): DoubleArray {
        val p = punkte[0]
        val n = p.wert.size
        val m = p.wert.average()
        val v = DoubleArray(n) { p.wert[it] - m }
        val vv = v.sumOf { it * it }
        var best = -2.0
        var aus = DoubleArray(3)
        val xr = DoubleArray(n); val yr = DoubleArray(n)
        for (k in -8..8) {
            val c = cos(k * 0.0125); val t = sin(k * 0.0125)
            for (i in 0 until n) {
                xr[i] = (c * p.x[i] - t * p.y[i]) * f + w / 2.0
                yr[i] = (t * p.x[i] + c * p.y[i]) * f + h / 2.0
            }
            for (a in -10..10) for (b in -10..10) {
                var iv = 0.0; var ii = 0.0
                for (i in 0 until n) {
                    val px = floor((xr[i] + a * 16) / s.q).toInt(); val py = floor((yr[i] + b * 16) / s.q).toInt()
                    if (px < 0 || py < 0 || px >= s.w || py >= s.h) continue
                    val g = s.d[py * s.w + px]
                    iv += g * v[i]; ii += g * g
                }
                val gut = iv / sqrt(ii * vv + 1e-9)
                if (gut > best) { best = gut; aus = doubleArrayOf(-b * 16 / f, a * 16 / f, k * 0.0125) }
            }
        }
        return aus
    }

    /** Ab dem Startwert verfeinern; Spieler und Einblendungen werden abgewertet. */
    private fun fein(stufen: List<Stufe>, start: DoubleArray, ab: Int): Fund {
        var r = Drehung.matrix(start)
        var aehnlich = 0.0
        val aus = FloatArray(3)
        for (k in ab until stufen.size) {
            val s = stufen[k]; val p = punkte[k]
            val n = p.wert.size
            if (n < 30) return Fund(Drehung.vektor(r), 0.0)
            if (Nativ.an && n <= Nativ.PUNKTE) {
                val masse = doubleArrayOf(s.q.toDouble(), f, w.toDouble(), h.toDouble(), linse?.k1 ?: 0.0, linse?.k2 ?: 0.0, if (linse == null) 0.0 else 1.0)
                val g = DoubleArray(12)
                for (runde in 0 until 12) {
                    if (Nativ.passe(p.wert, p.x, p.y, n, s.d, s.w, s.h, masse, r, true, g) < 30) return Fund(Drehung.vektor(r), 0.0)
                    val d = loese(Array(3) { c -> DoubleArray(3) { g[3 * c + it] + if (it == c) 1e-3 else 0.0 } }, g.copyOfRange(9, 12)) ?: break
                    r = M3.mal(Drehung.matrix(d), r)
                    if (sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]) * f < 0.02) break
                }
                if (Nativ.passe(p.wert, p.x, p.y, n, s.d, s.w, s.h, masse, r, false, g) < 30) return Fund(Drehung.vektor(r), 0.0)
                aehnlich = g[0]
                continue
            }
            val fq = f / s.q
            val i0 = FloatArray(n); val ix = FloatArray(n); val iy = FloatArray(n)
            val px = DoubleArray(n); val py = DoubleArray(n); val da = BooleanArray(n)
            fun taste(): Int {
                var zahl = 0
                for (i in 0 until n) {
                    val z = r[6] * p.x[i] + r[7] * p.y[i] + r[8]
                    px[i] = (r[0] * p.x[i] + r[1] * p.y[i] + r[2]) / z
                    py[i] = (r[3] * p.x[i] + r[4] * p.y[i] + r[5]) / z
                    var u = f * px[i] + w / 2.0; var v = f * py[i] + h / 2.0
                    linse?.verzerre(u, v, 6)?.let { u = it[0]; v = it[1] }
                    da[i] = werte(s, u / s.q - 0.5, v / s.q - 0.5, aus)
                    if (da[i]) { i0[i] = aus[0]; ix[i] = aus[1]; iy[i] = aus[2]; zahl++ }
                }
                return zahl
            }
            for (runde in 0 until 12) {
                val zahl = taste()
                if (zahl < 30) return Fund(Drehung.vektor(r), 0.0)
                val betrag = DoubleArray(zahl)
                var q = 0
                for (i in 0 until n) if (da[i]) betrag[q++] = abs(i0[i] - p.wert[i]).toDouble()
                val stufe = 1.5 * (1.4826 * median(betrag) + 1.0)
                val a = Array(3) { DoubleArray(3) }
                val b = DoubleArray(3)
                val j = DoubleArray(3)
                for (i in 0 until n) if (da[i]) {
                    val e = (i0[i] - p.wert[i]).toDouble()
                    val g = 1 + (e / stufe) * (e / stufe)
                    val gew = 1 / (g * g)
                    val x = px[i]; val y = py[i]
                    j[0] = -ix[i] * fq * x * y - iy[i] * fq * (1 + y * y)
                    j[1] = ix[i] * fq * (1 + x * x) + iy[i] * fq * x * y
                    j[2] = -ix[i] * fq * y + iy[i] * fq * x
                    for (c in 0..2) { for (d in 0..2) a[c][d] += gew * j[c] * j[d]; b[c] -= gew * j[c] * e }
                }
                for (c in 0..2) a[c][c] += 1e-3
                val d = loese(a, b) ?: break
                r = M3.mal(Drehung.matrix(d), r)
                if (sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]) * f < 0.02) break
            }
            val zahl = taste()
            if (zahl < 30) return Fund(Drehung.vektor(r), 0.0)
            var ma = 0.0; var mb = 0.0
            for (i in 0 until n) if (da[i]) { ma += p.wert[i]; mb += i0[i] }
            ma /= zahl; mb /= zahl
            var ab2 = 0.0; var aa = 0.0; var bb = 0.0
            for (i in 0 until n) if (da[i]) { val x = p.wert[i] - ma; val y = i0[i] - mb; ab2 += x * y; aa += x * x; bb += y * y }
            aehnlich = ab2 / sqrt(aa * bb + 1e-9)
        }
        return Fund(Drehung.vektor(r), aehnlich)
    }

    /** Helligkeit und Steigungen an einer Stelle; false außerhalb des Bilds. */
    private fun werte(s: Stufe, u: Double, v: Double, aus: FloatArray): Boolean {
        if (!(u >= 0 && v >= 0 && u < s.w - 1 && v < s.h - 1)) return false
        val x = u.toInt(); val y = v.toInt()
        val p = (u - x).toFloat(); val q = (v - y).toFloat()
        val o = y * s.w + x
        val d = s.d; val u2 = o + s.w
        aus[0] = (d[o] * (1 - p) + d[o + 1] * p) * (1 - q) + (d[u2] * (1 - p) + d[u2 + 1] * p) * q
        aus[1] = (s.gx(x, o) * (1 - p) + s.gx(x + 1, o + 1) * p) * (1 - q) + (s.gx(x, u2) * (1 - p) + s.gx(x + 1, u2 + 1) * p) * q
        aus[2] = (s.gy(y, o) * (1 - p) + s.gy(y, o + 1) * p) * (1 - q) + (s.gy(y + 1, u2) * (1 - p) + s.gy(y + 1, u2 + 1) * p) * q
        return true
    }

    /** Erst nahe [start] suchen (genau, aber nur für kleine Bewegungen), sonst überall. */
    fun finde(b: YuvBild, start: DoubleArray = DoubleArray(3), ab: Int = 0, ueberall: Boolean = true) = finde(b, start, ab, ueberall, Stufe.Speicher())

    /** linien: Liegen in dieser Stellung die Platzlinien richtig? Wird nur gefragt, wenn der Vergleich der Bilder zweifelt. */
    internal fun finde(b: YuvBild, start: DoubleArray, ab: Int, ueberall: Boolean, speicher: Stufe.Speicher, linien: ((DoubleArray) -> Boolean)? = null): Fund {
        val s = Stufe.alle(b, speicher)
        fun pruefe(x: Fund) = if (!x.gefunden && x.aehnlich >= ZWEIFEL && linien?.invoke(x.w) == true) Fund(x.w, x.aehnlich, true) else x
        val nah = pruefe(fein(s, start, ab))
        if (nah.gefunden || !ueberall) return nah
        val weit = pruefe(fein(s, grob(s[0]), 0))
        return if (weit.gefunden || weit.aehnlich > nah.aehnlich) weit else nah
    }

    companion object {
        /** Ähnlichkeit der Vergleichspunkte: richtig ausgerichtet 0,55-0,95, falsch höchstens 0,36. */
        const val GEFUNDEN = 0.45
        /** Darunter ist es ein anderer Platz (höchstens 0,16). In anderem Licht hat derselbe Platz 0,39 bis 0,50. */
        const val ZWEIFEL = 0.25
        private const val SPALTEN = 24
        private const val ZEILEN = 14
        private const val JE_FELD = 6
    }
}

/** Leerer Platz aus verteilten Bildern, auch wenn sich die Kamera zwischendurch bewegt hat. */
class Standbild private constructor(val bild: YuvBild, /** Verschiebung je Eingabebild in Pixeln, NaN: passt nicht dazu */ val verschiebung: DoubleArray) {
    companion object {
        private const val BILDWINKEL = 74.0 // Grad; Hauptkamera des S23, solange noch nicht kalibriert ist
        private const val NAH = 12.0
        private const val MINDESTENS = 11

        /** Auf alle Prozessorkerne verteilt. */
        private fun jedes(n: Int, tu: (Int) -> Unit) = IntStream.range(0, n).parallel().forEach(tu)

        /**
         * Median je Pixel. Ohne Ausgleich verschmieren schon wenige Pixel Bewegung die dünnen Linien, und die
         * Kalibrierung findet sie nicht mehr. [bilder] wird dabei verändert, damit der Speicher reicht.
         */
        fun aus(bilder: MutableList<YuvBild>): Standbild {
            val n = bilder.size
            val w = bilder[0].w; val h = bilder[0].h
            val f = w / 2.0 / tan(Math.toRadians(BILDWINKEL / 2))
            var funde: List<Bezugsbild.Fund> = emptyList()
            for (k in intArrayOf(n / 2, n / 4, 3 * n / 4)) {
                val bezug = Bezugsbild(bilder[k], f)
                val neu = arrayOfNulls<Bezugsbild.Fund>(n).also { z -> jedes(n) { z[it] = bezug.finde(bilder[it]) } }.map { it!! }
                if (funde.isEmpty() || neu.count { it.gefunden } > funde.count { it.gefunden }) funde = neu
                if (funde.count { it.gefunden } >= 0.6 * n) break
            }
            val da = funde.indices.filter { funde[it].gefunden }
            if (da.size < min(MINDESTENS, n)) return Standbild(YuvBild.median(bilder), DoubleArray(n) { Double.NaN })
            val mitte = DoubleArray(3) { c -> median(DoubleArray(da.size) { funde[da[it]].w[c] }) }
            val j = da.minByOrNull { i -> (0..2).sumOf { c -> (funde[i].w[c] - mitte[c]) * (funde[i].w[c] - mitte[c]) } }!!
            val rel = funde.map { Drehung.relativ(funde[j].w, it.w) }
            val weg = DoubleArray(n) { if (funde[it].gefunden) Drehung.weite(rel[it], f, w, h) else Double.NaN }
            val nimm = da.sortedBy { weg[it] }.filterIndexed { k, i -> weg[i] <= NAH || k < MINDESTENS }
            if (nimm.maxOf { weg[it] } >= 1) jedes(nimm.size) { val i = nimm[it]; bilder[i] = Drehung.zurueck(bilder[i], rel[i], f) }
            return Standbild(YuvBild.median(nimm.map { bilder[it] }), weg)
        }
    }
}

/** Prüft laufend, ob unter den berechneten Platzlinien noch helle Linien liegen. */
class Linienkontrolle(private val fps: Double) {
    private val bild = ArrayList<Int>()
    private val deckung = ArrayList<Double>()

    fun messung(i: Int, d: Double) { bild += i; deckung += d }

    internal val gedaechtnis = Gedaechtnis(listOf(Verlauf(bild, { writeInt(it) }, { readInt() }), Verlauf(deckung, { writeDouble(it) }, { readDouble() })), {}, {})

    /**
     * Abschnitte (erstes und letztes Bild) von mindestens 5 s, in denen die Linien nicht mehr zum Platz passen: Die Kamera
     * wurde dort versetzt, nicht nur gedreht. Verglichen wird mit dem übrigen Video, denn blasse Linien drücken alle Werte.
     */
    fun daneben(n: Int): List<IntRange> {
        if (deckung.size < 5) return emptyList()
        val s = deckung.sorted()
        val gut = s[3 * (s.size - 1) / 4]
        if (gut < 0.35) return emptyList() // Linien im einzelnen Bild kaum zu sehen: keine Aussage
        // Median dreier Nachbarn, damit ein Spieler auf der Linie nicht stört
        val schlecht = deckung.indices.map { i -> median(DoubleArray(3) { deckung[(i - 1 + it).coerceIn(0, deckung.size - 1)] }) < 0.5 * gut }
        val aus = ArrayList<IntRange>()
        var i = 0
        while (i < schlecht.size) {
            if (!schlecht[i]) { i++; continue }
            var k = i
            while (k + 1 < schlecht.size && schlecht[k + 1]) k++
            val von = if (i == 0) 0 else (bild[i - 1] + bild[i]) / 2
            val bis = if (k == schlecht.size - 1) n - 1 else (bild[k] + bild[k + 1]) / 2
            if (bis - von >= 5 * fps) aus += von..bis
            i = k + 1
        }
        return aus
    }
}

/**
 * Steht die Kamera noch wie bei der letzten Messung? Dafür genügen die Vergleichspunkte der feinsten Stufe, je 4 x 4 Pixel; das
 * ganze Bild zu verkleinern kostet viel mehr. Bewegt sich die Kamera ein wenig, ändert sich jeder Punkt nach seiner Steigung;
 * daraus folgt die Drehung in einem Schritt. Bei großen Rucken stimmt der Schritt nicht, dafür ändern sich fast alle Punkte.
 */
internal class Ruheprobe(private val bezug: Bezugsbild) {
    private var ort = IntArray(0) // linkes oberes Pixel
    private var wert = FloatArray(0)
    private var j = DoubleArray(0) // Änderung je Drehung, drei Werte je Punkt
    private var steil = 0.0 // Median der Steigungen je Pixel

    fun merke(b: YuvBild, w: DoubleArray) {
        val r = Drehung.matrix(w); val p = bezug.feinste; val c = b.w / Q; val z = b.h / Q
        var n = 0
        val o = IntArray(p.x.size); val v = FloatArray(p.x.size); val a = DoubleArray(3 * p.x.size); val s = DoubleArray(p.x.size)
        for (i in p.x.indices) {
            val t = r[6] * p.x[i] + r[7] * p.y[i] + r[8]
            val x = (r[0] * p.x[i] + r[1] * p.y[i] + r[2]) / t; val y = (r[3] * p.x[i] + r[4] * p.y[i] + r[5]) / t
            val (u, k) = bezug.pixel(x, y)
            val sx = floor(u / Q).toInt(); val sy = floor(k / Q).toInt()
            if (sx < 1 || sy < 1 || sx >= c - 1 || sy >= z - 1) continue
            val q = sy * Q * b.w + sx * Q
            val gx = (feld(b, q + Q) - feld(b, q - Q)) / (2.0 * Q) * bezug.f; val gy = (feld(b, q + Q * b.w) - feld(b, q - Q * b.w)) / (2.0 * Q) * bezug.f
            o[n] = q; v[n] = feld(b, q); s[n] = hypot2(gx, gy) / bezug.f
            a[3 * n] = -gx * x * y - gy * (1 + y * y); a[3 * n + 1] = gx * (1 + x * x) + gy * x * y; a[3 * n + 2] = -gx * y + gy * x
            n++
        }
        ort = o.copyOf(n); wert = v.copyOf(n); j = a.copyOf(3 * n)
        steil = if (n == 0) 0.0 else median(s.copyOf(n))
    }

    fun still(b: YuvBild) = weg(b).let { (genau, grob) -> genau <= GENAU && grob <= GROB }

    /** Um so viele Pixel hat sich das Bild seit [merke] verschoben: genau für kleine Bewegungen, und grob aus der Änderung aller Punkte. */
    fun weg(b: YuvBild): Pair<Double, Double> {
        val n = ort.size
        if (n < 100) return Double.MAX_VALUE to Double.MAX_VALUE
        val e = DoubleArray(n) { (feld(b, ort[it]) - wert[it]).toDouble() }
        val heller = median(e) // Belichtungsautomatik
        for (i in 0 until n) e[i] -= heller
        val mitte = median(DoubleArray(n) { abs(e[it]) })
        val stufe = 1.5 * (1.4826 * mitte + 1.0)
        val a = Array(3) { DoubleArray(3) }; val v = DoubleArray(3)
        for (i in 0 until n) {
            val g = 1 + (e[i] / stufe) * (e[i] / stufe); val gew = 1 / (g * g)
            for (c in 0..2) { for (d in 0..2) a[c][d] += gew * j[3 * i + c] * j[3 * i + d]; v[c] -= gew * j[3 * i + c] * e[i] }
        }
        for (c in 0..2) a[c][c] += 1e-3
        val d = loese(a, v) ?: return Double.MAX_VALUE to Double.MAX_VALUE
        return sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]) * bezug.f to mitte / steil
    }

    private fun feld(b: YuvBild, o: Int): Float {
        var s = 0
        for (z in 0 until Q) { val k = o + z * b.w; for (x in 0 until Q) s += b.y[k + x].toInt() and 255 }
        return s * STRECKE
    }

    fun sichere(d: DataOutputStream) { d.writeInt(ort.size); ort.forEach(d::writeInt); wert.forEach(d::writeFloat); j.forEach(d::writeDouble); d.writeDouble(steil) }
    fun stelleHer(d: DataInputStream) {
        val n = d.readInt()
        ort = IntArray(n) { d.readInt() }; wert = FloatArray(n) { d.readFloat() }; j = DoubleArray(3 * n) { d.readDouble() }; steil = d.readDouble()
    }

    private companion object {
        const val Q = 4
        const val STRECKE = 255f / 219 / (Q * Q)
        // Pixel. An echten Bildern ohne Bewegung höchstens 0,11 und 0,86; künstlich um 0,3 bis 60 Pixel verschobene fallen alle auf
        const val GENAU = 0.15
        const val GROB = 1.0
    }
}

/**
 * Kameradrehung über ein ganzes Video, etwa zehnmal je Sekunde. Voll gemessen wird nur, wenn sich etwas bewegt hat, und sonst einmal
 * je Sekunde; dazwischen genügt die [Ruheprobe]. Solange die Kamera steht, zählen alle Messungen dieser Zeit gemeinsam: Läuft jemand
 * dicht vor der Kamera vorbei, liegt eine einzelne bis zu 10 Pixel daneben und passt dann auch schlechter zum Bezugsbild.
 * linien: Liegen bei dieser Drehung die Platzlinien richtig? Damit findet er den Platz auch wieder, wenn sich das Licht stark geändert hat.
 */
class Kameraverfolger(private val bezug: Bezugsbild, private val fps: Double, private val immerVoll: Boolean = false, private val linien: ((YuvBild, DoubleArray) -> Boolean)? = null) {
    val takt = max(1, rundeGanz(fps / 10))
    var jetzt = DoubleArray(3); private set
    private val wann = ArrayList<Int>()
    private val lage = ArrayList<DoubleArray>()
    private var verloren = 0
    private val speicher = Stufe.Speicher()
    private val probe = Ruheprobe(bezug)

    /** Eine volle Messung in Bild i. */
    private class Messung(val i: Int, val w: DoubleArray, val aehnlich: Double)
    private val ruhig = ArrayList<Messung>() // seit der letzten Bewegung
    private var einig = false // passte die letzte volle Messung zu den anderen?
    var volle = 0; private set

    internal val gedaechtnis = Gedaechtnis(
        listOf(Verlauf(wann, { writeInt(it) }, { readInt() }), Verlauf(lage, { punkt(it) }, { punkt() })),
        { d ->
            d.punkt(jetzt); d.writeInt(verloren); d.writeBoolean(einig); d.writeInt(ruhig.size)
            for (m in ruhig) { d.writeInt(m.i); d.punkt(m.w); d.writeDouble(m.aehnlich) }
            probe.sichere(d)
        },
        { d ->
            jetzt = d.punkt(); verloren = d.readInt(); einig = d.readBoolean()
            repeat(d.readInt()) { ruhig += Messung(d.readInt(), d.punkt(), d.readDouble()) }
            probe.stelleHer(d)
        },
    )

    /** Bild i ansehen (nur jedes [takt]-te zählt). Unklare Bilder ändern nichts. */
    fun bild(i: Int, b: YuvBild) {
        if (i % takt != 0) return
        val still = !immerVoll && verloren == 0 && ruhig.isNotEmpty() && probe.still(b)
        if (still && einig && ruhig.size >= REIF && i - ruhig.last().i < fps) { wann += i; lage += jetzt; return }
        volle++
        // Ruck: überall suchen, aber höchstens zweimal je Sekunde
        val r = bezug.finde(b, jetzt, if (verloren == 0) 1 else 0, verloren % 5 == 0, speicher, linien?.let { l -> { w -> l(b, w) } })
        if (!r.gefunden) { verloren++; return }
        verloren = 0
        if (!still) ruhig.clear()
        ruhig += Messung(i, r.w, r.aehnlich)
        ruhig.removeAll { i - it.i > ZUSAMMEN * fps }
        val gute = ruhig.maxOf { it.aehnlich } - SCHLECHTER
        val g = ruhig.filter { it.aehnlich >= gute }
        jetzt = DoubleArray(3) { c -> median(DoubleArray(g.size) { g[it].w[c] }) }
        einig = Drehung.weite(Drehung.relativ(jetzt, r.w), bezug.f, bezug.w, bezug.h) <= UNEINIG
        wann += i; lage += jetzt
        if (!immerVoll) probe.merke(b, jetzt)
    }

    /** Geglättete Drehung je Bild; null, wenn die Kamera stillstand. Der Median erhält Rucke als Stufe. */
    fun jeBild(n: Int): List<DoubleArray>? {
        if (wann.isEmpty()) return null
        var von = 0; var bis = 0 // Messungen bis 0,25 s davor und danach
        val glatt = wann.map { a ->
            while (a - wann[von] > 0.25 * fps) von++
            while (bis < wann.size && wann[bis] - a <= 0.25 * fps) bis++
            DoubleArray(3) { c -> median(DoubleArray(bis - von) { lage[von + it][c] }) }
        }
        if (glatt.maxOf { Drehung.weite(it, bezug.f, bezug.w, bezug.h) } < STILL) return null
        var k = 0
        return List(n) { i ->
            while (k + 1 < wann.size && abs(wann[k + 1] - i) < abs(wann[k] - i)) k++
            glatt[k]
        }
    }

    /** Stellen, an denen sich die Kamera binnen 1 s um mindestens 5 Pixel bewegt hat: Bild und Pixel. */
    fun rucke(lagen: List<DoubleArray>): List<Pair<Int, Double>> {
        val d = max(1, rundeGanz(fps / 2))
        val schritt = max(1, d / 4)
        val s = (lagen.indices step schritt).map {
            Drehung.weite(Drehung.relativ(lagen[max(0, it - d)], lagen[min(lagen.size - 1, it + d)]), bezug.f, bezug.w, bezug.h)
        }
        val aus = ArrayList<Pair<Int, Double>>()
        var i = 0
        while (i < s.size) {
            if (s[i] < 5) { i++; continue }
            var k = i
            while (k + 1 < s.size && s[k + 1] >= 5) k++
            val m = (i..k).maxByOrNull { s[it] }!!
            aus += m * schritt to s[m]
            i = k + 1
        }
        return aus
    }

    private companion object {
        const val STILL = 1.0 // Pixel; so wenig gilt als unbewegt, dann bleibt alles wie ohne Ausgleich
        const val REIF = 5 // so viele volle Messungen braucht es nach einer Bewegung, erst dann genügt die Probe
        const val ZUSAMMEN = 10 // s; so lange zählt eine Messung mit, falls sich das Handy unmerklich langsam neigt
        const val SCHLECHTER = 0.05 // Ähnlichkeit; wer mehr unter der besten liegt, hatte etwas vor der Kamera
        const val UNEINIG = 0.5 // Pixel
    }
}
