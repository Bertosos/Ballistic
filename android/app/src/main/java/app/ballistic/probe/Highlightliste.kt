package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.faerbe
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.schalter
import app.ballistic.probe.Bausteine.text

/**
 * Die Highlights im Speichern-Fenster: Antippen zeigt nur diesen Ballwechsel in der Vorschau, der Stern nimmt ihn heraus. Er bleibt
 * dann in der Liste stehen und kann wieder dazu. punkte: Nummern der Punkte. spiele: diesen Punkt, null: alle hintereinander.
 */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Highlightliste(ctx: Context, private val w: Wertung, private val punkte: List<Int>, private val spiele: (Int?) -> Unit, private val stern: (Int) -> Unit) : LinearLayout(ctx) {
    private class Zeile(val feld: View, val titel: TextView, val stern: Button)

    /** Welcher Punkt gerade in der Vorschau zu sehen ist. */
    var laeuft = -1
        set(i) { field = i; faerbe() }

    private val alle = ctx.schalter("") { spiele(null) }
    private val zeilen: Map<Int, Zeile>

    init {
        orientation = VERTICAL
        setPadding(ctx.px(6), ctx.px(5), ctx.px(10), ctx.px(2))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(13f, HELL, "Antippen spielt den Ballwechsel, ★ nimmt ihn heraus", fett = true), LayoutParams(0, WRAP_CONTENT, 1f))
            if (punkte.size > 1) addView(alle, LayoutParams(ctx.px(112), ctx.px(36)))
        })
        zeilen = punkte.associateWith { i ->
            val titel = ctx.text(13f, HELL, "", fett = true)
            val knopf = ctx.schalter("") { stern(i) }
            val feld = LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.px(8), ctx.px(3), ctx.px(3), ctx.px(3))
                contentDescription = "Highlight Punkt ${i + 1}"
                setOnClickListener { spiele(i) }
                addView(LinearLayout(ctx).apply {
                    orientation = VERTICAL
                    addView(titel)
                    addView(ctx.text(12f, GRAU, worte(i)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                }, LayoutParams(0, WRAP_CONTENT, 1f))
                addView(knopf, LayoutParams(ctx.px(40), ctx.px(36)))
            }
            addView(feld, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(3) })
            Zeile(feld, titel, knopf)
        }
        faerbe()
    }

    private fun worte(i: Int): String {
        val z = w.zeilen[i]
        val g = z.gewertet
        return z.stand { w.wer(z, it) } + if (g == null || !g.bekannt) "" else " · Punkt ${w.wer(z, g.gewinner)}: ${w.grund(z)}"
    }

    /** einzeln: Nur diesen Punkt zeigt die Vorschau. mitFilm: Punkte, zu denen eine Animation dazukommt. */
    fun zeige(einzeln: Int?, mitFilm: Set<Int>) {
        for ((i, z) in zeilen) {
            val an = w.zeilen[i].favorit
            z.titel.text = "Punkt ${i + 1} · ${Ergebnis.uhr(w.zeilen[i].punkt.t).substringBefore(',')}" + if (i in mitFilm) " · mit Animation" else ""
            z.titel.alpha = if (an) 1f else 0.5f
            z.stern.text = if (an) "★" else "☆"
            z.stern.setTextColor(if (an) GELB else Color.WHITE)
            z.stern.contentDescription = if (an) "Punkt ${i + 1}: kein Highlight mehr" else "Punkt ${i + 1}: wieder als Highlight"
        }
        val n = w.favoriten.size
        alle.text = "▶ Alle $n"
        alle.isEnabled = n > 0
        alle.alpha = if (n > 0) 1f else 0.4f
        alle.faerbe(einzeln == null)
    }

    private fun faerbe() {
        for ((i, z) in zeilen) z.feld.background = GradientDrawable().apply {
            cornerRadius = 6 * resources.displayMetrics.density
            setColor(if (i == laeuft) Color.rgb(28, 46, 72) else Color.TRANSPARENT)
            setStroke(context.px(1), if (i == laeuft) Anzeigetafel.BLAU else Anzeigetafel.STRICH)
        }
    }
}
