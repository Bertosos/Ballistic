package app.ballistic.kern

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt
import kotlin.math.tan

/** Lochkamera (Hauptpunkt in Bildmitte). r: Welt -> Kamera zeilenweise, t: Verschiebung. */
class Kamera(val f: Double, val r: DoubleArray, val t: DoubleArray, val breite: Int, val hoehe: Int) {
    private val cx = breite / 2.0
    private val cy = hoehe / 2.0

    val zentrum = DoubleArray(3) { -(r[it] * t[0] + r[3 + it] * t[1] + r[6 + it] * t[2]) }
    val bildwinkel get() = 2 * atan(breite / 2.0 / f) * 180 / PI

    fun tiefe(x: Double, y: Double, z: Double) = r[6] * x + r[7] * y + r[8] * z + t[2]

    fun projiziere(x: Double, y: Double, z: Double, aus: DoubleArray, i: Int = 0) {
        val w = tiefe(x, y, z)
        aus[i] = f * (r[0] * x + r[1] * y + r[2] * z + t[0]) / w + cx
        aus[i + 1] = f * (r[3] * x + r[4] * y + r[5] * z + t[1]) / w + cy
    }

    fun projiziere(x: Double, y: Double, z: Double = 0.0) = DoubleArray(2).also { projiziere(x, y, z, it) }

    /** Richtung des Sehstrahls durch Pixel (u, v), Länge 1. */
    fun strahl(u: Double, v: Double): DoubleArray {
        val a = (u - cx) / f
        val b = (v - cy) / f
        val d = DoubleArray(3) { r[it] * a + r[3 + it] * b + r[6 + it] }
        val n = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
        for (i in 0..2) d[i] /= n
        return d
    }

    /** Dieselbe Kamera am selben Ort, um w gedreht (siehe [Drehung]). */
    fun gedreht(w: DoubleArray): Kamera {
        val d = Drehung.matrix(w)
        return Kamera(f, M3.mal(d, r), DoubleArray(3) { d[3 * it] * t[0] + d[3 * it + 1] * t[1] + d[3 * it + 2] * t[2] }, breite, hoehe)
    }

    /** Wie [aufHoehe], aber null, wenn der Sehstrahl diese Höhe vor der Kamera nicht erreicht. */
    fun vorne(u: Double, v: Double, z: Double): DoubleArray? = if ((z - zentrum[2]) / strahl(u, v)[2] > 0) aufHoehe(u, v, z) else null

    /** Schnitt des Sehstrahls mit der Ebene Höhe z -> (x, y). */
    fun aufHoehe(u: Double, v: Double, z: Double): DoubleArray {
        val d = strahl(u, v)
        val s = (z - zentrum[2]) / d[2]
        return doubleArrayOf(zentrum[0] + s * d[0], zentrum[1] + s * d[1])
    }

    /** d(x,y)/d(u,v) am Boden: Zeilenbeträge = Meter je Pixel quer und längs. */
    fun bodenfehler(x: Double, y: Double): DoubleArray {
        val p = projiziere(x, y)
        val ux = aufHoehe(p[0] + 0.5, p[1], 0.0); val u0 = aufHoehe(p[0] - 0.5, p[1], 0.0)
        val vx = aufHoehe(p[0], p[1] + 0.5, 0.0); val v0 = aufHoehe(p[0], p[1] - 0.5, 0.0)
        return DoubleArray(2) { hypot2(ux[it] - u0[it], vx[it] - v0[it]) }
    }

    /** Kann der Kasten ein Mensch samt Schläger sein, der auf dem Boden steht? Seine Füße sagen, wie weit weg er ist und wie groß er dort höchstens wäre. */
    fun menschMoeglich(k: Kasten): Boolean {
        val u = k.x + k.b / 2; val v = k.y + k.h
        if (v >= hoehe - 6) return k.b < 0.45 * breite // Füße nicht im Bild
        if (strahl(u, v)[2] > -1e-3) return false // Füße über dem Horizont
        val (x, y) = aufHoehe(u, v, 0.0)
        val hoechstens = v - projiziere(x, y, GROESSTER)[1]
        return k.h <= hoechstens && k.b <= 0.9 * hoechstens
    }

