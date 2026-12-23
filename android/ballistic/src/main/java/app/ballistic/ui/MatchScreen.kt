package app.ballistic.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import app.ballistic.CourtsideOptions
import app.ballistic.R
import app.ballistic.core.Match
import app.ballistic.core.PointEnd
import app.ballistic.core.resultText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchScreen(
    match: Match,
    options: CourtsideOptions,
    onOptions: (CourtsideOptions) -> Unit,
    onPoint: (Int) -> Unit,
    onFault: () -> Unit,
    onUndo: () -> Unit,
    onAnnotate: (PointEnd) -> Unit,
    onStats: () -> Unit,
    onBack: () -> Unit,
) {
    var showOptions by remember { mutableStateOf(false) }
    val title = when {
        match.isOver -> "Endstand"
        match.isMatchTiebreak -> "Match-Tiebreak"
        match.inTiebreak -> "Satz ${match.setNo}, Tiebreak"
        else -> "Satz ${match.setNo}"
    }
    val bar = @Composable {
        TopBar(title, onBack) {
            val active = options.remote || options.announce
            IconAction(
                R.drawable.ic_volume, "Fernauslöser und Ansage", { showOptions = true },
                tint = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            IconAction(R.drawable.ic_stats, "Statistik", onStats)
        }
    }
    val board = @Composable {
        Panel(Modifier.fillMaxWidth()) {
            Scoreboard(match, Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
    val court = @Composable { modifier: Modifier ->
        Box(modifier.clip(MaterialTheme.shapes.medium)) {
            CourtView(match, topInset = 38.dp)
            Situation(match, Modifier.align(Alignment.TopStart).padding(8.dp))
        }
    }
    val input = @Composable { modifier: Modifier ->
        if (match.isOver) MatchOver(match, onStats, modifier)
        else Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (player in 0..1) PointButton(match, player) { onPoint(player) }
        }
    }
    val controls = @Composable {
        AnnotationBar(match, onAnnotate)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!match.isOver) {
                WideAction(if (match.serveNumber == 1) "1. Aufschlag aus" else "Doppelfehler", null, onClick = onFault)
            }
            WideAction("Zurück", R.drawable.ic_undo, enabled = match.canUndo, onClick = onUndo)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        if (maxWidth > maxHeight) {
            Column(Modifier.fillMaxSize().padding(bottom = 10.dp)) {
                bar()
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(0.42f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        board()
                        court(Modifier.weight(1f).fillMaxWidth())
                    }
                    Column(Modifier.weight(0.58f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        input(Modifier.weight(1f).fillMaxWidth())
                        controls()
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                bar()
                board()
                court(Modifier.weight(0.42f).fillMaxWidth())
                input(Modifier.weight(0.58f).fillMaxWidth())
                controls()
            }
        }
    }

    if (showOptions) {
        ModalBottomSheet(onDismissRequest = { showOptions = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                SectionTitle("Vom Platz aus zählen", Modifier.padding(horizontal = 12.dp))
                CourtsideSettings(options, match.config.player1 to match.config.player2, onOptions)
            }
        }
    }
}

/** Große Fläche je Spieler: zeigt die Punkte und zählt beim Antippen einen dazu. */
@Composable
private fun RowScope.PointButton(match: Match, player: Int, onPoint: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val color = LocalCourtColors.current.players[player]
    val name = match.config.name(player)
    val label = match.pointLabel(player)
    val tap = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onPoint()
    }
    Box(
        Modifier.weight(1f).fillMaxHeight().clip(MaterialTheme.shapes.large).background(color)
            .clickable(onClick = tap)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = "Punkt für $name, Stand $label"
                onClick { tap(); true }
            },
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                // So groß wie möglich: Der Stand soll auch aus ein paar Metern lesbar sein.
                val height = min(maxHeight * 0.85f, maxWidth * if (label == "AD") 0.66f else 0.78f)
                val size = with(LocalDensity.current) { height.toSp() }
                AnimatedContent(label, label = "Punkte") {
                    Text(
                        it, maxLines = 1, softWrap = false, color = Color.White,
                        style = TextStyle(fontSize = size, lineHeight = size, fontWeight = FontWeight.Black),
                    )
                }
            }
            Text("Punkt", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

/** Was gerade auf dem Spiel steht, und ob vor dem Punkt die Seiten gewechselt werden. */
@Composable
private fun Situation(match: Match, modifier: Modifier) {
    if (match.isOver) return
    val player = (0..1).firstOrNull { match.isMatchPointFor(it) }
        ?: (0..1).firstOrNull { match.isSetPointFor(it) }
        ?: match.receiver.takeIf { match.isBreakPoint }
    val text = when {
        player == null -> null
        match.isMatchPointFor(player) -> "Matchball"
        match.isSetPointFor(player) -> "Satzball"
        else -> "Breakball"
    }
    val changeEnds = match.serveNumber == 1 && match.undo()?.let { it.nearPlayer != match.nearPlayer } == true
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (changeEnds) Tag("Seitenwechsel", null)
        if (player != null && text != null) Tag("$text ${match.config.name(player)}", player)
    }
}

@Composable
private fun Tag(text: String, player: Int?) {
    Row(
        Modifier.background(Color(0xE60C1216), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (player != null) PlayerDot(player)
        Text(text, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Freiwillig: Wie endete der letzte Punkt? Der Punkt selbst ist da schon gezählt. */
@Composable
private fun AnnotationBar(match: Match, onAnnotate: (PointEnd) -> Unit) {
    val options = match.annotationOptions
    // Feste Höhe, damit die Punktflächen beim Zählen nicht springen
    Row(
        Modifier.fillMaxWidth().height(48.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (options.isEmpty()) {
            Text(
                when {
                    match.isOver -> ""
                    match.serveNumber == 2 -> "Zweiter Aufschlag ${match.config.name(match.server)}"
                    else -> "Tippe auf den Spieler, der den Punkt gewinnt."
                },
                Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Row
        }
        val last = match.points.last()
        for (end in options) {
            FilterChip(
                last.end == end, { onAnnotate(end) }, { Text(end.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

val PointEnd.label: String
    get() = when (this) {
        PointEnd.ACE -> "Ass"
        PointEnd.DOUBLE_FAULT -> "Doppelfehler"
        PointEnd.SERVICE_WINNER -> "Service-Winner"
        PointEnd.WINNER -> "Winner"
        PointEnd.UNFORCED_ERROR -> "Leichter Fehler"
        PointEnd.FORCED_ERROR -> "Erzwungener Fehler"
        PointEnd.UNKNOWN -> "Ohne Angabe"
    }

@Composable
private fun RowScope.WideAction(text: String, icon: Int?, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(
        onClick,
        Modifier.weight(1f).heightIn(min = 56.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
    ) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.padding(end = 8.dp).size(20.dp))
        Text(text, style = MaterialTheme.typography.titleSmall, maxLines = 1)
    }
}

@Composable
private fun MatchOver(match: Match, onStats: () -> Unit, modifier: Modifier) {
    val winner = checkNotNull(match.winner)
    Column(
        modifier.clip(MaterialTheme.shapes.large).background(LocalCourtColors.current.players[winner]).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Spiel, Satz und Sieg", style = MaterialTheme.typography.titleMedium, color = Color.White)
        Text(
            match.config.name(winner), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black,
            color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(match.resultText(), style = MaterialTheme.typography.titleLarge, color = Color.White)
        Button(
            onStats, Modifier.padding(top = 8.dp), shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF14181A)),
        ) { Text("Statistik ansehen") }
    }
}
