package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max

/** Die Schrift der App (Barlow Condensed, siehe assets/LIZENZ_SCHRIFT.txt). Sie ist schmal: So passen große Buchstaben auf kleine Knöpfe. */
internal object Schrift {
    fun normal(ctx: Context): Typeface = ctx.resources.getFont(R.font.barlow_condensed_500)
    fun mittel(ctx: Context): Typeface = ctx.resources.getFont(R.font.barlow_condensed_600)
    fun fett(ctx: Context): Typeface = ctx.resources.getFont(R.font.barlow_condensed_700)
}

/** Farben, Maße und Bauteile aller Fenster an einer Stelle. Die Farben stehen für das Thema auch in res/values/thema.xml. */
internal object Bausteine {
    /** Hintergrund, von hinten nach vorn */
    val TIEF = Color.rgb(5, 11, 8)
    val GRUND = Color.rgb(11, 22, 17)
    val FLAECHE = Color.rgb(20, 36, 28)
    val HOCH = Color.rgb(32, 55, 43)

    /** Linien: um Knöpfe, zwischen Bereichen */
    val RAND = Color.rgb(91, 125, 107)
    val FEIN = Color.rgb(43, 70, 55)

    /** Schrift: Kreide, Nebensachen */
    val HELL = Color.rgb(246, 244, 234)
    val GRAU = Color.rgb(185, 204, 191)

    /** Was gilt oder als Nächstes dran ist, und die Schrift darauf */
    val GELB = Color.rgb(255, 203, 61)
    val AUF_GELB = Color.rgb(26, 21, 3)

    val GRUEN = Color.rgb(107, 224, 142)
    /** hinter weißer Schrift */
    val ROT = Color.rgb(188, 42, 36)
    val HELLROT = Color.rgb(255, 90, 77)

    /** Höhe eines Knopfs [dp]; darunter wird das Treffen mit dem Finger schwer. */
    const val KNOPF = 48
    /** So viel muss es mindestens sein, wo es eng ist. */
    const val KNOPF_ENG = 44

    fun Context.px(x: Int) = Math.round(x * resources.displayMetrics.density)
    fun Context.px(x: Float) = Math.round(x * resources.displayMetrics.density)

    fun Context.text(groesse: Float, farbe: Int, s: CharSequence, fett: Boolean = false) = TextView(this).apply {
        textSize = groesse
        setTextColor(farbe)
        text = s
        typeface = if (fett) Schrift.fett(context) else Schrift.normal(context)
        fontFeatureSettings = ZIFFERN
    }

    /** Alle Ziffern gleich breit: Uhr und Spielstand zappeln nicht. */
    const val ZIFFERN = "tnum"

    fun Context.symbol(bild: Int, farbe: Int, dp: Int = 22): Drawable = getDrawable(bild)!!.mutate().apply { setTint(farbe); px(dp).let { setBounds(0, 0, it, it) } }

    /** Fläche mit runden Ecken und Rand [dp]. */
    fun Context.flaeche(farbe: Int, rand: Int = 0, dick: Float = 1.5f, ecke: Float = 5f) = GradientDrawable().apply {
        cornerRadius = ecke * resources.displayMetrics.density
        setColor(farbe)
        if (rand != 0) setStroke(max(1, px(dick)), rand)
    }

    fun Context.knopf(s: String, bild: Int = 0, art: Art = Art.FLACH, tu: () -> Unit) = Knopf(this).apply {
        text = s
        this.bild = bild
        this.art = art
        setPadding(px(11), 0, px(11), 0)
        minimumHeight = px(KNOPF); minHeight = px(KNOPF)
        setOnClickListener { tu() }
    }

    /** Nur ein Zeichen: Vorlesen und langes Drücken nennen den Namen. */
    fun Context.zeichenknopf(name: String, bild: Int, art: Art = Art.FLACH, gross: Int = 24, tu: () -> Unit) = knopf("", bild, art, tu).apply {
        bildgroesse = gross
        setPadding(0, 0, 0, 0)
        minimumWidth = px(KNOPF); minWidth = px(KNOPF)
        contentDescription = name
        tooltipText = name
    }

    /** Knopf mit Rand, gelb gefüllt, wenn er gilt ([View.isSelected]). Sein Text wird kleiner statt abgeschnitten. */
    fun Context.schalter(s: String, tu: (Button) -> Unit) = Knopf(this).apply {
        text = s
        art = Art.LINIE
        passendeSchrift()
        setPadding(px(3), 0, px(3), 0)
        setOnClickListener { tu(this) }
    }

    fun Button.faerbe(an: Boolean) { isSelected = an }

