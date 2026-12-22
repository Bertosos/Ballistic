package app.ballistic.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.ballistic.core.Court
import app.ballistic.core.Match
import app.ballistic.core.Rect
import app.ballistic.core.Side
import kotlin.math.min
import kotlin.math.sign

/**
 * Lochkamera hinter der nahen Grundlinie – derselbe Blick, den das Handy am Zaun hat.
 * Rechnet Platzkoordinaten (Meter) in eine Bildebene um.
 */
private object FenceCamera {
    // Höher als in Wirklichkeit, damit die ferne Hälfte auf dem Bild gut zu erkennen ist
    private const val HEIGHT = 15.0
    private const val BEHIND = 15.0
    private const val CENTER_Y = -(Court.HALF_LENGTH + BEHIND)

    // Blick auf den Boden kurz vor dem Netz
    private val pitch = kotlin.math.atan2(HEIGHT, -CENTER_Y - 2.0)
    private val sin = kotlin.math.sin(pitch)
    private val cos = kotlin.math.cos(pitch)

    fun project(x: Double, y: Double, z: Double = 0.0): Pair<Double, Double> {
        val dy = y - CENTER_Y
        val dz = z - HEIGHT
        val depth = dy * cos - dz * sin
        val up = dy * sin + dz * cos
        return x / depth to -up / depth
    }
}

/** Platz in Kameraperspektive mit Spielern, Aufschlagrichtung und Zielfeld; [topInset] bleibt oben frei. */
@Composable
fun CourtView(match: Match, modifier: Modifier = Modifier, topInset: Dp = 0.dp) {
    val colors = LocalCourtColors.current
    val near = match.config.name(match.nearPlayer)
    val far = match.config.name(1 - match.nearPlayer)
    val server = match.config.name(match.server)
    Canvas(
        modifier.fillMaxSize().clipToBounds().semantics {
            contentDescription = "Platz: vorn $near, hinten $far" + if (match.isOver) "" else ", Aufschlag $server"
        },
    ) {
        // Platz mit Auslauf einpassen
        val marginX = Court.DOUBLES_HALF_WIDTH + 1.2
        val (_, top) = FenceCamera.project(0.0, Court.HALF_LENGTH + 2.4, 1.0)
        val (left, bottom) = FenceCamera.project(-marginX, -Court.HALF_LENGTH - 1.6)
        val free = topInset.toPx()
        val height = size.height - free - 6.dp.toPx() // unten Luft für den Rückschläger hinter der Linie
        val scale = min(size.width / (-2 * left), height / (bottom - top))
        val originY = free + (height - (bottom + top) * scale) / 2
        fun at(x: Double, y: Double, z: Double = 0.0): Offset {
            val (u, v) = FenceCamera.project(x, y, z)
            return Offset((size.width / 2 + u * scale).toFloat(), (originY + v * scale).toFloat())
        }
        fun area(r: Rect) = Path().apply {
            moveTo(at(r.xMin, r.yMin)); lineTo(at(r.xMax, r.yMin)); lineTo(at(r.xMax, r.yMax)); lineTo(at(r.xMin, r.yMax))
            close()
        }

        drawRect(colors.surround)
        val dw = Court.DOUBLES_HALF_WIDTH
        val sw = Court.SINGLES_HALF_WIDTH
        val hl = Court.HALF_LENGTH
        val sl = Court.SERVICE_LINE_Y
        drawPath(area(Rect(-dw, dw, -hl, hl)), colors.court, style = Fill)

        val target = Court.serviceBox(match.targetSide, match.serveSide)
        if (!match.isOver) drawPath(area(target), colors.ball.copy(alpha = 0.55f), style = Fill)

        fun line(x0: Double, y0: Double, x1: Double, y1: Double) =
            drawLine(colors.line, at(x0, y0), at(x1, y1), 1.5.dp.toPx(), StrokeCap.Round)
        for (y in listOf(-hl, hl)) line(-dw, y, dw, y)
        for (x in listOf(-dw, -sw, sw, dw)) line(x, -hl, x, hl)
        for (y in listOf(-sl, sl)) line(-sw, y, sw, y)
        line(0.0, -sl, 0.0, sl)

        // Netz
        val post = dw + 0.914
        val net = Path().apply {
            moveTo(at(-post, 0.0)); lineTo(at(-post, 0.0, 1.07)); lineTo(at(0.0, 0.0, 0.914))
            lineTo(at(post, 0.0, 1.07)); lineTo(at(post, 0.0)); close()
        }
        drawPath(net, Color.Black.copy(alpha = 0.22f))
        val tape = Path().apply { moveTo(at(-post, 0.0, 1.07)); lineTo(at(0.0, 0.0, 0.914)); lineTo(at(post, 0.0, 1.07)) }
        drawPath(tape, colors.line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))

        // Aufschläger diagonal gegenüber dem Zielfeld, Rückschläger dahinter
        val targetX = (target.xMin + target.xMax) / 2
        val serveY = if (match.targetSide == Side.FAR) -hl else hl
        val serverPos = at(-1.2 * sign(targetX), serveY + 0.4 * sign(serveY))
        val receiverPos = at(targetX * 1.5, -serveY - 0.9 * sign(serveY))
        if (!match.isOver) {
            drawLine(
                colors.ball, serverPos, at(targetX, (target.yMin + target.yMax) / 2), 2.dp.toPx(), StrokeCap.Round,
                PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx())),
            )
        }
        player(receiverPos, colors.players[match.receiver], colors.line)
        player(serverPos, colors.players[match.server], colors.line)
        if (!match.isOver) {
            drawCircle(colors.ball, 4.dp.toPx(), serverPos + Offset(11.dp.toPx(), -9.dp.toPx()))
        }
    }
}

private fun DrawScope.player(at: Offset, color: Color, ring: Color) {
    drawCircle(ring, 10.dp.toPx(), at)
    drawCircle(color, 8.dp.toPx(), at)
}

private fun Path.moveTo(p: Offset) = moveTo(p.x, p.y)
private fun Path.lineTo(p: Offset) = lineTo(p.x, p.y)
