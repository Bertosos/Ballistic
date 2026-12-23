package app.ballistic.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Regel für den entscheidenden Satz. */
@Serializable
enum class FinalSetMode {
    /** 6:6 -> Tiebreak wie in den anderen Sätzen */
    @SerialName("tiebreak") TIEBREAK,

    /** statt des letzten Satzes ein Match-Tiebreak (meist bis 10) */
    @SerialName("match_tiebreak") MATCH_TIEBREAK,

    /** kein Tiebreak, weiterspielen bis zwei Spiele Vorsprung */
    @SerialName("advantage") ADVANTAGE,
}

/** Wie ein Punkt endete. */
@Serializable
enum class PointEnd {
    @SerialName("ace") ACE,
    @SerialName("double_fault") DOUBLE_FAULT,

    /** Aufschlag berührt, aber nicht zurückgespielt */
    @SerialName("service_winner") SERVICE_WINNER,

    /** Der Gewinner des Punkts schlägt einen Winner */
    @SerialName("winner") WINNER,

    /** Der Verlierer macht einen leichten Fehler */
    @SerialName("unforced_error") UNFORCED_ERROR,

    /** Der Verlierer macht unter Druck einen Fehler */
    @SerialName("forced_error") FORCED_ERROR,
    @SerialName("unknown") UNKNOWN,
}

@Serializable
enum class Stroke {
    @SerialName("serve") SERVE,
    @SerialName("forehand") FOREHAND,
    @SerialName("backhand") BACKHAND,
    @SerialName("volley") VOLLEY,
    @SerialName("smash") SMASH,
    @SerialName("unknown") UNKNOWN,
}

@Serializable
enum class Spin {
    @SerialName("topspin") TOPSPIN,
    @SerialName("slice") SLICE,
    @SerialName("flat") FLAT,
    @SerialName("unknown") UNKNOWN,
}

@Serializable
data class Shot(
    val player: Int,
    val stroke: Stroke = Stroke.UNKNOWN,
    val spin: Spin = Spin.UNKNOWN,
    val speedKmh: Double? = null,
    val bounceX: Double? = null,
    val bounceY: Double? = null,
    /** "in", "out" oder "net" */
    val result: String? = null,
    val timeS: Double? = null,
)

@Serializable
data class MatchConfig(
    val bestOf: Int = 3,
    val gamesPerSet: Int = 6,
    /** Tiebreak bei tiebreakAt:tiebreakAt */
    val tiebreakAt: Int = 6,
    val tiebreakPoints: Int = 7,
    val finalSet: FinalSetMode = FinalSetMode.TIEBREAK,
    /** Punkte im Match-Tiebreak */
    val finalSetTiebreakPoints: Int = 10,
    val noAd: Boolean = false,
    val firstServer: Int = 0,
    /** Seite des ersten Aufschlägers, gesehen von der fest stehenden Kamera */
    val firstServerSide: Side = Side.NEAR,
    val player1: String = "Spieler 1",
    val player2: String = "Spieler 2",
) {
    val setsToWin: Int get() = bestOf / 2 + 1

    fun name(player: Int): String = if (player == 0) player1 else player2
}

data class PointRecord(
    val index: Int,
    /** 1-basiert */
    val setNo: Int,
    /** 1-basiert innerhalb des Satzes */
    val gameNo: Int,
    val server: Int,
    /** 1 oder 2 (Doppelfehler: 2) */
    val serveNumber: Int,
    val serveSide: CourtHalf,
    val serverSide: Side,
    val winner: Int,
    val end: PointEnd,
    val isTiebreak: Boolean,
    /** vor dem Punkt: Der Rückschläger hätte mit Punktgewinn gebreakt */
    val isBreakPoint: Boolean,
    val isSetPoint: Boolean,
    val isMatchPoint: Boolean,
    val scoreBefore: String,
    /** Schläge inkl. gültigem Aufschlag, 0 = unbekannt */
    val rallyLength: Int,
    val shots: List<Shot> = emptyList(),
    /** Fehler-Aufschlag, falls der Punkt über den 2. Aufschlag ging */
    val firstServeShot: Shot? = null,
    val netApproach: List<Boolean> = NO_NET,
    val atMs: Long? = null,
) {
    val receiver: Int get() = 1 - server

    companion object {
        val NO_NET = listOf(false, false)
    }
}

data class GameRecord(
    val setNo: Int,
    val gameNo: Int,
    val server: Int,
    val winner: Int,
    val isTiebreak: Boolean,
    /** Punktestand am Ende (im Tiebreak: Tiebreak-Punkte) */
    val points: Score,
)

/** Ergebnis je Spieler (Spiele, Punkte, Sätze). */
data class Score(val p1: Int, val p2: Int) {
    operator fun get(player: Int): Int = if (player == 0) p1 else p2
    val sum: Int get() = p1 + p2