    /**
     * Eine Reihe von Schaltern in einem gemeinsamen Rahmen. Breiter ist, wo mehr Text steht. Die Schalter selbst sind die einzigen
     * Kinder der Reihe.
     */
    private fun Context.reihe(namen: List<String>, tippe: (Int) -> Unit) = LinearLayout(this).apply {
        isBaselineAligned = false
        background = flaeche(Color.TRANSPARENT, RAND)
        clipToOutline = true
        val rand = px(1.5f)
        setPadding(rand, rand, rand, rand)
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
        dividerDrawable = GradientDrawable().apply { setColor(FEIN); setSize(max(1, px(1)), 0) }
        for ((i, s) in namen.withIndex()) addView(schalter(s) { tippe(i) }.apply { art = Art.IN_REIHE }, LinearLayout.LayoutParams(0, MATCH_PARENT, s.length + 4f))
        minimumHeight = px(KNOPF_ENG)
    }

    /** Reihe von Schaltern, von denen genau einer gilt. */
    fun Context.auswahl(namen: List<String>, an: Int = 0, gewaehlt: (Int) -> Unit): LinearLayout {
        lateinit var r: LinearLayout
        r = reihe(namen) { i -> for (k in 0 until r.childCount) (r.getChildAt(k) as Button).faerbe(k == i); gewaehlt(i) }
        (r.getChildAt(an) as? Button)?.faerbe(true)
        return r
    }

    /** Reihe von Schaltern, von denen beliebig viele gelten. */
    fun Context.mehrfach(namen: List<String>, an: (Int) -> Boolean, geschaltet: (Int, Boolean) -> Unit): LinearLayout {
        lateinit var r: LinearLayout
        r = reihe(namen) { i -> (r.getChildAt(i) as Button).let { it.faerbe(!it.isSelected); geschaltet(i, it.isSelected) } }
        for (i in namen.indices) (r.getChildAt(i) as Button).faerbe(an(i))
        return r
    }

    /** Überschrift und darunter eine Reihe von Knöpfen. */
    fun Context.karte(titel: String, inhalt: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(6), px(5), px(6), px(2))
        addView(text(15f, GRAU, titel).apply { typeface = Schrift.mittel(context); setPadding(px(1), 0, 0, px(3)) })
        addView(inhalt, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF_ENG)))
    }

    /** Zeile zum Abhaken. */
    fun Context.haken(s: String, an: Boolean, tu: (Boolean) -> Unit = {}) = CheckBox(this).apply {
        text = s
        textSize = 17f
        typeface = Schrift.mittel(context)
        setTextColor(HELL)
        buttonDrawable = getDrawable(R.drawable.kasten)
        setPadding(px(11), px(4), 0, px(4))
        minimumHeight = px(KNOPF); minHeight = px(KNOPF)
        isChecked = an
        setOnCheckedChangeListener { _, b -> tu(b) }
    }

    fun LinearLayout.nebeneinander(gewicht: Float) = LinearLayout.LayoutParams(0, WRAP_CONTENT, gewicht)
}

/** Zahl mit − und + daneben. name: Wessen Zahl es ist, zum Vorlesen. */
@SuppressLint("ViewConstructor")
internal class Zaehler(ctx: Context, name: String, wert: Int, hoechstens: Int, geaendert: (Int) -> Unit) : LinearLayout(ctx) {
    init {
        var n = wert
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        with(Bausteine) {
            val zahl = ctx.text(22f, HELL, "$n", fett = true).apply { gravity = Gravity.CENTER; contentDescription = "$name Spiele $n" }
            fun setze(neu: Int) { n = neu.coerceIn(0, hoechstens); zahl.text = "$n"; zahl.contentDescription = "$name Spiele $n"; geaendert(n) }
            addView(ctx.zeichenknopf("$name ein Spiel weniger", R.drawable.sym_minus) { setze(n - 1) }, LayoutParams(ctx.px(KNOPF_ENG), ctx.px(KNOPF_ENG)))
            addView(zahl, LayoutParams(ctx.px(34), WRAP_CONTENT))
            addView(ctx.zeichenknopf("$name ein Spiel mehr", R.drawable.sym_plus) { setze(n + 1) }, LayoutParams(ctx.px(KNOPF_ENG), ctx.px(KNOPF_ENG)))
        }
    }
}

/** Wie ein [Knopf] aussieht, solange er nicht gilt. */
internal enum class Art { /** eigene Fläche */ FLACH, /** nur ein Rand */ LINIE, /** das, was meist als Nächstes kommt */ HAUPT, /** gelber Rand: Hier gibt es gerade etwas */ RUFT, /** Rand aus Kreide: von der App erkannt */ ERKANNT, /** beendet, was gerade läuft */ STOPP, /** in einer gemeinsamen Reihe */ IN_REIHE, /** ohne alles */ NACKT, /** Bereich am linken Rand: gewählt heller mit gelber Kante */ LEISTE }

/**
 * Knopf mit Zeichen und Text, beides zusammen in der Mitte. Gilt er ([isSelected]), ist er gelb. Der Text ist immer genau das, was auf dem
 * Knopf steht; Zeichen kommen nie in den Text.
 */
