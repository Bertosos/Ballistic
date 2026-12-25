package app.ballistic.kern

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Gezeichneter Mensch von hinten, so deutlich, dass ihn das Gelenknetz erkennt. Ohne Fotos echter Spieler im Repo. */
object Figur {
    /** Mitte der Füße bei (x, fuss), h: Körperhöhe in Pixeln, hand: Beide Hände so weit rechts von der Körpermitte, in Körperhöhen. */
    fun zeichne(b: YuvBild, x: Double, fuss: Double, h: Double, hand: Double): Kasten {
        val haut = intArrayOf(165, 110, 152); val hemd = intArrayOf(215, 124, 132); val hose = intArrayOf(60, 140, 122); val haar = intArrayOf(45, 124, 134); val schuh = intArrayOf(120, 128, 128)
        /** Glied von einem Gelenk zum nächsten, an den Enden rund und dort r0 und r1 dick, zum Rand hin dunkler. Alles in Körperhöhen. */
        fun glied(x0: Double, y0: Double, x1: Double, y1: Double, r0: Double, r1: Double, f: IntArray) {
            val r = max(r0, r1) * h
            val ax = x + x0 * h; val ay = fuss - y0 * h; val bx = x + x1 * h; val by = fuss - y1 * h
            for (v in max(0, (min(ay, by) - r).toInt())..min(b.h - 1, (max(ay, by) + r).toInt())) for (u in max(0, (min(ax, bx) - r).toInt())..min(b.w - 1, (max(ax, bx) + r).toInt())) {
                val l = (bx - ax) * (bx - ax) + (by - ay) * (by - ay)
                val t = if (l == 0.0) 0.0 else (((u - ax) * (bx - ax) + (v - ay) * (by - ay)) / l).coerceIn(0.0, 1.0)
                val d = hypot(u - ax - t * (bx - ax), v - ay - t * (by - ay)) / ((r0 + t * (r1 - r0)) * h)
                if (d > 1) continue
                b.y[v * b.w + u] = (16 + (f[0] - 16) * (0.55 + 0.45 * cos(d * 1.5))).toInt().toByte()
                val c = min(v / 2, b.h / 2 - 1) * (b.w / 2) + min(u / 2, b.w / 2 - 1)
                b.u[c] = f[1].toByte(); b.v[c] = f[2].toByte()
            }
        }
        for (s in listOf(-1, 1)) {
            glied(s * 0.055, 0.50, s * 0.085, 0.27, 0.052, 0.036, haut)
            glied(s * 0.085, 0.27, s * 0.10, 0.06, 0.036, 0.022, haut)
            glied(s * 0.10, 0.03, s * 0.125, 0.015, 0.024, 0.02, schuh)
            glied(s * 0.05, 0.53, s * 0.072, 0.37, 0.062, 0.062, hose)
        }
        glied(0.0, 0.86, 0.0, 0.80, 0.03, 0.035, haut)
        for (s in listOf(-1, 1)) glied(s * 0.075, 0.77, s * 0.05, 0.55, 0.045, 0.05, hemd)
        glied(0.0, 0.76, 0.0, 0.54, 0.07, 0.07, hemd)
        glied(0.0, 0.925, 0.0, 0.905, 0.045, 0.045, haar)
        for (s in listOf(-1, 1)) { // beide Arme zur selben Seite, wie beim Ausholen
            val sx = s * 0.105; val ex = sx + (hand - sx) * 0.45
            glied(sx, 0.785, ex, 0.65, 0.032, 0.026, hemd)
            glied(ex, 0.65, hand, 0.60, 0.024, 0.017, haut)
            glied(hand, 0.60, hand + 0.02, 0.595, 0.02, 0.018, haut)
        }
        return Kasten(x - 0.2 * h, fuss - 0.98 * h, 0.4 * h, 0.98 * h)
    }
}
