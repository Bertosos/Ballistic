package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import app.ballistic.kern.Aufschlagort
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Platz
import app.ballistic.kern.Schlagart
import app.ballistic.kern.Schlagort
import app.ballistic.kern.Statistik
import app.ballistic.kern.Statistikwert
import app.ballistic.kern.Statistikzeile
import app.ballistic.kern.Zone
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.GRUND
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.auswahl
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.nebeneinander
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Schlagzeichen.Form
import app.ballistic.probe.Schlagzeichen.Fuellung
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

private val GEWONNEN = Color.rgb(77, 190, 240)
private val VERLOREN = Color.rgb(240, 146, 72)
private val FELD = Color.rgb(27, 58, 43)
private val SCHWAECHER = Color.rgb(142, 170, 154) // Balken des anderen Spielers

private typealias Zeichen = Pair<Form, Fuellung>

/** Beide Spieler nebeneinander wie im Tennisfernsehen, daneben Karten ihrer Aufschläge und Schläge. Füllt den ganzen Bildschirm. */
@SuppressLint("SetTextI18n")
object Statistikfenster {
    /** spieleAb: Das Fenster ist zu, das Video soll ab dieser Zeit [s] laufen. */
    internal fun zeige(ctx: Context, wertung: Wertung, gehe: (Bereich) -> Unit = {}, spieleAb: (Double) -> Unit): Dialog = with(ctx) {
        fun px(x: Int) = ctx.px(x)
        val dialog = Bereichsfenster(ctx, Bereich.STATISTIK, gehe)
        val saetze = (wertung.saetze.maxOrNull() ?: 0) + 1
        var satz: Int? = null // null: ganzes Match
        var statistik = wertung.statistik()
        val reihe = wertung.reihe.map { it to wertung.spieler(it) }

        // ------------------------------------------------ links: Vergleich
        val tabelle = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), px(4), px(12), px(16))
        }
        fun fuelle() {
            tabelle.removeAllViews()
            tabelle.vergleiche(statistik, reihe)
            tabelle.addView(text(15f, GRAU, "$HINWEIS Das änderst du in der Punkteliste über die drei Punkte.").apply { setPadding(0, px(14), 0, 0) })
        }

        // ------------------------------------------------ rechts: Karten
        fun zurStelle(t: Double) { dialog.dismiss(); spieleAb(t) }
        val aufschlagkarte = Aufschlagkarte(ctx) { zurStelle(it.t) }
        val schlagkarte = Schlagkarte(ctx) { zurStelle(it.t) }
        val zahl = text(15f, GRAU, "").apply { gravity = Gravity.CENTER; maxLines = 2; setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, TypedValue.COMPLEX_UNIT_SP) }
        var wer = 0
        var art = 0
        var karte = 0
        var hand: Schlagart? = null
        var nurVolleys = false
        lateinit var versuche: View
        lateinit var haende: View
        val aufschlaglegende = legende(ctx, aufschlag = true)
        val schlaglegende = legende(ctx, aufschlag = false, untereinander = true)
        val neben = LinearLayout(ctx).apply { // die Karte einer Platzhälfte ist schmal, daneben ist Platz
            gravity = Gravity.CENTER_VERTICAL
            addView(schlagkarte, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(schlaglegende, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = px(6) })
        }
        fun zeichne() {
            val s = statistik.spieler[reihe[wer].first]
            aufschlagkarte.orte = s.orte.filter { art == 0 || it.zweiter == (art == 2) }
            val orte = (if (karte == 1) s.platzierung else s.position).filter { (hand == null || it.art == hand) && (!nurVolleys || it.volley) }
            schlagkarte.stelle(orte, eigenesFeld = karte == 2)
            aufschlagkarte.visibility = if (karte == 0) View.VISIBLE else View.GONE
            schlagkarte.visibility = if (karte == 0) View.GONE else View.VISIBLE
            versuche.visibility = aufschlagkarte.visibility
            haende.visibility = schlagkarte.visibility
            neben.visibility = schlagkarte.visibility
            aufschlaglegende.visibility = aufschlagkarte.visibility
            zahl.text = when {
                karte == 0 -> if (s.aufschlaege == 0) "Kein Aufschlag in diesem Video" else "Aufsprung gesehen: ${s.orte.size} von ${s.aufschlaege} · Antippen zeigt ihn\n8/9 heißt: 8 von 9 Punkten gewonnen"
                s.schlaege == 0 -> "Kein Schlag in diesem Video"
                hand != null || nurVolleys -> {
                    val alle = if (nurVolleys) s.volleys else if (hand == Schlagart.VORHAND) s.vorhand.ja else s.vorhand.von - s.vorhand.ja
                    "${hand?.text ?: "Volley"}: ${if (karte == 1) "Aufsprung gesehen" else "Treffpunkt bekannt"} bei ${orte.size} von $alle"
                }
                karte == 1 -> "Wohin: Aufsprung gesehen bei ${s.platzierung.size} von ${s.schlaege} Schlägen, ohne Aufschläge"
                else -> "Von wo: Treffpunkt bekannt bei ${s.position.size} von ${s.schlaege} Schlägen, ohne Aufschläge"
            }
        }
        val rechts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(6), px(8), px(4))
            addView(auswahl(listOf("Aufschlag", "Platzierung", "Position")) { karte = it; zeichne() }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF_ENG)))
            addView(LinearLayout(ctx).apply {
                isBaselineAligned = false
                fun breit(g: Float) = LinearLayout.LayoutParams(0, MATCH_PARENT, g)
                addView(auswahl(reihe.map { it.second }) { wer = it; zeichne() }, breit(1f))
                versuche = auswahl(listOf("Alle", "1.", "2.")) { art = it; zeichne() }
                addView(versuche, breit(1.3f).apply { marginStart = px(5) })
                haende = auswahl(listOf("Alle") + Schlagart.entries.map { it.text } + "Volley") { hand = Schlagart.entries.getOrNull(it - 1); nurVolleys = it > Schlagart.entries.size; zeichne() }
                addView(haende, breit(2.1f).apply { marginStart = px(5) })
            }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF_ENG)).apply { topMargin = px(5); bottomMargin = px(4) })
            for (k in listOf(aufschlagkarte, neben)) addView(k, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(aufschlaglegende, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(zahl, LinearLayout.LayoutParams(MATCH_PARENT, px(38)))
        }
        fun teile() {
            val was = satz?.let { "Satz ${it + 1}" } ?: "Ganzes Match"
            Blatt(ctx, if (saetze > 1) "$was teilen" else "Statistik teilen", schliessbar = true)
                .eintrag("Als Bild", R.drawable.sym_statistik) { Statistikbild.speichere(ctx, wertung, satz, dialog) }
                .eintrag("Als Text", R.drawable.sym_bericht) {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, (satz?.let { "${it + 1}. Satz · " } ?: "") + statistik.text(reihe)), "Statistik teilen"))
                }.show()
        }
        fuelle()
        zeichne()

        dialog.stelle(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false
                setPadding(px(10), px(6), px(8), px(5))
                if (saetze > 1) addView(auswahl(listOf("Ganzes Match") + List(saetze) { "Satz ${it + 1}" }) {
                    satz = if (it == 0) null else it - 1
                    statistik = wertung.statistik(satz)
                    fuelle()
                    zeichne()
                }, LinearLayout.LayoutParams(0, px(KNOPF_ENG), 1f)) else addView(text(22f, HELL, "Statistik", fett = true), nebeneinander(1f))
                addView(knopf("Teilen", R.drawable.sym_teilen) { teile() }.apply { setPadding(px(7), 0, px(7), 0); passendeSchrift() }, LinearLayout.LayoutParams(px(84), px(KNOPF_ENG)).apply { marginStart = px(6) })
            })
            addView(namenszeile(reihe, wertung.satzstaende.joinToString("  ") { s -> reihe.joinToString(":") { "${s[it.first]}" } }))
            addView(ScrollView(ctx).apply { addView(tabelle) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        } to 1f, rechts to 1.06f)
        dialog.show()
        dialog
    }

    /** Beide Namen außen, wie die Werte darunter, das Ergebnis dazwischen. */
    internal fun Context.namenszeile(reihe: List<Pair<Int, String>>, ergebnis: String = "") = LinearLayout(this).apply {
        setBackgroundColor(Bausteine.TIEF)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(12), px(3), px(12), px(3))
        fun name(n: String, wo: Int) = addView(text(19f, HELL, n, fett = true).apply { gravity = wo; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        name(reihe[0].second, Gravity.START)
        if (ergebnis.isNotEmpty()) addView(text(19f, Bausteine.GELB, ergebnis, fett = true).apply { maxLines = 1; setPadding(px(6), 0, px(6), 0) })
        name(reihe[1].second, Gravity.END)
    }

    /** Alle Werte beider Spieler untereinander. reihe: Spieler von links nach rechts mit ihren Namen. */
    internal fun LinearLayout.vergleiche(statistik: Statistik, reihe: List<Pair<Int, String>>) {
        addView(context.text(15f, GRAU, statistik.kopf).apply { gravity = Gravity.CENTER })
        for (g in statistik.gruppen) {
            addView(context.text(17f, HELL, g.titel, fett = true).apply { gravity = Gravity.CENTER; setPadding(0, px(12), 0, px(2)) })
            g.zeilen.forEach { addView(vergleich(context, it, reihe)) }
        }
    }
    private fun View.px(x: Int) = context.px(x)

    private fun wert(ctx: Context, w: Statistikwert, besser: Boolean, links: Boolean) = ctx.text(18f, HELL, SpannableStringBuilder().apply {
        fun teil(s: String, vararg art: Any) { val a = length; append(s); art.forEach { setSpan(it, a, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
        val gross = { teil(w.text, TypefaceSpan(if (besser) Schrift.fett(ctx) else Schrift.normal(ctx))) }
        val klein = { teil(w.zusatz, RelativeSizeSpan(0.78f), ForegroundColorSpan(GRAU)) }
        if (links) { gross(); if (w.zusatz.isNotEmpty()) { append(" "); klein() } } else { if (w.zusatz.isNotEmpty()) { klein(); append(" ") }; gross() }
    }).apply { gravity = if (links) Gravity.START else Gravity.END; maxLines = 1 }

    private fun vergleich(ctx: Context, z: Statistikzeile, reihe: List<Pair<Int, String>>) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, px(5), 0, px(5))
        val (a, b) = reihe.map { it.first }
        contentDescription = "${z.titel}: ${reihe.joinToString(", ") { (s, n) -> "$n ${z.werte[s].text}" }}"
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(wert(ctx, z.werte[a], z.besser(a), true))
            addView(ctx.text(15f, GRAU, z.titel).apply { gravity = Gravity.CENTER; includeFontPadding = false; setPadding(px(6), 0, px(6), 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)) // was die Zahlen übrig lassen
            addView(wert(ctx, z.werte[b], z.besser(b), false))
        })
        addView(Balken(ctx, z, a, b), LinearLayout.LayoutParams(MATCH_PARENT, px(4)).apply { topMargin = px(3) })
    }

    /** Was die Zeichen auf den Karten heißen. aufschlag: auf der [Aufschlagkarte], sonst auf der [Schlagkarte]. untereinander: eine schmale Spalte. */
    internal fun legende(ctx: Context, aufschlag: Boolean, untereinander: Boolean = false) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        fun gruppe(vararg teile: Triple<Zeichen, Int, String>) = addView(LinearLayout(ctx).apply {
            orientation = if (untereinander) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (untereinander) Gravity.START else Gravity.CENTER
            for ((z, farbe, was) in teile) addView(ctx.text(15f, HELL, was).apply {
                includeFontPadding = false
                maxLines = 1
                setCompoundDrawables(Zeichenbild(ctx, z.first, z.second, farbe), null, null, null)
                compoundDrawablePadding = px(5)
                setPadding(if (untereinander) 0 else px(7), px(2), if (untereinander) 0 else px(7), px(2))
            })
        }, LinearLayout.LayoutParams(if (untereinander) WRAP_CONTENT else MATCH_PARENT, WRAP_CONTENT).apply { if (untereinander && childCount > 0) topMargin = px(8) })
        val f = if (aufschlag) Form.DREIECK else Form.KREIS
        if (aufschlag) gruppe(Triple(f to Fuellung.VOLL, GEWONNEN, "gewonnen"), Triple(f to Fuellung.LEER, VERLOREN, "verloren"), Triple(f to Fuellung.KREUZ, GRAU, "Fehler"))
        else {
            gruppe(Triple(Form.KREIS to Fuellung.VOLL, farbeFuer(Schlagart.VORHAND), "Vorhand"), Triple(Form.QUADRAT to Fuellung.VOLL, farbeFuer(Schlagart.RUECKHAND), "Rückhand"), Triple(Form.RAUTE to Fuellung.VOLL, farbeFuer(null as Schlagart?), "nicht erkannt"))
            gruppe(Triple(f to Fuellung.VOLL, HELL, "gewonnen"), Triple(f to Fuellung.LEER, HELL, "verloren"), Triple(f to Fuellung.KREUZ, HELL, "Fehler"))
        }
    }

    /** Ein [Schlagzeichen] als Bild vor einem Wort. */
    private class Zeichenbild(ctx: Context, private val form: Form, private val fuellung: Fuellung, private val farbe: Int) : android.graphics.drawable.ShapeDrawable() {
        private val zeichen = Schlagzeichen(GRUND)
        init { ctx.px(15).let { setBounds(0, 0, it, it) } }
        override fun draw(c: Canvas) = zeichen.zeichne(c, bounds.exactCenterX(), bounds.exactCenterY(), 0.36f * bounds.width(), form, fuellung, farbe)
    }

    internal const val HINWEIS = "Die Länge eines Ballwechsels zählt alle Schläge mit dem Aufschlag und ist ungefähr. " +
        "Ein Ass zählt erst, wenn du den Punkt in der Punkteliste als Winner angibst, denn meist ging nur der Return daneben. Tempo heißt: gleich nach dem Schlag, wie vom Radar am Platz; Aufschlagfehler zählen dabei nicht. " +
        "~ heißt, dass es meist nur geschätzt ist. Schläge, deren Tempo nicht glaubwürdig zu messen war, fehlen dabei. Beim Ø ist der höhere Wert nur hervorgehoben, wenn der Unterschied kein Zufall sein dürfte. " +
        "Vorhand oder Rückhand erkennt die App daran, wie die Schultern beim Ausholen gedreht sind, und sonst daran, auf welcher Körperseite der Ball beim Treffen ist; das ist unsicherer. Ist beides nicht eindeutig, bleibt es offen; diese Schläge zählen nur unter „Schläge im Ballwechsel“ und „Übrige“. " +
        "Volley heißt: vorn am Netz aus der Luft getroffen, auch als Schmetterball. " +
        "Einen wiederholten Aufschlag (Netzroller) hält die App für einen Fehler."

    /** Zwei Balken von der Mitte nach außen; der bessere Wert leuchtet. */
    private class Balken(ctx: Context, private val z: Statistikzeile, private val links: Int, private val rechts: Int) : View(ctx) {
        private val farbe = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(c: Canvas) {
            val mitte = width / 2f
            val luecke = height / 4f
            val lang = mitte - luecke
            val groesste = z.werte.mapNotNull { it.menge }.maxOrNull() ?: return
            for ((s, nach) in listOf(links to -1, rechts to 1)) {
                val w = z.werte[s]
                farbe.color = Bausteine.HOCH
                balken(c, mitte + nach * luecke, nach * lang)
                val anteil = w.menge?.let { if (w.anteil) it else if (groesste > 0) it / groesste else 0.0 } ?: continue
                farbe.color = if (z.besser(s)) Bausteine.GELB else SCHWAECHER
                if (anteil > 0) balken(c, mitte + nach * luecke, (nach * lang * anteil).toFloat())
            }
        }

        private fun balken(c: Canvas, von: Float, lang: Float) = c.drawRoundRect(min(von, von + lang), 0f, maxOf(von, von + lang), height.toFloat(), height / 2f, height / 2f, farbe)
    }
}

