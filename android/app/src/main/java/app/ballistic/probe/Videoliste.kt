package app.ballistic.probe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Was die Liste der Videos von jeder Auswertung zeigt. Eine Auswertung ganz zu lesen dauert bei einem langen Match Sekunden, deshalb liegt
 * das Nötige daneben im privaten Speicher und wird nur neu gerechnet, wenn sich Auswertung oder Angaben geändert haben. Alles hier
 * liest Dateien: nie auf dem Hauptthread rufen.
 */
class Videoeintrag(val uri: Uri, val name: String, /** Namen und Sätze, Zahl der Punkte */ val text: String, /** [s] */ val dauer: Double, private val bildZeit: Double) {
    val laenge: String get() = dauer.toInt().let { if (it >= 3600) "%d:%02d:%02d".format(it / 3600, it / 60 % 60, it % 60) else "%d:%02d".format(it / 60, it % 60) }

    /** Bild aus dem ersten Ballwechsel; null, wenn das Video nicht mehr zu lesen ist. */
    fun bild(ctx: Context) = vorschaubild(ctx, uri, bildZeit)

    companion object {
        private const val B = 320
        private const val H = 180
        private fun ordner(ctx: Context) = File(ctx.filesDir, "uebersicht").apply { mkdirs() }

        /** Alle Auswertungen, neueste zuerst; je Datei erst bei Bedarf gelesen. */
        fun alle(ctx: Context): Sequence<Videoeintrag> = File(ctx.filesDir, "auswertungen").listFiles { f -> f.extension == "json" }.orEmpty()
            .sortedByDescending { it.lastModified() }.asSequence().mapNotNull { f -> runCatching { eintrag(ctx, f) }.onFailure { Log.w("Videoliste", "${f.name} nicht lesbar", it) }.getOrNull() }

        private fun eintrag(ctx: Context, f: File): Videoeintrag {
            val angaben = File(File(ctx.filesDir, "wertungen"), f.name)
            val stempel = listOf(FASSUNG, f.lastModified(), f.length(), angaben.lastModified(), angaben.length()).joinToString("-")
            val merker = File(ordner(ctx), f.name)
            runCatching { JSONObject(merker.readText()) }.getOrNull()?.takeIf { it.optString("stempel") == stempel }?.let { return lies(it) }
            val roh = JSONObject(f.readText())
            val uri = Uri.parse(roh.getString("uri"))
            val e = Ergebnis.lade(ctx, uri)
            val w = e?.let { Wertung(ctx, it) }
            val j = JSONObject().put("stempel", stempel).put("uri", uri.toString()).put("name", roh.getString("name"))
                .put("text", if (w == null) "Mit einer älteren Fassung ausgewertet" else beschreibe(w))
                .put("dauer", e?.dauer ?: 0.0).put("bild", e?.punkte?.firstOrNull()?.t ?: 1.0)
            runCatching { merker.writeText(j.toString()) }
            return lies(j)
        }

        private fun lies(j: JSONObject) = Videoeintrag(Uri.parse(j.getString("uri")), j.getString("name"), j.getString("text"), j.getDouble("dauer"), j.getDouble("bild"))

        /** Etwa „Anna – Ben 6:3 2:3 · 86 Punkte, 3 unsicher“. */
        fun beschreibe(w: Wertung): String {
            val n = w.zeilen.count { it.gewertet != null }
            if (n == 0) return "Keine Punkte erkannt"
            val wer = if (w.namen == null) "Ohne Namen" else w.reihe.joinToString(" – ") { w.spieler(it) }
            return wer + w.satzstaende.joinToString("") { s -> " " + w.reihe.joinToString(":") { "${s[it]}" } } +
                " · $n ${if (n == 1) "Punkt" else "Punkte"}" + if (w.offen > 0) ", ${w.offen} unsicher" else ""
        }

        /** Verkleinertes Bild zur Zeit t [s], einmal gelesen und dann gemerkt. */
        fun vorschaubild(ctx: Context, uri: Uri, t: Double): Bitmap? {
            val datei = File(ordner(ctx), Ergebnis.kennung(uri) + ".jpg")
            if (datei.length() > 0) BitmapFactory.decodeFile(datei.path)?.let { return it }
            return runCatching {
                val r = MediaMetadataRetriever()
                try {
                    Videoquelle.setze(r, ctx, uri)
                    r.getScaledFrameAtTime((t * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, B, H)
                } finally { r.release() }
            }.onFailure { Log.w("Videoliste", "Kein Vorschaubild", it) }.getOrNull()?.also { b ->
                runCatching { datei.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } }.onFailure { datei.delete() }
            }
        }

        private const val FASSUNG = 1 // erhöhen, wenn hier etwas anderes stehen soll
    }
}
