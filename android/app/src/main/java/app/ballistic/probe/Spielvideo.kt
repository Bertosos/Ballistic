package app.ballistic.probe

import android.content.ContentUris
import android.content.Context
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.system.Os
import app.ballistic.kern.Lesbar
import app.ballistic.kern.Mp4Verbund
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Alle Teile eines Spiels als ein Video. Kopiert wird nichts, die App liest sie hintereinander ([Mp4Verbund]). Gemerkt ist nur, welche es
 * sind; die Adresse „ballistic://spiel/…“ steht überall dort, wo sonst die eines Videos steht. Zum Öffnen immer [Videoquelle] nehmen.
 */
internal class Spielvideo private constructor(val uri: Uri, val name: String, val teile: List<Teil>) {
    /** ab: dort im gemeinsamen Video [s]; beginn: Uhrzeit [ms seit 1970], null: unbekannt */
    class Teil(val uri: Uri, val name: String, val beginn: Long?, val ab: Double, val dauer: Double)

    /** Wann das erste Bild aufgenommen wurde [ms seit 1970]. */
    val beginn get() = teile[0].beginn

    /**
     * Wo im Video diese Uhrzeit ist [s]. Pausen zwischen zwei Aufnahmen fehlen im Video: Was darin geschah, gehört ans Ende der Aufnahme
     * davor. null: Nicht von jedem Teil ist bekannt, wann er begann.
     */
    fun stelle(ms: Long): Double? {
        if (teile.any { it.beginn == null }) return null
        val t = teile.lastOrNull { it.beginn!! <= ms } ?: teile[0]
        val seit = (ms - t.beginn!!) / 1000.0
        return t.ab + if (t === teile.last()) seit else minOf(seit, t.dauer)
    }

    companion object {
        private const val SCHEMA = "ballistic"
        private val ZEIT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
        private fun datei(ctx: Context, uri: Uri) = File(File(ctx.filesDir, "spiele").apply { mkdirs() }, uri.lastPathSegment + ".json")

        fun ist(uri: Uri) = uri.scheme == SCHEMA

        fun lade(ctx: Context, uri: Uri): Spielvideo? {
            if (!ist(uri)) return null
            val j = JSONObject(datei(ctx, uri).readText())
            val t = j.getJSONArray("teile")
            return Spielvideo(uri, j.getString("name"), List(t.length()) { i -> t.getJSONObject(i).run { Teil(Uri.parse(getString("uri")), getString("name"), if (has("beginn")) getLong("beginn") else null, getDouble("ab"), getDouble("dauer")) } })
        }

        /** Merkt sich die Teile in dieser Reihenfolge. Derselbe Satz Teile hat immer dieselbe Adresse, seine Auswertung bleibt also. Wirft, wenn sie nicht zusammenpassen. */
        fun aus(ctx: Context, dateien: List<Videodatei>, zone: ZoneId = ZoneId.systemDefault()): Spielvideo {
            val zeiten = Videoquelle.verbund(ctx, dateien.map { it.uri }, dateien.map { it.name }).zeiten
            val teile = ArrayList<Teil>()
            for ((i, d) in dateien.withIndex()) {
                val vor = dateien.getOrNull(i - 1)
                val folgt = d.eigene != null && vor?.eigene == d.eigene && vor.nr == d.nr - 1
                // Unsere Teile folgen ohne Lücke aufeinander, und der erste nennt seinen Beginn im Namen
                val beginn = if (folgt) teile.last().run { beginn?.plus((1000 * dauer).roundToLong()) } else if (d.eigene != null && d.nr > 1) d.angelegt else d.ausName(zone)
                teile += Teil(d.uri, d.name, beginn, zeiten[i], zeiten[i + 1] - zeiten[i])
            }
            val uri = Uri.parse("$SCHEMA://spiel/" + Ergebnis.kennung(Uri.parse(dateien.joinToString("|") { it.uri.toString() })))
            val name = teile[0].beginn?.let { "Spiel_${LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone).format(ZEIT)}.mp4" } ?: "${dateien[0].name.substringBeforeLast('.')} und ${dateien.size - 1} weitere.mp4"
            val j = JSONObject().put("name", name).put("teile", JSONArray(teile.map { t -> JSONObject().put("uri", t.uri.toString()).put("name", t.name).putOpt("beginn", t.beginn).put("ab", t.ab).put("dauer", t.dauer) }))
            datei(ctx, uri).writeText(j.toString())
            return Spielvideo(uri, name, teile)
        }
    }
}

