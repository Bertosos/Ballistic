package app.ballistic.probe.uhr

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Seite
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRUEN
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Blatt
import app.ballistic.probe.Spielvideo
import app.ballistic.probe.Wertung

/** Punkte der Uhr in die Punkteliste übernehmen oder wieder entfernen. Vorher steht da, was dabei herauskommt. */
internal object Uhrblatt {
    fun zeige(ctx: Context, w: Wertung, geaendert: () -> Unit) {
        val matches = Uhrdienst.von(ctx).post.alle.flatMap { Uhrangaben.matches(it.eingaben) }
        val warte = Blatt(ctx, TITEL, schliessbar = true)
        warte.hinweis("Vergleicht die Punkte der Uhr mit dem Video …", HELL)
        warte.show()
        val angaben = w.alleAngaben
        Thread {
            val r = runCatching {
                val spiel = Spielvideo.lade(ctx, w.uri)
                val beginne = spiel?.beginn?.let(::listOf) ?: Videobeginn.aus(ctx, w.uri, w.erg.name, w.erg.dauer)
                beginne to Uhrangaben.suche(if (spiel == null) matches else matches.map { Uhrangaben.ohnePausen(it, spiel::stelle, spiel.beginn) }, beginne, w.erg.punkte, angaben, w.erg.dauer)
            }
            Handler(Looper.getMainLooper()).post {
                if (!warte.isShowing) return@post
                warte.dismiss()
                r.fold({ (beginne, u) -> blatt(ctx, w, matches, beginne, u, geaendert).show() }) { Blatt.frage(ctx, "Das hat nicht geklappt", it.message ?: it.toString(), "Schließen", nein = null) }
            }
        }.start()
    }

    internal fun blatt(ctx: Context, w: Wertung, matches: List<List<Eingabe>>, beginne: List<Long>, u: Uhrangaben?, geaendert: () -> Unit) = Blatt(ctx, TITEL, schliessbar = true).apply {
        val da = Uhrangaben.da(w.alleAngaben)
        if (u != null) {
            val a = u.abgleich
            hinweis("Match von ${Uhrdienst.zeit("HH:mm", 1000 * u.match.first().zeit)} Uhr, ${zahl(a.paare.size, "Punkt", "Punkte")} zugeordnet", GRUEN, 18f)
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
            hinweis("Was du in der Liste selbst angegeben hast, bleibt.")
        } else {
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
        if (u != null) antwort(if (da) "Neu übernehmen" else "Übernehmen", haupt = true) {
            w.ersetze(u.auf(w.alleAngaben), u.anfang(w.anfang, da))
            geaendert()
        }
    }

    private fun zahl(n: Int, einer: String, mehrere: String) = "$n ${if (n == 1) einer else mehrere}"
    private const val TITEL = "Punkte von der Uhr"
}
