package app.ballistic.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ballistic.CourtsideOptions
import app.ballistic.R
import app.ballistic.core.Match

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconAction(R.drawable.ic_back, "Zurück", onBack)
        Text(
            title,
            Modifier.weight(1f).padding(start = if (onBack == null) 4.dp else 8.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

@Composable
fun IconAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit, tint: Color? = null) {
    IconButton(onClick) {
        Icon(painterResource(icon), label, tint = tint ?: MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier.clip(shape).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        content = content,
    )
}

@Composable
fun PlayerDot(player: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).background(LocalCourtColors.current.players[player], CircleShape))
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 4.dp, bottom = 8.dp),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

/**
 * Anzeigetafel: je Spieler eine Zeile mit den Spielen aller Sätze. Gewonnene Sätze
 * sind hell, verlorene gedämpft, der laufende Satz ist hinterlegt.
 */
@Composable
fun Scoreboard(match: Match, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (player in 0..1) {
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    PlayerDot(player)
                    Text(
                        match.config.name(player),
                        Modifier.padding(start = 10.dp).weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (match.winner == player) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!match.isOver && match.server == player) ServeBadge(match.serveNumber)
                }
                for (set in match.setResults) {
                    val score = if (set.isMatchTiebreak) checkNotNull(set.tiebreak) else set.games
                    val loserTiebreak = set.tiebreak
                        ?.takeIf { !set.isMatchTiebreak && set.winner != player }?.get(player)
                    SetCell("${score[player]}", won = set.winner == player, superscript = loserTiebreak)
                }
                if (!match.isOver && !match.isMatchTiebreak) {
                    SetCell("${match.currentGames[player]}", won = true, current = true)
                }
            }
        }
    }
}

@Composable
private fun SetCell(text: String, won: Boolean, current: Boolean = false, superscript: Int? = null) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .padding(start = 4.dp)
            .background(if (current) scheme.surfaceContainerHighest else Color.Transparent, RoundedCornerShape(8.dp))
            .size(width = 36.dp, height = 36.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text,
            Modifier.align(Alignment.CenterVertically),
            style = MaterialTheme.typography.titleLarge.merge(TabularNumbers),
            fontWeight = if (won) FontWeight.Bold else FontWeight.Normal,
            color = if (won) scheme.onSurface else scheme.onSurfaceVariant,
        )
        if (superscript != null) {
            Text(
                "$superscript",
                Modifier.padding(start = 1.dp, top = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/** Gelber Ball beim Aufschläger, beim zweiten Aufschlag mit einer „2.“ daneben. */
@Composable
private fun ServeBadge(serveNumber: Int) {
    Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        BallMark()
        if (serveNumber == 2) {
            Text(
                "2.",
                Modifier.padding(start = 6.dp).semantics { contentDescription = "Zweiter Aufschlag" },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** Dunkler Rand, damit der gelbe Ball auch auf hellem Grund zu sehen ist. */
@Composable
fun BallMark(modifier: Modifier = Modifier) {
    Box(
        modifier.size(12.dp).background(Color(0xFF5C6B12), CircleShape).padding(1.dp)
            .background(LocalCourtColors.current.ball, CircleShape),
    )
}

/** Auswahl zwischen wenigen gleichrangigen Möglichkeiten. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().background(scheme.surfaceContainerHigh, RoundedCornerShape(14.dp)).padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for ((value, label) in options) {
            val on = value == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (on) scheme.primary else Color.Transparent)
                    .selectable(on, role = Role.RadioButton) { onSelect(value) }
                    .heightIn(min = 44.dp).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) scheme.onPrimary else scheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SwitchRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                description,
                Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked, onCheckedChange = null)
    }
}

/** Einstellungen fürs Zählen vom Platz aus, beim Anlegen und während des Matches. */
@Composable
fun CourtsideSettings(options: CourtsideOptions, names: Pair<String, String>, onChange: (CourtsideOptions) -> Unit) {
    Column {
        SwitchRow(
            "Fernauslöser",
            "Bluetooth-Auslöser oder Lautstärketaste: 1× Punkt ${names.first}, 2× Punkt ${names.second}, " +
                "3× Aufschlagfehler, lang drücken nimmt zurück. Lautstärke vorher einstellen.",
            options.remote,
        ) { onChange(options.copy(remote = it)) }
        SwitchRow("Spielstand ansagen", "Das Handy spricht den Stand nach jeder Eingabe.", options.announce) {
            onChange(options.copy(announce = it))
        }
    }
}

val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

/** Breite Bildschirme: Inhalt nicht über die ganze Zeile ziehen. */
fun Modifier.contentWidth(): Modifier = widthIn(max = 640.dp).fillMaxWidth()