/** Ein Video, wie es in der Galerie steht. angelegt [ms seit 1970], dauer [s]; 0: unbekannt. */
internal class Videodatei(val uri: Uri, val name: String, val angelegt: Long?, val dauer: Double) {
    private val muster = EIGENE.matchEntire(name)
    /** Kennung der Aufnahme, zu der dieser Teil gehört; null: nicht von dieser App */ val eigene: String? = muster?.groupValues?.get(1)
    val nr: Int = muster?.groupValues?.get(2)?.toInt() ?: 0

    fun ausName(zone: ZoneId): Long? = (eigene ?: FREMDE.find(name)?.run { groupValues[1] + "_" + groupValues[2] })
        ?.let { runCatching { LocalDateTime.parse(it, DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")).atZone(zone).toInstant().toEpochMilli() }.getOrNull() }

    companion object {
        private val EIGENE = Regex("ballistic_(\\d{8}_\\d{6})_(\\d{3})\\.mp4")
        private val FREMDE = Regex("(?<!\\d)(20\\d{6})[_-]?(\\d{6})(?!\\d)")

        fun von(ctx: Context, uri: Uri): Videodatei {
            fun <T> lies(spalte: String, was: (android.database.Cursor) -> T): T? = runCatching { ctx.contentResolver.query(uri, arrayOf(spalte), null, null, null)?.use { if (it.moveToFirst() && !it.isNull(0)) was(it) else null } }.getOrNull()
            return Videodatei(uri, lies(OpenableColumns.DISPLAY_NAME) { it.getString(0) } ?: uri.lastPathSegment ?: "Video", lies(MediaStore.MediaColumns.DATE_ADDED) { 1000 * it.getLong(0) }, 0.0)
        }

        /** Was diese App aufgenommen hat. Nach einer Neuinstallation gehören ihr die alten Videos nicht mehr, dann fehlen sie hier. */
        fun alle(ctx: Context): List<Videodatei> = runCatching {
            val m = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            ctx.contentResolver.query(m, arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DURATION), "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("ballistic%"), null)?.use { c ->
                ArrayList<Videodatei>().apply { while (c.moveToNext()) add(Videodatei(ContentUris.withAppendedId(m, c.getLong(0)), c.getString(1).orEmpty(), c.getLong(2) * 1000, c.getLong(3) / 1000.0)) }
            }
        }.getOrNull().orEmpty().filter { it.eigene != null }
    }
}

/** Von „Aufnahme starten“ bis zum Stoppen; daraus werden mehrere Teile. */
internal class Aufnahme(val teile: List<Videodatei>, zone: ZoneId) {
    val beginn = teile[0].ausName(zone) ?: 0L
    val dauer = teile.sumOf { it.dauer }
    val ende = beginn + (1000 * dauer).toLong()
    /** Fehlende Nummern, etwa weil ein Teil gelöscht ist */ val fehlt = (1..teile.last().nr) - teile.map { it.nr }.toSet()

    companion object {
        private const val PAUSE = 30 * 60_000L // ms; länger macht im Spiel niemand Pause

        /** Alles, was mit höchstens einer halben Stunde Pause vor oder nach diesem Video aufgenommen wurde, das Älteste zuerst. */
        fun zusammen(alle: List<Videodatei>, zu: Videodatei, zone: ZoneId = ZoneId.systemDefault()): List<Aufnahme> {
            if (zu.eigene == null) return emptyList()
            val a = alle.filter { it.eigene != null }.groupBy { it.eigene }.values.map { t -> Aufnahme(t.distinctBy { it.nr }.sortedBy { it.nr }, zone) }.sortedBy { it.beginn }
            val i = a.indexOfFirst { it.teile[0].eigene == zu.eigene }
            if (i < 0) return emptyList()
            var von = i; var bis = i
            while (von > 0 && a[von].beginn - a[von - 1].ende <= PAUSE) von--
            while (bis < a.size - 1 && a[bis + 1].beginn - a[bis].ende <= PAUSE) bis++
            return a.subList(von, bis + 1)
        }
    }
}

/** Öffnet ein einzelnes Video oder alle Teile eines [Spielvideo]. */
internal object Videoquelle {
    fun setze(q: MediaExtractor, ctx: Context, uri: Uri) = quelle(ctx, uri)?.let { q.setDataSource(it) } ?: q.setDataSource(ctx, uri, null)
    fun setze(r: MediaMetadataRetriever, ctx: Context, uri: Uri) = quelle(ctx, uri)?.let { r.setDataSource(it) } ?: r.setDataSource(ctx, uri)
    fun setze(p: MediaPlayer, ctx: Context, uri: Uri) = quelle(ctx, uri)?.let { p.setDataSource(it) } ?: p.setDataSource(ctx, uri)

    fun name(ctx: Context, uri: Uri): String = runCatching { Spielvideo.lade(ctx, uri)?.name }.getOrNull() ?: Videodatei.von(ctx, uri).name

    /** Das Verzeichnis eines ganzen Matches hat viele Megabyte, und beim Auswerten wird das Video oft geöffnet: das letzte behalten. */
    private var gemerkt: Pair<String, Mp4Verbund>? = null

    @Synchronized
    fun verbund(ctx: Context, uris: List<Uri>, namen: List<String>): Mp4Verbund {
        val k = uris.joinToString("|")
        gemerkt?.takeIf { it.first == k }?.let { return it.second }
        val offen = ArrayList<Teildatei>()
        try {
            for ((i, u) in uris.withIndex()) offen += Teildatei(ctx, u, namen[i])
            return Mp4Verbund(offen, namen).also { gemerkt = k to it }
        } finally { offen.forEach { it.close() } }
    }

    private fun quelle(ctx: Context, uri: Uri): MediaDataSource? {
        val s = Spielvideo.lade(ctx, uri) ?: return null
        val v = verbund(ctx, s.teile.map { it.uri }, s.teile.map { it.name })
        val offen = ArrayList<Teildatei>()
        try {
            for (t in s.teile) offen += Teildatei(ctx, t.uri, t.name)
            return Verbundquelle(v.mit(offen), offen)
        } catch (t: Throwable) { offen.forEach { it.close() }; synchronized(this) { gemerkt = null }; throw t }
    }

    private class Teildatei(ctx: Context, uri: Uri, name: String) : Lesbar, Closeable {
        private val fd: ParcelFileDescriptor = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r") }.getOrNull() ?: error("$name lässt sich nicht öffnen. Wurde das Video gelöscht?")
        override val laenge = fd.statSize
        override fun lies(ab: Long, ziel: ByteArray, von: Int, n: Int) = Os.pread(fd.fileDescriptor, ziel, von, n, ab)
        override fun close() = fd.close()
    }

    /** Android liest daraus aus mehreren Threads. Weniger als verlangt zu liefern, heißt dort: Das Video ist zu Ende. */
    private class Verbundquelle(private val v: Lesbar, private val offen: List<Teildatei>) : MediaDataSource() {
        override fun getSize() = v.laenge
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            var da = 0
            while (da < size) { val k = v.lies(position + da, buffer, offset + da, size - da); if (k <= 0) break; da += k }
            return if (da == 0 && size > 0) -1 else da
        }
        override fun close() = offen.forEach { it.close() }
    }
}

/** Fragt nach der Auswahl eines Videos, ob es mit den anderen Teilen des Spiels zusammen ausgewertet werden soll. */
internal object Spielauswahl {
    /** oeffne: dieses Video auswerten; mehrere: noch einmal auswählen, diesmal alle Teile. Vom Hauptthread rufen. */
    fun nimm(ctx: android.app.Activity, uris: List<Uri>, oeffne: (Uri) -> Unit, mehrere: () -> Unit) {
        val zone = ZoneId.systemDefault()
        fun imHintergrund(tu: () -> () -> Unit) = Thread {
            val r = runCatching(tu)
            ctx.runOnUiThread { if (!ctx.isDestroyed) r.getOrElse { t -> { Blatt.frage(ctx, "Das hat nicht geklappt", t.message ?: t.toString(), "OK", nein = null) } }() }
        }.start()
        fun starte(d: List<Videodatei>) = imHintergrund { val u = if (d.size == 1) d[0].uri else Spielvideo.aus(ctx, d, zone).uri; { oeffne(u) } }
        imHintergrund {
            val d = uris.map { Videodatei.von(ctx, it) }
            if (d.size > 1) return@imHintergrund { starte(d.sortedWith(compareBy<Videodatei> { it.ausName(zone) ?: it.angelegt ?: 0L }.thenBy { it.nr }.thenBy { it.name })) }
            val a = Aufnahme.zusammen(Videodatei.alle(ctx), d[0], zone)
            if (a.sumOf { it.teile.size } > 1) { val jeSekunde = bilderJeSekunde(ctx, d[0]); { frage(ctx, d[0], a, jeSekunde, zone, ::starte) { oeffne(uris[0]) }.show() } }
            else if (d[0].nr > 1 || d[0].nr == 1 && a.isEmpty()) { { nurEiner(ctx, d[0], mehrere) { oeffne(uris[0]) }.show() } }
            else { { oeffne(uris[0]) } }
        }
    }

