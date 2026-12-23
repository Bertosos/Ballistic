package app.ballistic.core

import java.util.Locale

/** Treffer von Versuchen, z. B. 1. Aufschläge im Feld. */
data class Ratio(val num: Int = 0, val den: Int = 0) {
    val pct: Double? get() = if (den > 0) 100.0 * num / den else null

    fun add(hit: Boolean) = Ratio(num + if (hit) 1 else 0, den + 1)

    override fun toString() = pct?.let { String.format(Locale.GERMANY, "%.0f %% (%d/%d)", it, num, den) } ?: "–"
}

data class SpeedStat(val values: List<Double> = emptyList()) {
    val max: Double? get() = values.maxOrNull()
    val avg: Double? get() = if (values.isEmpty()) null else values.average()

    fun add(kmh: Double) = SpeedStat(values + kmh)

    override fun toString() =
        if (values.isEmpty()) "–" else String.format(Locale.GERMANY, "Ø %.0f / max %.0f km/h", avg, max)
}

/** Ballwechsel-Längen wie bei der ATP. */
enum class RallyBucket(val label: String, val range: IntRange) {
    SHORT("0–4", 0..4),
    MEDIUM("5–8", 5..8),
    LONG("9+", 9..Int.MAX_VALUE);

    companion object {
        fun of(length: Int): RallyBucket = entries.first { length in it.range }
    }
}

class PlayerStats(val name: String) {
    // Aufschlag
    var aces = 0; internal set
    var doubleFaults = 0; internal set
    var firstServeIn = Ratio(); internal set
    var firstServePointsWon = Ratio(); internal set
    var secondServePointsWon = Ratio(); internal set
    var breakPointsSaved = Ratio(); internal set
    var serviceGamesWon = Ratio(); internal set
    var servicePointsWon = Ratio(); internal set

    // Return
    var firstServeReturnPointsWon = Ratio(); internal set
    var secondServeReturnPointsWon = Ratio(); internal set
    var breakPointsConverted = Ratio(); internal set
    var returnGamesWon = Ratio(); internal set
    var returnPointsWon = Ratio(); internal set

    // Allgemein
    var totalPointsWon = Ratio(); internal set
    var winners = 0; internal set
    var unforcedErrors = 0; internal set
    var forcedErrors = 0; internal set
    var netPointsWon = Ratio(); internal set
    val rallyPointsWon: MutableMap<RallyBucket, Ratio> =
        RallyBucket.entries.associateWith { Ratio() }.toMutableMap()
    var maxPointsInRow = 0; internal set

    // Tempo und Schläge (aus der Videoauswertung)
    var firstServeSpeed = SpeedStat(); internal set
    var secondServeSpeed = SpeedStat(); internal set
    var forehandSpeed = SpeedStat(); internal set
    var backhandSpeed = SpeedStat(); internal set
    val strokes = mutableMapOf<Pair<Stroke, Spin>, Int>()
    val servePlacement = mutableMapOf<Pair<CourtHalf, ServeZone>, Int>()

    val fastestServeKmh: Double? get() = (firstServeSpeed.values + secondServeSpeed.values).maxOrNull()
}

/** ATP-ähnliche Statistik aus dem Punkt-Protokoll (Port von `python/ballistic/stats.py`). */
class MatchStats(val players: List<PlayerStats>, val pointsPlayed: Int, val longestRally: Int, val annotatedPoints: Int) {
    operator fun get(player: Int): PlayerStats = players[player]

