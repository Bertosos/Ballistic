package app.ballistic.kern

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/** Kleine Rechenhelfer, die in Python numpy übernimmt. Rundung und Median verhalten sich wie dort. */

fun rundeGanz(x: Double): Int = Math.rint(x).toInt()

fun median(werte: DoubleArray): Double {
    if (werte.isEmpty()) return Double.NaN
    val s = werte.sortedArray()
    val m = s.size / 2
    return if (s.size % 2 == 1) s[m] else 0.5 * (s[m - 1] + s[m])
}

/** Alle Teile auf die Prozessorkerne verteilt rechnen, Ergebnisse in ihrer Reihenfolge. Die Teile dürfen nichts Gemeinsames ändern. */
internal fun <A, B> nebeneinander(teile: List<A>, tu: (A) -> B): List<B> {
    val aus = arrayOfNulls<Any?>(teile.size)
    IntStream.range(0, teile.size).parallel().forEach { aus[it] = tu(teile[it]) }
    @Suppress("UNCHECKED_CAST") return aus.map { it as B }
}

fun hypot2(a: Double, b: Double): Double = sqrt(a * a + b * b)

/** Lineares Gleichungssystem A x = b (Gauß mit Pivotsuche); null, wenn singulär. A und b werden überschrieben. */
fun loese(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
    val n = b.size
    for (c in 0 until n) {
        var p = c
        for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
        if (abs(a[p][c]) < 1e-300) return null
        if (p != c) {
            val z = a[p]; a[p] = a[c]; a[c] = z
            val y = b[p]; b[p] = b[c]; b[c] = y
        }
        for (r in c + 1 until n) {
            val f = a[r][c] / a[c][c]
            if (f == 0.0) continue
            for (k in c until n) a[r][k] -= f * a[c][k]
            b[r] -= f * b[c]
        }
    }
    for (c in n - 1 downTo 0) {
        var s = b[c]
        for (k in c + 1 until n) s -= a[c][k] * b[k]
        b[c] = s / a[c][c]
    }
    return b
}

/** Eigenwerte und -vektoren (Spalten) einer symmetrischen Matrix (Jacobi-Drehungen). */
fun eigenSymmetrisch(m: Array<DoubleArray>): Pair<DoubleArray, Array<DoubleArray>> {
    val n = m.size
    val a = Array(n) { m[it].copyOf() }
    val v = Array(n) { i -> DoubleArray(n) { if (it == i) 1.0 else 0.0 } }
    repeat(100) {
        var off = 0.0
        for (p in 0 until n) for (q in p + 1 until n) off += a[p][q] * a[p][q]
        if (off < 1e-30) return DoubleArray(n) { a[it][it] } to v
        for (p in 0 until n) for (q in p + 1 until n) {
            if (abs(a[p][q]) < 1e-300) continue
            val th = (a[q][q] - a[p][p]) / (2 * a[p][q])
            val t = (if (th >= 0) 1.0 else -1.0) / (abs(th) + sqrt(th * th + 1))
            val c = 1 / sqrt(t * t + 1)
            val s = t * c
            for (k in 0 until n) {
                val x = a[k][p]; val y = a[k][q]
                a[k][p] = c * x - s * y; a[k][q] = s * x + c * y
            }
            for (k in 0 until n) {
                val x = a[p][k]; val y = a[q][k]
                a[p][k] = c * x - s * y; a[q][k] = s * x + c * y
            }
            for (k in 0 until n) {
                val x = v[k][p]; val y = v[k][q]
                v[k][p] = c * x - s * y; v[k][q] = s * x + c * y
            }
        }
    }
    return DoubleArray(n) { a[it][it] } to v
}

/** 3x3-Matrizen zeilenweise in DoubleArray(9). */
object M3 {
    fun mal(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i ->
        val r = i / 3; val c = i % 3
        a[3 * r] * b[c] + a[3 * r + 1] * b[3 + c] + a[3 * r + 2] * b[6 + c]
    }

