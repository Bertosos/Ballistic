package app.ballistic.probe

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import app.ballistic.kern.Zeitlupe

/** Malt einen Schlag noch einmal langsam, dabei blendet sich ab dem Treffen die Ballspur ein. Sonst ist zu sehen, was anzeige einblendet. */
internal class Zeitlupenfilm(ctx: Context, private val e: Ergebnis, private val m: Mischer, d: Dekoder, anzeige: Anzeige) {
    private val holer = Bildholer(e, m, d)
    private val anzeige = anzeige.kopie()
    private val schild = Zeitlupenschild(ctx)
    private lateinit var lupe: Zeitlupe

    fun beginne(l: Zeitlupe) {
        lupe = l
        holer.springe(holer.nummer(l.von))
    }

    /** Das Bild, das s Sekunden nach dem Beginn zu sehen ist; danach fehlt nur noch [Mischer.zeige]. darueber: liegt ganz oben. */
    fun male(s: Double, darueber: (Canvas) -> Unit = {}) {
        val bild = holer.nummer(minOf(lupe.bis, lupe.von + s * Zeitlupe.tempo(e.fps)))
        holer.hole(bild)
        m.video()
        m.ebene { c -> anzeige.zeichne(c, m.b, m.h, bild, schlag = holer.nummer(lupe.schlag)); schild.zeichne(c, m.b.toFloat(), m.h.toFloat()); darueber(c) }
    }
}

/** „ZEITLUPE“ oben rechts, schräg wie die [Titelkarte]. */
internal class Zeitlupenschild(ctx: Context) {
    private val voll = Paint(Paint.ANTI_ALIAS_FLAG)
    private val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Schrift.fett(ctx); color = Color.WHITE }
    private val form = Path()

    fun zeichne(c: Canvas, b: Float, h: Float) {
        schrift.textSize = 0.045f * h
        val hoch = 0.06f * h; val oben = 0.03f * h; val schraeg = 0.3f * hoch
        val links = b - schrift.measureText(TEXT) - 0.075f * h
        fun streifen(l: Float, r: Float, farbe: Int) {
            voll.color = farbe
            c.drawPath(form.apply { rewind(); moveTo(l + schraeg, oben); lineTo(r + schraeg, oben); lineTo(r, oben + hoch); lineTo(l, oben + hoch); close() }, voll)
        }
        streifen(links - 0.012f * h, links + 1, Anzeigetafel.TUERKIS)
        streifen(links, b + schraeg, Anzeigetafel.BLAU)
        c.drawText(TEXT, links + 0.035f * h, oben + hoch / 2 - (schrift.ascent() + schrift.descent()) / 2, schrift)
    }

    private companion object { const val TEXT = "ZEITLUPE" }
}
