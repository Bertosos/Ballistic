package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Vorhand oder Rückhand (Port von strokes.py): Auf welcher Körperseite ist der Ball kurz vor dem Treffer? Der vordere Spieler ist
 * von hinten zu sehen, der hintere schaut zur Kamera. Gemessen wird der Abstand zur Mitte des Spielerkastens an den letzten zwei
 * Bildern mit Ball. Ist er zu klein oder fehlt Ball oder Spieler, bleibt die Schlagart offen. Volleys zählen mit, ein Schlag über
 * Kopf wird nicht als solcher erkannt.
 */
enum class Schlagart(val text: String) {
    VORHAND("Vorhand"), RUECKHAND("Rückhand");

    companion object {
        private const val DAVOR = 10.0 / 30 // s vor dem Treffer, in denen der Ball gesucht wird
        private const val KASTEN_NAH = 6.0 / 30 // s; so weit darf der nächste Spielerkasten vom Ballbild entfernt sein
        private const val LETZTE = 2 // so viele Ballorte vor dem Treffer
        private const val MIN_ABSTAND = 0.12 // Körperhöhen

        /** rechts: siehe [ballRechts]. Erst mit der Schlaghand wird daraus Vorhand oder Rückhand. */
        fun aus(rechts: Boolean?, linkshaender: Boolean): Schlagart? = rechts?.let { if (it != linkshaender) VORHAND else RUECKHAND }

        /**
         * Abstand des Balls von der Körpermitte in Körperhöhen, positiv = rechts im Bild; null: nicht zu sehen. ball: Spur im
         * Videobild, kasten: der Spieler in diesem Bild, t: Zeit des Treffers [s].
         */
        internal fun abstand(ball: Spur, kasten: (Int) -> Kasten?, t: Double, fps: Double): Double? {
            val treffer = rundeGanz(t * fps); val davor = rundeGanz(DAVOR * fps); val nah = rundeGanz(KASTEN_NAH * fps)
            val aus = ArrayList<Double>()
            for (i in min(treffer, ball.groesse - 1) downTo max(0, treffer - davor)) {
                if (!ball.da(i)) continue
                val k = (0..nah).firstNotNullOfOrNull { d -> listOf(i - d, i + d).filter { it in 0 until ball.groesse }.firstNotNullOfOrNull(kasten) } ?: continue
                aus += (ball.u[i] - k.x - k.b / 2) / k.h
                if (aus.size == LETZTE) break
            }
            return if (aus.isEmpty()) null else median(aus.toDoubleArray())
        }

        /** Ist der Ball rechts vom Körper, vom Spieler aus gesehen? null: nicht zu entscheiden. */
        internal fun ballRechts(abstand: Double?, seite: Seite): Boolean? =
            if (abstand == null || abs(abstand) < MIN_ABSTAND) null else (abstand > 0) == (seite == Seite.VORN)
    }
}
