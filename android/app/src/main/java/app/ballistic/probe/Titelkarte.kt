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
import app.ballistic.kern.Seite
import app.ballistic.kern.Tafelzeiten
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Schräge Streifen wischen das Bild zu wie im Fernsehen, dann ist [inhalt] zu sehen, und sie wischen es wieder frei. Farben der [Anzeigetafel].
 * steht [s]: so lange ist alles verdeckt; 0 ist nur ein Wischer, etwa zur Zeitlupe.
 */
abstract class Wischkarte(ctx: Context, val steht: Double) {
    protected val flaeche = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val fett = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Schrift.fett(ctx) }
    protected val mittel = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Schrift.mittel(ctx) }
    private val form = Path()

    protected abstract fun inhalt(c: Canvas, b: Float, h: Float, t: Double)

    /** t [s]: Von 0 bis steht ist alles verdeckt; davor ([ZU]) und danach ([AUF]) liegt die Karte nur über einem Teil des Bilds. */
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
        if (steht > 0) inhalt(c, b, h, t)
        c.restore()
    }

    companion object {
        /** So lange [s] wischt es über das Ende der vorigen Szene zu und über den Anfang der nächsten wieder auf. */
        const val ZU = 0.45
        const val AUF = 0.50
        private val STREIFEN = listOf(Triple(0.44f, 0.10f, 0.20f), Triple(0.57f, 0.20f, 0.34f), Triple(0.80f, 0.05f, 0.55f)) // Ort, Breite, Deckkraft

        private fun weich(x: Double) = x.coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }.toFloat()
        @JvmStatic protected fun bremst(x: Double) = (1 - (1 - x.coerceIn(0.0, 1.0)).pow(3)).toFloat()

        /** Mehrere hintereinander, die erste ab t = 0; jede wischt über die vorige. */
        fun zeichne(karten: List<Wischkarte>, c: Canvas, b: Float, h: Float, t: Double) {
            var ab = 0.0
            for (k in karten) { k.zeichne(c, b, h, t - ab); ab += k.steht }
        }
    }
}

/**
 * Titel vor einer Szene des Kurzvideos: was gleich kommt, ohne zu verraten, wie es ausgeht. kopf: klein darüber; unter: darunter, die erste Zeile
 * größer; was leer ist, fehlt. gross: so umbrochen; zwischen: klein zwischen diesen Zeilen.
 */