    fun plus1(player: Int): Score = if (player == 0) copy(p1 = p1 + 1) else copy(p2 = p2 + 1)

    companion object {
        val ZERO = Score(0, 0)
    }
}

/** Abgeschlossener Satz; [tiebreak] enthält die Tiebreak-Punkte, falls es einen gab. */
data class SetResult(val games: Score, val tiebreak: Score?, val isMatchTiebreak: Boolean) {
    val winner: Int get() = if (games.p1 > games.p2) 0 else 1
}

/** Eine Eingabe. Ein Match ist vollständig durch Konfiguration + Eingaben beschrieben. */
@Serializable
sealed interface MatchAction {
    val atMs: Long?

    @Serializable
    @SerialName("fault")
    data class Fault(val shot: Shot? = null, override val atMs: Long? = null) : MatchAction

    @Serializable
    @SerialName("point")
    data class Point(
        val winner: Int,
        val end: PointEnd = PointEnd.UNKNOWN,
        /** null = aus [shots] bzw. [end] ableiten */
        val rallyLength: Int? = null,
        val shots: List<Shot> = emptyList(),
        val netApproach: List<Boolean> = PointRecord.NO_NET,
        override val atMs: Long? = null,
    ) : MatchAction
}

/**
 * Tennis-Zählung als Zustandsmaschine (Port von `python/ballistic/scoring.py`).
 *
 * Unveränderlich: Jede Eingabe liefert ein neues [Match], [undo] gibt das vorherige
 * zurück. Gespeichert werden nur [config] und [actions]; [replay] stellt daraus alles
 * wieder her – auch die Möglichkeit, nach einem App-Neustart rückgängig zu machen.
 *
 * Spieler sind 0 und 1. Seiten (near/far) beziehen sich auf die feste Kamera;
 * Seitenwechsel werden nach den ITF-Regeln mitgeführt.
 */
