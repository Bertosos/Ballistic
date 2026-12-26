package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.FEIN
import app.ballistic.probe.Bausteine.FLAECHE
import app.ballistic.probe.Bausteine.HOCH
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.flaeche
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.zeichenknopf
import app.ballistic.probe.Bausteine.text

/**
 * Die Highlights im Speichern-Fenster: Antippen zeigt nur diesen Ballwechsel in der Vorschau, der Stern nimmt ihn heraus. Er bleibt
 * dann in der Liste stehen und kann wieder dazu. punkte: Nummern der Punkte. spiele: diesen Punkt, null: alle hintereinander.
 */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Highlightliste(ctx: Context, private val w: Wertung, private val punkte: List<Int>, private val spiele: (Int?) -> Unit, private val stern: (Int) -> Unit) : LinearLayout(ctx) {
    private class Zeile(val feld: View, val titel: TextView, val stern: Knopf)

    /** Welcher Punkt gerade in der Vorschau zu sehen ist. */
    var laeuft = -1
        set(i) { field = i; faerbe() }

    private val alle = ctx.knopf("", R.drawable.sym_start, Art.LINIE) { spiele(null) }.apply { contentDescription = "Alle Highlights abspielen"; setPadding(ctx.px(4), 0, ctx.px(4), 0); passendeSchrift() }
    private val zeilen: Map<Int, Zeile>

    init {
        orientation = VERTICAL
        setPadding(ctx.px(6), ctx.px(5), ctx.px(6), ctx.px(2))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(16f, HELL, "Antippen spielt den Ballwechsel, der Stern nimmt ihn heraus"), LayoutParams(0, WRAP_CONTENT, 1f))
            if (punkte.size > 1) addView(alle, LayoutParams(ctx.px(100), ctx.px(KNOPF_ENG)))
        })
        zeilen = punkte.associateWith { i ->
            val titel = ctx.text(17f, HELL, "", fett = true).apply { includeFontPadding = false }
            val knopf = ctx.zeichenknopf("Highlight", R.drawable.sym_sternvoll, Art.NACKT) { stern(i) }
            val feld = LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.px(10), ctx.px(2), ctx.px(2), ctx.px(2))
                contentDescription = "Highlight Punkt ${i + 1}"
                setOnClickListener { spiele(i) }
                addView(LinearLayout(ctx).apply {
                    orientation = VERTICAL
                    addView(titel)
                    addView(ctx.text(15f, GRAU, worte(i)).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                }, LayoutParams(0, WRAP_CONTENT, 1f))
                addView(knopf, LayoutParams(ctx.px(KNOPF), ctx.px(KNOPF)))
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
            z.stern.bild = if (an) R.drawable.sym_sternvoll else R.drawable.sym_stern
            z.stern.bildfarbe = if (an) GELB else HELL
            z.stern.contentDescription = if (an) "Punkt ${i + 1}: kein Highlight mehr" else "Punkt ${i + 1}: wieder als Highlight"
        }
        val n = w.favoriten.size
        alle.text = "Alle $n"
        alle.isEnabled = n > 0
        alle.isSelected = einzeln == null
    }

    private fun faerbe() {
        for ((i, z) in zeilen) z.feld.background = context.flaeche(if (i == laeuft) HOCH else FLAECHE, if (i == laeuft) GELB else FEIN, 2f)
    }
}