class Titelkarte(
    ctx: Context, private val kopf: String, titel: String, private val unter: List<String>, steht: Double = Tafelzeiten.VORGABE.titel, private val gross: List<String> = titel.split(' '), private val zwischen: String = "",
) : Wischkarte(ctx, steht) {
    private val linie = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    /** Alles, was darauf zu lesen ist. */
    internal val text get() = listOf(kopf) + gross + unter

    override fun inhalt(c: Canvas, b: Float, h: Float, t: Double) {
        flug(c, b, h, bremst(0.15 + 0.85 * ((t + 0.15) / (steht + 0.25)).coerceIn(0.0, 1.0)))
        texte(c, b, h, t)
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
        val worte = gross.map { it.uppercase() }
        val zeilen = unter.filter { it.isNotEmpty() }
        fett.textSize = 0.215f * h
        val gross = fett.textSize * min(1f, 0.66f * b / worte.maxOf { fett.measureText(it) })
        val oben = if (kopf.isEmpty()) 0f else 0.105f * h
        val dazwischen = if (zwischen.isEmpty()) 0f else 0.115f * h
        val hoehe = oben + worte.size * 0.86f * gross + (worte.size - 1) * dazwischen + zeilen.size * 0.10f * h + 0.02f * h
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
        for ((i, w) in worte.withIndex()) {
            if (i > 0 && zwischen.isNotEmpty()) { zeile(mittel, zwischen, 0.068f * h, Color.rgb(160, 190, 230), 0.062f * h); y += dazwischen }
            zeile(fett, w, gross, Color.WHITE, 0.76f * gross); y += 0.86f * gross
        }
        y += 0.02f * h
        for ((i, s) in zeilen.withIndex()) { zeile(mittel, s, (if (i == 0) 0.082f else 0.058f) * h, if (i == 0) Anzeigetafel.TUERKIS else Color.rgb(200, 215, 238), 0.074f * h); y += 0.10f * h }
    }

    companion object {
        private const val SPRUNG = 0.62f
        private const val STUECKE = 46

        /** Ganz am Anfang: wer gegen wen, wann und wo. */
        fun vorspann(ctx: Context, v: Vorspann, steht: Double) = listOf(v.datum, v.ort).let {
            if (v.a.isEmpty()) Titelkarte(ctx, "", "Tennis-Match", it, steht) else Titelkarte(ctx, "", "", it, steht, listOf(v.a, v.b), "gegen")
        }

        /** Nur die Streifen, ohne Halt. */
        fun wischer(ctx: Context) = Titelkarte(ctx, "", "", emptyList(), steht = 0.0)

        /**
         * Was vor jedem Teil des Plans steht und, als Letztes, was nach dem letzten kommt: Statistiken und Titel. Leer, wenn es nichts davon gibt.
         * satzweise: Über dem Titel steht der Spielstand statt nur der Namen. zuerst: kommt vor allem anderen.
         */
        fun zu(ctx: Context, w: Wertung, plan: Kurzplan, satzweise: Boolean = false, zuerst: Wischkarte? = null): List<List<Wischkarte>> {
            if (!plan.mitTitel && plan.tafeln.isEmpty() && zuerst == null) return emptyList()
            val titel = if (plan.mitTitel) plan.gruppen.map { fuer(ctx, w, it, satzweise, plan.titel) } else emptyList()
            return (0..plan.teile.size).map { k -> listOfNotNull(zuerst.takeIf { k == 0 }) + plan.tafeln.filter { it.nach == k }.map { Statistikkarte.fuer(ctx, w, it) } + listOfNotNull(titel.getOrNull(k)) }
        }

        /** szenen: was im selben Teil zu sehen ist, das Wichtigste zuerst. */
        fun fuer(ctx: Context, w: Wertung, szenen: List<Kurzszene>, satzweise: Boolean = false, steht: Double = Tafelzeiten.VORGABE.titel): Titelkarte {
            val erste = szenen[0]
            val weitere = erste.weitere + szenen.drop(1).flatMap { s -> listOf(listOf(s.titel, if (satzweise) "" else wert(w, s)).filter { it.isNotEmpty() }.joinToString(", ")) + s.weitere }
            return Titelkarte(
                ctx, if (satzweise) w.standVor(erste.zeile) else w.namen?.let { "${it.a} – ${it.b}" }.orEmpty(), erste.titel,
                listOf(wert(w, erste).ifEmpty { if (erste.anlass == Anlass.KNAPP) "In oder Out?" else "" }, weitere.filter { it != erste.titel }.distinct().joinToString("  ") { "+ $it" }), steht,
            )
        }

        /** „23 Schläge“, „194 km/h · Anna“ oder „Chance für Anna“; ohne Namen fehlt, wer es war. Nie steht da, wer den Punkt gewann. */
        private fun wert(w: Wertung, s: Kurzszene): String {
            val z = w.zeilen[s.zeile]
            fun wer(seite: Seite?) = if (seite != null && w.istA(z, seite) != null) w.wer(z, seite) else null
            val schlaege = z.schlaege?.takeIf { it > 1 }?.let { "$it Schläge" }
            return when (s.anlass) {
                Anlass.AUFSCHLAG, Anlass.VORHAND, Anlass.RUECKHAND -> w.erg.ball.getOrNull(s.stelle)?.let { k -> listOfNotNull(k.kmh?.let { "${if (k.geschaetzt) "~" else ""}${it.roundToInt()} km/h" }, wer(k.seite)) }.orEmpty()
                Anlass.KNAPP -> emptyList()
                Anlass.BREAK, Anlass.BREAKBALL, Anlass.SATZGEWINN, Anlass.SATZBALL -> listOfNotNull(s.chance?.let { p -> wer(Seite.entries.first { z.spieler(it) == p }) }?.let { "Chance für $it" })
                else -> listOfNotNull(schlaege)
            }.joinToString(" · ")
        }
    }
}
