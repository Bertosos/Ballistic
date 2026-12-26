package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.HOCH
import app.ballistic.probe.Bausteine.TIEF
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text

/** Text auf Ziffernplatten: jede Ziffer auf ihrer eigenen oder alles auf einer. Er wird so groß, wie der Platz reicht. */
@SuppressLint("ViewConstructor")
internal class Platten(ctx: Context, private val farbe: Int = HELL, private val einzeln: Boolean = false) : View(ctx) {
    var text = ""
        set(s) { if (field != s) { field = s; contentDescription = s; invalidate() } }

    private val flaeche = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rand = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.rgb(58, 87, 72); strokeWidth = ctx.px(1.5f).toFloat() }
    private val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Schrift.fett(ctx); fontFeatureSettings = Bausteine.ZIFFERN }

    override fun onDraw(c: Canvas) {
        val teile = if (einzeln) text.map { "$it" } else listOf(text)
        fun anteil(s: String) = if (s == ":") 0.35f else 1f
        val summe = teile.map(::anteil).sum()
        val h = height.toFloat()
        val b = if (einzeln) minOf(width / summe, 0.62f * h) else width.toFloat()
        val luft = 0.03f * h
        var x = (width - b * summe) / 2
        for (s in teile) {
            val breit = b * anteil(s)
            if (s != ":") {
                val e = 0.04f * h
                flaeche.color = TIEF
                c.drawRoundRect(x + luft, luft, x + breit - luft, h - luft, e, e, flaeche)
                c.drawRoundRect(x + luft, luft, x + breit - luft, h - luft, e, e, rand)
                flaeche.color = Color.rgb(109, 146, 128)
                c.drawCircle(x + breit / 2, 0.11f * h, 0.028f * h, flaeche)
            }
            schrift.color = farbe
            schrift.textSize = 0.78f * h
            val w = schrift.measureText(s)
            val platz = if (s == ":") breit else 0.86f * breit
            if (w > platz) schrift.textSize *= platz / w
            c.drawText(s, x + (breit - schrift.measureText(s)) / 2, 0.54f * h + 0.355f * schrift.textSize, schrift)
            x += breit
        }
    }
}

/** Gelber Balken von 0 bis 100. */
internal class Prozentbalken(ctx: Context) : View(ctx) {
    var prozent = 0
        set(p) { field = p.coerceIn(0, 100); contentDescription = "$field %"; invalidate() }
    private val farbe = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val r = height / 2f
        farbe.color = HOCH
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, farbe)
        farbe.color = GELB
        if (prozent > 0) c.drawRoundRect(0f, 0f, maxOf(2 * r, width * prozent / 100f), height.toFloat(), r, r, farbe)
    }
}

/** Füllt den Bildschirm, solange gerechnet wird: Prozentzahl auf einer Platte, was gerade geschieht, darunter der Balken. */
@SuppressLint("ViewConstructor")
internal class Fortschritt(ctx: Context, titel: String, hinweis: String = "", knopf: Knopf? = null) : LinearLayout(ctx) {
    private val zahl = Platten(ctx, GELB).apply { visibility = View.GONE }
    private val balken = Prozentbalken(ctx).apply { visibility = View.INVISIBLE }
    private val text: TextView = ctx.text(18f, HELL, "")

    init {
        orientation = VERTICAL
        setPadding(ctx.px(24), ctx.px(18), ctx.px(24), ctx.px(16))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(zahl, LayoutParams(ctx.px(178), ctx.px(98)).apply { marginEnd = ctx.px(20) })
            addView(LinearLayout(ctx).apply {
                orientation = VERTICAL
                addView(ctx.text(25f, HELL, titel, fett = true))
                addView(text)
            }, LayoutParams(0, WRAP_CONTENT, 1f))
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(balken, LayoutParams(MATCH_PARENT, ctx.px(11)).apply { topMargin = ctx.px(16) })
        addView(View(ctx), LayoutParams(0, 0, 1f))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.BOTTOM
            isBaselineAligned = false
            addView(ctx.text(16f, GRAU, hinweis), LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = ctx.px(20) })
            if (knopf != null) addView(knopf, LayoutParams(WRAP_CONTENT, ctx.px(Bausteine.KNOPF)))
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** prozent: null, wenn niemand weiß, wie lange es noch dauert. */
    fun zeige(s: String, prozent: Int?) {
        text.text = s
        zahl.visibility = if (prozent == null) View.GONE else View.VISIBLE
        balken.visibility = if (prozent == null) View.INVISIBLE else View.VISIBLE
        if (prozent != null) { zahl.text = "$prozent %"; balken.prozent = prozent }
    }
}
