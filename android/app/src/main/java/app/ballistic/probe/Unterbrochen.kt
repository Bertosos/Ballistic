package app.ballistic.probe

import android.content.Context
import android.net.Uri
import app.ballistic.kern.Zwischenstand
import org.json.JSONObject
import java.io.File

/** Auswertungen, die nicht zu Ende gelaufen sind: je Video ein Ordner mit dem Zwischenstand im privaten Speicher der App. */
object Unterbrochen {
    private const val HOECHSTENS = 3 // Videos; ein ganzes Match braucht rund 60 MB

    class Eintrag(val uri: Uri, val name: String, val prozent: Int, /** beim Start eingegeben */ val namen: Spielerpaar?)

    private fun ordner(ctx: Context) = File(ctx.filesDir, "unterbrochen").apply { mkdirs() }

    fun stand(ctx: Context, uri: Uri) = Zwischenstand(File(ordner(ctx), Ergebnis.kennung(uri)))

    /** Was der Zwischenstand sich für die App merkt. */
    fun zusatz(uri: Uri, name: String, namen: Spielerpaar?): String = JSONObject().put("uri", uri.toString()).put("name", name).apply {
        if (namen != null) put("a", namen.a).put("b", namen.b).put("linksA", namen.linksA).put("linksB", namen.linksB)
    }.toString()

    /** null, wenn es bei diesem Video nichts fortzusetzen gibt. */
    fun zu(ctx: Context, uri: Uri) = lies(stand(ctx, uri))

    /** Neueste zuerst; was gerade läuft, ist nicht unterbrochen. */
    fun alle(ctx: Context): List<Eintrag> = ordner(ctx).listFiles().orEmpty().map { Zwischenstand(it) }.sortedByDescending { it.wann() }.mapNotNull(::lies)
        .filter { it.uri != Arbeitsdienst.laufend?.uri }

    private fun lies(z: Zwischenstand): Eintrag? {
        val bis = z.bis()
        if (bis == 0) return null
        val a = z.auftrag() ?: return null
        return runCatching {
            val j = JSONObject(a.zusatz)
            val namen = if (j.has("a")) Spielerpaar(j.getString("a"), j.getString("b"), j.getBoolean("linksA"), j.getBoolean("linksB")) else null
            Eintrag(Uri.parse(j.getString("uri")), j.getString("name"), (100L * bis / a.bilder).toInt(), namen)
        }.getOrNull()
    }

    /** Vor einer neuen Auswertung: Die ältesten Zwischenstände anderer Videos wegräumen. */
    fun raeumeAuf(ctx: Context, neu: Uri) {
        val alt = ordner(ctx).listFiles { f -> f.name != Ergebnis.kennung(neu) }.orEmpty().map { Zwischenstand(it) }.sortedByDescending { it.wann() }
        alt.drop(HOECHSTENS - 1).forEach { it.loesche() }
    }
}
