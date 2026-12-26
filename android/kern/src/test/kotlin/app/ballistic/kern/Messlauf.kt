package app.ballistic.kern

import java.io.File

/** Rechnet Messdaten mit dem Kern nach, ohne Angaben des Nutzers: Messlauf <ziel.json> <messdaten.txt> [spieler.csv]. Vergleichen: eval_app.py */
object Messlauf {
    private fun j(x: Any?): String = when (x) {
        null -> "null"; is String -> "\"" + x.replace("\"", "'") + "\""
        is Double -> if (x.isNaN() || x.isInfinite()) "null" else x.toString()
        is List<*> -> x.joinToString(",", "[", "]") { j(it) }
        is Map<*, *> -> x.entries.joinToString(",", "{", "}") { "\"${it.key}\":" + j(it.value) }
        else -> x.toString()
    }
    private fun s(x: Seite?) = when (x) { Seite.VORN -> "vorn"; Seite.HINTEN -> "hinten"; null -> null }

    @JvmStatic fun main(a: Array<String>) {
        val m = File(a[1]).useLines { Messdaten.lies(it) }
        val r = m.werteAus()
        val farben = if (a.size > 2) File(a[2]).readLines().drop(1).filter { it.isNotBlank() }.map { it.split(";") } else emptyList()
        fun hemd(p: Punktvorschlag, wo: String) = farben.filter { it[1] == wo }.minByOrNull { Math.abs(it[0].toDouble() - p.t) }
            ?.takeIf { Math.abs(it[0].toDouble() - p.t) < 1.5 }?.let { f -> DoubleArray(3) { f[2 + it].toDouble() } }
        val v = r.vorschlaege.map { p -> p.mit(hemd(p, "hinten"), hemd(p, "vorn")) }
        val z = Punktetafel.zeilen(v, emptyList())
        val aus = mapOf(
            "fps" to m.fps,
            "punkte" to z.map { mapOf("t" to it.punkt.t, "aufschlaege" to it.punkt.aufschlaege, "seite" to s(it.punkt.seite), "haelfte" to it.punkt.haelfte.name, "vorn" to it.punkt.ende.vorn,
                "ball" to s(it.punkt.ende.gewinner), "grund" to it.punkt.ende.grund, "ende" to it.punkt.ende.t, "gewertet" to s(it.gewertet?.gewinner), "sicher" to it.sicher, "werVorn" to it.werVorn,
                "fehlalarm" to it.fehlalarm, "fehltDavor" to it.fehltDavor, "wechsel" to it.wechsel, "stand" to it.stand) },
            "ereignisse" to r.ereignisse.map { mapOf("aufsprung" to it.aufsprung, "t" to it.t, "seite" to s(it.seite), "aufschlag" to it.aufschlag, "kmh" to it.kmh, "rechts" to it.rechts, "volley" to it.volley,
                "artRechts" to Schlagart.aus(it.rechts, it.haltung, false)?.name, "artLinks" to Schlagart.aus(it.rechts, it.haltung, true)?.name, "haltung" to (it.haltung != null), "urteil" to it.urteil?.toString()) },
            "schnitte" to r.schnitte.map { it / m.fps }, "protokoll" to r.protokoll,
        )
        File(a[0]).writeText(j(aus))
        println("${File(a[1]).name}: ${z.size} Punkte, ${r.ereignisse.count { it.aufschlag }} Aufschläge, ${r.ereignisse.count { !it.aufsprung }} Schläge, ${r.ereignisse.count { it.aufsprung }} Aufsprünge")
    }
}