    private fun bilderJeSekunde(ctx: Context, d: Videodatei) = runCatching { Videoquelle.verbund(ctx, listOf(d.uri), listOf(d.name)).run { bilder / zeiten.last() } }.getOrDefault(0.0)

    internal fun frage(ctx: Context, gewaehlt: Videodatei, a: List<Aufnahme>, jeSekunde: Double, zone: ZoneId, zusammen: (List<Videodatei>) -> Unit, einzeln: () -> Unit) = Blatt(ctx, "Ganzes Spiel auswerten?", schliessbar = true).apply {
        fun uhr(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
        val n = a.sumOf { it.teile.size }
        val dabei = a.toMutableSet()
        val dauer = Bausteine.run { ctx.text(16f, GRAU, "") }
        fun zeige() {
            val s = dabei.sumOf { it.dauer }
            dauer.text = if (dabei.isEmpty()) "Wähle mindestens eine Aufnahme." else "Zusammen ${lang(s)}." + if (jeSekunde > 0) " Das Auswerten dauert grob ${lang(s * jeSekunde / TEMPO)}, am besten am Ladegerät." else ""
        }
        if (a.size == 1) hinweis("Dieses Video ist Teil ${gewaehlt.nr} von $n einer Aufnahme von ${uhr(a[0].beginn)} bis ${uhr(a[0].ende)} Uhr.", Bausteine.HELL, 18f)
        else {
            hinweis("Kurz davor oder danach hast du noch mehr aufgenommen. Was gehört zum Spiel?", Bausteine.HELL, 18f)
            for (x in a) inhalt.addView(Bausteine.run { ctx.haken("${uhr(x.beginn)} bis ${uhr(x.ende)} Uhr, ${x.teile.size} ${if (x.teile.size == 1) "Teil" else "Teile"}", true) { an -> if (an) dabei += x else dabei -= x; zeige() } })
        }
        a.filter { it.fehlt.isNotEmpty() }.forEach { hinweis("Aus der Aufnahme von ${uhr(it.beginn)} Uhr fehlt Teil ${it.fehlt.joinToString(", ")}.", Bausteine.GELB) }
        inhalt.addView(dauer)
        zeige()
        antwort("Zusammen auswerten", haupt = true, schliesst = false) { if (dabei.isNotEmpty()) { dismiss(); zusammen(a.filter { it in dabei }.flatMap { it.teile }) } }
        antwort("Nur diesen Teil", tu = einzeln)
    }

    private fun nurEiner(ctx: Context, d: Videodatei, mehrere: () -> Unit, einzeln: () -> Unit) = Blatt(ctx, "Gehören noch mehr Teile dazu?", schliessbar = true).apply {
        hinweis("Das ist Teil ${d.nr} einer Aufnahme. Die anderen findet die App nicht von selbst, etwa weil sie neu installiert wurde.", Bausteine.HELL, 18f)
        hinweis("„Alle auswählen“ öffnet die Dateien noch einmal: lange auf den ersten Teil drücken, dann die anderen antippen.")
        antwort("Alle auswählen", haupt = true, tu = mehrere)
        antwort("Nur diesen Teil", tu = einzeln)
    }

    private const val TEMPO = 80.0 // Bilder je Sekunde; am S23 waren es 55 bis 102

    internal fun lang(s: Double): String { val m = maxOf(1, (s / 60).roundToLong()); return if (m < 60) "$m min" else "%d:%02d Stunden".format(Locale.GERMANY, m / 60, m % 60) }
}
