package app.ballistic.probe

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import app.ballistic.kern.Einstellung
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Platz
import app.ballistic.kern.rundeGanz

/** Holt nacheinander Bilder des Videos auf den [Mischer]; ein Bild darf auch mehrmals drankommen. */
internal class Bildholer(private val e: Ergebnis, private val m: Mischer, private val d: Dekoder) {
    private var gezeigt = -1

    fun nummer(s: Double) = rundeGanz(s * e.fps).coerceIn(0, e.zeitenUs.size - 1)

    fun springe(bild: Int) {
        gezeigt = -1
        d.springe(e.zeitenUs[bild])
        hole(bild)
    }

    /** Vorwärts bis zu diesem Bild des Videos. */
    fun hole(bild: Int) {
        while (gezeigt < bild) {
            val o = d.naechstes()
            if (o < 0) return
            val da = d.zeitUs >= e.zeitenUs[bild]
            d.zeige(o, da)
            if (da) { m.hole(); gezeigt = bild }
        }
    }
}

/** Malt die Animation zu einem knappen Ball Bild für Bild, im Player wie beim Speichern. Ablauf und Kamerafahrt stehen in [KnapperBall]. */
internal class Ballfilm(private val e: Ergebnis, private val m: Mischer, d: Dekoder) {
    private val holer = Bildholer(e, m, d)
    private val zeichner = Platzzeichner(m)
    private lateinit var film: KnapperBall

    /** Farben des Platzes aus mehreren Bildern des echten Videos. Sie bleiben, damit „Nochmal“ genauso aussieht. */
    private val proben = HashMap<KnapperBall, ArrayList<Platzfarben>>()
    private var farben: Platzfarben? = null

    private val voll = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rand = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(120, 120, 150, 200) }
    private val gross = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val klein = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(225, 232, 245) }

    fun beginne(f: KnapperBall) {
        film = f
        farben = null
        val erstes = holer.nummer(f.bei(0.0).videoS!!)
        holer.springe(erstes)
        m.video()
        probe(erstes, 0.0)
    }

    /** Mehrere Bilder statt eines: Am S23 war derselbe Belag beim zweiten Abspielen lila statt grün, vermutlich stimmte das erste Bild nach dem Sprung nicht. */
    private fun probe(bild: Int, s: Double) {
        val p = proben.getOrPut(film) { ArrayList() }
        if (p.size < PROBEN && s >= p.size * ABSTAND) p += Platzfarben.aus(m.lies(), m.b, m.h, e.kameraBei(bild), e.linse)
    }

    /** Das Bild, das s Sekunden nach dem Beginn zu sehen ist; danach fehlt nur noch [Mischer.zeige]. darueber: liegt ganz oben. */
    fun male(s: Double, darueber: (Canvas) -> Unit = {}) {
        val q = film.bei(s.coerceAtMost(KnapperBall.DAUER - 1e-3))
        q.videoS?.let { val bild = holer.nummer(it); holer.hole(bild); m.video(); if (q.deckkraft <= 0) probe(bild, s) }
        if (q.deckkraft > 0) zeichner.platz(q, e.linse, film, farben ?: Platzfarben.mitte(proben.getValue(film)).also { farben = it })
        zeichner.spur(q, e.linse, film)
        m.ebene { c -> ball(c, q); schild(c, q.urteil.toFloat()); darueber(c) }
    }

    private fun ball(c: Canvas, q: Einstellung) {
        if (q.dicht <= 0) return
        val (x, y, weit) = zeichner.stelle(q.ball ?: return, q, e.linse) ?: return
        val r = maxOf(2.2f * m.h / 720, (Platz.BALLRADIUS * q.kamera.f * m.b / q.kamera.breite / weit).toFloat())
        if (x < -r || y < -r || x > m.b + r || y > m.h + r) return
        val k = q.kamera.r
        fun licht(z: Int) = (0.5 * (k[z] * LICHT[0] + k[z + 1] * LICHT[1] + k[z + 2] * LICHT[2])).toFloat() * r
        voll.shader = RadialGradient(x + licht(0), y + licht(3), 1.45f * r, intArrayOf(Color.rgb(236, 247, 72), Color.rgb(196, 206, 50), Color.rgb(76, 80, 20)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        voll.color = Color.argb((255 * q.dicht).toInt(), 255, 255, 255)
        c.drawCircle(x, y, r, voll)
        voll.shader = null
    }

    /** urteil: 0 nur die Überschrift, 1 das Urteil. */
    private fun schild(c: Canvas, urteil: Float) {
        val p = m.h / 720f
        fun Paint.voll(s: String): Float { textScaleX = 1f; return measureText(s) }
        gross.textSize = 40 * p
        klein.textSize = 28 * p
        val schmal = maxOf(430 * p, gross.voll(film.titel) + 50 * p)
        val b = schmal + (maxOf(600 * p, schmal) - schmal) * urteil
        val f = RectF((m.b - b) / 2, m.h - 112 * p, (m.b + b) / 2, m.h - 32 * p)
        voll.color = Color.argb(235, 10, 22, 44)
        c.drawRoundRect(f, 14 * p, 14 * p, voll)
        rand.strokeWidth = 2 * p
        c.drawRoundRect(f, 14 * p, 14 * p, rand)
        fun Paint.mitte() = f.centerY() - (ascent() + descent()) / 2
        /** Mit einer breiten Schriftart des Handys wird der Text schmaler statt das Schild größer. */
        fun Paint.passe(s: String, platz: Float) { textScaleX = minOf(1f, platz / voll(s)) }
        if (urteil <= 0) {
            gross.alpha = 255
            gross.passe(film.titel, b - 40 * p)
            return c.drawText(film.titel, f.centerX(), gross.mitte(), gross)
        }
        val deckt = (255 * urteil).toInt()
        gross.passe(film.urteil, 190 * p)
        val zeichen = 38 * p // Haken oder Kreuz vor dem Wort, wie im Player
        val breit = gross.measureText(film.urteil) + 44 * p + zeichen
        voll.color = when (film.urteil) { "IN" -> Color.rgb(40, 160, 80); "OUT" -> Color.rgb(225, 60, 50); else -> Color.rgb(214, 140, 20) }
        voll.alpha = deckt
        c.drawRoundRect(RectF(f.left, f.top, f.left + breit, f.bottom), 14 * p, 14 * p, voll)
        gross.alpha = deckt
        klein.alpha = deckt
        voll.color = Color.argb(deckt, 255, 255, 255)
        zeichneUrteil(c, film.urteil, f.left + 34 * p, f.centerY(), 12 * p, voll)
        c.drawText(film.urteil, f.left + (breit + zeichen) / 2, gross.mitte(), gross)
        klein.passe(film.text, b - breit - 32 * p)
        c.drawText(film.text, f.left + breit + 16 * p, klein.mitte(), klein)
    }

    private companion object {
        val LICHT = doubleArrayOf(-0.35, -0.45, 0.82)
        const val PROBEN = 5; const val ABSTAND = 0.28 // s; alle in den 1,5 s, in denen nur das echte Bild zu sehen ist
    }
}
