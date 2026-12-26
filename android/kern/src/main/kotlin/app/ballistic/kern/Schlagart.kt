package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Vorhand oder Rückhand (Port von strokes.py): Zuerst zählt, wohin die Schultern beim Ausholen gedreht sind (siehe [Koerper]). Ist das nicht
 * deutlich, muss der Ball dazu passen, und ist niemand zu erkennen, entscheidet er allein: Auf welcher Körperseite ist er kurz vor dem
 * Treffer? Der vordere Spieler ist von hinten zu sehen, der hintere schaut zur Kamera. Gemessen wird der Abstand zur Mitte des
 * Spielerkastens. Sagt beides nichts, bleibt die Schlagart offen.
 *
 * Bis 0.31 entschied zuerst der Ball und sonst die Schlaghand. So bleibt es bei alten Auswertungen, deren Schultern niemand angesehen hat,
 * etwa weil das Video weg ist.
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
        private const val VOLLEY_FLUG = 1.8 // s seit dem Schlag des Gegners; länger bleibt kaum ein Ball in der Luft
        private const val GEFALLEN = 0.3 // Körperhöhen; so weit muss der Ball gefallen sein, damit er unter den Füßen des hinteren Spielers als Aufsprung zählt

        /** rechts: siehe [ballRechts]. Erst mit der Schlaghand wird daraus Vorhand oder Rückhand. */
        fun aus(rechts: Boolean?, haltung: Haltung?, linkshaender: Boolean): Schlagart? {
            fun art(rechts: Boolean) = if (rechts != linkshaender) VORHAND else RUECKHAND
            val ball = rechts?.let(::art)
            val drehung = haltung?.drehung ?: return ball ?: haltung?.haende?.let { Koerper.art(it, linkshaender) }
            if (drehung.isNaN()) return ball
            val koerper = art(drehung > 0)
            return if (abs(drehung) >= Koerper.MIN_DREHUNG || ball == koerper) koerper else null
        }

        /**
         * Steht die Art auf schwachen Füßen? Kaum gedreht und nur vom Ball gestützt, angesehen und niemand erkannt, oder nur an den Händen
         * erkannt. Wurde nicht nach den Schultern gesehen, gilt der Ball wie bis 0.31 als sicher.
         */
        fun unsicher(rechts: Boolean?, haltung: Haltung?): Boolean {
            val drehung = haltung?.drehung ?: return rechts == null
            return drehung.isNaN() || abs(drehung) < Koerper.MIN_DREHUNG
        }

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

        /**
         * Ist der Ball vor dem hinteren Spieler aufgesprungen, ohne dass der Aufsprung erkannt wurde? Er fiel und war dann im Bild tiefer als
         * dessen Füße, also kurz über dem Boden vor ihm. Vorn geht das nicht: Dort liegt der Boden vor dem Spieler im Bild höher als seine
         * Füße. hoehen: Zeit zum Treffer [s] und Höhe des Balls über den Füßen in Körperhöhen, nach der Zeit geordnet.
         */
        internal fun unterDenFuessen(hoehen: List<Pair<Double, Double>>, flug: Double, seite: Seite): Boolean {
            if (seite == Seite.VORN) return false
            var oben = Double.NEGATIVE_INFINITY
            for ((t, h) in hoehen) if (t >= -flug + 0.1 && t <= -0.1) {
                oben = max(oben, h)
                if (oben - h > GEFALLEN && h < 0) return true
            }
            return false
        }
    }
}
