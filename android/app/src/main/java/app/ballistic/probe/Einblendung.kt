package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import app.ballistic.kern.Platz
import app.ballistic.kern.Schlagart
import kotlin.math.abs

/** Liegt im Player über dem Video und nimmt die Finger für die [Lupe] entgegen: zwei zoomen, einer schiebt, Doppeltippen schaltet um. */
@SuppressLint("ViewConstructor")
class Einblendung(ctx: Context, val anzeige: Anzeige, private val bildB: Int, private val bildH: Int, private val beiLupe: (Lupe) -> Unit) : View(ctx) {
    val lupe = Lupe(bildB, bildH)
    var bild = 0
        set(i) { field = i; invalidate() }

    override fun onDraw(c: Canvas) = anzeige.zeichne(c, width, height, bild, lupe)

    fun lupe(tu: Lupe.() -> Unit) {
        lupe.tu()
        beiLupe(lupe)
        invalidate()
    }

    /** Wo im Video der gerade eingeblendete Aufsprung liegt; null: keiner. */
    fun aufsprungOrt() = anzeige.aufsprungOrt(bild)

    private fun passung() = Einpassung(width, height, bildB, bildH, lupe)

    private val zweiFinger = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val e = passung()
            lupe { zoome(d.scaleFactor, (d.focusX - e.x0) / e.m, (d.focusY - e.y0) / e.m) }
            return true
        }
    })
    private val einFinger = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(ev: MotionEvent) = true

        override fun onScroll(von: MotionEvent?, ev: MotionEvent, dx: Float, dy: Float): Boolean {
            val m = passung().m
            if (lupe.an) lupe { stelle(mx + dx / m, my + dy / m, faktor) }
            return true
        }

        override fun onDoubleTap(ev: MotionEvent): Boolean {
            val e = passung()
            lupe { if (an) aus() else stelle((ev.x - e.x0) / e.m, (ev.y - e.y0) / e.m, 5f) }
            return true
        }
    }).apply { setIsLongpressEnabled(false) } // sonst lässt sich das Bild nicht mehr schieben, wenn der Finger erst 0,5 s still liegt

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        zweiFinger.onTouchEvent(ev)
        einFinger.onTouchEvent(ev)
        return true
    }
}

/** Was die [Anzeige] aus der Punkteliste braucht; ändert sich mit jeder Angabe des Nutzers. */
class Punktbild(
    /** Von wann bis wann [s] jedes Spiel dauert: Die Karte zeigt nur die Aufsprünge des laufenden. Leer: die letzten fünf. */
    val spiele: List<ClosedFloatingPointRange<Double>> = emptyList(),
    /** Beginn jedes Punkts [s] */ val punkte: List<Double> = emptyList(),
    /** Zeit [s] jedes Aufschlags und ob es der zweite war; null: unbekannt */ val aufschlaege: List<Pair<Double, Boolean?>> = emptyList(),
    val tafel: List<Tafelbild> = emptyList(),
    /** Vorhand oder Rückhand zur Zeit [s] des Schlags, soweit erkannt */ val arten: Map<Double, Schlagart> = emptyMap(),
)

/**
 * Zeichnet Ballspur, Aufsprünge mit In/Out, Tempo und Platzkarte über ein Videobild. Alle Größen hängen an der Bildhöhe,
 * damit Player und exportiertes Video gleich aussehen. Nicht aus mehreren Threads zugleich benutzen.
 */
