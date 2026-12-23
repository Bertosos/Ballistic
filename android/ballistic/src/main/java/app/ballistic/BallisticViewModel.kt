package app.ballistic

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.ballistic.core.Announcer
import app.ballistic.core.Match
import app.ballistic.core.MatchConfig
import app.ballistic.core.PointEnd
import app.ballistic.core.RemoteCommand
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data object Setup : Screen
    data class Play(val id: String) : Screen
    data class Stats(val id: String) : Screen
}

/** Zählen vom Platz aus: Fernauslöser und Ansage. */
data class CourtsideOptions(val remote: Boolean = false, val announce: Boolean = false)

class BallisticViewModel(app: Application) : AndroidViewModel(app) {
    private val store = MatchStore(File(app.filesDir, "matches"))
    private val prefs = app.getSharedPreferences("ballistic", Context.MODE_PRIVATE)

    /** null, solange noch geladen wird */
    var matches by mutableStateOf<List<MatchEntry>?>(null)
        private set
    var unreadable by mutableStateOf(0)
        private set
    var options by mutableStateOf(
        CourtsideOptions(prefs.getBoolean(KEY_REMOTE, false), prefs.getBoolean(KEY_ANNOUNCE, false)),
    )
        private set

    private var backStack by mutableStateOf<List<Screen>>(listOf(Screen.Home))
    val screen: Screen get() = backStack.last()

    /** Wird von der Activity gesetzt, spricht nur bei eingeschalteter Ansage. */
    var speaker: ((String) -> Unit)? = null

    private var lastInputMs = -DOUBLE_TAP_MS

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { store.load() }
            matches = loaded.entries
            unreadable = loaded.unreadable
        }
    }

    // ------------------------------------------------------------ Navigation
    fun open(screen: Screen) {
        backStack = backStack + screen
    }

    /** false, wenn es kein Zurück gibt (dann schließt das System die App). */
    fun back(): Boolean {
        if (backStack.size == 1) return false
        backStack = backStack.dropLast(1)
        return true
    }

    fun entry(id: String): MatchEntry? = matches?.firstOrNull { it.id == id }

    // --------------------------------------------------------------- Matches
    /** Vorbelegung für das nächste Match: Namen und Regeln vom letzten. */
    val lastConfig: MatchConfig? get() = matches?.firstOrNull()?.match?.config

    fun start(config: MatchConfig) {
        val entry = MatchEntry(UUID.randomUUID().toString(), System.currentTimeMillis(), Match(config))
        store.save(entry)
        matches = listOf(entry) + matches.orEmpty()
        backStack = listOf(Screen.Home, Screen.Play(entry.id))
    }

    fun delete(id: String) {
        store.delete(id)
        matches = matches?.filterNot { it.id == id }
        backStack = listOf(Screen.Home)
    }

    private fun update(id: String, change: (Match) -> Match?) {
        val old = entry(id) ?: return
        val match = change(old.match) ?: return
        val new = old.copy(match = match)
        store.save(new)
        matches = matches?.map { if (it.id == id) new else it }
    }

    // --------------------------------------------------------------- Zählen
    fun point(id: String, player: Int) = input(id) { it.point(player, atMs = System.currentTimeMillis()) }

    fun fault(id: String) = input(id) { it.fault(atMs = System.currentTimeMillis()) }

    fun undo(id: String) = update(id) { m -> m.undo()?.also { say(Announcer.afterUndo(it)) } }

    /** Nochmal dieselbe Angabe antippen nimmt sie zurück. */
    fun annotate(id: String, end: PointEnd) = update(id) { m ->
        if (m.annotationOptions.isEmpty()) null
        else m.annotateLastPoint(if (m.points.last().end == end) PointEnd.UNKNOWN else end)
    }

    private fun input(id: String, change: (Match) -> Match) = update(id) { m ->
        // Doppeltipper: Zwei Punkte innerhalb einer halben Sekunde gibt es nicht.
        val now = SystemClock.elapsedRealtime()
        if (m.isOver || now - lastInputMs < DOUBLE_TAP_MS) return@update null
        lastInputMs = now
        change(m).also { say(Announcer.afterInput(m, it)) }
    }

    fun remote(command: RemoteCommand) {
        val id = (screen as? Screen.Play)?.id ?: return
        when (command) {
            RemoteCommand.POINT_PLAYER1 -> point(id, 0)
            RemoteCommand.POINT_PLAYER2 -> point(id, 1)
            RemoteCommand.FAULT -> fault(id)
            RemoteCommand.UNDO -> undo(id)
        }
    }

    /** Lautstärketasten nur abfangen, während wirklich gezählt wird. */
    val remoteActive: Boolean get() = options.remote && screen is Screen.Play

    fun updateOptions(new: CourtsideOptions) {
        options = new
        prefs.edit().putBoolean(KEY_REMOTE, new.remote).putBoolean(KEY_ANNOUNCE, new.announce).apply()
    }

    private fun say(text: String) {
        if (options.announce) speaker?.invoke(text)
    }

    private companion object {
        const val DOUBLE_TAP_MS = 500L
        const val KEY_REMOTE = "remote"
        const val KEY_ANNOUNCE = "announce"
    }
}