    companion object {
        private const val GROESSTER = 3.0 // m; mit hochgestrecktem Schläger

        fun blickAuf(pos: DoubleArray, ziel: DoubleArray, bildwinkel: Double, w: Int, h: Int): Kamera {
            fun kreuz(a: DoubleArray, b: DoubleArray) =
                doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
            fun eins(a: DoubleArray): DoubleArray { val n = sqrt(a.sumOf { it * it }); return DoubleArray(3) { a[it] / n } }
            val vor = eins(DoubleArray(3) { ziel[it] - pos[it] })
            val rechts = eins(kreuz(vor, doubleArrayOf(0.0, 0.0, 1.0)))
            val r = rechts + kreuz(vor, rechts) + vor
            return Kamera(w / 2.0 / tan(bildwinkel * PI / 360), r, verschiebung(r, pos), w, h)
        }

        fun verschiebung(r: DoubleArray, zentrum: DoubleArray) =
            DoubleArray(3) { -(r[3 * it] * zentrum[0] + r[3 * it + 1] * zentrum[1] + r[3 * it + 2] * zentrum[2]) }

        /** Brennweite und Lage aus der Homographie Platz -> Bild; null, wenn nicht bestimmbar. */
        fun ausHomographie(hom: DoubleArray, w: Int, h: Int): Kamera? {
            val cx = w / 2.0; val cy = h / 2.0
            val m = M3.mal(doubleArrayOf(1.0, 0.0, -cx, 0.0, 1.0, -cy, 0.0, 0.0, 1.0), hom)
            var gewicht = -1.0
            var f2 = 0.0
            val d1 = m[6] * m[7]
            if (abs(d1) > 1e-12) {
                val q = -(m[0] * m[1] + m[3] * m[4]) / d1
                if (q > 0) { gewicht = abs(d1); f2 = q }
            }
            val d2 = m[7] * m[7] - m[6] * m[6]
            if (abs(d2) > 1e-12) {
                val q = (m[0] * m[0] + m[3] * m[3] - m[1] * m[1] - m[4] * m[4]) / d2
                if (q > 0 && abs(d2) > gewicht) { gewicht = abs(d2); f2 = q }
            }
            if (gewicht < 0) return null
            val f = sqrt(f2)
            val n = DoubleArray(9) { if (it < 6) m[it] / f else m[it] }
            var lam = 1 / sqrt(n[0] * n[0] + n[3] * n[3] + n[6] * n[6])
            if (lam * n[8] < 0) lam = -lam // Platz liegt vor der Kamera
            val a = DoubleArray(3) { lam * n[3 * it] }
            val b = DoubleArray(3) { lam * n[3 * it + 1] }
            val c = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
            val r = M3.drehung(DoubleArray(9) { when (it % 3) { 0 -> a[it / 3]; 1 -> b[it / 3]; else -> c[it / 3] } })
            return Kamera(f, r, DoubleArray(3) { lam * n[3 * it + 2] }, w, h)
        }
    }
}

/** Radiales Linsenmodell in Pixeln: entzerrt = c + (d - c)(1 + k1 r² + k2 r⁴), r = Abstand / halbe Diagonale. */
class Linse(val k1: Double, val k2: Double, w: Int, h: Int) {
    private val cx = w / 2.0
    private val cy = h / 2.0
    private val r2 = cx * cx + cy * cy

    fun entzerre(u: Double, v: Double): DoubleArray {
        val a = u - cx; val b = v - cy
        val q = (a * a + b * b) / r2
        val s = 1 + k1 * q + k2 * q * q
        return doubleArrayOf(cx + a * s, cy + b * s)
    }

    fun verzerre(u: Double, v: Double, runden: Int = 30): DoubleArray {
        val a = u - cx; val b = v - cy
        var x = a; var y = b
        repeat(runden) {
            val q = (x * x + y * y) / r2
            val s = 1 + k1 * q + k2 * q * q
            x = a / s; y = b / s
        }
        return doubleArrayOf(cx + x, cy + y)
    }
}
