package app.ballistic.probe.uhr

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Angabe
import app.ballistic.kern.Seite
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRUEN
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Blatt
import app.ballistic.probe.Spielvideo
import app.ballistic.probe.Wertung

/** Punkte der Uhr in die Punkteliste übernehmen oder wieder entfernen. Vorher steht da, was dabei herauskommt. */
internal object Uhrblatt {
    /** matches: wie an der Uhr eingegeben. gezaehlt: was davon in die Zeit des Videos fällt, null: nichts. u: null, wenn nichts zusammenpasst. */
    internal class Fund(val matches: List<List<Eingabe>>, val beginne: List<Long>, val gezaehlt: Uhrangaben.Gezaehlt?, val u: Uhrangaben?)

    private fun matches(ctx: Context) = Uhrdienst.von(ctx).post.alle.flatMap { Uhrangaben.matches(it.eingaben) }

    /** Kann dauern, also nicht auf dem Hauptfaden. */
    private fun suche(ctx: Context, w: Wertung, matches: List<List<Eingabe>>, angaben: List<Angabe>): Fund {
        val spiel = Spielvideo.lade(ctx, w.uri)
        val beginne = spiel?.beginn?.let(::listOf) ?: Videobeginn.aus(ctx, w.uri, w.erg.name, w.erg.dauer)
        val gerueckt = if (spiel == null) matches else matches.map { Uhrangaben.ohnePausen(it, spiel::stelle, spiel.beginn) }
        val u = Uhrangaben.suche(gerueckt, beginne, w.erg.punkte, angaben, w.erg.dauer)
        val gezaehlt = gerueckt.indices.filter { u == null || gerueckt[it] === u.match }.mapNotNull { k ->
            val b = u?.beginn ?: beginne.firstOrNull()?.let { (it - Uhrangaben.voraus(gerueckt[k])) / 1000.0 } ?: return@mapNotNull null
            Uhrangaben.gezaehlt(matches[k], gerueckt[k], b, w.erg.dauer)
        }.maxByOrNull { it.punkte }
        return Fund(matches, beginne, gezaehlt, u)
    }

    // ------------------------------------------------------------ von selbst fragen
    private fun gemerkt(ctx: Context) = ctx.getSharedPreferences("uhrfrage", Context.MODE_PRIVATE)

    /** Nach einer neuen Auswertung darf wieder gefragt werden, auch wenn der Nutzer bei der alten Nein gesagt hat. */
    fun neuAusgewertet(ctx: Context, uri: Uri) = gemerkt(ctx).edit().remove("$uri").apply()

    /**
     * Hat der Nutzer während dieses Videos an der Uhr gezählt? Dann sagt ihm das die App und fragt, ob sie es übernehmen soll. Erst wenn
     * keine andere Frage mehr offen ist. Nach einem Nein nur dann wieder, wenn neu ausgewertet wurde oder von der Uhr noch etwas kam.
     * v: Solange das zu sehen ist, geht es noch um dieses Video.
     */
    fun biete(v: View, w: Wertung, geaendert: () -> Unit) {
        val matches = matches(v.context)
        if (matches.isEmpty() || Uhrangaben.da(w.alleAngaben)) return
        v.postDelayed({ if (v.hasWindowFocus()) frage(v, w, matches, geaendert) else if (v.isAttachedToWindow) biete(v, w, geaendert) }, WARTE)
    }

    private fun frage(v: View, w: Wertung, matches: List<List<Eingabe>>, geaendert: () -> Unit) {
        val ctx = v.context
        val angaben = w.alleAngaben
        Thread {
            val f = runCatching { suche(ctx, w, matches, angaben) }.getOrNull() // von Hand geht es weiter, und dort steht dann auch, was los ist
            Handler(Looper.getMainLooper()).post {
                val stand = f?.gezaehlt?.stand ?: return@post
                if (!v.isAttachedToWindow || gemerkt(ctx).getString("${w.uri}", null) == stand) return@post
                // Inzwischen etwas geöffnet oder geändert: Dann gilt der Vergleich vielleicht nicht mehr
                if (!v.hasWindowFocus() || w.alleAngaben !== angaben) return@post biete(v, w, geaendert)
                blatt(ctx, w, f, geaendert) { gemerkt(ctx).edit().putString("${w.uri}", stand).apply() }.show()
            }
        }.start()
    }

    // ------------------------------------------------------------ aus dem Menü
    fun zeige(ctx: Context, w: Wertung, geaendert: () -> Unit) {
        val matches = matches(ctx)
        val warte = Blatt(ctx, TITEL, schliessbar = true)
        warte.hinweis("Vergleicht die Punkte der Uhr mit dem Video …", HELL)
        warte.show()
        val angaben = w.alleAngaben
        Thread {
            val r = runCatching { suche(ctx, w, matches, angaben) }
            Handler(Looper.getMainLooper()).post {
                if (!warte.isShowing) return@post
                warte.dismiss()
                r.fold({ blatt(ctx, w, it, geaendert).show() }) { Blatt.frage(ctx, "Das hat nicht geklappt", it.message ?: it.toString(), "Schließen", nein = null) }
            }
        }.start()
    }

