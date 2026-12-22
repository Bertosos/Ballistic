package app.ballistic.kern

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

class Ereignis(
    val aufsprung: Boolean, val t: Double, val ort: DoubleArray, val kmh: Double,
    val seite: Seite, // Schlag: Seite des Schlägers, Aufsprung: Seite des Aufsprungs
    val aufschlag: Boolean = false, val geschaetzt: Boolean = false,
    val werte: Schlagwerte? = null, val urteil: Linienurteil? = null, val feld: String = "",
)

/** Rohe Ereignisse prüfen, fehlende Schläge zurückrechnen, In/Out entscheiden (Port von shots.py). */
class Schlagauswertung(private val kam: Kamera, private val doppel: Boolean = false, private val spielerY: (Double, Seite) -> Double? = { _, _ -> null }) {
    val ereignisse = ArrayList<Ereignis>()
    val protokoll = ArrayList<String>()

    /** Unsicherheit des Abstands zur nächsten Linie [m]: 1,5 px im Bild plus halbe Kontaktfläche. */
    private fun unsicherheit(x: Double, y: Double, f: Rechteck): Double {
        val e = kam.bodenfehler(x, y)
        val d = f.abstand(x, y)
        val ex = 1.5 * e[0]; val ey = 1.5 * e[1]
        return 0.02 + maxOf(
            max(abs(f.abstand(x + ex, y) - d), abs(f.abstand(x - ex, y) - d)),
            max(abs(f.abstand(x, y + ey) - d), abs(f.abstand(x, y - ey) - d)),
        )
    }

    private fun zurueckgerechnet(f: Flugbahn, tb: Double, schlaeger: Seite, y: Double): Pair<Double, DoubleArray>? {
        val ts = DoubleArray(400) { tb - 2 + 2.0 * it / 399 }
        val z = f.zustand(ts)
        val k = ts.indices.lastOrNull { if (schlaeger == Seite.HINTEN) z[6 * it + 1] >= y else z[6 * it + 1] <= y } ?: return null
        return ts[k] to z.copyOfRange(6 * k, 6 * k + 3)
    }

    fun abschnitt(s: Spur, fps: Double, von: Int, bis: Int) {
        val r = Reihe(DoubleArray(bis - von) { (von + it) / fps }, s.u.copyOfRange(von, bis), s.v.copyOfRange(von, bis))
        protokoll += "Abschnitt %.1f–%.1f s (%d Ballbilder)".de(von / fps, bis / fps, r.u.count { !it.isNaN() })
        val erg = Flugsuche(kam).werteAus(r)
        val seg = ArrayList<Ereignis>()
        for (e in erg.ereignisse) {
            val (x, y, z) = e.ort
            val seite = if (y < 0) Seite.VORN else Seite.HINTEN
            if (!e.aufsprung) {
                val grund = when {
                    z !in 0.2..3.6 -> "Treffpunkt %.1f m hoch".de(z)
                    e.kmh > MAX_SCHLAG -> "%.0f km/h".de(e.kmh)
                    e.werte?.netzabstand == null -> "Bahn überquert das Netz nicht"
                    else -> null
                }
                if (grund != null) protokoll += "   %.2f s (Schlag verworfen: %s)".de(e.t, grund)
                else seg += Ereignis(false, e.t, e.ort, e.kmh, seite, seg.isEmpty() && abs(y) > 10.5 && z > 1.9, werte = e.werte)
                continue
            }
            if (e.kmh !in 35.0..160.0) {
                protokoll += "   %.2f s (Aufsprung verworfen: %.0f km/h, %s)".de(e.t, e.kmh, if (e.kmh < 35) "aufgetippt" else "eher Schlag")
                continue
            }
            val letzter = seg.lastOrNull()
            var feld = halbfeld(seite, doppel)
            var name = "Feld"
            if (letzter != null && !letzter.aufsprung && letzter.aufschlag) {
                val h = if ((letzter.ort[0] > 0) == (letzter.seite == Seite.VORN)) Haelfte.EINSTAND else Haelfte.VORTEIL
                feld = aufschlagfeld(seite, h)
                name = if (h == Haelfte.EINSTAND) "Aufschlagfeld Einstand" else "Aufschlagfeld Vorteil"
            }
            if (letzter == null || letzter.aufsprung) {
                val flug = erg.tests.first { it.ok && it.t == e.t }.an
                val wer = seite.andere
                val yS = spielerY(e.t - 0.5, wer) ?: if (wer == Seite.HINTEN) 12.5 else -12.5
                zurueckgerechnet(flug, e.t, wer, yS)?.let { (tS, p) ->
                    val m = schlagwerte(flug, tS, e.t)
                    if (p[2] in 0.2..3.2 && m.abflugKmh <= MAX_SCHLAG && (letzter == null || tS > letzter.t)) {
                        seg += Ereignis(false, tS, p, m.abflugKmh, wer, geschaetzt = true, werte = m)
                    } else {
                        protokoll += "   (Rückrechnung verworfen: Treffpunkt %.1f m, %.0f km/h)".de(p[2], m.abflugKmh)
                    }
                }
            }
            seg += Ereignis(true, e.t, e.ort, e.kmh, seite, urteil = Linienurteil(feld.abstand(x, y), unsicherheit(x, y, feld)), feld = name)
        }
        seg.forEach { protokoll += "   " + beschreibe(it) }
        ereignisse += seg
        ereignisse.sortBy { it.t }
    }

    private companion object { const val MAX_SCHLAG = 260.0 }
}

internal fun String.de(vararg a: Any?) = String.format(Locale.GERMANY, this, *a)

fun beschreibe(e: Ereignis): String {
    val wo = if (e.seite == Seite.VORN) "vorn" else "hinten"
    e.urteil?.let {
        return "%.2f s  Aufsprung %s: %s (%s, %+.0f ± %.0f cm), %.0f km/h".de(e.t, wo, it.text, e.feld, it.abstandM * 100, it.unsicherM * 100, e.kmh)
    }
    val art = (if (e.aufschlag) "Aufschlag" else "Schlag") + " " + wo + if (e.geschaetzt) " (zurückgerechnet)" else ""
    val m = e.werte ?: return "%.2f s  %s: %.0f km/h".de(e.t, art, e.kmh)
    return "%.2f s  %s: Ø %.0f km/h, Abflug %.0f km/h, Treffpunkt %.1f m hoch, %s".de(e.t, art, m.mittelKmh, m.abflugKmh, m.treffhoehe, m.spinText)
}
