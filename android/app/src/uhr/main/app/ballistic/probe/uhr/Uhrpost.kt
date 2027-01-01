package app.ballistic.probe.uhr

import app.ballistic.core.Match
import app.ballistic.core.MatchConfig
import java.io.File
import java.io.FileOutputStream

/** Was ein Knopf an der Uhr bedeutet. Dieselben Zahlen wie `Art` in garmin/versuch/source/Eingaben.mc, also nie umnummerieren. */
internal enum class Art(val nr: Int, val text: String) {
    START_ICH(1, "Start, ich schlage auf"), PUNKT_ICH(2, "Punkt ich"), PUNKT_GEGNER(3, "Punkt Gegner"), FEHLER(4, "Aufschlagfehler"), ZURUECK(5, "Zurück"),
    PAUSE(6, "Pause"), WEITER(7, "Weiter"), ENDE(8, "Ende"), VERWORFEN(9, "Verworfen"), START_GEGNER(10, "Start, Gegner schlägt auf"), HIGHLIGHT(11, "Highlight");

    companion object { fun von(nr: Int) = entries.firstOrNull { it.nr == nr } }
}

/** zeit: Sekunden seit 1970 nach der Uhr. angekommen: Millisekunden seit 1970 nach dem Handy. */
internal data class Eingabe(val nr: Int, val art: Int, val zeit: Long, val angekommen: Long)

/**
 * Nimmt die Eingaben der Uhr an und hebt sie auf. Das Format steht oben in garmin/versuch/source/Handy.mc:
 *  - Uhr → Handy: v = 1, id = Kennung, e = Liste aus [Nummer, Art, Sekunden], s = Uhrzeit, ms = Laufzeit der Uhr
 *  - Handy → Uhr: ok = letzte Nummer, die es hat, ms = derselbe Wert zurück, s = Uhrzeit des Handys
 *  - Was sonst noch dabei steht, gehört zur [Fernbedienung].
 * Die Uhr schickt eine Eingabe so lange, bis sie bestätigt ist. Bestätigt wird deshalb erst, was auf dem Speicher liegt, und was schon da
 * war, zählt nicht doppelt.
 */
internal class Uhrpost(private val ordner: File) {
    /** Eine Kennung je aufgespielter Uhr-App: Danach beginnen ihre Nummern wieder bei 1. */
    class Heft(val id: Long, val eingaben: MutableList<Eingabe> = ArrayList()) {
        val letzte get() = eingaben.lastOrNull()?.nr ?: 0

        /** So viele Nummern fehlen. Das kommt nur vor, wenn hier oder an der Uhr etwas gelöscht wurde. */
        val fehlen get() = if (eingaben.isEmpty()) 0 else letzte - eingaben.size

        /**
         * So viele Millisekunden ist das Handy der Uhr voraus, die kürzeste Übertragung eingerechnet. Die Uhr nennt nur ganze Sekunden, es
         * kann also bis zu 1 s zu viel sein. null: seit dem Start der App kam noch nichts.
         */
        var versatz: Long? = null
    }

    class Antwort(val an: Map<String, Any>, val neu: List<Eingabe>)

    private val hefte = LinkedHashMap<Long, Heft>()

    val alle: Collection<Heft> get() = hefte.values

    /** Das Heft, in das zuletzt geschrieben wurde. */
    var heft: Heft? = null
        private set

    init {
        for (f in ordner.listFiles { f -> f.name.endsWith(ENDUNG) }.orEmpty().sortedBy { it.lastModified() }) {
            val id = f.name.removeSuffix(ENDUNG).toLongOrNull() ?: continue
            val h = Heft(id)
            // Brach das Schreiben mitten in einer Zeile ab, gilt sie nicht. Bestätigt war sie dann auch nicht, die Uhr schickt sie noch einmal
            for (z in f.readLines()) zeile(z)?.let { if (it.nr > h.letzte) h.eingaben += it }
            hefte[id] = h
            heft = h
        }
    }

