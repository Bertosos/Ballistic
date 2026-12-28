package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Wie hoch der Ball beim Aufschlag getroffen wurde: Sehstrahl zum Ball im Augenblick des Treffens, geschnitten mit der Ebene über der
 * Grundlinie. Port von contact.py. Der Treffpunkt der [Schlagauswertung] taugt dafür nicht, seine Höhe ist dort angenommen.
 */
object Abschlaghoehe {
    private const val TIEFE = Platz.HALBE_LAENGE - 0.135 // m; getroffen wird knapp vor der Grundlinie
    private const val FENSTER = 0.16 // s vor und nach dem Treffen, aus denen der Ort des Balls kommt
    private const val LUECKE_BILDER = 2.6; private const val LUECKE = 0.06 // s; so nah am Treffen muss der Ball zu sehen sein
    private const val EINIG = 0.4 // m; so weit dürfen davor und danach auseinanderliegen
    private val MOEGLICH = 1.8..3.6 // m

    /** u, v: Ballspur im Bild, NaN: nicht gesehen. lagen: Kameradrehung je Bild. t: Treffen [s]. null: Der Ball war dort nicht gut genug zu sehen. */
    fun aus(u: DoubleArray, v: DoubleArray, fps: Double, kamera: Kamera, linse: Linse, lagen: List<DoubleArray>?, t: Double, seite: Seite): Double? {
        val da = (max(0, floor((t - FENSTER) * fps).toInt())..min(u.size - 1, floor((t + FENSTER) * fps).toInt() + 1)).filter { !u[it].isNaN() }
        val ort = da.associateWith { i ->
            val q = linse.entzerre(u[i], v[i])
            if (lagen == null) q else Drehung.punkt(q[0], q[1], Drehung.matrix(Drehung.minus(lagen[i])), kamera.f, kamera.breite, kamera.hoehe)
        }
        val c = kamera.zentrum
        val y = if (seite == Seite.HINTEN) TIEFE else -TIEFE

        /** Bahn dieser Bilder bis zum Treffen verlängert. */
        fun hoehe(k: List<Int>): Double? {
            if (k.size < 3 || k.minOf { abs(it / fps - t) } > max(LUECKE_BILDER / fps, LUECKE)) return null
            val zeit = DoubleArray(k.size) { k[it] / fps - t }
            val p = List(2) { a -> DoubleArray(k.size) { ort.getValue(k[it])[a] } }
            val bahn = p.map { ausgleich(zeit, it, 0.0, if (k.size < 5) 1 else 2) }
            for (a in 0..1) for (i in k.indices) if (abs(bahn[a].foldRight(0.0) { x, s -> s * zeit[i] + x } - p[a][i]) > kamera.hoehe / 60.0) return null
            val d = kamera.strahl(bahn[0][0], bahn[1][0])
            val weit = (y - c[1]) / d[1]
            return if (weit > 0) c[2] + weit * d[2] else null
        }
        val z = listOfNotNull(hoehe(da.filter { it / fps <= t + 0.25 / fps }), hoehe(da.filter { it / fps >= t - 0.25 / fps }))
        return if (z.isEmpty() || z.max() - z.min() > EINIG) null else z.average().takeIf { it in MOEGLICH }
    }
}
