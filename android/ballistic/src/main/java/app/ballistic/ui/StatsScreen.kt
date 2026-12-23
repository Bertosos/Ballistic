package app.ballistic.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Rect as UiRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ballistic.MatchEntry
import app.ballistic.R
import app.ballistic.core.GameRecord
import app.ballistic.core.Match
import app.ballistic.core.MatchStats
import app.ballistic.core.PointEnd
import app.ballistic.core.PointRecord
import app.ballistic.core.StatRow
import app.ballistic.core.groups
import app.ballistic.core.pointLead
import app.ballistic.core.shareText
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private enum class StatsTab(val title: String) { NUMBERS("Zahlen"), GAMES("Spiele") }

@Composable
fun StatsScreen(entry: MatchEntry, onBack: () -> Unit, onDelete: () -> Unit) {
    val match = entry.match
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(StatsTab.NUMBERS) }
    /** 0 = ganzes Match */
    var setNo by rememberSaveable { mutableIntStateOf(0) }
    val playedSets = match.points.maxOfOrNull { it.setNo } ?: 0

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar("Statistik", onBack) {
            IconAction(R.drawable.ic_share, "Teilen", {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, match.shareText())
                context.startActivity(Intent.createChooser(send, "Statistik teilen"))
            })
            IconAction(R.drawable.ic_delete, "Match löschen", { confirmDelete = true })
        }
        LazyColumn(
            Modifier.weight(1f).contentWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Scoreboard(match)
                        Text(
                            "${formatDate(entry.startedAtMs)} · ${formatDuration(entry.lastInputMs - entry.startedAtMs)}",
                            Modifier.padding(top = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (match.points.isEmpty()) {
                item {
                    Text(
                        "Noch kein Punkt gespielt.",
                        Modifier.padding(4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@LazyColumn
            }
            item { Segmented(StatsTab.entries.map { it to it.title }, tab, { tab = it }) }
            if (playedSets > 1) {
                item {
                    val options = listOf(0 to "Gesamt") + (1..playedSets).map { it to "Satz $it" }
                    Segmented(options, setNo, { setNo = it })
                }
            }
            val filter = setNo.takeIf { it > 0 }
            when (tab) {
                StatsTab.NUMBERS -> {
                    item { LeadChart(match, filter) }
                    val stats = MatchStats.of(match, filter)
                    items(stats.groups(), key = { it.title }) { group ->
                        Panel(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Text(group.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                if (group.title == "Winner und Fehler" && stats.annotatedPoints < stats.pointsPlayed) {
                                    Text(
                                        "Art angegeben bei ${stats.annotatedPoints} von ${stats.pointsPlayed} Punkten.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                for (row in group.rows) ComparisonRow(row, match)
                            }
                        }
                    }
                }
                StatsTab.GAMES -> items(match.gameFlow(filter), key = { "${it.setNo}-${it.gameNo}" }) { GameCard(match, it) }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Match löschen?") },
            text = { Text("Spielstand und Statistik sind danach weg.") },
            confirmButton = { TextButton({ confirmDelete = false; onDelete() }) { Text("Löschen") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Behalten") } },
        )
    }
}

/**
 * Eine Zeile Statistik: Werte außen, dazwischen zwei Balken, die von der Mitte nach
 * außen wachsen. Anteile füllen eine Spur von 0 bis 100 %, Mengen sind auf den
 * größeren der beiden Werte bezogen.
 */
@Composable
private fun ComparisonRow(row: StatRow, match: Match) {
    val colors = LocalCourtColors.current
    val scheme = MaterialTheme.colorScheme
    val (a, b) = row.values
    val largest = if (a.isShare) 1.0 else max(a.amount ?: 0.0, b.amount ?: 0.0)
    val spoken = "${row.label}: ${match.config.player1} ${a.text}, ${match.config.player2} ${b.text}"
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = spoken }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatNumber(a.text, a.detail, row.isBetter(0), Alignment.Start, Modifier.weight(0.9f))
            Text(
                row.label,
                Modifier.weight(1.6f),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            StatNumber(b.text, b.detail, row.isBetter(1), Alignment.End, Modifier.weight(0.9f))
        }
        Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp)) {
            val gap = 1.dp.toPx() // zusammen 2 dp Luft in der Mitte
            val half = size.width / 2 - gap
            val radius = CornerRadius(size.height / 2)
            listOf(a, b).forEachIndexed { player, value ->
                fun bar(share: Double) = Path().apply {
                    val w = (half * share).toFloat()
                    val rect = if (player == 0) UiRect(half - w, 0f, half, size.height)
                    else UiRect(half + 2 * gap, 0f, half + 2 * gap + w, size.height)
                    addRoundRect(
                        if (player == 0) RoundRect(rect, topLeft = radius, bottomLeft = radius)
                        else RoundRect(rect, topRight = radius, bottomRight = radius),
                    )
                }
                if (value.isShare) drawPath(bar(1.0), colors.players[player].copy(alpha = 0.18f))
                val share = if (largest > 0) value.amount.orZero() / largest else 0.0
                if (share > 0) drawPath(bar(share), colors.players[player])
            }
        }
    }
}

private fun Double?.orZero() = this ?: 0.0

@Composable
private fun StatNumber(text: String, detail: String?, strong: Boolean, align: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier, horizontalAlignment = align) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
        )
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Punktevorsprung im Verlauf: oberhalb der Mitte führt Spieler 1, unterhalb Spieler 2. */
@Composable
private fun LeadChart(match: Match, setNo: Int?) {
    val colors = LocalCourtColors.current
    val scheme = MaterialTheme.colorScheme
    val points = match.points.filter { setNo == null || it.setNo == setNo }
    val all = match.pointLead()
    // Je Satz beginnt der Vorsprung wieder bei 0
    val offset = points.firstOrNull()?.let { all[it.index] } ?: 0
    val lead = listOf(0) + points.map { all[it.index + 1] - offset }
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    var selected by remember(setNo, points.size) { mutableStateOf<Int?>(null) }
    val limit = max(4, lead.maxOf { abs(it) })

    fun describe(i: Int): String {
        val value = lead[i]
        val who = when {
            value > 0 -> "${match.config.player1} +$value"
            value < 0 -> "${match.config.player2} +${-value}"
            else -> "ausgeglichen"
        }
        if (i == 0) return who
        val p = points[i - 1]
        return "Satz ${p.setNo}, Spiel ${p.gameNo}, Punkt ${match.config.name(p.winner)}: $who"
    }

    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("Punktevorsprung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                selected?.let(::describe) ?: "Am Ende ${describeEnd(match, lead.last())}. Tippen oder ziehen zeigt einzelne Punkte.",
                Modifier.padding(top = 2.dp, bottom = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                minLines = 2,
            )
            LeadLabel(0, match)
            Canvas(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).height(132.dp)
                    .semantics { contentDescription = "Punktevorsprung, am Ende ${describeEnd(match, lead.last())}" }
                    .pointerInput(lead) {
                        fun pick(x: Float) {
                            selected = (x / size.width * (lead.size - 1)).roundToInt().coerceIn(0, lead.size - 1)
                        }
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            pick(down.position.x)
                            horizontalDrag(down.id) { pick(it.position.x); it.consume() }
                        }
                    },
            ) {
                val inset = 6.dp.toPx() // Platz für den Endpunkt
                val width = size.width - inset
                val mid = size.height / 2
                fun x(i: Int) = if (lead.size == 1) 0f else width * i / (lead.size - 1)
                fun y(v: Int) = mid - (mid - inset) * v / limit

                // Satzgrenzen mit Beschriftung, dann die Nulllinie
                points.forEachIndexed { i, p ->
                    if (i > 0 && p.setNo != points[i - 1].setNo) {
                        drawLine(colors.grid, Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx())
                        val text = measurer.measure("Satz ${p.setNo}", labelStyle)
                        // Knapp vor dem rechten Rand ist kein Platz mehr
                        if (x(i) + text.size.width + 6.dp.toPx() < size.width) {
                            drawText(text, topLeft = Offset(x(i) + 6.dp.toPx(), 0f))
                        }
                    }
                }
                drawLine(scheme.outline, Offset(0f, mid), Offset(size.width, mid), 1.dp.toPx())

                val line = Path().apply {
                    moveTo(x(0), y(lead[0]))
                    for (i in 1 until lead.size) lineTo(x(i), y(lead[i]))
                }
                val area = Path().apply {
                    addPath(line)
                    lineTo(x(lead.size - 1), mid)
                    lineTo(x(0), mid)
                    close()
                }
                val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                clipRect(bottom = mid) {
                    drawPath(area, colors.players[0].copy(alpha = 0.16f))
                    drawPath(line, colors.players[0], style = stroke)
                }
                clipRect(top = mid) {
                    drawPath(area, colors.players[1].copy(alpha = 0.16f))
                    drawPath(line, colors.players[1], style = stroke)
                }
                val i = selected ?: (lead.size - 1)
                if (selected != null) {
                    drawLine(scheme.onSurfaceVariant, Offset(x(i), 0f), Offset(x(i), size.height), 1.dp.toPx())
                }
                val dot = Offset(x(i), y(lead[i]))
                drawCircle(scheme.surfaceContainer, 6.dp.toPx(), dot)
                val color = if (lead[i] == 0) scheme.onSurfaceVariant else colors.players[if (lead[i] > 0) 0 else 1]
                drawCircle(color, 4.dp.toPx(), dot)
            }
            LeadLabel(1, match)
        }
    }
}