    /** null: Das ist keine Nachricht der Uhr-App, oder sie ist beschädigt. Dann gibt es auch keine Antwort. */
    fun empfange(nachricht: Any?, jetzt: Long): Antwort? {
        val m = nachricht as? Map<*, *> ?: return null
        if (ganz(m["v"]) != 1L) return null
        val id = ganz(m["id"]) ?: return null
        val s = ganz(m["s"]) ?: return null
        val e = (m["e"] as? List<*> ?: return null).map { z ->
            val (nr, art, zeit) = (z as? List<*>)?.map(::ganz)?.takeIf { it.size == 3 } ?: return null
            Eingabe(nr?.takeIf { it in 1..Int.MAX_VALUE }?.toInt() ?: return null, art?.toInt() ?: return null, zeit ?: return null, jetzt)
        }
        val h = hefte.getOrPut(id) { Heft(id) }
        val neu = ArrayList<Eingabe>()
        for (x in e) if (x.nr > (neu.lastOrNull()?.nr ?: h.letzte)) neu += x
        if (neu.isNotEmpty()) schreibe(id, neu)
        h.eingaben += neu
        h.versatz = minOf(h.versatz ?: Long.MAX_VALUE, jetzt - 1000 * s)
        heft = h
        // Als kleine Zahlen: Ein Long käme an der Uhr als andere Art Zahl an, und die nimmt sie nicht
        return Antwort(buildMap {
            put("ok", h.letzte)
            ganz(m["ms"])?.let { put("ms", it.toInt()) }
            put("s", (jetzt / 1000).toInt())
        }, neu)
    }

    private fun schreibe(id: Long, neu: List<Eingabe>) {
        ordner.mkdirs()
        val f = File(ordner, "$id$ENDUNG")
        val abgebrochen = f.length() > 0 && f.inputStream().use { it.skip(f.length() - 1); it.read() } != '\n'.code
        FileOutputStream(f, true).use { aus ->
            aus.write(neu.joinToString("", if (abgebrochen) "\n" else "") { "${it.nr};${it.art};${it.zeit};${it.angekommen};\n" }.toByteArray())
            aus.fd.sync()
        }
    }

    companion object {
        private const val ENDUNG = ".uhr"

        private fun ganz(x: Any?): Long? = (x as? Number)?.takeIf { it is Int || it is Long }?.toLong()

        private fun zeile(z: String): Eingabe? {
            val t = z.split(";")
            if (t.size != 5 || t[4].isNotEmpty()) return null
            return Eingabe(t[0].toIntOrNull() ?: return null, t[1].toIntOrNull() ?: return null, t[2].toLongOrNull() ?: return null, t[3].toLongOrNull() ?: return null)
        }

        /** Alles ab dem letzten Start: das laufende oder letzte Match. */
        fun match(e: List<Eingabe>): List<Eingabe> = e.subList(e.indexOfLast { it.art == Art.START_ICH.nr || it.art == Art.START_GEGNER.nr }.coerceAtLeast(0), e.size).toList()

        /** Der Stand nach jeder Eingabe, gezählt wie in der Zähl-App. null: noch kein Match begonnen, oder sein Anfang fehlt. */
        fun staende(e: List<Eingabe>): List<Match?> {
            var m: Match? = null
            return e.map { x ->
                m = when (Art.von(x.art)) {
                    Art.START_ICH -> Match(REGELN)
                    Art.START_GEGNER -> Match(REGELN.copy(firstServer = 1))
                    Art.PUNKT_ICH -> m?.wenn { point(0, atMs = 1000 * x.zeit) }
                    Art.PUNKT_GEGNER -> m?.wenn { point(1, atMs = 1000 * x.zeit) }
                    Art.FEHLER -> m?.wenn { fault(atMs = 1000 * x.zeit) }
                    Art.ZURUECK -> m?.let { it.undo() ?: it }
                    else -> m
                }
                m
            }
        }

        private inline fun Match.wenn(tu: Match.() -> Match) = if (isOver) this else tu()

        /** Wie der Nutzer spielt: zwei Gewinnsätze, mit Vorteil, Tiebreak bei 6:6. Ich bin Spieler 0. */
        internal val REGELN = MatchConfig(player1 = "Ich", player2 = "Gegner")
    }
}

/** Genauso geschrieben wie an der Uhr (`Zaehler.kurz`), damit sich beides vergleichen lässt. */
internal val Match.kurz: String
    get() = if (isOver) saetze else "$punkte, ${currentGames.p1}:${currentGames.p2}"

internal val Match.punkte: String get() = listOf(0, 1).joinToString(":") { pointLabel(it).replace("AD", "V") }

internal val Match.saetze: String get() = sets.joinToString("  ") { "${it.p1}:${it.p2}" }
