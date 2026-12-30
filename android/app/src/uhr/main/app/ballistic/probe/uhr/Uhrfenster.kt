package app.ballistic.probe.uhr

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.ballistic.core.Match
import app.ballistic.probe.Art as Knopfart
import app.ballistic.probe.Bausteine
import app.ballistic.probe.Bausteine.FEIN
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.GRUEN
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.symbol
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Bausteine.zeichenknopf
import app.ballistic.probe.R
import app.ballistic.probe.haltAbstand

/** Testseite für die Uhr: Links steht, ob die Verbindung da ist, und der Stand, rechts jede Eingabe, sobald sie ankommt. */
internal class Uhrfenster(ctx: Context, private val dienst: Uhrdienst = Uhrdienst.von(ctx)) : Dialog(ctx, R.style.Schaltpult_Fenster) {
    private val garmin = zeile()
    private val uhr = zeile()
    private val punkte = ctx.text(64f, HELL, "", fett = true).apply { gravity = Gravity.CENTER; includeFontPadding = false }
    private val spiele = ctx.text(24f, HELL, "", fett = true).apply { gravity = Gravity.CENTER }
    private val stand = ctx.text(16f, GRAU, "").apply { gravity = Gravity.CENTER }
    private val hinweis = ctx.text(16f, GELB, "")
    private val liste = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val schalter = ctx.knopf("", art = Knopfart.LINIE) { if (dienst.garmin) dienst.schalteAb() else dienst.verbinde() }
    private val neu = ::zeige

