package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.TIEF

/** Spielstand auf Ziffernplatten mit einem Loch zum Aufhängen, wie an der Tafel im Verein. Nicht aus mehreren Threads zugleich benutzen. */
internal class Zifferntafel(ctx: Context) {
    private val normal = Schrift.normal(ctx)
    private val fett = Schrift.fett(ctx)
    private val flaeche = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rand = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = PLATTENRAND }
    private val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = Bausteine.ZIFFERN }

    private fun saetze(zeilen: List<Tafelzeile>) = List(zeilen.maxOf { it.saetze.size }) { k -> if (zeilen.any { it.saetze[k] > 9 }) PUNKTE else PLATTE } // ein Match-Tiebreak braucht mehr Platz

    private fun stelleSchrift(z: Tafelzeile, h: Float) { schrift.typeface = if (z.matt) normal else fett; schrift.textSize = NAME * h }

    /** So breit wird die Tafel, wenn alle Namen ganz hineinpassen. */
    fun breite(h: Float, zeilen: List<Tafelzeile>) = zeilen.maxOf { stelleSchrift(it, h); schrift.measureText(it.name) } + (LINKS + LUFT + PLATTE + PUNKTE + saetze(zeilen).sum() + ENDE) * h

    /** h: Höhe einer Zeile; ist die breite zu klein, werden die Namen schmaler. */
    fun zeichne(c: Canvas, x: Float, y: Float, h: Float, zeilen: List<Tafelzeile>, breite: Float) {
        val saetze = saetze(zeilen)
        val punkteX = x + breite - (PUNKTE + ENDE) * h
        val spieleX = punkteX - PLATTE * h
        val platz = spieleX - saetze.sum() * h - LUFT * h - (x + LINKS * h)
        fun mitte(s: String, um: Float, o: Float, farbe: Int) {
            schrift.textSize = ZIFFER * h
            schrift.color = farbe
            c.drawText(s, um - schrift.measureText(s) / 2, o + h / 2 + 0.36f * schrift.textSize + 0.03f * h, schrift)
        }
        fun platte(links: Float, breit: Float, o: Float, s: String, farbe: Int) {
            val l = links + 0.045f * h; val r = links + (breit - 0.045f) * h; val oben = o + 0.045f * h; val unten = o + 0.955f * h
            flaeche.color = TIEF
            c.drawRoundRect(l, oben, r, unten, 0.08f * h, 0.08f * h, flaeche)
            rand.strokeWidth = maxOf(1f, 0.035f * h)
            c.drawRoundRect(l, oben, r, unten, 0.08f * h, 0.08f * h, rand)
            flaeche.color = LOCH
            c.drawCircle((l + r) / 2, oben + 0.115f * h, 0.055f * h, flaeche)
            mitte(s, (l + r) / 2, o, farbe)
        }
        for ((i, z) in zeilen.withIndex()) {
            val o = y + i * h
            if (z.aufschlag) { flaeche.color = GELB; c.drawCircle(x + 0.24f * h, o + h / 2, 0.135f * h, flaeche) }
            stelleSchrift(z, h)
            schrift.color = if (z.matt) GRAU else HELL
            schrift.textScaleX = minOf(1f, platz / maxOf(1f, schrift.measureText(z.name)))
            c.drawText(z.name, x + LINKS * h, o + h / 2 + 0.36f * schrift.textSize, schrift)
            schrift.textScaleX = 1f
            for ((k, s) in z.saetze.withIndex()) platte(spieleX - saetze.drop(k).sum() * h, saetze[k], o, "$s", GRAU)
            platte(spieleX, PLATTE, o, "${z.spiele}", if (z.matt) GRAU else HELL)
            platte(punkteX, PUNKTE, o, z.punkte ?: "–", if (z.matt) GRAU else GELB)
        }
    }

    private companion object {
        val PLATTENRAND = Color.rgb(58, 87, 72)
        val LOCH = Color.rgb(109, 146, 128)

        // in Zeilenhöhen
        const val LINKS = 0.54f // davor der Punkt für den Aufschläger
        const val LUFT = 0.25f
        const val PLATTE = 0.98f
        const val PUNKTE = 1.32f
        const val ENDE = 0.06f
        const val NAME = 0.76f
        const val ZIFFER = 0.72f
    }
}

/** Die Tafel als Zeile der Punkteliste. */
@SuppressLint("ViewConstructor")
internal class Plattenansicht(ctx: Context, private val zeilen: List<Tafelzeile>, private val h: Float) : View(ctx) {
    private val tafel = Zifferntafel(ctx)

    override fun onMeasure(bm: Int, hm: Int) = setMeasuredDimension(MeasureSpec.getSize(bm), Math.round(2 * h))
    override fun onDraw(c: Canvas) = tafel.zeichne(c, 0f, 0f, h, zeilen, width.toFloat())
}
