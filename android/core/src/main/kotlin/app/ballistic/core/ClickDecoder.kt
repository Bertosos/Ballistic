package app.ballistic.core

/** Was der Fernauslöser bedeutet. */
enum class RemoteCommand { POINT_PLAYER1, POINT_PLAYER2, FAULT, UNDO }

/**
 * Übersetzt einen einzelnen Knopf (Bluetooth-Auslöser, Lautstärketaste) in Befehle:
 * 1x = Punkt Spieler 1, 2x = Punkt Spieler 2, 3x = Aufschlagfehler, lang = rückgängig.
 *
 * Ohne eigene Uhr: Der Aufrufer meldet Zeiten in ms und ruft [onDeadline] auf, sobald
 * [deadline] erreicht ist.
 */
class ClickDecoder(private val clickGapMs: Long = 450, private val longPressMs: Long = 700) {
    private var clicks = 0
    private var pressed = false
    private var lastUp = Long.MIN_VALUE / 2

    /** Nächster Zeitpunkt, zu dem [onDeadline] aufgerufen werden soll. */
    var deadline: Long? = null
        private set

    fun onDown(t: Long) {
        // Manche Auslöser schicken je Druck zwei Tasten (Lauter + Enter): als ein Klick zählen.
        if (pressed || t - lastUp < BOUNCE_MS) return
        pressed = true
        deadline = t + longPressMs
    }

    fun onUp(t: Long) {
        if (!pressed) return
        pressed = false
        lastUp = t
        clicks++
        deadline = t + clickGapMs
    }

    fun onDeadline(t: Long): RemoteCommand? {
        val due = deadline ?: return null
        if (t < due) return null
        val command = when {
            pressed -> RemoteCommand.UNDO
            clicks == 1 -> RemoteCommand.POINT_PLAYER1
            clicks == 2 -> RemoteCommand.POINT_PLAYER2
            clicks == 3 -> RemoteCommand.FAULT
            else -> null
        }
        reset()
        return command
    }

    fun reset() {
        clicks = 0
        pressed = false
        deadline = null
    }

    private companion object {
        const val BOUNCE_MS = 40
    }
}
