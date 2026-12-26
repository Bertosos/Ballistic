package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Vorhand oder Rückhand (Port von strokes.py): Auf welcher Körperseite ist der Ball kurz vor dem Treffer? Der vordere Spieler ist
 * von hinten zu sehen, der hintere schaut zur Kamera. Gemessen wird der Abstand zur Mitte des Spielerkastens an den letzten zwei
 * Bildern mit Ball. Ist er zu klein oder fehlt der Ball, entscheidet die Körperhaltung (siehe [Koerper]);
 * fehlt der Spieler oder ist auch sie nicht eindeutig, bleibt die Schlagart offen.
 *
 * Volley, auch ein Schmetterball: Seit dem Schlag des Gegners gab es auf der eigenen Seite keinen Aufsprung, und der Spieler steht
 * nah am Netz. Weiter hinten wird fast jeder zweite Aufsprung übersehen, dort sagt sein Fehlen nichts.
 */
enum class Schlagart(val text: String) {
    VORHAND("Vorhand"), RUECKHAND("Rückhand");

    companion object {
        private const val DAVOR = 10.0 / 30 // s vor dem Treffer, in denen der Ball gesucht wird
        private const val KASTEN_NAH = 6.0 / 30 // s; so weit darf der nächste Spielerkasten vom Ballbild entfernt sein
        private const val RICHTUNG = 4.0 / 30 // s; so lange zählt die Flugrichtung …
        private const val VORAUS = 2.0 / 30 // s; … und so weit wird sie verlängert
        private const val LETZTE = 2 // so viele Ballorte vor dem Treffer, wenn es für die Richtung zu wenige sind
        private const val MIN_ABSTAND = 0.12 // Körperhöhen
        private const val FUESSE_NAH = 0.6 // s um den Treffer, in denen die Füße gesucht werden; am Netz verdeckt der vordere Spieler oft den hinteren
        private const val VOLLEY_NETZ = 9.5 // m; in den Prüfvideos standen Volleyspieler bis 8,7 m, alle anderen ab 10,4 m
        private const val VOLLEY_FLUG = 2.0 // s seit dem Schlag des Gegners; länger bleibt kaum ein Ball in der Luft

        /** rechts: siehe [ballRechts]; fehlt es, zählt die Körperhaltung. Erst mit der Schlaghand wird daraus Vorhand oder Rückhand. */
        fun aus(rechts: Boolean?, haltung: Haltung?, linkshaender: Boolean): Schlagart? =
            if (rechts != null) (if (rechts != linkshaender) VORHAND else RUECKHAND) else haltung?.let { Koerper.art(it, linkshaender) }

        /**
         * Abstand des Balls von der Körpermitte in Körperhöhen, positiv = rechts im Bild; null: nicht zu sehen. Oft kreuzt der Ball
         * noch vor dem Körper zur anderen Seite, deshalb zählt, wo er gleich nach dem letzten Bild davor wäre. ball: Spur im
         * Videobild, kasten: der Spieler in diesem Bild, t: Zeit des Treffers [s].
         */
        internal fun abstand(ball: Spur, kasten: (Int) -> Kasten?, t: Double, fps: Double): Double? {
            val treffer = rundeGanz(t * fps); val davor = rundeGanz(DAVOR * fps); val nah = rundeGanz(KASTEN_NAH * fps)
            val aus = ArrayList<Double>(); val bilder = ArrayList<Int>()
            for (i in min(treffer, ball.groesse - 1) downTo max(0, treffer - davor)) {
                if (!ball.da(i)) continue
                if (bilder.isNotEmpty() && bilder[0] - i > rundeGanz(RICHTUNG * fps)) break
                val k = (0..nah).firstNotNullOfOrNull { d -> listOf(i - d, i + d).filter { it in 0 until ball.groesse }.firstNotNullOfOrNull(kasten) } ?: continue
                bilder += i
                aus += (ball.u[i] - k.x - k.b / 2) / k.h
            }
            if (aus.size <= LETZTE) return if (aus.isEmpty()) null else median(aus.toDoubleArray())
            val mitte = bilder.average()
            val steigung = aus.indices.sumOf { (bilder[it] - mitte) * aus[it] } / bilder.sumOf { (it - mitte) * (it - mitte) }
            return aus.average() + steigung * (bilder[0] - mitte + VORAUS * fps)
        }

        /** Ist der Ball rechts vom Körper, vom Spieler aus gesehen? null: nicht zu entscheiden. */
        internal fun ballRechts(abstand: Double?, seite: Seite): Boolean? =
            if (abstand == null || abs(abstand) < MIN_ABSTAND) null else (abstand > 0) == (seite == Seite.VORN)

        /** Abstand der Füße vom Netz [m] beim Treffer: Median über das Zeitfenster, denn einzelne Kästen liegen daneben. je: Abstand in einem Bild; null: Spieler nicht zu sehen. */
        internal fun netzabstand(je: (Int) -> Double?, bilder: Int, t: Double, fps: Double): Double? {
            val treffer = rundeGanz(t * fps); val nah = rundeGanz(FUESSE_NAH * fps)
            val aus = (max(0, treffer - nah)..min(bilder - 1, treffer + nah)).mapNotNull(je)
            return if (aus.isEmpty()) null else median(aus.toDoubleArray())
        }

        /**
         * flug: Zeit seit dem Schlag des Gegners [s]; null nach einem Aufschlag (der Return ist nie ein Volley) oder wenn der Schlag
         * davor nicht vom Gegner kam. netzabstand: Spieler vom Netz [m].
         */
        internal fun volley(aufsprung: Boolean, flug: Double?, netzabstand: Double?): Boolean =
            !aufsprung && flug != null && flug <= VOLLEY_FLUG && netzabstand != null && netzabstand <= VOLLEY_NETZ
    }
}
