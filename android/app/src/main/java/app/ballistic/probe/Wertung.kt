package app.ballistic.probe

import android.content.Context
import android.net.Uri
import app.ballistic.kern.Angabe
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktetafel
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Seite
import app.ballistic.kern.Stand
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Punkteliste eines Videos: die Vorschläge der Auswertung und was der Nutzer dazu sagt. Seine Angaben liegen in einer eigenen
 * kleinen Datei, damit sie eine neue Auswertung überstehen. Jede Änderung wird sofort gespeichert.
 */
class Wertung(ctx: Context, private val erg: Ergebnis) {
    private val datei = datei(ctx, erg.uri)
    private var angaben = emptyList<Angabe>()

    /** Spielstand beim ersten Punkt des Videos; null: unbekannt. */
    var anfang: Stand? = Stand(0, 0); private set
    var zeilen = emptyList<Punktzeile>(); private set
    val offen get() = zeilen.count { !it.sicher }

    init {
        runCatching { if (datei.exists()) lies(JSONObject(datei.readText())) }
        rechne()
    }

    private fun rechne() { zeilen = Punktetafel.zeilen(erg.punkte, angaben, anfang) }

    private fun aendere(neu: List<Angabe>, stand: Stand? = anfang) {
        angaben = neu
        anfang = stand
        rechne()
        speichere()
    }

    /** gewinner null und zaehlt: wieder der Vorschlag. */
    fun setze(z: Punktzeile, gewinner: Seite?, zaehlt: Boolean = true) {
        val rest = angaben.filter { it !== z.angabe }
        aendere(if (gewinner == null && zaehlt && !z.eigen) rest
        else rest + (z.angabe ?: Angabe(z.punkt.t, z.punkt.seite, z.punkt.haelfte)).copy(gewinner = gewinner, zaehlt = zaehlt))
    }

    fun fuegeHinzu(t: Double, seite: Seite, haelfte: Haelfte) = aendere(angaben + Angabe(t, seite, haelfte, eigen = true))
    fun loesche(z: Punktzeile) = aendere(angaben.filter { it !== z.angabe })
    fun beginneBei(s: Stand?) = aendere(angaben, s)
    fun verwirf() = aendere(emptyList(), Stand(0, 0))

    /** Der Punkt, der zur Zeit t läuft. */
    fun bei(t: Double): Int = zeilen.indexOfLast { it.punkt.t <= t + 0.3 }

    private fun speichere() {
        val j = JSONObject().put("anfang", anfang?.let { "${it.auf},${it.rueck}" } ?: "?").put("angaben", JSONArray(angaben.map {
            JSONObject().put("t", it.t).put("aufschlag", it.seite.name).put("haelfte", it.haelfte.name).put("gewinner", it.gewinner?.name ?: "")
                .put("zaehlt", it.zaehlt).put("eigen", it.eigen)
        }))
        val neu = File(datei.path + ".neu")
        neu.writeText(j.toString())
        check(neu.renameTo(datei)) { "Speichern fehlgeschlagen" }
    }

    private fun lies(j: JSONObject) {
        anfang = j.getString("anfang").takeIf { it != "?" }?.split(",")?.let { (a, b) -> Stand(a.toInt(), b.toInt()) }
        val l = j.getJSONArray("angaben")
        angaben = List(l.length()) { i ->
            l.getJSONObject(i).run {
                Angabe(getDouble("t"), Seite.valueOf(getString("aufschlag")), Haelfte.valueOf(getString("haelfte")),
                    getString("gewinner").takeIf { it.isNotEmpty() }?.let { Seite.valueOf(it) }, getBoolean("zaehlt"), getBoolean("eigen"))
            }
        }
    }

    /** Bericht mit der Punkteliste, wie sie gerade ist. */
    fun bericht(): String {
        if (zeilen.isEmpty()) return erg.bericht
        val punkte = zeilen.withIndex().joinToString("") { (i, z) ->
            "\n%4d.  %s  %-14s  %s".format(i + 1, uhr(z.punkt.t), z.stand, when {
                z.gewertet == null -> ""
                z.bestaetigt -> "Punkt ${Punktzeile.wer(z.gewertet!!.gewinner)}, von dir angegeben"
                else -> "Punkt ${Punktzeile.wer(z.gewertet!!.gewinner)}${if (z.sicher) "" else " ?"}, ${z.punkt.ende.grund}"
            })
        }
        val kopf = erg.bericht.substringBefore("\n\n")
        return "$kopf\n\nPunkte (Stand nach dem Punkt, Aufschläger zuerst; ? = unsicher):$punkte\n\n" + erg.bericht.substringAfter("\n\n", "")
    }

    fun alsDatei() = Punktetafel.datei(zeilen)

    companion object {
        private fun datei(ctx: Context, uri: Uri) = File(File(ctx.filesDir, "wertungen").apply { mkdirs() }, Ergebnis.kennung(uri) + ".json")

        fun uhr(t: Double) = Ergebnis.uhr(t)
    }
}
