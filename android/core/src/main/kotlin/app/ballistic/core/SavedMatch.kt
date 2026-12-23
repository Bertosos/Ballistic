package app.ballistic.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Dateiformat eines Matches: Konfiguration + alle Eingaben, daraus folgt der Rest. */
@Serializable
data class SavedMatch(
    val id: String,
    val startedAtMs: Long,
    val config: MatchConfig,
    val actions: List<MatchAction> = emptyList(),
    val format: Int = FORMAT,
) {
    fun toMatch(): Match = Match.replay(config, actions)

    fun encode(): String = JSON.encodeToString(this)

    companion object {
        const val FORMAT = 1

        // Standardwerte mitschreiben: Ändert sich später eine Vorgabe, bleiben alte Matches gleich.
        private val JSON = Json {
            encodeDefaults = true
            explicitNulls = false
            ignoreUnknownKeys = true
        }

        /** @throws IllegalArgumentException bei unlesbarem Inhalt */
        fun decode(text: String): SavedMatch {
            val saved = JSON.decodeFromString<SavedMatch>(text)
            require(saved.format <= FORMAT) { "Datei stammt aus einer neueren App-Version" }
            return saved
        }
    }
}
