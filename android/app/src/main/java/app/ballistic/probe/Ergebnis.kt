package app.ballistic.probe

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import app.ballistic.kern.Abschlaghoehe
import app.ballistic.kern.Ausgang
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Ballkontakt
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Haende
import app.ballistic.kern.Haltung
import app.ballistic.kern.Kamera
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Linse
import app.ballistic.kern.Messdaten
import app.ballistic.kern.Punktende
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Seite
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** Was der Player anzeigt. Zeit = Sekunden ab dem ersten Bild. Beim Schlag ist titel das Tempo beim Abflug wie vom Radar am Platz, zusatz die Schlagart. */
class Marke(
    val aufsprung: Boolean, val t: Double, val x: Double, val y: Double, val z: Double,
    val titel: String, val zusatz: String, val urteil: String, val fehlerPx: Double, // Aufsprung: Messgenauigkeit im Bild
    /** Schlag: Seite des Schlägers; null in Auswertungen vor 0.9.0 */ val seite: Seite? = null,
    val aufschlag: Boolean = false, /** Tempo gleich nach dem Schlag */ val kmh: Double? = null, val geschaetzt: Boolean = false,
    /** Schlag im Ballwechsel: Ball rechts vom Körper, vom Spieler aus; null: nicht erkannt */ val rechts: Boolean? = null,
    /** Schlag im Ballwechsel: vorn am Netz aus der Luft */ val volley: Boolean = false,
    /** Schlag: Tempo gemessen, aber unglaubwürdig; dann fehlt kmh */ val verworfen: Boolean = false,
    /** Schlag im Ballwechsel: Körperhaltung kurz davor */ val haltung: Haltung? = null,
    /** Aufsprung: Abstand zur Linie [m], im Feld positiv, und wie genau er gemessen ist */ val abstandM: Double? = null, val unsicherM: Double? = null,
) {
    /** Wo ein Aufsprung war; auch Schläge aus alten Auswertungen, denen die Seite fehlt. */
    val wo get() = seite ?: if (y > 0) Seite.HINTEN else Seite.VORN


    /** Bei Schlägen ohne messbares Tempo ist auch der Treffpunkt unbekannt (0, 0, 0). */
    val ortBekannt get() = x != 0.0 || y != 0.0
}

