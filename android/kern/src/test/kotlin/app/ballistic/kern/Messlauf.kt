package app.ballistic.kern

import java.io.File
import java.util.zip.ZipFile

/**
 * Rechnet Messdaten mit dem Kern nach, ohne Angaben des Nutzers: Messlauf <ziel.json> <messdaten.txt oder .zip> [spieler.csv] [--gesehen=haltung.txt] [--blind].
 * Vergleichen: eval_app.py. blicke: Diese Bilder soll sich das Gelenknetz ansehen; das macht haltung.py und schreibt haltung.txt für den zweiten
 * Lauf. Ohne sie zählt, was in den Messdaten steht. --blind lässt jede Angabe zur Schlagart weg, zum Markieren.
 */
object Messlauf {
    private fun j(x: Any?): String = when (x) {
        null -> "null"; is String -> "\"" + x.replace("\"", "'") + "\""
        is Double -> if (x.isNaN() || x.isInfinite()) "null" else x.toString()
        is List<*> -> x.joinToString(",", "[", "]") { j(it) }
        is Map<*, *> -> x.entries.joinToString(",", "{", "}") { "\"${it.key}\":" + j(it.value) }
        else -> x.toString()
    }
    private fun s(x: Seite?) = when (x) { Seite.VORN -> "vorn"; Seite.HINTEN -> "hinten"; null -> null }

    /** Zeilen "Zeit Seite Drehung"; "-": niemand zu erkennen. */
    private fun gesehen(datei: String) = File(datei).readLines().filter { it.isNotBlank() }.map { it.split(" ") }
        .map { (t, wo, d) -> Haltung(t.toDouble(), if (wo == "vorn") Seite.VORN else Seite.HINTEN, d.toDoubleOrNull() ?: Double.NaN) }

    @JvmStatic fun main(alle: Array<String>) {
        val a = alle.filter { !it.startsWith("--") }
        val blind = "--blind" in alle
        val gesehen = alle.firstOrNull { it.startsWith("--gesehen=") }?.let { gesehen(it.substringAfter('=')) }.orEmpty()
        val m = if (a[1].endsWith(".zip")) ZipFile(a[1]).use { z -> z.getInputStream(z.getEntry("messdaten.txt")).bufferedReader().useLines { Messdaten.lies(it) } }
            else File(a[1]).useLines { Messdaten.lies(it) }
        var blicke = emptyList<Blick>()
        val r = m.werteAus(sieh = { b -> blicke = b; b.mapNotNull { q -> gesehen.firstOrNull { it.seite == q.seite && Math.abs(it.t - q.t) < 1e-3 } } })
        val farben = if (a.size > 2) File(a[2]).readLines().drop(1).filter { it.isNotBlank() }.map { it.split(";") } else emptyList()
        fun hemd(p: Punktvorschlag, wo: String) = farben.filter { it[1] == wo }.minByOrNull { Math.abs(it[0].toDouble() - p.t) }
            ?.takeIf { Math.abs(it[0].toDouble() - p.t) < 1.5 }?.let { f -> DoubleArray(3) { f[2 + it].toDouble() } }
        val v = r.vorschlaege.map { p -> p.mit(hemd(p, "hinten"), hemd(p, "vorn")) }
        val z = Punktetafel.zeilen(v, emptyList())
        val aus = mapOf(
            "fps" to m.fps, "w" to m.w, "h" to m.h,
            "blicke" to blicke.map { q -> mapOf("t" to q.t, "seite" to s(q.seite), "bilder" to q.bilder.map { it.first }, "kaesten" to q.bilder.map { (_, k) -> k?.run { listOf(x, y, b, h) } },
                "ball" to q.amBall?.run { listOf(x + b / 2, y + h / 2, h) }, "streifen" to q.streifen?.run { listOf(x1, x2, y, h) }) },
            "punkte" to z.map { mapOf("t" to it.punkt.t, "aufschlaege" to it.punkt.aufschlaege, "seite" to s(it.punkt.seite), "haelfte" to it.punkt.haelfte.name, "vorn" to it.punkt.ende.vorn,
                "ball" to s(it.punkt.ende.gewinner), "grund" to it.punkt.ende.grund, "ende" to it.punkt.ende.t, "gewertet" to s(it.gewertet?.gewinner), "sicher" to it.sicher, "werVorn" to it.werVorn,
                "fehlalarm" to it.fehlalarm, "fehltDavor" to it.fehltDavor, "wechsel" to it.wechsel, "stand" to it.stand) },
            "ereignisse" to r.ereignisse.map { mapOf("aufsprung" to it.aufsprung, "t" to it.t, "seite" to s(it.seite), "aufschlag" to it.aufschlag, "kmh" to it.kmh, "urteil" to it.urteil?.toString(),
                "punkt" to r.vorschlaege.any { p -> it.t > p.aufschlaege.last() && it.t < p.ende.t + 0.05 }) +
                if (blind) emptyMap() else mapOf("rechts" to it.rechts, "volley" to it.volley, "artRechts" to Schlagart.aus(it.rechts, it.haltung, false)?.name, "artLinks" to Schlagart.aus(it.rechts, it.haltung, true)?.name,
                    "haltung" to (it.haltung != null), "drehung" to it.haltung?.drehung) },
            "schnitte" to r.schnitte.map { it / m.fps }, "protokoll" to r.protokoll,
        )
        File(a[0]).writeText(j(aus))
        println("${File(a[1]).name}: ${z.size} Punkte, ${r.ereignisse.count { it.aufschlag }} Aufschläge, ${r.ereignisse.count { !it.aufsprung }} Schläge, ${r.ereignisse.count { it.aufsprung }} Aufsprünge")
    }
}
