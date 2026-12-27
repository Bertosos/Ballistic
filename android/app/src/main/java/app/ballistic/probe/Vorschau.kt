package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import app.ballistic.kern.Schnittfolge
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.zeichenknopf
import app.ballistic.probe.Bausteine.text
import kotlin.math.roundToInt

/**
 * Kleiner Player im Speichern-Fenster: spielt nur die gewählten Ausschnitte, einen nach dem anderen, mit allem, was eingeblendet
 * wird. So ist vor dem Speichern zu sehen, was im Video landet. beiGross: Die Vorschau will das ganze Fenster oder gibt es zurück.
 * beiPunkt: Jetzt ist dieser Punkt zu sehen, -1: keiner.
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class Vorschau(ctx: Context, private val e: Ergebnis, private val w: Wertung, private val anzeige: Anzeige, private val beiGross: (Boolean) -> Unit, private val beiPunkt: (Int) -> Unit) : LinearLayout(ctx) {
    /** Was gerade gewählt ist; null: nichts. */
    var folge: Schnittfolge? = null; private set
    private var titel: List<List<Wischkarte>> = emptyList() // was vor jedem Ausschnitt steht und was nach dem letzten kommt, oder gar nichts

    /** Statt des Bilds: die Statistik am Ende oder eine, die der Nutzer ansehen will. */
    var tafel: Wischkarte? = null
        set(k) { field = k; auflage.invalidate() }
    private var defekt = false

    /** Welches Bild gerade zu sehen ist und welcher Punkt. */
    var bild = 0; private set
    private var punkt = -1
    var gross = false
        set(an) {
            field = an
            groesse.text = if (an) "Klein" else "Groß"
            groesse.bild = if (an) R.drawable.sym_klein else R.drawable.sym_gross
            ordne()
            beiGross(an)
        }

    private val auflage = object : View(ctx) {
        private val farbe = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dreieck = Path()

        override fun onDraw(c: Canvas) {
            anzeige.zeichne(c, width, height, bild)
            tafel?.let { it.zeichne(c, width.toFloat(), height.toFloat(), it.steht - 1e-3); return }
            zeichneTitel(c)
            // Am Anfang ein großer Startknopf, sonst nichts, was den Ball verdecken könnte
            if (sicht.spieler?.spielt == true || folge?.stelle(bild) != 0) return
            val r = ctx.px(24).toFloat(); val x = width / 2f; val y = height / 2f
            farbe.color = Color.argb(150, 0, 0, 0)
            c.drawCircle(x, y, r, farbe)
            farbe.color = Color.WHITE
            dreieck.apply { rewind(); moveTo(x - 0.3f * r, y - 0.5f * r); lineTo(x - 0.3f * r, y + 0.5f * r); lineTo(x + 0.55f * r, y); close() }
            c.drawPath(dreieck, farbe)
        }
    }
    /** Beim Abspielen wie im gespeicherten Video: über das Ende eines Ausschnitts, die Karte selbst und den Anfang des nächsten. */
    private fun zeichneTitel(c: Canvas) {
        val f = folge ?: return
        val s = sicht.spieler?.takeIf { titel.isNotEmpty() && it.spielt } ?: return
        val k = f.teil(bild); val teil = f.teile[k]
        fun male(k: Int, t: Double) = Wischkarte.zeichne(titel.getOrNull(k).orEmpty(), c, auflage.width.toFloat(), auflage.height.toFloat(), t)
        val ganz = dauer(k)
        if (bild == teil.first && ganz > 0) {
            val ab = s.vorspannAb
            male(k, if (ab == 0L) 0.0 else ((System.nanoTime() - ab) / 1e9).coerceAtMost(ganz))
            auflage.postInvalidateOnAnimation()
        } else male(k, ganz + (bild - teil.first) / e.fps)
        male(k + 1, (bild - teil.last) / e.fps)
    }

    /** So lange [s] steht vor diesem Ausschnitt etwas. */
    private fun dauer(k: Int) = titel.getOrNull(k)?.sumOf { it.steht } ?: 0.0

    private fun Abspieler.mitTitel() { vorspann = folge?.teile?.withIndex()?.associate { (k, t) -> t.first to dauer(k) }.orEmpty(); beiVorspann = auflage::postInvalidate }

    /** Es ist zu Ende gespielt. */
    private fun amEnde() {
        if (folge?.nach(spieler?.gezeigt ?: 0) == -1) tafel = titel.lastOrNull()?.lastOrNull()
        zeigeKnopf()
    }

    private val sicht: Videobild = Videobild(ctx, e, auflage, beiStart = { s -> s.mitTitel(); folge?.let(s::zeige) }, beiBild = ::zeigeStand, beiPause = ::amEnde,
        beiFehler = { defekt = true; melde("Die Vorschau geht mit diesem Video nicht:\n${it.message ?: it}") })
    private val hinweis = ctx.text(16f, GRAU, "").apply { gravity = Gravity.CENTER; setPadding(ctx.px(8), 0, ctx.px(8), 0); visibility = GONE }
    private val balken = SeekBar(ctx)
    private val stand = ctx.text(16f, HELL, "").apply { gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false; setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }
    private val play = ctx.zeichenknopf("Abspielen", R.drawable.sym_start, Art.HAUPT, 26) { spieleOderHalte() }
    private val zurueck = ctx.zeichenknopf("Voriger Ausschnitt", R.drawable.sym_zurueck) { springe(-1) }
    private val vor = ctx.zeichenknopf("Nächster Ausschnitt", R.drawable.sym_vor) { springe(1) }
    private val groesse: Knopf = ctx.knopf("Groß", R.drawable.sym_gross) { gross = !gross }.apply { setPadding(ctx.px(3), 0, ctx.px(3), 0); compoundDrawablePadding = ctx.px(4); passendeSchrift() }
    private val tasten = LinearLayout(ctx).apply { isBaselineAligned = false }
    private val bedienung = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
    internal val spieler get() = sicht.spieler

    init {
        orientation = VERTICAL
        auflage.setOnClickListener { spieleOderHalte() }
        balken.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, i: Int, vomNutzer: Boolean) { if (vomNutzer) folge?.let { spieler?.springe(it.bild(i)) } }
            override fun onStartTrackingTouch(b: SeekBar) = halte()
            override fun onStopTrackingTouch(b: SeekBar) = Unit
        })
        addView(FrameLayout(ctx).apply {
            addView(sicht, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(hinweis, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        }, LayoutParams(MATCH_PARENT, 0, 1f))
        for ((i, x) in listOf(zurueck to 1f, play to 1.4f, vor to 1f, groesse to 1.5f).withIndex()) tasten.addView(x.first, LayoutParams(0, MATCH_PARENT, x.second).apply { if (i > 0) marginStart = ctx.px(4) })
        for (v in listOf(stand, balken, tasten)) bedienung.addView(v)
        addView(bedienung, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        ordne()
    }

    /** Groß steht alles in einer Zeile unter dem Video, klein untereinander. */
    private fun ordne() {
        val hoch = context.px(KNOPF)
        bedienung.orientation = if (gross) HORIZONTAL else VERTICAL
        stand.layoutParams = if (gross) LayoutParams(context.px(150), context.px(24)) else LayoutParams(MATCH_PARENT, context.px(24))
        balken.layoutParams = if (gross) LayoutParams(0, hoch, 1f) else LayoutParams(MATCH_PARENT, context.px(36))
        tasten.layoutParams = if (gross) LayoutParams(context.px(250), hoch) else LayoutParams(MATCH_PARENT, hoch)
        bedienung.setPadding(0, context.px(3), if (gross) context.px(8) else 0, context.px(4))
    }

    /**
     * Neue Auswahl; bleibt sie gleich, läuft die Vorschau weiter. null: nichts ausgewählt. weiter: Sie bleibt auch sonst, wo sie ist, oder geht zum
     * nächsten Ausschnitt. titel: Karten vor jedem Ausschnitt und nach dem letzten, siehe [Titelkarte.zu], oder keine.
     */
    fun zeige(teile: Schnittfolge?, weiter: Boolean = false, titel: List<List<Wischkarte>> = emptyList()) {
        val gleich = teile?.teile == folge?.teile && (teile != null || hinweis.visibility == VISIBLE)
        this.titel = titel
        tafel = null // vielleicht wird jetzt auch sonst etwas anderes eingeblendet
        if (!gleich) folge = teile
        spieler?.mitTitel()
        if (gleich) return
        if (teile == null) {
            halte()
            if (!defekt) melde("Nichts ausgewählt.")
            return
        }
        if (!defekt) { hinweis.visibility = GONE; sicht.visibility = VISIBLE }
        balken.max = teile.laenge - 1
        if (weiter) {
            spieler?.beschraenke(teile)
            val ziel = teile.bild(teile.stelle(bild))
            if (ziel == bild) zeigeStand(bild) else spieler?.springe(ziel)
        } else {
            spieler?.zeige(teile)
            zeigeStand(teile.bild(0))
        }
        zeigeKnopf()
    }

    /** Die Auswahl von Anfang an abspielen. */
    fun spieleAb() {
        val f = folge ?: return
        if (defekt) return
        tafel = null
        spieler?.springe(f.bild(0))
        spieler?.spiele(true)
        zeigeKnopf()
    }

    private fun melde(s: String) {
        hinweis.text = s
        hinweis.visibility = VISIBLE
        sicht.visibility = INVISIBLE // die Bildfläche bleibt erhalten
        stand.text = ""
        zeigeKnopf()
    }

    fun halte() {
        spieler?.spiele(false)
        zeigeKnopf()
    }

    /** Vor dem Speichern: Der Videochip soll frei sein. */
    fun beende() = sicht.beende()

    private fun spieleOderHalte() {
        val s = spieler ?: return
        if (folge == null || defekt) return
        tafel = null
        s.spiele(!s.spielt)
        zeigeKnopf()
    }

    /** Zum nächsten Ausschnitt oder an den Anfang von diesem, von dort zum vorigen. */
    private fun springe(d: Int) {
        val f = folge ?: return
        val k = f.teil(bild)
        val ziel = if (d > 0) k + 1 else if (bild - f.teile[k].first > e.fps) k else k - 1
        if (ziel < f.teile.size) spieler?.springe(f.teile[maxOf(0, ziel)].first)
    }

    private fun zeigeKnopf() {
        val laeuft = spieler?.spielt == true
        play.bild = if (laeuft) R.drawable.sym_pause else R.drawable.sym_start
        play.contentDescription = if (laeuft) "Anhalten" else "Abspielen"
        keepScreenOn = laeuft
        for (k in listOf(play, zurueck, vor, balken)) { k.isEnabled = folge != null && !defekt; k.alpha = if (k.isEnabled) 1f else 0.4f }
        auflage.invalidate()
    }

    private fun zeigeStand(i: Int) {
        if (folge?.nach(i) != -1) tafel = null
        bild = i
        auflage.invalidate()
        val f = folge ?: return
        if (defekt) return
        val s = f.stelle(i)
        balken.progress = s
        // Im Vorlauf läuft der Punkt davor noch, gemeint ist aber schon der, dessen Aufschlag gleich kommt
        val teil = f.teile[f.teil(i)]
        val jetzt = maxOf(w.bei(i / e.fps), w.zeilen.indexOfFirst { it.punkt.t in teil.first / e.fps..teil.last / e.fps })
        if (jetzt != punkt) { punkt = jetzt; beiPunkt(jetzt) }
        fun uhr(bilder: Int) = Exportfenster.uhr((bilder / e.fps).roundToInt().toDouble())
        stand.text = listOfNotNull(
            if (f.teile.size > 1) "${f.teil(i) + 1} von ${f.teile.size}" else null, if (punkt >= 0) "Punkt ${punkt + 1}" else null, "${uhr(s)} / ${uhr(f.laenge)}",
        ).joinToString(" · ")
    }

    /** Ist die App nicht mehr zu sehen, soll auch der Ton nicht weiterlaufen. */
    override fun onWindowVisibilityChanged(sichtbar: Int) {
        super.onWindowVisibilityChanged(sichtbar)
        if (sichtbar != VISIBLE) halte()
    }
}