/** Auswertung eines Videos, als JSON im privaten Speicher der App. */
class Ergebnis(
    val uri: Uri, val name: String, val breite: Int, val hoehe: Int, val fps: Double,
    val zeitenUs: LongArray, val u: DoubleArray, val v: DoubleArray,
    val kamera: Kamera, val linse: Linse, val marken: List<Marke>, val bericht: String,
    /** Kameradrehung je Bild; null, wenn die Kamera stillstand. */ val lagen: List<DoubleArray>? = null,
    /** Erkannte Punkte mit dem Vorschlag, wer gewonnen hat; was der Nutzer dazu sagt, steht in [Wertung]. */ var punkte: List<Punktvorschlag> = emptyList(),
    /** Mit einer älteren Fassung ausgewertet: weiter ansehbar, eine neue Auswertung wäre aber besser. */ val veraltet: Boolean = false,
    /** Nur gleich nach dem Auswerten da; [speichere] legt sie als eigene Datei ab. */ internal val messdaten: Messdaten? = null,
) {
    /** So oft hintereinander ließ sich der Ton nicht anhören. Beim nächsten Öffnen versucht es die App noch einmal, aber nicht ewig. */
    var tonGescheitert = 0

    /** Zu den genau gemessenen Aufsprüngen die Animation; es fehlen die, vor denen der Ball zu selten zu sehen war. */
    private val filme: Map<Marke, KnapperBall> by lazy {
        marken.mapNotNull { m ->
            val d = m.abstandM ?: return@mapNotNull null
            val u = m.unsicherM?.takeIf { KnapperBall.genau(m.wo, it, ausAufschlag(m)) } ?: return@mapNotNull null
            KnapperBall.aus(this.u, v, fps, kamera, linse, lagen, m.t, m.x, m.y, marken.lastOrNull { !it.aufsprung && it.t < m.t }?.t ?: 0.0, d, u, m.urteil, ausAufschlag(m))?.let { m to it }
        }.toMap()
    }

    fun film(m: Marke): KnapperBall? = filme[m]

    /** Erster Aufsprung nach einem Aufschlag, auf der anderen Seite: Für ihn gilt das Aufschlagfeld. */
    private fun ausAufschlag(m: Marke) = marken.lastOrNull { it.t < m.t }.let { it != null && it.aufschlag && it.wo != m.wo }

    /** Knapp an der Linie, und es gibt eine Animation dazu. */
    fun knapp(m: Marke) = m in filme && KnapperBall.knapp(m.wo, m.abstandM!!, m.unsicherM!!, ausAufschlag(m))

    /** Schläge und Aufsprünge für Statistik und Schnitt, in derselben Reihenfolge wie [marken]. */
    val ball: List<Ballkontakt> by lazy {
        marken.map { Ballkontakt(it.aufsprung, it.t, it.wo, it.x, it.y, it.aufschlag, it.kmh, it.geschaetzt, it.urteil == "OUT", it.rechts, it.volley, it.z, it.verworfen, it.haltung, knapp(it), abschlaghoehe(it)) }
    }

    /** Aus der Ballspur, also auch bei Auswertungen von früher. Ohne gemessenen Flug ist manchmal auch der Augenblick des Treffens nur erschlossen. */
    private fun abschlaghoehe(m: Marke) =
        if (m.aufschlag && (m.kmh != null || m.verworfen)) Abschlaghoehe.aus(u, v, fps, kamera, linse, lagen, m.t, m.wo) else null
    val dauer get() = zeitenUs.size / fps

    /** Kamera, wie sie bei diesem Bild stand. */
    fun kameraBei(bild: Int): Kamera = lagen?.let { kamera.gedreht(it[bild.coerceIn(0, it.size - 1)]) } ?: kamera

    fun speichere(ctx: Context) {
        val j = JSONObject().put("format", FORMAT).put("tonGescheitert", tonGescheitert)
            .put("uri", uri.toString()).put("name", name).put("breite", breite).put("hoehe", hoehe).put("fps", fps)
            .put("zeiten", JSONArray(zeitenUs.toList())).put("u", zahlen(u)).put("v", zahlen(v))
            .put("f", kamera.f).put("r", zahlen(kamera.r)).put("t", zahlen(kamera.t)).put("k1", linse.k1).put("k2", linse.k2)
            .put("bericht", bericht)
            .put("marken", JSONArray(marken.map {
                JSONObject().put("aufsprung", it.aufsprung).put("t", it.t).put("x", it.x).put("y", it.y).put("z", it.z)
                    .put("titel", it.titel).put("zusatz", it.zusatz).put("urteil", it.urteil).put("fehler", it.fehlerPx)
                    .putOpt("seite", it.seite?.name).put("aufschlag", it.aufschlag).putOpt("kmh", it.kmh).put("geschaetzt", it.geschaetzt).putOpt("rechts", it.rechts).put("volley", it.volley).put("verworfen", it.verworfen)
                    .putOpt("abstand", it.abstandM).putOpt("unsicher", it.unsicherM)
                    .putOpt("haende", it.haltung?.haende?.let { h -> zahlen(doubleArrayOf(h.rechts, h.links)) }) // bis 0.31
                    .putOpt("schultern", it.haltung?.drehung?.let { d -> zahlen(doubleArrayOf(d)) })
            }))
            .put("punkte", JSONArray(punkte.map {
                JSONObject().put("aufschlaege", JSONArray(it.aufschlaege)).put("seite", it.seite.name).put("haelfte", it.haelfte.name)
                    .put("vorn", it.ende.vorn).put("ende", it.ende.t).put("grund", it.ende.grund).put("schlaege", it.ende.schlaege)
                    .put("falls", JSONArray(listOf(Seite.VORN, Seite.HINTEN).map { s -> it.ende.falls(s).run { JSONObject().put("t", t).put("grund", grund).put("schlaege", schlaege).putOpt("winner", winner) } }))
                    .putOpt("hemdHinten", it.hemdHinten?.let(::zahlen)).putOpt("hemdVorn", it.hemdVorn?.let(::zahlen))
            }))
        lagen?.let { l -> j.put("lagen", JSONArray(l.flatMap { w -> w.map { Math.rint(it * 1e6) / 1e6 } })) }
        val ziel = datei(ctx, uri)
        val neu = File(ziel.path + ".neu")
        neu.writeText(j.toString())
        check(neu.renameTo(ziel)) { "Speichern fehlgeschlagen" }
        speichereMessdaten(ctx)
    }

    /** Fehlen sie, etwa bei vollem Speicher, ist die Auswertung trotzdem vollständig. */
    private fun speichereMessdaten(ctx: Context) {
        val ziel = messdatei(ctx, uri)
        ziel.delete()
        val m = messdaten ?: return
        runCatching {
            ZipOutputStream(ziel.outputStream().buffered()).use { z ->
                z.putNextEntry(ZipEntry("messdaten.txt"))
                z.bufferedWriter().apply { m.schreibe(this); flush() } // schließen würde auch das ZIP schließen
                z.closeEntry()
                z.putNextEntry(ZipEntry("bericht.txt"))
                z.write(bericht.toByteArray())
                z.closeEntry()
            }
        }.onFailure { ziel.delete() }
    }

    companion object {
        /** Erhöhen, wenn die Auswertung besser geworden ist: Beim Öffnen älterer Ergebnisse weist die App darauf hin. */
        private const val FORMAT = 29 // seit 0.45.0: hinten auf der ganzen Platzbreite nach dem Spieler gesucht

        /** Bis 0.9.0 stand das Durchschnittstempo im Titel und das beim Abflug darunter: "Ø ~122 km/h", "Abflug 148 km/h\nAufschlag". */
        private fun nurAbflug(titel: String, zusatz: String): Pair<String, String> {
            if (!titel.startsWith("Ø")) return titel to zusatz
            val abflug = Regex("Abflug (.*)").find(zusatz)?.groupValues?.get(1) ?: return "–" to zusatz
            return (if ('~' in titel) "~" else "") + abflug to zusatz.substringAfter('\n', "")
        }

        /** Bis 0.28 stand der Abstand nur gerundet im Text: "7 ± 4 cm im Aus", "1,3 ± 0,1 m im Feld". */
        internal fun abstand(zusatz: String): Pair<Double, Double>? {
            val (d, u, einheit, wo) = Regex("([\\d,]+) ± ([\\d,]+) (cm|m) im (Feld|Aus)").matchEntire(zusatz)?.destructured ?: return null
            fun m(s: String) = s.replace(',', '.').toDouble() / if (einheit == "cm") 100 else 1
            return (if (wo == "Aus") -m(d) else m(d)) to m(u)
        }

        /** Ältere Ergebnisse stimmen nicht mehr und werden nicht gezeigt: Vor 0.5.1 war das Tempo der Schläge von vorn zu niedrig. */
        private const val AELTESTES = 2

        private fun ordner(ctx: Context) = File(ctx.filesDir, "auswertungen").apply { mkdirs() }

        /**
         * Löscht alles, was die App zu diesem Video gespeichert hat: Auswertung, Angaben und Highlights, Messdaten und Bilder. Das Video selbst
         * bleibt, wo es ist. false: Die Auswertung ließ sich nicht löschen.
         */
        fun entferne(ctx: Context, uri: Uri): Boolean {
            val k = kennung(uri)
            for (o in listOf("auswertungen", "wertungen", "messdaten", "uebersicht", "spieler", "unterbrochen"))
                File(ctx.filesDir, o).listFiles { f -> f.name.substringBefore('.') == k }.orEmpty().forEach { it.deleteRecursively() }
            return !datei(ctx, uri).exists()
        }

        fun kennung(uri: Uri) = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        private fun datei(ctx: Context, uri: Uri) = File(ordner(ctx), kennung(uri) + ".json")
        private fun messdatei(ctx: Context, uri: Uri) = File(File(ctx.filesDir, "messdaten").apply { mkdirs() }, kennung(uri) + ".zip")

        fun hatMessdaten(ctx: Context, uri: Uri) = messdatei(ctx, uri).length() > 0

        /**
         * Auswertung einer älteren App-Fassung aus ihren Messdaten neu berechnen: dauert Sekunden statt Minuten und braucht keinen
         * KI-Chip. Nur für den Ton der Aufschläge, die Körperhaltung und den Vergleich der Spieler braucht sie noch einmal das Video; ist
         * es weg, geht es ohne.
         */
        fun frischeAuf(ctx: Context, alt: Ergebnis, abbruch: AtomicBoolean = AtomicBoolean(false), fortschritt: (String) -> Unit = {}): Ergebnis {
            val gelesen = ZipFile(messdatei(ctx, alt.uri)).use { z -> z.getInputStream(z.getEntry("messdaten.txt")).bufferedReader().useLines { Messdaten.lies(it) } }
            val ton = Tonspur(ctx, alt.uri, alt.zeitenUs, alt.fps, abbruch) { p -> fortschritt("Der Ton wird angehört …\n$p %") }
            val haltung = Haltungssuche(ctx, alt.uri, alt.zeitenUs, abbruch, fortschritt = fortschritt)
            val r = gelesen.werteAus(ton::hoere, haltung::sieh)
            val m = r.messdaten!!
            check(!abbruch.get()) { "abgebrochen" }
            val kopf = (alt.bericht.substringBefore("\n\n").lines().filter { !it.startsWith(NACHGERECHNET) && !it.startsWith("Ton: ") && (haltung.bericht.isEmpty() || !it.startsWith(Haltungssuche.ANFANG)) } +
                listOf("$NACHGERECHNET${fassung(ctx)}", ton.bericht, haltung.bericht)).filter { it.isNotEmpty() }.joinToString("\n") + "\n"
            val neu = aus(alt.uri, alt.name, alt.breite, alt.hoehe, alt.fps, alt.zeitenUs, m.kamera, m.linse, r, kopf)
            if (ton.gescheitert) neu.tonGescheitert = alt.tonGescheitert + 1
            // Sind die Spieler schon verglichen, muss das Video dafür nicht noch einmal gelesen werden
            val bekannt = neu.punkte.map { p -> alt.punkte.firstOrNull { abs(it.aufschlaege.last() - p.aufschlaege.last()) < DERSELBE_S && it.seite == p.seite } }
            val verglichen = bekannt.any { it?.hemdHinten != null || it?.hemdVorn != null }
            if (verglichen && bekannt.all { it != null }) {
                neu.punkte = neu.punkte.zip(bekannt) { p, b -> p.mit(b!!.hemdHinten, b.hemdVorn) }
                return neu
            }
            if (neu.punkte.isNotEmpty()) runCatching {
                Dekoder(ctx, alt.uri, null).use { d ->
                    val leer = VideoActivity.leererPlatz(d, abbruch) { p -> fortschritt("Spieler werden verglichen …\n$p %") }
                    neu.punkte = Spielersuche.suche(ctx, alt.uri, d, alt.zeitenUs, m, neu.punkte, leer, m.doppel, abbruch, bekannt.takeIf { verglichen }, fortschritt)
                }
            }.onFailure {
                Log.w("Ergebnis", "Spieler nicht verglichen", it)
                if (verglichen) neu.punkte = neu.punkte.zip(bekannt) { p, b -> if (b == null) p else p.mit(b.hemdHinten, b.hemdVorn) }
            }
            return neu
        }

        private const val TON_VERSUCHE = 3
        private const val DERSELBE_S = 0.4 // s; so weit kann eine neue Fassung einen Aufschlag verschieben, etwa durch den Schlagton
        private const val NACHGERECHNET = "Nachgerechnet mit App "
        fun fassung(ctx: Context) = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName

        fun uhr(t: Double): String {
            val zehntel = Math.round(10 * maxOf(0.0, t)) // erst runden, sonst stünde vor 1:00,0 kurz 0:60,0
            return String.format(Locale.GERMANY, "%d:%04.1f", zehntel / 600, zehntel % 600 / 10.0)
        }

        /** Messdaten mit der Punkteliste in den Ordner Download/Ballistic legen, damit man sie auch im Browser hochladen kann. */
        fun messdatenAblegen(ctx: Context, uri: Uri, name: String, wertung: Wertung): Uri {
            val cr = ctx.contentResolver
            val ziel = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, "Messdaten " + name.substringBeforeLast('.') + ".zip")
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/Ballistic")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }) ?: error("Datei konnte nicht angelegt werden")
            try {
                ZipFile(messdatei(ctx, uri)).use { z ->
                    ZipOutputStream(cr.openOutputStream(ziel)!!.buffered()).use { aus ->
                        aus.putNextEntry(ZipEntry("messdaten.txt"))
                        z.getInputStream(z.getEntry("messdaten.txt")).use { it.copyTo(aus) }
                        for ((n, text) in listOf("bericht.txt" to wertung.bericht(mitNamen = false), "punkte.csv" to wertung.alsDatei(), "spieler.csv" to wertung.farben())) {
                            aus.putNextEntry(ZipEntry(n))
                            aus.write(text.toByteArray())
                        }
                    }
                }
                cr.update(ziel, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            } catch (t: Throwable) {
                cr.delete(ziel, null, null)
                throw t
            }
            return ziel
        }

        private fun zahlen(d: DoubleArray) = JSONArray(d.map { if (it.isFinite()) it else JSONObject.NULL })
        private fun JSONArray.zahlen() = DoubleArray(length()) { optDouble(it, Double.NaN) }

        fun lade(ctx: Context, uri: Uri): Ergebnis? = datei(ctx, uri).takeIf { it.exists() }?.let { runCatching { lies(it) }.getOrNull() }

        /** Auch wahr, wenn die Auswertung von einer älteren Fassung stammt und [lade] sie nicht mehr nimmt. */
        fun gibtEs(ctx: Context, uri: Uri) = datei(ctx, uri).exists()

        /** Alle gespeicherten Auswertungen, neueste zuerst: Name und Video. */
        fun alle(ctx: Context): List<Pair<String, Uri>> = ordner(ctx).listFiles { f -> f.extension == "json" }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .mapNotNull { f -> runCatching { JSONObject(f.readText()).let { it.getString("name") to Uri.parse(it.getString("uri")) } }.getOrNull() }

        private fun ende(p: JSONObject): Punktende {
            val vorn = p.getDouble("vorn")
            val falls = p.optJSONArray("falls") ?: return Punktende(vorn, p.getDouble("ende"), p.getString("grund"), p.optInt("schlaege"))
            val (v, h) = List(2) { i -> falls.getJSONObject(i).run { Ausgang(getDouble("t"), getString("grund"), getInt("schlaege"), if (has("winner")) getDouble("winner") else null) } }
            return Punktende(vorn, v, h)
        }

        private fun JSONObject.haltung(): Haltung? {
            val haende = optJSONArray("haende")?.zahlen()?.let { (r, l) -> Haende(r, l) }
            val drehung = optJSONArray("schultern")?.zahlen()?.single()
            return if (haende == null && drehung == null) null else Haltung(getDouble("t"), Seite.valueOf(getString("seite")), drehung, haende)
        }

        private fun lies(f: File): Ergebnis {
            val j = JSONObject(f.readText())
            val format = j.optInt("format")
            check(format in AELTESTES..FORMAT) { "ältere Auswertung" }
            val w = j.getInt("breite"); val h = j.getInt("hoehe")
            val z = j.getJSONArray("zeiten"); val m = j.getJSONArray("marken")
            return Ergebnis(
                Uri.parse(j.getString("uri")), j.getString("name"), w, h, j.getDouble("fps"),
                LongArray(z.length()) { z.getLong(it) }, j.getJSONArray("u").zahlen(), j.getJSONArray("v").zahlen(),
                Kamera(j.getDouble("f"), j.getJSONArray("r").zahlen(), j.getJSONArray("t").zahlen(), w, h),
                Linse(j.getDouble("k1"), j.getDouble("k2"), w, h),
                List(m.length()) { i ->
                    m.getJSONObject(i).run {
                        val (titel, zusatz) = nurAbflug(getString("titel"), getString("zusatz"))
                        val abstand = if (has("abstand")) getDouble("abstand") to getDouble("unsicher") else if (getBoolean("aufsprung")) abstand(zusatz) else null
                        Marke(getBoolean("aufsprung"), getDouble("t"), getDouble("x"), getDouble("y"), getDouble("z"),
                            titel, zusatz, getString("urteil"), getDouble("fehler"),
                            optString("seite").takeIf { it.isNotEmpty() }?.let { Seite.valueOf(it) }, optBoolean("aufschlag"),
                            if (has("kmh")) getDouble("kmh") else null, optBoolean("geschaetzt"), if (has("rechts")) getBoolean("rechts") else null, optBoolean("volley"), optBoolean("verworfen"),
                            haltung(), abstand?.first, abstand?.second)
                    }
                },
                j.getString("bericht"),
                j.optJSONArray("lagen")?.zahlen()?.let { l -> List(l.size / 3) { l.copyOfRange(3 * it, 3 * it + 3) } },
                j.optJSONArray("punkte")?.let { l ->
                    List(l.length()) { i ->
                        l.getJSONObject(i).run {
                            Punktvorschlag(getJSONArray("aufschlaege").zahlen().toList(), Seite.valueOf(getString("seite")), Haelfte.valueOf(getString("haelfte")),
                                ende(this),
                                optJSONArray("hemdHinten")?.zahlen(), optJSONArray("hemdVorn")?.zahlen())
                        }
                    }
                }.orEmpty(),
                format < FORMAT || j.optInt("tonGescheitert") in 1 until TON_VERSUCHE,
            ).also { it.tonGescheitert = j.optInt("tonGescheitert") }
        }

        fun aus(uri: Uri, name: String, w: Int, h: Int, fps: Double, zeiten: LongArray, kamera: Kamera, linse: Linse, e: Auswerter.Ergebnis, kopf: String): Ergebnis {
            fun s(f: String, vararg a: Any?) = String.format(Locale.GERMANY, f, *a)
            val marken = e.ereignisse.map { q ->
                val u = q.urteil
                val m = q.werte?.takeIf { q.tempoGilt }
                if (u != null) {
                    val d = Math.abs(u.abstandM)
                    val weg = if (u.abstandM >= 0) "im Feld" else "im Aus"
                    val wie = // in Metern stünde bei 1,33 m ± 5 cm „± 0,0“
                        if (u.unsicherM < if (d < 1) 1.0 else 0.5) s("%.0f ± %.0f cm %s", d * 100, u.unsicherM * 100, weg) else s("%.1f ± %.1f m %s", d, u.unsicherM, weg)
                    Marke(true, q.t, q.ort[0], q.ort[1], q.ort[2], u.text, wie, u.text, q.fehlerPx, q.seite, abstandM = u.abstandM, unsicherM = u.unsicherM)
                } else {
                    val art = if (q.aufschlag) "Aufschlag" else if (q.volley) "Volley" else q.werte?.spinText ?: ""
                    Marke(false, q.t, q.ort[0], q.ort[1], q.ort[2], if (m == null) "–" else s("%s%.0f km/h", if (q.geschaetzt) "~" else "", m.abflugKmh), art, "", 0.0, q.seite, q.aufschlag, m?.abflugKmh, q.geschaetzt, q.rechts, q.volley, q.werte != null && m == null, q.haltung)
                }
            }
            val punkte = e.punkte.withIndex().joinToString("") { (i, p) ->
                s("\n%4d.  %s  %s, %s", i + 1, uhr(p.t), if (p.seite == Seite.VORN) "vorn" else "hinten", if (p.haelfte == Haelfte.EINSTAND) "Einstand" else "Vorteil") +
                    p.aufschlaege.drop(1).joinToString("") { ", weiterer Aufschlag " + uhr(it.t) }
            }
            val text = kopf + (if (punkte.isEmpty()) "" else "\nPunktanfänge, am Aufschlag erkannt:$punkte\n") + "\n" + e.protokoll.joinToString("\n") +
                s("\n\nSchläge: %d (davon Aufschläge: %d), Aufsprünge: %d", e.ereignisse.count { !it.aufsprung }, e.ereignisse.count { it.aufschlag },
                    e.ereignisse.count { it.aufsprung })
            return Ergebnis(uri, name, w, h, fps, zeiten, e.spur.u, e.spur.v, kamera, linse, marken, text, e.lagen, e.vorschlaege, messdaten = e.messdaten)
        }
    }
}