/** Karte mit [Schlagzeichen] zum Antippen. Gewonnen: gefüllt, verloren: leer, Fehler: Kreuz. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
abstract class Ortskarte<T>(ctx: Context, private val angetippt: (T) -> Unit) : View(ctx) {
    protected var eintraege: List<T> = emptyList()
    protected val dp = resources.displayMetrics.density
    protected val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
    protected val flaeche = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val linie = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 2 * dp }
    protected val teiler = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Bausteine.RAND; strokeWidth = dp; pathEffect = DashPathEffect(floatArrayOf(4 * dp, 4 * dp), 0f)
    }
    private val zeichen = Schlagzeichen(GRUND)
    private val normal = Schrift.mittel(ctx)
    private val fettdruck = Schrift.fett(ctx)
    private val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    /** Wo dieser Eintrag in der Ansicht liegt. */
    internal abstract fun ort(o: T): FloatArray

    protected fun text(c: Canvas, s: String, x: Float, grundlinie: Float, groesse: Float, farbe: Int, fett: Boolean = false, /** so breit darf es werden */ platz: Float = Float.MAX_VALUE) {
        schrift.textSize = groesse * sp
        schrift.color = farbe
        schrift.typeface = if (fett) fettdruck else normal
        schrift.measureText(s).let { if (it > platz) schrift.textSize *= platz / it }
        c.drawText(s, x, grundlinie, schrift)
    }

    internal fun marke(c: Canvas, o: T, drin: Boolean, gewonnen: Boolean, r: Float, form: Form, farbe: Int) {
        val (x, y) = ort(o)
        zeichen.zeichne(c, x, y, r, form, if (!drin) Fuellung.KREUZ else if (gewonnen) Fuellung.VOLL else Fuellung.LEER, farbe)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action != MotionEvent.ACTION_UP) return true
        fun weit(o: T) = ort(o).let { hypot(it[0] - e.x, it[1] - e.y) }
        eintraege.minByOrNull(::weit)?.takeIf { weit(it) < 28 * dp }?.let(angetippt)
        return true
    }
}

