package app.ballistic.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Farben, die Material nicht kennt: Spieler, Platz, Ball. */
@Immutable
data class CourtColors(
    /**
     * Spieler 1 und 2, in der ganzen App gleich. Blau/Orange ist auch bei
     * Farbfehlsichtigkeit gut zu trennen (geprüft für beide Hintergründe).
     */
    val players: List<Color>,
    val court: Color,
    val surround: Color,
    val line: Color,
    val ball: Color,
    val grid: Color,
)

private val Ball = Color(0xFFD8F04A)

private val DarkCourt = CourtColors(
    players = listOf(Color(0xFF338CED), Color(0xFFE76624)),
    court = Color(0xFF1B4A73),
    surround = Color(0xFF14313A),
    line = Color(0xFFE8EEF2),
    ball = Ball,
    grid = Color(0xFF2B363E),
)

private val LightCourt = CourtColors(
    players = listOf(Color(0xFF257DE0), Color(0xFFE0591A)),
    court = Color(0xFF3B78AC),
    surround = Color(0xFF5E9A86),
    line = Color.White,
    ball = Ball,
    grid = Color(0xFFE0E5E3),
)

private val DarkScheme = darkColorScheme(
    primary = Ball,
    onPrimary = Color(0xFF161C05),
    primaryContainer = Color(0xFF333E12),
    onPrimaryContainer = Color(0xFFE9F7A0),
    secondaryContainer = Color(0xFF2A3740),
    onSecondaryContainer = Color(0xFFE6ECEF),
    background = Color(0xFF0C1216),
    onBackground = Color(0xFFEEF2F4),
    surface = Color(0xFF0C1216),
    onSurface = Color(0xFFEEF2F4),
    onSurfaceVariant = Color(0xFFA3B0B8),
    surfaceContainerLow = Color(0xFF121A1F),
    surfaceContainer = Color(0xFF161E24),
    surfaceContainerHigh = Color(0xFF1E282F),
    surfaceContainerHighest = Color(0xFF27333B),
    outline = Color(0xFF52616B),
    outlineVariant = Color(0xFF2B363E),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF14181A),
    onPrimary = Ball,
    primaryContainer = Color(0xFFE6F59A),
    onPrimaryContainer = Color(0xFF1D2407),
    secondaryContainer = Color(0xFFE3E9E6),
    onSecondaryContainer = Color(0xFF14181A),
    background = Color(0xFFF3F6F4),
    onBackground = Color(0xFF14181A),
    surface = Color(0xFFF3F6F4),
    onSurface = Color(0xFF14181A),
    onSurfaceVariant = Color(0xFF55625D),
    surfaceContainerLow = Color(0xFFF9FBFA),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFEAEFEC),
    surfaceContainerHighest = Color(0xFFDFE6E2),
    outline = Color(0xFF86948E),
    outlineVariant = Color(0xFFD5DDD9),
)

val LocalCourtColors = staticCompositionLocalOf { DarkCourt }

@Composable
fun BallisticTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCourtColors provides if (dark) DarkCourt else LightCourt) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            shapes = Shapes(
                small = RoundedCornerShape(10.dp),
                medium = RoundedCornerShape(16.dp),
                large = RoundedCornerShape(24.dp),
            ),
            content = content,
        )
    }
}
