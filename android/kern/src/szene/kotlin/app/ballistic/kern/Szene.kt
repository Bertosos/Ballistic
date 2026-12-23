package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.exp

/** Gezeichneter Tennisplatz mit einem Ball, der nach dem Flugmodell aufschlägt: Testvideo mit bekannter Wahrheit. */
class Szene(
    private val w: Int, private val h: Int, /** so weit ist das Handy verrutscht */ drehung: DoubleArray = DoubleArray(3),
    /** Auf jeder Seite läuft ein Spieler quer über den Platz. */ private val menschen: Boolean = false,
) {
    val kamera = Kamera.blickAuf(doubleArrayOf(0.3, -Platz.HALBE_LAENGE - 7, 3.0), doubleArrayOf(0.0, 1.0, 0.0), 75.0, w, h).gedreht(drehung)
    val leer by lazy { platz(Linse(0.0, 0.0, w, h)) }

    private val v0 = doubleArrayOf(-1.6, 30.0, -0.9)
    private val spin = 0.1
    private val fein = Flug.bahn(doubleArrayOf(0.4, -11.9, 2.6), v0, DoubleArray(2000) { it / 1000.0 }, spin)

    /** Zeitpunkt des Aufsprungs nach dem Schlag und Zustand dort. */
    private val auf = (0 until 2000).first { fein[6 * it + 2] < Platz.BALLRADIUS }
    private val an = fein.copyOfRange(6 * auf, 6 * auf + 6)
    private val ab = doubleArrayOf(an[3] * 0.65, an[4] * 0.65, -an[5] * 0.75)

    fun bilder(fps: Double) = ((VORLAUF + auf / 1000.0 + 0.5) * fps).toInt()

    /** Platz ohne Ball: jeder Pixel wird auf den Boden zurückgerechnet und nach Linienabstand eingefärbt. */
    fun platz(linse: Linse) = YuvBild(w, h).also { b ->
        b.u.fill(128.toByte()); b.v.fill(128.toByte())
        for (y in 0 until h) for (x in 0 until w) {
            val p = linse.entzerre(x.toDouble(), y.toDouble())
            var hell = 80.0
            val strahl = kamera.strahl(p[0], p[1])
            if (strahl[2] < -1e-3) {
                val g = kamera.aufHoehe(p[0], p[1], 0.0)
                val f = kamera.bodenfehler(g[0], g[1])
                for (l in Kalibrierung.LINIENMITTEN) {
                    val quer = l[1] == l[3]
                    val abstand = if (quer) abs(g[1] - l[1]) else abs(g[0] - l[0])
                    val drin = if (quer) g[0] in l[0] - 0.025..l[2] + 0.025
                    else g[1] in minOf(l[1], l[3]) - 0.025..maxOf(l[1], l[3]) + 0.025
                    if (drin) hell = maxOf(hell, 80 + 130 / (1 + exp((abstand - 0.025) / (0.25 * f[if (quer) 1 else 0]))))
                }
            } else if (strahl[1] > 0) hell = wand(strahl[0] / strahl[1], strahl[2] / strahl[1])
            b.y[y * w + x] = hell.toInt().toByte()
        }
    }

    /** Unregelmäßig gefleckter Hintergrund hinter dem Platz (Wand, Zaun, Bäume); ohne ihn fehlt jeder Halt für [Bezugsbild]. */
    private fun wand(quer: Double, hoch: Double): Double {
        fun fleck(i: Int, k: Int) = 60 + 70 * (((i * 73856093) xor (k * 19349663)) * 1103515245 ushr 16 and 255) / 255.0
        val x = quer / 0.07; val y = hoch / 0.05
        val i = kotlin.math.floor(x).toInt(); val k = kotlin.math.floor(y).toInt()
        val p = x - i; val q = y - k
        return (fleck(i, k) * (1 - p) + fleck(i + 1, k) * p) * (1 - q) + (fleck(i, k + 1) * (1 - p) + fleck(i + 1, k + 1) * p) * q
    }

    private fun ort(s: Double) = if (s * 1000 < auf) Flug.bahn(doubleArrayOf(0.4, -11.9, 2.6), v0, doubleArrayOf(s), spin)
    else Flug.bahn(doubleArrayOf(an[0], an[1], Platz.BALLRADIUS), ab, doubleArrayOf(s - auf / 1000.0), 0.0)

    /** Bild zur Zeit t; der Schlag passiert nach [VORLAUF] Sekunden. */
    fun zeichne(b: YuvBild, t: Double) {
        leer.y.copyInto(b.y); leer.u.copyInto(b.u); leer.v.copyInto(b.v)
        val s = t - VORLAUF
        if (menschen) { mensch(b, 1.0 + 2 * t, 12.4, HEMD_HINTEN); mensch(b, -1.2 - 2 * t, -12.4, HEMD_VORN) }
        if (s < 0) return
        val q = ort(s)
        val p = kamera.projiziere(q[0], q[1], q[2])
        ball(b, p[0], p[1], maxOf(2.0, kamera.f * Platz.BALLRADIUS / kamera.tiefe(q[0], q[1], q[2])))
    }

    /** 1,80 m hoch, 50 cm breit: oben das Hemd, unten graue Hose. */
    private fun mensch(b: YuvBild, x: Double, y: Double, hemd: IntArray) {
        val fuss = kamera.projiziere(x, y, 0.0); val kopf = kamera.projiziere(x, y, 1.8)
        val halb = kamera.projiziere(x + 0.25, y, 0.9)[0] - kamera.projiziere(x, y, 0.9)[0]
        for (z in maxOf(0, kopf[1].toInt())..minOf(b.h - 1, fuss[1].toInt())) for (s in maxOf(0, (kopf[0] - halb).toInt())..minOf(b.w - 1, (kopf[0] + halb).toInt())) {
            val oben = z < 0.5 * (kopf[1] + fuss[1])
            b.y[z * b.w + s] = (if (oben) hemd[0] else 45).toByte()
            val c = z / 2 * (b.w / 2) + s / 2
            b.u[c] = (if (oben) hemd[1] else 128).toByte(); b.v[c] = (if (oben) hemd[2] else 128).toByte()
        }
    }

    val abflugKmh = hypot2(hypot2(v0[0], v0[1]), v0[2]) * 3.6

    /** null, wenn der Aufsprung zur richtigen Zeit am richtigen Ort liegt, sonst die Abweichung. */
    fun pruefeAufsprung(t: Double, x: Double, y: Double): String? {
        val soll = VORLAUF + auf / 1000.0
        return if (abs(t - soll) < 0.03 && abs(x - an[0]) < 0.2 && abs(y - an[1]) < 0.4) null
        else "Aufsprung bei $t s ($x, $y) statt $soll s (${an[0]}, ${an[1]})"
    }

    /** Ballmitte im Bild zur Zeit t. */
    fun ballBei(t: Double): DoubleArray = ort(t - VORLAUF).let { kamera.projiziere(it[0], it[1], it[2]) }

    companion object {
        const val VORLAUF = 0.1
        val HEMD_HINTEN = intArrayOf(225, 128, 128) // weiß
        val HEMD_VORN = intArrayOf(35, 160, 110) // dunkelblau

        fun ball(b: YuvBild, u: Double, v: Double, r: Double) {
            for (y in (v - r - 1).toInt()..(v + r + 2).toInt()) for (x in (u - r - 1).toInt()..(u + r + 2).toInt()) {
                if (x !in 0 until b.w || y !in 0 until b.h || hypot2(x - u, y - v) > r) continue
                b.y[y * b.w + x] = 200.toByte()
                val c = y / 2 * (b.w / 2) + x / 2
                b.u[c] = 70; b.v[c] = 135.toByte()
            }
        }

        /** Ersatz für das neuronale Netz: Rot minus Blau, nur der gelbe Ball hebt sich vom grauen Bild ab. */
        val GELB_NETZ = Ballnetz { e ->
            val n = Auswerter.B * Auswerter.H
            ByteArray(3 * n) {
                val q = it / n * 3 * n + it % n
                if ((e[q].toInt() and 255) - (e[q + 2 * n].toInt() and 255) > 60) -1 else 0
            }
        }
    }
}