/** Aufschlagfelder aus der Sicht des Aufschlägers, darin jeder Aufschlag an seinem Aufsprung und je Zone die Verteilung. */
class Aufschlagkarte(ctx: Context, angetippt: (Aufschlagort) -> Unit) : Ortskarte<Aufschlagort>(ctx, angetippt) {
    var orte: List<Aufschlagort>
        get() = eintraege
        set(neu) { eintraege = neu; contentDescription = "Karte mit ${neu.size} Aufschlägen"; invalidate() }

    /** Ort auf dem Bildschirm; was weiter draußen aufkam, steht am Rand. Breiter als in echt, damit die Zahlen je Zone Platz haben. */
    private fun x(x: Double) = (width / 2 * (1 + x.coerceIn(-RAND + 0.2, RAND - 0.2) / RAND)).toFloat()
    private fun y(y: Double) = (OBEN_SP * sp + (height - (OBEN_SP + UNTEN_SP) * sp) * (1 - y.coerceIn(0.0, TIEFE - 0.2) / TIEFE)).toFloat()
    override fun ort(o: Aufschlagort) = floatArrayOf(x(o.x), y(o.y))

    override fun onDraw(c: Canvas) {
        val b = Platz.EINZEL; val t = Platz.AUFSCHLAGLINIE
        flaeche.color = FELD
        c.drawRect(x(-b), y(t), x(b), y(0.0), flaeche)
        for (i in listOf(-2, -1, 1, 2)) c.drawLine(x(i * b / 3), y(0.0), x(i * b / 3), y(t), teiler)
        c.drawRect(x(-b), y(t), x(b), y(0.0), linie)
        c.drawLine(x(0.0), y(0.0), x(0.0), y(t), linie)
        linie.strokeWidth = 4 * dp
        c.drawLine(x(-b) - 8 * dp, y(0.0), x(b) + 8 * dp, y(0.0), linie) // Netz
        linie.strokeWidth = 2 * dp
        for (h in Haelfte.entries) {
            val s = if (h == Haelfte.EINSTAND) -1 else 1
            text(c, if (h == Haelfte.EINSTAND) "bei Einstand" else "bei Vorteil", x(s * b / 2), 13 * sp, 14f, GRAU)
            val drin = orte.filter { it.haelfte == h && it.drin }
            val platz = x(b / 3) - x(0.0) - 5 * dp
            for (z in Zone.entries) {
                val um = x(s * b * (2 - z.ordinal + 0.5) / 3)
                text(c, z.text, um, y(0.0) + 15 * sp, 14f, GRAU, platz = platz)
                val hier = drin.filter { it.zone == z }
                if (hier.isEmpty()) continue
                text(c, "${Math.round(100.0 * hier.size / drin.size)} %", um, y(0.0) - 19 * sp, 17f, HELL, fett = true, platz = platz)
                text(c, "${hier.count { it.gewonnen }}/${hier.size}", um, y(0.0) - 5 * sp, 14f, HELL, platz = platz)
            }
        }
        for (o in orte.sortedBy { it.drin }) marke(c, o, o.drin, o.gewonnen, 5 * dp, Form.DREIECK, if (!o.drin) GRAU else if (o.gewonnen) GEWONNEN else VERLOREN)
    }

