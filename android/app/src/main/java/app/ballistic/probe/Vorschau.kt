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

/**
 * Kleiner Player im Speichern-Fenster: spielt nur die gewählten Ausschnitte, einen nach dem anderen, mit allem, was eingeblendet
 * wird, auch Titel, Zeitlupen und Animationen. So ist vor dem Speichern zu sehen, was im Video landet. beiGross: Die Vorschau will das ganze Fenster oder gibt es zurück.
 * beiPunkt: Jetzt ist dieser Punkt zu sehen, -1: keiner.
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class Vorschau(ctx: Context, private val e: Ergebnis, private val w: Wertung, internal val anzeige: Anzeige, private val beiGross: (Boolean) -> Unit, private val beiPunkt: (Int) -> Unit) : LinearLayout(ctx) {
    /** Was gerade gewählt ist; null: nichts. */
    var folge: Schnittfolge? = null; private set

    /** Bleibt, auch wenn nichts mehr gewählt ist: So geht es danach an derselben Stelle weiter. */
    internal var ablauf: Ablauf? = null; private set

    /** Statt des Bilds: die Statistik am Ende oder eine, die der Nutzer ansehen will. */
    var tafel: Wischkarte? = null
        set(k) { field = k; auflage.invalidate() }
    private var defekt = false

    /** Welches Bild gerade zu sehen ist und welcher Punkt. */
    private var ort = Ort(0, 0)
    val bild get() = ort.bild
    private var punkt = -1
    private var filmbild: Filmbild? = null // solange eine Animation läuft
    private val schild = Zeitlupenschild(ctx)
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
            val lupe = lupe()
            if (!filmLaeuft()) {
                anzeige.zeichne(c, width, height, bild, schlag = lupe?.bild ?: -1)
                if (lupe != null) schild.zeichne(c, width.toFloat(), height.toFloat())
            }
            tafel?.let { it.zeichne(c, width.toFloat(), height.toFloat(), it.steht - 1e-3); return }
            if (sicht.spieler?.spielt == true) ablauf?.zeichne(c, width.toFloat(), height.toFloat(), zeit())
            // Am Anfang ein großer Startknopf, sonst nichts, was den Ball verdecken könnte
            if (sicht.spieler?.spielt == true || ort.strecke != 0 || folge?.stelle(bild) != 0) return
            val r = ctx.px(24).toFloat(); val x = width / 2f; val y = height / 2f
            farbe.color = Color.argb(150, 0, 0, 0)
            c.drawCircle(x, y, r, farbe)
            farbe.color = Color.WHITE
            dreieck.apply { rewind(); moveTo(x - 0.3f * r, y - 0.5f * r); lineTo(x - 0.3f * r, y + 0.5f * r); lineTo(x + 0.55f * r, y); close() }
            c.drawPath(dreieck, farbe)
        }
    }
    private fun filmLaeuft() = filmstand >= 0

    /** So weit [s] ist die Animation, -1: keine zu sehen. */
    internal val filmstand get() = filmbild?.stand ?: -1.0

    /** Der Schlag, der gerade in Zeitlupe zu sehen ist. */
    private fun lupe() = ablauf?.teile?.getOrNull(ort.strecke)?.einlage?.takeIf { it.lupe != null }

    /** Wo im neuen Video [s] es gerade ist. */
    private fun zeit(): Double {
        val s = spieler
        return ablauf?.zeit(ort, if (s == null || s.ort.strecke != ort.strecke) Halt(0, 0) else s.halt, filmbild?.stand ?: 0.0, System.nanoTime()) ?: 0.0
    }

    /** Solange das Bild steht und nur ein Titel oder eine Animation läuft, meldet der Player nichts. */
    private val takt = object : Runnable {
        override fun run() {
            zeigeZeit()
            auflage.invalidate()
            if (spieler?.run { spielt && halt.ab != 0L } == true) auflage.postOnAnimation(this)
        }
    }

    /** Ein Titel oder eine Animation beginnt oder ist vorbei. */
    private fun wechsel() {
        val s = spieler ?: return
        zeigeStand(s.ort)
        auflage.removeCallbacks(takt)
        takt.run()
        pruefeFilm()
    }

    /** Die Bildfläche für eine Animation gibt es nur, solange eine an der Reihe ist und nichts angehalten hat. */
    private fun pruefeFilm() {
        val soll = spieler?.takeIf { it.spielt && it.halt.ab != 0L }?.let { ablauf?.teile?.getOrNull(it.ort.strecke) }?.takeIf { it.steht }?.einlage
        if (soll?.bild == filmbild?.einlage?.bild) return
        filmbild?.let(sicht::removeView)
        filmbild = soll?.let { x -> Filmbild(context, e, x) { spieler?.weiter() }.also { sicht.addView(it, 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER)) } }
    }

    /** Es ist zu Ende gespielt. */
    private fun amEnde() {
        val a = ablauf
        val s = spieler
        if (a != null && s != null && s.ort.strecke == a.teile.size - 1 && s.ort.bild == a.teile.last().strecke.bilder.last) tafel = a.schlusskarte
        zeigeKnopf()
    }

    private val sicht: Videobild = Videobild(ctx, e, auflage, beiStart = { s -> s.beiWechsel = { post(::wechsel) }; ablauf?.let { s.zeige(it.strecken) } }, beiBild = { spieler?.let { zeigeStand(it.ort) } }, beiPause = ::amEnde,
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
            override fun onProgressChanged(b: SeekBar, i: Int, vomNutzer: Boolean) { if (vomNutzer) ablauf?.let { spieler?.springe(it.ort(i / BALKEN)) } }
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
     * nächsten Ausschnitt. einlagen: Animationen und Zeitlupen. titel: Karten vor jedem Ausschnitt und nach dem letzten, siehe [Titelkarte.zu], oder keine.
     */
    internal fun zeige(teile: Schnittfolge?, weiter: Boolean = false, einlagen: List<Einlage> = emptyList(), titel: List<List<Wischkarte>> = emptyList()) {
        val gleich = teile?.teile == folge?.teile && (teile != null || hinweis.visibility == VISIBLE)
        tafel = null // vielleicht wird jetzt auch sonst etwas anderes eingeblendet
        if (teile == null) {
            folge = null
            if (gleich) return
            halte()
            if (!defekt) melde("Nichts ausgewählt.")
            return
        }
        folge = teile
        val alt = ablauf
        val neu = Ablauf(context, e, teile.teile, einlagen, titel).also { ablauf = it }
        if (!defekt) { hinweis.visibility = GONE; sicht.visibility = VISIBLE }
        balken.max = maxOf(1, (neu.dauer * BALKEN).toInt())
        if (alt != null && (gleich || weiter)) {
            val dort = neu.entspricht(alt, ort)
            spieler?.beschraenke(neu.strecken, dort)
            zeigeStand(dort)
        } else {
            spieler?.zeige(neu.strecken)
            zeigeStand(Ort(0, teile.bild(0)))
        }
        pruefeFilm()
        zeigeKnopf()
    }

    /** Die Auswahl von Anfang an abspielen. */
    fun spieleAb() {
        val f = folge ?: return
        if (defekt) return
        tafel = null
        spieler?.springe(Ort(0, f.bild(0)))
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
        val a = ablauf ?: return
        val k = a.teile[ort.strecke].bereich
        fun beginn(bereich: Int) = a.teile.indexOfFirst { it.bereich == bereich }
        val ziel = if (d > 0) k + 1 else if (zeit() - a.teile[beginn(k)].beginn > 1) k else k - 1
        if (ziel < a.bereiche.size) beginn(maxOf(0, ziel)).let { spieler?.springe(Ort(it, a.teile[it].strecke.bilder.first)) }
    }

    private fun zeigeKnopf() {
        val laeuft = spieler?.spielt == true
        play.bild = if (laeuft) R.drawable.sym_pause else R.drawable.sym_start
        play.contentDescription = if (laeuft) "Anhalten" else "Abspielen"
        keepScreenOn = laeuft
        for (k in listOf(play, zurueck, vor, balken)) { k.isEnabled = folge != null && !defekt; k.alpha = if (k.isEnabled) 1f else 0.4f }
        pruefeFilm()
        auflage.invalidate()
    }

    private fun zeigeStand(o: Ort) {
        val a = ablauf ?: return
        if (o.strecke >= a.teile.size) return // noch aus der vorigen Auswahl
        if (o.strecke != a.teile.size - 1 || o.bild != a.teile.last().strecke.bilder.last) tafel = null
        ort = o
        auflage.invalidate()
        if (defekt) return
        // Im Vorlauf läuft der Punkt davor noch, gemeint ist aber schon der, dessen Aufschlag gleich kommt
        val teil = a.bereiche[a.teile[o.strecke].bereich]
        val jetzt = maxOf(w.bei(o.bild / e.fps), w.zeilen.indexOfFirst { it.punkt.t in teil.first / e.fps..teil.last / e.fps })
        if (jetzt != punkt) { punkt = jetzt; beiPunkt(jetzt) }
        zeigeZeit()
    }

    /** Zeiten wie im gespeicherten Video. */
    private fun zeigeZeit() {
        val a = ablauf ?: return
        if (defekt || folge == null) return
        val s = if (tafel != null) a.dauer else zeit()
        balken.progress = (s * BALKEN).toInt()
        val k = a.teile[ort.strecke].bereich
        stand.text = listOfNotNull(
            if (a.bereiche.size > 1) "${k + 1} von ${a.bereiche.size}" else null, if (punkt >= 0) "Punkt ${punkt + 1}" else null, "${Exportfenster.uhr(s)} / ${Exportfenster.uhr(a.dauer)}",
        ).joinToString(" · ")
    }

    /** Ist die App nicht mehr zu sehen, soll auch der Ton nicht weiterlaufen. */
    override fun onWindowVisibilityChanged(sichtbar: Int) {
        super.onWindowVisibilityChanged(sichtbar)
        if (sichtbar != VISIBLE) halte()
    }

    private companion object { const val BALKEN = 30.0 /* Schritte je Sekunde */ }
}
