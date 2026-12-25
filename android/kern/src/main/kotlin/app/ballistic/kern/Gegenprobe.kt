package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Zweite Rechnung für das Tempo eines Schlags im Ballwechsel. [Schlagauswertung] nimmt nur Treffpunkt, Aufsprung und Flugzeit;
 * liegt davon etwas daneben, ist das Tempo falsch, ohne dass es auffällt. Hier muss die Flugbahn durch alle Ballbilder gehen,
 * dafür dürfen sich Treffpunkt und Schlagzeit verschieben. Genauer ist das im Mittel nicht, aber wo beide übereinstimmen, gab es
 * kaum noch grobe Fehler: Bei 211 Schlägen, deren gut gesehener Aufsprung zur Probe verdeckt wurde, waren vorher 13 über 20 % zu
 * schnell, danach keiner von 156 (ganzes Match und zwei ältere Videos, dieselben, an denen die Grenzen eingestellt sind).
 *
 * Aufschläge drehen sich oft seitlich, das kennt diese Bahn nicht; für sie gilt [Schlagauswertung] allein.
 */
class Gegenprobe(private val kam: Kamera) {
    /** kmh: Tempo beim Abflug, unsicher: ± [km/h] */
    class Tempo(val kmh: Double, val unsicher: Double)

    private val px = kam.hoehe / 720.0

    /** genau: Der Aufsprung war gut zu sehen, dann genügt grobe Übereinstimmung. */
    fun passt(kmh: Double, genau: Boolean, probe: Tempo?): Boolean {
        val ab = if (probe == null) return genau else abs(probe.kmh / kmh - 1)
        return (genau && ab < GROB) || (ab < GLEICH && probe.unsicher < MAX_UNSICHER * probe.kmh)
    }

    /**
     * spur: entzerrte Ballspur, t: Schlagzeit, seite: +1 hinten, tiefe: |y| des Spielers, start und ziel: Flug nach der ersten Rechnung,
     * boden: gut gesehener Aufsprung. null: zu wenig zu sehen.
     */
    fun tempo(spur: Reihe, t: Double, seite: Int, tiefe: Double?, start: DoubleArray, ziel: Ziel, boden: Ziel?): Tempo? {
        val r = spur.nur(spur.zwischen(t - ANFLUG, ziel.t)) { spur.t[it] > t - ANFLUG && spur.t[it] < ziel.t - 0.01 }
        if (r.t.size < MIN_BILDER) return null
        val dt = (1 until r.t.size).minOf { r.t[it] - r.t[it - 1] }
        val dauer = ziel.t - t
        val v = DoubleArray(3) { (ziel.ort[it] - start[it] + if (it == 2) 0.5 * Flug.G * dauer * dauer else 0.0) / dauer }
        var beste: Bahn? = null
        // Die ersten m Bilder zeigen noch den Anflug, die übrigen den Schlag
        for (m in 0..r.t.size - MIN_BILDER) {
            if (m > 0 && r.t[m - 1] >= t + FENSTER || r.t[m] <= t - FENSTER) continue
            val b = Bahn(r, m, t, dt, seite, tiefe, boden)
            b.passeAn(start, v)
            if (beste == null || b.kosten < beste.kosten) beste = b
        }
        return beste?.tempo()
    }