    companion object {
        /** [setNo] = null: ganzes Match. */
        fun of(match: Match, setNo: Int? = null): MatchStats {
            val points = match.points.filter { setNo == null || it.setNo == setNo }
            val games = match.games.filter { setNo == null || it.setNo == setNo }
            val ps = listOf(PlayerStats(match.config.player1), PlayerStats(match.config.player2))
            val streak = intArrayOf(0, 0)

            for (pt in points) {
                val w = pt.winner
                val srvWon = w == pt.server
                val srv = ps[pt.server]
                val rcv = ps[pt.receiver]
                val first = pt.serveNumber == 1

                srv.firstServeIn = srv.firstServeIn.add(first)
                srv.servicePointsWon = srv.servicePointsWon.add(srvWon)
                rcv.returnPointsWon = rcv.returnPointsWon.add(!srvWon)
                if (first) {
                    srv.firstServePointsWon = srv.firstServePointsWon.add(srvWon)
                    rcv.firstServeReturnPointsWon = rcv.firstServeReturnPointsWon.add(!srvWon)
                } else {
                    srv.secondServePointsWon = srv.secondServePointsWon.add(srvWon)
                    rcv.secondServeReturnPointsWon = rcv.secondServeReturnPointsWon.add(!srvWon)
                }
                if (pt.isBreakPoint) {
                    srv.breakPointsSaved = srv.breakPointsSaved.add(srvWon)
                    rcv.breakPointsConverted = rcv.breakPointsConverted.add(!srvWon)
                }

                val won = ps[w]
                val lost = ps[1 - w]
                when (pt.end) {
                    PointEnd.ACE -> srv.aces++
                    PointEnd.DOUBLE_FAULT -> srv.doubleFaults++
                    PointEnd.WINNER -> won.winners++
                    PointEnd.UNFORCED_ERROR -> lost.unforcedErrors++
                    PointEnd.FORCED_ERROR -> lost.forcedErrors++
                    PointEnd.SERVICE_WINNER, PointEnd.UNKNOWN -> Unit
                }
                val bucket = RallyBucket.of(pt.rallyLength)
                for (p in 0..1) {
                    ps[p].totalPointsWon = ps[p].totalPointsWon.add(p == w)
                    ps[p].rallyPointsWon[bucket] = ps[p].rallyPointsWon.getValue(bucket).add(p == w)
                    if (pt.netApproach[p]) ps[p].netPointsWon = ps[p].netPointsWon.add(p == w)
                }
                streak[w]++
                streak[1 - w] = 0
                won.maxPointsInRow = maxOf(won.maxPointsInRow, streak[w])
                addShots(pt, ps)
            }

            for (g in games) {
                if (g.isTiebreak) continue // die ATP zählt Tiebreaks nicht als Aufschlagspiel
                val held = g.winner == g.server
                ps[g.server].let { it.serviceGamesWon = it.serviceGamesWon.add(held) }
                ps[1 - g.server].let { it.returnGamesWon = it.returnGamesWon.add(!held) }
            }
            return MatchStats(
                ps,
                pointsPlayed = points.size,
                longestRally = points.maxOfOrNull { it.rallyLength } ?: 0,
                annotatedPoints = points.count { it.end != PointEnd.UNKNOWN },
            )
        }

        private fun addShots(pt: PointRecord, ps: List<PlayerStats>) {
            val srv = ps[pt.server]
            pt.firstServeShot?.speedKmh?.let { srv.firstServeSpeed = srv.firstServeSpeed.add(it) }
            pt.shots.forEachIndexed { i, shot ->
                val p = ps[shot.player]
                p.strokes.merge(shot.stroke to shot.spin, 1, Int::plus)
                val kmh = shot.speedKmh
                if (i == 0 && shot.stroke == Stroke.SERVE) {
                    if (kmh != null) {
                        if (pt.serveNumber == 1) srv.firstServeSpeed = srv.firstServeSpeed.add(kmh)
                        else srv.secondServeSpeed = srv.secondServeSpeed.add(kmh)
                    }
                    if (shot.bounceX != null && (shot.result == null || shot.result == "in")) {
                        srv.servePlacement.merge(pt.serveSide to Court.serveZone(shot.bounceX), 1, Int::plus)
                    }
                } else if (kmh != null) {
                    if (shot.stroke == Stroke.FOREHAND) p.forehandSpeed = p.forehandSpeed.add(kmh)
                    if (shot.stroke == Stroke.BACKHAND) p.backhandSpeed = p.backhandSpeed.add(kmh)
                }
            }
        }
    }
}

/**
 * Wert einer Statistikzeile. [amount] ist die Balkenlänge: bei [isShare] ein Anteil
 * 0..1 am Möglichen, sonst eine Menge, die nur im Vergleich beider Spieler zählt.
 */
data class StatValue(val text: String, val detail: String?, val amount: Double?, val isShare: Boolean)

data class StatRow(val label: String, val values: List<StatValue>, val moreIsBetter: Boolean = true) {
    val hasData: Boolean get() = values.any { it.amount != null }

    /** Hat [player] den besseren Wert? Bei Gleichstand beide, ohne Angabe keiner. */
    fun isBetter(player: Int): Boolean {
        val own = values[player].amount ?: return false
        val other = values[1 - player].amount ?: return true
        return if (moreIsBetter) own >= other else own <= other
    }
}

data class StatGroup(val title: String, val rows: List<StatRow>)

