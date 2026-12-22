package app.ballistic.probe

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import app.ballistic.kern.Platz

/** Liegt über dem Video: Ballspur, Aufsprünge mit In/Out, letzter Schlag und kleine Platzkarte. */
class Einblendung(ctx: Context, private val erg: Ergebnis) : View(ctx) {
    var bild = 0
        set(i) { field = i; invalidate() }
    var linien = false
        set(an) { field = an; invalidate() }

    private val dp = resources.displayMetrics.density
    private val strich = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val voll = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gross = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 17 * dp; isFakeBoldText = true }
    private val klein = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(215, 220, 228); textSize = 12.5f * dp }
    private val tafel = Color.argb(185, 18, 24, 32)

    override fun onDraw(c: Canvas) {
        val e = Einpassung(width, height, erg.breite, erg.hoehe)
        val jetzt = bild / erg.fps
        if (linien) {
            strich.color = Color.rgb(80, 230, 120)
            strich.strokeWidth = dp
            zeichneLinien(c, e, erg.kamera, erg.linse, strich)
        }
        spur(c, e)
        for (m in erg.marken) if (m.aufsprung && jetzt >= m.t && jetzt < m.t + 1.5) aufsprung(c, e, m)
        karte(c, jetzt)
        erg.marken.lastOrNull { !it.aufsprung && it.t <= jetzt && jetzt < it.t + 3 }?.let { text(c, it) }
    }

    private fun spur(c: Canvas, e: Einpassung) {
        val lang = (0.45 * erg.fps).toInt()
        var vor = -1
        for (i in maxOf(0, bild - lang)..minOf(bild, erg.u.size - 1)) {
            if (erg.u[i].isNaN()) continue
            if (vor >= 0 && i - vor <= 4) {
                val alter = (bild - i).toFloat() / lang
                strich.color = Color.argb((220 * (1 - alter)).toInt() + 20, 255, 225, 40)
                strich.strokeWidth = (3.5f - 2.3f * alter) * dp
                c.drawLine(e.x(erg.u[vor]), e.y(erg.v[vor]), e.x(erg.u[i]), e.y(erg.v[i]), strich)
            }
            vor = i
        }
    }

    private fun aufsprung(c: Canvas, e: Einpassung, m: Marke) {
        val p = erg.kamera.projiziere(m.x, m.y).let { erg.linse.verzerre(it[0], it[1]) }
        val x = e.x(p[0]); val y = e.y(p[1])
        strich.color = farbeFuer(m.urteil)
        strich.strokeWidth = 2 * dp
        // Am Boden liegender Kreis: hinten flacher als vorn
        val rx = 11 * dp
        c.drawOval(x - rx, y - rx * 0.4f, x + rx, y + rx * 0.4f, strich)
        val breite = maxOf(gross.measureText(m.titel), klein.measureText(m.zusatz)) + 16 * dp
        val lx = (x - breite / 2).coerceIn(4 * dp, maxOf(4 * dp, width - breite - 4 * dp))
        val oben = if (y > 74 * dp) y - 64 * dp else y + 14 * dp
        voll.color = tafel
        c.drawRoundRect(lx, oben, lx + breite, oben + 46 * dp, 7 * dp, 7 * dp, voll)
        gross.color = farbeFuer(m.urteil)
        c.drawText(m.titel, lx + 8 * dp, oben + 20 * dp, gross)
        c.drawText(m.zusatz, lx + 8 * dp, oben + 38 * dp, klein)
        gross.color = Color.WHITE
    }

    private fun text(c: Canvas, m: Marke) {
        val breite = maxOf(gross.measureText(m.titel), klein.measureText(m.zusatz)) + 20 * dp
        val x = KARTE_B * dp + 24 * dp
        voll.color = tafel
        c.drawRoundRect(x, 12 * dp, x + breite, 60 * dp, 7 * dp, 7 * dp, voll)
        c.drawText(m.titel, x + 10 * dp, 33 * dp, gross)
        c.drawText(m.zusatz, x + 10 * dp, 51 * dp, klein)
    }

    /** Platz von oben, unten ist die Kameraseite. Gefüllt = IN, Ring = OUT, Raute = zu knapp. */
    private fun karte(c: Canvas, jetzt: Double) {
        val k = RectF(12 * dp, 12 * dp, (12 + KARTE_B) * dp, (12 + KARTE_H) * dp)
        voll.color = tafel
        c.drawRoundRect(k, 7 * dp, 7 * dp, voll)
        val m = k.height() / 31f // Meter -> Pixel, rundum etwas Auslauf
        fun x(q: Double) = k.centerX() + (q.coerceIn(-7.6, 7.6) * m).toFloat()
        fun y(q: Double) = k.centerY() - (q.coerceIn(-15.0, 15.0) * m).toFloat()
        strich.color = Color.rgb(150, 160, 172)
        strich.strokeWidth = dp
        for (l in Platz.LINIEN) c.drawLine(x(l[0]), y(l[1]), x(l[2]), y(l[3]), strich)
        strich.color = Color.WHITE
        c.drawLine(x(-6.4), y(0.0), x(6.4), y(0.0), strich)
        val auf = erg.marken.filter { it.aufsprung && it.t <= jetzt }
        for (a in auf.takeLast(5)) {
            val letzter = a === auf.last()
            val farbe = farbeFuer(a.urteil)
            voll.color = if (letzter) farbe else Color.argb(130, Color.red(farbe), Color.green(farbe), Color.blue(farbe))
            strich.color = voll.color
            strich.strokeWidth = 1.8f * dp
            val r = (if (letzter) 4.5f else 3f) * dp
            when (a.urteil) {
                "IN" -> c.drawCircle(x(a.x), y(a.y), r, voll)
                "OUT" -> c.drawCircle(x(a.x), y(a.y), r, strich)
                else -> { c.save(); c.rotate(45f, x(a.x), y(a.y)); c.drawRect(x(a.x) - r, y(a.y) - r, x(a.x) + r, y(a.y) + r, strich); c.restore() }
            }
        }
        // Flug des letzten Schlags als Linie
        val s = erg.marken.lastOrNull { !it.aufsprung && it.t <= jetzt } ?: return
        val ziel = erg.marken.firstOrNull { it.t > s.t }?.takeIf { it.aufsprung && jetzt < it.t + 3 } ?: return
        val f = ((jetzt - s.t) / (ziel.t - s.t)).coerceIn(0.0, 1.0)
        strich.color = Color.rgb(255, 225, 40)
        strich.strokeWidth = 1.5f * dp
        c.drawLine(x(s.x), y(s.y), x(s.x + f * (ziel.x - s.x)), y(s.y + f * (ziel.y - s.y)), strich)
    }

    private companion object { const val KARTE_B = 92; const val KARTE_H = 176 }
}
