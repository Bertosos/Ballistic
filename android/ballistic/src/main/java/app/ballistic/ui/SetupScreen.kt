package app.ballistic.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.ballistic.CourtsideOptions
import app.ballistic.core.FinalSetMode
import app.ballistic.core.MatchConfig
import app.ballistic.core.Side

/** Übliche Spielformate; alles Weitere (Punkte, Seiten) folgt daraus. */
enum class MatchFormat(val title: String, val description: String, val rules: MatchConfig) {
    CLUB(
        "2 Gewinnsätze mit Match-Tiebreak",
        "Bei 1:1 entscheidet ein Match-Tiebreak bis 10.",
        MatchConfig(bestOf = 3, finalSet = FinalSetMode.MATCH_TIEBREAK),
    ),
    BEST_OF_3(
        "2 Gewinnsätze",
        "Dritter Satz wird ausgespielt, Tiebreak bei 6:6.",
        MatchConfig(bestOf = 3),
    ),
    BEST_OF_5(
        "3 Gewinnsätze",
        "Bis zu fünf Sätze, Tiebreak bei 6:6.",
        MatchConfig(bestOf = 5),
    ),
    ONE_SET(
        "Ein Satz",
        "Bis 6, Tiebreak bei 6:6.",
        MatchConfig(bestOf = 1),
    ),
    SHORT_SETS(
        "Kurzsätze bis 4",
        "2 Gewinnsätze, Tiebreak bei 4:4, bei 1:1 Match-Tiebreak bis 10.",
        MatchConfig(bestOf = 3, gamesPerSet = 4, tiebreakAt = 4, finalSet = FinalSetMode.MATCH_TIEBREAK),
    );

    companion object {
        /** Format mit denselben Regeln; Namen, Aufschlag und No-Ad zählen nicht dazu. */
        fun of(config: MatchConfig): MatchFormat = entries.firstOrNull {
            it.rules.bestOf == config.bestOf && it.rules.gamesPerSet == config.gamesPerSet &&
                it.rules.finalSet == config.finalSet
        } ?: CLUB
    }
}

@Composable
fun SetupScreen(
    last: MatchConfig?,
    options: CourtsideOptions,
    onOptions: (CourtsideOptions) -> Unit,
    onBack: () -> Unit,
    onStart: (MatchConfig) -> Unit,
) {
    val defaults = MatchConfig()
    fun lastName(name: String?, default: String) = name?.takeIf { it != default }.orEmpty()
    var name1 by rememberSaveable { mutableStateOf(lastName(last?.player1, defaults.player1)) }
    var name2 by rememberSaveable { mutableStateOf(lastName(last?.player2, defaults.player2)) }
    var format by rememberSaveable { mutableStateOf(last?.let(MatchFormat::of) ?: MatchFormat.CLUB) }
    var noAd by rememberSaveable { mutableStateOf(last?.noAd ?: false) }
    var firstServer by rememberSaveable { mutableStateOf(0) }
    var side by rememberSaveable { mutableStateOf(Side.NEAR) }
    val shown1 = name1.trim().ifEmpty { defaults.player1 }
    val shown2 = name2.trim().ifEmpty { defaults.player2 }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar("Neues Match", onBack)
        Column(
            Modifier.weight(1f).contentWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NameField(0, name1, defaults.player1, ImeAction.Next) { name1 = it }
                NameField(1, name2, defaults.player2, ImeAction.Done) { name2 = it }
            }
            Column {
                SectionTitle("Wer schlägt zuerst auf?")
                Segmented(listOf(0 to shown1, 1 to shown2), firstServer, { firstServer = it })
                Text(
                    "Steht beim Aufschlag",
                    Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Segmented(listOf(Side.NEAR to "vorn beim Handy", Side.FAR to "auf der anderen Seite"), side, { side = it })
            }
            Column {
                SectionTitle("Spielformat")
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (f in MatchFormat.entries) FormatOption(f, f == format) { format = f }
                }
                Panel(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    SwitchRow("No-Ad", "Bei Einstand entscheidet der nächste Punkt das Spiel.", noAd) { noAd = it }
                }
            }
            Column {
                SectionTitle("Vom Platz aus zählen")
                Panel(Modifier.fillMaxWidth()) { CourtsideSettings(options, shown1 to shown2, onOptions) }
            }
        }
        Box(Modifier.contentWidth().padding(vertical = 12.dp)) {
            Button(
                {
                    onStart(
                        format.rules.copy(
                            noAd = noAd, firstServer = firstServer, firstServerSide = side,
                            player1 = shown1, player2 = shown2,
                        ),
                    )
                },
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = MaterialTheme.shapes.medium,
            ) { Text("Match starten", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun NameField(player: Int, value: String, placeholder: String, ime: ImeAction, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        { onChange(it.take(MAX_NAME)) },
        Modifier.fillMaxWidth(),
        label = { Text(placeholder) },
        leadingIcon = { PlayerDot(player) },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ime),
    )
}

@Composable
private fun FormatOption(format: MatchFormat, selected: Boolean, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        Modifier.fillMaxWidth().clip(shape).selectable(selected, role = Role.RadioButton, onClick = onSelect),
        shape = shape,
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainer,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        border = if (selected) BorderStroke(2.dp, scheme.primary) else null,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(format.title, style = MaterialTheme.typography.titleSmall)
            Text(
                format.description,
                Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
            )
        }
    }
}

private const val MAX_NAME = 24