/** Statistik gruppiert zum Anzeigen und Teilen; Zeilen ohne jede Angabe entfallen. */
fun MatchStats.groups(): List<StatGroup> {
    fun ratio(label: String, get: (PlayerStats) -> Ratio) = StatRow(label, players.map { p ->
        val r = get(p)
        val pct = r.pct
        if (pct == null) StatValue("–", null, null, true)
        else StatValue(String.format(Locale.GERMANY, "%.0f %%", pct), "${r.num}/${r.den}", pct / 100, true)
    })
    fun count(label: String, moreIsBetter: Boolean = true, get: (PlayerStats) -> Int) =
        StatRow(label, players.map { StatValue("${get(it)}", null, get(it).toDouble(), false) }, moreIsBetter)
    fun kmh(label: String, get: (PlayerStats) -> Double?) = StatRow(label, players.map { p ->
        val v = get(p)
        StatValue(v?.let { String.format(Locale.GERMANY, "%.0f km/h", it) } ?: "–", null, v, false)
    })

    val groups = mutableListOf(
        StatGroup(
            "Aufschlag",
            listOf(
                count("Asse") { it.aces },
                count("Doppelfehler", moreIsBetter = false) { it.doubleFaults },
                ratio("1. Aufschlag im Feld") { it.firstServeIn },
                ratio("Punkte mit 1. Aufschlag") { it.firstServePointsWon },
                ratio("Punkte mit 2. Aufschlag") { it.secondServePointsWon },
                ratio("Breakbälle abgewehrt") { it.breakPointsSaved },
                ratio("Aufschlagspiele gewonnen") { it.serviceGamesWon },
            ),
        ),
        StatGroup(
            "Return",
            listOf(
                ratio("Punkte gegen 1. Aufschlag") { it.firstServeReturnPointsWon },
                ratio("Punkte gegen 2. Aufschlag") { it.secondServeReturnPointsWon },
                ratio("Breakbälle genutzt") { it.breakPointsConverted },
                ratio("Returnspiele gewonnen") { it.returnGamesWon },
            ),
        ),
        StatGroup(
            "Punkte",
            listOf(
                ratio("Punkte gewonnen") { it.totalPointsWon },
                count("Längste Punkteserie") { it.maxPointsInRow },
                ratio("Netzpunkte gewonnen") { it.netPointsWon },
            ),
        ),
    )
    // Ohne eine einzige Angabe wären Winner und Fehler lauter Nullen, die wie Messwerte aussehen.
    if (annotatedPoints > 0) {
        groups += StatGroup(
            "Winner und Fehler",
            listOf(
                count("Winner") { it.winners },
                count("Leichte Fehler", moreIsBetter = false) { it.unforcedErrors },
                count("Erzwungene Fehler", moreIsBetter = false) { it.forcedErrors },
            ),
        )
    }
    // Längen > 1 gibt es nur, wenn sie gezählt wurden (Ass = 1, unbekannt = 0).
    if (longestRally > 1) {
        groups += StatGroup(
            "Ballwechsel",
            RallyBucket.entries.map { b -> ratio("${b.label} Schläge") { it.rallyPointsWon.getValue(b) } },
        )
    }
    groups += StatGroup(
        "Tempo",
        listOf(
            kmh("Schnellster Aufschlag") { it.fastestServeKmh },
            kmh("1. Aufschlag Ø") { it.firstServeSpeed.avg },
            kmh("2. Aufschlag Ø") { it.secondServeSpeed.avg },
            kmh("Vorhand Ø") { it.forehandSpeed.avg },
            kmh("Rückhand Ø") { it.backhandSpeed.avg },
        ),
    )
    return groups.map { g -> g.copy(rows = g.rows.filter { it.hasData }) }.filter { it.rows.isNotEmpty() }
}

/** Vorsprung an gewonnenen Punkten nach jedem Punkt (> 0: Spieler 1 vorn), beginnend mit 0. */
fun Match.pointLead(): List<Int> = points.runningFold(0) { lead, p -> if (p.winner == 0) lead + 1 else lead - 1 }

/** Ergebnis und Statistik als Text, z. B. zum Teilen im Messenger. */
fun Match.shareText(): String = buildString {
    val names = "${config.player1} – ${config.player2}"
    appendLine(names)
    appendLine(resultText())
    for (group in MatchStats.of(this@shareText).groups()) {
        appendLine()
        appendLine(group.title)
        for (row in group.rows) {
            val (a, b) = row.values.map { v -> if (v.detail == null) v.text else "${v.text} (${v.detail})" }
            appendLine("${row.label}: $a – $b")
        }
    }
}.trimEnd()

/** Satzergebnisse wie auf dem Spielbericht, z. B. "6:4 6:7 (5) 10:8"; laufendes Match mit aktuellem Stand. */
fun Match.resultText(): String {
    val done = setResults.map { r ->
        val tb = r.tiebreak
        when {
            tb == null -> "${r.games.p1}:${r.games.p2}"
            r.isMatchTiebreak -> "${tb.p1}:${tb.p2}"
            else -> "${r.games.p1}:${r.games.p2} (${minOf(tb.p1, tb.p2)})"
        }
    }
    if (isOver) return done.joinToString(" ")
    val running = if (isMatchTiebreak) "" else "${currentGames.p1}:${currentGames.p2}, "
    return (done + (running + pointScoreText().replace('-', ':'))).joinToString(" ")
}