class Anzeige(
    private val erg: Ergebnis, @Volatile var liste: Punktbild = Punktbild(),
    var spur: Boolean = true, var karte: Boolean = true, var linien: Boolean = false, var inOut: Boolean = true, var stand: Boolean = true,
    /** Karte nur mit dem laufenden Ballwechsel statt mit dem ganzen Spiel */ var nurPunkt: Boolean = false,
) {
    /** Zeitlupe: statt der kurzen Spur der ganze Flug ab diesem Bild, der sich einblendet; -1: nicht. Gilt nicht für die [kopie]. */
    var flugAb = -1

    /** Zum Zeichnen in einem anderen Thread. */
    fun kopie() = Anzeige(erg, liste, spur, karte, linien, inOut, stand, nurPunkt)

    private val strich = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val voll = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gross = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val klein = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(215, 220, 228) }
    private val radar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true }
    private val dunkel = Color.argb(175, 18, 24, 32)
    private val anzeigetafel = Anzeigetafel()
    private val zeichen = Schlagzeichen(Color.rgb(18, 24, 32))
    private var p = 1f // ein Prozent der Bildhöhe
    private var kamera = erg.kamera // beim gerade gezeichneten Bild

    /** lupe: vergrößert Video, Spur, Linien und Aufsprung; Tempo und Karte bleiben, wo sie sind. */
    fun zeichne(c: Canvas, breite: Int, hoehe: Int, bild: Int, lupe: Lupe? = null) {
        val e = Einpassung(breite, hoehe, erg.breite, erg.hoehe, lupe)
        val nah = lupe != null && lupe.an
        p = Einpassung(breite, hoehe, erg.breite, erg.hoehe).rahmen.height() / 100
        gross.textSize = 2.5f * p
        klein.textSize = 1.9f * p
        radar.textSize = 3.2f * p
        val jetzt = bild / erg.fps
        kamera = erg.kameraBei(bild)
        if (linien) {
            strich.color = Color.rgb(80, 230, 120)
            strich.strokeWidth = (if (nah) 0.15f else 0.3f) * p
            zeichneLinien(c, e, kamera, erg.linse, strich)
        }
        if (flugAb >= 0) flug(c, e, bild) else if (spur) spur(c, e, bild, nah)
        // In der Lupe schon vor dem Aufsprung: So sieht man Bild für Bild, wie der Ball dorthin fliegt
        if (inOut) for (m in erg.marken) if (m.aufsprung && jetzt >= m.t - (if (nah) 0.4 else 0.0) && jetzt < m.t + ZEIGEDAUER) aufsprung(c, e, m, breite, hoehe, nah)
        if (karte) karte(c, jetzt)
        erg.marken.lastOrNull { !it.aufsprung && it.t <= jetzt }?.let { tempo(c, it) }
        if (stand) liste.tafel.lastOrNull { it.ab <= jetzt }?.let { anzeigetafel.zeichne(c, RAND * p, hoehe - (3 + 2 * STAND_H) * p, STAND_H * p, it.zeilen) }
    }

    fun aufsprungOrt(bild: Int): DoubleArray? {
        val jetzt = bild / erg.fps
        val m = erg.marken.lastOrNull { it.aufsprung && jetzt >= it.t && jetzt < it.t + ZEIGEDAUER } ?: return null
        return erg.kameraBei(bild).projiziere(m.x, m.y).let { erg.linse.verzerre(it[0], it[1]) }
    }

    /** Tempo beim Abflug wie vom Radar am Platz, immer an derselben Stelle bis zum nächsten Schlag: Der Blick muss die Zahl nicht suchen. */
    private fun tempo(c: Canvas, m: Marke) {
        voll.color = dunkel
        c.drawRoundRect(RAND * p, RAND * p, (RAND + BREITE) * p, (RAND + TEMPO_H) * p, 1.2f * p, 1.2f * p, voll)
        // Mit einer breiten Schriftart des Handys wird der Text schmaler statt die Tafel größer
        fun zeile(text: String, y: Float, farbe: Paint, ab: Float = 1.2f) {
            farbe.textScaleX = minOf(1f, (BREITE - 1.2f - ab) * p / maxOf(1f, farbe.measureText(text)))
            c.drawText(text, (RAND + ab) * p, (RAND + y) * p, farbe)
            farbe.textScaleX = 1f
        }
        zeile(m.titel, 3.8f, radar)
        val art = liste.arten[m.t]
        if (art != null) { // Das Zeichen erklärt zugleich Form und Farbe auf der Karte
            zeichen.zeichne(c, (RAND + 1.9f) * p, (RAND + 5.95f) * p, 0.75f * p, Schlagzeichen.form(art), Schlagzeichen.Fuellung.VOLL, farbeFuer(art))
            val name = art.text + if (Schlagart.unsicher(m.rechts, m.haltung)) "?" else ""
            return zeile(if (m.zusatz.isEmpty()) name else "$name · ${m.zusatz}", 6.6f, klein, ab = 3.2f)
        }
        val zweiter = liste.aufschlaege.firstOrNull { m.aufschlag && abs(it.first - m.t) < 0.05 }?.second
        zeile(if (zweiter == null) m.zusatz else "${if (zweiter) 2 else 1}. Aufschlag", 6.6f, klein)
    }

    /** Zu jedem Aufsprung der Schlag, aus dem er kam; fehlt, wenn dieser nicht erkannt wurde. */
    private val schlagZu: Map<Marke, Marke> by lazy {
        buildMap {
            var schlag: Marke? = null
            for (m in erg.marken) if (!m.aufsprung) schlag = m else schlag?.takeIf { it.seite != m.seite }?.let { put(m, it) }
        }
    }

    /** Farbe des Schlags auf der Karte: Aufschläge weiß, sonst nach Vorhand und Rückhand. */
    internal fun farbeVon(schlag: Marke?) = if (schlag?.aufschlag == true) Color.WHITE else farbeFuer(schlag?.let { liste.arten[it.t] })

    private fun spur(c: Canvas, e: Einpassung, bild: Int, nah: Boolean) {
        val lang = (0.45 * erg.fps).toInt()
        var vor = -1
        for (i in maxOf(0, bild - lang)..minOf(bild, erg.u.size - 1)) {
            if (erg.u[i].isNaN()) continue
            if (vor >= 0 && i - vor <= 4) {
                val alter = (bild - i).toFloat() / lang
                strich.color = Color.argb((220 * (1 - alter)).toInt() + 20, 255, 225, 40)
                strich.strokeWidth = (if (nah) 0.25f else 1.2f - 0.8f * alter) * p
                c.drawLine(e.x(erg.u[vor]), e.y(erg.v[vor]), e.x(erg.u[i]), e.y(erg.v[i]), strich)
            }
            vor = i
        }
    }

    private val bahn = Path()

    private fun flug(c: Canvas, e: Einpassung, bild: Int) {
        val da = ((bild - flugAb) / (EINBLENDEN * erg.fps)).coerceIn(0.0, 1.0)
        var vor = -1
        bahn.rewind()
        for (i in flugAb..minOf(bild, erg.u.size - 1)) {
            if (erg.u[i].isNaN()) continue
            if (vor >= 0 && i - vor <= 0.2 * erg.fps) bahn.lineTo(e.x(erg.u[i]), e.y(erg.v[i])) else bahn.moveTo(e.x(erg.u[i]), e.y(erg.v[i]))
            vor = i
        }
        strich.strokeJoin = Paint.Join.ROUND
        for ((breit, deckt) in listOf(2.2f to 70, 0.8f to 235)) { // Schein und Linie
            strich.color = Color.argb((deckt * da).toInt(), 255, 225, 40)
            strich.strokeWidth = breit * p
            c.drawPath(bahn, strich)
        }
    }

    private fun aufsprung(c: Canvas, e: Einpassung, m: Marke, breite: Int, hoehe: Int, nah: Boolean) {
        val q = kamera.projiziere(m.x, m.y).let { erg.linse.verzerre(it[0], it[1]) }
        val x = e.x(q[0]); val y = e.y(q[1])
        if (nah && (x < 0 || y < 0 || x > breite || y > hoehe)) return
        val farbe = farbeFuer(m.urteil)
        strich.color = farbe
        // Am Boden liegender Kreis; in der Lupe stattdessen der Bereich, in dem der Aufsprung sicher lag
        val rx = if (nah) maxOf(m.fehlerPx.toFloat() * e.m, p) else 2.6f * p
        val ry = if (nah) rx else 0.4f * rx
        strich.strokeWidth = (if (nah) 0.25f else 0.4f) * p
        c.drawOval(x - rx, y - ry, x + rx, y + ry, strich)
        if (nah) { voll.color = farbe; c.drawCircle(x, y, 0.4f * p, voll) }
        val b = maxOf(gross.measureText(m.titel) + URTEIL * p, klein.measureText(m.zusatz)) + 2.4f * p
        val h = 6.7f * p
        val links = (x - b / 2).coerceIn(p, maxOf(p, breite - b - p))
        // Darunter, denn nach dem Aufsprung steigt der Ball und wäre sonst verdeckt
        val oben = if (y + ry + h + 3 * p < hoehe) y + ry + 1.8f * p else maxOf(p, y - ry - h - 1.8f * p)
        voll.color = dunkel
        c.drawRoundRect(links, oben, links + b, oben + h, 1.2f * p, 1.2f * p, voll)
        gross.color = farbe
        voll.color = farbe
        zeichneUrteil(c, m.urteil, links + 2.05f * p, oben + 2.05f * p, 0.85f * p, voll)
        c.drawText(m.titel, links + (1.2f + URTEIL) * p, oben + 2.9f * p, gross)
        c.drawText(m.zusatz, links + 1.2f * p, oben + 5.5f * p, klein)
    }

    /** Platz von oben, unten ist die Kameraseite. Form und Farbe zeigen den Schlag, siehe [Schlagzeichen]. Gefüllt = IN, leer = OUT, Punkt in der Mitte = zu knapp. */
    private fun karte(c: Canvas, jetzt: Double) {
        val k = RectF(RAND * p, KARTE_Y * p, (RAND + BREITE) * p, (KARTE_Y + KARTE_H) * p)
        voll.color = dunkel
        c.drawRoundRect(k, 1.2f * p, 1.2f * p, voll)
        val m = k.height() / 31f // Meter -> Pixel, rundum etwas Auslauf
        fun x(q: Double) = k.centerX() + (q.coerceIn(-7.6, 7.6) * m).toFloat()
        fun y(q: Double) = k.centerY() - (q.coerceIn(-15.0, 15.0) * m).toFloat()
        strich.color = Color.rgb(150, 160, 172)
        strich.strokeWidth = 0.2f * p
        for (l in Platz.LINIEN) c.drawLine(x(l[0]), y(l[1]), x(l[2]), y(l[3]), strich)
        strich.color = Color.WHITE
        c.drawLine(x(-6.4), y(0.0), x(6.4), y(0.0), strich)
        val ab = if (nurPunkt) liste.punkte.lastOrNull { jetzt >= it - 1 } else liste.spiele.lastOrNull { jetzt >= it.start - 1 }?.start
        val auf = erg.marken.filter { it.aufsprung && it.t <= jetzt && (ab == null || it.t >= ab - 1) }.let { if (ab == null) it.takeLast(5) else it }
        for ((i, a) in auf.withIndex()) {
            val letzter = i == auf.size - 1
            val schlag = schlagZu[a]
            val farbe = farbeVon(schlag)
            // Die letzten fünf deutlich, ältere aus demselben Spiel blasser
            val blass = if (letzter) farbe else Color.argb(if (auf.size - i <= 5) 210 else 120, Color.red(farbe), Color.green(farbe), Color.blue(farbe))
            zeichen.zeichne(c, x(a.x), y(a.y), (if (letzter) 1.1f else 0.75f) * p, Schlagzeichen.form(schlag?.let { liste.arten[it.t] }, schlag?.aufschlag == true), Schlagzeichen.fuellung(a.urteil), blass)
        }
        // Flug des letzten Schlags als Linie
        val s = erg.marken.lastOrNull { !it.aufsprung && it.t <= jetzt }?.takeIf { it.ortBekannt } ?: return
        val ziel = erg.marken.firstOrNull { it.t > s.t }?.takeIf { it.aufsprung && jetzt < it.t + 3 } ?: return
        val f = ((jetzt - s.t) / (ziel.t - s.t)).coerceIn(0.0, 1.0)
        strich.color = farbeVon(s)
        strich.strokeWidth = 0.35f * p
        c.drawLine(x(s.x), y(s.y), x(s.x + f * (ziel.x - s.x)), y(s.y + f * (ziel.y - s.y)), strich)
    }

    // in Prozent der Bildhöhe
    private companion object { const val RAND = 2f; const val BREITE = 18f; const val TEMPO_H = 8f; const val KARTE_Y = RAND + TEMPO_H + 1f; const val KARTE_H = 32f; const val STAND_H = 5.6f; const val URTEIL = 2.3f /* Haken oder Kreuz vor IN und OUT */; const val ZEIGEDAUER = 1.5 /* s, so lange bleibt In oder Out stehen */; const val EINBLENDEN = 0.25 /* s des Originals, dann ist der Flug in der Zeitlupe ganz zu sehen */ }
}