    /** gefragt: Die App fragt von selbst; wird gerufen, wenn der Nutzer geantwortet hat. null: Er hat das Blatt geöffnet. */
    internal fun blatt(ctx: Context, w: Wertung, f: Fund, geaendert: () -> Unit, gefragt: (() -> Unit)? = null) = Blatt(ctx, if (gefragt != null && f.u != null) "Punkte von der Uhr übernehmen?" else TITEL, schliessbar = gefragt == null).apply {
        val da = Uhrangaben.da(w.alleAngaben)
        val u = f.u; val g = f.gezaehlt
        if (g != null) hinweis("An der Uhr gezählt: ${zahl(maxOf(g.punkte, u?.abgleich?.paare?.size ?: 0), "Punkt", "Punkte")}, ${Uhrdienst.zeit("HH:mm", 1000 * g.von)} bis ${Uhrdienst.zeit("HH:mm", 1000 * g.bis)} Uhr", HELL, 18f)
        if (u != null) {
            val a = u.abgleich
            hinweis("Im Video zugeordnet: ${zahl(a.paare.size, "Punkt", "Punkte")}", GRUEN, 18f)
            if (u.highlights.isNotEmpty()) hinweis("Highlights: ${zahl(u.highlights.size, "Punkt bekommt", "Punkte bekommen")} einen Stern", HELL)
            // Daran sieht der Nutzer sofort, ob alles seitenverkehrt ist
            val vorn = if (a.ichVornAmAnfang) Seite.VORN else Seite.HINTEN
            val name = w.zeilen.firstOrNull()?.takeIf { w.istA(it, vorn) != null }?.let { " (${w.wer(it, vorn)})" }.orEmpty()
            hinweis("Bitte prüfen: Beim ersten Punkt stehst du ${if (a.ichVornAmAnfang) "vorn" else "hinten"}$name.", GELB)
            if (a.andersrum) hinweis("An der Uhr war beim Start wohl der falsche Aufschläger gewählt.", GELB)
            val ohnePlatz = a.nurUhr.size - u.ergaenzt.size
            hinweis(listOfNotNull(
                a.paare.count { it.nachgetragen }.takeIf { it > 0 }?.let { "$it später eingegeben und eingeordnet" },
                a.paare.count { !it.sicher }.takeIf { it > 0 }?.let { "$it nicht sicher, mit „?“" },
                u.ergaenzt.size.takeIf { it > 0 }?.let { "$it im Video nicht erkannt, mit „?“ ergänzt" },
                ohnePlatz.takeIf { it > 0 }?.let { "$it passen nirgends ins Video und fehlen" },
                u.ungezaehlt.size.takeIf { it > 0 }?.let { "${zahl(it, "Aufschlag", "Aufschläge")} im Video, die du nicht gezählt hast: zählen nicht mit" },
                u.vorher.size.takeIf { it > 0 }?.let { "${zahl(it, "Aufschlag", "Aufschläge")} vor dem Start an der Uhr: zählen nicht mit" },
            ).joinToString("\n") { "• $it" }.ifEmpty { "Alles passt zusammen." }, HELL)
            hinweis("Was du in der Liste selbst angegeben hast, bleibt." + if (gefragt == null) "" else " Alles andere ist ein Vorschlag, den du dort ändern kannst.")
            if (gefragt != null) hinweis("Später übernehmen oder wieder entfernen: in der Punkteliste oben auf die drei Punkte tippen.")
        } else if (g != null) {
            hinweis(if (w.erg.punkte.isEmpty()) "Im Video wurde aber kein Punkt erkannt. Deshalb lässt sich nichts übernehmen."
                else "Das passt aber nicht zu ${if (w.erg.punkte.size == 1) "dem Punkt, der" else "den ${w.erg.punkte.size} Punkten, die"} im Video erkannt ${if (w.erg.punkte.size == 1) "wurde" else "wurden"}. Deshalb lässt sich nichts übernehmen.", GELB)
            hinweis("Deine Eingaben mit Uhrzeit stehen auf dem Startbildschirm unter „Technik“ bei „Garmin-Uhr“.")
        } else {
            val matches = f.matches; val beginne = f.beginne
            hinweis(if (matches.isEmpty()) "Von deiner Uhr ist noch nichts da. Öffne unter „Technik“ die Seite „Garmin-Uhr“ und dann die App auf der Uhr." else "Zu diesem Video passt kein Match von der Uhr.", HELL, 18f)
            if (matches.isNotEmpty()) {
                hinweis(beginne.firstOrNull()?.let { "Das Video begann am ${Uhrdienst.zeit("dd.MM. 'um' HH:mm", it)} Uhr." } ?: "Wann das Video begann, steht nicht darin.")
                hinweis("An der Uhr gezählt:\n" + matches.takeLast(4).reversed().joinToString("\n") { "${Uhrdienst.zeit("dd.MM. HH:mm", 1000 * it.first().zeit)} bis ${Uhrdienst.zeit("HH:mm", 1000 * it.last().zeit)} Uhr" })
            }
        }
        if (da) antwort("Entfernen") {
            // Der Stand am Anfang kam nur dann von der Uhr, wenn er derselbe ist
            val vonDerUhr = u != null && u.abgleich.anfang.copy(vorsprung = w.anfang.vorsprung) == w.anfang
            w.ersetze(Uhrangaben.ohne(w.alleAngaben), if (vonDerUhr) Anfangsstand(vorsprung = w.anfang.vorsprung) else null)
            geaendert()
        }
        if (gefragt != null) antwort(if (u != null) "Nein" else "OK", haupt = u == null, tu = gefragt)
        if (u != null) antwort(if (da) "Neu übernehmen" else "Übernehmen", haupt = true) {
            gefragt?.invoke()
            w.ersetze(u.auf(w.alleAngaben), u.anfang(w.anfang, da))
            geaendert()
        }
    }

    private fun zahl(n: Int, einer: String, mehrere: String) = "$n ${if (n == 1) einer else mehrere}"
    private const val TITEL = "Punkte von der Uhr"
    private const val WARTE = 400L // ms; so lange dauert es, bis nach einer Frage die nächste aufgeht
}
