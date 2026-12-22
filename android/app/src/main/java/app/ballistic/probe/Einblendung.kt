package app.ballistic.probe

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import app.ballistic.kern.Platz

/** Liegt im Player über dem Video. */
class Einblendung(ctx: Context, val anzeige: Anzeige) : View(ctx) {
    var bild = 0
        set(i) { field = i; invalidate() }

    override fun onDraw(c: Canvas) = anzeige.zeichne(c, width, height, bild)
}

/**
 * Zeichnet Ballspur, Aufsprünge mit In/Out, letzten Schlag und Platzkarte über ein Videobild. Alle Größen hängen an
 * der Bildhöhe, damit Player und exportiertes Video gleich aussehen. Nicht aus mehreren Threads zugleich benutzen.
 */
class Anzeige(private val erg: Ergebnis, var spur: Boolean = true, var karte: Boolean = true, var linien: Boolean = false) {
    private val strich = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val voll = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gross = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val klein = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(215, 220, 228) }
    private val tafel = Color.argb(175, 18, 24, 32)
    private var p = 1f // ein Prozent der Bildhöhe

    fun zeichne(c: Canvas, breite: Int, hoehe: Int, bild: Int) {
        val e = Einpassung(breite, hoehe, erg.breite, erg.hoehe)
        p = e.rahmen.height() / 100
        gross.textSize = 3.1f * p
        klein.textSize = 2.4f * p
        val jetzt = bild / erg.fps
        if (linien) {
            strich.color = Color.rgb(80, 230, 120)
            strich.strokeWidth = 0.3f * p
            zeichneLinien(c, e, erg.kamera, erg.linse, strich)
        }
        if (spur) spur(c, e, bild)
        for (m in erg.marken) if (m.aufsprung && jetzt >= m.t && jetzt < m.t + 1.5) aufsprung(c, e, m, breite, hoehe)
        if (karte) karte(c, jetzt)
        erg.marken.lastOrNull { !it.aufsprung && it.t <= jetzt && jetzt < it.t + 3 }?.let {
            tafel(c, (if (karte) RAND + KARTE_B + 1.5f else RAND) * p, RAND * p, it, Color.WHITE)
        }
    }

    private fun spur(c: Canvas, e: Einpassung, bild: Int) {
        val lang = (0.45 * erg.fps).toInt()
        var vor = -1
        for (i in maxOf(0, bild - lang)..minOf(bild, erg.u.size - 1)) {
            if (erg.u[i].isNaN()) continue
            if (vor >= 0 && i - vor <= 4) {
                val alter = (bild - i).toFloat() / lang
                strich.color = Color.argb((220 * (1 - alter)).toInt() + 20, 255, 225, 40)
                strich.strokeWidth = (1.2f - 0.8f * alter) * p
                c.drawLine(e.x(erg.u[vor]), e.y(erg.v[vor]), e.x(erg.u[i]), e.y(erg.v[i]), strich)
            }
            vor = i
        }
    }

    private fun aufsprung(c: Canvas, e: Einpassung, m: Marke, bildbreite: Int, bildhoehe: Int) {
        val q = erg.kamera.projiziere(m.x, m.y).let { erg.linse.verzerre(it[0], it[1]) }
        val x = e.x(q[0]); val y = e.y(q[1])
        strich.color = farbeFuer(m.urteil)
        strich.strokeWidth = 0.5f * p
        // Am Boden liegender Kreis: hinten flacher als vorn
        val rx = 3 * p
        c.drawOval(x - rx, y - rx * 0.4f, x + rx, y + rx * 0.4f, strich)
        val b = tafelbreite(m); val h = tafelhoehe(m)
        val links = (x - b / 2).coerceIn(p, maxOf(p, bildbreite - b - p))
        // Darunter, denn nach dem Aufsprung steigt der Ball und wäre sonst verdeckt
        tafel(c, links, if (y + h + 4 * p < bildhoehe) y + 3 * p else y - h - 3 * p, m, farbeFuer(m.urteil))
    }

    private fun tafelbreite(m: Marke) = maxOf(gross.measureText(m.titel), klein.measureText(m.zusatz)) + 2.8f * p
    private fun tafelhoehe(m: Marke) = (if (m.zusatz.isEmpty()) 5f else 8.2f) * p

    private fun tafel(c: Canvas, x: Float, y: Float, m: Marke, farbe: Int) {
        voll.color = tafel
        c.drawRoundRect(x, y, x + tafelbreite(m), y + tafelhoehe(m), 1.2f * p, 1.2f * p, voll)
        gross.color = farbe
        c.drawText(m.titel, x + 1.4f * p, y + 3.6f * p, gross)
        c.drawText(m.zusatz, x + 1.4f * p, y + 6.8f * p, klein)
    }

    /** Platz von oben, unten ist die Kameraseite. Gefüllt = IN, Ring = OUT, Raute = zu knapp. */
    private fun karte(c: Canvas, jetzt: Double) {
        val k = RectF(RAND * p, RAND * p, (RAND + KARTE_B) * p, (RAND + KARTE_H) * p)
        voll.color = tafel
        c.drawRoundRect(k, 1.2f * p, 1.2f * p, voll)
        val m = k.height() / 31f // Meter -> Pixel, rundum etwas Auslauf
        fun x(q: Double) = k.centerX() + (q.coerceIn(-7.6, 7.6) * m).toFloat()
        fun y(q: Double) = k.centerY() - (q.coerceIn(-15.0, 15.0) * m).toFloat()
        strich.color = Color.rgb(150, 160, 172)
        strich.strokeWidth = 0.2f * p
        for (l in Platz.LINIEN) c.drawLine(x(l[0]), y(l[1]), x(l[2]), y(l[3]), strich)
        strich.color = Color.WHITE
        c.drawLine(x(-6.4), y(0.0), x(6.4), y(0.0), strich)
        val auf = erg.marken.filter { it.aufsprung && it.t <= jetzt }
        for (a in auf.takeLast(5)) {
            val letzter = a === auf.last()
            val farbe = farbeFuer(a.urteil)
            voll.color = if (letzter) farbe else Color.argb(130, Color.red(farbe), Color.green(farbe), Color.blue(farbe))
            strich.color = voll.color
            strich.strokeWidth = 0.4f * p
            val r = (if (letzter) 1.1f else 0.75f) * p
            when (a.urteil) {
                "IN" -> c.drawCircle(x(a.x), y(a.y), r, voll)
                "OUT" -> c.drawCircle(x(a.x), y(a.y), r, strich)
                else -> { c.save(); c.rotate(45f, x(a.x), y(a.y)); c.drawRect(x(a.x) - r, y(a.y) - r, x(a.x) + r, y(a.y) + r, strich); c.restore() }
            }
        }
        // Flug des letzten Schlags als Linie
        val s = erg.marken.lastOrNull { !it.aufsprung && it.t <= jetzt }?.takeIf { it.ortBekannt } ?: return
        val ziel = erg.marken.firstOrNull { it.t > s.t }?.takeIf { it.aufsprung && jetzt < it.t + 3 } ?: return
        val f = ((jetzt - s.t) / (ziel.t - s.t)).coerceIn(0.0, 1.0)
        strich.color = Color.rgb(255, 225, 40)
        strich.strokeWidth = 0.35f * p
        c.drawLine(x(s.x), y(s.y), x(s.x + f * (ziel.x - s.x)), y(s.y + f * (ziel.y - s.y)), strich)
    }

    // in Prozent der Bildhöhe
    private companion object { const val RAND = 2f; const val KARTE_B = 18f; const val KARTE_H = 34f }
}
