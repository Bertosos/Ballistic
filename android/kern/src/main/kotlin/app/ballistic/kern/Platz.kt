package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Tennisplatz in Metern, von der Kamera aus gesehen: Ursprung Netzmitte am Boden, x nach rechts,
 * y von der Kamera weg (y < 0: vordere Hälfte), z nach oben. Maße gelten für die Außenkanten der Linien.
 */
object Platz {
    const val HALBE_LAENGE = 23.77 / 2
    const val EINZEL = 8.23 / 2
    const val DOPPEL = 10.97 / 2
    const val AUFSCHLAGLINIE = 6.40
    const val NETZ_MITTE = 0.914
    const val NETZ_PFOSTEN = 1.07
    const val BALLRADIUS = 0.0335

    /** Linienkreuzungen für die Kalibrierung (Namen wie in court.py). */
    val PUNKTE: Map<String, DoubleArray> = linkedMapOf(
        "far_left_doubles" to doubleArrayOf(-DOPPEL, HALBE_LAENGE),
        "far_left_singles" to doubleArrayOf(-EINZEL, HALBE_LAENGE),
        "far_right_singles" to doubleArrayOf(EINZEL, HALBE_LAENGE),
        "far_right_doubles" to doubleArrayOf(DOPPEL, HALBE_LAENGE),
        "far_service_left" to doubleArrayOf(-EINZEL, AUFSCHLAGLINIE),
        "far_service_T" to doubleArrayOf(0.0, AUFSCHLAGLINIE),
        "far_service_right" to doubleArrayOf(EINZEL, AUFSCHLAGLINIE),
        "near_service_left" to doubleArrayOf(-EINZEL, -AUFSCHLAGLINIE),
        "near_service_T" to doubleArrayOf(0.0, -AUFSCHLAGLINIE),
        "near_service_right" to doubleArrayOf(EINZEL, -AUFSCHLAGLINIE),
        "near_left_doubles" to doubleArrayOf(-DOPPEL, -HALBE_LAENGE),
        "near_left_singles" to doubleArrayOf(-EINZEL, -HALBE_LAENGE),
        "near_right_singles" to doubleArrayOf(EINZEL, -HALBE_LAENGE),
        "near_right_doubles" to doubleArrayOf(DOPPEL, -HALBE_LAENGE),
    )

    /** Linien als Strecken (x0, y0, x1, y1) zum Zeichnen. */
    val LINIEN: List<DoubleArray> = listOf(
        doubleArrayOf(-DOPPEL, -HALBE_LAENGE, DOPPEL, -HALBE_LAENGE),
        doubleArrayOf(-DOPPEL, HALBE_LAENGE, DOPPEL, HALBE_LAENGE),
        doubleArrayOf(-DOPPEL, -HALBE_LAENGE, -DOPPEL, HALBE_LAENGE),
        doubleArrayOf(DOPPEL, -HALBE_LAENGE, DOPPEL, HALBE_LAENGE),
        doubleArrayOf(-EINZEL, -HALBE_LAENGE, -EINZEL, HALBE_LAENGE),
        doubleArrayOf(EINZEL, -HALBE_LAENGE, EINZEL, HALBE_LAENGE),
        doubleArrayOf(-EINZEL, -AUFSCHLAGLINIE, EINZEL, -AUFSCHLAGLINIE),
        doubleArrayOf(-EINZEL, AUFSCHLAGLINIE, EINZEL, AUFSCHLAGLINIE),
        doubleArrayOf(0.0, -AUFSCHLAGLINIE, 0.0, AUFSCHLAGLINIE),
    )

    fun netzhoehe(x: Double) = NETZ_MITTE + (NETZ_PFOSTEN - NETZ_MITTE) * min(abs(x), 6.4) / 6.4
}

enum class Seite { VORN, HINTEN; val andere get() = if (this == VORN) HINTEN else VORN }

