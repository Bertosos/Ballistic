package app.ballistic.kern

import java.io.ByteArrayOutputStream

/**
 * Das Ballnetz für eine andere Bildgröße umschreiben: Es besteht nur aus Faltungen, Summen und Hochskalieren, die Gewichte passen
 * also zu jeder Größe, deren Seiten durch 8 teilbar sind. In der Datei (ONNX, Protobuf) stehen die Maße nur an Ein- und Ausgang
 * und bei den Zwischenergebnissen; letztere fallen weg, die rechnet ONNX Runtime selbst aus. So braucht es für die kleineren
 * Bilder keine eigenen Dateien vom Nutzer.
 */
object Netzdatei {
    fun mitGroesse(onnx: ByteArray, breite: Int, hoehe: Int): ByteArray {
        require(breite % 8 == 0 && hoehe % 8 == 0 && breite > 0 && hoehe > 0) { "$breite x $hoehe geht nicht" }
        var graphen = 0
        val aus = felder(onnx, 0, onnx.size) { nr, von, bis -> if (nr != GRAPH) null else { graphen++; graph(onnx, von, bis, breite, hoehe) } }
        require(graphen == 1) { "keine ONNX-Datei" }
        return aus
    }

    private fun graph(q: ByteArray, von: Int, bis: Int, b: Int, h: Int): ByteArray {
        var gesehen = 0
        val aus = felder(q, von, bis) { nr, a, e ->
            when (nr) {
                EINGANG, AUSGANG -> { gesehen++; wert(name(q, a, e), longArrayOf(1, if (nr == EINGANG) 9 else 3, h.toLong(), b.toLong())) }
                ZWISCHEN -> WEG
                else -> null
            }
        }
        require(gesehen == 2) { "nicht das Ballnetz" }
        return aus
    }

    /** ValueInfoProto: Name, Bytes, Maße. */
    private fun wert(name: ByteArray, masse: LongArray): ByteArray {
        val form = ByteArrayOutputStream()
        for (m in masse) form.feld(1, ByteArrayOutputStream().also { it.write(1 shl 3); it.zahl(m) }.toByteArray())
        val tensor = ByteArrayOutputStream().also { it.write(1 shl 3); it.zahl(UINT8); it.feld(2, form.toByteArray()) }
        val typ = ByteArrayOutputStream().also { it.feld(1, tensor.toByteArray()) }
        return ByteArrayOutputStream().also { it.feld(1, name); it.feld(2, typ.toByteArray()) }.toByteArray()
    }

    private fun name(q: ByteArray, von: Int, bis: Int): ByteArray {
        var n = ByteArray(0)
        felder(q, von, bis) { nr, a, e -> if (nr == 1) n = q.copyOfRange(a, e); null }
        return n
    }

    private val WEG = ByteArray(0)

    /** Alle Felder einer Nachricht übernehmen; neu darf den Inhalt eines Felds ersetzen, null lässt ihn stehen, [WEG] lässt das Feld aus. */
    private fun felder(q: ByteArray, von: Int, bis: Int, neu: (Int, Int, Int) -> ByteArray?): ByteArray {
        val aus = ByteArrayOutputStream(bis - von)
        var p = von
        fun zahl(): Long {
            var z = 0L; var s = 0
            while (true) { val b = q[p++].toInt(); z = z or ((b and 127).toLong() shl s); if (b >= 0) return z; s += 7 }
        }
        while (p < bis) {
            val start = p
            val marke = zahl()
            val nr = (marke shr 3).toInt()
            var inhalt: ByteArray? = null
            when ((marke and 7).toInt()) {
                0 -> zahl()
                1 -> p += 8
                2 -> { val n = zahl().toInt(); val a = p; p += n; require(n >= 0 && p <= bis) { "Datei beschädigt" }; inhalt = neu(nr, a, p) }
                5 -> p += 4
                else -> error("Datei beschädigt")
            }
            if (inhalt == null) aus.write(q, start, p - start) else if (inhalt !== WEG) aus.feld(nr, inhalt)
        }
        require(p == bis) { "Datei beschädigt" }
        return aus.toByteArray()
    }

    private fun ByteArrayOutputStream.zahl(z: Long) {
        var r = z
        while (r >= 128) { write((r and 127 or 128).toInt()); r = r shr 7 }
        write(r.toInt())
    }

    private fun ByteArrayOutputStream.feld(nr: Int, inhalt: ByteArray) { zahl((nr shl 3 or 2).toLong()); zahl(inhalt.size.toLong()); write(inhalt) }

    private const val GRAPH = 7 // ModelProto
    private const val EINGANG = 11; private const val AUSGANG = 12; private const val ZWISCHEN = 13 // GraphProto
    private const val UINT8 = 2L
}