private fun describeEnd(match: Match, lead: Int) = when {
    lead > 0 -> "$lead Punkte mehr für ${match.config.player1}"
    lead < 0 -> "${-lead} Punkte mehr für ${match.config.player2}"
    else -> "gleich viele Punkte"
}

@Composable
private fun LeadLabel(player: Int, match: Match) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayerDot(player)
        Text(
            "${match.config.name(player)} vorn",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Ein Spiel mit allen Punkten; [result] fehlt beim laufenden Spiel. */
private class GameFlow(val setNo: Int, val gameNo: Int, val points: List<PointRecord>, val result: GameRecord?, val games: String)

/** Neueste zuerst, damit man das laufende Spiel nicht suchen muss. */
private fun Match.gameFlow(setNo: Int?): List<GameFlow> {
    val won = intArrayOf(0, 0)
    var set = 0
    return points.groupBy { it.setNo to it.gameNo }.map { (key, pts) ->
        if (key.first != set) {
            set = key.first
            won.fill(0)
        }
        val result = games.firstOrNull { it.setNo == key.first && it.gameNo == key.second }
        if (result != null) won[result.winner]++
        GameFlow(key.first, key.second, pts, result, "${won[0]}:${won[1]}")
    }.filter { setNo == null || it.setNo == setNo }.asReversed()
}

@Composable
private fun GameCard(match: Match, game: GameFlow) {
    val scheme = MaterialTheme.colorScheme
    val result = game.result
    val server = match.config.name(result?.server ?: match.server)
    val title = when {
        result == null -> "Läuft, ${match.pointScoreText().replace('-', ':')}"
        result.isTiebreak -> "Tiebreak ${match.config.name(result.winner)} ${result.points.p1}:${result.points.p2}"
        result.winner != result.server -> "Break ${match.config.name(result.winner)}"
        else -> "Spiel ${match.config.name(result.winner)}"
    }
    val notes = game.points.filter { it.end != PointEnd.UNKNOWN }.groupingBy { it.end }.eachCount()
        .map { (end, n) -> if (n == 1) end.label else "$n× ${end.label}" }
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (result?.isTiebreak == true) "Satz ${game.setNo}" else "Satz ${game.setNo} · Aufschlag $server",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                }
                Text(game.games, style = MaterialTheme.typography.titleLarge.merge(TabularNumbers), fontWeight = FontWeight.Bold)
            }
            PointLanes(match, game.points, Modifier.padding(top = 10.dp))
            if (notes.isNotEmpty()) {
                Text(
                    notes.joinToString(", "),
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Punktfolge in zwei Spuren: oben die Punkte von Spieler 1, unten die von Spieler 2. */
@Composable
private fun PointLanes(match: Match, points: List<PointRecord>, modifier: Modifier) {
    val colors = LocalCourtColors.current
    val won = List(2) { p -> points.count { it.winner == p } }
    val spoken = "Punkte: ${match.config.player1} ${won[0]}, ${match.config.player2} ${won[1]}"
    Canvas(modifier.fillMaxWidth().height(32.dp).semantics { contentDescription = spoken }) {
        val radius = 4.5.dp.toPx()
        val lanes = listOf(radius + 2.dp.toPx(), size.height - radius - 2.dp.toPx())
        // Lange Spiele enger setzen statt über den Rand hinaus
        val step = minOf(18.dp.toPx(), (size.width - 2 * radius) / max(1, points.size - 1))
        for (lane in lanes) {
            drawLine(colors.grid, Offset(0f, lane), Offset(size.width, lane), 1.dp.toPx())
        }
        points.forEachIndexed { i, p -> drawCircle(colors.players[p.winner], radius, Offset(radius + i * step, lanes[p.winner])) }
    }
}
