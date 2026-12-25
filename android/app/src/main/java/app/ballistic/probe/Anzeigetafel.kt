package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import java.util.Locale

/** Eine der beiden Zeilen: gewonnene Spiele in früheren Sätzen, im laufenden Satz und die Punkte im Spiel (null: unbekannt). */
class Tafelzeile(val name: String, val saetze: List<Int>, val spiele: Int, val punkte: String?, val aufschlag: Boolean, val matt: Boolean = false)

/** Was von dieser Videozeit [s] an auf der Tafel steht. */
class Tafelbild(val ab: Double, val zeilen: List<Tafelzeile>)

/** Spielstand wie im Tennisfernsehen: Name mit Aufschlagpunkt auf Schwarz, Spiele auf Blau, Punkte auf Grau. Nicht aus mehreren Threads zugleich benutzen. */
class Anzeigetafel {
    private val flaeche = Paint()
    private val punkt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TUERKIS }
    private val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif", Typeface.BOLD) }

    /** h: Höhe einer Zeile; breite: ganze Tafel, null: so breit wie nötig. */
    fun zeichne(c: Canvas, x: Float, y: Float, h: Float, zeilen: List<Tafelzeile>, breite: Float? = null) {
        schrift.textSize = 0.52f * h
        val namen = zeilen.map { it.name.uppercase(Locale.GERMANY) }
        val saetze = List(zeilen.maxOf { it.saetze.size }) { k -> if (zeilen.any { it.saetze[k] > 9 }) SATZ_BREIT else SATZ } // ein Match-Tiebreak braucht mehr Platz
        val rechts = (SPIELE + PUNKTE + saetze.sum()) * h
        val text = namen.maxOf { schrift.measureText(it) }
        val platz = if (breite == null) maxOf(text, 2 * h) else breite - rechts - (LINKS + LUFT) * h
        val spieleX = x + (LINKS + LUFT) * h + platz + saetze.sum() * h
        val punkteX = spieleX + SPIELE * h
        val fein = maxOf(1f, 0.028f * h)
        fun kasten(l: Float, o: Float, r: Float, u: Float, farbe: Int) { flaeche.color = farbe; c.drawRect(l, o, r, u, flaeche) }
        fun mitte(s: String, um: Float, o: Float, farbe: Int) { schrift.color = farbe; c.drawText(s, um - schrift.measureText(s) / 2, o + GRUNDLINIE * h, schrift) }

        kasten(x, y, spieleX, y + 2 * h, SCHWARZ)
        kasten(spieleX, y, punkteX, y + 2 * h, SCHWARZ)
        for (i in 0..1) kasten(spieleX, y + i * h + (if (i == 1) fein else 0f), punkteX, y + (i + 1) * h - (if (i == 0) fein else 0f), BLAU)
        kasten(punkteX, y, punkteX + PUNKTE * h, y + 2 * h, GRAU)
        kasten(x + LINKS * h, y + h - fein / 2, x + LINKS * h + minOf(text, platz), y + h + fein / 2, STRICH)
        kasten(punkteX + 0.18f * h, y + h - fein / 2, punkteX + (PUNKTE - 0.18f) * h, y + h + fein / 2, STRICH)
        for ((i, z) in zeilen.withIndex()) {
            val o = y + i * h
            val farbe = if (z.matt) MATT else Color.WHITE
            if (z.aufschlag) c.drawCircle(x + 0.29f * h, o + h / 2, 0.095f * h, punkt)
            schrift.color = farbe
            schrift.textScaleX = minOf(1f, platz / maxOf(1f, schrift.measureText(namen[i]))) // lange Namen schmaler
            c.drawText(namen[i], x + LINKS * h, o + GRUNDLINIE * h, schrift)
            schrift.textScaleX = 1f
            for ((k, s) in z.saetze.withIndex()) mitte("$s", spieleX + (saetze[k] / 2 - saetze.drop(k).sum()) * h, o, farbe)
            mitte("${z.spiele}", spieleX + SPIELE / 2 * h, o, farbe)
            mitte(z.punkte ?: "–", punkteX + PUNKTE / 2 * h, o, farbe)
        }
    }

    companion object {
        val SCHWARZ = Color.rgb(4, 16, 33)
        val BLAU = Color.rgb(0, 79, 216)
        val GRAU = Color.rgb(33, 59, 92)
        val STRICH = Color.rgb(121, 134, 151)
        private val TUERKIS = Color.rgb(21, 210, 252)
        private val MATT = Color.rgb(140, 152, 170)

        // in Zeilenhöhen
        private const val LINKS = 0.58f
        private const val LUFT = 0.44f
        private const val SPIELE = 0.84f
        private const val PUNKTE = 0.98f
        private const val SATZ = 0.62f
        private const val SATZ_BREIT = 0.94f
        private const val GRUNDLINIE = 0.69f
    }
}

/** Die Tafel als Zeile der Punkteliste. */
@SuppressLint("ViewConstructor")
class Tafelansicht(ctx: Context, private val zeilen: List<Tafelzeile>, private val h: Float) : View(ctx) {
    private val tafel = Anzeigetafel()

    override fun onMeasure(bm: Int, hm: Int) = setMeasuredDimension(MeasureSpec.getSize(bm), Math.round(2 * h))
    override fun onDraw(c: Canvas) = tafel.zeichne(c, 0f, 0f, h, zeilen, width.toFloat())
}
