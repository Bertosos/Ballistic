package app.ballistic.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Tennisplatz-Geometrie und In/Out-Entscheidung (Port von `python/ballistic/court.py`).
 *
 * Koordinaten in Metern, Blick von der Kamera aus: Ursprung = Mitte des Netzes,
 * x positiv nach rechts, y positiv von der Kamera weg (y < 0: nahe Hälfte).
 * Maße gelten bis zur Außenkante der Linien – die Linie gehört zum Feld.
 */
object Court {
    const val LENGTH = 23.77
    const val HALF_LENGTH = LENGTH / 2
    const val SINGLES_HALF_WIDTH = 8.23 / 2
    const val DOUBLES_HALF_WIDTH = 10.97 / 2
    const val SERVICE_LINE_Y = 6.40
    const val BALL_RADIUS = 0.0335

    /** Feld, in dem ein Ball auf der Seite [target] im Ballwechsel landen muss. */
    fun halfCourt(target: Side, doubles: Boolean = false): Rect {
        val hw = if (doubles) DOUBLES_HALF_WIDTH else SINGLES_HALF_WIDTH
        return if (target == Side.FAR) Rect(-hw, hw, 0.0, HALF_LENGTH) else Rect(-hw, hw, -HALF_LENGTH, 0.0)
    }

    /** Aufschlagfeld auf der Seite [target]; Deuce ist die rechte Seite des Rückschlägers. */
    fun serviceBox(target: Side, half: CourtHalf): Rect {
        val w = SINGLES_HALF_WIDTH
        val far = target == Side.FAR
        val y0 = if (far) 0.0 else -SERVICE_LINE_Y
        val y1 = if (far) SERVICE_LINE_Y else 0.0
        // Der ferne Rückschläger blickt zur Kamera, seine rechte Hand zeigt nach -x.
        return if ((half == CourtHalf.DEUCE) == far) Rect(-w, 0.0, y0, y1) else Rect(0.0, w, y0, y1)
    }

    fun callBall(x: Double, y: Double, area: Rect): LineCall {
        val d = area.signedDistance(x, y)
        return LineCall(isIn = d >= 0.0, distanceM = d)
    }

    /** Drittelung des Aufschlagfelds quer: T (Mitte), Body, Wide (außen). */
    fun serveZone(x: Double): ServeZone {
        val third = SINGLES_HALF_WIDTH / 3
        return when {
            abs(x) < third -> ServeZone.T
            abs(x) < 2 * third -> ServeZone.BODY
            else -> ServeZone.WIDE
        }
    }

    fun depthZone(y: Double): DepthZone = when {
        abs(y) < SERVICE_LINE_Y -> DepthZone.SHORT
        abs(y) < SERVICE_LINE_Y + (HALF_LENGTH - SERVICE_LINE_Y) / 2 -> DepthZone.MID
        else -> DepthZone.DEEP
    }
}

@Serializable
enum class Side {
    @SerialName("near") NEAR,
    @SerialName("far") FAR;

    val other: Side get() = if (this == FAR) NEAR else FAR
}

/** Aufschlagfeld aus Sicht des Rückschlägers (Deuce = Einstand = rechts). */
@Serializable
enum class CourtHalf {
    @SerialName("deuce") DEUCE,
    @SerialName("ad") AD,
}

enum class ServeZone { WIDE, BODY, T }

enum class DepthZone { SHORT, MID, DEEP }

data class Rect(val xMin: Double, val xMax: Double, val yMin: Double, val yMax: Double) {
    /** > 0: innerhalb (Abstand zur nächsten Kante), < 0: außerhalb. */
    fun signedDistance(x: Double, y: Double): Double {
        val dx = min(x - xMin, xMax - x)
        val dy = min(y - yMin, yMax - y)
        if (dx >= 0 && dy >= 0) return min(dx, dy)
        return -hypot(max(0.0, -dx), max(0.0, -dy))
    }
}

data class LineCall(val isIn: Boolean, val distanceM: Double) {
    val isClose: Boolean get() = abs(distanceM) < 0.10
}
