package app.ballistic.kern

import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Messdaten mit dem Rechenkern der App auswerten: `lauf <messdaten.txt oder .zip> <schlaege.json> [haltung.txt] [--blind]`. Das dauert am PC
 * eine halbe Minute, wo Python viele Minuten braucht. haltung.txt: was das Gelenknetz gesehen hat, siehe ../haltung.py; ohne die Datei
 * zählt, was in den Messdaten steht. --blind lässt jede Angabe zur Schlagart weg, zum Markieren.
 */
fun main(alle: Array<String>) {
    val a = alle.filter { !it.startsWith("--") }
    val blind = "--blind" in alle
    val m = if (a[0].endsWith(".zip")) ZipFile(a[0]).use { z -> z.getInputStream(z.getEntry("messdaten.txt")).bufferedReader().useLines { Messdaten.lies(it) } }
        else File(a[0]).useLines { Messdaten.lies(it) }
    fun z(x: Double) = if (x.isNaN()) "null" else String.format(Locale.US, "%.4f", x)
    fun name(s: Seite) = if (s == Seite.VORN) "vorn" else "hinten"
    val gesehen = a.getOrNull(2)?.let { f -> File(f).readLines().filter { it.isNotBlank() }.associate { l -> l.split(" ").let { (t, s, d) -> "$t $s" to (d.toDoubleOrNull() ?: Double.NaN) } } }
    var blicke = emptyList<Blick>()
    val e = m.werteAus(sieh = { b ->
        blicke = b
        gesehen?.let { g -> b.mapNotNull { q -> g["${z(q.t)} ${name(q.seite)}"]?.let { Haltung(q.t, q.seite, it) } } } ?: emptyList()
    })
    File(a[1]).printWriter().use { w ->
        w.println("{\"fps\": ${m.fps}, \"w\": ${m.w}, \"h\": ${m.h}, \"bilder\": ${m.netz.size}, \"schnitte\": ${m.schnitte},")
        w.println("\"blicke\": [")
        w.println(blicke.joinToString(",\n") { q ->
            "{\"t\": \"${z(q.t)}\", \"seite\": \"${name(q.seite)}\", \"bilder\": ${q.bilder.map { it.first }}, " +
                "\"kaesten\": ${q.bilder.map { (_, k) -> k?.let { listOf(z(it.x), z(it.y), z(it.b), z(it.h)) } }}, \"ball\": ${q.amBall?.let { listOf(z(it.x + it.b / 2), z(it.y + it.h / 2), z(it.h)) }}}"
        })
        w.println("],\n\"ereignisse\": [")
        w.println(e.ereignisse.joinToString(",\n") { q ->
            val punkt = e.vorschlaege.any { q.t > it.aufschlaege.last() && q.t < it.ende.t + 0.05 }
            fun art(links: Boolean) = when (Schlagart.aus(q.rechts, q.haltung, links)) { null -> "null"; Schlagart.VORHAND -> "\"vorhand\""; Schlagart.RUECKHAND -> "\"rueckhand\"" }
            "{\"t\": ${z(q.t)}, \"seite\": \"${name(q.seite)}\", \"aufsprung\": ${q.aufsprung}, \"aufschlag\": ${q.aufschlag}, \"punkt\": $punkt" +
                (if (q.aufsprung || q.aufschlag || blind) "" else ", \"art\": ${art(false)}, \"art_links\": ${art(true)}, \"rechts\": ${q.rechts}, \"drehung\": ${q.haltung?.let { z(it.drehung) }}, \"volley\": ${q.volley}") + "}"
        })
        w.println("]}")
    }
    println("${m.netz.size} Bilder, ${e.ereignisse.count { !it.aufsprung }} Schläge, ${e.vorschlaege.size} Punkte, ${blicke.size} Schläge fürs Gelenknetz")
}