    fun det(m: DoubleArray) =
        m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6])

    fun inv(m: DoubleArray): DoubleArray {
        val d = det(m)
        return doubleArrayOf(
            m[4] * m[8] - m[5] * m[7], m[2] * m[7] - m[1] * m[8], m[1] * m[5] - m[2] * m[4],
            m[5] * m[6] - m[3] * m[8], m[0] * m[8] - m[2] * m[6], m[2] * m[3] - m[0] * m[5],
            m[3] * m[7] - m[4] * m[6], m[1] * m[6] - m[0] * m[7], m[0] * m[4] - m[1] * m[3],
        ).also { for (i in 0..8) it[i] /= d }
    }

    /** Nächstgelegene Drehmatrix (U·Vt der Singulärwertzerlegung). */
    fun drehung(m: DoubleArray): DoubleArray {
        val mtm = Array(3) { i -> DoubleArray(3) { j -> (0..2).sumOf { m[3 * it + i] * m[3 * it + j] } } }
        val (w, v) = eigenSymmetrisch(mtm)
        val s = DoubleArray(9)
        for (i in 0..2) for (j in 0..2) s[3 * i + j] = (0..2).sumOf { v[i][it] * v[j][it] / sqrt(max(w[it], 1e-300)) }
        val r = mal(m, s)
        return if (det(r) < 0) DoubleArray(9) { -r[it] } else r
    }
}

/** Ausgleichsparabel/-gerade; Koeffizienten c0 + c1·(t-t0) + c2·(t-t0)² um t0. */
fun ausgleich(t: DoubleArray, y: DoubleArray, t0: Double, grad: Int): DoubleArray {
    val n = grad + 1
    var s = 1e-12
    for (x in t) s = max(s, abs(x - t0))
    val a = Array(n) { DoubleArray(n) }
    val b = DoubleArray(n)
    val pot = DoubleArray(2 * n - 1)
    for (i in t.indices) {
        val x = (t[i] - t0) / s
        var p = 1.0
        for (k in pot.indices) { pot[k] = p; p *= x }
        for (r in 0 until n) {
            for (c in 0 until n) a[r][c] += pot[r + c]
            b[r] += pot[r] * y[i]
        }
    }
    val c = loese(a, b) ?: DoubleArray(n)
    var f = 1.0
    for (k in 0 until n) { c[k] /= f; f *= s }
    return c
}

/**
 * Kleinste Quadrate mit gedämpftem Newton-Schritt. ftol > 0: aufhören, sobald ein Schritt die
 * Fehlersumme relativ um weniger als ftol senkt.
 */
fun levenbergMarquardt(
    x0: DoubleArray, iters: Int = 50, eps: Double = 1e-5, ftol: Double = 0.0, fehler: (DoubleArray) -> DoubleArray,
): DoubleArray {
    fun quad(r: DoubleArray): Double { var s = 0.0; for (v in r) s += v * v; return s }
    var x = x0.copyOf()
    var r = fehler(x)
    val n = x.size
    var lam = 1e-3
    for (it in 0 until iters) {
        val j = Array(n) { k ->
            val d = eps * max(1.0, abs(x[k]))
            val xd = x.copyOf(); xd[k] += d
            val rd = fehler(xd)
            for (i in rd.indices) rd[i] = (rd[i] - r[i]) / d
            rd
        }
        val a = Array(n) { DoubleArray(n) }
        val g = DoubleArray(n)
        for (p in 0 until n) {
            for (q in p until n) {
                var s = 0.0
                val jp = j[p]; val jq = j[q]
                for (i in r.indices) s += jp[i] * jq[i]
                a[p][q] = s; a[q][p] = s
            }
            var s = 0.0
            for (i in r.indices) s += j[p][i] * r[i]
            g[p] = s
        }
        val alt = quad(r)
        var besser = false
        var schritt = DoubleArray(n)
        for (versuch in 0 until 10) {
            val m = Array(n) { p -> a[p].copyOf().also { z -> z[p] += lam * (a[p][p] + 1e-12) } }
            schritt = loese(m, DoubleArray(n) { -g[it] }) ?: break
            val xn = DoubleArray(n) { x[it] + schritt[it] }
            val rn = fehler(xn)
            val kosten = quad(rn)
            if (kosten.isFinite() && kosten < alt) {
                x = xn; r = rn
                lam = max(lam / 3, 1e-9)
                besser = true
                break
            }
            lam *= 4
        }
        if (!besser || sqrt(quad(schritt)) < 1e-9 * (1 + sqrt(quad(x)))) break
        if (ftol > 0 && alt - quad(r) < ftol * alt) break
    }
    return x
}
