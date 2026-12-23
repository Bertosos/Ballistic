package app.ballistic.core

/**
 * Ansagen für die Sprachausgabe. Wer mit dem Fernauslöser vom Platz aus zählt, sieht
 * das Handy nicht und braucht eine Rückmeldung. Wie beim Schiedsrichter steht der
 * Punktestand des Aufschlägers vorn.
 */
object Announcer {
    /** Ansage nach einer Eingabe, [before] ist der Stand davor. */
    fun afterInput(before: Match, now: Match): String {
        if (now.points.size == before.points.size) return "Fehler. Zweiter Aufschlag."
        val parts = mutableListOf<String>()
        if (now.points.last().end == PointEnd.DOUBLE_FAULT) parts += "Doppelfehler."
        parts += when {
            now.isOver -> matchWon(now)
            now.sets.size > before.sets.size -> setWon(now)
            now.games.size > before.games.size -> "Spiel ${now.config.name(now.games.last().winner)}. ${games(now)}"
            else -> score(now)
        }
        if (!now.isOver) {
            if (now.inTiebreak && !before.inTiebreak) parts += if (now.isMatchTiebreak) "Match-Tiebreak." else "Tiebreak."
            if (now.nearPlayer != before.nearPlayer) parts += "Seitenwechsel."
        }
        return parts.joinToString(" ")
    }

    fun afterUndo(now: Match): String =
        "Zurückgenommen. " + if (now.serveNumber == 2) "${score(now)} Zweiter Aufschlag." else score(now)

    /** Aktueller Stand im Spiel, zwischen zwei Spielen der Spielstand. */
    fun score(m: Match): String {
        val a = m.currentPoints[m.server]
        val b = m.currentPoints[m.receiver]
        if (a == 0 && b == 0) return games(m)
        if (m.inTiebreak) {
            if (a == b) return "$a beide."
            val leader = if (a > b) m.server else m.receiver
            return "${maxOf(a, b)} zu ${minOf(a, b)} für ${m.config.name(leader)}."
        }
        if (a >= 3 && b >= 3) {
            if (a != b) return "Vorteil ${m.config.name(if (a > b) m.server else m.receiver)}."
            return if (m.config.noAd) "40 beide. Entscheidungspunkt." else "Einstand."
        }
        return if (a == b) "${WORDS[a]} beide." else "${WORDS[a]} ${WORDS[b]}."
    }

    private fun games(m: Match): String {
        val (a, b) = m.currentGames
        if (a == b) return if (a == 0) "Null beide." else "$a beide."
        return "${m.config.name(if (a > b) 0 else 1)} führt ${maxOf(a, b)} zu ${minOf(a, b)}."
    }

    private fun setWon(m: Match): String {
        val set = m.setResults.last()
        return "Spiel und Satz ${m.config.name(set.winner)}, ${setText(set, set.winner)}."
    }

    private fun matchWon(m: Match): String {
        val w = checkNotNull(m.winner)
        return "Spiel, Satz und Sieg ${m.config.name(w)}. " + m.setResults.joinToString(", ") { setText(it, w) } + "."
    }

    private fun setText(set: SetResult, first: Int): String {
        val score = if (set.isMatchTiebreak) checkNotNull(set.tiebreak) else set.games
        return "${score[first]} zu ${score[1 - first]}"
    }

    private val WORDS = listOf("Null", "15", "30", "40")
}