    init {
        fun LinearLayout.breit(v: View, oben: Int = 0) = addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(oben) })
        setContentView(LinearLayout(ctx).apply {
            setBackgroundColor(Bausteine.GRUND)
            haltAbstand()
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(ctx.px(14), ctx.px(4), ctx.px(12), ctx.px(10))
                addView(LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ctx.zeichenknopf("Zurück", R.drawable.sym_zurueck, Knopfart.NACKT) { dismiss() }, LinearLayout.LayoutParams(ctx.px(KNOPF), ctx.px(KNOPF)))
                    addView(ctx.text(24f, HELL, "Garmin-Uhr", fett = true))
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(ScrollView(ctx).apply {
                    isFillViewport = true
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        breit(garmin); breit(uhr, 2); breit(hinweis, 4)
                        addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
                        breit(punkte); breit(spiele); breit(stand, 2)
                        addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
                    })
                }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(LinearLayout(ctx).apply {
                    isBaselineAligned = false
                    addView(schalter, LinearLayout.LayoutParams(0, ctx.px(KNOPF), 1f))
                    addView(ctx.knopf("Bericht teilen", R.drawable.sym_teilen) { teile() }, LinearLayout.LayoutParams(WRAP_CONTENT, ctx.px(KNOPF)).apply { marginStart = ctx.px(6) })
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(6) })
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(View(ctx).apply { setBackgroundColor(FEIN) }, LinearLayout.LayoutParams(maxOf(1, ctx.px(1)), MATCH_PARENT))
            addView(ScrollView(ctx).apply { addView(liste) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.1f))
        })
        setOnShowListener {
            if (!dienst.garmin) dienst.verbinde()
            // Das Kamerabild kommt als Benachrichtigung auf die Uhr
            if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                (ctx as? Activity)?.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        setOnDismissListener { dienst.geaendert -= neu }
        dienst.geaendert += neu
        zeige()
    }

    private fun zeile() = context.text(18f, HELL, "").apply { compoundDrawablePadding = context.px(8) }
    private fun TextView.ampel(s: String, gut: Boolean) { text = s; setCompoundDrawables(context.symbol(R.drawable.punkt, if (gut) GRUEN else GELB, 12), null, null, null) }

    private fun zeige() {
        garmin.ampel(if (dienst.garmin) "Garmin Connect ist bereit" else if (dienst.an) "Garmin Connect antwortet noch nicht" else "Nicht verbunden", dienst.garmin)
        val da = dienst.uhren.filterValues { it }.keys
        uhr.ampel(when {
            da.isNotEmpty() -> "${da.joinToString()} ist verbunden"
            dienst.uhren.isNotEmpty() -> "${dienst.uhren.keys.joinToString()} ist nicht in Reichweite"
            else -> "Noch keine Uhr gefunden"
        }, da.isNotEmpty())
        val h = dienst.post.heft
        val alt = h?.eingaben?.lastOrNull()?.takeIf { dienst.nachrichten > 0 && dienst.nachgeholt(it) }
        hinweis.text = dienst.fehler ?: when {
            alt != null -> "Nachgeholt: Das ist der Stand von ${Uhrdienst.zeit("HH:mm", 1000 * alt.zeit)} Uhr."
            dienst.an && da.isNotEmpty() && dienst.nachrichten == 0 -> "Öffne jetzt „Ballistic Versuch“ auf der Uhr und drücke ein paar Punkte."
            else -> ""
        }
        hinweis.visibility = if (hinweis.text.isEmpty()) View.GONE else View.VISIBLE
        schalter.text = if (dienst.garmin) "Trennen" else if (dienst.an) "Neu verbinden" else "Verbinden"

        val e = h?.let { Uhrpost.match(it.eingaben) }.orEmpty()
        val staende = Uhrpost.staende(e)
        val m = staende.lastOrNull()
        punkte.text = when { m == null -> "–"; m.isOver -> if (m.winner == 0) "Gewonnen" else "Verloren"; else -> m.punkte.replace(":", " : ") }
        spiele.text = when { m == null -> ""; m.isOver -> m.saetze; else -> "${m.currentGames.p1} : ${m.currentGames.p2}" }
        stand.text = if (h == null) "Hier steht der Stand, sobald etwas ankommt." else unter(h, m)

        liste.removeAllViews()
        liste.addView(context.text(16f, GRAU, if (e.isEmpty()) LEER else "Eingaben, neueste oben").apply { setPadding(context.px(14), context.px(12), context.px(10), context.px(4)) })
        for (i in e.indices.reversed().take(ZEILEN)) liste.addView(eingabe(e[i], staende[i]))
    }

    private fun unter(h: Uhrpost.Heft, m: Match?) = listOfNotNull(
        m?.takeIf { !it.isOver }?.let { "links du, rechts der Gegner" + if (it.sets.isEmpty()) "" else " · ${it.saetze}" },
        "${h.eingaben.size} Eingaben" + if (h.fehlen > 0) ", ${h.fehlen} fehlen" else ", keine fehlt",
    ).joinToString("\n")

    private fun eingabe(e: Eingabe, m: Match?) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.px(14), context.px(5), context.px(12), context.px(5))
        addView(context.text(16f, GRAU, Uhrdienst.zeit("HH:mm:ss", 1000 * e.zeit)).apply { maxLines = 1 }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = context.px(10) })
        addView(context.text(18f, HELL, Art.von(e.art)?.text ?: "Unbekannt (${e.art})"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(context.text(18f, HELL, m?.kurz ?: "–", fett = true).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(context.text(14f, GRAU, dienst.dauer(e)).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = context.px(8) })
    }

    private fun teile() = context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Ballistic Garmin-Uhr").putExtra(Intent.EXTRA_TEXT, dienst.bericht().takeLast(100_000)), "Bericht teilen"))

    private companion object {
        const val ZEILEN = 60
        const val LEER = "Noch keine Eingaben.\n\nDie Verbindung bleibt, auch wenn du dieses Fenster schließt oder aufnimmst. Beim nächsten Start der App kommt sie von selbst wieder, bis du „Trennen“ tippst.\n\nHat die Uhr gerade keine Verbindung, zählt sie allein weiter und schickt alles nach."
    }
}
