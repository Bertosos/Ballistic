package app.ballistic

import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.ballistic.core.FinalSetMode
import app.ballistic.core.Match
import app.ballistic.core.MatchConfig
import app.ballistic.core.PointEnd
import app.ballistic.ui.AppFrame
import app.ballistic.ui.BallisticTheme
import app.ballistic.ui.HomeScreen
import app.ballistic.ui.MatchScreen
import app.ballistic.ui.SetupScreen
import app.ballistic.ui.StatsScreen
import com.github.takahirom.roborazzi.captureRoboImage
import java.util.Random
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

// Galaxy S23: 360 x 780 dp
private const val PORTRAIT = "w360dp-h780dp-xxhdpi"
private const val LANDSCAPE = "w780dp-h360dp-land-xxhdpi"

/** Bedient die echte Activity: Match anlegen, zählen, zurücknehmen, Fernauslöser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = PORTRAIT)
class FlowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun tapPoint(name: String) {
        ShadowSystemClock.advanceBy(2, TimeUnit.SECONDS)
        rule.onNodeWithContentDescription("Punkt für $name", substring = true).performClick()
        rule.waitForIdle()
    }

    private fun startMatch(remote: Boolean = false) {
        rule.onNodeWithText("Neues Match").performClick()
        rule.waitForIdle()
        if (remote) rule.onNodeWithText("Fernauslöser").performScrollTo().performClick()
        rule.onNodeWithText("Match starten").performClick()
        rule.waitForIdle()
    }

    @Test
    fun `zaehlen angeben zuruecknehmen`() {
        startMatch()
        tapPoint("Spieler 1")
        rule.onNodeWithContentDescription("Punkt für Spieler 1, Stand 15").assertIsDisplayed()
        rule.onNodeWithText("Ass").performClick()
        ShadowSystemClock.advanceBy(2, TimeUnit.SECONDS)
        rule.onNodeWithText("1. Aufschlag aus").performClick()
        rule.waitForIdle()
        ShadowSystemClock.advanceBy(2, TimeUnit.SECONDS)
        rule.onNodeWithText("Doppelfehler").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Punkt für Spieler 2, Stand 15").assertIsDisplayed()
        rule.onNodeWithText("Zurück").performClick()
        rule.onNodeWithText("Zurück").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Punkt für Spieler 2, Stand 0").assertIsDisplayed()

        // Jede Eingabe ist sofort gespeichert
        val saved = MatchStore(rule.activity.filesDir.resolve("matches")).load().entries.first().match
        assertEquals("0-0 | 15-0", saved.scoreText())
        assertEquals(PointEnd.ACE, saved.points.single().end)
    }

    @Test
    fun `Fernausloeser zaehlt nur wenn eingeschaltet`() {
        startMatch()
        click(1)
        rule.onNodeWithContentDescription("Punkt für Spieler 1, Stand 0").assertIsDisplayed()

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        startMatch(remote = true)
        click(2)
        rule.onNodeWithContentDescription("Punkt für Spieler 2, Stand 15").assertIsDisplayed()
        click(1)
        rule.onNodeWithContentDescription("Punkt für Spieler 1, Stand 15").assertIsDisplayed()
        click(3)
        rule.onNodeWithText("Doppelfehler").assertIsDisplayed()
    }

    private fun click(times: Int) {
        rule.runOnUiThread {
            repeat(times) {
                for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    val now = SystemClock.uptimeMillis()
                    rule.activity.dispatchKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_VOLUME_UP, 0))
                    shadowOf(rule.activity.mainLooper).idleFor(80, TimeUnit.MILLISECONDS)
                }
            }
            shadowOf(rule.activity.mainLooper).idleFor(1, TimeUnit.SECONDS)
        }
        rule.waitForIdle()
    }
}

/** Rendert die Bildschirme nach build/outputs/roborazzi – zum Anschauen, ohne Vergleichsbilder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = PORTRAIT)
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val config = MatchConfig(player1 = "Anna", player2 = "Ben", finalSet = FinalSetMode.MATCH_TIEBREAK)

    /** Zufälliges, aber immer gleiches Match bis zur Bedingung [until]. */
    private fun play(seed: Long, config: MatchConfig = this.config, until: (Match) -> Boolean): MatchEntry {
        val rng = Random(seed)
        var t = START
        var m = Match(config)
        while (!m.isOver && !until(m)) {
            t += 25_000 + rng.nextInt(20_000)
            m = if (rng.nextDouble() < 0.33) m.fault(atMs = t) else m.point(
                if (rng.nextDouble() < 0.62) m.server else m.receiver, atMs = t,
            )
            if (m.annotationOptions.isNotEmpty() && rng.nextDouble() < 0.7) {
                val end = m.annotationOptions.random(kotlin.random.Random(rng.nextLong()))
                m = m.annotateLastPoint(end)
            }
        }
        return MatchEntry("$seed", START, m)
    }

    private val running = play(4) { it.setNo == 2 && it.currentGames.sum >= 5 && it.isBreakPoint }
    private val finished = play(11) { false }

    private fun shoot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent { BallisticTheme(dark) { AppFrame(content) } }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Composable
    private fun Play(match: Match) = MatchScreen(match, CourtsideOptions(), {}, {}, {}, {}, {}, {}, {})

    @Composable
    private fun Home() = HomeScreen(listOf(running, finished, play(21) { false }), 0, {}, {})

    @Test fun home_light() = shoot("home_light") { Home() }
    @Test fun home_dark() = shoot("home_dark", dark = true) { Home() }
    @Test fun home_empty() = shoot("home_empty") { HomeScreen(emptyList(), 0, {}, {}) }
    @Test fun setup() = shoot("setup") { SetupScreen(config, CourtsideOptions(), {}, {}, {}) }
    @Test fun match_light() = shoot("match_light") { Play(running.match) }
    @Test fun match_dark() = shoot("match_dark", dark = true) { Play(running.match) }
    @Test fun match_start() = shoot("match_start") { Play(Match(config)) }
    @Test fun match_advantage() = shoot("match_advantage") { Play(play(4) { it.pointLabel(1) == "AD" }.match) }
    @Test fun match_change_ends() = shoot("match_change_ends") {
        Play(play(4) { it.games.size == 3 && it.currentPoints.sum == 0 && it.serveNumber == 1 }.match)
    }
    @Test fun match_over() = shoot("match_over", dark = true) { Play(finished.match) }

    @Test
    fun match_long_names() = shoot("match_long_names") {
        val long = config.copy(player1 = "Maximiliane Oberhuber", player2 = "Bartholomäus Kirchner")
        Play(play(4, long) { it.setNo == 2 && it.isGamePointFor(it.server) && it.serveNumber == 2 }.match)
    }

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun match_landscape() = shoot("match_landscape", dark = true) { Play(running.match) }

    @Test
    @Config(qualifiers = "w360dp-h2600dp-xxhdpi")
    fun stats_light() = shoot("stats_light") { StatsScreen(finished, {}, {}) }

    @Test
    @Config(qualifiers = "w360dp-h1400dp-xxhdpi")
    fun stats_dark() = shoot("stats_dark", dark = true) { StatsScreen(finished, {}, {}) }

    @Test
    fun stats_games() {
        rule.setContent { BallisticTheme(false) { AppFrame { StatsScreen(finished, {}, {}) } } }
        rule.onNodeWithText("Spiele").performClick()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("build/outputs/roborazzi/stats_games.png")
    }

    private companion object {
        const val START = 1_797_840_000_000L // Dezember 2026
    }
}
