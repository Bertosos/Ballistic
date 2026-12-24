package app.ballistic.kern

import java.nio.ByteBuffer

/**
 * Schleifen über alle Pixel in C (src/main/c/pixel.c), auf dem Handy um ein Vielfaches schneller als in Kotlin. Fehlt die
 * Bibliothek, etwa am PC, rechnet jede Stelle in Kotlin weiter und liefert exakt dasselbe. Die Längen prüft C nicht nach.
 */
object Nativ {
    /** Zum Vergleichen abschaltbar. */
    @Volatile var an = runCatching { System.loadLibrary("ballistic") }.isSuccess

    const val BREIT = 8192 // so breite Bilder verträgt der Zeilenspeicher in C
    const val PUNKTE = 4096 // so viele Vergleichspunkte verträgt [passe]

    external fun halb(q: ByteArray, bw: Int, z: ByteArray, w: Int, h: Int)
    external fun vordergrund(
        y1: ByteArray, u1: ByteArray, v1: ByteArray, y2: ByteArray, u2: ByteArray, v2: ByteArray, unbekannt: BooleanArray, n: Int,
        dy: Int, du: Int, dv: Int, s: Int, maske: ByteArray,
    )
    external fun zaehleStill(
        y1: ByteArray, u1: ByteArray, v1: ByteArray, y2: ByteArray, u2: ByteArray, v2: ByteArray, n: Int,
        dy: Int, du: Int, dv: Int, s: Int, still: ShortArray,
    )
    external fun zaehleFremd(maske: ByteArray, fremd: ShortArray, n: Int)
    external fun zaehleRuhig(still: ShortArray, ruhig: ShortArray, n: Int)
    external fun loese(fremd: ShortArray, ruhig: ShortArray, still: ShortArray, n: Int, lange: Int, ab: Int)
    external fun uebernimm(
        y1: ByteArray, u1: ByteArray, v1: ByteArray, y2: ByteArray, u2: ByteArray, v2: ByteArray, unbekannt: BooleanArray, still: ShortArray, n: Int, ab: Int,
    )
    external fun ballstellen(
        y0: ByteArray, u0: ByteArray, v0: ByteArray, y1: ByteArray, u1: ByteArray, v1: ByteArray, y2: ByteArray, u2: ByteArray, v2: ByteArray,
        w: Int, h: Int, dy: Int, du: Int, dv: Int, s: Int, maske: ByteArray,
    )
    external fun schliesse(maske: ByteArray, dick: ByteArray, w: Int, h: Int)
    external fun flecken(maske: ByteArray, w: Int, h: Int, stapel: IntArray, von: Int, platz: Int, zahlen: IntArray, summen: LongArray): Int
    external fun netzeingabe(
        y: ByteArray, u: ByteArray, v: ByteArray, w: Int, h: Int, sa: IntArray, sb: IntArray, sg: IntArray, za: IntArray, zb: IntArray, zg: IntArray,
        bz: Int, hz: Int, z: ByteArray,
    )
    external fun felder(q: ByteArray, w: Int, s: Int, z: IntArray, bz: Int, hz: Int)
    external fun verkleinere(q: ByteArray, bw: Int, s: Float, z: FloatArray, w: Int, h: Int)
    external fun ohneMittel(a: FloatArray, z: FloatArray, aus: FloatArray, w: Int, h: Int)
    external fun passe(
        wert: FloatArray, x: DoubleArray, y: DoubleArray, n: Int, d: FloatArray, w: Int, h: Int, masse: DoubleArray, m: DoubleArray, schritt: Boolean, aus: DoubleArray,
    ): Int
    private external fun naechstes(m: ByteArray, von: Int, bis: Int, bits: Int): Int
    private external fun ebene(puffer: ByteBuffer, ab: Int, zeile: Int, quer: Int, z: ByteArray, w: Int, h: Int)

    /** Erste Stelle ab von mit einem gesetzten Bit aus bits; bis, wenn es keine gibt. */
    fun suche(m: ByteArray, von: Int, bis: Int, bits: Int): Int {
        if (an) return naechstes(m, von, bis, bits)
        var i = von
        while (i < bis && m[i].toInt() and bits == 0) i++
        return i
    }

    /** Bildebene aus dem Decoder dicht gepackt übernehmen. false: geht hier nicht, bitte in Kotlin. */
    fun kopiere(puffer: ByteBuffer, ab: Int, zeile: Int, quer: Int, z: ByteArray, w: Int, h: Int): Boolean {
        if (!an || !puffer.isDirect || ab < 0 || z.size < w * h || ab + (h - 1L) * zeile + (w - 1L) * quer >= puffer.capacity()) return false
        ebene(puffer, ab, zeile, quer, z, w, h)
        return true
    }
}
