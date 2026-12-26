package app.ballistic.probe

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
    null -> Color.rgb(150, 162, 178)
}

/**
 * Ein Schlag auf einer Karte. Die Form sagt, welcher es war, die Füllung, wie es ausging: So geht es auch ohne Farbe. Nicht aus mehreren
 * Threads zugleich benutzen.
 */
class Schlagzeichen(/** Rand, damit sich Nachbarn abheben */ private val grund: Int) {
    enum class Form { /** Vorhand */ KREIS, /** Rückhand */ QUADRAT, /** Aufschlag */ DREIECK, /** nicht erkannt */ RAUTE }
    enum class Fuellung { /** im Feld oder gewonnen */ VOLL, /** im Aus oder verloren */ LEER, /** zu knapp */ PUNKT, /** Fehler */ KREUZ }

    private val voll = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strich = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val weg = Path()

    private fun form(c: Canvas, x: Float, y: Float, r: Float, form: Form, p: Paint) = when (form) {
        Form.KREIS -> c.drawCircle(x, y, r, p)
        Form.QUADRAT -> c.drawRect(x - 0.9f * r, y - 0.9f * r, x + 0.9f * r, y + 0.9f * r, p)
        Form.DREIECK -> c.drawPath(weg.apply { rewind(); moveTo(x, y - 1.15f * r); lineTo(x + 1.1f * r, y + 0.8f * r); lineTo(x - 1.1f * r, y + 0.8f * r); close() }, p)
        Form.RAUTE -> c.drawPath(weg.apply { rewind(); moveTo(x, y - 1.2f * r); lineTo(x + 1.2f * r, y); lineTo(x, y + 1.2f * r); lineTo(x - 1.2f * r, y); close() }, p)
    }

    /** r: halbe Größe [Pixel] */
    fun zeichne(c: Canvas, x: Float, y: Float, r: Float, form: Form, fuellung: Fuellung, farbe: Int) {
        val dick = 0.42f * r
        if (fuellung == Fuellung.KREUZ) {
            for ((f, b) in listOf(grund to 2.4f * dick, farbe to dick)) {
                strich.color = f; strich.strokeWidth = b
                c.drawLine(x - 0.95f * r, y - 0.95f * r, x + 0.95f * r, y + 0.95f * r, strich)
                c.drawLine(x - 0.95f * r, y + 0.95f * r, x + 0.95f * r, y - 0.95f * r, strich)
            }
            return
        }
        voll.color = grund
        form(c, x, y, r + 0.7f * dick, form, voll)
        if (fuellung == Fuellung.VOLL) { voll.color = farbe; return form(c, x, y, r, form, voll) }
        strich.color = farbe; strich.strokeWidth = dick
        form(c, x, y, r - dick / 2, form, strich)
        if (fuellung == Fuellung.PUNKT) { voll.color = farbe; c.drawCircle(x, y, 0.3f * r, voll) }
    }

    companion object {
        fun form(art: Schlagart?, aufschlag: Boolean = false) = if (aufschlag) Form.DREIECK else when (art) { Schlagart.VORHAND -> Form.KREIS; Schlagart.RUECKHAND -> Form.QUADRAT; null -> Form.RAUTE }
        fun fuellung(urteil: String) = when (urteil) { "IN" -> Fuellung.VOLL; "OUT" -> Fuellung.LEER; else -> Fuellung.PUNKT }
    }
}

/** IN mit Haken, OUT mit Kreuz, alles andere mit Raute: So ist das Urteil auch ohne Farbe zu erkennen. r: halbe Größe [Pixel]. */
fun zeichneUrteil(c: Canvas, urteil: String, x: Float, y: Float, r: Float, p: Paint) {
    p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.strokeWidth = 0.46f * r
    when (urteil) {
        "IN" -> c.drawPath(Path().apply { moveTo(x - r, y); lineTo(x - 0.25f * r, y + 0.75f * r); lineTo(x + r, y - 0.75f * r) }, p)
        "OUT" -> { c.drawLine(x - 0.8f * r, y - 0.8f * r, x + 0.8f * r, y + 0.8f * r, p); c.drawLine(x - 0.8f * r, y + 0.8f * r, x + 0.8f * r, y - 0.8f * r, p) }
        else -> c.drawPath(Path().apply { moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close() }, p)
    }
    p.style = Paint.Style.FILL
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
