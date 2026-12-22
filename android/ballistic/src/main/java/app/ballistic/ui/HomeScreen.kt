package app.ballistic.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.ballistic.MatchEntry
import app.ballistic.R
import app.ballistic.core.Match
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun HomeScreen(matches: List<MatchEntry>?, unreadable: Int, onNew: () -> Unit, onOpen: (MatchEntry) -> Unit) {
    val (over, running) = matches.orEmpty().partition { it.match.isOver }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.contentWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Header(onNew) }
            if (running.isNotEmpty()) {
                item { SectionTitle("Läuft gerade", Modifier.padding(top = 12.dp)) }
                items(running, key = { it.id }) { MatchCard(it, onOpen) }
            }
            if (over.isNotEmpty()) {
                item { SectionTitle("Gespielt", Modifier.padding(top = 12.dp)) }
                items(over, key = { it.id }) { MatchCard(it, onOpen) }
            }
            if (matches != null && matches.isEmpty()) {
                item {
                    Text(
                        "Noch keine Matches. Leg eins an und zähl mit einem Tipp pro Punkt – " +
                            "die Statistik entsteht nebenbei.",
                        Modifier.padding(4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (unreadable > 0) {
                item {
                    Text(
                        if (unreadable == 1) "1 gespeichertes Match ist nicht lesbar und wird nicht angezeigt."
                        else "$unreadable gespeicherte Matches sind nicht lesbar und werden nicht angezeigt.",
                        Modifier.padding(4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/** Leerer Platz als Titelbild, darunter der wichtigste Knopf. */
@Composable
private fun Header(onNew: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Ballistic",
            Modifier.padding(start = 4.dp, top = 8.dp),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
        )
        CourtView(Match(), Modifier.fillMaxWidth().height(190.dp).clip(MaterialTheme.shapes.large))
        Button(onNew, Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.medium) {
            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(22.dp))
            Text("Neues Match", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun MatchCard(entry: MatchEntry, onOpen: (MatchEntry) -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = { onOpen(entry) }) {
        Column(Modifier.padding(16.dp)) {
            Scoreboard(entry.match)
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                val style = MaterialTheme.typography.bodySmall
                val color = MaterialTheme.colorScheme.onSurfaceVariant
                Text(formatDate(entry.startedAtMs), style = style, color = color)
                Text(
                    if (entry.match.isOver) formatDuration(entry.lastInputMs - entry.startedAtMs)
                    else "Weiterzählen bei ${entry.match.pointScoreText().replace('-', ':')}",
                    style = style,
                    color = color,
                )
            }
        }
    }
}

private val DATE = DateTimeFormatter.ofPattern("EEE, d. MMM yyyy, HH:mm", Locale.GERMAN)

fun formatDate(ms: Long): String = DATE.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

fun formatDuration(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"
}