    private companion object {
        const val RAND = 4.9 // m; so weit ist neben der Mitte
        const val TIEFE = 8.0 // und so weit hinter dem Netz zu sehen
        const val OBEN_SP = 19f // Platz für die Beschriftung
        const val UNTEN_SP = 20f
    }
}

/**
 * Eine Platzhälfte aus der Sicht des Spielers, der Gegner ist oben: wohin seine Schläge gingen (Netz unten) oder von wo er sie
 * schlug (Netz oben). Links steht die Verteilung nach der Tiefe, am offenen Rand die nach links, Mitte und rechts.
 */
class Schlagkarte(ctx: Context, angetippt: (Schlagort) -> Unit) : Ortskarte<Schlagort>(ctx, angetippt) {
    private var eigenes = false
    val orte: List<Schlagort> get() = eintraege

    fun stelle(orte: List<Schlagort>, eigenesFeld: Boolean) {
        eintraege = orte
        eigenes = eigenesFeld
        contentDescription = "Karte mit ${orte.size} Schlägen"
        invalidate()
    }

    private val links get() = LINKS_SP * sp
    private fun x(x: Double) = (links + (width - links) / 2 * (1 + x.coerceIn(-RAND + 0.2, RAND - 0.2) / RAND)).toFloat()
    /** tief: Abstand vom Netz [m] */
    private fun y(tief: Double): Float {
        val h = height - (ZAHL_SP + NETZ_SP) * sp
        val f = tief.coerceIn(0.0, TIEFE - 0.2) / TIEFE
        return (if (eigenes) NETZ_SP * sp + h * f else ZAHL_SP * sp + h * (1 - f)).toFloat()
    }
    override fun ort(o: Schlagort) = floatArrayOf(x(o.x), y(abs(o.y)))

