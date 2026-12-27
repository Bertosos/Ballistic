package app.ballistic.probe

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.ballistic.kern.Statistiktafel
import app.ballistic.kern.Statistikzeile
import kotlin.math.min

/**
 * Statistik nach einem Satz oder am Ende der Match-Highlights: beide Spieler links und rechts, dazwischen, was gezählt wird. Der bessere Wert
 * ist farbig. ergebnis: Spiele je Satz, der linke Spieler zuerst; reihe: siehe [Wertung.reihe].
 */
class Statistikkarte(
    ctx: Context, private val titel: String, private val namen: List<String>, private val ergebnis: List<List<Int>>, private val zeilen: List<Statistikzeile>, private val reihe: List<Int>, steht: Double,
) : Wischkarte(ctx, steht) {
    override fun inhalt(c: Canvas, b: Float, h: Float, t: Double) {
        val breit = min(0.86f * b, 1.5f * h)
        val links = (b - breit) / 2; val rechts = links + breit
        val hoch = min(0.082f * h, 0.075f * breit)
        var y = (h - hoch * (TITEL + KOPF + zeilen.size)) / 2
        fun da(nr: Int) = bremst((t + 0.06 - 0.07 * nr) / 0.35)

        /** Grundlinie so, dass die Großbuchstaben in der Mitte sitzen; breiter als platz wird es nicht. */
        fun schreibe(p: Paint, s: String, x: Float, mitte: Float, groesse: Float, farbe: Int, wo: Paint.Align, platz: Float, da: Float): Float {
            p.textSize = groesse; p.textAlign = wo; p.color = farbe; p.alpha = (255 * da).toInt(); p.textScaleX = 1f
            p.textScaleX = min(1f, platz / maxOf(1f, p.measureText(s)))
            c.drawText(s, x, mitte + 0.36f * groesse, p)
            return p.measureText(s)
        }

        schreibe(fett, titel.uppercase(), b / 2, y + 0.55f * hoch, 1.05f * hoch, Anzeigetafel.TUERKIS, Paint.Align.CENTER, breit, da(0))
        y += TITEL * hoch

        // Namen und Ergebnis
        flaeche.color = Anzeigetafel.BLAU; flaeche.alpha = (255 * da(1)).toInt()
        c.drawRect(links, y, rechts, y + (KOPF - 0.25f) * hoch, flaeche)
        val kopf = y + (KOPF - 0.25f) / 2 * hoch
        val stand = ergebnis.joinToString("   ") { "${it[0]}:${it[1]}" }
        val gross = schreibe(fett, stand, b / 2, kopf, 1.05f * hoch, Color.WHITE, Paint.Align.CENTER, 0.4f * breit, da(1))
        val platz = (breit - gross) / 2 - 0.9f * hoch
        schreibe(fett, namen[0], links + 0.4f * hoch, kopf, 0.8f * hoch, Color.WHITE, Paint.Align.LEFT, platz, da(1))
        schreibe(fett, namen[1], rechts - 0.4f * hoch, kopf, 0.8f * hoch, Color.WHITE, Paint.Align.RIGHT, platz, da(1))
        y += KOPF * hoch

        for ((i, z) in zeilen.withIndex()) {
            val da = da(2 + i); val mitte = y + hoch / 2
            if (i % 2 == 0) { flaeche.color = Color.WHITE; flaeche.alpha = (18 * da).toInt(); c.drawRect(links, y, rechts, y + hoch, flaeche) }
            for ((k, p) in reihe.withIndex()) {
                val w = z.werte[p]
                val vor = if (k == 0) 1 else -1
                val wo = if (k == 0) Paint.Align.LEFT else Paint.Align.RIGHT
                val x = (if (k == 0) links else rechts) + vor * (0.4f - 0.6f * (1 - da)) * hoch
                val n = schreibe(fett, w.text, x, mitte, 0.70f * hoch, if (z.besser(p)) Anzeigetafel.TUERKIS else Color.WHITE, wo, 0.13f * breit, da)
                if (w.zusatz.isNotEmpty()) schreibe(mittel, w.zusatz, x + vor * (n + 0.22f * hoch), mitte, 0.44f * hoch, BLASS, wo, 0.12f * breit, da)
            }
            schreibe(mittel, z.titel, b / 2, mitte, 0.54f * hoch, HELLBLAU, Paint.Align.CENTER, 0.42f * breit, da)
            y += hoch
        }
        for (p in listOf(fett, mittel)) p.textAlign = Paint.Align.LEFT
    }

    companion object {
        private const val TITEL = 1.35f; private const val KOPF = 1.75f // Höhe in Zeilen
        private val HELLBLAU = Color.rgb(200, 215, 238)
        private val BLASS = Color.rgb(140, 165, 205)

        fun fuer(ctx: Context, w: Wertung, tafel: Statistiktafel): Statistikkarte {
            val saetze = w.satzstaende.let { alle -> tafel.satz?.let { listOfNotNull(alle.getOrNull(it)) } ?: alle }
            return Statistikkarte(ctx, tafel.satz?.let { "${it + 1}. Satz" } ?: "Match", w.reihe.map { w.spieler(it) }, saetze.map { s -> w.reihe.map { s[it] } }, w.statistik(tafel.satz).kurz, w.reihe, tafel.dauer)
        }
    }
}
