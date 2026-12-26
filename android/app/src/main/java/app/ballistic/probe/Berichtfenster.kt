package app.ballistic.probe

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import app.ballistic.probe.Bausteine.FLAECHE
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text

/** Der ganze Bericht zum Lesen; daneben teilen, Messdaten ablegen und neu auswerten. */
internal object Berichtfenster {
    /** Zeile eines Punkts: Nummer, Zeit, Stand, was geschah */
    private val PUNKT = Regex("\\s*(\\d+)\\.\\s+(\\S+)\\s+(.+?)\\s{2,}(\\S.*)")

    fun zeige(ctx: Context, e: Ergebnis, w: Wertung, gehe: (Bereich) -> Unit, neu: () -> Unit): Dialog = with(ctx) {
        val fenster = Bereichsfenster(ctx, Bereich.BERICHT, gehe)
        fun teile(art: String, titel: String, was: Intent.() -> Unit) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(art).apply(was), titel))
        val zeilen = w.bericht().trim()
        val lesen = ScrollView(ctx).apply {
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(14), px(8), px(14), px(16))
                addView(text(22f, HELL, e.name, fett = true))
                // Zusammenhängender Text am Stück, die Punkte als Tabelle
                val absatz = StringBuilder()
                fun schreibe() { if (absatz.isNotBlank()) addView(text(16f, HELL, absatz.toString().trimEnd())); absatz.clear() }
                for (z in zeilen.removePrefix(e.name).trim().lines()) {
                    val m = PUNKT.matchEntire(z)
                    if (m == null) { absatz.append(z).append('\n'); continue }
                    schreibe()
                    val (nr, zeit, stand, was) = m.destructured
                    addView(LinearLayout(ctx).apply {
                        fun spalte(s: String, breit: Int, farbe: Int, fett: Boolean = false) = addView(text(16f, farbe, s, fett).apply { includeFontPadding = false }, LinearLayout.LayoutParams(if (breit > 0) px(breit) else 0, WRAP_CONTENT, if (breit > 0) 0f else 1f))
                        spalte("$nr.", 36, GRAU); spalte(zeit, 62, GRAU); spalte(stand, 88, HELL, fett = true); spalte(was, 0, HELL)
                    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(5) })
                }
                schreibe()
            })
        }
        val tun = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(FLAECHE)
            setPadding(px(10), px(8), px(10), px(8))
            fun taste(s: String, bild: Int, art: Art, tu: () -> Unit) = addView(knopf(s, bild, art, tu).apply { setPadding(px(6), 0, px(6), 0); passendeSchrift() }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF)).apply { topMargin = px(6) })
            addView(text(16f, GRAU, "Teilen"))
            taste("Bericht als Text", R.drawable.sym_teilen, Art.HAUPT) { teile("text/plain", "Bericht teilen") { putExtra(Intent.EXTRA_TEXT, w.bericht()) } }
            if (Ergebnis.hatMessdaten(ctx, e.uri)) {
                taste("Messdaten als Datei", R.drawable.sym_export, Art.FLACH) {
                    runCatching { Ergebnis.messdatenAblegen(ctx, e.uri, e.name, w) }.onSuccess { datei ->
                        Blatt(ctx, "Messdaten gespeichert").apply {
                            hinweis("Die Datei liegt im Ordner „Download/Ballistic“.", HELL, 17f)
                            antwort("Teilen") { teile("application/zip", "Messdaten teilen") { putExtra(Intent.EXTRA_STREAM, datei).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                            antwort("OK", haupt = true)
                        }.show()
                    }.onFailure { Blatt.frage(ctx, "Speichern hat nicht geklappt", it.message ?: it.toString(), "OK", nein = null) }
                }
                addView(ScrollView(ctx).apply { addView(text(15f, GRAU, "Messdaten sind ohne Bilder und helfen bei der Fehlersuche. Sie landen in „Download/Ballistic“.")) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = px(6) })
            } else addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f))
            taste("Neu auswerten", R.drawable.sym_nochmal, Art.LINIE) { fenster.dismiss(); neu() }
        }
        fenster.stelle(lesen to 2f, tun to 1f)
        fenster.show()
        fenster
    }
}
