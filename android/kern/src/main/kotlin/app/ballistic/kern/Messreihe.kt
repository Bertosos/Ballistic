package app.ballistic.kern

import java.io.File

/**
 * Mehrere Messungen nacheinander, von denen jede scheitern darf: Dann steht in ihrer Zeile der Grund, und es geht mit der nächsten weiter.
 * Ein Fehler im Treiber des KI-Chips beendet die ganze App. Deshalb steht jede fertige Zeile sofort in [merk], und davor schon, welche
 * Messung läuft. Der nächste Start macht dahinter weiter.
 *
 * kennung: Nur Zeilen derselben Kennung (App-Fassung, Handy) gelten weiter, und nur [GILT_MS] lang. hoechstensMs: Danach kommen nur noch
 * die Messungen dran, die sein müssen.
 */
class Messreihe(private val merk: File, private val kennung: String, private val hoechstensMs: Long, private val uhr: () -> Long = System::currentTimeMillis) {
    class Messung(val titel: String, val muss: Boolean = false, val miss: () -> String)

    /** Zeilen aus einem abgebrochenen Lauf, die weiter gelten; leer: Es beginnt von vorn. */
    val schon = LinkedHashMap<String, String>()

    init {
        val z = if (merk.exists()) merk.readLines() else emptyList()
        val seit = z.getOrNull(1)?.toLongOrNull()
        if (z.firstOrNull() == kennung && seit != null && uhr() - seit in 0..GILT_MS) for (t in z.drop(2)) {
            val (titel, text) = t.split('\t', limit = 2).takeIf { it.size == 2 } ?: continue
            schon[titel] = text // Die fertige Zeile ersetzt den Vermerk, dass die Messung läuft
        }
    }

    /** Alle Zeilen in der Reihenfolge der Messungen. beginnt und fertig: für die Anzeige. */
    fun laufe(messungen: List<Messung>, beginnt: (Int, Messung) -> Unit, fertig: (String) -> Unit): List<String> {
        require(messungen.map { it.titel }.toSet().size == messungen.size) { "Titel doppelt" }
        if (schon.isEmpty()) merk.writeText("$kennung\n${uhr()}\n")
        val start = uhr()
        val aus = messungen.mapIndexed { k, m ->
            val text = schon[m.titel] ?: if (!m.muss && uhr() - start > hoechstensMs) "ausgelassen, damit es nicht zu lange dauert" else {
                beginnt(k, m)
                vermerke(m.titel, ABGESTUERZT)
                val t = try { m.miss() } catch (t: Throwable) { "geht nicht: ${(t.message ?: t.toString()).take(300)}" }
                t.replace(Regex("\\s+"), " ").also { vermerke(m.titel, it); fertig(it) }
            }
            "${m.titel}: $text"
        }
        merk.delete()
        return aus
    }

    private fun vermerke(titel: String, text: String) = java.io.FileOutputStream(merk, true).use { it.write("$titel\t$text\n".toByteArray()); it.fd.sync() }

    companion object {
        const val ABGESTUERZT = "geht nicht: Die App wurde dabei beendet"
        const val GILT_MS = 3_600_000L
    }
}
