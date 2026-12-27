package app.ballistic.probe

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Der Tennisball der Animation: neongelb mit weicher Kante und weißer Naht, maßstäblich und deshalb meist klein. Er dreht sich vorwärts
 * um die Querachse des Flugs. Die Drehung ist nur Optik ([UMDREHUNGEN] ist angenommen), die App misst sie nicht.
 */
internal class Tennisball {
    private var bild: Bitmap? = null
    private var punkte = IntArray(0)
    private val farbe = Paint(Paint.FILTER_BITMAP_FLAG)

    /** x, y, r: Mitte und Halbmesser [Bildpunkte]. blick: Drehmatrix der Kamera. richtung: waagrechte Flugrichtung [rad]. bisAuf: Zeit bis zum Aufsprung [s]. */
    fun male(c: Canvas, x: Float, y: Float, r: Float, blick: DoubleArray, richtung: Double, bisAuf: Double, deckkraft: Double) {
        val n = 2 * ceil(r * 1.05f + 1.5f).toInt()
        if (punkte.size < n * n) punkte = IntArray(n * n)
        val links = floor(x).toInt() - n / 2; val oben = floor(y).toInt() - n / 2
        rechne(punkte, n, x - links, y - oben, r.toDouble(), blick, lage(richtung, bisAuf))
        val b = bild?.takeIf { it.width >= n } ?: Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888).also { bild = it }
        b.setPixels(punkte, 0, n, 0, 0, n, n)
        farbe.alpha = (255 * deckkraft).toInt().coerceIn(0, 255)
        c.drawBitmap(b, Rect(0, 0, n, n), RectF(links.toFloat(), oben.toFloat(), (links + n).toFloat(), (oben + n).toFloat()), farbe)
    }

    companion object {
        const val UMDREHUNGEN = 30.0 // je Sekunde, 1800 je Minute
        private const val NAHT = 0.080 // rad; halbe Breite der Naht
        private const val RAND = 0.035 // Anteil des Halbmessers; so weich ist die Kante
        private val SCHATTEN = doubleArrayOf(176.0, 172.0, 8.0)
        private val MITTE = doubleArrayOf(232.0, 238.0, 34.0)
        private val HELL = doubleArrayOf(250.0, 255.0, 128.0)
        private val WEISS = doubleArrayOf(255.0, 255.0, 252.0)
        /** Von dort kommt das Licht [Platz]. */ private val LICHT = doubleArrayOf(-0.35, -0.45, 0.82).let { l -> sqrt(l.sumOf { it * it }).let { n -> DoubleArray(3) { l[it] / n } } }

        /** Winkel zur Naht über Länge und Breite auf dem Ball; einmal gerechnet, danach nur noch abgelesen. */
        private const val LANG = 384
        private const val BREIT = 192
        private val abstand: FloatArray by lazy {
            val a = 0.72; val b = 0.28 // die übliche Raumkurve der Naht
            val naht = Array(360) {
                val t = 2 * PI * it / 360
                doubleArrayOf(a * cos(t) + b * cos(3 * t), a * sin(t) - b * sin(3 * t), 2 * sqrt(a * b) * sin(2 * t))
            }
            FloatArray(LANG * (BREIT + 1)) { i ->
                val lang = 2 * PI * (i % LANG) / LANG; val hoch = PI * (i / LANG) / BREIT
                val x = sin(hoch) * cos(lang); val y = sin(hoch) * sin(lang); val z = cos(hoch)
                acos(naht.maxOf { it[0] * x + it[1] * y + it[2] * z }.coerceIn(-1.0, 1.0)).toFloat()
            }
        }

        private fun zurNaht(x: Double, y: Double, z: Double): Double {
            val u = (atan2(y, x) / (2 * PI) + 1) * LANG; val v = acos(z.coerceIn(-1.0, 1.0)) / PI * BREIT
            val i = u.toInt(); val j = min(v.toInt(), BREIT - 1); val a = u - i; val b = v - j
            fun t(p: Int, q: Int) = abstand[q * LANG + p % LANG]
            return (1 - b) * ((1 - a) * t(i, j) + a * t(i + 1, j)) + b * ((1 - a) * t(i, j + 1) + a * t(i + 1, j + 1))
        }

        private fun mal(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { a[it / 3 * 3] * b[it % 3] + a[it / 3 * 3 + 1] * b[3 + it % 3] + a[it / 3 * 3 + 2] * b[6 + it % 3] }

        private fun drehung(x: Double, y: Double, z: Double, w: Double): DoubleArray {
            val c = cos(w); val s = sin(w); val d = 1 - c
            return doubleArrayOf(c + x * x * d, x * y * d - z * s, x * z * d + y * s, y * x * d + z * s, c + y * y * d, y * z * d - x * s, z * x * d - y * s, z * y * d + x * s, c + z * z * d)
        }

        private val ANFANG = mal(drehung(1.0, 0.0, 0.0, 0.5), drehung(0.0, 1.0, 0.0, 0.35)) // beim Aufsprung ist die Naht gut zu sehen

        /** Wie der Ball liegt: Spalten sind seine Achsen [Platz]. */
        fun lage(richtung: Double, bisAuf: Double) = mal(drehung(-sin(richtung), cos(richtung), 0.0, -2 * PI * UMDREHUNGEN * max(0.0, bisAuf)), ANFANG)

        /** Der Ball um (mx, my) in den ersten n × n Werten von ziel, daneben durchsichtig. */
        fun rechne(ziel: IntArray, n: Int, mx: Float, my: Float, r: Double, k: DoubleArray, d: DoubleArray) {
            val fein = 1 / r
            val teile = if (r < 12) 4 else if (r < 48) 2 else 1 // Kante und Naht sind schon für sich weich
            val weich = max(RAND, fein)
            for (py in 0 until n) for (px in 0 until n) {
                var rot = 0.0; var gruen = 0.0; var blau = 0.0; var deckt = 0.0
                for (ty in 0 until teile) for (tx in 0 until teile) {
                    val a = (px + (tx + 0.5) / teile - mx) / r; val b = (py + (ty + 0.5) / teile - my) / r
                    val q = hypot(a, b)
                    val anteil = ((1 + RAND * 0.4 - q) / weich).coerceIn(0.0, 1.0)
                    if (anteil <= 0) continue
                    val c = -sqrt(max(0.0, 1 - q * q))
                    // Richtung vom Mittelpunkt: aus Sicht des Platzes, dann aus Sicht des Balls
                    val x = a * k[0] + b * k[3] + c * k[6]; val y = a * k[1] + b * k[4] + c * k[7]; val z = a * k[2] + b * k[5] + c * k[8]
                    val s = zurNaht(x * d[0] + y * d[3] + z * d[6], x * d[1] + y * d[4] + z * d[7], x * d[2] + y * d[5] + z * d[8])
                    val hell = (0.10 + 0.86 * ((x * LICHT[0] + y * LICHT[1] + z * LICHT[2]) * 0.5 + 0.5).coerceIn(0.0, 1.0).pow(1.7) - 0.12 * q.pow(8)).coerceIn(0.0, 1.0)
                    val weiss = ((NAHT - s) / fein + 0.5).coerceIn(0.0, 1.0)
                    val neben = 1 - 0.13 * exp(-((s - NAHT) / 0.035).pow(2)) // neben der Naht liegt ein Hauch Schatten
                    fun ton(i: Int): Double {
                        val filz = if (hell < 0.5) SCHATTEN[i] + (MITTE[i] - SCHATTEN[i]) * hell * 2 else MITTE[i] + (HELL[i] - MITTE[i]) * (hell * 2 - 1)
                        return (filz * neben * (1 - weiss) + WEISS[i] * (0.72 + 0.36 * hell).coerceAtMost(1.0) * weiss) * anteil
                    }
                    rot += ton(0); gruen += ton(1); blau += ton(2); deckt += anteil
                }
                ziel[py * n + px] = if (deckt <= 0) 0 else {
                    fun wert(t: Double) = (t / deckt + 0.5).toInt().coerceIn(0, 255)
                    ((255 * deckt / (teile * teile) + 0.5).toInt() shl 24) or (wert(rot) shl 16) or (wert(gruen) shl 8) or wert(blau)
                }
            }
        }
    }
}