    override fun onDraw(c: Canvas) {
        val b = Platz.EINZEL; val d = Platz.DOPPEL; val t = Platz.AUFSCHLAGLINIE; val g = Platz.HALBE_LAENGE
        fun rechteck(x0: Double, y0: Double, x1: Double, y1: Double, p: Paint) = c.drawRect(x(x0), minOf(y(y0), y(y1)), x(x1), maxOf(y(y0), y(y1)), p)
        flaeche.color = FELD
        rechteck(-b, 0.0, b, g, flaeche)
        for (i in listOf(-1, 1)) c.drawLine(x(i * b / 3), y(0.0), x(i * b / 3), y(TIEFE), teiler)
        rechteck(-d, 0.0, d, g, linie)
        rechteck(-b, 0.0, b, g, linie)
        c.drawLine(x(-b), y(t), x(b), y(t), linie)
        c.drawLine(x(0.0), y(0.0), x(0.0), y(t), linie)
        linie.strokeWidth = 4 * dp
        c.drawLine(x(-d) - 8 * dp, y(0.0), x(d) + 8 * dp, y(0.0), linie) // Netz
        linie.strokeWidth = 2 * dp
        c.drawLine(links, y(t), x(-d), y(t), teiler)
        if (eigenes) c.drawLine(links, y(g), x(-d), y(g), teiler)

        for (o in orte.sortedBy { it.drin }) marke(c, o, o.drin, o.gewonnen, 4 * dp, Schlagzeichen.form(o.art), farbeFuer(o.art))

        // Wohin: nur, was im Feld war. Von wo: alle.
        val zaehlt = if (eigenes) orte else orte.filter { it.drin }
        if (zaehlt.isEmpty()) return
        fun anteil(l: List<Schlagort>) = "${Math.round(100.0 * l.size / zaehlt.size)} %"
        val rand = if (eigenes) height - 4 * sp else 13 * sp
        for ((k, l) in zaehlt.groupBy { ((it.x + b) / (2 * b / 3)).toInt().coerceIn(0, 2) }) text(c, anteil(l), x((k - 1) * 2 * b / 3), rand, 16f, HELL, fett = true, platz = x(2 * b / 3) - x(0.0) - 3 * dp)
        val stufen = if (eigenes) listOf(Triple(0.0, t, "am Netz"), Triple(t, g, "im Feld"), Triple(g, TIEFE, "dahinter")) else listOf(Triple(0.0, t, "kurz"), Triple(t, TIEFE, "lang"))
        for ((von, bis, name) in stufen) {
            val um = y((von + minOf(bis, if (eigenes) TIEFE else g)) / 2)
            text(c, anteil(zaehlt.filter { abs(it.y) >= von && (abs(it.y) < bis || bis == TIEFE) }), links / 2, um, 16f, HELL, fett = true)
            text(c, name, links / 2, um + 14 * sp, 14f, GRAU)
        }
    }

    private companion object {
        const val RAND = 7.2 // m; so weit ist neben der Mitte
        const val TIEFE = 15.5 // und so weit hinter dem Netz zu sehen
        const val LINKS_SP = 50f // Platz für die Zahlen
        const val ZAHL_SP = 18f
        const val NETZ_SP = 4f
    }
}
