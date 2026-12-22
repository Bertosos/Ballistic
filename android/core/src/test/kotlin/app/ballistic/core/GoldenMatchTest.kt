package app.ballistic.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parität mit Python: spielt die von `python/tools/export_golden_matches.py` erzeugten
 * Matches nach und vergleicht jeden Zwischenstand und die Statistik.
 */
class GoldenMatchTest {
    private val matches = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/golden_matches.json")).readText(),
    ).jsonArray.map { it.jsonObject }

    @Test
    fun `jeder Zwischenstand stimmt mit Python ueberein`() {
        var steps = 0
        matches.forEachIndexed { i, golden ->
            play(golden) { k, expected, m ->
                assertEquals(expected, state(m), "Match $i, Eingabe $k")
                steps++
            }
        }
        assertTrue(steps > 2000, "nur $steps Eingaben geprüft")
    }

    @Test
    fun `Statistik stimmt mit Python ueberein`() {
        matches.forEachIndexed { i, golden ->
            val m = play(golden)
            assertEquals(golden.int("winner"), m.winner)
            for ((key, setNo) in listOf("match" to null, "set1" to 1)) {
                val expected = golden.obj("stats").obj(key)
                val actual = MatchStats.of(m, setNo)
                val where = "Match $i, $key"
                assertEquals(expected.int("points"), actual.pointsPlayed, where)
                assertEquals(expected.int("longest"), actual.longestRally, where)
                expected.getValue("players").jsonArray.forEachIndexed { p, e ->
                    comparePlayer(e.jsonObject, actual[p], "$where, Spieler $p")
                }
            }
        }
    }

    @Test
    fun `gespeichertes Match laesst sich verlustfrei laden`() {
        for (golden in matches) {
            val m = play(golden)
            val saved = SavedMatch("id", 1_000, m.config, m.actions)
            val loaded = SavedMatch.decode(saved.encode())
            assertEquals(saved, loaded)
            val replayed = loaded.toMatch()
            assertEquals(m.points, replayed.points)
            assertEquals(m.games, replayed.games)
            assertEquals(m.setResults, replayed.setResults)
            // Rückgängig muss auch nach dem Laden bis zum Anfang funktionieren
            assertEquals(m.actions.size, generateSequence(replayed) { it.undo() }.count() - 1)
        }
    }

    private fun play(golden: JsonObject, check: (Int, String, Match) -> Unit = { _, _, _ -> }): Match {
        var m = Match(Json.decodeFromJsonElement<MatchConfig>(golden.getValue("config")))
        golden.getValue("steps").jsonArray.forEachIndexed { k, element ->
            val step = element.jsonObject
            m = when (step.str("do")) {
                "undo" -> checkNotNull(m.undo())
                "fault" -> m.fault()
                else -> m.point(
                    winner = step.int("winner"),
                    end = Json.decodeFromJsonElement(step.getValue("end")),
                    shots = step["shots"]?.jsonArray?.map { shot(it.jsonArray) }.orEmpty(),
                    netApproach = step["net"]?.jsonArray?.map { it.jsonPrimitive.boolean } ?: PointRecord.NO_NET,
                )
            }
            check(k, step.str("state"), m)
        }
        return m
    }

    /** Gleiches Format wie `state()` in export_golden_matches.py. */
    private fun state(m: Match): String {
        val flags = listOf(
            m.isBreakPoint, m.isSetPointFor(0), m.isSetPointFor(1),
            m.isMatchPointFor(0), m.isMatchPointFor(1), m.inTiebreak,
        ).joinToString("") { if (it) "1" else "0" }
        val side = if (m.serveSide == CourtHalf.DEUCE) "d" else "a"
        val serve = if (m.isOver) "-" else "${m.server}${m.serveNumber}$side"
        return "${m.scoreText()} # $serve ${m.nearPlayer} $flags"
    }

    private fun shot(a: JsonArray) = Shot(
        player = a[0].jsonPrimitive.int,
        stroke = Json.decodeFromJsonElement(a[1]),
        spin = Json.decodeFromJsonElement(a[2]),
        speedKmh = a[3].doubleOrNull(),
        bounceX = a[4].doubleOrNull(),
        bounceY = a[4].doubleOrNull()?.let { 5.0 },
        result = a[4].doubleOrNull()?.let { "in" },
    )

    private fun comparePlayer(e: JsonObject, a: PlayerStats, where: String) {
        fun ratio(r: Ratio) = listOf(r.num, r.den)
        fun ints(j: JsonElement) = j.jsonArray.map { it.jsonPrimitive.int }
        val ratios = mapOf(
            "first_serve_in" to a.firstServeIn,
            "first_serve_points_won" to a.firstServePointsWon,
            "second_serve_points_won" to a.secondServePointsWon,
            "break_points_saved" to a.breakPointsSaved,
            "service_games_won" to a.serviceGamesWon,
            "service_points_won" to a.servicePointsWon,
            "first_serve_return_points_won" to a.firstServeReturnPointsWon,
            "second_serve_return_points_won" to a.secondServeReturnPointsWon,
            "break_points_converted" to a.breakPointsConverted,
            "return_games_won" to a.returnGamesWon,
            "return_points_won" to a.returnPointsWon,
            "total_points_won" to a.totalPointsWon,
            "net_points_won" to a.netPointsWon,
        )
        ratios.forEach { (name, r) -> assertEquals(ints(e.getValue(name)), ratio(r), "$where: $name") }
        val counts = mapOf(
            "aces" to a.aces,
            "double_faults" to a.doubleFaults,
            "winners" to a.winners,
            "unforced_errors" to a.unforcedErrors,
            "forced_errors" to a.forcedErrors,
            "max_points_in_row" to a.maxPointsInRow,
        )
        counts.forEach { (name, n) -> assertEquals(e.int(name), n, "$where: $name") }
        val speeds = mapOf(
            "first_serve_speed" to a.firstServeSpeed,
            "second_serve_speed" to a.secondServeSpeed,
            "forehand_speed" to a.forehandSpeed,
            "backhand_speed" to a.backhandSpeed,
        )
        speeds.forEach { (name, s) ->
            assertEquals(e.getValue(name).jsonArray.map { it.jsonPrimitive.double }, s.values, "$where: $name")
        }
        assertEquals(e.getValue("rally").jsonArray.map(::ints), a.rallyPointsWon.values.map(::ratio), "$where: rally")
        assertEquals(counts(e.obj("strokes")), a.strokes.mapKeys { (k, _) ->
            "${k.first.name.lowercase()}/${k.second.name.lowercase()}"
        }, "$where: strokes")
        assertEquals(counts(e.obj("placement")), a.servePlacement.mapKeys { (k, _) ->
            "${k.first.name.lowercase()}/${if (k.second == ServeZone.T) "T" else k.second.name.lowercase()}"
        }, "$where: placement")
    }

    private fun counts(o: JsonObject): Map<String, Int> = o.mapValues { it.value.jsonPrimitive.int }
    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.content
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
    private fun JsonObject.obj(key: String) = getValue(key).jsonObject
    private fun JsonElement.doubleOrNull() = if (this is JsonNull) null else jsonPrimitive.double
}
