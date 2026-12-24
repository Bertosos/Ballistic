package app.ballistic.probe

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import app.ballistic.kern.Kamera
import app.ballistic.kern.Linse
import app.ballistic.kern.Platz
import app.ballistic.kern.Schlagart
import app.ballistic.kern.YuvBild

fun farbeFuer(urteil: String) = when (urteil) {
    "IN" -> Color.rgb(90, 210, 110)
    "OUT" -> Color.rgb(255, 95, 80)
    else -> Color.rgb(255, 200, 60)
}

/** Gold und Violett sind auch bei Farbschwäche zu unterscheiden und stehen sonst für nichts. null: nicht erkannt. */
fun farbeFuer(art: Schlagart?) = when (art) {
    Schlagart.VORHAND -> Color.rgb(201, 147, 0)
    Schlagart.RUECKHAND -> Color.rgb(160, 139, 240)
    null -> Bausteine.GRAU
}

fun bitmap(b: YuvBild): Bitmap {
    val p = IntArray(b.w * b.h) { b.rgb(it % b.w, it / b.w) or (0xFF shl 24) }
    return Bitmap.createBitmap(p, b.w, b.h, Bitmap.Config.ARGB_8888)
}

/** Vergrößerter Ausschnitt des Videos: welche Stelle [Bildpunkte] in der Mitte steht und wie stark vergrößert ist. */
class Lupe(private val bildB: Int, private val bildH: Int) {
    var faktor = 1f; private set
    var mx = bildB / 2f; private set
    var my = bildH / 2f; private set
    val an get() = faktor > 1.01f

    fun stelle(x: Float, y: Float, f: Float) {
        faktor = f.coerceIn(1f, MAX)
        val b = bildB / 2f / faktor; val h = bildH / 2f / faktor
        mx = x.coerceIn(b, bildB - b) // nicht über den Bildrand hinaus
        my = y.coerceIn(h, bildH - h)
    }

    /** Um den Bildpunkt (x, y) herum vergrößern, sodass er an seiner Stelle bleibt. */
    fun zoome(k: Float, x: Float, y: Float) {
        val f = (faktor * k).coerceIn(1f, MAX)
        stelle(x + (mx - x) * faktor / f, y + (my - y) * faktor / f, f)
    }

    fun aus() = stelle(0f, 0f, 1f)

    private companion object { const val MAX = 16f }
}

/** Lage eines Videobilds in einer Ansicht: ganz sichtbar und mittig oder der Ausschnitt der Lupe. */
class Einpassung(ansichtB: Int, ansichtH: Int, private val bildB: Int, private val bildH: Int, lupe: Lupe? = null) {
    val m = minOf(ansichtB.toFloat() / bildB, ansichtH.toFloat() / bildH) * (lupe?.faktor ?: 1f)
    val x0 = ansichtB / 2f - m * (lupe?.mx ?: (bildB / 2f))
    val y0 = ansichtH / 2f - m * (lupe?.my ?: (bildH / 2f))
    fun x(u: Double) = x0 + m * (u + 0.5).toFloat()
    fun y(v: Double) = y0 + m * (v + 0.5).toFloat()
    val rahmen get() = RectF(x0, y0, x0 + m * bildB, y0 + m * bildH)
}

/** Platzlinien ins Videobild zeichnen, mit Krümmung durch das Objektiv. */
fun zeichneLinien(c: Canvas, e: Einpassung, kam: Kamera, linse: Linse, farbe: Paint) {
    for (l in Platz.LINIEN) {
        var vorher: DoubleArray? = null
        for (i in 0..24) {
            val x = l[0] + (l[2] - l[0]) * i / 24; val y = l[1] + (l[3] - l[1]) * i / 24
            val p = if (kam.tiefe(x, y, 0.0) > 0.5) kam.projiziere(x, y).let { linse.verzerre(it[0], it[1]) } else null
            val v = vorher
            if (p != null && v != null) c.drawLine(e.x(v[0]), e.y(v[1]), e.x(p[0]), e.y(p[1]), farbe)
            vorher = p
        }
    }
}
