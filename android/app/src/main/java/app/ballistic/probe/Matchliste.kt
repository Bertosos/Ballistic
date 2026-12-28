package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import app.ballistic.kern.Kurzplan
import app.ballistic.kern.Kurzszene
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text

/**
 * Die Szenen der Match-Highlights, Satz für Satz: Der Haken nimmt eine heraus oder dazu, Antippen spielt nur sie, die Uhr zeigt ihren letzten
 * Schlag danach in Zeitlupe. spiele, dabei, langsam: mit der Nummer in der Punkteliste, null: alles. statistik: Die Tafel zu diesem Satz (ab 0) ansehen oder, null, die zum ganzen Match.
 */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Matchliste(
    ctx: Context, private val w: Wertung, private val spiele: (Int?) -> Unit, private val dabei: (Int, Boolean) -> Unit, private val langsam: (Int, Boolean) -> Unit, private val statistik: (Int?) -> Unit,
) : LinearLayout(ctx) {
    private val alle = ctx.knopf("Alles", R.drawable.sym_start, Art.LINIE) { spiele(null) }.apply { contentDescription = "Alle Match-Highlights abspielen"; setPadding(ctx.px(4), 0, ctx.px(4), 0); passendeSchrift() }
    private val liste = LinearLayout(ctx).apply { orientation = VERTICAL }
    private var gebaut: List<List<Any>> = emptyList()
    private val zeilen = HashMap<Int, Szenenzeile>()
    private val tafeln = HashMap<Int?, Knopf>()

    init {
        orientation = VERTICAL
        setPadding(ctx.px(6), ctx.px(5), ctx.px(6), ctx.px(2))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(16f, HELL, "Satz für Satz: Antippen spielt die Szene. Haken: dabei, Uhr: Zeitlupe danach"), LayoutParams(0, WRAP_CONTENT, 1f))
            addView(alle, LayoutParams(ctx.px(100), ctx.px(KNOPF_ENG)))
        })
        addView(liste, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun name(s: Kurzszene) = "Punkt ${s.zeile + 1}"

    private fun baue(szenen: List<Kurzszene>) {
        val saetze = w.saetze
        val jetzt = szenen.map { listOf(it.zeile, saetze[it.zeile]) }
        if (jetzt == gebaut) return
        gebaut = jetzt
        liste.removeAllViews(); zeilen.clear(); tafeln.clear()
        val mehrere = saetze.last() > 0
        fun tafel(satz: Int?) = context.knopf(satz?.let { "Statistik ${it + 1}. Satz" } ?: if (mehrere) "Statistik ganzes Match" else "Statistik am Ende", R.drawable.sym_statistik, Art.LINIE) { statistik(satz) }.also {
            tafeln[satz] = it
            liste.addView(it, LayoutParams(MATCH_PARENT, context.px(KNOPF_ENG)).apply { topMargin = context.px(4) })
        }
        for ((satz, darin) in szenen.groupBy { saetze[it.zeile] }) {
            if (mehrere) liste.addView(context.text(17f, HELL, "${satz + 1}. Satz" + w.satzstaende.getOrNull(satz)?.let { s -> " · " + w.reihe.joinToString(":") { "${s[it]}" } }.orEmpty(), fett = true), LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.px(8) })
            for (s in darin) zeilen[s.zeile] = Szenenzeile(context, name(s), { spiele(s.zeile) }, { dabei(s.zeile, it) }, { langsam(s.zeile, it) }).also { liste.addView(it, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = context.px(3) }) }
            if (mehrere) tafel(satz)
        }
        if (szenen.isNotEmpty()) tafel(null)
    }

    /** einzeln: Nur diese Szene zeigt die Vorschau. angesehen: diese Tafel, -1: die zum ganzen Match, null: keine. */
    fun zeige(plan: Kurzplan, einzeln: Int?, angesehen: Int?) {
        baue(plan.auswahl.map { it.szene })
        for ((s, an, langsam) in plan.auswahl) zeilen.getValue(s.zeile).zeige(
            (listOf(s.titel) + s.weitere).joinToString(" + "),
            (s.ausgang + listOfNotNull(name(s), Exportfenster.uhr(s.dauer), w.zeilen[s.zeile].schlaege?.takeIf { it > 1 }?.let { "$it Schläge" }, w.spieleVor(s.zeile)?.let { "bei $it" })).joinToString(" · "), // Der Ausgang zuerst: Hinten wäre er oft abgeschnitten
            an, if (s.lupe == null) null else langsam, s.zeile == einzeln,
        )
        for ((satz, k) in tafeln) {
            k.visibility = if (plan.tafeln.any { it.satz == satz }) VISIBLE else GONE
            k.isSelected = angesehen == (satz ?: -1)
        }
        alle.isEnabled = plan.teile.isNotEmpty()
        alle.isSelected = einzeln == null && angesehen == null
    }
}
