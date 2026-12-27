package app.ballistic.probe

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import app.ballistic.kern.Anlass
import app.ballistic.kern.Kurzplan
import app.ballistic.kern.Kurzszene
import app.ballistic.kern.Kurzvideo
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Titel vor einer Szene des Kurzvideos wie im Fernsehen: Schräge Streifen wischen das Bild zu, dann steht da, was kommt, und sie wischen
 * es wieder frei. Farben der [Anzeigetafel]. kopf: klein darüber; unter: darunter, die erste Zeile größer; was leer ist, fehlt.
 * steht [s]: so lange ist alles verdeckt; 0 ist nur ein Wischer, etwa zur Zeitlupe.
 */
class Titelkarte(ctx: Context, private val kopf: String, private val titel: String, private val unter: List<String>, private val steht: Double = Kurzvideo.TITEL) {
    private val flaeche = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linie = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fett = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Schrift.fett(ctx) }
    private val mittel = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Schrift.mittel(ctx) }
    private val form = Path()

    /** t [s]: Von 0 bis steht ist alles verdeckt; davor ([ZU]) und danach ([AUF]) liegt der Titel nur über einem Teil des Bilds. */
    fun zeichne(c: Canvas, b: Float, h: Float, t: Double) {
        if (t <= -ZU || t >= steht + AUF) return
        val schraeg = 0.30f * h
        val blau = 0.085f * b
        val rand = blau + 0.022f * b
        fun streifen(l: Float, r: Float) = form.apply { rewind(); moveTo(l + schraeg, 0f); lineTo(r + schraeg, 0f); lineTo(r, h); lineTo(l, h); close() }
        fun male(l: Float, r: Float, farbe: Int) { flaeche.color = farbe; c.drawPath(streifen(l, r), flaeche) }
        var links = -2 * b
        var rechts = 3 * b
        if (t < 0) {
            rechts = -(schraeg + rand) + weich(1 + t / ZU) * (b + schraeg + rand)
            male(rechts - 1, rechts + blau, Anzeigetafel.BLAU)
            male(rechts + blau - 1, rechts + rand, Anzeigetafel.TUERKIS)
        } else if (t >= steht) {
            links = -schraeg + weich((t - steht) / AUF) * (b + rand + schraeg)
            male(links - blau, links + 1, Anzeigetafel.BLAU)
            male(links - rand, links - blau + 1, Anzeigetafel.TUERKIS)
        }
        c.save()
        c.clipPath(streifen(links, rechts))
        c.drawColor(Anzeigetafel.SCHWARZ)
        val wandert = (0.05 * b * (t + ZU)).toFloat()
        for ((x, breit, deckt) in STREIFEN) male(x * b + wandert, (x + breit) * b + wandert, Anzeigetafel.BLAU and 0xFFFFFF or ((255 * deckt).toInt() shl 24))
        if (steht > 0) {
            flug(c, b, h, bremst(0.15 + 0.85 * ((t + 0.15) / (steht + 0.25)).coerceIn(0.0, 1.0)))
            texte(c, b, h, t)
        }
        c.restore()
    }

    /** Ein Ball springt durchs Bild; s: 0 bis 1. */
    private fun flug(c: Canvas, b: Float, h: Float, s: Float) {
        fun x(s: Float) = b * if (s < SPRUNG) 0.56f + 0.24f * s / SPRUNG else 0.80f + 0.245f * (s - SPRUNG) / (1 - SPRUNG)
        fun y(s: Float) = h * if (s < SPRUNG) 0.16f + 0.68f * (s / SPRUNG).pow(2) else ((s - SPRUNG) / (1 - SPRUNG)).let { 0.84f - 0.62f * it + 0.22f * it * it }
        linie.strokeWidth = 0.008f * h
        for (i in 0 until STUECKE) {
            val von = s * i / STUECKE; val bis = s * (i + 0.55f) / STUECKE
            linie.color = Anzeigetafel.TUERKIS
            linie.alpha = (255 * (0.12f + 0.75f * i / STUECKE)).toInt()
            c.drawLine(x(von), y(von), x(bis), y(bis), linie)
        }
        if (s > SPRUNG) {
            val gross = min(1f, 7 * (s - SPRUNG))
            linie.color = Color.argb(190, 255, 255, 255)
            linie.strokeWidth = 0.005f * h
            c.drawOval(x(SPRUNG) - 0.055f * h * gross, h * (0.862f - 0.014f * gross), x(SPRUNG) + 0.055f * h * gross, h * (0.862f + 0.014f * gross), linie)
        }
        val r = 0.026f * h
        flaeche.color = Color.BLACK // nur die Deckkraft zählt
        flaeche.shader = RadialGradient(x(s) - 0.3f * r, y(s) - 0.35f * r, 1.3f * r, intArrayOf(Color.rgb(236, 247, 72), Color.rgb(196, 206, 50), Color.rgb(110, 118, 28)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x(s), y(s), r, flaeche)
        flaeche.shader = null
    }

    /** Alles schiebt sich nacheinander hinter dem Strich links hervor. */
    private fun texte(c: Canvas, b: Float, h: Float, t: Double) {
        fun da(nr: Int) = bremst((t + 0.06 - 0.06 * nr) / 0.30)
        val links = 0.105f * b
        val worte = titel.uppercase().split(' ')
        val zeilen = unter.filter { it.isNotEmpty() }
        fett.textSize = 0.215f * h
        val gross = fett.textSize * min(1f, 0.66f * b / worte.maxOf { fett.measureText(it) })
        val oben = if (kopf.isEmpty()) 0f else 0.105f * h
        val hoehe = oben + worte.size * 0.86f * gross + zeilen.size * 0.10f * h + 0.02f * h
        var y = (h - hoehe) / 2
        flaeche.color = Anzeigetafel.TUERKIS
        c.drawRect(links - 0.034f * b, h / 2 - hoehe / 2 * da(0), links - 0.0255f * b, h / 2 + hoehe / 2 * da(0), flaeche)
        c.clipRect(links - 0.02f * b, 0f, b, h)
        var nr = 0
        fun zeile(p: Paint, s: String, groesse: Float, farbe: Int, grundlinie: Float) {
            val da = da(nr++)
            p.textSize = groesse
            p.textScaleX = 1f
            p.textScaleX = min(1f, (b - links - 0.04f * b) / max(1f, p.measureText(s)))
            p.color = farbe
            p.alpha = (255 * min(1f, 1.4f * da)).toInt()
            c.drawText(s, links - (1 - da) * 0.10f * b, y + grundlinie, p)
        }
        if (kopf.isNotEmpty()) { zeile(mittel, kopf.uppercase(), 0.062f * h, Color.rgb(160, 190, 230), 0.055f * h); y += oben }
        for (w in worte) { zeile(fett, w, gross, Color.WHITE, 0.76f * gross); y += 0.86f * gross }
        y += 0.02f * h
        for ((i, s) in zeilen.withIndex()) { zeile(mittel, s, (if (i == 0) 0.082f else 0.058f) * h, if (i == 0) Anzeigetafel.TUERKIS else Color.rgb(200, 215, 238), 0.074f * h); y += 0.10f * h }
    }

    companion object {
        /** So lange [s] wischt es über das Ende der vorigen Szene zu und über den Anfang der nächsten wieder auf. */
        const val ZU = 0.35
        const val AUF = 0.40
        private const val SPRUNG = 0.62f
        private const val STUECKE = 46
        private val STREIFEN = listOf(Triple(0.44f, 0.10f, 0.20f), Triple(0.57f, 0.20f, 0.34f), Triple(0.80f, 0.05f, 0.55f)) // Ort, Breite, Deckkraft

        private fun weich(x: Double) = x.coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }.toFloat()
        private fun bremst(x: Double) = (1 - (1 - x.coerceIn(0.0, 1.0)).pow(3)).toFloat()

        /** Nur die Streifen, ohne Halt. */
        fun wischer(ctx: Context) = Titelkarte(ctx, "", "", emptyList(), steht = 0.0)

        /** Eine Karte je Teil des Plans, ohne Titel keine. */
        fun zu(ctx: Context, w: Wertung, plan: Kurzplan) = if (plan.mitTitel) plan.gruppen.map { fuer(ctx, w, it) } else emptyList()

        /** szenen: was im selben Teil zu sehen ist, das Wichtigste zuerst. */
        fun fuer(ctx: Context, w: Wertung, szenen: List<Kurzszene>) = Titelkarte(
            ctx, w.namen?.let { "${it.a} – ${it.b}" }.orEmpty(), szenen[0].titel,
            listOf(wert(w, szenen[0]).ifEmpty { if (szenen[0].anlass == Anlass.KNAPP) "In oder Out?" else "" }, szenen.drop(1).joinToString("  ") { s -> "+ " + listOf(s.titel, wert(w, s)).filter { it.isNotEmpty() }.joinToString(", ") }),
        )

        /** „23 Schläge“ oder „194 km/h · Anna“; ohne Namen fehlt, wer es war. */
        private fun wert(w: Wertung, s: Kurzszene): String = when (s.anlass) {
            Anlass.AUFSCHLAG, Anlass.VORHAND, Anlass.RUECKHAND -> w.erg.ball.getOrNull(s.stelle)?.let { k ->
                val z = w.zeilen[s.zeile]
                listOfNotNull(k.kmh?.let { "${if (k.geschaetzt) "~" else ""}${it.roundToInt()} km/h" }, if (w.istA(z, k.seite) != null) w.wer(z, k.seite) else null).joinToString(" · ")
            }.orEmpty()
            Anlass.KNAPP -> ""
            else -> w.zeilen[s.zeile].schlaege?.let { "$it Schläge" }.orEmpty()
        }
    }
}
