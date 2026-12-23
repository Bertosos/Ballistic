package app.ballistic.kern

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/** Ballflug mit Schwerkraft, Luftwiderstand und Spin (Magnus-Effekt), siehe physics.py. */
object Flug {
    const val G = 9.81
    const val CD = 0.55
    const val K_LUFT = 0.5 * 1.21 * PI * Platz.BALLRADIUS * Platz.BALLRADIUS / 0.0577
    private const val MAX_DT = 0.02

    private fun beschl(vx: Double, vy: Double, vz: Double, cl: Double, cd: Double, a: DoubleArray) {
        val s = sqrt(vx * vx + vy * vy + vz * vz)
        val kd = K_LUFT * cd * s
        a[0] = -kd * vx; a[1] = -kd * vy; a[2] = -G - kd * vz
        if (cl != 0.0) {
            val nh = sqrt(vx * vx + vy * vy)
            if (nh > 1e-9) {
                val bx = -vy / nh; val by = vx / nh
                val km = K_LUFT * cl * s
                a[0] += km * (by * vz)
                a[1] += km * (-bx * vz)
                a[2] += km * (bx * vy - by * vx)
            }
        }
    }

    /** Zustand (x, y, z, vx, vy, vz) zu aufsteigenden Zeiten >= 0, je 6 Werte; NaN, sobald die Bahn entgleist. */
    fun bahn(p0: DoubleArray, v0: DoubleArray, zeiten: DoubleArray, cl: Double, cd: Double = CD): DoubleArray {
        val aus = DoubleArray(6 * zeiten.size)
        var px = p0[0]; var py = p0[1]; var pz = p0[2]
        var vx = v0[0]; var vy = v0[1]; var vz = v0[2]
        val a1 = DoubleArray(3); val a2 = DoubleArray(3); val a3 = DoubleArray(3); val a4 = DoubleArray(3)
        var t = 0.0
        for (k in zeiten.indices) {
            val span = zeiten[k] - t
            if (span > 0) {
                val n = max(1, ceil(span / MAX_DT).toInt())
                val h = span / n
                val h2 = 0.5 * h
                val h6 = h / 6
                for (i in 0 until n) {
                    beschl(vx, vy, vz, cl, cd, a1)
                    val bx = vx + h2 * a1[0]; val by = vy + h2 * a1[1]; val bz = vz + h2 * a1[2]
                    beschl(bx, by, bz, cl, cd, a2)
                    val cx = vx + h2 * a2[0]; val cy = vy + h2 * a2[1]; val cz = vz + h2 * a2[2]
                    beschl(cx, cy, cz, cl, cd, a3)
                    val dx = vx + h * a3[0]; val dy = vy + h * a3[1]; val dz = vz + h * a3[2]
                    beschl(dx, dy, dz, cl, cd, a4)
                    px += h6 * (vx + 2 * bx + 2 * cx + dx)
                    py += h6 * (vy + 2 * by + 2 * cy + dy)
                    pz += h6 * (vz + 2 * bz + 2 * cz + dz)
                    vx += h6 * (a1[0] + 2 * a2[0] + 2 * a3[0] + a4[0])
                    vy += h6 * (a1[1] + 2 * a2[1] + 2 * a3[1] + a4[1])
                    vz += h6 * (a1[2] + 2 * a2[2] + 2 * a3[2] + a4[2])
                    if (!(abs(vx) + abs(vy) + abs(vz) <= 1e4)) {
                        for (q in 6 * k until aus.size) aus[q] = Double.NaN
                        return aus
                    }
                }
            }
            t = zeiten[k]
            val o = 6 * k
            aus[o] = px; aus[o + 1] = py; aus[o + 2] = pz; aus[o + 3] = vx; aus[o + 4] = vy; aus[o + 5] = vz
        }
        return aus
    }
}