/** Aufschlagfeld aus Sicht des Rückschlägers (Einstand = rechts). */
enum class Haelfte { EINSTAND, VORTEIL }

class Rechteck(private val x0: Double, private val x1: Double, private val y0: Double, private val y1: Double) {
    /** > 0: innerhalb (Abstand zur nächsten Kante), < 0: außerhalb. */
    fun abstand(x: Double, y: Double): Double {
        val dx = min(x - x0, x1 - x)
        val dy = min(y - y0, y1 - y)
        if (dx >= 0 && dy >= 0) return min(dx, dy)
        return -hypot2(max(0.0, -dx), max(0.0, -dy))
    }
}

fun halbfeld(ziel: Seite, doppel: Boolean = false): Rechteck {
    val b = if (doppel) Platz.DOPPEL else Platz.EINZEL
    return if (ziel == Seite.HINTEN) Rechteck(-b, b, 0.0, Platz.HALBE_LAENGE) else Rechteck(-b, b, -Platz.HALBE_LAENGE, 0.0)
}

fun aufschlagfeld(ziel: Seite, h: Haelfte): Rechteck {
    val y0 = if (ziel == Seite.HINTEN) 0.0 else -Platz.AUFSCHLAGLINIE
    val links = (h == Haelfte.EINSTAND) == (ziel == Seite.HINTEN)
    return if (links) Rechteck(-Platz.EINZEL, 0.0, y0, y0 + Platz.AUFSCHLAGLINIE)
    else Rechteck(0.0, Platz.EINZEL, y0, y0 + Platz.AUFSCHLAGLINIE)
}

class Linienurteil(val abstandM: Double, val unsicherM: Double) {
    val drin get() = abstandM >= 0
    val knapp get() = abs(abstandM) < unsicherM
    /** UNKLAR: Aufsprung zu ungenau gesehen; ZU KNAPP: gut gesehen, aber näher an der Linie, als sich messen lässt. */
    val text get() = if (!knapp) (if (drin) "IN" else "OUT") else if (unsicherM < 0.5) "ZU KNAPP" else "UNKLAR"
}

/** H (3x3) mit ziel ~ H·quelle aus mindestens 4 Punktpaaren (DLT mit Normalisierung). */
fun homographie(quelle: List<DoubleArray>, ziel: List<DoubleArray>): DoubleArray {
    require(quelle.size >= 4 && quelle.size == ziel.size) { "mindestens 4 Punktpaare nötig" }
    fun norm(p: List<DoubleArray>): DoubleArray {
        val cx = p.sumOf { it[0] } / p.size
        val cy = p.sumOf { it[1] } / p.size
        val d = p.sumOf { hypot2(it[0] - cx, it[1] - cy) } / p.size
        val s = if (d > 0) sqrt(2.0) / d else 1.0
        return doubleArrayOf(s, 0.0, -s * cx, 0.0, s, -s * cy, 0.0, 0.0, 1.0)
    }
    val ts = norm(quelle)
    val td = norm(ziel)
    val a = Array(9) { DoubleArray(9) }
    for (i in quelle.indices) {
        val x = ts[0] * quelle[i][0] + ts[2]; val y = ts[4] * quelle[i][1] + ts[5]
        val u = td[0] * ziel[i][0] + td[2]; val v = td[4] * ziel[i][1] + td[5]
        for (z in arrayOf(
            doubleArrayOf(-x, -y, -1.0, 0.0, 0.0, 0.0, u * x, u * y, u),
            doubleArrayOf(0.0, 0.0, 0.0, -x, -y, -1.0, v * x, v * y, v),
        )) for (p in 0..8) for (q in 0..8) a[p][q] += z[p] * z[q]
    }
    val (w, v) = eigenSymmetrisch(a)
    val k = w.indices.minBy { w[it] }
    val h = M3.mal(M3.mal(M3.inv(td), DoubleArray(9) { v[it][k] }), ts)
    return DoubleArray(9) { h[it] / h[8] }
}