    /** x: Treffpunkt, Abflug [m/s], Spin, Schlagzeit nach t in Hundertstelsekunden. */
    private inner class Bahn(val r: Reihe, val m: Int, val t: Double, val dt: Double, seite: Int, tiefe: Double?, val boden: Ziel?) {
        private val n = r.t.size - m
        private val y = seite * ((tiefe ?: Schlagauswertung.SCHLAGTIEFE) - 0.6)
        private val sdY = if (tiefe == null) 1.5 else 0.7
        private val davor = if (m > 0) r.t[m - 1] else t - 3 * dt
        private val zeiten = DoubleArray(n + if (boden == null) 0 else 1) { if (it < n) r.t[m + it] else boden!!.t }
        private val bodenPx = boden?.let { kam.projiziere(it.ort[0], it.ort[1], it.ort[2]) }
        private val sdT = 0.05 + 0.3 * (r.t[m] - davor - dt).coerceIn(0.0, 0.2)
        private val anflug = (max(0, m - 5) until m).filter { r.t[it] > davor - 0.17 }
        private val cu: DoubleArray?
        private val cv: DoubleArray?
        private val p = DoubleArray(2)
        private lateinit var x: DoubleArray
        var kosten = Double.POSITIVE_INFINITY; private set

        init {
            val z = DoubleArray(anflug.size) { r.t[anflug[it]] - davor }
            val grad = if (anflug.size >= 5) 2 else 1
            cu = if (anflug.size < 3) null else ausgleich(z, DoubleArray(z.size) { r.u[anflug[it]] }, 0.0, grad)
            cv = if (anflug.size < 3) null else ausgleich(z, DoubleArray(z.size) { r.v[anflug[it]] }, 0.0, grad)
        }

        private fun kurve(c: DoubleArray, q: Double) = c.foldRight(0.0) { a, s -> s * q + a }

        /** Ausreißer zählen ab der Grenze nur noch linear. */
        private fun daempfe(a: Double, b: Double, grenze: Double, e: DoubleArray, i: Int) {
            val w = max(hypot2(a, b), 1e-9)
            val g = if (w > grenze) sqrt(grenze * (2 * w - grenze)) / w else 1.0
            e[i] = a * g; e[i + 1] = b * g
        }

        private fun rest(x: DoubleArray): DoubleArray {
            val e = DoubleArray(2 * n + 10) { 1e3 }
            val t0 = t + x[7] / 100
            if (zeiten[0] - t0 < 0.001) return e
            val b = Flug.bahn(x, x.copyOfRange(3, 6), DoubleArray(zeiten.size) { zeiten[it] - t0 }, x[6])
            for (i in zeiten.indices) if (!b[6 * i].isFinite() || kam.tiefe(b[6 * i], b[6 * i + 1], b[6 * i + 2]) < 0.5) return e
            for (i in 0 until n) {
                kam.projiziere(b[6 * i], b[6 * i + 1], b[6 * i + 2], p)
                daempfe((p[0] - r.u[m + i]) / px / 1.2, (p[1] - r.v[m + i]) / px / 1.2, 2.0, e, 2 * i)
            }
            val o = 2 * n
            e.fill(0.0, o)
            e[o] = (x[1] - y) / sdY
            e[o + 1] = (x[2] - 1.1) / 0.7
            e[o + 2] = x[6] / 0.15
            e[o + 3] = max(0.0, davor - t0) / (0.2 * dt)
            e[o + 4] = (sqrt(x[3] * x[3] + x[4] * x[4] + x[5] * x[5]) - 24) / 15
            e[o + 5] = x[7] / 100 / sdT
            if (boden != null) {
                e[o + 6] = (b[6 * n + 2] - Platz.BALLRADIUS) / 0.1
                kam.projiziere(b[6 * n], b[6 * n + 1], b[6 * n + 2], p)
                e[o + 7] = hypot2(p[0] - bodenPx!![0], p[1] - bodenPx[1]) / boden.fehlerPx
            }
            if (cu != null) { // Getroffen wird der Ball dort, wo er anflog
                kam.projiziere(x[0], x[1], x[2], p)
                val f = (t0 - davor).coerceIn(0.0, 0.15)
                val sd = px * (3 + 60 * f)
                daempfe((p[0] - kurve(cu, f)) / sd, (p[1] - kurve(cv!!, f)) / sd, 3.0, e, o + 8)
            }
            return e
        }

        fun passeAn(start: DoubleArray, v: DoubleArray) {
            val mitte = (max(davor, r.t[m] - 6 * dt) + r.t[m]) / 2 - t
            x = levenbergMarquardt(doubleArrayOf(start[0], start[1], start[2], v[0], v[1], v[2], 0.0, 100 * mitte), iters = 40, ftol = 1e-5, fehler = ::rest)
            // Bilder, die zum Anflug zählen, müssen auf dessen Kurve liegen
            val vorher = (0 until m).filter { r.t[it] > t - FENSTER }.sumOf {
                if (cu == null || it !in anflug) return@sumOf 1.0
                val w = hypot2(kurve(cu, r.t[it] - davor) - r.u[it], kurve(cv!!, r.t[it] - davor) - r.v[it]) / px / 2
                if (w > 2) 4 * w - 4 else w * w
            }
            kosten = rest(x).sumOf { it * it } + vorher
        }

        /** Tempo beim Abflug; die Unsicherheit folgt daraus, wie stark sich die Bahn verschieben lässt, ohne schlechter zu passen. */
        fun tempo(): Tempo? {
            val e = rest(x)
            val j = Array(8) { k ->
                val d = 1e-4 * max(1.0, abs(x[k]))
                val z = rest(x.copyOf().also { it[k] -= d })
                DoubleArray(e.size) { (e[it] - z[it]) / d }
            }
            val a = Array(8) { i -> DoubleArray(8) { k -> e.indices.sumOf { j[i][it] * j[k][it] } } }
            val v = sqrt(x[3] * x[3] + x[4] * x[4] + x[5] * x[5])
            val g = DoubleArray(8) { if (it in 3..5) x[it] / v else 0.0 }
            val l = loese(a, g.copyOf()) ?: return null
            val varianz = g.indices.sumOf { g[it] * l[it] }
            return if (v.isFinite() && varianz >= 0) Tempo(3.6 * v, 3.6 * sqrt(varianz)) else null
        }
    }

    private companion object {
        const val ANFLUG = 0.25 // s vor dem Schlag, in denen der Ball noch anfliegt
        const val FENSTER = 0.083 // s; so weit kann die Schlagzeit danebenliegen
        const val MIN_BILDER = 6
        const val GLEICH = 0.15
        const val GROB = 0.3
        const val MAX_UNSICHER = 0.2
    }
}
