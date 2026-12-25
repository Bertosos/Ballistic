package app.ballistic.probe

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Farben und kleine Bauteile der Fenster für Statistik und Export. */
internal object Bausteine {
    val GRUND = Color.rgb(12, 24, 42)
    val GRAU = Color.rgb(150, 162, 178)
    val HELL = Color.rgb(215, 220, 228)
    val GELB = Color.rgb(255, 200, 60)

    fun Context.px(x: Int) = Math.round(x * resources.displayMetrics.density)

    fun Context.text(groesse: Float, farbe: Int, s: CharSequence, fett: Boolean = false) = TextView(this).apply {
        textSize = groesse
        setTextColor(farbe)
        text = s
        if (fett) typeface = Typeface.DEFAULT_BOLD
    }

    fun Context.knopf(s: String, tu: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        textSize = 14f
        minWidth = 0; minimumWidth = 0
        setPadding(px(10), 0, px(10), 0)
        setOnClickListener { tu() }
    }

    /** Schalter mit Rand; blau gefüllt, wenn er gilt ([isSelected]). */
    fun Context.schalter(s: String, tu: (Button) -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP)
        setPadding(px(4), 0, px(4), 0)
        stateListAnimator = null
        setTextColor(Color.WHITE)
        setOnClickListener { tu(this) }
        faerbe(false)
    }

    fun Button.faerbe(an: Boolean) {
        isSelected = an
        background = GradientDrawable().apply {
            cornerRadius = 6 * resources.displayMetrics.density
            setColor(if (an) Anzeigetafel.BLAU else Color.TRANSPARENT)
            setStroke(context.px(1), if (an) Anzeigetafel.BLAU else Anzeigetafel.STRICH)
        }
    }

    /** Reihe von Schaltern, von denen genau einer gilt. */
    fun Context.auswahl(namen: List<String>, an: Int = 0, gewaehlt: (Int) -> Unit) = LinearLayout(this).apply {
        isBaselineAligned = false
        val alle = ArrayList<Button>()
        for ((i, s) in namen.withIndex()) alle += schalter(s) { alle.forEachIndexed { k, b -> b.faerbe(k == i) }; gewaehlt(i) }
        // Breiter, wo mehr Text steht
        alle.forEach { addView(it, LinearLayout.LayoutParams(0, px(36), it.text.length + 4f).apply { marginEnd = px(4) }) }
        alle.getOrNull(an)?.faerbe(true)
    }

    /** Überschrift und darunter eine Reihe von Knöpfen. */
    fun Context.karte(titel: String, inhalt: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(6), px(5), px(6), px(2))
        addView(text(13f, HELL, titel, fett = true).apply { setPadding(0, 0, 0, px(5)) })
        addView(inhalt, LinearLayout.LayoutParams(MATCH_PARENT, px(36)))
    }

    fun LinearLayout.nebeneinander(gewicht: Float) = LinearLayout.LayoutParams(0, WRAP_CONTENT, gewicht)
}
