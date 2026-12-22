package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import app.ballistic.kern.Kalibrierung
import app.ballistic.kern.Platz
import app.ballistic.kern.homographie
import app.ballistic.kern.hypot2

/**
 * Standbild mit Platzschablone. Fünf Punkte lassen sich verschieben; die gelben Linien zeigen sofort,
 * wie der Platz dann läge. Nach dem automatischen Anpassen erscheinen die gefundenen Linien grün.
 */
@SuppressLint("ViewConstructor")
class KalibrierAnsicht(ctx: Context, private val bild: Bitmap, start: Map<String, DoubleArray>, private val geaendert: () -> Unit) : View(ctx) {
    /** Bildpunkte (Pixel im Video) der Linienkreuzungen. */
    val punkte: LinkedHashMap<String, DoubleArray> = start.entries.associateTo(LinkedHashMap()) { it.key to it.value.copyOf() }
    var kalibrierung: Kalibrierung? = null
        set(k) {
            field = k
            if (k != null) for ((n, p) in punkte) {
                val q = Platz.PUNKTE.getValue(n)
                k.kamera.projiziere(q[0], q[1]).let { k.linse.verzerre(it[0], it[1]) }.copyInto(p)
            }
            invalidate()
        }

    private val dichte = resources.displayMetrics.density
    private val linie = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.5f * dichte }
    private val griff = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * dichte; color = Color.WHITE }
    private val glatt = Paint(Paint.FILTER_BITMAP_FLAG)
    private var aktiv: String? = null
    private var fx = 0f
    private var fy = 0f

    private fun passung() = Einpassung(width, height, bild.width, bild.height)

    override fun onDraw(c: Canvas) {
        zeichne(c, passung())
        val p = punkte[aktiv ?: return] ?: return
        // Lupe in der oberen Ecke gegenüber dem Finger
        val r = 62 * dichte
        val mx = if (fx < width / 2) width - r - 12 * dichte else r + 12 * dichte
        val my = r + 12 * dichte
        c.save()
        c.clipPath(Path().apply { addCircle(mx, my, r, Path.Direction.CW) })
        c.drawColor(Color.BLACK)
        val e = passung()
        c.translate(mx, my)
        c.scale(LUPE, LUPE)
        c.translate(-e.x(p[0]), -e.y(p[1]))
        zeichne(c, e, LUPE)
        c.restore()
        c.drawCircle(mx, my, r, griff)
    }

    private fun zeichne(c: Canvas, e: Einpassung, lupe: Float = 1f) {
        c.drawBitmap(bild, null, e.rahmen, glatt)
        linie.strokeWidth = 1.5f * dichte / lupe
        val k = kalibrierung
        if (k != null) {
            linie.color = Color.rgb(80, 230, 120)
            zeichneLinien(c, e, k.kamera, k.linse, linie)
        } else {
            linie.color = Color.rgb(255, 210, 60)
            schablone(c, e)
        }
        griff.strokeWidth = 2 * dichte / lupe
        for (p in punkte.values) c.drawCircle(e.x(p[0]), e.y(p[1]), 11 * dichte / lupe, griff)
    }

    /** Platz, wie er bei den jetzigen Punkten läge (ohne Objektivkrümmung). */
    private fun schablone(c: Canvas, e: Einpassung) {
        val h = homographie(punkte.keys.map { Platz.PUNKTE.getValue(it) }, punkte.values.toList())
        fun p(x: Double, y: Double): DoubleArray? {
            val w = h[6] * x + h[7] * y + h[8]
            if (w < 0.02) return null
            return doubleArrayOf((h[0] * x + h[1] * y + h[2]) / w, (h[3] * x + h[4] * y + h[5]) / w)
        }
        for (l in Platz.LINIEN) for (i in 0 until 12) {
            val a = p(l[0] + (l[2] - l[0]) * i / 12, l[1] + (l[3] - l[1]) * i / 12) ?: continue
            val b = p(l[0] + (l[2] - l[0]) * (i + 1) / 12, l[1] + (l[3] - l[1]) * (i + 1) / 12) ?: continue
            c.drawLine(e.x(a[0]), e.y(a[1]), e.x(b[0]), e.y(b[1]), linie)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!isEnabled) return false
        val e = passung()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                aktiv = punkte.entries.minByOrNull { hypot2(e.x(it.value[0]).toDouble() - ev.x, e.y(it.value[1]).toDouble() - ev.y) }
                    ?.takeIf { hypot2(e.x(it.value[0]).toDouble() - ev.x, e.y(it.value[1]).toDouble() - ev.y) < 60 * dichte }?.key ?: return false
            }
            MotionEvent.ACTION_MOVE -> punkte[aktiv]?.let { p ->
                // Halbe Fingerbewegung: genauer, und der Finger verdeckt den Punkt nicht
                p[0] = (p[0] + 0.5 * (ev.x - fx) / e.m).coerceIn(-0.2 * bild.width, 1.2 * bild.width)
                p[1] = (p[1] + 0.5 * (ev.y - fy) / e.m).coerceIn(0.0, 1.2 * bild.height)
                if (kalibrierung != null) kalibrierung = null
                geaendert()
            }
            else -> aktiv = null
        }
        fx = ev.x
        fy = ev.y
        invalidate()
        return true
    }

    private companion object { const val LUPE = 3f }
}
