package app.ballistic

import app.ballistic.core.Match
import app.ballistic.core.SavedMatch
import java.io.File

/** Ein Match samt Kopfdaten, wie es die Oberfläche braucht. */
data class MatchEntry(val id: String, val startedAtMs: Long, val match: Match) {
    val lastInputMs: Long get() = match.actions.lastOrNull()?.atMs ?: startedAtMs
}

/** Speichert jedes Match als eigene JSON-Datei. */
class MatchStore(private val dir: File) {
    class Loaded(val entries: List<MatchEntry>, val unreadable: Int)

    /** Alle Matches, neueste zuerst. Unlesbare Dateien bleiben liegen und werden nur gezählt. */
    fun load(): Loaded {
        val files = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        val entries = files.mapNotNull { file ->
            runCatching { SavedMatch.decode(file.readText()).let { MatchEntry(it.id, it.startedAtMs, it.toMatch()) } }
                .getOrNull()
        }
        return Loaded(entries.sortedByDescending { it.startedAtMs }, files.size - entries.size)
    }

    /** Erst danebenschreiben, dann umbenennen: Ein Absturz lässt nie eine halbe Datei zurück. */
    fun save(entry: MatchEntry) {
        dir.mkdirs()
        val text = SavedMatch(entry.id, entry.startedAtMs, entry.match.config, entry.match.actions).encode()
        val tmp = File(dir, "${entry.id}.tmp")
        tmp.writeText(text)
        check(tmp.renameTo(file(entry.id))) { "Match konnte nicht gespeichert werden" }
    }

    fun delete(id: String) {
        file(id).delete()
    }

    private fun file(id: String) = File(dir, "$id.json")
}
