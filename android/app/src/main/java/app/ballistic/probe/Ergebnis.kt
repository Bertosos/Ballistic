package app.ballistic.probe

import android.content.Context
import android.net.Uri
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Kalibrierung
import app.ballistic.kern.Kamera
import app.ballistic.kern.Linse
import app.ballistic.kern.Seite
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** Was der Player anzeigt. Zeit = Sekunden ab dem ersten Bild. */
class Marke(
    val aufsprung: Boolean, val t: Double, val x: Double, val y: Double, val z: Double,
    val titel: String, val zusatz: String, val urteil: String,
) {
    /** Bei Schlägen ohne messbares Tempo ist auch der Treffpunkt unbekannt (0, 0, 0). */
    val ortBekannt get() = x != 0.0 || y != 0.0
}

/** Auswertung eines Videos, als JSON im privaten Speicher der App. */
class Ergebnis(
    val uri: Uri, val name: String, val breite: Int, val hoehe: Int, val fps: Double,
    val zeitenUs: LongArray, val u: DoubleArray, val v: DoubleArray,
    val kamera: Kamera, val linse: Linse, val marken: List<Marke>, val bericht: String,
) {
    fun speichere(ctx: Context) {
        val j = JSONObject()
            .put("uri", uri.toString()).put("name", name).put("breite", breite).put("hoehe", hoehe).put("fps", fps)
            .put("zeiten", JSONArray(zeitenUs.toList())).put("u", zahlen(u)).put("v", zahlen(v))
            .put("f", kamera.f).put("r", zahlen(kamera.r)).put("t", zahlen(kamera.t)).put("k1", linse.k1).put("k2", linse.k2)
            .put("bericht", bericht)
            .put("marken", JSONArray(marken.map {
                JSONObject().put("aufsprung", it.aufsprung).put("t", it.t).put("x", it.x).put("y", it.y).put("z", it.z)
                    .put("titel", it.titel).put("zusatz", it.zusatz).put("urteil", it.urteil)
            }))
        val ziel = datei(ctx, uri)
        val neu = File(ziel.path + ".neu")
        neu.writeText(j.toString())
        check(neu.renameTo(ziel)) { "Speichern fehlgeschlagen" }
    }

    companion object {
        private fun ordner(ctx: Context) = File(ctx.filesDir, "auswertungen").apply { mkdirs() }

        private fun datei(ctx: Context, uri: Uri): File {
            val h = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
            return File(ordner(ctx), h.take(12).joinToString("") { "%02x".format(it) } + ".json")
        }

        private fun zahlen(d: DoubleArray) = JSONArray(d.map { if (it.isFinite()) it else JSONObject.NULL })
        private fun JSONArray.zahlen() = DoubleArray(length()) { optDouble(it, Double.NaN) }

        fun lade(ctx: Context, uri: Uri): Ergebnis? = datei(ctx, uri).takeIf { it.exists() }?.let { runCatching { lies(it) }.getOrNull() }

        /** Alle gespeicherten Auswertungen, neueste zuerst: Name und Video. */
        fun alle(ctx: Context): List<Pair<String, Uri>> = ordner(ctx).listFiles { f -> f.extension == "json" }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .mapNotNull { f -> runCatching { JSONObject(f.readText()).let { it.getString("name") to Uri.parse(it.getString("uri")) } }.getOrNull() }

        private fun lies(f: File): Ergebnis {
            val j = JSONObject(f.readText())
            val w = j.getInt("breite"); val h = j.getInt("hoehe")
            val z = j.getJSONArray("zeiten"); val m = j.getJSONArray("marken")
            return Ergebnis(
                Uri.parse(j.getString("uri")), j.getString("name"), w, h, j.getDouble("fps"),
                LongArray(z.length()) { z.getLong(it) }, j.getJSONArray("u").zahlen(), j.getJSONArray("v").zahlen(),
                Kamera(j.getDouble("f"), j.getJSONArray("r").zahlen(), j.getJSONArray("t").zahlen(), w, h),
                Linse(j.getDouble("k1"), j.getDouble("k2"), w, h),
                List(m.length()) { i ->
                    m.getJSONObject(i).run {
                        Marke(getBoolean("aufsprung"), getDouble("t"), getDouble("x"), getDouble("y"), getDouble("z"),
                            getString("titel"), getString("zusatz"), getString("urteil"))
                    }
                },
                j.getString("bericht"),
            )
        }

        fun aus(uri: Uri, name: String, w: Int, h: Int, fps: Double, zeiten: LongArray, kal: Kalibrierung, e: Auswerter.Ergebnis, kopf: String): Ergebnis {
            fun s(f: String, vararg a: Any?) = String.format(Locale.GERMANY, f, *a)
            val marken = e.ereignisse.map { q ->
                val wo = if (q.seite == Seite.VORN) "vorn" else "hinten"
                val u = q.urteil
                val m = q.werte
                if (u != null) {
                    val weg = if (u.abstandM >= 0) "im Feld" else "im Aus"
                    Marke(true, q.t, q.ort[0], q.ort[1], q.ort[2], u.text, s("%.0f ± %.0f cm %s", Math.abs(u.abstandM) * 100, u.unsicherM * 100, weg), u.text)
                } else {
                    val art = if (q.aufschlag) "Aufschlag" else "Schlag"
                    val zusatz = if (m == null) "" else s("Abflug %.0f km/h, %s", m.abflugKmh, m.spinText) + if (q.geschaetzt) ", geschätzt" else ""
                    Marke(false, q.t, q.ort[0], q.ort[1], q.ort[2], if (m == null) "$art $wo" else s("%s %s  Ø %.0f km/h", art, wo, m.mittelKmh), zusatz, "")
                }
            }
            val text = kopf + "\n" + e.protokoll.joinToString("\n") +
                s("\n\nSchläge: %d, Aufsprünge: %d", e.ereignisse.count { !it.aufsprung }, e.ereignisse.count { it.aufsprung })
            return Ergebnis(uri, name, w, h, fps, zeiten, e.spur.u, e.spur.v, kal.kamera, kal.linse, marken, text)
        }
    }
}