@SuppressLint("AppCompatCustomView")
internal class Knopf(ctx: Context) : Button(ctx, null, 0, 0) {
    var art = Art.FLACH
        set(a) { field = a; faerbe() }

    /** Bild aus res/drawable, 0: keines */
    var bild = 0
        set(b) { if (field != b) { field = b; setzeBild() } }
    var bildgroesse = 20 // dp
        set(g) { if (field != g) { field = g; setzeBild() } }

    /** Zeichen über dem Text statt daneben */
    var untereinander = false
        set(u) { field = u; gravity = if (u) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER_VERTICAL or Gravity.LEFT; setzeBild() }

    /** Zeichen und Text am linken Rand statt in der Mitte */
    var linksbuendig = false

    /** Für lange Texte ohne Zeichen: zwei Zeilen, beide mittig */
    private var zweizeilig = false
    fun zweizeilig() = apply { zweizeilig = true; maxLines = 2; gravity = Gravity.CENTER }

    /** Farbe des Zeichens, solange der Knopf nicht gilt; null: wie der Text */
    var bildfarbe: Int? = null
        set(f) { if (field != f) { field = f; setzeBild() } }

    init {
        isAllCaps = false
        isClickable = true; isFocusable = true
        includeFontPadding = false
        maxLines = 1
        textSize = GROESSE
        typeface = Schrift.mittel(ctx)
        fontFeatureSettings = Bausteine.ZIFFERN
        gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
        compoundDrawablePadding = (6 * dp).toInt()
        faerbe()
    }

    private val dp get() = resources.displayMetrics.density

    /** Der Text wird so weit kleiner, dass er hineinpasst. Nur für Knöpfe mit fester Breite. */
    fun passendeSchrift(hoechstens: Float = GROESSE, mindestens: Float = 9f) = apply {
        setAutoSizeTextTypeUniformWithConfiguration(mindestens.toInt(), hoechstens.toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
    }

    override fun setSelected(an: Boolean) {
        if (isSelected == an) return
        super.setSelected(an)
        faerbe()
    }

    override fun setEnabled(an: Boolean) {
        super.setEnabled(an)
        alpha = if (an) 1f else 0.4f
    }

    private fun faerbe() = with(Bausteine) {
        if (art == Art.LEISTE) {
            setTextColor(if (isSelected) HELL else GRAU)
            val form = if (!isSelected) context.flaeche(Color.TRANSPARENT, ecke = 0f)
            else LayerDrawable(arrayOf(ColorDrawable(GELB), ColorDrawable(HOCH))).apply { setLayerInset(1, context.px(5), 0, 0, 0) }
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), form, ColorDrawable(Color.WHITE))
            return@with setzeBild()
        }
        val voll = isSelected || art == Art.HAUPT
        setTextColor(if (voll) AUF_GELB else if (art == Art.RUFT) GELB else HELL)
        val grund = if (voll) GELB else when (art) { Art.FLACH -> HOCH; Art.STOPP -> ROT; else -> Color.TRANSPARENT }
        val rand = if (voll) 0 else when (art) { Art.LINIE -> RAND; Art.RUFT -> GELB; Art.ERKANNT -> HELL; else -> 0 }
        val ecke = if (art == Art.IN_REIHE) 0f else 5f
        val form = context.flaeche(grund, rand, if (art == Art.ERKANNT) 2f else 1.5f, ecke)
        background = RippleDrawable(ColorStateList.valueOf(if (voll) 0x40000000 else 0x40FFFFFF), form, context.flaeche(Color.WHITE, ecke = ecke))
        setzeBild()
    }

    private fun setzeBild() {
        val d = if (bild == 0) null else with(Bausteine) { context.symbol(bild, if (art == Art.LEISTE && isSelected) GELB else bildfarbe?.takeIf { !isSelected && art != Art.HAUPT } ?: currentTextColor, bildgroesse) }
        if (untereinander) setCompoundDrawables(null, d, null, null) else setCompoundDrawables(d, null, null, null)
    }

    /** Zeichen und Text stehen zusammen in der Mitte; von selbst klebte das Zeichen am Rand. */
    override fun onDraw(c: Canvas) {
        val l = layout
        val zeilen = l?.lineCount ?: 0
        val breit = if (zeilen == 0) 0f else (0 until zeilen).maxOf { l!!.getLineWidth(it) }
        val b = if (bild == 0) 0 else (bildgroesse * dp).toInt()
        val luft = if (bild == 0 || text.isEmpty()) 0 else compoundDrawablePadding
        c.save()
        if (untereinander) c.translate(0f, max(0f, (height - paddingTop - paddingBottom - b - luft - (l?.height ?: 0)) / 2f))
        else if (!linksbuendig && !zweizeilig) c.translate(max(0f, (width - paddingLeft - paddingRight - b - luft - breit) / 2f), 0f)
        super.onDraw(c)
        c.restore()
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    private companion object { const val GROESSE = 17f }
}