class Match private constructor(
    val config: MatchConfig,
    private val s: State,
    private val previous: Match?,
    private val action: MatchAction?,
) {
    private data class State(
        val sets: List<Score> = emptyList(),
        val games: Score = Score.ZERO,
        val points: Score = Score.ZERO,
        val inTiebreak: Boolean = false,
        val tiebreakFirstServer: Int,
        /** Aufschläger des aktuellen (Nicht-Tiebreak-)Spiels */
        val gameServer: Int,
        val serveNumber: Int = 1,
        val pendingFault: Shot? = null,
        val nearPlayer: Int,
        val winner: Int? = null,
        val pointsLog: List<PointRecord> = emptyList(),
        val gamesLog: List<GameRecord> = emptyList(),
        val setsWon: Score = Score.ZERO,
    )

    constructor(config: MatchConfig = MatchConfig()) : this(
        config,
        State(
            tiebreakFirstServer = config.firstServer,
            gameServer = config.firstServer,
            nearPlayer = if (config.firstServerSide == Side.NEAR) config.firstServer else 1 - config.firstServer,
            inTiebreak = config.bestOf == 1 && config.finalSet == FinalSetMode.MATCH_TIEBREAK,
        ),
        null,
        null,
    )

    // ---------------------------------------------------------------- Status
    val points: List<PointRecord> get() = s.pointsLog
    val games: List<GameRecord> get() = s.gamesLog

    /** Spiele je abgeschlossenem Satz */
    val sets: List<Score> get() = s.sets
    val setsWon: Score get() = s.setsWon

    /** Spiele im laufenden Satz */
    val currentGames: Score get() = s.games

    /** Punkte im laufenden Spiel bzw. Tiebreak (roh, nicht 15/30/40) */
    val currentPoints: Score get() = s.points
    val winner: Int? get() = s.winner
    val isOver: Boolean get() = s.winner != null
    val setNo: Int get() = s.sets.size + 1
    val isFinalSet: Boolean get() = setNo == config.bestOf
    val isMatchTiebreak: Boolean get() = isFinalSet && config.finalSet == FinalSetMode.MATCH_TIEBREAK
    val inTiebreak: Boolean get() = s.inTiebreak
    val serveNumber: Int get() = s.serveNumber
    val nearPlayer: Int get() = s.nearPlayer
    val canUndo: Boolean get() = previous != null

    fun sideOf(player: Int): Side = if (player == s.nearPlayer) Side.NEAR else Side.FAR

    val server: Int
        get() {
            if (!s.inTiebreak) return s.gameServer
            // Aufschlagfolge im Tiebreak: A BB AA BB ...
            return if (((s.points.sum + 1) / 2) % 2 == 0) s.tiebreakFirstServer else 1 - s.tiebreakFirstServer
        }

    val receiver: Int get() = 1 - server

    /**
     * Von welcher Hälfte aufgeschlagen wird. Beim No-Ad-Entscheidungspunkt wählt
     * eigentlich der Rückschläger; angenommen wird die Standardseite.
     */
    val serveSide: CourtHalf get() = if (s.points.sum % 2 == 0) CourtHalf.DEUCE else CourtHalf.AD

    /** Platzseite, auf der der Aufschlag landen muss. */
    val targetSide: Side get() = sideOf(receiver)

    val setResults: List<SetResult>
        get() = s.sets.mapIndexed { i, games ->
            val tiebreak = s.gamesLog.lastOrNull { it.setNo == i + 1 && it.isTiebreak }?.points
            SetResult(games, tiebreak, tiebreak != null && games.sum == 1)
        }

    /** Alle Eingaben seit Spielbeginn (zum Speichern). */
    val actions: List<MatchAction>
        get() = generateSequence(this) { it.previous }.mapNotNull { it.action }.toList().asReversed()

    // -------------------------------------------------------- Punktsituation
    private fun winsGameWithNextPoint(p: Int): Boolean {
        val a = s.points[p] + 1
        val b = s.points[1 - p]
        return when {
            s.inTiebreak -> a >= tiebreakTarget && a - b >= 2
            config.noAd -> a >= 4
            else -> a >= 4 && a - b >= 2
        }
    }

    private val tiebreakTarget: Int
        get() = if (isMatchTiebreak) config.finalSetTiebreakPoints else config.tiebreakPoints

    private fun winsSetWithGame(p: Int): Boolean {
        if (s.inTiebreak || isMatchTiebreak) return true
        val a = s.games[p] + 1
        return a >= config.gamesPerSet && a - s.games[1 - p] >= 2
    }

    fun isGamePointFor(p: Int): Boolean = !isOver && winsGameWithNextPoint(p)
    val isBreakPoint: Boolean get() = !s.inTiebreak && isGamePointFor(receiver)
    fun isSetPointFor(p: Int): Boolean = isGamePointFor(p) && winsSetWithGame(p)
    fun isMatchPointFor(p: Int): Boolean = isSetPointFor(p) && s.setsWon[p] + 1 >= config.setsToWin

    // --------------------------------------------------------------- Anzeige
    fun pointScoreText(): String {
        val (a, b) = s.points
        if (s.inTiebreak) return "$a-$b"
        if (a >= 3 && b >= 3) {
            if (a == b) return if (config.noAd) "40-40" else "Einstand"
            return "Vorteil ${config.name(if (a > b) 0 else 1)}"
        }
        return "${POINT_NAMES[minOf(a, 3)]}-${POINT_NAMES[minOf(b, 3)]}"
    }

    /** Punkte eines Spielers für die Anzeigetafel: "0".."40", "AD" oder Tiebreak-Punkte. */
    fun pointLabel(player: Int): String {
        val a = s.points[player]
        val b = s.points[1 - player]
        return when {
            s.inTiebreak -> "$a"
            a > 3 && a > b -> "AD"
            else -> POINT_NAMES[minOf(a, 3)]
        }
    }

    fun scoreText(): String {
        val done = s.sets.map { "${it.p1}-${it.p2}" }
        if (isOver) return done.joinToString(" ")
        return (done + "${s.games.p1}-${s.games.p2}").joinToString(" ") + " | " + pointScoreText()
    }

    // -------------------------------------------------------------- Eingaben
    /** Letzte Eingabe zurücknehmen; null, wenn es keine gibt. */
    fun undo(): Match? = previous

    /** Fehlaufschlag. Beim zweiten: Doppelfehler -> Punkt für den Rückschläger. */
    fun fault(shot: Shot? = null, atMs: Long? = null): Match {
        requireRunning()
        val action = MatchAction.Fault(shot, atMs)
        if (s.serveNumber == 1) {
            val next = s.copy(serveNumber = 2, pendingFault = shot ?: Shot(server, Stroke.SERVE))
            return Match(config, next, this, action)
        }
        return award(MatchAction.Point(receiver, PointEnd.DOUBLE_FAULT, rallyLength = 0, atMs = atMs), action)
    }

    fun point(
        winner: Int,
        end: PointEnd = PointEnd.UNKNOWN,
        rallyLength: Int? = null,
        shots: List<Shot> = emptyList(),
        netApproach: List<Boolean> = PointRecord.NO_NET,
        atMs: Long? = null,
    ): Match {
        val action = MatchAction.Point(winner, end, rallyLength, shots, netApproach, atMs)
        return award(action, action)
    }

    /**
     * Trägt nach, wie der letzte Punkt endete. So wird beim Zählen nie auf die
     * Angabe gewartet: erst der Punkt, dann – wenn man mag – die Art.
     */
    fun annotateLastPoint(end: PointEnd): Match {
        val last = action as? MatchAction.Point ?: error("Letzte Eingabe war kein Punkt")
        return checkNotNull(previous).apply(last.copy(end = end))
    }

    /** Mögliche Angaben zum letzten Punkt; leer, wenn es nichts nachzutragen gibt. */
    val annotationOptions: List<PointEnd>
        get() {
            if (action !is MatchAction.Point) return emptyList()
            val last = s.pointsLog.last()
            val always = listOf(PointEnd.WINNER, PointEnd.UNFORCED_ERROR, PointEnd.FORCED_ERROR)
            return if (last.winner == last.server) listOf(PointEnd.ACE, PointEnd.SERVICE_WINNER) + always else always
        }

    fun apply(action: MatchAction): Match = when (action) {
        is MatchAction.Fault -> fault(action.shot, action.atMs)
        is MatchAction.Point -> award(action, action)
    }

    // ---------------------------------------------------------------- intern
    private fun requireRunning() = check(!isOver) { "Match ist beendet" }

    private fun award(p: MatchAction.Point, action: MatchAction): Match {
        requireRunning()
        val server = server
        require(p.winner == 0 || p.winner == 1) { "winner muss 0 oder 1 sein" }
        require(p.end !in SERVER_ONLY || p.winner == server) { "Ass/Service-Winner gewinnt immer der Aufschläger" }
        require(p.end != PointEnd.DOUBLE_FAULT || p.winner != server) { "Doppelfehler gewinnt immer der Rückschläger" }
        val record = PointRecord(
            index = s.pointsLog.size,
            setNo = setNo,
            gameNo = s.games.sum + 1,
            server = server,
            serveNumber = if (p.end == PointEnd.DOUBLE_FAULT) 2 else s.serveNumber,
            serveSide = serveSide,
            serverSide = sideOf(server),
            winner = p.winner,
            end = p.end,
            isTiebreak = s.inTiebreak,
            isBreakPoint = isBreakPoint,
            isSetPoint = isSetPointFor(0) || isSetPointFor(1),
            isMatchPoint = isMatchPointFor(0) || isMatchPointFor(1),
            scoreBefore = scoreText(),
            rallyLength = p.rallyLength
                ?: p.shots.size.takeIf { it > 0 }
                ?: if (p.end == PointEnd.ACE) 1 else 0,
            shots = p.shots,
            firstServeShot = s.pendingFault,
            netApproach = p.netApproach,
            atMs = p.atMs,
        )
        val logged = s.copy(pointsLog = s.pointsLog + record, serveNumber = 1, pendingFault = null)
        return Match(config, advance(logged, p.winner), this, action)
    }

    private fun advance(logged: State, p: Int): State {
        val points = s.points.plus1(p)
        if (!winsGameWithNextPoint(p)) {
            val swap = s.inTiebreak && points.sum % 6 == 0
            return logged.copy(points = points, nearPlayer = swapIf(swap))
        }
        // Spiel gewonnen
        val serverOfGame = if (s.inTiebreak) s.tiebreakFirstServer else s.gameServer
        val setWon = winsSetWithGame(p)
        val games = s.games.plus1(p)
        val next = logged.copy(
            games = games,
            points = Score.ZERO,
            gamesLog = s.gamesLog + GameRecord(setNo, s.games.sum + 1, serverOfGame, p, s.inTiebreak, points),
            // Auch nach dem Tiebreak: Wer dort zuerst rückschlug, schlägt jetzt auf.
            gameServer = 1 - serverOfGame,
            inTiebreak = false,
            nearPlayer = swapIf(games.sum % 2 == 1),
        )
        if (!setWon) {
            val tiebreak = games.p1 == config.tiebreakAt && games.p2 == config.tiebreakAt &&
                !(isFinalSet && config.finalSet == FinalSetMode.ADVANTAGE)
            return if (tiebreak) next.startTiebreak() else next
        }
        val setsWon = s.setsWon.plus1(p)
        val afterSet = next.copy(sets = s.sets + games, setsWon = setsWon, games = Score.ZERO)
        return when {
            setsWon[p] >= config.setsToWin -> afterSet.copy(winner = p)
            afterSet.sets.size + 1 == config.bestOf && config.finalSet == FinalSetMode.MATCH_TIEBREAK ->
                afterSet.startTiebreak()
            else -> afterSet
        }
    }

    private fun State.startTiebreak() = copy(inTiebreak = true, tiebreakFirstServer = gameServer)

    private fun swapIf(swap: Boolean): Int = if (swap) 1 - s.nearPlayer else s.nearPlayer

    companion object {
        private val POINT_NAMES = listOf("0", "15", "30", "40")
        private val SERVER_ONLY = setOf(PointEnd.ACE, PointEnd.SERVICE_WINNER)

        fun replay(config: MatchConfig, actions: List<MatchAction>): Match =
            actions.fold(Match(config)) { match, action -> match.apply(action) }
    }
}
