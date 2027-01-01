package app.ballistic.probe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.ActivityOptions
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES20
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.TextView
import app.ballistic.kern.Abschluss
import app.ballistic.kern.Anlass
import app.ballistic.kern.Ausgang
import app.ballistic.kern.Ballnetz
import app.ballistic.kern.Blick
import app.ballistic.kern.Figur
import app.ballistic.kern.Flugbahn
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Haende
import app.ballistic.kern.Haltung
import app.ballistic.kern.Kalibrierung
import app.ballistic.kern.Knalle
import app.ballistic.kern.Kasten
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Koerper
import app.ballistic.kern.Kurzplan
import app.ballistic.kern.Kurzvideo
import app.ballistic.kern.Lage
import app.ballistic.kern.Linse
import app.ballistic.kern.Messdaten
import app.ballistic.kern.Nativ
import app.ballistic.kern.Platz
import app.ballistic.kern.Punktende
import app.ballistic.kern.Punktetafel
import app.ballistic.kern.Punktfilter
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Reihe
import app.ballistic.kern.Satzbeginn
import app.ballistic.kern.Schlagart
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Schnittfolge
import app.ballistic.kern.Schnittregel
import app.ballistic.kern.Seite
import app.ballistic.kern.Statistikwert
import app.ballistic.kern.Statistikzeile
import app.ballistic.kern.Streifen
import app.ballistic.kern.Szene
import app.ballistic.kern.YuvBild
import app.ballistic.kern.Szenenwahl
import app.ballistic.kern.Tafelzeiten
import app.ballistic.kern.Zeitlupe
import app.ballistic.kern.Zwischenstand
import app.ballistic.kern.hypot2
import org.json.JSONObject
import java.nio.ByteBuffer
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Prüft auf einem echten Android (Emulator genügt), was sich am PC nicht testen lässt: Aufnahme in Teilen
 * mit Ton, Lesen eines Videos, Auswertung und bildgenauer Player. Bewusst ohne Testbibliothek:
 *   adb shell am instrument -w app.ballistic.probe.test/app.ballistic.probe.Geraetetest
 */
class Geraetetest : Instrumentation() {
    private val ctx: Context get() = targetContext
    private val szene = Szene(W, H, menschen = true)

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        super.onStart()
        var fehler = 0
        fun pruefe(name: String, tu: () -> Unit) {
            val t = System.nanoTime()
            val r = runCatching(tu)
            val s = "%.1f s".format((System.nanoTime() - t) / 1e9)
            melde(if (r.isSuccess) "OK      $name ($s)" else "FEHLER  $name ($s): ${Log.getStackTraceString(r.exceptionOrNull()).take(1500)}")
            if (r.isFailure) { fehler++; runCatching { foto("fehler$fehler") } }
        }
        pruefe("Aufnahme in zwei Teilen mit Ton", ::teile)
        pruefe("Neuer Teil nach der eingestellten Zeit", ::teileNachZeit)
        pruefe("Ganzes Spiel aus zwei Teilen", ::ganzesSpiel)
        pruefe("Abtastraten des Mikrofons", ::mikrofon)
        pruefe("Auswertung eines Videos", ::auswertung)
        pruefe("Player trifft jedes Bild", ::player)
        pruefe("Vom Ende des Videos zurück", ::vomEnde)
        pruefe("Punkteliste: ansehen, berichtigen, merken", ::punkteliste)
        pruefe("Gewinner antippen vertauscht niemanden", ::gewinnerTauschtNicht)
        pruefe("Breakbälle durchgehen, Satz und Tiebreak von Hand", ::durchgehen)
        pruefe("Player und Punkteliste mit Systemschrift 130 %", ::grosseSchrift)
        pruefe("Statusleiste verdeckt nichts", ::statusleiste)
        pruefe("Bericht", ::bericht)
        pruefe("Wechsel zwischen den Bereichen ohne Flackern", ::bereichswechsel)
        pruefe("Seite Aufnehmen während einer Aufnahme", ::aufnahmeseite)
        pruefe("Aufnahme mit 120 und 60 Bildern, HEVC und H.264", ::bildraten)
        pruefe("Kamerabild für die Garmin-Uhr", ::kamerabild)
        pruefe("Garmin-Uhr: Frage nach dem Auswerten", ::uhrfrage) // Garmin-Uhr
        pruefe("Animation zu knappen Bällen", ::animation)
        pruefe("Statistik und Aufschlagkarte", ::statistik)
        pruefe("Vorhand und Rückhand", ::schlagarten)
        pruefe("Vorhand und Rückhand an der Körperhaltung", ::haltung)
        pruefe("Zwei Sätze in 74 Minuten: Statistik je Satz und Filter", ::ganzesMatch)
        pruefe("Vorschau vor dem Speichern", ::vorschau)
        pruefe("Export mit Einblendung und Ton", ::export)
        pruefe("Knalle in der Tonspur", ::knalle)
        pruefe("Schnitt und Clip", ::schnitt)
        pruefe("Titel vor den Szenen im gespeicherten Video", ::titel)
        pruefe("Dunkler Bildschirm beim Auswerten", ::dunkel)
        pruefe("Auswertung läuft im Hintergrund weiter", ::hintergrund)
        pruefe("Abgebrochene Auswertung geht dort weiter", ::fortsetzen)
        pruefe("Platz einpassen", ::einpassen)
        pruefe("Startbildschirm", ::start0)
        pruefe("Aufnehmen bei ausgeschaltetem Bildschirm", ::bildschirmAus) // zuletzt: Danach ist der Bildschirm vielleicht gesperrt
        melde(if (fehler == 0) "ALLES OK" else "$fehler FEHLER")
        finish(if (fehler == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle())
    }

    private fun melde(s: String) {
        Log.i("Geraetetest", s)
        sendStatus(0, Bundle().apply { putString("stream", s + "\n") })
    }

    // ------------------------------------------------------------ Testvideo über den echten Aufnahmeweg
    /** Der Emulator hat ein Mikrofon; welche Abtastraten es liefert, ist seine Sache. */
    private fun mikrofon() {
        val zeilen = Mikrofon.probe(ctx)
        zeilen.forEach { melde("  $it") }
        check(zeilen.size == 3 && zeilen[0].startsWith("48 kHz verlangt: ") && "liefert" in zeilen[0]) { "48 kHz gehen nicht: ${zeilen[0]}" }
    }

    private fun schreibe(name: String, mitTon: Boolean, trenneBei: Int, teilUs: Long = 60_000_000L): List<Uri> {
        szene.leer // vorher rechnen: Danach muss es ungefähr in Echtzeit gehen, sonst läuft der Ton davon
        val aus = Teilschreiber(ctx, name, mitTon, teilUs, ::melde)
        val ton = if (mitTon) Tonaufnahme(ctx, aus) else null
        warte("Ton bereit") { if (aus.tonBereit) true else null } // sonst fehlt die erste Sekunde
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val basis = System.nanoTime() / 1000
        val bild = YuvBild(W, H)
        val n = szene.bilder(FPS.toDouble())
        var i = 0
        var ende = false
        while (!ende) {
            val e = if (i <= n) codec.dequeueInputBuffer(10_000) else -1
            if (e >= 0) {
                if (i == n) {
                    codec.queueInputBuffer(e, 0, 0, zeit(basis, i), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                } else {
                    if (i == trenneBei) {
                        aus.trenne()
                        codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
                    }
                    szene.zeichne(bild, i / FPS.toDouble())
                    val z = codec.getInputImage(e)!!
                    for ((nr, q) in listOf(bild.y, bild.u, bild.v).withIndex()) {
                        val p = z.planes[nr]
                        val b = if (nr == 0) W else W / 2
                        val zeile = ByteArray((b - 1) * p.pixelStride + 1)
                        for (y in 0 until q.size / b) {
                            p.buffer.position(y * p.rowStride)
                            if (p.pixelStride == 1) { p.buffer.put(q, y * b, b); continue }
                            // U und V liegen verschränkt: das jeweils andere Byte stehen lassen
                            p.buffer.get(zeile).position(y * p.rowStride)
                            for (x in 0 until b) zeile[x * p.pixelStride] = q[y * b + x]
                            p.buffer.put(zeile)
                        }
                    }
                    codec.queueInputBuffer(e, 0, W * H * 3 / 2, zeit(basis, i), 0)
                }
                i++
            }
            while (true) {
                val o = codec.dequeueOutputBuffer(info, 0)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { aus.bildFormat(codec.outputFormat); continue }
                if (o < 0) break
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) aus.bild(codec.getOutputBuffer(o)!!, info)
                ende = ende || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(o, false)
            }
        }
        codec.stop()
        codec.release()
        // Der Ton läuft in Echtzeit: warten, bis er so lang ist wie das Bild
        if (ton != null) { Thread.sleep(500 + maxOf(0L, zeit(basis, n) / 1000 - System.nanoTime() / 1_000_000)); melde("  " + ton.stopp()) }
        aus.ende()
        return aus.fertigeTeile.sortedBy { it.toString() }
    }

    private fun zeit(basis: Long, i: Int) = basis + i * 1_000_000L / FPS

    private fun teile() {
        val t = schreibe("ballistic_20260102_030405", mitTon = true, trenneBei = 40)
        zweiTeile = t
        check(t.size == 2) { "${t.size} Teile statt 2" }
        var bilder = 0
        for (u in t) {
            val x = MediaExtractor().apply { setDataSource(ctx, u, null) }
            val arten = (0 until x.trackCount).map { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!! }
            check(arten.any { it.startsWith("audio/") } && arten.any { it.startsWith("video/") }) { "Spuren: $arten" }
            x.release()
            Dekoder(ctx, u, null).use { d ->
                val z = d.zeiten()
                check(z.first() in 0..40_000) { "Teil beginnt bei ${z.first()} µs" }
                var n = 0
                while (true) { val o = d.naechstes(); if (o < 0) break; d.zeige(o, false); n++ }
                check(n == z.size) { "$n Bilder gelesen, ${z.size} in der Datei" }
                bilder += n
            }
        }
        check(bilder == szene.bilder(FPS.toDouble())) { "$bilder Bilder in den Teilen statt ${szene.bilder(FPS.toDouble())}" }
    }

    private var zweiTeile = emptyList<Uri>()

    /** Der Wechsel nach der eingestellten Zeit; die nächste Datei ist dann schon angelegt, und am Ende bleibt keine leere übrig. */
    private fun teileNachZeit() {
        val t = schreibe("ballistic_20260102_040506", mitTon = false, trenneBei = -1, teilUs = 1_000_000L)
        try {
            check(t.size >= 2) { "${t.size} Teile" }
            val bilder = t.sumOf { u -> Dekoder(ctx, u, null).use { it.zeiten().size } }
            check(bilder == szene.bilder(FPS.toDouble())) { "$bilder Bilder in ${t.size} Teilen statt ${szene.bilder(FPS.toDouble())}" }
            val m = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val da = ctx.contentResolver.query(m, arrayOf(MediaStore.Video.Media._ID), Bundle().apply {
                putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?")
                putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("%20260102_040506%"))
                if (android.os.Build.VERSION.SDK_INT >= 30) putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }, null)!!.use { it.count }
            check(da == t.size) { "$da Einträge in der Galerie für ${t.size} Teile" }
        } finally { t.forEach { ctx.contentResolver.delete(it, null, null) } }
    }

    /** Zwei Teile, zu lesen, zu hören und auszuwerten wie ein Video. */
    private fun ganzesSpiel() {
        val t = zweiTeile
        check(t.size == 2) { "Die Teile fehlen" }
        try {
            val gefunden = Aufnahme.zusammen(Videodatei.alle(ctx), Videodatei.von(ctx, t[1]))
            check(gefunden.singleOrNull()?.teile?.map { it.uri } == t) { "Gefunden: ${gefunden.map { a -> a.teile.map { it.name } }}, gesucht: $t" }
            val s = Spielvideo.aus(ctx, gefunden[0].teile)
            check(s.name == "Spiel_20260102_030405.mp4" && Videoquelle.name(ctx, s.uri) == s.name) { s.name }
            val einzeln = t.map { u -> Dekoder(ctx, u, null).use { it.zeiten() } }
            Dekoder(ctx, s.uri, null).use { d ->
                val z = d.zeiten()
                check(z.size == einzeln.sumOf { it.size }) { "${z.size} Bilder statt ${einzeln.sumOf { it.size }}" }
                val abstand = z.toList().zipWithNext { a, b -> b - a }
                melde("  Naht: ${abstand[einzeln[0].size - 1]} µs, sonst ${abstand.min()} bis ${abstand.max()} µs")
                check(abstand[einzeln[0].size - 1] in 800_000L / FPS..1_200_000L / FPS) { "Lücke an der Naht" }
                var n = 0; var zuletzt = -1L
                while (true) { val o = d.naechstes(); if (o < 0) break; check(d.zeitUs > zuletzt) { "Bild $n in falscher Reihenfolge" }; zuletzt = d.zeitUs; d.zeige(o, false); n++ }
                check(n == z.size) { "$n Bilder gelesen, ${z.size} im Verzeichnis" }
                // Mitten in den zweiten Teil springen
                d.springe(z[einzeln[0].size + 5]); val o = d.naechstes(); check(o >= 0 && d.zeitUs >= z[einzeln[0].size]) { "Sprung landet bei ${d.zeitUs}" }; d.zeige(o, false)
            }
            checkNotNull(Begleitton.oeffne(ctx, s.uri)) { "Kein Ton beim Abspielen" }.close()
            checkNotNull(Videoeintrag.vorschaubild(ctx, s.uri, 0.5)) { "Kein Vorschaubild" }
            val nein = AtomicBoolean(false)
            val bg = Dekoder(ctx, s.uri, null).use { VideoActivity.leererPlatz(it, nein) { } }
            val k = Kalibrierung.ausLinien(bg.grau(), grob())
            val e = VideoActivity.werteVideoAus(ctx, s.uri, s.name, bg, k, Szene.GELB_NETZ, "Ersatznetz", true, false, false, false, nein) { _, _ -> }
            check(e.zeitenUs.size == szene.bilder(FPS.toDouble())) { "${e.zeitenUs.size} Bilder ausgewertet" }
            e.marken.first { it.aufsprung }.let { b -> szene.pruefeAufsprung(b.t, b.x, b.y)?.let { error(it) } }
            check(e.messdaten!!.knalle != null) { "Die Tonspur wurde nicht gehört" }
        } finally { t.forEach { ctx.contentResolver.delete(it, null, null) } }
        check("gelöscht" in runCatching { Dekoder(ctx, Spielvideo.aus(ctx, t.map { Videodatei(it, "weg.mp4", null, 0.0) }).uri, null).close() }.exceptionOrNull()?.message.orEmpty()) { "Fehlt ein Teil, muss das dastehen" }
    }

    // ------------------------------------------------------------ Auswertung und Anzeige
    private val video by lazy { schreibe("geraetetest_ganz", mitTon = true, trenneBei = -1).single() }
    private var ergebnis: Ergebnis? = null
    private var gemessen = "" // Messdaten der Auswertung ohne Unterbrechung

    private fun grob() = PUNKTE.withIndex().associate { (i, n) ->
        val q = Platz.PUNKTE.getValue(n)
        val p = szene.kamera.projiziere(q[0], q[1])
        n to doubleArrayOf(p[0] + if (i % 2 == 0) 4 else -4, p[1] + if (i % 3 == 0) 3 else -3)
    }

    private fun auswertung() {
        val nein = AtomicBoolean(false)
        val bg = Dekoder(ctx, video, null).use { VideoActivity.leererPlatz(it, nein) { } }
        val k = Kalibrierung.ausLinien(bg.grau(), grob())
        melde("  Kamera %.2f m hoch (richtig: 3,00), Linien %.2f px".format(k.kamera.zentrum[2], k.fehlerPx))
        check(kotlin.math.abs(k.kamera.zentrum[2] - 3) < 0.15) { "Kamerahöhe ${k.kamera.zentrum[2]}" }
        val e = VideoActivity.werteVideoAus(ctx, video, "Gerätetest", bg, k, Szene.GELB_NETZ, "Ersatznetz", true, false, false, false, nein) { _, _ -> }
        melde("  " + e.bericht.replace("\n", "\n  "))
        check(e.zeitenUs.size == szene.bilder(FPS.toDouble())) { "${e.zeitenUs.size} Bilder" }
        val b = e.marken.first { it.aufsprung }
        szene.pruefeAufsprung(b.t, b.x, b.y)?.let { error(it) }
        // Die Pixelschleifen in C müssen auch auf dem Handy genau dasselbe liefern wie in Kotlin
        check(Nativ.an) { "libballistic.so nicht geladen" }
        val ohneC = try {
            Nativ.an = false
            VideoActivity.werteVideoAus(ctx, video, "Gerätetest", bg, k, Szene.GELB_NETZ, "Ersatznetz", true, false, false, false, nein) { _, _ -> }
        } finally { Nativ.an = true }
        melde("  nur Kotlin: " + ohneC.bericht.lines().first { "Bilder je Sekunde" in it })
        gemessen = e.messdaten!!.text()
        check(e.messdaten!!.knalle != null && "Stellen" in e.bericht) { "Die Tonspur wurde nicht gehört" }
        check(ohneC.messdaten!!.text() == gemessen) { "C und Kotlin rechnen verschieden" }
        e.speichere(ctx)
        val g = Ergebnis.lade(ctx, video) ?: error("Gespeichertes Ergebnis nicht lesbar")
        check(g.marken.size == e.marken.size && g.u.contentEquals(e.u) && g.zeitenUs.contentEquals(e.zeitenUs) && !g.veraltet) { "Gespeichertes weicht ab" }
        // Messdaten: über die Download-Ablage gelesen ergeben sie dieselbe Auswertung
        check(Ergebnis.hatMessdaten(ctx, video)) { "Messdaten fehlen" }
        val ablage = Ergebnis.messdatenAblegen(ctx, video, "Gerätetest.mp4", Wertung(ctx, e))
        try {
            ZipInputStream(ctx.contentResolver.openInputStream(ablage)!!).use { z ->
                check(z.nextEntry.name == "messdaten.txt") { "Messdaten nicht im ZIP" }
                val nach = z.bufferedReader().useLines { Messdaten.lies(it) }.werteAus()
                check(nach.ereignisse.size == e.marken.size && nach.spur.u.contentEquals(e.u)) { "Messdaten ergeben etwas anderes" }
            }
        } finally { ctx.contentResolver.delete(ablage, null, null) }
        // Ergebnisse der vorigen Fassung bleiben ansehbar
        val datei = File(ctx.filesDir, "auswertungen").listFiles()!!.maxBy { it.lastModified() }
        val neu = datei.readText()
        datei.writeText(JSONObject(neu).put("format", 3).apply { remove("punkte") }.toString())
        val alt = Ergebnis.lade(ctx, video)
        datei.writeText(neu)
        check(alt != null && alt.veraltet && alt.marken.size == e.marken.size && alt.punkte.isEmpty()) { "Ältere Auswertung nicht lesbar" }
        // und lassen sich aus ihren Messdaten auf den neuen Stand bringen
        val frisch = Ergebnis.frischeAuf(ctx, alt)
        datei.writeText(JSONObject(neu).put("format", 6).toString())
        val frisch6 = Ergebnis.frischeAuf(ctx, Ergebnis.lade(ctx, video)!!)
        datei.writeText(neu)
        check(frisch6.punkte.single().hemdVorn.contentEquals(e.punkte.single().hemdVorn) && frisch6.punkte.single().ende.schlaege == 1) { "Auffrischen von 0.8.0 verliert etwas" }
        check(g.ball.map { listOf(it.t, it.seite, it.aufschlag, it.kmh, it.geschaetzt) } == e.ball.map { listOf(it.t, it.seite, it.aufschlag, it.kmh, it.geschaetzt) }) { "Schläge falsch gespeichert" }
        check(!frisch.veraltet && frisch.punkte.map { it.t to it.ende.vorn } == e.punkte.map { it.t to it.ende.vorn } && frisch.marken.size == e.marken.size) { "Aufgefrischtes weicht ab" }
        check(g.punkte.map { it.ende.grund } == e.punkte.map { it.ende.grund } && g.punkte.size == 1) { "${g.punkte.size} Punkte gespeichert statt 1" }
        // Die Hemden der beiden Spieler, noch einmal aus dem Video gelesen, gespeichert und aufgefrischt
        for ((was, p) in listOf("ausgewertet" to e, "gespeichert" to g, "aufgefrischt" to frisch).map { it.first to it.second.punkte.single() }) {
            for ((hemd, soll) in listOf(p.hemdHinten to Szene.HEMD_HINTEN, p.hemdVorn to Szene.HEMD_VORN)) {
                check(hemd != null && soll.indices.all { kotlin.math.abs(hemd[it] - soll[it]) < 12 }) { "Hemd $was: ${hemd?.toList()} statt ${soll.toList()}" }
            }
        }
        melde("  Hemden hinten ${e.punkte[0].hemdHinten!!.toList()}, vorn ${e.punkte[0].hemdVorn!!.toList()}")
        fun fragen() = Spielersuche.fragen(ctx, video, Wertung(ctx, e).zeilen, alle = true)
        check(fragen().map { it.seite } == listOf(Seite.VORN, Seite.HINTEN)) { "Bilder der Spieler: ${fragen().map { it.seite }}" }
        // Rückt eine neue Auswertung den Aufschlag ein wenig, gehören die Bilder trotzdem noch dazu; die eines anderen Punkts nicht
        val bilder = File(File(ctx.filesDir, "spieler"), Ergebnis.kennung(video))
        fun rueckeBilder(ms: Long) = bilder.listFiles()!!.forEach { b -> val (t, wo) = b.name.split("_"); check(b.renameTo(File(bilder, "${t.toLong() + ms}_$wo"))) { "Umbenennen" } }
        for ((ms, soll) in listOf(-70L to 2, 5000L to 0, -4930L to 2)) { rueckeBilder(ms); check(fragen().size == soll) { "${fragen().size} Bilder statt $soll, um $ms ms gerückt" } }
        // Nach einem Update fehlt nur ein Punkt: Der andere behält seine Farben und Bilder, ohne dass sein Video noch einmal gelesen wird
        val p = e.punkte.single()
        val halb = Dekoder(ctx, video, null).use { d ->
            val leer = VideoActivity.leererPlatz(d, AtomicBoolean(false)) {}
            Spielersuche.suche(ctx, video, d, e.zeitenUs, e.messdaten!!, listOf(p, p), leer, false, AtomicBoolean(false), listOf(p.mit(null, doubleArrayOf(1.0, 2.0, 3.0)), null)) {}
        }
        check(halb[0].run { hemdHinten == null && hemdVorn!!.toList() == listOf(1.0, 2.0, 3.0) } && halb[1].hemdVorn.contentEquals(p.hemdVorn) && fragen().size == 2) { "Nachmessen einzelner Punkte" }
        // Zwei Punkte, zu beiden gibt es Bilder. Beim zweiten war vorn keine Kleidung zu messen: Da ist vielleicht nur leerer Platz zu sehen
        val spaeter = p.t + 20
        for (b in bilder.listFiles()!!) b.name.split("_").let { (t, wo) -> b.copyTo(File(bilder, "${t.toLong() + 20_000}_$wo")) }
        val zwei = Punktetafel.zeilen(listOf(p, Punktvorschlag(listOf(spaeter), p.seite, Haelfte.VORTEIL, Punktende(0.9, spaeter + 1, "Test"), p.hemdHinten, null)), emptyList())
        fun vorn(alle: Boolean, unklar: Set<String>) = Spielersuche.fragen(ctx, video, zwei, alle, unklar).filter { it.seite == Seite.VORN }
        val gut = vorn(false, emptySet()).single()
        check(gut.zeile === zwei[0]) { "Zuerst kommt das Bild bei ${gut.zeile.punkt.t} s" }
        // Nicht zu erkennen: Dann kommt ein anderes und nie wieder dasselbe. Nur wer alle sehen will, bekommt es noch einmal
        val anderes = vorn(false, setOf(gut.name)).single()
        check(anderes.zeile === zwei[1] && vorn(false, setOf(gut.name, anderes.name)).isEmpty()) { "Unklares Bild kommt wieder" }
        check(vorn(true, setOf(gut.name, anderes.name)).size == 1) { "Unklares Bild lässt sich nicht berichtigen" }
        bilder.listFiles()!!.filter { it.name.substringBefore('_').toLong() > spaeter * 1000 - 2000 }.forEach { it.delete() }
        check(fragen().size == 2) { "Aufräumen" }
        ergebnis = g
    }

    /** Rauschen mit drei Schlägen als AAC, wie ihn die Aufnahme schreibt. */
    private fun knalle() {
        val rate = 48_000
        val schlaege = doubleArrayOf(1.0, 2.5, 3.1)
        val zufall = java.util.Random(3)
        val pcm = ShortArray(4 * rate) { i ->
            val t = i / rate.toDouble()
            val laut = 0.003 + schlaege.sumOf { if (t >= it) 0.7 * Math.exp((it - t) / 0.015) else 0.0 }
            (32000 * laut * (zufall.nextDouble() * 2 - 1)).toInt().toShort()
        }
        val datei = File(ctx.cacheDir, "knalle.m4a")
        val mux = MediaMuxer(datei.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var i = 0; var zu = false; var spur = -1
        while (true) {
            val e = if (zu) -1 else codec.dequeueInputBuffer(10_000)
            if (e >= 0) {
                val b = codec.getInputBuffer(e)!!.order(java.nio.ByteOrder.nativeOrder())
                val n = minOf(1024, pcm.size - i)
                b.asShortBuffer().put(pcm, i, n)
                zu = i + n == pcm.size
                codec.queueInputBuffer(e, 0, 2 * n, i * 1_000_000L / rate, if (zu) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                i += n
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { spur = mux.addTrack(codec.outputFormat); mux.start() }
            if (o < 0) continue
            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) mux.writeSampleData(spur, codec.getOutputBuffer(o)!!, info)
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        codec.release(); mux.stop(); mux.release()
        try {
            val bilder = LongArray(121) { it * 1_000_000L / 30 }
            fun hoere(vararg stellen: ClosedFloatingPointRange<Double>, uri: Uri = Uri.fromFile(datei)): Pair<Knalle?, Tonspur> {
                val ton = Tonspur(ctx, uri, bilder, 30.0, AtomicBoolean(false))
                return ton.hoere(stellen.toList()).also { k -> melde("  Knalle bei ${k?.t?.joinToString { "%.3f".format(it) }} s. ${ton.bericht}") } to ton
            }
            val t = hoere(0.5..3.9).first!!.t.toList()
            // Einzeln angesprungen, gibt es dieselben Zeiten, und dazwischen hört niemand hin
            val stellen = arrayOf(0.6..1.4, 1.7..2.3, 2.35..2.8, 2.9..3.6)
            val einzeln = hoere(*stellen).first!!
            check(einzeln.gehoert == stellen.toList()) { "gehört: ${einzeln.gehoert}" }
            check(einzeln.t.size == t.size && einzeln.t.zip(t).all { (a, b) -> kotlin.math.abs(a - b) < 0.003 }) { "Einzeln gehört, knallt es woanders" }
            val (nur, _) = hoere(0.6..1.4, 2.9..3.6)
            check(nur!!.t.size == 2) { "Zwischen den Stellen gehört" }
            // Wo das Video keinen Ton hat, gilt es nicht als still
            check(hoere(0.6..1.4, 3.5..4.8).first!!.gehoert == listOf(0.6..1.4)) { "Nach dem Ende des Tons gehört" }
            // Geht es gar nicht, steht das im Bericht
            val (nichts, kaputt) = hoere(0.6..1.4, uri = Uri.fromFile(File(ctx.cacheDir, "gibt_es_nicht.m4a")))
            check(nichts == null && kaputt.gescheitert && "aufgegeben" in kaputt.bericht) { "Fehler nicht gemeldet" }
            // Der Encoder darf alles um dieselbe kurze Zeit verschieben, das gleicht der Versatz aus
            check(t.size == 3 && t.zip(schlaege.toList()).all { (ist, soll) -> kotlin.math.abs(ist - soll) < 0.08 && kotlin.math.abs(ist - soll - t[0] + schlaege[0]) < 0.005 }) { "Knalle an der falschen Stelle" }
        } finally { datei.delete() }
    }

    private fun oeffne(klasse: Class<*>, uri: Uri?): Activity {
        val a = startActivitySync(Intent(ctx, klasse).setData(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitForIdleSync()
        return a
    }

    private fun alle(v: View): Sequence<View> = sequence {
        yield(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) v.getChildAt(i)?.let { yieldAll(alle(it)) }
    }

    private inline fun <reified T : View> suche(a: Activity, passt: (T) -> Boolean = { true }): T? =
        alle(a.window.decorView).filterIsInstance<T>().firstOrNull(passt)

    private fun <T> warte(was: String, ms: Long = 20_000, f: () -> T?): T {
        val bis = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < bis) {
            f()?.let { return it }
            Thread.sleep(50)
        }
        error("Zeit abgelaufen: $was")
    }

    /** Mitte des Knopfs auf dem Bildschirm; er muss ganz zu sehen und frei von System-Leisten und Kameraloch sein. */
    private fun mitte(a: Activity, text: String): FloatArray = mitte(a, finde(a, text), text)

    /** Was Vorlesen nennt: der eigene Name eines Knopfs, sonst sein Text. */
    private fun name(b: Button) = (b.contentDescription ?: b.text).toString()

    /** Knopf nach seinem Namen. Trägt ihn keiner, zählt der Text allein, etwa „ganz“ (heißt „Ganzen Ballwechsel abspielen“). */
    private fun finde(a: Activity, text: String): Button = warte("Knopf $text") {
        suche<Button>(a) { name(it) == text && it.isShown && it.width > 0 } ?: suche<Button>(a) { it.text.toString() == text && it.isShown && it.width > 0 }
    }

    /** Der Knopf ist ganz zu sehen, und er ist gewählt (gelb) oder eben nicht. */
    private fun gilt(a: Activity, text: String, ja: Boolean = true) {
        val b = finde(a, text)
        mitte(a, b, text)
        check(b.isSelected == ja) { "„$text“ ist ${if (ja) "nicht " else ""}gewählt" }
    }

    private fun mitte(a: Activity, b: View, text: String): FloatArray {
        val teil = Rect(); val ganz = Rect(); val frei = Rect()
        val ort = IntArray(2)
        runOnMainSync {
            if (!b.getGlobalVisibleRect(teil)) teil.setEmpty()
            b.getLocationInWindow(ort)
            ganz.set(ort[0], ort[1], ort[0] + b.width, ort[1] + b.height)
            val decor = a.window.decorView
            val r = decor.rootWindowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            frei.set(r.left, r.top, decor.width - r.right, decor.height - r.bottom)
            b.getLocationOnScreen(ort)
        }
        check(teil == ganz && frei.contains(ganz)) { "Knopf „$text“ verdeckt: Lage $ganz, sichtbar $teil, frei $frei" }
        return floatArrayOf(ort[0] + ganz.width() / 2f, ort[1] + ganz.height() / 2f)
    }

    /** Rollt so weit, wie man es mit dem Finger täte, wenn der Knopf weiter unten steht. */
    private fun rolleZu(b: View) {
        Thread.sleep(100) // bis alles seinen Platz hat
        runOnMainSync { b.requestRectangleOnScreen(Rect(0, 0, b.width, b.height), true) }
        Thread.sleep(100)
    }

    /** Echte Berührung, damit auch auffällt, wenn etwas über dem Knopf liegt. */
    private fun tippe(a: Activity, text: String) = tippe(mitte(a, text))

    private fun tippe(ort: FloatArray) {
        val (x, y) = ort
        val t = SystemClock.uptimeMillis()
        for (art in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), art, x, y, 0)
            sendPointerSync(e)
            e.recycle()
        }
        waitForIdleSync()
    }

    /** Finger von a nach b ziehen (je ein Paar x, y); zwei Finger zoomen. Punkte bezogen auf die Ansicht v. */
    private fun ziehe(v: View, vararg finger: Pair<FloatArray, FloatArray>, haltMs: Long = 0) {
        val ort = IntArray(2)
        runOnMainSync { v.getLocationOnScreen(ort) }
        val t = SystemClock.uptimeMillis()
        val art = Array(finger.size) { MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        fun sende(aktion: Int, wo: Float, n: Int = finger.size) {
            val k = Array(n) { i ->
                MotionEvent.PointerCoords().apply {
                    x = ort[0] + finger[i].first[0] + wo * (finger[i].second[0] - finger[i].first[0])
                    y = ort[1] + finger[i].first[1] + wo * (finger[i].second[1] - finger[i].first[1])
                    pressure = 1f; size = 1f
                }
            }
            val e = MotionEvent.obtain(t, SystemClock.uptimeMillis(), aktion, n, art, k, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            sendPointerSync(e)
            e.recycle()
        }
        val zweiter = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        sende(MotionEvent.ACTION_DOWN, 0f, 1)
        if (finger.size > 1) sende(MotionEvent.ACTION_POINTER_DOWN or zweiter, 0f)
        Thread.sleep(haltMs)
        for (i in 1..10) { sende(MotionEvent.ACTION_MOVE, i / 10f); Thread.sleep(15) }
        if (finger.size > 1) sende(MotionEvent.ACTION_POINTER_UP or zweiter, 1f)
        sende(MotionEvent.ACTION_UP, 1f, 1)
        waitForIdleSync()
    }

    /** Eintrag oder Knopf im offenen Dialog antippen. */
    private fun klicke(text: String, nur: Boolean = true) {
        fun liste(n: AccessibilityNodeInfo): AccessibilityNodeInfo? = if (n.isScrollable && n.className == "android.widget.ListView") n else (0 until n.childCount).firstNotNullOfOrNull { k -> n.getChild(k)?.let(::liste) }
        var vergebens = 0
        val n = warte("Eintrag $text") { // Knöpfe in Dialogen zeigen ihren Text in Großbuchstaben
            val fenster = uiAutomation.rootInActiveWindow
            fenster?.findAccessibilityNodeInfosByText(text)?.firstOrNull { it.text?.toString().equals(text, ignoreCase = true) || it.contentDescription?.toString() == text }
                // Steht er in einem langen Menü weiter unten, rollt man dorthin
                ?: null.also { if (++vergebens % 20 == 0) fenster?.let(::liste)?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }
        }
        check(!nur || n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "„$text“ lässt sich nicht antippen" }
        waitForIdleSync()
    }

    /** Im offenen Blatt antippen; danach muss es gewählt sein. */
    private fun waehle(text: String) {
        val n = warte("Auswahl $text") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.firstOrNull { it.text?.toString() == text } }
        check(n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "„$text“ lässt sich nicht wählen" }
        waitForIdleSync()
        gewaehlt(text)
    }

    private fun gewaehlt(text: String) = warte("$text ist gewählt") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(text)?.firstOrNull { it.text?.toString() == text && it.isSelected } }

    private fun hakeAn(beschreibung: String) {
        val n = warte("Haken $beschreibung") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(beschreibung)?.firstOrNull { it.isCheckable } }
        check(!n.isChecked && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "„$beschreibung“ lässt sich nicht anhaken" }
        waitForIdleSync()
    }

    /** In ein Textfeld im offenen Dialog schreiben. */
    private fun trageEin(feld: String, text: String) {
        val n = warte("Feld $feld") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(feld)?.firstOrNull { it.isEditable } }
        check(n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })) { "„$feld“ lässt sich nicht ausfüllen" }
        waitForIdleSync()
    }

    /** Ist links die dunkle Tafel der Karte zu sehen? Gemessen unterhalb der Tempo-Tafel. */
    private fun karteZuSehen(v: View): Boolean {
        val ort = IntArray(2)
        runOnMainSync { v.getLocationOnScreen(ort) }
        val f = uiAutomation.takeScreenshot().getPixel(ort[0] + v.height * 3 / 100, ort[1] + v.height * 25 / 100)
        return Color.red(f) + Color.green(f) + Color.blue(f) < 3 * 60
    }

    /**
     * Kurz vor dem Schluss hat der Decoder das Video schon bis zum Ende gelesen. Springt man dann zurück, meldete er manchmal noch
     * dieses Ende, und „Abspielen“ blieb stehen. Nach jedem Sprung muss das gesuchte Bild kommen.
     */
    private fun vomEnde() {
        val textur = SurfaceTexture(false); val flaeche = Surface(textur)
        try {
            for (f in listOf(flaeche, null)) Dekoder(ctx, video, f).use { d ->
                val zeiten = d.zeiten()
                repeat(40) { k ->
                    d.springe(zeiten[zeiten.size - 1 - k % 17])
                    repeat(1 + k % 3) { d.naechstes().let { o -> if (o >= 0) d.zeige(o, false) } }
                    val ziel = zeiten[(k * 7) % (zeiten.size - 20)]
                    d.springe(ziel)
                    do {
                        val o = d.naechstes()
                        check(o >= 0) { "Sprung $k zu $ziel: kein Bild (${if (f != null) "Player" else "Auswertung"})" }
                        d.zeige(o, false)
                    } while (d.zeitUs < ziel)
                    check(d.zeitUs == ziel) { "Sprung $k zu $ziel: Bild ${d.zeitUs}" }
                }
                melde("  ${if (f != null) "Player" else "Auswertung"}: 40 Sprünge vom Ende zurück, altes Ende dabei ${d.altesEnde}-mal")
            }
        } finally { flaeche.release(); textur.release() }
    }

    private fun player() {
        val e = ergebnis ?: error("keine Auswertung")
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        try {
            val sicht = warte("Einblendung") { suche<Einblendung>(a) }
            val tv = suche<TextureView>(a)!!
            fun bei(i: Int) {
                try {
                    warte("Bild $i") { if (sicht.bild == i) i else null }
                } catch (x: IllegalStateException) {
                    error("${x.message}, Einblendung bei ${sicht.bild}, Player bei ${a.spieler?.gezeigt}")
                }
                Thread.sleep(150)
                check(sicht.bild == i) { "Bild ${sicht.bild} statt $i" }
                // Ist wirklich dieses Bild zu sehen? Der Ball muss an seiner berechneten Stelle sein.
                lateinit var b: Bitmap
                runOnMainSync { b = tv.getBitmap(W, H)!! }
                val p = szene.ballBei(i / FPS.toDouble())
                val g = gelb(b) ?: error("Bild $i: kein Ball zu sehen")
                check(hypot2(g[0] - p[0], g[1] - p[1]) < 4) { "Bild $i: Ball bei ${g.toList()} statt ${p.toList()}" }
            }
            warte("erstes Bild") { if (tv.isAvailable && a.hasWindowFocus()) true else null }
            for (k in listOf("Voriger Aufsprung", "Abspielen", "1×", "Lupe", "Highlight", "Animation", "Anzeige", "Zurück", "Punkte", "Statistik", "Export", "Bericht")) mitte(a, k)
            tippe(a, "Nächster Aufsprung")
            val auf = e.marken.first { it.aufsprung }.t
            val i = ((auf - 0.3) * e.fps).toInt()
            bei(i)
            // Eine Sekunde zurück und vor; am Anfang des Videos ist Schluss
            for ((k, ziel) in listOf("−1 s" to maxOf(0, i - FPS), "+1 s" to maxOf(0, i - FPS) + FPS, "−1 s" to maxOf(0, i - FPS))) {
                tippe(a, k)
                warte("$k: Bild $ziel") { if (sicht.bild == ziel) true else null }
            }
            tippe(a, "Nächster Aufsprung")
            bei(i)
            tippe(a, "+1"); bei(i + 1)
            tippe(a, "+1"); bei(i + 2)
            tippe(a, "−1"); bei(i + 1)
            tippe(a, "−1"); bei(i)
            repeat(22) { tippe(a, "+1") }
            bei(i + 22)
            // Schneller getippt, als der Decoder liefert: Kein Tipp darf verloren gehen
            for (runde in 0 until 6) for ((text, ziel) in listOf("−1" to i + 12, "+1" to i + 22)) {
                val b = suche<Button>(a) { it.text.toString() == text }!!
                repeat(10) { runOnMainSync { b.performClick() }; Thread.sleep(5L + 6 * runde) }
                bei(ziel)
            }
            melde("  Einblendung nachgezogen: ${a.nachgezogen}-mal")
            foto("player")
            check(karteZuSehen(sicht)) { "Karte fehlt" }
            val j = Math.round(auf * e.fps).toInt()
            // Die Lupe zeigt genau dieses Bild größer, den Ball in der Mitte; erst die Aufsprung-Knöpfe springen weiter
            tippe(a, "+1"); bei(i + 23)
            tippe(a, "Lupe")
            check(sicht.lupe.an) { "Lupe geht nicht an" }
            Thread.sleep(500)
            check(sicht.bild == i + 23 && a.spieler!!.gezeigt == i + 23) { "Lupe springt von Bild ${i + 23} auf ${sicht.bild}" }
            szene.ballBei((i + 23) / FPS.toDouble()).let { q -> check(hypot2(sicht.lupe.mx - q[0], sicht.lupe.my - q[1]) < 5) { "Lupe zeigt auf ${sicht.lupe.mx}, ${sicht.lupe.my} statt auf den Ball ${q.toList()}" } }
            foto("lupe_hier")
            tippe(a, "Voriger Aufsprung")
            warte("Lupe am Aufsprung") { if (sicht.lupe.an && sicht.bild == j) true else null }
            Thread.sleep(300)
            foto("lupe")
            tippe(a, "Anzeige")
            val auswahl = warte("Auswahl der Einblendungen") { if (!a.hasWindowFocus()) true else null }
            check(auswahl)
            Thread.sleep(500)
            foto("anzeige")
            for (k in listOf("Ballspur", "Platzkarte", "Platzlinien", "In/Out", "OK")) klicke(k)
            warte("Auswahl geschlossen") { if (a.hasWindowFocus()) true else null }
            check(sicht.anzeige.run { !spur && !karte && linien && !inOut }) { "Häkchen wirken nicht" }
            warte("Karte verschwindet") { if (!karteZuSehen(sicht)) true else null }
            /** Ist der Ball in der Lupe dort zu sehen, wo die Einblendung ihn erwartet? Das Tempo zeigt nichts Gelbes. */
            fun lupePasst(was: String) {
                Thread.sleep(300)
                val ort = IntArray(2)
                lateinit var p: Einpassung
                runOnMainSync { sicht.getLocationOnScreen(ort); p = Einpassung(sicht.width, sicht.height, W, H, sicht.lupe) }
                val b = uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
                val g = gelb(Bitmap.createBitmap(b, ort[0], ort[1], sicht.width, sicht.height)) ?: error("$was: kein Ball in der Lupe")
                val q = szene.ballBei(j / FPS.toDouble())
                val daneben = hypot2(g[0] - p.x(q[0]), g[1] - p.y(q[1])) / p.m
                melde("  $was: %.1f-fach, Ball %.1f Bildpunkte neben der Rechnung".format(sicht.lupe.faktor, daneben))
                check(daneben < 3) { "$was: Ball bei ${g.toList()} statt ${p.x(q[0])}, ${p.y(q[1])}" }
            }
            lupePasst("Lupe")
            foto("nur_linien")
            val mx = sicht.lupe.mx; val vorher = sicht.lupe.faktor
            val bx = sicht.width / 2f; val by = sicht.height / 2f
            ziehe(sicht, floatArrayOf(bx, by) to floatArrayOf(bx + 150, by))
            check(sicht.lupe.mx < mx - 5) { "Schieben wirkt nicht: ${sicht.lupe.mx} statt vorher $mx" }
            lupePasst("Geschoben")
            // Auch wenn der Finger erst still liegt: Android hält das für langes Drücken
            val mx2 = sicht.lupe.mx
            ziehe(sicht, floatArrayOf(bx, by) to floatArrayOf(bx - 150, by), haltMs = 900)
            check(sicht.lupe.mx > mx2 + 5) { "Schieben nach Stillhalten wirkt nicht: ${sicht.lupe.mx} statt vorher $mx2" }
            lupePasst("Nach Stillhalten geschoben")
            ziehe(sicht, floatArrayOf(0.15f * bx, by) to floatArrayOf(0.45f * bx, by), floatArrayOf(1.85f * bx, by) to floatArrayOf(1.55f * bx, by))
            check(sicht.lupe.faktor < 0.9 * vorher && sicht.lupe.an) { "Zoomen wirkt nicht: ${sicht.lupe.faktor} statt vorher $vorher" }
            lupePasst("Gezoomt")
            tippe(a, "Lupe")
            check(!sicht.lupe.an) { "Lupe geht nicht aus" }
            bei(j)
            val t = System.nanoTime()
            tippe(a, "Abspielen")
            val verlauf = StringBuilder()
            var naechster = 0L
            try {
                warte("Ende des Videos") {
                    if (System.nanoTime() > naechster) {
                        naechster = System.nanoTime() + 400_000_000
                        a.spieler?.let { verlauf.append(" %.1fs:%d%s".format((System.nanoTime() - t) / 1e9, it.gezeigt, if (it.tonLaeuft) "♪%+.0f".format(it.tonVoraus) else "")) }
                    }
                    if (sicht.bild >= e.zeitenUs.size - 3 && suche<Button>(a) { name(it) == "Abspielen" } != null) true else null
                }
            } finally {
                melde("  Abspielen ab Bild $j von ${e.zeitenUs.size} (Zeit:Bild, ♪ = Ton voraus in ms):$verlauf")
            }
            val soll = (e.zeitenUs.size - j) / e.fps
            melde("  Rest abgespielt in %.2f s (richtig: %.2f s)".format((System.nanoTime() - t) / 1e9, soll))
            ton(a, e.zeitenUs.size)
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    /** Bei 1× läuft der Ton mit und passt zum Bild; bei Pause und in Zeitlupe ist er still. */
    private fun ton(a: VideoActivity, bilder: Int) {
        val s = warte("Abspieler") { a.spieler }
        // Jedes gezeigte Bild zählt einmal: Hängt ein träges Gerät, überspringt der Player Bilder, und die sieht niemand.
        // Das Video ist kurz, deshalb kommen die Werte aus mehreren Durchläufen zusammen
        val alle = ArrayList<Double>()
        for (versuch in 1..8) {
            warte("Stille nach dem Ende") { if (!s.tonLaeuft && !s.spielt) true else null }
            tippe(a, "Abspielen") // vom Ende aus beginnt es wieder vorn
            val los = warte("Ton beim Abspielen") { if (s.tonLaeuft && s.gezeigt in 6..bilder - 20) true else if (!s.spielt) false else null }
            val verlauf = StringBuilder(); var an = true; var letztes = -1
            while (los && alle.size < 12) {
                Thread.sleep(20)
                val laeuft = s.tonLaeuft; val voraus = s.tonVoraus; val bild = s.gezeigt
                if (!s.spielt || bild >= bilder - 8) break
                an = laeuft
                if (bild == letztes) continue
                letztes = bild
                if (laeuft) alle += voraus
                verlauf.append(" %d%s".format(bild, if (laeuft) "♪%+.0f".format(voraus) else ""))
            }
            melde("  Ton, Versuch $versuch (Bild, ♪ = Ton voraus in ms):$verlauf")
            check(an) { "Ton setzt aus:$verlauf" }
            if (alle.size >= 12) break
        }
        check(alle.size >= 6) { "Video war jedes Mal zu Ende, bevor der Ton gemessen war" }
        val versatz = alle.sorted()
        val mitte = versatz[versatz.size / 2]
        melde("  Ton dem Bild voraus: Mitte %.0f ms, zwischen %.0f und %.0f ms".format(mitte, versatz.first(), versatz.last()))
        check(kotlin.math.abs(mitte) < 80) { "Ton passt nicht zum Bild: $versatz ms" }
        s.springe(0); s.spiele(true) // genug Video für den Rest
        warte("Weiter ab dem Anfang") { if (s.gezeigt < bilder / 2) true else null }
        runOnMainSync { s.tempo = 0.25 }
        warte("Stille in Zeitlupe") { if (!s.tonLaeuft && s.spielt) true else null }
        runOnMainSync { s.tempo = 1.0 }
        warte("Ton wieder bei 1×") { if (s.tonLaeuft) true else null }
        runOnMainSync { s.spiele(false) }
        warte("Stille bei Pause") { if (!s.tonLaeuft) true else null }
    }

    private fun punkteliste() {
        val e = ergebnis ?: error("keine Auswertung")
        fun oeffneListe() = (oeffne(VideoActivity::class.java, video) as VideoActivity).let { a ->
            warte("Fenster") { if (a.hasWindowFocus() && a.spieler != null) true else null }
            a to warte("Punkteliste") { suche<Punkteliste>(a) { it.isShown } }
        }
        fun zeile(a: Activity, nr: Int) = warte("Zeile $nr") { suche<View>(a) { it.contentDescription == "Punkt $nr" && it.width > 0 } }
        val (a, l) = oeffneListe()
        try {
            val vorschlag = l.wertung.zeilen.single()
            melde("  Vorschlag: ${vorschlag.stand}, vorn ${"%.2f".format(vorschlag.punkt.ende.vorn)}, ${vorschlag.punkt.ende.grund}")
            check(vorschlag.gewertet!!.gewinner == Seite.VORN && vorschlag.stand == "15:0" && !vorschlag.bestaetigt) { "Vorschlag ${vorschlag.stand}" }
            val s = a.spieler!!
            s.springe(60)
            warte("Sprung") { if (s.gezeigt == 60) true else null }
            for (k in listOf("Anfang 0:0", "Namen eingeben")) mitte(a, k) // danach rollt der gewählte Punkt sie weg, dann geht es über das Menü
            // Antippen spielt den Ballwechsel ab und klappt die Auswahl auf
            val ort = mitte(a, zeile(a, 1), "Zeile 1")
            // Das Testvideo ist nach 1,2 s zu Ende, oft bevor tippe() zurückkehrt: deshalb ab dem Antippen durchgehend mitlesen
            val fertig = AtomicBoolean(false)
            val fruehestes = AtomicInteger(s.gezeigt)
            val mitlesen = Thread { while (!fertig.get()) { fruehestes.accumulateAndGet(s.gezeigt, ::minOf); Thread.sleep(2) } }.apply { start() }
            try {
                tippe(ort)
                warte("Ballwechsel von vorn") { if (fruehestes.get() == 0) true else null }
            } finally {
                fertig.set(true)
                mitlesen.join()
                melde("  Nach dem Antippen frühestes Bild ${fruehestes.get()}, jetzt ${s.gezeigt}")
            }
            Thread.sleep(300)
            foto("punkte")
            for (k in listOf("Punkt vorn", "Punkt hinten", "Winner vorn", "Fehler hinten", "ganz", "Ende", "Clip", "Als Highlight markieren", "zählt nicht", "Highlight")) gilt(a, k, ja = false)
            for (k in listOf("Punkte", "Statistik", "Export")) mitte(a, k)
            // Als Highlight markieren: am Punkt in der Liste, mit dem Knopf unter dem Video wieder weg und noch einmal hin
            tippe(a, "Als Highlight markieren")
            check(l.wertung.favoriten == listOf(0) && !l.wertung.zeilen.single().bestaetigt) { "Highlight nicht gemerkt" }
            for (an in listOf(false, true)) {
                gilt(a, "Highlight", !an)
                tippe(a, "Highlight")
                check(l.wertung.zeilen.single().favorit == an) { "Knopf für Highlights wirkt nicht" }
                gilt(a, "Highlight", an); gilt(a, if (an) "Kein Highlight mehr" else "Als Highlight markieren", an)
            }
            foto("highlight")
            tippe(a, "zählt nicht")
            check(l.wertung.zeilen.single().run { gewertet == null && stand == "zählt nicht" }) { "Punkt zählt noch" }
            tippe(a, "Punkt hinten")
            check(l.wertung.zeilen.single().run { bestaetigt && gewertet!!.gewinner == Seite.HINTEN && stand == "0:15" }) { "Angabe gilt nicht: ${l.wertung.zeilen.single().stand}" }
            gilt(a, "Punkt hinten")
            // Womit der Punkt endete: antippen, umentscheiden, wieder offen lassen
            for ((k, soll) in listOf("Winner hinten" to Abschluss.WINNER, "Fehler vorn" to Abschluss.FEHLER)) {
                tippe(a, k)
                check(l.wertung.zeilen.single().run { abschluss == soll && angabe!!.winner == (soll == Abschluss.WINNER) && gewertet!!.gewinner == Seite.HINTEN }) { "„$k“ gilt nicht: ${l.wertung.zeilen.single().abschluss}" }
            }
            Thread.sleep(300)
            foto("winner")
            gilt(a, "Fehler vorn")
            tippe(a, "Fehler vorn")
            check(l.wertung.zeilen.single().run { angabe!!.winner == null && bestaetigt }) { "Angabe zum Ende bleibt" }
            tippe(a, "Fehler vorn")
            check(l.wertung.tafel().last().zeilen.map { "${it.name} ${it.spiele} ${it.punkte}" } == listOf("vorn 0 0", "hinten 0 15")) { "Anzeigetafel zeigt etwas anderes" }
            // Von Hand hinzufügen: Einen Aufschlag vorn gibt es dort schon, einen hinten nicht
            for ((wer, bei, n) in listOf(Triple("Der Spieler vorn", "15:0, 30:15, 40:0, Vorteil …", 1), Triple("Der Spieler hinten", "0:0, 15:15, 30:0, 40:40 …", 2))) {
                runOnMainSync { s.spiele(false) }
                s.springe(48)
                warte("Sprung") { if (s.gezeigt == 48 && suche<Einblendung>(a)!!.bild == 48) true else null }
                tippe(a, "Mehr zur Punkteliste")
                warte("Menü") { if (!a.hasWindowFocus()) true else null }
                klicke("Fehlenden Punkt ab ${Ergebnis.uhr(48 / e.fps)} hinzufügen")
                klicke("Hinzufügen", nur = false); waehle(wer); waehle(bei)
                if (n == 2) { Thread.sleep(300); foto("fehlender_punkt") }
                klicke("Hinzufügen")
                warte("Auswahl geschlossen") { if (a.hasWindowFocus()) true else null }
                check(l.wertung.zeilen.size == n) { "${l.wertung.zeilen.size} Punkte statt $n" }
            }
            check(l.wertung.zeilen[0].bestaetigt && l.wertung.zeilen[1].eigen) { "Hinzufügen hat die Liste durcheinandergebracht" }
            Thread.sleep(500)
            foto("punkte2")
            tippe(a, "löschen")
            check(l.wertung.zeilen.size == 1) { "Hinzugefügter Punkt bleibt" }
            val breite = suche<Einblendung>(a)!!.width
            tippe(a, "Punkte")
            warte("Liste zu") { if (!l.isShown && suche<Einblendung>(a)!!.width > breite) true else null }
            tippe(a, "Punkte")
            warte("Liste wieder da") { if (l.isShown) true else null }
        } finally {
            runOnMainSync { a.finish() }
        }
        // Beim nächsten Öffnen und in der geteilten Datei steht die Angabe noch
        val (b, m) = oeffneListe()
        try {
            check(m.wertung.zeilen.single().run { bestaetigt && stand == "0:15" && angabe!!.winner == false }) { "Angabe vergessen" }
            check("von dir angegeben: Fehler vorn" in m.wertung.bericht()) { "Angabe fehlt im Bericht: ${m.wertung.bericht()}" }
            // Namen eingeben und an den Bildern zuordnen
            tippe(b, "Mehr zur Punkteliste")
            klicke("Spielernamen und Linkshänder")
            trageEin("Name Spieler 1", "Anna")
            trageEin("Name Spieler 2", "Ben")
            hakeAn("Spieler 2 ist Linkshänder")
            Thread.sleep(500)
            foto("wer_spielt")
            klicke("Weiter")
            warte("Bilder zur Auswahl") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Auf welchen Bildern ist Anna?")?.firstOrNull() }
            // Ohne Seitenwechsel gibt es von jeder Seite ein Bild: zuerst vorn, dann hinten. Ist sie auf keinem, fragt die App nach
            klicke("Fertig")
            warte("Rückfrage") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Dann ist auf allen Bildern Ben zu sehen.")?.firstOrNull() }
            Thread.sleep(300)
            foto("auf_keinem_bild")
            klicke("Zurück")
            klicke("Bild 1: nicht Anna"); klicke("Bild 1: Anna") // einmal: Anna, noch einmal: nicht zu erkennen
            klicke("Bild 2: nicht Anna")
            warte("Bild 2 gewählt") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Bild 2: Anna")?.firstOrNull() }
            Thread.sleep(500)
            foto("wer_ist_wer")
            klicke("Fertig") // Bild 1 bleibt unklar; Bild 2 genügt, um beide zuzuordnen
            warte("Frage geschlossen") { if (b.hasWindowFocus()) true else null }
            check(Wertung(ctx, e).zeilen.single().angabe?.aVorn == false) { "Zuordnung nicht gespeichert" }
            m.wertung.zeilen.single().let { z -> check(m.wertung.wer(z, Seite.VORN) == "Ben" && m.wertung.wer(z, Seite.HINTEN) == "Anna") { "Namen falsch zugeordnet" } }
            check(m.wertung.linkshaender == listOf(true, false) && Wertung(ctx, e).linkshaender == listOf(true, false)) { "Linkshänder: ${m.wertung.linkshaender}" }
            check("Linkshänder: Ben" in m.wertung.bericht() && "Linkshänder: Zuerst vorn" in m.wertung.bericht(mitNamen = false)) { "Linkshänder fehlt im Bericht" }
            // Dieselben Namen noch einmal, jetzt beide Rechtshänder: Wer wer ist, bleibt
            runOnMainSync { m.wertung.nenne(Spielerpaar("Anna", "Ben")) }
            check(Wertung(ctx, e).run { linkshaender == listOf(false, false) && wer(zeilen.single(), Seite.VORN) == "Ben" }) { "Zuordnung vergessen" }
            // Vertippt: Die Bilder lassen sich jederzeit neu zuordnen, und was bisher galt, ist angekreuzt
            fun annaVorn() = Wertung(ctx, e).run { wer(zeilen.single(), Seite.VORN) } == "Anna"
            tippe(b, "Wer ist wer?")
            check(Wertung(ctx, e).unklar.size == 1) { "Unklares Bild nicht gemerkt: ${Wertung(ctx, e).unklar}" }
            klicke("Bild 1: nicht zu erkennen"); klicke("Bild 1: nicht Anna"); klicke("Bild 2: Anna"); klicke("Bild 2: nicht zu erkennen")
            klicke("Fertig")
            warte("Frage wieder geschlossen") { if (b.hasWindowFocus()) true else null }
            check(Wertung(ctx, e).unklar.isEmpty()) { "Bild gilt noch als unklar" }
            check(annaVorn() && m.wertung.wer(m.wertung.zeilen.single(), Seite.VORN) == "Anna") { "Neu zuordnen wirkt nicht" }
            // Oder direkt beim Punkt; alles muss auch mit Namen aufs Mal zu sehen sein
            tippe(mitte(b, zeile(b, 1), "Zeile 1"))
            Thread.sleep(500) // bis die Liste gerollt ist
            gilt(b, "Ben (hinten)"); gilt(b, "Anna (vorn)", ja = false)
            tippe(b, "Vorn steht der andere")
            warte("Rückfrage") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Dann steht im ganzen Spiel Ben vorn und Anna hinten.")?.firstOrNull() }
            Thread.sleep(300)
            foto("vertauschen")
            klicke("Tauschen")
            warte("Rückfrage geschlossen") { if (b.hasWindowFocus()) true else null }
            check(!annaVorn()) { "Vertauschen wirkt nicht" }
            for (k in listOf("Anna (hinten)", "Fehler Ben")) gilt(b, k)
            for (k in listOf("Vorn steht der andere", "Ben (vorn)", "Winner Anna", "ganz", "zählt nicht")) gilt(b, k, ja = false)
            mitte(b, zeile(b, 1), "Zeile 1")
            Thread.sleep(300)
            foto("namen")
            // Über das Menü geht es auch, wenn die Knöpfe oben weggerollt sind
            tippe(b, "Mehr zur Punkteliste")
            klicke("Bilder neu zuordnen: Wer ist wer?")
            warte("Was gilt, ist angekreuzt") { uiAutomation.rootInActiveWindow?.takeIf { r -> listOf("Bild 1: nicht Anna", "Bild 2: Anna").all { r.findAccessibilityNodeInfosByText(it).isNotEmpty() } } }
            // Auf dem einen Bild, das bleibt, ist Ben: Auch das genügt, um beide zu unterscheiden
            klicke("Bild 2: Anna")
            klicke("Fertig")
            klicke("Ja, überall Ben")
            warte("Frage geschlossen") { if (b.hasWindowFocus()) true else null }
            check(Wertung(ctx, e).run { wer(zeilen.single(), Seite.VORN) } == "Ben" && "Punkt Anna, von dir angegeben: Fehler Ben" in m.wertung.bericht()) { "Namen vergessen" }
            // Fehlender Punkt nach einem Seitenwechsel: Wer aufschlägt und von wo, lässt sich beliebig verbinden
            b.spieler!!.springe(48)
            warte("Sprung") { if (b.spieler!!.gezeigt == 48 && suche<Einblendung>(b)!!.bild == 48) true else null }
            tippe(b, "Mehr zur Punkteliste")
            warte("Menü") { if (!b.hasWindowFocus()) true else null }
            klicke("Fehlenden Punkt ab ${Ergebnis.uhr(48 / e.fps)} hinzufügen")
            klicke("Hinzufügen", nur = false)
            for (k in listOf("Ben", "Vorn, nah an der Kamera")) gewaehlt(k)
            waehle("Hinten")
            Thread.sleep(300)
            foto("fehlender_punkt_namen")
            klicke("Hinzufügen")
            warte("Auswahl geschlossen") { if (b.hasWindowFocus()) true else null }
            val neu = m.wertung.zeilen.single { it.eigen }
            check(neu.punkt.seite == Seite.HINTEN && m.wertung.wer(neu, Seite.HINTEN) == "Ben") { "Aufschlag Ben von hinten: ${neu.punkt.seite}, dort steht ${m.wertung.wer(neu, neu.punkt.seite)}" }
            check(m.wertung.wer(m.wertung.zeilen.single { !it.eigen }, Seite.VORN) == "Ben") { "Der andere Punkt hat sich gedreht" }
            runOnMainSync { m.wertung.loesche(neu) }
            val ablage = Ergebnis.messdatenAblegen(ctx, video, "Gerätetest.mp4", m.wertung)
            try {
                ZipInputStream(ctx.contentResolver.openInputStream(ablage)!!).use { z ->
                    val inhalt = generateSequence { z.nextEntry }.associate { it.name to String(z.readBytes()) }
                    val zeilen = inhalt.getValue("punkte.csv").trim().lines()
                    check(zeilen.size == 2 && zeilen[1].endsWith(";0:0;hinten;0:15;hinten;0;0;;1;;1;fehler;0;0.00;0;0;;;")) { "Punkteliste in der Datei: $zeilen" }
                    check(inhalt.getValue("spieler.csv").trim().lines().size == 3) { "Farben in der Datei: ${inhalt["spieler.csv"]}" }
                    check(inhalt.values.none { "Anna" in it || "Ben" in it }) { "Namen in der geteilten Datei" }
                }
            } finally { ctx.contentResolver.delete(ablage, null, null) }
            runOnMainSync { m.wertung.verwirf() }
            check(Wertung(ctx, e).zeilen.single().let { !it.bestaetigt && it.stand == "15:0" && it.favorit }) { "Verwerfen wirkt nicht" }
        } finally {
            runOnMainSync { b.finish() }
        }
    }

    /** Ein langes Spiel ohne messbare Kleidung, gezeigt ist nur auf dem fünften Punkt, wer vorn steht: Einen Gewinner anzutippen darf niemanden vertauschen. */
    private fun gewinnerTauschtNicht() {
        val v = ergebnis ?: error("keine Auswertung")
        val uri = video.buildUpon().fragment("langesspiel").build()
        val e = Ergebnis(uri, "Langes Spiel", v.breite, v.hoehe, 1.0, v.zeitenUs, v.u, v.v, v.kamera, v.linse, emptyList(), "Test\n\n",
            punkte = listOf(0.2, 0.7, 0.5, 0.05, 0.55, 0.3, 0.75, 0.7, 0.02, 0.8, 0.6, 0.75, 0.95).mapIndexed { i, p ->
                Punktvorschlag(listOf(1.0 + 4 * i), if (i < 9) Seite.HINTEN else Seite.VORN, if (i == 0 || i % 2 == 1) Haelfte.EINSTAND else Haelfte.VORTEIL, Punktende(p, 3.0 + 4 * i, "Test", 4))
            })
        e.speichere(ctx)
        Wertung(ctx, e).run {
            nenne(Spielerpaar("Anna", "Ben"))
            zeige(listOf(Triple(zeilen[4], Seite.VORN, false)), ersetze = true)
            frageErledigt()
        }
        val a = oeffne(VideoActivity::class.java, uri) as VideoActivity
        try {
            val l = warte("Punkteliste") { if (a.hasWindowFocus() && a.spieler != null) suche<Punkteliste>(a) { it.isShown } else null }
            fun vorn(w: Wertung) = w.zeilen.map { w.wer(it, Seite.VORN) }
            check(vorn(l.wertung) == List(13) { "Ben" }) { "Am Anfang vorn: ${vorn(l.wertung)}" }
            tippe(mitte(a, warte("Zeile 1") { suche<View>(a) { it.contentDescription == "Punkt 1" && it.width > 0 } }, "Zeile 1"))
            Thread.sleep(500) // bis die Liste gerollt ist
            tippe(a, "Ben (vorn)")
            gilt(a, "Ben (vorn)")
            for (k in listOf("Anna (hinten)", "Winner Ben", "Fehler Anna")) gilt(a, k, ja = false)
            check(vorn(l.wertung) == List(13) { "Ben" } && l.wertung.zeilen[0].gewertet!!.gewinner == Seite.VORN) { "Nach dem Antippen vorn: ${vorn(l.wertung)}" }
            tippe(a, "Winner Ben")
            for (k in listOf("Ben (vorn)", "Winner Ben")) gilt(a, k)
            gilt(a, "Anna (hinten)", ja = false)
            Thread.sleep(300)
            foto("gewinner_ohne_tausch")
            check(vorn(Wertung(ctx, e)) == List(13) { "Ben" }) { "Nach dem Neustart vorn: ${vorn(Wertung(ctx, e))}" }
            // Reihum jeden Gewinner angeben: Alle bleiben, wo sie sind
            for (i in 0 until 13) for (s in Seite.entries) {
                runOnMainSync { l.wertung.setze(l.wertung.zeilen[i], s) }
                check(vorn(l.wertung) == List(13) { "Ben" }) { "Punkt ${i + 1} an ${s.name}: ${vorn(l.wertung)}" }
            }
            // Einen Seitenwechsel sagt nur der Nutzer selbst an; das Bild zum fünften Punkt gilt weiter
            runOnMainSync { l.wertung.setzeWechsel(l.wertung.zeilen[3], true) }
            check(vorn(l.wertung).take(5) == listOf("Anna", "Anna", "Anna", "Ben", "Ben")) { "Seitenwechsel wirkt nicht: ${vorn(l.wertung)}" }
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    /** Fünf Punkte im echten Player: Der Filter geht nur die beiden Breakbälle durch. Danach Satz und Tiebreak über das Menü. */
    private fun durchgehen() {
        val v = ergebnis ?: error("keine Auswertung")
        // Ein Punkt braucht mindestens eine Sekunde: Mit 4 statt 60 Bildern je Sekunde passen fünf ins Testvideo
        val fps = 4.0
        val zeiten = listOf(1.0, 4.0, 7.0, 10.0, 13.0)
        val uri = video.buildUpon().fragment("durchgehen").build()
        Ergebnis(uri, "Durchgehen", v.breite, v.hoehe, fps, v.zeitenUs, v.u, v.v, v.kamera, v.linse, zeiten.map { Marke(false, it, 1.0, -12.0, 2.7, "150 km/h", "Aufschlag", "", 0.0, Seite.VORN, true, 150.0) }, "Test\n\n",
            // 0:15, 0:30, 0:40, 15:40, 30:40
            punkte = zeiten.mapIndexed { i, t -> Punktvorschlag(listOf(t), Seite.VORN, if (i % 2 == 0) Haelfte.EINSTAND else Haelfte.VORTEIL, Punktende(if (i < 3) 0.03 else 0.97, t, "Test", 4)) }).speichere(ctx)
        val merker = ctx.getSharedPreferences("export", Context.MODE_PRIVATE)
        merker.edit().putInt("vorlauf", 0).putInt("nachlauf", 0).commit()
        val a = oeffne(VideoActivity::class.java, uri) as VideoActivity
        try {
            val l = warte("Punkteliste") { if (a.hasWindowFocus() && a.spieler != null) suche<Punkteliste>(a) { it.isShown } else null }
            val s = a.spieler!!
            check(l.wertung.zeilen.map { it.stand } == listOf("0:15", "0:30", "0:40", "15:40", "30:40")) { "Stände: ${l.wertung.zeilen.map { it.stand }}" }
            fun zeilen() = alle(l).mapNotNull { it.contentDescription?.toString()?.takeIf { d -> d.matches(Regex("Punkt \\d+")) } }.toList()
            fun steht(text: String) = warte(text) { alle(l).filterIsInstance<TextView>().firstOrNull { it.isShown && it.text.toString() == text } }
            fun knopf(beschreibung: String) = mitte(a, warte(beschreibung) { alle(l).firstOrNull { it is Button && it.isShown && it.width > 0 && it.contentDescription == beschreibung } }, beschreibung)
            fun bilder(nr: Int) = zeiten[nr - 1].let { (it * fps).roundToInt()..((it + 1) * fps).roundToInt() }
            /** Welche Bilder sind zu sehen, bis es anhält? */
            fun gesehen(tu: () -> Unit): List<Int> {
                val aus = ArrayList<Int>()
                val fertig = AtomicBoolean(false)
                val vorher = s.gezeigt
                val mitlesen = Thread { while (!fertig.get()) { s.gezeigt.let { if (aus.lastOrNull() != it) aus += it }; Thread.sleep(1) } }.apply { start() }
                try {
                    tu()
                    warte("Bild wechselt") { if (s.gezeigt != vorher) true else null }
                    warte("Schluss") { if (!s.spielt) true else null }
                    Thread.sleep(200)
                } finally { fertig.set(true); mitlesen.join() }
                return aus.dropWhile { it == vorher }
            }
            fun pruefe(was: String, g: List<Int>, vararg punkte: Int) {
                melde("  $was: Bilder $g")
                val soll = punkte.map(::bilder)
                check(g.all { i -> soll.any { i in it } }) { "$was: Bilder außerhalb: $g statt $soll" }
                check(g == g.sorted() && g.first() == soll.first().first && g.last() == soll.last().last && soll.all { t -> g.any { it in t } }) { "$was: $g statt $soll" }
            }

            mitte(a, "Filter")
            tippe(a, "Filter")
            klicke("Breakball")
            warte("Zahl der Breakbälle") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("2 von 5 Punkten")?.firstOrNull() }
            Thread.sleep(300)
            foto("filter")
            pruefe("Breakbälle", gesehen { klicke("Durchgehen") }, 4, 5)
            check(zeilen() == listOf("Punkt 4", "Punkt 5")) { "In der Liste stehen ${zeilen()}" }
            steht("2 von 2\nBreakball")
            foto("filter_liste")
            // Zurück zum ersten, der zweite kommt von selbst; vom Ende aus beginnt Abspielen wieder vorn
            pruefe("Voriger", gesehen { tippe(knopf("Voriger passender Punkt")) }, 4, 5)
            pruefe("Abspielen am Ende", gesehen { tippe(a, "Abspielen") }, 4, 5)
            // Umentschieden: Endet das Spiel schon mit dem vierten Punkt, ist der fünfte kein Breakball mehr. Was offen ist, bleibt stehen
            gesehen { runOnMainSync { l.waehle(4) } }
            gesehen { runOnMainSync { l.wertung.setze(l.wertung.zeilen[3], Seite.HINTEN); l.waehle(4); l.waehle(4) } }
            check(l.passend == listOf(3) && zeilen() == listOf("Punkt 4", "Punkt 5")) { "Es passen ${l.passend}, da stehen ${zeilen()}" }
            tippe(knopf("Filter aus"))
            check(zeilen().size == 5 && l.filter == null) { "Ohne Filter stehen ${zeilen()} da" }
            runOnMainSync { l.wertung.setze(l.wertung.zeilen[3], null) }
            s.springe(bilder(4).last)
            warte("Sprung") { if (s.gezeigt == bilder(4).last) true else null }
            val frei = gesehen { tippe(a, "Abspielen") }
            check(frei.any { it in bilder(4).last + 1 until bilder(5).first } && frei.last() == v.zeitenUs.size - 1) { "Ohne Filter fehlt etwas: $frei" }

            // Tiebreak und neuer Satz ab Punkt 3
            fun beginne(was: String) {
                tippe(a, "Mehr zur Punkteliste")
                klicke("Neuer Satz oder Tiebreak ab Punkt 3")
                warte("Auswahl") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Was beginnt mit Punkt 3?")?.firstOrNull() }
                Thread.sleep(300)
                foto("satz_waehlen")
                klicke(was)
            }
            fun wieder() = warte("Dialog zu") { if (a.hasWindowFocus()) true else null }
            gesehen { runOnMainSync { l.waehle(2) } }
            beginne("Match-Tiebreak bis 10, statt eines ganzen Satzes")
            klicke("OK") // Der abgebrochene Satz davor steht 0:1
            wieder()
            check(l.wertung.zeilen[2].gewertet!!.vorher.matchTiebreak && l.wertung.satzstaende.size == 2) { "Kein Match-Tiebreak: ${l.wertung.zeilen.map { it.stand }}" }
            steht("Match-Tiebreak bis 10, von dir angegeben")
            beginne("Tiebreak bis 7, entscheidet den laufenden Satz")
            wieder()
            check(l.wertung.zeilen.map { it.stand }.takeLast(3).all { it.startsWith("TB ") } && l.wertung.satzstaende.size == 1) { "Kein Tiebreak: ${l.wertung.zeilen.map { it.stand }}" }
            beginne("Neuer Satz")
            warte("Frage nach dem Ergebnis") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("So ging Satz 1 aus")?.firstOrNull() }
            fun zahl(beschreibung: String) = uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(beschreibung)?.firstOrNull { it.contentDescription?.toString() == beschreibung }
            // Vorgeschlagen ist, was die App bis dahin gezählt hat
            for ((wer, von, bis) in listOf(Triple("Zuerst vorn", 0, 3), Triple("Zuerst hinten", 1, 6))) for (n in von..bis) {
                warte("$wer: $n Spiele") { zahl("$wer Spiele $n") }
                if (n < bis) klicke("$wer ein Spiel mehr")
            }
            Thread.sleep(300)
            foto("satz_ergebnis")
            klicke("OK")
            wieder()
            steht("Satz 1 · 3:6"); steht("Satz 2 · 0:0")
            Thread.sleep(300)
            foto("satz_liste")
            // Beim nächsten Öffnen gilt es noch
            Wertung(ctx, Ergebnis.lade(ctx, uri)!!).let { w ->
                check(w.satzstaende == listOf(listOf(3, 6), listOf(0, 0)) && w.saetze == listOf(0, 0, 1, 1, 1) && w.zeilen[2].beginn == Satzbeginn(Satzbeginn.Art.SATZ, listOf(3, 6))) { "Vergessen: ${w.satzstaende}, ${w.zeilen[2].beginn}" }
                check("Neuer Satz, von dir angegeben" in w.bericht()) { "Satz fehlt im Bericht" }
            }
            beginne("Wie die App es zählt")
            wieder()
            check(l.wertung.satzstaende.size == 1 && l.wertung.zeilen[2].stand == "0:40") { "Satz nicht zurückgenommen" }

            // Der Spieler hinten beginnt jedes Spiel mit 30:0. Der vorn schlägt auf und verliert die ersten drei Punkte
            fun stand(vorher: String, hinten: String, haken: Boolean, foto: String? = null) {
                runOnMainSync { alle(l).filterIsInstance<android.widget.ScrollView>().first().scrollTo(0, 0) }
                tippe(a, "Anfang $vorher")
                klicke("Zuerst hinten $hinten")
                if (haken) hakeAn("Jedes Spiel beginnt mit diesem Stand (Vorsprung)")
                if (foto != null) { Thread.sleep(300); foto(foto) }
                klicke("Übernehmen")
                wieder()
            }
            stand("0:0", "30", true, "anfang")
            fun pruefe(w: Wertung) {
                check(w.zeilen.map { it.stand } == listOf("0:40", "Spiel", "30:15", "40:15", "Spiel")) { "Mit Vorsprung: ${w.zeilen.map { it.stand }}" }
                check(w.tafel().last().zeilen.map { "${it.spiele} ${it.punkte}" } == listOf("0 ", "2 ")) { "Tafel mit Vorsprung: ${w.tafel().last().zeilen}" }
                check("Stand am Anfang (Zuerst vorn : Zuerst hinten): 0:30 je Spiel" in w.bericht()) { "Vorsprung fehlt im Bericht" }
            }
            pruefe(l.wertung); pruefe(Wertung(ctx, Ergebnis.lade(ctx, uri)!!))
            Thread.sleep(300)
            foto("vorsprung")
            // Mit Namen gehört er zum Namen, auch wenn der als Erster eingegeben wird
            Wertung(ctx, Ergebnis.lade(ctx, uri)!!).let { w ->
                w.nenne(Spielerpaar("Anna", "Ben")); w.ordneZu(1, true) // Anna steht zuerst hinten
                check(w.zeilen[4].stand == "Spiel" && w.tafel().last().zeilen.map { "${it.name} ${it.punkte}" } == listOf("Anna ", "Ben ")) { "Vorsprung mit Namen: ${w.tafel().last().zeilen}" }
                check(w.tafel().dropLast(1).last { it.zeilen.any { z -> z.punkte == "30" } }.zeilen.size == 2) { "Vorsprung fehlt" }
                w.nenne(null)
                check(w.anfang.vorsprung == listOf(0, 2)) { "Vorsprung nach den Namen: ${w.anfang}" }
            }
            stand("0:30 je Spiel", "0", false)
            check(l.wertung.zeilen.map { it.stand } == listOf("0:15", "0:30", "0:40", "15:40", "30:40")) { "Vorsprung bleibt: ${l.wertung.zeilen.map { it.stand }}" }
            // So speicherte es die App bis 0.24: der Aufschläger zuerst, hier also der vorn
            File(ctx.filesDir, "wertungen/${Ergebnis.kennung(uri)}.json").writeText("""{"anfang":"1,2","spiele":"3,4","angaben":[]}""")
            Wertung(ctx, Ergebnis.lade(ctx, uri)!!).anfang.let { s -> check(s.punkte == listOf(1, 2) && s.spiele == listOf(3, 4) && s.vorsprung == null) { "Alter Stand: $s" } }
        } finally {
            runOnMainSync { a.finish() }
            merker.edit().clear().commit()
            for (o in listOf("auswertungen", "wertungen")) File(ctx.filesDir, "$o/${Ergebnis.kennung(uri)}.json").delete()
        }
    }

    private fun befehl(s: String) = ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(s)).use { String(it.readBytes()) }

    private fun stelleSchrift(faktor: Float) {
        befehl("settings put system font_scale $faktor")
        warte("Schrift $faktor") { if (kotlin.math.abs(ctx.resources.configuration.fontScale - faktor) < 0.01f) true else null }
    }

    /** Jeder Knopf, den es gerade gibt: groß genug, ganz zu sehen oder heranzurollen, und nichts von seinem Text fehlt. */
    private fun alleKnoepfe(a: Activity, wo: String, wurzel: View = a.window.decorView): Int {
        val dp = a.resources.displayMetrics.density
        val knoepfe = alle(wurzel).filterIsInstance<Button>().filter { it.isShown && it.width > 0 }.toList()
        for (b in knoepfe) {
            val was = "$wo, ${name(b)}"
            check(b.width >= 40 * dp - 1 && b.height >= 40 * dp - 1) { "„$was“ ist nur ${(b.width / dp).roundToInt()} × ${(b.height / dp).roundToInt()} dp groß" }
            runOnMainSync {
                b.layout?.let { l ->
                    check(l.height <= b.height && (0 until l.lineCount).none { l.getEllipsisCount(it) > 0 } && (b.text.isEmpty() || l.getLineEnd(l.lineCount - 1) >= b.text.length)) { "„$was“: Text abgeschnitten" }
                }
            }
            if (generateSequence(b.parent) { it.parent }.any { it is android.widget.ScrollView }) rolleZu(b)
            mitte(a, b, was)
        }
        return knoepfe.size
    }

    /** Mit großer Systemschrift muss alles bedienbar bleiben. */
    private fun grosseSchrift() {
        val vorher = ctx.resources.configuration.fontScale
        stelleSchrift(1.3f)
        val a = oeffne(VideoActivity::class.java, video.buildUpon().fragment("langesspiel").build()) as VideoActivity
        try {
            val l = warte("Punkteliste") { if (a.hasWindowFocus() && a.spieler != null) suche<Punkteliste>(a) { it.isShown } else null }
            check(l.wertung.zeilen.size == 13 && l.wertung.namen != null) { "Es fehlt die Auswertung aus der Prüfung davor" }
            Thread.sleep(500)
            foto("gross_player")
            nichtsDarueber(a, "Nach dem Umstellen der Schrift", 4500)
            val zahlen = ArrayList<Int>()
            zahlen += alleKnoepfe(a, "Player")
            runOnMainSync { l.waehle(4) }
            warte("Knöpfe zum Punkt") { suche<Button>(a) { it.text.toString() == "zählt nicht" && it.width > 0 } }
            Thread.sleep(500)
            foto("gross_punkt")
            zahlen += alleKnoepfe(a, "Punkt offen")
            tippe(a, "Punkte")
            warte("Liste zu") { if (!l.isShown) true else null }
            Thread.sleep(300)
            foto("gross_ohne_liste")
            zahlen += alleKnoepfe(a, "Liste zu")
            tippe(a, "Punkte")
            warte("Liste wieder da") { if (l.isShown) true else null }
            tippe(a, "1×")
            warte("Auswahl des Tempos") { if (!a.hasWindowFocus()) true else null }
            Thread.sleep(300)
            foto("gross_tempo")
            klicke("0,5×")
            warte("Tempo gewählt") { if (a.hasWindowFocus() && a.spieler!!.tempo == 0.5) true else null }
            gilt(a, "0,5×")
            tippe(a, "Mehr zur Punkteliste")
            warte("Menü") { if (!a.hasWindowFocus()) true else null }
            Thread.sleep(300)
            foto("gross_menue")
            klicke("Fehlenden Punkt ab ${Ergebnis.uhr(suche<Einblendung>(a)!!.bild / l.wertung.erg.fps)} hinzufügen")
            klicke("Hinzufügen", nur = false)
            Thread.sleep(300)
            foto("gross_fehlender_punkt")
            klicke("Abbrechen")
            warte("Blatt zu") { if (a.hasWindowFocus()) true else null }
            // Von der Statistik geht es über die Leiste gleich weiter zum Export und zurück zu den Punkten
            tippe(a, "Statistik")
            val st = warte("Statistik") { a.statistik?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
            Thread.sleep(300)
            foto("gross_statistik")
            // Leiste 5, Teilen, 3 Karten, 2 Spieler, 3 Aufschläge; die Sätze fehlen, es gibt nur einen
            alleKnoepfe(a, "Statistik", st.window!!.decorView).let { check(it == 14) { "$it statt 14 Knöpfe in der Statistik" } }
            fun leiste(d: android.app.Dialog, k: String) = tippe(mitte(a, alle(d.window!!.decorView).filterIsInstance<Button>().first { it.isShown && name(it) == k }, k))
            leiste(st, "Export")
            val ex = warte("Export") { a.exportwahl?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
            warte("Die Statistik darunter ist zu", 2000) { if (!st.isShowing) true else null }
            Thread.sleep(300)
            foto("gross_export")
            zahlen += alleKnoepfe(a, "Export", ex.window!!.decorView)
            leiste(ex, "Punkte")
            warte("Zurück bei den Punkten") { if (a.hasWindowFocus() && l.isShown) true else null }
            melde("  Geprüfte Knöpfe: $zahlen")
            check(zahlen.all { it > 15 }) { "Zu wenige Knöpfe geprüft: $zahlen" }
        } finally {
            runOnMainSync { a.finish() }
            stelleSchrift(vorher)
        }
    }

    @Volatile private var vorn: Activity? = null

    /** Ändert sich die Schriftgröße, baut Android das Fenster neu auf: Hier steht immer das, was gerade vorn ist. */
    override fun callActivityOnResume(activity: Activity) {
        super.callActivityOnResume(activity)
        vorn = activity
    }

    /** So viele helle Bildpunkte liegen oben über Leiste und Punkteliste, die nicht von der App stammen, etwa Uhr und Akku. */
    private fun fremdes(a: Activity): Int {
        val dp = a.resources.displayMetrics.density
        val flaechen = listOfNotNull(suche<Leiste<*>>(a), suche<Punkteliste>(a) { it.isShown })
        val hoehe = (30 * dp).toInt()
        var n = 0
        for (v in flaechen) {
            lateinit var soll: Bitmap
            val ort = IntArray(2)
            runOnMainSync {
                soll = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
                v.getLocationOnScreen(ort)
            }
            val ist = uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
            fun hell(b: Bitmap, x: Int, y: Int) = b.getPixel(x, y).let { minOf(Color.red(it), Color.green(it), Color.blue(it)) }
            for (y in 2 until hoehe step 2) for (x in 3 until v.width - 3 step 2) {
                if (hell(ist, ort[0] + x, ort[1] + y) < 190) continue
                // Kanten zeichnet der Bildschirm etwas anders als die Bitmap: In der Nähe darf es nirgends hell sein
                if ((-2..2).none { dy -> (-2..2).any { dx -> hell(soll, (x + dx).coerceIn(0, v.width - 1), (y + dy).coerceIn(0, v.height - 1)) > 110 } }) n++
            }
        }
        return n
    }

    /** ms: so lange darf es dauern. Gleich nach dem Umstellen der Schrift länger, siehe [Statusleiste]; ohne Zutun der App bliebe sie dann stehen. */
    private fun nichtsDarueber(a: Activity, wann: String, ms: Long = 1500) {
        Thread.sleep(ms)
        val n = fremdes(a)
        melde("  $wann: $n fremde Bildpunkte")
        if (n <= 25) return
        for (z in befehl("dumpsys window windows").split(Regex("(?=  Window #)")).filter { " StatusBar}" in it || "VideoActivity}" in it }) melde("  " + z.lines().filter { l -> listOf("Window #", "mAttrs", "fl=", "Visib", "isOnScreen", "Insets", "requested").any { it in l } }.joinToString(" | ") { it.trim() }.take(1800))
        melde("  Insets: " + befehl("dumpsys window displays").lines().filter { "statusBars" in it }.joinToString(" | ") { it.trim() }.take(2500))
        fun nach(was: String, tu: android.view.WindowInsetsController.() -> Unit) {
            runOnMainSync { a.window.insetsController!!.tu() }
            Thread.sleep(1500)
            melde("  $was: ${fremdes(a)} fremde Bildpunkte")
        }
        nach("hide") { hide(WindowInsets.Type.statusBars()) }
        nach("show, hide") { show(WindowInsets.Type.statusBars()); hide(WindowInsets.Type.statusBars()) }
        foto("statusleiste")
        error("$wann: Etwas liegt über den Knöpfen, $n helle Bildpunkte")
    }

    /** Die Statusleiste bleibt weg, auch nach allem, was sie zeigt: andere App, Benachrichtigungen, geänderte Schriftgröße. */
    private fun statusleiste() {
        val start = "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${ctx.packageName}/.MainActivity"
        val haupt = startActivitySync(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val fehler = ArrayList<String>()
        val schrift = ctx.resources.configuration.fontScale
        fun pruefe(wann: String) = runCatching { nichtsDarueber(vorn!!, wann) }.onFailure { fehler += it.message!! }
        fun da(was: String) = warte(was) { (vorn as? VideoActivity)?.takeIf { it.hasWindowFocus() && !it.isDestroyed && it.spieler != null } }
        try {
            runOnMainSync { haupt.startActivity(Intent(haupt, VideoActivity::class.java).setData(video.buildUpon().fragment("langesspiel").build())) }
            da("Player")
            pruefe("Frisch geöffnet")
            foto("leiste_frisch")
            uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            warte("App verdeckt") { if (!vorn!!.hasWindowFocus()) true else null }
            Thread.sleep(1000)
            befehl(start); da("Zurück vom Startbildschirm des Handys")
            pruefe("Zurück vom Startbildschirm des Handys")
            befehl("am start -a android.settings.SETTINGS")
            warte("Einstellungen davor") { if (!vorn!!.hasWindowFocus()) true else null }
            Thread.sleep(2000)
            befehl(start); da("Zurück aus einer anderen App")
            pruefe("Zurück aus einer anderen App")
            foto("leiste_andere_app")
            uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            warte("Benachrichtigungen offen") { if (!vorn!!.hasWindowFocus()) true else null }
            Thread.sleep(1500)
            uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            da("Benachrichtigungen zu")
            pruefe("Benachrichtigungen auf und zu")
            for (f in listOf(1.3f, schrift)) {
                val vorher = vorn
                stelleSchrift(f)
                warte("Neu aufgebaut") { if (vorn !== vorher) true else null }
                da("Player nach Schrift $f")
                pruefe("Schrift auf $f bei offenem Player")
            }
            // Gleich nach dem Umstellen geöffnet, blieb die Statusleiste in jedem zweiten Lauf stehen: deshalb mehrmals
            runOnMainSync { vorn!!.finish(); haupt.finish() }
            for (k in 1..4) {
                Thread.sleep(1000)
                stelleSchrift(if (k % 2 == 1) 1.3f else schrift)
                val b = oeffne(VideoActivity::class.java, video.buildUpon().fragment("langesspiel").build())
                try {
                    da("Player nach Umstellen $k")
                    melde("  Umstellen $k, dann öffnen: zuerst ${fremdes(b)} fremde Bildpunkte")
                    runCatching { nichtsDarueber(b, "Umstellen $k, dann öffnen", 4500) }.onFailure { fehler += it.message!! }
                    if (k == 1) foto("leiste_schrift")
                } finally { runOnMainSync { b.finish() } }
            }
            check(fehler.isEmpty()) { fehler.joinToString("; ") }
        } finally {
            befehl("am force-stop com.android.settings")
            stelleSchrift(schrift)
            runOnMainSync { vorn?.finish(); haupt.finish() }
        }
    }

    private fun bericht() {
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        try {
            warte("Player") { if (a.hasWindowFocus() && a.spieler != null) true else null }
            tippe(a, "Bericht")
            val d = warte("Bericht") { a.berichtfenster?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
            val alles = alle(d.window!!.decorView).toList()
            val texte = alles.filterIsInstance<TextView>().map { it.text.toString() }
            Thread.sleep(300)
            foto("bericht")
            // Oben der Name, die Punkte als Tabelle: Nummer, Zeit, Stand, was geschah
            check(texte.first { it !in Bereich.entries.map { b -> b.titel } && it.isNotEmpty() } == "Gerätetest" && alles.filterIsInstance<android.widget.ScrollView>().first().scrollY == 0) { "Der Bericht beginnt nicht oben" }
            val i = texte.indexOf("1.")
            check(i > 0 && texte[i + 2] == "15:0" && texte[i + 3].startsWith("Punkt Ben")) { "Tabelle: ${texte.drop(maxOf(0, i)).take(5)}" }
            check(texte.any { "Ausgewertet in" in it } && texte.any { "Linkshänder: " in it }) { "Im Bericht fehlt etwas" }
            // Leiste 5, als Text, Messdaten, Neu auswerten
            alleKnoepfe(a, "Bericht", d.window!!.decorView).let { check(it == 8) { "$it statt 8 Knöpfe im Bericht" } }
            for (k in listOf("Bericht als Text", "Messdaten als Datei", "Neu auswerten")) mitte(a, alles.filterIsInstance<Button>().single { name(it) == k }, k)
            tippe(mitte(a, alles.filterIsInstance<Button>().single { name(it) == "Zurück" }, "Zurück"))
            warte("Bericht zu") { if (!d.isShowing && a.hasWindowFocus()) true else null }
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    /**
     * Von einem Bereich in den nächsten darf der Player keinen Augenblick zu sehen sein. Zweimal gemessen: bei jedem Bild der App, ob ein
     * fertig gezeichnetes Fenster den Player verdeckt, und in einer Aufnahme des Bildschirms, ob links „Punkte“ aufleuchtet. Die erste
     * Messung sieht nicht, was Android selbst daraus macht (Einblendungen), die zweite nur die Bilder, die der Emulator aufnimmt.
     */
    private fun bereichswechsel() {
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        try {
            val l = warte("Punkteliste") { if (a.hasWindowFocus() && a.spieler != null) suche<Punkteliste>(a) { it.isShown } else null }
            fun fenster(b: Bereich) = when (b) { Bereich.STATISTIK -> a.statistik; Bereich.EXPORT -> a.exportwahl; Bereich.BERICHT -> a.berichtfenster; Bereich.PUNKTE -> null }
            fun offen() = Bereich.entries.mapNotNull(::fenster).distinct().filter { it.isShowing }
            fun ort(b: Bereich, d: android.app.Dialog?) = (if (d == null) a.window.decorView else d.window!!.decorView).let { v -> mitte(a, alle(v).filterIsInstance<Button>().first { it.isShown && name(it) == b.titel }, b.titel) }
            fun da(b: Bereich) = warte(b.titel) { fenster(b)?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }

            // Gelbe Kante vor „Punkte“, solange der Bereich gewählt ist
            val punkte = suche<Leiste<*>>(a)!!.let { alle(it).filterIsInstance<Button>().first { b -> name(b) == "Punkte" } }
            val ecke = IntArray(2)
            runOnMainSync { punkte.getLocationOnScreen(ecke) }
            val kx = ecke[0] + (2.5f * a.resources.displayMetrics.density).roundToInt(); val ky = ecke[1] + punkte.height / 2
            val schirm = uiAutomation.takeScreenshot()
            fun gelbeKante(rot: Int, blau: Int) = rot > 190 && blau < 130
            check(schirm.copy(Bitmap.Config.ARGB_8888, false).getPixel(kx, ky).let { gelbeKante(Color.red(it), Color.blue(it)) }) { "Im Player ist „Punkte“ nicht gelb" }

            tippe(ort(Bereich.STATISTIK, null))
            da(Bereich.STATISTIK)
            Thread.sleep(800)

            // Bei jedem Bild: Welche Fenster liegen fertig gezeichnet über dem Player?
            val gezeichnet = java.util.WeakHashMap<View, Boolean>()
            val seit = java.util.WeakHashMap<View, Long>(); val wann = ArrayList<String>() // nur fürs Protokoll
            val messen = AtomicBoolean(true)
            var bilder = 0; var luecken = 0; var laengste = 0; var jetzt = 0
            val takt = object : android.view.Choreographer.FrameCallback {
                override fun doFrame(t: Long) {
                    val player = a.window.decorView
                    val oben = android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it !== player && it.isShown && it.width >= player.width * 9 / 10 }
                    for (v in oben) if (v !in gezeichnet) { gezeichnet[v] = false; seit[v] = t; v.viewTreeObserver.registerFrameCommitCallback { v.post { gezeichnet[v] = true } }; v.invalidate() }
                    bilder++
                    if (oben.none { gezeichnet[it] == true }) {
                        jetzt++; luecken++; laengste = maxOf(laengste, jetzt)
                        wann += "Bild $bilder: ${oben.size} Fenster, zu sehen seit ${oben.map { (t - (seit[it] ?: t)) / 1_000_000 }} ms"
                    } else jetzt = 0
                    if (messen.get()) android.view.Choreographer.getInstance().postFrameCallback(this)
                }
            }
            runOnMainSync {
                a.statistik!!.window!!.decorView.let { gezeichnet[it] = true }
                android.view.Choreographer.getInstance().postFrameCallback(takt)
            }
            val film = "/data/local/tmp/wechsel.mp4"
            befehl("rm -f $film")
            val dreh = Thread { befehl("screenrecord --size 1248x576 --time-limit 20 --bit-rate 12000000 $film") }.apply { start() }
            Thread.sleep(2000)
            val weg = listOf(Bereich.EXPORT, Bereich.BERICHT, Bereich.STATISTIK, Bereich.BERICHT, Bereich.EXPORT, Bereich.STATISTIK)
            var von = Bereich.STATISTIK
            for (b in weg) {
                val alt = da(von)
                tippe(ort(b, alt))
                da(b)
                warte("${von.titel} zu") { if (!alt.isShowing) true else null }
                check(offen().size == 1) { "Nach $von → $b sind ${offen().size} Fenster offen" }
                Thread.sleep(400)
                von = b
            }
            Thread.sleep(500)
            messen.set(false)
            dreh.join()
            runOnMainSync { }
            // Der Film gehört der Shell: über eine Leitung in den Speicher der App holen
            val datei = File(ctx.cacheDir, "wechsel.mp4")
            ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand("cat $film")).use { q -> datei.outputStream().use { q.copyTo(it) } }
            befehl("rm -f $film")
            var aufgenommen = 0; val aufgeblitzt = ArrayList<Double>()
            try {
                Dekoder(ctx, Uri.fromFile(datei), null).use { d ->
                    d.zeiten()
                    val b = YuvBild(d.breite, d.hoehe)
                    val x = kx * d.breite / schirm.width; val y = ky * d.hoehe / schirm.height
                    while (true) {
                        val o = d.naechstes()
                        if (o < 0) break
                        d.kopiere(o, b)
                        aufgenommen++
                        b.rgb(x, y).let { if (gelbeKante(it shr 16 and 255, it and 255)) aufgeblitzt += d.zeitUs / 1e6 }
                    }
                }
            } finally { datei.delete() }
            melde("  ${weg.size} Wechsel: $luecken von $bilder Bildern ohne Fenster über dem Player, höchstens $laengste hintereinander; „Punkte“ gelb in ${aufgeblitzt.size} von $aufgenommen aufgenommenen Bildern $aufgeblitzt")
            wann.take(10).forEach { melde("  Lücke bei $it") }
            check(bilder > 100 && aufgenommen > 20) { "Zu wenig gesehen: $bilder und $aufgenommen Bilder" }
            check(luecken == 0 && aufgeblitzt.isEmpty()) { "Der Player blitzt auf: $luecken Bilder ohne Fenster darüber, $aufgeblitzt" }

            // Zurück führt zum Player, darunter liegt nichts mehr, und dort gilt wieder „Punkte“
            fun beimPlayer(wie: String) {
                warte("$wie: Player") { if (a.hasWindowFocus() && offen().isEmpty()) true else null }
                check(alle(suche<Leiste<*>>(a)!!).filterIsInstance<Button>().filter { it.isSelected }.map(::name).toList() == listOf("Punkte") && l.isShown) { "$wie: gewählt ist etwas anderes" }
            }
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            beimPlayer("Zurück")
            // Sofort weiter, noch während das alte Fenster darunter liegen könnte: Auch dann bleibt keines übrig
            tippe(ort(Bereich.EXPORT, null)); val ex = da(Bereich.EXPORT)
            tippe(ort(Bereich.STATISTIK, ex)); da(Bereich.STATISTIK)
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            beimPlayer("Schnell zurück")
            // Die Vorschau im neuen Exportfenster geht, auch wenn gerade ein anderes Fenster zuging
            tippe(ort(Bereich.BERICHT, null)); val be = da(Bereich.BERICHT)
            tippe(ort(Bereich.EXPORT, be)); val neu = da(Bereich.EXPORT)
            Thread.sleep(800)
            val vorschau = alle(neu.window!!.decorView).filterIsInstance<Vorschau>().single()
            warte("Vorschau läuft") { vorschau.spieler }
            tippe(mitte(a, alle(vorschau).filterIsInstance<Button>().single { name(it) == "Abspielen" }, "Abspielen"))
            warte("Vorschau spielt") { if (vorschau.bild > 5) true else null }
            tippe(ort(Bereich.PUNKTE, neu))
            beimPlayer("Punkte")
            warte("Player spielt noch") { a.spieler }
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    /** Derselbe Weg wie in FpsTest.standbild, nur kommen die Bilder aus dem Testvideo: Eine Kamera mit 120 Bildern je Sekunde hat der Emulator nicht. */
    private fun kamerabild() {
        val datei = File(ctx.cacheDir, "kamerabild.mp4").apply { delete() }
        val aus = Teilschreiber(ctx, "kamerabild", mitTon = false, Long.MAX_VALUE, ::melde, datei)
        val x = MediaExtractor().apply { setDataSource(ctx, video, null) }
        val spur = (0 until x.trackCount).first { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        x.selectTrack(spur)
        aus.bildFormat(x.getTrackFormat(spur))
        val puffer = ByteBuffer.allocateDirect(4_000_000)
        val zeiten = ArrayList<Long>()
        while (zeiten.size < 2 * FPS) {
            val n = x.readSampleData(puffer, 0)
            if (n < 0) break
            aus.bild(puffer, MediaCodec.BufferInfo().apply { set(0, n, x.sampleTime, if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0) })
            zeiten += x.sampleTime
            x.advance()
        }
        x.release(); aus.ende()
        val b = FpsTest.letztesBild(datei)
        check(b.width == W / 4 && b.height == H / 4) { "${b.width} x ${b.height}" }
        val soll = MediaMetadataRetriever().use { r -> r.setDataSource(ctx, video); r.getFrameAtTime(zeiten.last() - 200_000, MediaMetadataRetriever.OPTION_CLOSEST)!! }
        val klein = android.graphics.Bitmap.createScaledBitmap(soll, b.width, b.height, true)
        var summe = 0L; val hell = ArrayList<Int>()
        for (y in 0 until b.height step 3) for (z in 0 until b.width step 3) { val p = b.getPixel(z, y); hell += p shr 8 and 255; summe += kotlin.math.abs((p shr 8 and 255) - (klein.getPixel(z, y) shr 8 and 255)) }
        val abweichung = summe.toDouble() / hell.size
        melde("  Kamerabild ${b.width} x ${b.height}, Abweichung %.1f, Helligkeit ${hell.min()} bis ${hell.max()}".format(abweichung))
        check(abweichung < 10 && hell.max() - hell.min() > 60) { "Das Bild zeigt etwas anderes" }
        datei.delete()
        // Garmin-Uhr, ab hier bis zum Ende der Funktion: Jedes Bild muss als neue Benachrichtigung ankommen, sonst zeigt die Uhr nur das erste
        if (android.os.Build.VERSION.SDK_INT >= 33) uiAutomation.grantRuntimePermission(ctx.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val melder = ctx.getSystemService(android.app.NotificationManager::class.java)
        fun da() = melder.activeNotifications.filter { it.notification.channelId == "uhrbild" }.sortedBy { it.id }
        try {
            check(app.ballistic.probe.uhr.Bildpost.darf(ctx)) { "Benachrichtigungen sind aus" }
            var vorher = -1
            for (i in 1..3) {
                app.ballistic.probe.uhr.Bildpost.schicke(ctx, b)
                val n = warte("Benachrichtigung $i") { da().takeIf { l -> l.isNotEmpty() && l.last().id != vorher && l.size == minOf(i, 2) } }
                check(vorher < 0 || n.first().id == vorher) { "Das vorige Bild ist weg" }
                vorher = n.last().id
            }
        } finally { da().forEach { melder.cancel(it.id) } }
    }

    /**
     * Garmin-Uhr: An der Uhr wurde während des Videos gezählt. Dann fragt der Player von selbst, ob er das übernehmen soll, aber erst, wenn
     * kein anderes Fenster mehr offen ist, und nach der Antwort nicht noch einmal.
     */
    private fun uhrfrage() {
        val e = Ergebnis.lade(ctx, video) ?: error("keine Auswertung")
        val beginn = app.ballistic.probe.uhr.Videobeginn.aus(ctx, video, e.name, e.dauer).first() / 1000
        val nr = 77L
        fun text(s: String) = uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText(s)?.firstOrNull()
        val anwendung = ctx.applicationContext as android.app.Application
        val andere = object : android.app.Application.ActivityLifecycleCallbacks {
            var zeige = true
            override fun onActivityResumed(a: Activity) { if (zeige && a is VideoActivity) { zeige = false; Blatt.frage(a, "Andere Frage", "Sie war zuerst da.", "Erledigt", nein = null) } }
            override fun onActivityCreated(a: Activity, s: Bundle?) = Unit
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        }
        try {
            runOnMainSync {
                val eingaben = listOf(listOf(1, 1, beginn - 10)) + e.punkte.mapIndexed { i, p -> listOf(i + 2, if (p.ende.gewinner == Seite.VORN) 2 else 3, beginn + p.ende.t.toLong() + 1) }
                val jetzt = System.currentTimeMillis()
                checkNotNull(app.ballistic.probe.uhr.Uhrdienst.von(ctx).post.empfange(mapOf("v" to 1, "id" to nr, "s" to jetzt / 1000, "e" to eingaben), jetzt)) { "Nachricht abgelehnt" }
                anwendung.registerActivityLifecycleCallbacks(andere)
            }
            var a = oeffne(VideoActivity::class.java, video) as VideoActivity
            try {
                warte("Andere Frage") { text("Sie war zuerst da.") }
                Thread.sleep(3000)
                check(text("Sie war zuerst da.") != null && text("An der Uhr gezählt") == null) { "Die Frage zur Uhr drängelt sich vor" }
                klicke("Erledigt")
                melde("  " + warte("Frage zur Uhr") { text("An der Uhr gezählt") }.text)
                Thread.sleep(300); foto("uhrfrage")
                klicke(if (text("Nein") != null) "Nein" else "OK")
                warte("Player") { if (a.hasWindowFocus()) true else null }
            } finally { runOnMainSync { a.finish() } }
            a = oeffne(VideoActivity::class.java, video) as VideoActivity
            try {
                warte("Player") { if (a.hasWindowFocus() && a.spieler != null) true else null }
                Thread.sleep(3000)
                check(a.hasWindowFocus() && text("An der Uhr gezählt") == null) { "Sie fragt noch einmal" }
            } finally { runOnMainSync { a.finish() } }
        } finally {
            // Danach weiß niemand mehr etwas von einer Uhr
            runOnMainSync {
                anwendung.unregisterActivityLifecycleCallbacks(andere)
                File(ctx.filesDir, "uhr/$nr.uhr").delete()
                app.ballistic.probe.uhr.Uhrdienst::class.java.getDeclaredField("einer").apply { isAccessible = true }.set(null, null)
            }
        }
    }

    /** Malt in den Eingang eines Encoders, mit Zeitstempeln wie von einer Kamera. */
    private class Leinwand(s: Surface) {
        private val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY).also { EGL14.eglInitialize(it, IntArray(1), 0, IntArray(1), 0) }
        private val c = arrayOfNulls<EGLConfig>(1).also {
            EGL14.eglChooseConfig(d, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE), 0, it, 0, 1, IntArray(1), 0)
        }[0]
        private val k = EGL14.eglCreateContext(d, c, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        private val f = EGL14.eglCreateWindowSurface(d, c, s, intArrayOf(EGL14.EGL_NONE), 0).also { check(EGL14.eglMakeCurrent(d, it, it, k)) { "OpenGL ${EGL14.eglGetError()}" } }

        fun male(i: Int, ns: Long) {
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST); GLES20.glClearColor(0.1f, 0.4f, 0.2f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST); GLES20.glScissor(i % 600, 100, 40, 40); GLES20.glClearColor(0.9f, 0.9f, 0.1f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            EGLExt.eglPresentationTimeANDROID(d, f, ns)
            check(EGL14.eglSwapBuffers(d, f)) { "Bild $i kommt nicht an: ${EGL14.eglGetError()}" }
        }

        fun ende() {
            EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(d, f); EGL14.eglDestroyContext(d, k)
        }
    }

    /** Derselbe Encoder wie bei der Aufnahme, mit dem Takt des S23 (118,5): Bei „60“ muss jedes zweite Bild ankommen, und die Datei muss sich lesen lassen. */
    private fun bildraten() {
        val n = 474 // 4 s
        for ((art, hevc) in listOf(Aufnahmeart.VOLL to true, Aufnahmeart.HALB to true, Aufnahmeart.KLEIN to false)) {
            val datei = File(ctx.cacheDir, "bildraten.mp4").apply { delete() }
            val aus = Teilschreiber(ctx, "bildraten", mitTon = false, Long.MAX_VALUE, {}, datei)
            val f = art.format(android.util.Size(640, 360), hevc)
            val e = Videoencoder(MediaCodec.createEncoderByType(f.getString(MediaFormat.KEY_MIME)!!), f, aus)
            val l = Leinwand(e.surface); val ab = System.nanoTime()
            for (i in 0 until n) l.male(i, ab + (i * 1e9 / 118.5).toLong())
            warte("Encoder fertig") { if (System.nanoTime() - e.zuletztNs > 1_500_000_000) true else null }
            val t = synchronized(e.stamps.t) { e.stamps.t.toList() }
            l.ende(); e.stop(); aus.ende()
            val abstand = t.zipWithNext { a, b -> (b - a) / 1e6 }
            val rate = (t.size - 1) * 1e9 / (t.last() - t.first())
            melde("  „${art.text}“ ${f.getString(MediaFormat.KEY_MIME)}: ${t.size} von $n Bildern, %.1f je Sekunde, Abstand %.1f bis %.1f ms".format(rate, abstand.min(), abstand.max()))
            if (art == Aufnahmeart.VOLL) check(t.size >= n - 4 && abstand.max() < 10) { "Es fehlen Bilder" }
            else check(rate in 58.5..60.5 && abstand.max() < 26 && abstand.count { it < 10 } <= 4) { "Nicht jedes zweite Bild: $abstand" }
            Dekoder(ctx, Uri.fromFile(datei), null).use { d ->
                check(d.zeiten().size == t.size) { "${d.zeiten().size} Bilder in der Datei" }
                var gelesen = 0
                while (true) { val b = d.naechstes(); if (b < 0) break; d.zeige(b, false); gelesen++ }
                check(gelesen == t.size) { "$gelesen von ${t.size} Bildern lesbar" }
            }
            datei.delete()
        }
    }

    /** Eine echte Kamera im normalen Modus, denn eine mit 120 Bildern je Sekunde hat der Emulator nicht. Gezählt wird, was ankommt. */
    private inner class Zaehlkamera : MainActivity.Rekorder {
        val bilder = AtomicInteger()
        @Volatile var zuletzt = "" // diese Kamera
        @Volatile var fehler: String? = null
        @Volatile private var ende = java.util.concurrent.CountDownLatch(1)

        @android.annotation.SuppressLint("MissingPermission")
        override fun nimmAuf(kamera: String, korrektur: Double, art: Aufnahmeart) {
            val ende = java.util.concurrent.CountDownLatch(1).also { this.ende = it }
            bilder.set(0); fehler = null; zuletzt = kamera
            val faden = android.os.HandlerThread("testkamera").apply { start() }; val h = android.os.Handler(faden.looper)
            val leser = android.media.ImageReader.newInstance(640, 480, android.graphics.ImageFormat.YUV_420_888, 4)
            leser.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.let { it.close(); bilder.incrementAndGet() } }, h)
            var offen: CameraDevice? = null
            try {
                ctx.getSystemService(CameraManager::class.java).openCamera(kamera, object : CameraDevice.StateCallback() {
                    override fun onOpened(c: CameraDevice) {
                        offen = c
                        c.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOf(OutputConfiguration(leser.surface)), { h.post(it) }, object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) { s.setRepeatingRequest(c.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(leser.surface) }.build(), null, h) }
                            override fun onConfigureFailed(s: CameraCaptureSession) { fehler = "abgelehnt" }
                        }))
                    }
                    override fun onDisconnected(c: CameraDevice) { fehler = "weggenommen" }
                    override fun onError(c: CameraDevice, e: Int) { fehler = "Fehler $e" }
                }, h)
                ende.await()
            } catch (e: Exception) { fehler = "$e" } finally { offen?.close(); leser.close(); faden.quitSafely() }
        }
        override fun stand() = bilder.get().takeIf { it > 0 }?.let { FpsTest.Stand(it / 30, 1, null, "normal", 50) }
        override fun trenne() = Unit
        override fun stoppe() = ende.countDown()
    }

    /** Bildschirm aus wie mit der Seitentaste: Die Aufnahme läuft weiter, und die Uhr kann sie stoppen und nach mehr als einer Minute neu starten. */
    private fun bildschirmAus() {
        val strom = ctx.getSystemService(android.os.PowerManager::class.java)
        val sonst = Dunkel.nachMs
        Dunkel.nachMs = 1500
        val uhr = app.ballistic.probe.uhr.Uhrdienst.von(ctx) // Garmin-Uhr
        val k = Zaehlkamera()
        val a = oeffne(MainActivity::class.java, null) as MainActivity
        try {
            a.rekorder = k
            warte("Fenster") { if (a.hasWindowFocus()) true else null }
            tippe(a, "Aufnehmen"); tippe(a, "Aufnahme starten")
            fun kommtWas(was: String) = warte(was) { k.fehler?.let { error("$was: Kamera $it") }; if (k.bilder.get() > 10) true else null }
            kommtWas("Bilder")
            warte("dunkel") { if (a.dunkel.an && a.window.attributes.screenBrightness == 0f) true else null }
            Thread.sleep(1500); foto("aufnahme_dunkel")
            check(a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON == 0) { "Der Bildschirm ginge nie aus" }
            runOnMainSync { uhr.gewollt = true }

            uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            warte("Bildschirm aus") { if (!strom.isInteractive) true else null }
            val aus = SystemClock.elapsedRealtime()
            melde("  Ruhezustand: " + befehl("dumpsys deviceidle force-idle").trim())
            fun miss(wann: String) {
                val vorher = k.bilder.get()
                Thread.sleep(10_000)
                val je = (k.bilder.get() - vorher) / 10.0
                melde("  $wann, Bildschirm seit ${(SystemClock.elapsedRealtime() - aus) / 1000} s aus: %.1f Bilder je Sekunde".format(je))
                check(!strom.isInteractive) { "Der Bildschirm ist wieder an" }
                check(k.fehler == null && je > 3) { "$wann: Kamera ${k.fehler}, $je Bilder je Sekunde" }
            }
            miss("Läuft weiter")
            var nr = 1_000_000
            fun befiehl(b: Int): Int { // so, wie es von der Uhr kommt
                var r = 0
                runOnMainSync { r = uhr.fern.antworte(mapOf("b" to listOf(++nr, b, System.currentTimeMillis() / 1000)), System.currentTimeMillis())["r"] as Int }
                return r
            }
            check(befiehl(2) == 1) { "Stoppen geht nicht" }
            warte("gestoppt") { if (Aufnahmedienst.stand == Aufnahmedienst.Stand.BEREIT) true else null }
            Thread.sleep(maxOf(0, aus + 65_000 - SystemClock.elapsedRealtime())) // nach einer Minute im Hintergrund nimmt Android Apps die Rechte
            check(befiehl(1) == 1) { "Starten geht nicht" }
            k.bilder.set(0); kommtWas("Neu gestartet")
            miss("Neu gestartet")
            check(befiehl(2) == 1); warte("gestoppt") { if (Aufnahmedienst.stand == Aufnahmedienst.Stand.BEREIT) true else null }
            // Gegenprobe: Liegt es wirklich am Dienst?
            runOnMainSync { uhr.gewollt = false; a.finish() }
            warte("Dienst weg") { if (Aufnahmedienst.stand == null) true else null }
            Thread.sleep(2000)
            val ohne = Zaehlkamera(); val faden = Thread { ohne.nimmAuf(k.zuletzt, 0.0, Aufnahmeart.VOLL) }.apply { start() }
            Thread.sleep(6000)
            melde("  Gegenprobe ohne Dienst: ${ohne.bilder.get()} Bilder in 6 s, ${ohne.fehler ?: "kein Fehler"}")
            ohne.stoppe(); faden.join(5000)
        } finally {
            Dunkel.nachMs = sonst
            k.stoppe()
            runOnMainSync { uhr.gewollt = false; if (!a.isFinishing) a.finish() }
            befehl("dumpsys deviceidle unforce"); befehl("input keyevent KEYCODE_WAKEUP"); befehl("wm dismiss-keyguard")
        }
    }

    /** Die Seite „Aufnehmen“ mit nachgemachter Kamera, denn eine mit 120 Bildern je Sekunde hat der Emulator nicht. */
    private fun aufnahmeseite() {
        val vorher = ctx.resources.configuration.fontScale; val sonst = Dunkel.nachMs
        Dunkel.nachMs = 600_000 // hier soll es hell bleiben
        try {
            for (schrift in listOf(vorher, 1.3f)) {
                val wie = if (schrift == vorher) "" else "_gross"
                if (schrift != vorher) stelleSchrift(schrift)
                val stand = java.util.concurrent.atomic.AtomicReference(FpsTest.Stand(0, 1, null, "normal", 84))
                val teile = AtomicInteger(1); val schluss = java.util.concurrent.CountDownLatch(1)
                var belichtung = Double.NaN; var gewaehlt: Aufnahmeart? = null
                val a = oeffne(MainActivity::class.java, null) as MainActivity
                a.rekorder = object : MainActivity.Rekorder {
                    override fun nimmAuf(kamera: String, korrektur: Double, art: Aufnahmeart) { belichtung = korrektur; gewaehlt = art; schluss.await() }
                    override fun stand() = stand.get()
                    override fun trenne() { teile.incrementAndGet() }
                    override fun stoppe() = schluss.countDown()
                }
                try {
                    warte("Fenster") { if (a.hasWindowFocus()) true else null }
                    fun steht(s: String) = warte(s) { suche<TextView>(a) { it.isShown && it.text.toString() == s } }
                    fun uhr(s: String) = warte("Uhr $s") { suche<Platten>(a) { it.isShown && it.width > 0 && it.text == s } }
                    tippe(a, "Aufnehmen")
                    steht("Bereit"); uhr("00:00")
                    tippe(a, "−1 EV")
                    fun art(i: Aufnahmeart) = "${i.text}, ${i.gbJeStunde().roundToInt()} GB je Stunde"
                    tippe(a, art(Aufnahmeart.HALB)); gilt(a, art(Aufnahmeart.HALB))
                    warte("Vorhersage") { suche<TextView>(a) { it.isShown && Regex("\\d+ GB frei, reicht für \\d+(,5)? Stunden").matches(it.text) } }
                    foto("aufnehmen$wie")
                    tippe(a, "Aufnahme starten")
                    steht("Aufnahme läuft · Teil 1")
                    check(belichtung == -1.0 && gewaehlt == Aufnahmeart.HALB) { "Belichtung $belichtung, $gewaehlt" }
                    // Während der Aufnahme lässt sich nichts verstellen, nur stoppen
                    for (k in listOf("automatisch", "−1 EV", "−2 EV", "Video auswerten") + Aufnahmeart.entries.map(::art)) check(!suche<Button>(a) { name(it) == k }!!.isEnabled) { "„$k“ geht während der Aufnahme" }
                    check(finde(a, "Aufnahme stoppen").isEnabled) { "Stoppen geht nicht" }
                    stand.set(FpsTest.Stand(768, 3, 119.94, "leicht warm", 71)); uhr("12:48")
                    steht("Aufnahme läuft · Teil 3"); steht("119,9 Bilder/s · Temperatur leicht warm · 71 GB frei")
                    Thread.sleep(300); foto("aufnahme_laeuft$wie")
                    sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_VOLUME_UP)
                    check(teile.get() == 2) { "Lauter-Taste: ${teile.get() - 1} neue Teile" }
                    stand.set(FpsTest.Stand(3759, 14, 97.3, "HEISS (Drosselung)", 38, heiss = true)); uhr("1:02:39")
                    steht("97,3 Bilder/s · Temperatur zu hoch · 38 GB frei"); steht("Zu heiß, Android bremst. Handy in den Schatten!")
                    Thread.sleep(300); foto("aufnahme_heiss$wie")
                    alleKnoepfe(a, "Aufnahme läuft, Schrift $schrift").let { check(it == 11) { "$it statt 11 Knöpfe" } } // Leiste 3, Belichtung 3, Bilder 3, Bildschirm, Stoppen
                    for (t in alle(a.window.decorView).filterIsInstance<TextView>().filter { it.isShown && it.width > 0 }) runOnMainSync {
                        t.layout?.let { l -> check(l.height <= t.height && (0 until l.lineCount).none { l.getEllipsisCount(it) > 0 } && (l.lineCount == 0 || l.getLineEnd(minOf(l.lineCount, t.maxLines) - 1) >= t.text.length)) { "Abgeschnitten: „${t.text}“" } }
                    }
                    check(suche<Platten>(a) { it.isShown && it.text == "1:02:39" }!!.height > 60 * a.resources.displayMetrics.density) { "Die Uhr ist zu klein" }
                    stand.set(FpsTest.Stand(3800, 14, 119.9, "normal", 3)); uhr("1:03:20")
                    steht("119,9 Bilder/s · Temperatur normal · 3 GB frei"); steht("Speicher fast voll. Unter 2 GB endet die Aufnahme.")
                    // Eine andere Seite ansehen und zurück: Die Aufnahme läuft weiter
                    tippe(a, "Videos"); tippe(a, "Aufnehmen")
                    check(schluss.count == 1L) { "Der Seitenwechsel hat die Aufnahme beendet" }
                    tippe(a, "Aufnahme stoppen")
                    warte("gestoppt") { if (schluss.count == 0L) true else null }
                    steht("Bereit"); uhr("00:00")
                    warte("wieder frei") { suche<Button>(a) { name(it) == "automatisch" && it.isEnabled } }
                    gilt(a, "−1 EV")
                    finde(a, "Aufnahme starten")
                } finally {
                    schluss.countDown()
                    runOnMainSync { a.finish() }
                }
            }
        } finally { stelleSchrift(vorher); Dunkel.nachMs = sonst }
    }

    /** Zwei erfundene Aufschläge knapp an der Linie, dazu gerechnete Ballspuren: Animation im Player und im gespeicherten Video. */
    private fun animation() {
        val v = ergebnis ?: error("keine Auswertung")
        val uri = video.buildUpon().fragment("animation").build()
        val u = DoubleArray(v.zeitenUs.size) { Double.NaN }; val w = u.copyOf()
        fun flug(t: Double, x: Double, y: Double, tempo: DoubleArray, von: Double, bis: Double) = Flugbahn(t, doubleArrayOf(x, y, Platz.BALLRADIUS), tempo, 0.0, von, bis, Reihe(DoubleArray(0), DoubleArray(0), DoubleArray(0))).let { f ->
            for (i in u.indices) if (i / v.fps in von..bis) f.zustand(i / v.fps).let { o -> v.kameraBei(i).projiziere(o[0], o[1], o[2]).let { v.linse.verzerre(it[0], it[1]) }.let { u[i] = it[0]; w[i] = it[1] } }
        }
        flug(0.5, -4.0, -10.0, doubleArrayOf(-2.0, -18.0, -5.0), 0.21, 0.5); flug(0.5, -4.0, -10.0, doubleArrayOf(-1.5, -11.0, 3.5), 0.51, 0.65)
        flug(1.0, 4.21, -9.32, doubleArrayOf(2.0, -20.0, -5.5), 0.71, 1.0); flug(1.0, 4.21, -9.32, doubleArrayOf(1.5, -12.0, 4.0), 1.01, 1.1)
        fun auf(t: Double) = Marke(false, t, 0.0, 12.0, 2.7, "150 km/h", "Aufschlag", "", 0.0, Seite.HINTEN, true, 150.0)
        val marken = listOf(auf(0.2), Marke(true, 0.5, -4.0, -10.0, 0.0, "IN", "12 ± 4 cm im Feld", "IN", 2.0, Seite.VORN, abstandM = 0.115, unsicherM = 0.04),
            auf(0.7), Marke(true, 1.0, 4.21, -9.32, 0.0, "OUT", "10 ± 4 cm im Aus", "OUT", 2.0, Seite.VORN, abstandM = -0.095, unsicherM = 0.041))
        Ergebnis(uri, "Animation", v.breite, v.hoehe, v.fps, v.zeitenUs, u, w, v.kamera, v.linse, marken, "Test\n\n", v.lagen,
            listOf(0.2, 0.7).mapIndexed { i, t -> Punktvorschlag(listOf(t), Seite.HINTEN, if (i == 0) Haelfte.EINSTAND else Haelfte.VORTEIL, Punktende(0.9, t + 0.3, "Test", 1)) }).speichere(ctx)
        // Auswertungen vor 0.29.0 nennen den Abstand nur im Text; auch dazu gibt es die Animation
        val datei = File(File(ctx.filesDir, "auswertungen"), Ergebnis.kennung(uri) + ".json")
        val neu = datei.readText()
        datei.writeText(JSONObject(neu).apply { getJSONArray("marken").let { m -> for (i in 0 until m.length()) m.getJSONObject(i).run { remove("abstand"); remove("unsicher") } } }.toString())
        Ergebnis.lade(ctx, uri)!!.let { e -> check(e.marken.filter(e::knapp).map { it.abstandM } == listOf(0.12, -0.1) && e.marken.all { !it.aufsprung || e.film(it) != null }) { "Ältere Auswertung: ${e.marken.map { it.abstandM }}" } }
        datei.writeText(neu)
        // Hinten zählen nur Aufschläge, und nur bis 15 cm
        for ((mitAufschlag, genau) in listOf(true to 0.14, true to 0.16, false to 0.05)) {
            val x = DoubleArray(u.size) { Double.NaN }; val y = x.copyOf()
            val f = Flugbahn(0.5, doubleArrayOf(-0.12, 5.9, Platz.BALLRADIUS), doubleArrayOf(-3.5, 33.0, -8.0), 0.0, 0.21, 0.5, Reihe(DoubleArray(0), DoubleArray(0), DoubleArray(0)))
            for (i in x.indices) if (i / v.fps in 0.21..0.5) f.zustand(i / v.fps).let { o -> v.kameraBei(i).projiziere(o[0], o[1], o[2]).let { v.linse.verzerre(it[0], it[1]) }.let { x[i] = it[0]; y[i] = it[1] } }
            val ball = Marke(true, 0.5, -0.12, 5.9, 0.0, "IN", "", "IN", 2.0, Seite.HINTEN, abstandM = 0.12, unsicherM = genau)
            val e = Ergebnis(uri, "Hinten", v.breite, v.hoehe, v.fps, v.zeitenUs, x, y, v.kamera, v.linse, listOf(Marke(false, 0.2, 0.0, -12.0, 2.7, "", "", "", 0.0, Seite.VORN, mitAufschlag, 150.0), ball), "Test\n\n", v.lagen)
            check(e.film(ball)?.titel == (if (mitAufschlag && genau < 0.15) "KNAPPER AUFSCHLAG" else null) && e.knapp(ball) == (e.film(ball) != null)) { "Ball hinten, Aufschlag $mitAufschlag, ± $genau m: ${e.film(ball)?.titel}" }
        }
        ctx.getSharedPreferences("export", Context.MODE_PRIVATE).edit().clear().putInt("vorlauf", 0).putInt("nachlauf", 0).commit()
        val a = oeffne(VideoActivity::class.java, uri) as VideoActivity
        try {
            val l = warte("Punkteliste") { if (a.hasWindowFocus() && a.spieler != null) suche<Punkteliste>(a) { it.isShown } else null }
            val e = l.wertung.erg
            val baelle = e.marken.filter { it.aufsprung }
            check(l.wertung.zeilen.indices.map { l.wertung.knappe(it) } == baelle.map { listOf(it) }) { "Knappe Bälle je Punkt: ${l.wertung.zeilen.indices.map { i -> l.wertung.knappe(i).map { it.t } }}" }
            val zweiter = (1.05 * e.fps).roundToInt()
            a.spieler!!.springe(zweiter)
            warte("Sprung") { if (a.spieler!!.gezeigt == zweiter && suche<Einblendung>(a)!!.bild == zweiter) true else null } // den gelben Rand hat der Knopf schon beim ersten Punkt
            warte("Knopf bekommt den gelben Rand") { suche<Button>(a) { name(it) == "Animation" && (it as? Knopf)?.art == Art.RUFT } }
            tippe(a, "Animation")
            val f = warte("Animation") { a.ballfenster?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
            check(f.ball === baelle[1] && e.film(f.ball)!!.titel == "KNAPPER AUFSCHLAG") { "Gezeigt wird der Ball bei ${f.ball.t}, ${e.film(f.ball)?.titel}" }
            val offen = System.nanoTime()
            warte("erstes Bild der Animation") { lateinit var b: Bitmap; runOnMainSync { b = f.bild.getBitmap(64, 36)!! }; if (Color.red(b.getPixel(32, 30)) > 20) true else null }
            melde("  Erstes Bild der Animation %.1f s nach dem Fenster".format((System.nanoTime() - offen) / 1e9))
            for ((ms, name) in listOf(300L to "echt", 1700L to "platz", 1700L to "fahrt")) { Thread.sleep(ms); foto("animation_$name") }
            warte("Urteil", 60_000) { if (f.fertig) true else null }
            Thread.sleep(300)
            foto("animation_ende")
            lateinit var schluss: Bitmap
            runOnMainSync { schluss = f.bild.getBitmap(W, H)!! }
            pruefeSchluss(schluss, e.film(baelle[1])!!)
            fun knopf(s: String) = mitte(a, warte(s) { alle(f.window!!.decorView).filterIsInstance<Button>().firstOrNull { it.width > 0 && (it.text.toString() == s || it.contentDescription == s) } }, s)
            fun dabei(ja: Boolean) = warte("Beim Speichern dabei: $ja") { alle(f.window!!.decorView).filterIsInstance<Button>().firstOrNull { it.text.toString() == "Beim Speichern dabei" && it.isSelected == ja } }
            dabei(false)
            tippe(knopf("Beim Speichern dabei"))
            dabei(true)
            check(Wertung(ctx, e).run { baelle(nurMarkierte = true) == listOf(baelle[1]) && !markiert(baelle[0]) }) { "Markierung nicht gespeichert" }
            tippe(knopf("Voriger knapper Ball"))
            check(f.ball === baelle[0] && !f.fertig) { "Blättern wirkt nicht: ${f.ball.t}" }
            // Dreimal derselbe Ball: Am Ende muss jedes Mal dasselbe Bild stehen, auch mit denselben Farben
            fun ende(): Bitmap {
                warte("Urteil zum ersten Ball", 60_000) { if (f.fertig) true else null }
                Thread.sleep(300)
                lateinit var b: Bitmap
                runOnMainSync { b = f.bild.getBitmap(W, H)!! }
                return b
            }
            val einmal = ende()
            for (mal in 2..3) {
                tippe(knopf("Nochmal"))
                warte("läuft noch einmal") { if (!f.fertig) true else null }
                val noch = ende()
                val weg = (0 until H step 4).maxOf { y -> (0 until W step 4).maxOf { x -> val p = einmal.getPixel(x, y); val q = noch.getPixel(x, y); maxOf(kotlin.math.abs(Color.red(p) - Color.red(q)), kotlin.math.abs(Color.green(p) - Color.green(q)), kotlin.math.abs(Color.blue(p) - Color.blue(q))) } }
                melde("  Beim $mal. Mal weicht das letzte Bild um höchstens $weg ab")
                check(weg < 12) { "Beim $mal. Mal sieht die Animation anders aus: $weg" }
            }
            tippe(knopf("Nochmal"))
            warte("läuft noch einmal") { if (!f.fertig) true else null }
            tippe(knopf("Schließen")) // mitten im Lauf
            warte("Fenster zu") { if (a.hasWindowFocus()) true else null }

            // Filter und Speichern-Fenster
            tippe(a, "Filter")
            klicke("Knapper Ball")
            warte("Zahl der Punkte") { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("2 von 2 Punkten")?.firstOrNull() }
            Thread.sleep(300)
            foto("animation_filter")
            klicke("Durchgehen")
            warte("Filter gilt") { if (a.hasWindowFocus() && l.passend == listOf(0, 1)) true else null }
            runOnMainSync { l.markiere(0); l.markiere(1) }
            tippe(a, "Export")
            val d = warte("Exportfenster") { a.exportwahl?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
            fun steht(s: String) = warte(s) { alle(d.window!!.decorView).filterIsInstance<TextView>().firstOrNull { it.isShown && s in it.text } }
            // „Alle 2“ steht auch bei den Ballwechseln weiter oben
            fun druecke(s: String) = tippe(mitte(a, warte("Knopf $s") { alle(d.window!!.decorView).filterIsInstance<Button>().lastOrNull { it.isShown && it.width > 0 && it.text.toString() == s } }.also(::rolleZu), s))
            steht("Dazu eine Animation") // „Beim Speichern dabei“ gilt, ohne dass man hier etwas umstellt
            druecke("Alle 2"); steht("Dazu 2 Animationen")
            druecke("Markierte 1"); steht("Dazu eine Animation")
            Thread.sleep(300)
            foto("animation_export")
            highlights(a, d, l)
            kurzvideo(a, l)
            gespeicherteAnimation(e, baelle[1])
        } finally {
            ctx.getSharedPreferences("export", Context.MODE_PRIVATE).edit().clear().commit()
            runOnMainSync { a.ballfenster?.dismiss(); a.finish() }
        }
    }

    /** Highlights im Speichern-Fenster einzeln ansehen, herausnehmen, wieder dazunehmen und speichern. Im Video steckt dann auch die Animation zum markierten Ball in Punkt 2. */
    private fun highlights(a: VideoActivity, d: android.app.Dialog, l: Punkteliste) {
        val w = l.wertung; val e = w.erg
        fun alles() = alle(d.window!!.decorView).filter { it.isShown && it.width > 0 }
        fun druecke(s: String) = tippe(mitte(a, warte("Knopf $s") { alles().firstOrNull { it is Button && it.text.startsWith(s) || it.contentDescription?.toString() == s } }.also(::rolleZu), s))
        fun steht(s: String) = warte(s) { alles().filterIsInstance<TextView>().firstOrNull { s in it.text } }
        // Punkt für Punkt lägen beide Bälle in beiden Ausschnitten: Das Testvideo ist nur gut eine Sekunde lang
        fun bilder(vararg p: Int) = Schnittfolge.aus(Schnitt.schlaege(w.zeilen, e.ball, e.dauer, Schnittregel(0.0, 0.0), null, p.toList()), e.fps, e.zeitenUs.size)!!.teile
        val sicht = alles().filterIsInstance<Vorschau>().single()
        fun gewaehlt(soll: List<IntRange>) = warte("Vorschau mit $soll statt ${sicht.folge?.teile}") { if (sicht.folge?.teile == soll) true else null }
        fun gespielt(soll: List<IntRange>) {
            gewaehlt(soll)
            warte("bis zum Ende gespielt", 60_000) { sicht.spieler?.takeIf { !it.spielt && it.gezeigt == soll.last().last } }
            warte("letztes Bild") { if (sicht.bild == soll.last().last) true else null }
        }

        druecke("Schlag für Schlag")
        druecke("Highlights 2")
        gewaehlt(bilder(0, 1))
        check(bilder(0, 1) == bilder(0) + bilder(1) && bilder(0).last().last < bilder(1).first().first) { "Punkte nicht getrennt: ${bilder(0)}, ${bilder(1)}" }
        steht("mit Animation")
        alles().filterIsInstance<TextView>().filter { "mit Animation" in it.text }.map { it.text.toString() }.toList().let { check(it == listOf("Punkt 2 · 0:00 · mit Animation")) { "Animation bei $it" } }
        druecke("Highlight Punkt 2")
        gewaehlt(bilder(1))
        warte("Animation in der Vorschau", 60_000) { if (sicht.filmstand > 5) true else null }
        foto("highlights_animation")
        gespielt(bilder(1))
        Thread.sleep(300)
        foto("highlights")
        druecke("Punkt 2: kein Highlight mehr")
        steht("Highlights 1"); steht("Ohne Animation")
        check(w.favoriten == listOf(0) && sicht.folge!!.teile == bilder(1)) { "Herausgenommen: ${w.favoriten}, Vorschau ${sicht.folge?.teile}" }
        check(alle(l).mapNotNull { it.contentDescription?.toString() }.toList().let { t -> "1, Highlight" in t && "2, Highlight" !in t }) { "Die Punkteliste zeigt noch den alten Stern" }
        druecke("Alle Highlights abspielen")
        gespielt(bilder(0))
        Thread.sleep(300)
        foto("highlights_ohne")
        druecke("Punkt 1: kein Highlight mehr")
        steht("Kein Highlight mehr dabei")
        druecke("Punkt 1: wieder als Highlight")
        gewaehlt(bilder(0))
        druecke("Punkt 2: wieder als Highlight")
        gewaehlt(bilder(0, 1))
        Thread.sleep(300)
        check(sicht.bild == bilder(0).last().last) { "Die Vorschau sprang auf Bild ${sicht.bild}" }
        // Wer das gerade gezeigte herausnimmt, sieht das nächste und nicht wieder den Anfang
        druecke("Punkt 1: kein Highlight mehr")
        gewaehlt(bilder(1))
        warte("nächstes Highlight") { if (sicht.bild == bilder(1).first().first) true else null }
        druecke("Punkt 1: wieder als Highlight")
        gewaehlt(bilder(0, 1))
        Thread.sleep(300)
        check(sicht.bild == bilder(1).first().first) { "Die Vorschau sprang auf Bild ${sicht.bild}" }

        steht("Dazu eine Animation")
        val soll = bilder(0, 1).sumOf { it.last - it.first + 1 } / e.fps + KnapperBall.DAUER
        druecke("Speichern (")
        warte("Highlights gespeichert", 120_000) { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Das Video liegt in der Galerie")?.firstOrNull() }
        val tabelle = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = ctx.contentResolver.query(tabelle, arrayOf(MediaStore.Video.Media._ID), "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("Animation_Highlights%"), null)!!.use {
            check(it.count == 1 && it.moveToFirst()) { "${it.count} Videos mit Highlights in der Galerie" }
            ContentUris.withAppendedId(tabelle, it.getLong(0))
        }
        try {
            val dauer = Dekoder(ctx, uri, null).use { it.zeiten() }.let { (it.last() - it.first()) / 1e6 + 1 / e.fps }
            melde("  Highlights mit Animation: %.2f s, davon %.2f s Animation".format(dauer, KnapperBall.DAUER))
            check(kotlin.math.abs(dauer - soll) < 0.1) { "%.2f s gespeichert statt %.2f s: Fehlt die Animation?".format(dauer, soll) }
        } finally { ctx.contentResolver.delete(uri, null, null) }
        klicke("OK")
    }

    /** Das vorgeschlagene Kurzvideo speichern: Szenen und Animation müssen so lang sein wie geplant. */
    private fun kurzvideo(a: VideoActivity, l: Punkteliste) {
        val w = l.wertung; val e = w.erg
        val kern = Kurzvideo(w.zeilen, e.ball, e.dauer, w.linkshaender, e.fps)
        val plan = kern.plane(90.0, titel = TITEL, zeitlupe = true)
        check(plan.szenen.map { it.anlass } == listOf(Anlass.HIGHLIGHT, Anlass.AUFSCHLAG, Anlass.KNAPP) && plan.animationen.size == 1) { "Szenen: ${plan.szenen.map { it.anlass }}, ${plan.animationen}" }
        warte("Player") { if (a.hasWindowFocus()) true else null }
        tippe(a, "Export")
        val d = warte("Exportfenster") { a.exportwahl?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
        fun alles() = alle(d.window!!.decorView).filter { it.isShown && it.width > 0 }
        fun druecke(s: String) = tippe(mitte(a, warte("Knopf $s") { alles().firstOrNull { it is Button && it.text.startsWith(s) || it.contentDescription?.toString() == s } }.also(::rolleZu), s))
        druecke("Kurzvideo")
        warte("Szenen") { alles().filterIsInstance<TextView>().firstOrNull { it.text.startsWith("3 Szenen") && "Dazu eine Animation" in it.text } }
        val sicht = alles().filterIsInstance<Vorschau>().single()
        val s = sicht.spieler!!
        fun gewaehlt(teile: List<ClosedFloatingPointRange<Double>>, einlagen: Int) {
            val soll = Schnittfolge.aus(teile, e.fps, e.zeitenUs.size)!!.teile
            warte("Vorschau mit $soll und $einlagen Einlagen statt ${sicht.folge?.teile}") { if (sicht.folge?.teile == soll && sicht.ablauf!!.teile.count { it.einlage != null } == einlagen) true else null }
        }
        fun gespielt(teile: List<ClosedFloatingPointRange<Double>>, einlagen: Int) {
            gewaehlt(teile, einlagen)
            warte("bis zum Ende gespielt", 90_000) { if (!s.spielt && sicht.ablauf!!.strecken.let { s.ort.strecke == it.size - 1 && s.ort.bild == it.last().bilder.last }) true else null }
        }
        // Eine Szene einzeln ansehen, mit Zeitlupe danach, dann wieder alles
        val aufschlag = plan.auswahl.single { it.szene.anlass == Anlass.AUFSCHLAG }
        check(aufschlag.szene.lupe != null) { "Zum Aufschlag gibt es keine Zeitlupe" }
        /** Die Uhr in der Zeile dieser Szene; der Text rechts zählt mit. Das Highlight zeigt denselben Schlag, und den gibt es nur einmal langsam. */
        fun lupe(an: Boolean) {
            druecke("Härtester Aufschlag ${if (an) "mit" else "ohne"} Zeitlupe")
            warte("Uhr umgeschaltet") { alles().firstOrNull { it.contentDescription?.toString() == "Härtester Aufschlag ${if (an) "ohne" else "mit"} Zeitlupe" } }
            val n = kern.stelleZusammen(plan.auswahl.map { if (it.szene.anlass == Anlass.AUFSCHLAG) it.copy(langsam = an) else it }, TITEL).zeitlupen.size
            val soll = "Dazu eine Animation" + if (n == 0) " nach" else if (n == 1) " und eine Zeitlupe nach" else " und $n Zeitlupen nach"
            warte(soll) { alles().filterIsInstance<TextView>().firstOrNull { soll in it.text } }
        }
        /** Solange sich etwas bewegt, ruht die Oberfläche nicht, und tippe() kehrt oft erst danach zurück: deshalb schon vor dem Antippen durchgehend mitlesen. */
        fun nebenher(vararg liest: () -> Unit, tu: () -> Unit) {
            val fertig = AtomicBoolean(false)
            val faeden = liest.map { Thread { while (!fertig.get()) { it(); Thread.sleep(2) } }.apply { start() } }
            try { tu() } finally { fertig.set(true); faeden.forEach { it.join() } }
        }
        if (aufschlag.langsam) lupe(false)
        lupe(true)
        val langsam = java.util.Collections.synchronizedList(ArrayList<Int>()) // diese Bilder liefen in Zeitlupe
        val strecke = java.util.concurrent.atomic.AtomicReference<IntRange>()
        val langsames = java.util.concurrent.atomic.AtomicReference<Bitmap>()
        nebenher(
            {
                val o = s.ort
                sicht.ablauf?.strecken?.getOrNull(o.strecke)?.takeIf { s.spielt && it.tempo < 1 && o.bild in it.bilder }?.let { strecke.set(it.bilder); if (langsam.lastOrNull() != o.bild) langsam += o.bild }
            },
            { strecke.get()?.let { if (langsames.get() == null && s.spielt && (langsam.lastOrNull() ?: 0) > (it.first + it.last) / 2) langsames.set(uiAutomation.takeScreenshot()) } },
        ) {
            druecke("Szene Härtester Aufschlag")
            gespielt(listOf(plan.szenen[1].teil), 1)
        }
        strecke.get().let { b ->
            melde("  Zeitlupe in der Vorschau: ${langsam.size} Bilder aus $b, von ${langsam.firstOrNull()} bis ${langsam.lastOrNull()}")
            check(b != null && langsam == langsam.sorted() && langsam.first() < b.first + (b.last - b.first) / 4 && langsam.last() > b.last - (b.last - b.first) / 4 && langsam.size > (b.last - b.first) / 3) { "Zeitlupe in der Vorschau: $langsam aus $b" }
        }
        langsames.get()?.let { foto("kurzvideo_vorschau_zeitlupe", it) }
        if (!aufschlag.langsam) lupe(false)
        val filmBis = java.util.concurrent.atomic.AtomicReference(-1.0)
        val titelAb = java.util.concurrent.atomic.AtomicLong(); val bildAb = java.util.concurrent.atomic.AtomicLong(); val aufnahme = java.util.concurrent.atomic.AtomicReference<Bitmap>()
        fun steht() = titelAb.get() != 0L && bildAb.get() == 0L
        nebenher(
            { if (titelAb.get() == 0L) titelAb.set(s.halt.ab) else if (steht() && s.halt.ab == 0L) bildAb.set(System.nanoTime()) },
            { sicht.filmstand.let { if (it > filmBis.get()) filmBis.set(it) } },
            { if (aufnahme.get() == null && steht() && System.nanoTime() - titelAb.get() > 500_000_000) aufnahme.set(uiAutomation.takeScreenshot()) },
        ) {
            druecke("Ganzes Kurzvideo abspielen")
            gespielt(plan.teile, plan.animationen.size + plan.zeitlupen.size)
        }
        check(titelAb.get() != 0L && bildAb.get() != 0L) { "In der Vorschau kam kein Titel" }
        val stand = (bildAb.get() - titelAb.get()) / 1e9
        melde("  In der Vorschau steht der Titel %.2f s, dann läuft das Bild".format(stand))
        check(stand > TITEL - 0.01 && stand < TITEL + 1) { "Der Titel steht in der Vorschau $stand s" }
        melde("  Die Animation lief in der Vorschau %.1f s".format(filmBis.get()))
        check(filmBis.get() > KnapperBall.DAUER - 0.3) { "Die Animation lief in der Vorschau nur ${filmBis.get()} s" }
        aufnahme.get()?.let { foto("kurzvideo_vorschau_titel", it) }
        Thread.sleep(300)
        foto("kurzvideo_animation")
        // Vorspann: Beim ersten Mal fragt die App, danach steht er in der Vorschau und im gespeicherten Video ganz am Anfang
        druecke("Vorspann dazunehmen")
        trageEin("Datum", "22. Dezember 2026"); trageEin("Ort", "Musterstadt")
        foto("vorspann_frage")
        klicke("Fertig")
        val vorspann = warte("Vorspann eingegeben") { w.vorspann }
        check(vorspann == Vorspann(w.namen?.a.orEmpty(), w.namen?.b.orEmpty(), "22. Dezember 2026", "Musterstadt")) { "Vorspann: $vorspann" }
        warte("Vorspann in der Vorschau") { sicht.tafel }
        warte("Fenster wieder vorn") { if (d.window!!.decorView.hasWindowFocus()) true else null }
        Thread.sleep(300)
        foto("vorspann_vorschau")
        druecke("Speichern (")
        warte("Kurzvideo gespeichert", 120_000) { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Das Video liegt in der Galerie")?.firstOrNull() }
        val tabelle = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = ctx.contentResolver.query(tabelle, arrayOf(MediaStore.Video.Media._ID), "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("Animation_Kurzvideo%"), null)!!.use {
            check(it.count == 1 && it.moveToFirst()) { "${it.count} Kurzvideos in der Galerie" }
            ContentUris.withAppendedId(tabelle, it.getLong(0))
        }
        try {
            val dauer = Dekoder(ctx, uri, null).use { it.zeiten() }.let { (it.last() - it.first()) / 1e6 + 1 / e.fps }
            val soll = plan.dauer + VORSPANN
            melde("  Kurzvideo: %.2f s, geplant %.2f s".format(dauer, soll))
            check(kotlin.math.abs(dauer - soll) < 0.1) { "%.2f s gespeichert statt %.2f s".format(dauer, soll) }
            Dekoder(ctx, uri, null).use { dek ->
                val b = YuvBild(W, H); val bei = (2 * e.fps).roundToInt()
                repeat(bei) { dek.naechstes().let { o -> check(o >= 0) { "Bild $it fehlt" }; dek.zeige(o, false) } }
                dek.kopiere(dek.naechstes().also { o -> check(o >= 0) { "Bild $bei fehlt" } }, b)
                val bild = bitmap(b)
                foto("vorspann_gespeichert", bild)
                val gemalt = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { Titelkarte.vorspann(ctx, vorspann, VORSPANN).zeichne(Canvas(it), W.toFloat(), H.toFloat(), bei / e.fps) }
                abweichung(bild, gemalt).let { melde("  Der Vorspann weicht im Mittel um %.1f vom Gemalten ab".format(it)); check(it < 8) { "Der Vorspann weicht um $it ab" } }
            }
        } finally { ctx.contentResolver.delete(uri, null, null) }
        klicke("OK")
    }

    /** Mittlerer Unterschied zweier Bilder je Farbe. */
    private fun abweichung(x: Bitmap, y: Bitmap): Double {
        var summe = 0L; var zahl = 0
        for (v in 0 until H step 8) for (u in 0 until W step 8) {
            val p = x.getPixel(u, v); val q = y.getPixel(u, v)
            summe += kotlin.math.abs(Color.red(p) - Color.red(q)) + kotlin.math.abs(Color.green(p) - Color.green(q)) + kotlin.math.abs(Color.blue(p) - Color.blue(q)); zahl += 3
        }
        return summe / zahl.toDouble()
    }

    /** Letztes Bild der Animation: Abdruck in der Mitte, die Linie daneben, das Urteil im Schild. */
    private fun pruefeSchluss(b: Bitmap, film: KnapperBall) {
        val k = film.bei(KnapperBall.DAUER - 1e-3).kamera
        fun ton(x: Double, y: Double) = k.projiziere(x, y).let { p -> b.getPixel(p[0].roundToInt(), p[1].roundToInt()) }.let { (Color.red(it) + Color.green(it) + Color.blue(it)) / 3 }
        val platz = ton(film.x - 0.03, film.y + 0.15)
        val linie = ton(Platz.EINZEL - 0.025, film.y)
        val abdruck = ton(film.x, film.y)
        val rot = b.getPixel(W / 2 - 290, H - 40)
        melde("  Am Ende: Platz $platz, Linie $linie, Abdruck $abdruck, Schild ${Integer.toHexString(rot)}")
        check(platz in 45..115 && linie > 200 && abdruck < 0.5 * platz) { "Platz $platz, Linie $linie, Abdruck $abdruck" }
        check(Color.red(rot) > 180 && Color.green(rot) < 110 && Color.blue(rot) < 110) { "Schild ${Integer.toHexString(rot)} statt rot" }
    }

    /** Bild 20 bis 60 des Testvideos, dazwischen nach Bild 45 die Animation: Bilder, Zeiten und Ton müssen lückenlos passen. */
    private fun gespeicherteAnimation(e: Ergebnis, ball: Marke) {
        val film = e.film(ball)!!
        val t = System.nanoTime()
        val uri = Export(ctx, e, Anzeige(e, spur = false), AtomicBoolean(false), listOf(20 / e.fps..60 / e.fps), "Animation", listOf(Einlage(film, 40, 45))) { }.schreibe()
        try {
            val n = (KnapperBall.DAUER * e.fps).roundToInt()
            val takt = 1e6 / e.fps
            melde("  Mit $n Bildern Animation in %.1f s gespeichert".format((System.nanoTime() - t) / 1e9))
            val ton = toene(uri); val alt = toene(video)
            val von = 26 * takt; val bis = von + n * takt
            val abstaende = ton.zipWithNext { x, y -> x.first to y.first - x.first }.filter { it.first > von - 30_000 && it.first < bis + 5000 }.map { it.second }
            check(abstaende.min() > 0 && abstaende.max() < 60_000) { "Lücke im Ton: ${abstaende.min()} bis ${abstaende.max()} µs" }
            val still = ton.filter { it.first > von + 5000 && it.first < bis - 5000 }
            check(still.size > 300 && still.map { it.second }.distinct().size == 1) { "${still.size} Tonstücke, ${still.map { it.second }.distinct().size} verschiedene in der Animation" }
            for ((zeit, inhalt) in ton) {
                val quelle = if (zeit < von - 5000) zeit + e.zeitenUs[20] else if (zeit > bis + 5000) (zeit - bis).toLong() + e.zeitenUs[46] else continue
                check(alt.any { it.second == inhalt && kotlin.math.abs(it.first - quelle) < 1500 }) { "Ton bei $zeit µs stammt nicht von $quelle µs" }
            }
            Dekoder(ctx, uri, null).use { d ->
                val z = d.zeiten()
                check(z.size == 41 + n && z.indices.all { kotlin.math.abs(z[it] - z[0] - it * takt) < 1500 }) { "${z.size} Bilder statt ${41 + n}, letztes bei ${z.last()} µs" }
                val b = YuvBild(W, H); val soll = YuvBild(W, H)
                fun hell(x: Double, y: Double) = b.y[y.roundToInt() * W + x.roundToInt()].toInt() and 255
                fun ballPasst(j: Int, i: Int) {
                    val p = szene.ballBei(i / FPS.toDouble())
                    val g = gelb(Bitmap.createBitmap(bitmap(b), (p[0] - 25).toInt(), (p[1] - 25).toInt(), 50, 50)) ?: error("Bild $j: kein Ball wie im Original in Bild $i")
                    check(hypot2(g[0] + (p[0] - 25).toInt() - p[0], g[1] + (p[1] - 25).toInt() - p[1]) < 4) { "Bild $j zeigt nicht Bild $i des Originals" }
                }
                for (j in z.indices) {
                    val o = d.naechstes()
                    check(o >= 0) { "Bild $j fehlt" }
                    val s = j - 26 // in der Animation
                    if (j != 25 && s != 0 && s != 125 && s !in IM_FLUG && s != n - 1 && s != n) { d.zeige(o, false); continue }
                    d.kopiere(o, b)
                    when (s) {
                        -1 -> ballPasst(j, 45)
                        in IM_FLUG -> { // kurz vor dem Aufsprung: der Tennisball, gelb mit weißer Naht, viermal vergrößert
                            val bild = bitmap(b)
                            foto("animation_ball_$s", Bitmap.createScaledBitmap(Bitmap.createBitmap(bild, W / 2 - 160, H / 2 - 120, 320, 240), 1280, 960, true))
                        }
                        n -> ballPasst(j, 46)
                        0 -> { // das echte Bild, unverändert
                            val i = (film.bei(0.0).videoS!! * e.fps).roundToInt()
                            szene.zeichne(soll, i / FPS.toDouble())
                            var summe = 0L
                            for (y in 0 until 600) for (x in 0 until W) summe += kotlin.math.abs((b.y[y * W + x].toInt() and 255) - (soll.y[y * W + x].toInt() and 255))
                            melde("  Erstes Bild der Animation weicht im Mittel um %.1f vom Original ab".format(summe / (600.0 * W)))
                            check(summe < 8L * 600 * W) { "Das echte Bild fehlt" }
                        }
                        125 -> { // gerade ganz gezeichnet, die Kamera steht noch: Die Linien liegen auf den echten
                            foto("animation_blick", bitmap(b))
                            for ((x, y) in listOf(-4.09 to -9.0, 4.09 to -4.0, 5.46 to -7.0, 0.0 to -3.0, 2.0 to -6.375, -2.5 to -11.835)) {
                                val p = szene.kamera.projiziere(x, y)
                                val auf = (-2..2).flatMap { a -> (-2..2).map { c -> hell(p[0] + a, p[1] + c) } }.max()
                                val quer = kotlin.math.abs(x) > 4 || x == 0.0 // eine Linie längs, dann daneben sehen
                                val neben = szene.kamera.projiziere(if (quer) x + 0.4 else x, if (quer) y else y + 0.6).let { hell(it[0], it[1]) }
                                check(auf > neben + 60) { "Linie bei $x, $y: $auf, daneben $neben" }
                            }
                            // Beide Netzpfosten und der Gurt in der Mitte stehen, wo sie hingehören
                            for (x in listOf(-6.44, 0.0, 6.44)) {
                                fun ton(quer: Double) = szene.kamera.projiziere(x + quer, 0.0, 0.6).let { p -> (-1..1).maxOf { hell(p[0] + it, p[1]) } }
                                melde("  Netz bei %.2f m: %d, daneben %d und %d".format(x, ton(0.0), ton(-0.25), ton(0.25)))
                                check(ton(0.0) > maxOf(ton(-0.25), ton(0.25)) + 40) { "Am Netz fehlt etwas bei $x m" }
                            }
                        }
                        n - 1 -> bitmap(b).let { foto("animation_gespeichert", it); pruefeSchluss(it, film) }
                    }
                }
            }
        } finally { ctx.contentResolver.delete(uri, null, null) }
    }

    private fun statistik() {
        val e = ergebnis ?: error("keine Auswertung")
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        try {
            val s = warte("Abspieler") { if (a.hasWindowFocus()) a.spieler else null }
            s.springe(60)
            warte("Sprung") { if (s.gezeigt == 60) true else null }
            warte("Uhr in Minuten") { suche<TextView>(a) { it.isShown && it.text.toString() == "0:01,0" } }
            warte("Nummer des Bilds") { suche<TextView>(a) { it.isShown && it.text.startsWith("Bild 61/") } }
            tippe(a, "Statistik")
            val d = warte("Statistik") { a.statistik?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
            val ansichten = alle(d.window!!.decorView).toList()
            val karte = ansichten.filterIsInstance<Aufschlagkarte>().single()
            warte("Karte") { if (karte.width > 0) true else null }
            // Anna steht hinten und hat nicht aufgeschlagen, Ben vorn
            check(karte.orte.isEmpty()) { "Karte des hinteren Spielers zeigt ${karte.orte.size} Aufschläge" }
            tippe(mitte(a, ansichten.first { it is Button && it.text == "Ben" }, "Ben"))
            val o = warte("Karte mit Aufschlag") { karte.orte.singleOrNull() }
            melde("  Aufschlag bei %.2f s auf %.2f, %.2f m, %s, %.0f km/h".format(o.t, o.x, o.y, o.zone.text, o.kmh ?: Double.NaN))
            check(o.drin && o.gewonnen && o.zweiter == false && o.kmh != null) { "Aufschlag falsch gezählt" }
            szene.pruefeAufsprung(e.marken.first { it.aufsprung }.t, o.x, o.y)?.let { error("Karte: $it") }
            for (z in listOf("Asse: Anna 0, Ben 0", "1. Aufschlag im Feld: Anna –, Ben 100 %", "Punkte gewonnen: Anna 0 %, Ben 100 %")) {
                check(ansichten.any { it.contentDescription == z }) { "Zeile fehlt: $z; da sind ${ansichten.mapNotNull { it.contentDescription }}" }
            }
            // Der Ball wurde in 2,6 m Höhe getroffen; ein einziger Aufschlag zählt nur ungefähr
            val hoch = e.ball.single { it.aufschlag }.abschlaghoehe
            melde("  Abschlaghöhe %.2f m".format(hoch ?: Double.NaN))
            check(hoch != null && kotlin.math.abs(hoch - 2.6) < 0.12) { "Abschlaghöhe $hoch statt 2,6 m" }
            check(ansichten.any { it.contentDescription == "Mittlere Abschlaghöhe: Anna –, Ben ~%.1f m".format(Locale.GERMANY, hoch) }) { "Die Abschlaghöhe fehlt in der Statistik" }
            ansichten.first { it.contentDescription?.startsWith("Mittlere Abschlaghöhe") == true }.let(::rolleZu)
            Thread.sleep(300)
            foto("statistik")
            // Karten der Schläge: Im Testvideo gibt es nur den Aufschlag
            for (k in listOf("Platzierung", "Position", "Aufschlag")) {
                tippe(mitte(a, ansichten.first { it is Button && it.text == k }, k))
                val schlagkarte = ansichten.filterIsInstance<Schlagkarte>().single()
                warte("Karte $k") { if ((schlagkarte.isShown && schlagkarte.width > 0) == (k != "Aufschlag") && karte.isShown == (k == "Aufschlag")) true else null }
                check(schlagkarte.orte.isEmpty()) { "Schläge, die es nicht gibt" }
                if (k == "Position") foto("statistik_position")
            }
            for ((k, n) in listOf("2." to 0, "1." to 1)) {
                tippe(mitte(a, ansichten.first { it is Button && it.text == k }, k))
                warte("Auswahl $k") { if (karte.orte.size == n) true else null }
            }
            // Antippen schließt das Fenster und zeigt den Aufschlag
            val ecke = IntArray(2)
            runOnMainSync { karte.getLocationOnScreen(ecke) }
            val fertig = AtomicBoolean(false)
            val fruehestes = AtomicInteger(s.gezeigt)
            val mitlesen = Thread { while (!fertig.get()) { fruehestes.accumulateAndGet(s.gezeigt, ::minOf); Thread.sleep(2) } }.apply { start() }
            try {
                tippe(karte.ort(o).let { floatArrayOf(ecke[0] + it[0], ecke[1] + it[1]) })
                warte("Aufschlag von vorn") { if (!d.isShowing && fruehestes.get() == 0) true else null }
            } finally {
                fertig.set(true)
                mitlesen.join()
            }
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    /** Ein erfundener Ballwechsel, denn im Testvideo gibt es nur einen Aufschlag: Farben auf der Karte, Filter und Statistik. */
    private fun schlagarten() {
        val v = ergebnis ?: error("keine Auswertung")
        val uri = Uri.parse("test://ballwechsel")
        val marken = ArrayList<Marke>()
        fun schlag(t: Double, s: Seite, x: Double, rechts: Boolean?, zusatz: String = "", aufschlag: Boolean = false, volley: Boolean = false) {
            marken += Marke(false, t, x, if (s == Seite.VORN) -12.3 else 12.3, 1.0, "87 km/h", zusatz, "", 0.0, s, aufschlag, 87.0, false, rechts, volley)
        }
        fun aufsprung(t: Double, x: Double, y: Double, urteil: String = "IN") { marken += Marke(true, t, x, y, 0.0, urteil, "", urteil, 1.0, if (y > 0) Seite.HINTEN else Seite.VORN) }
        schlag(1.0, Seite.HINTEN, 1.0, null, "Aufschlag", aufschlag = true); aufsprung(1.6, 2.0, -5.0)
        schlag(2.2, Seite.VORN, 2.5, true, "Topspin"); aufsprung(3.2, -2.0, 8.5)
        schlag(4.0, Seite.HINTEN, -2.5, true); aufsprung(5.0, -3.0, -9.0)
        schlag(5.8, Seite.VORN, -3.5, false); aufsprung(6.8, 3.0, 9.5)
        schlag(7.5, Seite.HINTEN, 3.0, false); aufsprung(8.4, 0.5, -7.5)
        schlag(9.0, Seite.VORN, 0.0, null); aufsprung(10.0, 1.0, 10.5)
        schlag(10.8, Seite.HINTEN, 0.5, true, "Volley", volley = true); aufsprung(11.8, 3.8, -12.6, "OUT")
        val punkt = Punktvorschlag(listOf(1.0), Seite.HINTEN, Haelfte.EINSTAND, Punktende(0.97, 10.8, "Fehler hinten: aus", 7))
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        try {
            Ergebnis(uri, "Ballwechsel", v.breite, v.hoehe, v.fps, v.zeitenUs, v.u, v.v, v.kamera, v.linse, marken, "Test\n\n", punkte = listOf(punkt)).speichere(ctx)
            val e = Ergebnis.lade(ctx, uri)!!
            check(e.marken.map { it.rechts to it.volley } == marken.map { it.rechts to it.volley }) { "Schlagart nicht gespeichert: ${e.marken.map { it.rechts to it.volley }}" }
            val w = Wertung(ctx, e)
            w.nenne(Spielerpaar("Anna", "Ben", linksB = true)) // Ben, der Linkshänder, steht hinten
            check(w.linkshaender == listOf(false, false)) { "Linkshänder, bevor klar ist, wer wer ist" }
            w.ordneZu(0, true)
            val anzeige = Anzeige(e, w.punktbild(), spur = false)
            val bild = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
            /** Farbe der Karte an dieser Stelle des Platzes [m]. */
            fun karte(t: Double, x: Double, y: Double): Int {
                bild.eraseColor(Color.rgb(60, 90, 130))
                anzeige.zeichne(Canvas(bild), bild.width, bild.height, (t * e.fps).roundToInt())
                val p = 7.2; val m = 32 * p / 31
                return bild.getPixel((11 * p + x * m).roundToInt(), (27 * p - y * m).roundToInt())
            }
            // Die Kantenglättung rundet um 1; die Farben selbst liegen weit auseinander
            fun gleich(a: Int, b: Int) = listOf(16, 8, 0).all { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) <= 3 }
            val vorhand = farbeFuer(Schlagart.VORHAND); val rueckhand = farbeFuer(Schlagart.RUECKHAND)
            for ((was, ist, soll) in listOf(
                Triple("Aufschlag", karte(1.7, 2.0, -5.0), Color.WHITE),
                Triple("Vorhand vorn", karte(3.3, -2.0, 8.5), vorhand),
                Triple("Rückhand des Linkshänders", karte(5.1, -3.0, -9.0), rueckhand),
                Triple("Rückhand vorn", karte(6.9, 3.0, 9.5), rueckhand),
                Triple("Vorhand des Linkshänders", karte(8.5, 0.5, -7.5), vorhand),
                Triple("nicht erkannt", karte(10.1, 1.0, 10.5), farbeFuer(null as Schlagart?)),
            )) check(gleich(ist, soll)) { "$was auf der Karte: %08x statt %08x".format(ist, soll) }
            // Im Feld gefüllt, im Aus ein Ring; einen halben Meter neben der Mitte, denn dort endet die Fluglinie
            check(gleich(karte(5.1, -2.5, -9.0), rueckhand) && !gleich(karte(11.9, 4.3, -12.6), rueckhand)) { "Im Feld und im Aus sehen gleich aus" }
            karte(5.1, 0.0, 0.0)
            foto("karte_farben", bild)

            lateinit var d: android.app.Dialog
            runOnMainSync { d = Statistikfenster.zeige(a, w) { } }
            warte("Statistik") { if (d.isShowing && d.window!!.decorView.hasWindowFocus()) true else null }
            val ansichten = alle(d.window!!.decorView).toList()
            fun waehle(k: String) = tippe(mitte(a, warte("Knopf $k") { ansichten.firstOrNull { it is Button && it.text == k && it.isShown && it.width > 0 } }, k))
            for (z in listOf("Vorhand: Anna 50 %, Ben 33 %", "Rückhand: Anna 50 %, Ben 67 %", "Volleys: Anna 0, Ben 1", "Punkte mit Volley gewonnen: Anna –, Ben 0 %")) {
                check(ansichten.any { it.contentDescription == z }) { "Zeile fehlt: $z; da sind ${ansichten.mapNotNull { it.contentDescription }}" }
            }
            val karte = ansichten.filterIsInstance<Schlagkarte>().single()
            waehle("Platzierung")
            for ((wer, alle, vh) in listOf(Triple("Ben", 3, 1), Triple("Anna", 3, 1))) {
                waehle(wer)
                for ((k, n) in listOf("Vorhand" to vh, "Rückhand" to if (wer == "Ben") 2 else 1, "Volley" to if (wer == "Ben") 1 else 0, "Alle" to alle)) {
                    waehle(k)
                    warte("$wer $k") { if (karte.isShown && karte.orte.size == n) true else null }
                }
                Thread.sleep(300)
                foto("platzierung_${wer.lowercase()}")
            }
            waehle("Position")
            waehle("Rückhand")
            warte("Position der Rückhand") { karte.orte.singleOrNull()?.takeIf { it.x == -3.5 && it.art == Schlagart.RUECKHAND } }
            Thread.sleep(300)
            foto("position_rueckhand")
            runOnMainSync { d.dismiss() }
        } finally {
            runOnMainSync { a.finish() }
            for (o in listOf("auswertungen", "wertungen")) File(ctx.filesDir, "$o/${Ergebnis.kennung(uri)}.json").delete()
        }
    }

    /** Gezeichnete Figuren, die nach rechts und links ausholen, durch das echte Gelenknetz und die Regel; dann noch einmal aus einem Video gelesen. */
    private fun haltung() {
        fun figur(h: Double, hand: Double): Pair<YuvBild, Kasten> { val b = Szene(W, H).platz(Linse(0.0, 0.0, W, H)); return b to Figur.zeichne(b, W / 2.0, 60 + h, h, hand) }
        Gelenknetz(ctx).use { netz ->
            for (h in listOf(90.0, 260.0, 600.0)) for (hand in listOf(-0.4, 0.4)) {
                val (b, k) = figur(h, hand)
                val q = Koerper.drehung(netz.punkte(b, k) ?: error("Figur mit $h Pixeln nicht erkannt"))
                // Dreimal dasselbe Bild ohne Kasten: Gesucht wird neben dem Ball, der etwas daneben ist
                val blick = Blick(1.0, Seite.VORN, List(3) { it to null }, Kasten(W / 2.0 + 0.3 * h, 60 - 0.05 * h, 0.0, 1.1 * h))
                for (i in 0..2) blick.sieh(i) { netz.punkte(b, it) }
                val gesucht = blick.haltung()?.drehung ?: error("Suche unvollständig")
                melde("  %.0f Pixel hoch, Hände bei %+.1f: Drehung %+.2f, neben dem Ball gesucht %+.2f".format(h, hand, -q, gesucht))
                // Am PC gerechnet: -0,33 bis -0,29 und +0,11 bis +0,20, gesucht -0,31 bis -0,24 und +0,17 bis +0,24
                check(if (hand < 0) -q in -0.38..-0.24 && gesucht in -0.36..-0.18 else -q in 0.06..0.25 && gesucht in 0.11..0.30) { "Drehung falsch: ${-q}, gesucht $gesucht" }
            }
            check(netz.punkte(Szene(W, H).platz(Linse(0.0, 0.0, W, H)), Kasten(500.0, 100.0, 100.0, 260.0)) == null) { "Mensch auf leerem Platz" }
            melde("  Ausschnitt %.1f ms, Netz %.1f ms je Bild".format(netz.ausschnittNs / 1e6 / netz.laeufe, netz.netzNs / 1e6 / netz.laeufe))
        }
        // Der Personenfinder sieht die Figur irgendwo im Streifen und sonst niemanden
        Personenfinder(ctx).use { finder ->
            val streifen = Streifen(0.1 * W, 0.9 * W, 200.0, 90.0)
            val b = Szene(W, H).platz(Linse(0.0, 0.0, W, H)); Figur.zeichne(b, 0.7 * W, 245.0, 90.0, -0.4)
            val l = finder.leute(b, streifen)
            melde("  Personenfinder: " + l.joinToString { "%.2f bei (%.0f, %.0f), %.0f hoch".format(it.sicher, it.x, it.y, it.h) } + "; Ausschnitt %.1f ms, Netz %.1f ms je Kachel".format(finder.ausschnittNs / 1e6 / finder.laeufe, finder.netzNs / 1e6 / finder.laeufe))
            check(l.singleOrNull()?.let { it.sicher > 0.5 && abs(it.x - 0.7 * W) < 25 && abs(it.y - 200) < 10 && it.h in 75.0..105.0 } == true) { "Figur nicht gefunden: ${l.size}" }
            check(finder.leute(Szene(W, H).platz(Linse(0.0, 0.0, W, H)), streifen).isEmpty()) { "Mensch auf leerem Platz gefunden" }
        }

        // Ein Video, in dem die Figur erst nach links, dann nach rechts ausholt: Aus einem falschen Bild gelesen käme das Gegenteil heraus
        val datei = File(ctx.cacheDir, "figuren.mp4")
        try {
            val figuren = listOf(-0.4, 0.4).map { figur(260.0, it) }
            val bitmaps = figuren.map { (b, _) -> Bitmap.createBitmap(IntArray(W * H) { b.rgb(it % W, it / W) or (255 shl 24) }, W, H, Bitmap.Config.ARGB_8888) }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, 30); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val flaeche = codec.createInputSurface()
            codec.start()
            val mux = MediaMuxer(datei.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val info = MediaCodec.BufferInfo(); var spur = -1; var n = 0; var ende = false
            val bilder = 80
            while (!ende) {
                if (n < bilder) { // die Zeit im Video ist die Uhrzeit
                    flaeche.lockHardwareCanvas().also { it.drawBitmap(bitmaps[if (n < bilder / 2) 0 else 1], 0f, 0f, null); flaeche.unlockCanvasAndPost(it) }
                    Thread.sleep(30)
                    if (++n == bilder) codec.signalEndOfInputStream()
                }
                while (true) {
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { spur = mux.addTrack(codec.outputFormat); mux.start(); continue }
                    if (o < 0) break
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) mux.writeSampleData(spur, codec.getOutputBuffer(o)!!, info)
                    ende = ende || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(o, false)
                }
            }
            codec.stop(); codec.release(); flaeche.release(); mux.stop(); mux.release()

            val uri = Uri.fromFile(datei)
            val zeiten = Dekoder(ctx, uri, null).use { it.zeiten() }
            check(zeiten.size > bilder / 2) { "${zeiten.size} Bilder im Video" }
            // Mitten in jeder Hälfte; einzelne Bilder kann der Encoder auslassen
            fun um(anteil: Double) = (zeiten.size * anteil).toInt().let { i -> listOf(i - 3, i, i + 3) }
            val k = figuren[0].second
            val s = Haltungssuche(ctx, uri, zeiten, AtomicBoolean(false)) { }
            val aus = s.sieh(listOf(
                Blick(2.0, Seite.VORN, um(0.8).map { it to k }), Blick(0.5, Seite.VORN, um(0.2).map { it to k }), Blick(2.1, Seite.HINTEN, um(0.75).map { it to null }, k),
                Blick(9.0, Seite.VORN, List(3) { zeiten.size + it to k }), // nach dem Ende des Videos: nicht angesehen, nicht etwa niemand erkannt
            ))
            melde("  " + s.bericht)
            melde("  Drehung im Video: " + aus.joinToString { "%+.2f".format(it.drehung) })
            check(aus.map { it.t } == listOf(2.0, 0.5, 2.1) && "3 Schläge angesehen" in s.bericht) { "Haltungssuche: ${aus.map { it.t }}, ${s.bericht}" }
            check(aus[0].drehung!! in 0.06..0.30 && aus[1].drehung!! in -0.40..-0.20 && aus[2].drehung!! in -0.30..-0.06) { "Drehung im Video falsch: ${aus.map { it.drehung }}" }
            // Weder Kasten noch Ball: Erst der Personenfinder verrät, wo die Figur steht
            val breit = Haltungssuche(ctx, uri, zeiten, AtomicBoolean(false)) { }
            val g = breit.sieh(listOf(Blick(2.2, Seite.HINTEN, um(0.75).map { it to null }, null, Streifen(W / 2.0 - 500, W / 2.0 + 500, 190.0, 260.0)))).single()
            melde("  " + breit.bericht)
            check(g.ueberall && g.drehung!! in -0.30..-0.06 && "1 Schläge erst so gefunden" in breit.bericht) { "Breite Suche: ${g.drehung}, ${breit.bericht}" }
            check(Schlagart.aus(true, aus[0], false) == Schlagart.VORHAND && Schlagart.aus(true, aus[1], false) == Schlagart.RUECKHAND) { "Schlagart im Video falsch" }
        } finally {
            datei.delete()
        }

        // Im Testvideo stehen keine deutlichen Menschen: Es geht um den Weg vom Schlag zum Bild. Der Bericht sagt, was angesehen wurde
        val v = ergebnis ?: error("keine Auswertung")
        val k = Kasten(500.0, 100.0, 100.0, 260.0)
        val s = Haltungssuche(ctx, video, v.zeitenUs, AtomicBoolean(false)) { }
        val aus = s.sieh(listOf(Blick(1.0, Seite.VORN, (24..28).map { it to k }), Blick(0.5, Seite.HINTEN, (9..13).map { it to k }), Blick(0.6, Seite.VORN, (12..16).map { it to k })))
        melde("  " + s.bericht)
        check(aus.map { it.t to it.seite } == listOf(1.0 to Seite.VORN, 0.5 to Seite.HINTEN, 0.6 to Seite.VORN) && "3 Schläge angesehen" in s.bericht && "; 15 Bilder" in s.bericht) { "Haltungssuche: ${aus.map { it.t }}, ${s.bericht}" }
        // Ist das Video weg, ist nichts angesehen, und es wird später wieder versucht
        val weg = Haltungssuche(ctx, Uri.parse("content://weg/1"), v.zeitenUs, AtomicBoolean(false)) { }
        check(weg.sieh(listOf(Blick(1.0, Seite.VORN, listOf(24 to k, 25 to k)))).isEmpty() && "nicht angesehen" in weg.bericht) { "Ohne Video: ${weg.bericht}" }

        // Gespeichert und wieder gelesen; auf der Karte die Farbe der Vorhand, in der Tafel mit Fragezeichen dahinter, wenn es unsicher ist
        val uri = Uri.parse("test://haltung")
        fun bild(rechts: Boolean?, q: Haltung?): Bitmap {
            val marken = listOf(
                Marke(false, 1.0, 1.0, 12.3, 2.7, "150 km/h", "Aufschlag", "", 0.0, Seite.HINTEN, true, 150.0),
                Marke(false, 2.2, 2.5, -12.3, 1.0, "87 km/h", "Topspin", "", 0.0, Seite.VORN, false, 87.0, false, rechts, haltung = q),
                Marke(true, 3.2, -2.0, 8.5, 0.0, "IN", "", "IN", 1.0, Seite.HINTEN),
            )
            val punkt = Punktvorschlag(listOf(1.0), Seite.HINTEN, Haelfte.EINSTAND, Punktende(0.97, 2.2, "Fehler hinten: aus", 2))
            Ergebnis(uri, "Haltung", v.breite, v.hoehe, v.fps, v.zeitenUs, v.u, v.v, v.kamera, v.linse, marken, "Test\n\n", punkte = listOf(punkt)).speichere(ctx)
            val e = Ergebnis.lade(ctx, uri)!!
            fun inhalt(l: List<Marke>) = l.map { it.rechts to it.haltung?.run { listOf(t, seite, drehung, haende?.rechts, haende?.links) } }
            check(inhalt(e.marken) == inhalt(marken)) { "Haltung nicht gespeichert: ${inhalt(e.marken)} statt ${inhalt(marken)}" }
            return Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).also { b ->
                b.eraseColor(Color.rgb(60, 90, 130))
                Anzeige(e, Wertung(ctx, e).punktbild(), spur = false).zeichne(Canvas(b), b.width, b.height, (3.3 * e.fps).roundToInt())
            }
        }
        fun schultern(d: Double) = Haltung(2.2, Seite.VORN, d)
        fun haende(r: Double, l: Double) = Haltung(2.2, Seite.VORN, null, Haende(r, l)) // so stand es bis 0.31 in der Auswertung
        try {
            val sicher = listOf(bild(true, schultern(0.3)), bild(false, schultern(0.3)), bild(true, null)) // zuletzt eine alte Auswertung
            val unsicher = listOf(bild(true, schultern(0.1)), bild(true, schultern(Double.NaN)), bild(null, haende(0.21, Double.NaN)))
            val offen = listOf(bild(null, schultern(0.1)), bild(false, schultern(0.1)), bild(null, schultern(Double.NaN)), bild(null, haende(0.04, 0.0)))
            foto("haltung", unsicher[0])
            val p = 7.2; val m = 32 * p / 31
            fun karte(l: List<Bitmap>) = l.map { it.getPixel((11 * p - 2.0 * m).roundToInt(), (27 * p - 8.5 * m).roundToInt()) }.toSet()
            check(karte(sicher).size == 1 && karte(sicher) == karte(unsicher) && karte(offen).size == 1 && karte(offen) != karte(sicher)) { "Farben auf der Karte: ${listOf(sicher, unsicher, offen).map { l -> karte(l).map { "%08x".format(it) } }}" }
            for ((name, l) in listOf("sicher" to sicher, "unsicher" to unsicher, "offen" to offen)) check(l.all { it.sameAs(l[0]) }) { "Nicht alle sehen aus wie $name" }
            check(!sicher[0].sameAs(unsicher[0])) { "Unsichere Schlagart sieht aus wie eine sichere" }
        } finally {
            for (o in listOf("auswertungen", "wertungen")) File(ctx.filesDir, "$o/${Ergebnis.kennung(uri)}.json").delete()
        }
    }

    /** 6:4 und 3:6 aus lauter Spielen zu 15, jeder dritte Ballwechsel ist lang; jeder Punkt hat einen Fehlaufschlag, wenn seine Nummer durch 4 teilbar ist. */
    private fun ganzesMatch() {
        val v = ergebnis ?: error("keine Auswertung")
        val uri = Uri.parse("test://match")
        val fps = 30.0; val bilder = (74 * 60 * fps).toInt()
        val punkte = ArrayList<Punktvorschlag>(); val marken = ArrayList<Marke>()
        var vorn = 0; var auf = 1; var spiele = 0
        val winner = IntArray(2); val fehler = IntArray(2); var offen = 0
        fun spiel(sieger: Int) {
            for (k in 0..4) {
                val n = punkte.size; val t = 10.0 + 46 * n
                val gewinner = if (k == 2) 1 - sieger else sieger
                val seite = if (auf == vorn) Seite.VORN else Seite.HINTEN
                val zeiten = if (n % 4 == 0) listOf(t, t + 8) else listOf(t)
                val laenge = if (n % 3 == 0) 6 + n % 7 else 3
                var s = seite
                for (i in 0 until laenge) {
                    // Die Aufschläge werden von Punkt zu Punkt schneller
                    val y = if (s == Seite.VORN) -1 else 1; val kmh = if (i == 0) 100.0 + n else 90.0
                    marken += Marke(false, zeiten.last() + 1.3 * i, 1.0, 12.0 * y, 1.0, "$kmh km/h", "", "", 0.0, s, i == 0, kmh, false, i % 2 == 0)
                    marken += Marke(true, zeiten.last() + 1.3 * i + 0.6, 1.0, -5.0 * y, 0.0, "IN", "", "IN", 1.0)
                    s = s.andere
                }
                if (zeiten.size > 1) marken.add(marken.size - 2 * laenge, Marke(false, t, 1.0, if (seite == Seite.VORN) -12.0 else 12.0, 2.7, "120 km/h", "Aufschlag", "", 0.0, seite, true, 120.0))
                punkte += Punktvorschlag(zeiten, seite, if (k % 2 == 0) Haelfte.EINSTAND else Haelfte.VORTEIL, 
                    // Jeder fünfte Punkt sieht nach einem Winner aus; von vorn traut die App dem nicht und fragt nach
                    Ausgang(zeiten.last() + 1.3 * (laenge - 1), "Test", laenge, if (n % 5 == 3) 0.8 else 0.1).let { Punktende(if (gewinner == vorn) 0.97 else 0.03, it, it) })
                if (n % 5 == 3) { if (gewinner == vorn) offen++ else winner[gewinner]++ } else fehler[1 - gewinner]++
            }
            auf = 1 - auf
            if (++spiele % 2 == 1) vorn = 1 - vorn
        }
        for ((a, b) in listOf(6 to 4, 3 to 6)) { spiele = 0; repeat(minOf(a, b)) { spiel(0); spiel(1) }; repeat(kotlin.math.abs(a - b)) { spiel(if (a > b) 0 else 1) } }
        val zufall = java.util.Random(1)
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        try {
            var t0 = SystemClock.elapsedRealtime()
            fun ms() = (SystemClock.elapsedRealtime() - t0).also { t0 = SystemClock.elapsedRealtime() }
            Ergebnis(uri, "Ganzes Match", v.breite, v.hoehe, fps, LongArray(bilder) { (it * 1e6 / fps).toLong() }, DoubleArray(bilder) { 1900 * zufall.nextDouble() }, DoubleArray(bilder) { 1000 * zufall.nextDouble() },
                v.kamera, v.linse, marken, "Test\n\n", lagen = List(bilder) { DoubleArray(3) { 1e-3 * zufall.nextDouble() } }, punkte = punkte).speichere(ctx)
            val gespeichert = ms()
            val e = Ergebnis.lade(ctx, uri)!!
            melde("  $bilder Bilder, ${punkte.size} Punkte: gespeichert in $gespeichert ms, geladen in ${ms()} ms")
            val w = Wertung(ctx, e)
            check(w.tafel().last().zeilen.map { it.saetze } == listOf(listOf(6, 3), listOf(4, 6))) { "Sätze: ${w.tafel().last().zeilen.map { it.saetze }}" }
            w.nenne(Spielerpaar("Anna", "Ben"))
            w.ordneZu(0, true)

            fun fenster(d: android.app.Dialog, was: String): Pair<List<View>, (String, Int) -> Unit> {
                warte(was) { if (d.isShowing && d.window!!.decorView.hasWindowFocus()) true else null }
                val ansichten = alle(d.window!!.decorView).toList()
                return ansichten to { k, n ->
                    val knopf = warte("Knopf $k") { ansichten.filter { it is Button && it.text.startsWith(k) && it.isShown && it.width > 0 }.getOrNull(n) }
                    rolleZu(knopf)
                    tippe(mitte(a, knopf, k))
                }
            }
            lateinit var d: android.app.Dialog
            runOnMainSync { d = Statistikfenster.zeige(a, w) { } }
            val (_, waehle) = fenster(d, "Statistik")
            for ((satz, zeile) in listOf("Satz 1" to "Anna 56 %, Ben 44 %", "Ganzes Match" to "Anna 48 %, Ben 52 %", "Satz 2" to "Anna 40 %, Ben 60 %")) {
                waehle(satz, 0)
                warte("$satz: $zeile") { alle(d.window!!.decorView).firstOrNull { it.contentDescription == "Punkte gewonnen: $zeile" } }
            }
            waehle("Ganzes Match", 0)
            for ((zeile, zahl) in listOf("Winner (ohne Asse)" to winner, "Fehler (ohne Doppelfehler)" to fehler)) {
                warte("$zeile ${zahl.toList()}") { alle(d.window!!.decorView).firstOrNull { it.contentDescription == "$zeile: Anna ${zahl[0]}, Ben ${zahl[1]}" } }
            }
            melde("  Winner ${winner.toList()}, Fehler ${fehler.toList()}, offen $offen")
            check(winner.sum() > 5 && offen > 5) { "Der Test prüft zu wenig" }
            Thread.sleep(300)
            foto("statistik_satz")

            // Als langes Bild im Hochformat in die Galerie: erst ein Satz über die Knöpfe, dann das ganze Match zum Ansehen
            waehle("Satz 1", 0); waehle("Teilen", 0)
            klicke("Als Bild")
            warte("Bild gespeichert", 60_000) { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Das Bild liegt in der Galerie")?.firstOrNull() }
            Thread.sleep(300)
            foto("statistik_gespeichert")
            val bilder = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val png = ctx.contentResolver.query(bilder, arrayOf(MediaStore.Images.Media._ID), "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?", arrayOf("Statistik Ganzes Match Satz 1%"), null)!!.use {
                check(it.count == 1 && it.moveToFirst()) { "${it.count} Bilder in der Galerie" }
                ContentUris.withAppendedId(bilder, it.getLong(0))
            }
            try {
                val b = ctx.contentResolver.openInputStream(png)!!.use(BitmapFactory::decodeStream)
                check(b.width == Statistikbild.BREITE && b.height > 3 * b.width) { "Bild mit ${b.width} × ${b.height} Pixeln" }
            } finally { ctx.contentResolver.delete(png, null, null) }
            klicke("OK")
            warte("Meldung zu") { if (d.window!!.decorView.hasWindowFocus()) true else null }
            lateinit var ganz: Bitmap
            ms()
            runOnMainSync { ganz = Statistikbild.zeichne(a, w, null) }
            melde("  Bild vom ganzen Match: ${ganz.width} × ${ganz.height} Pixel in ${ms()} ms")
            for ((i, y) in (0 until ganz.height step 1800).withIndex()) foto("statistik_bild$i", Bitmap.createBitmap(ganz, 0, y, ganz.width, minOf(1800, ganz.height - y)))
            runOnMainSync { d.dismiss() }

            // Die Punkteliste mit Filter; ein Match-Tiebreak auf der Anzeigetafel
            fun bild(b: Int, h: Int, zeichne: (Canvas) -> Unit) = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888).also { zeichne(Canvas(it)) }
            val dp = ctx.resources.displayMetrics.density
            runOnMainSync {
                val l = Punkteliste(a, w, { }, { 0.0 }, { }, { }) { }
                for ((name, f) in listOf("liste_ganz" to null, "liste_breakball" to Punktfilter(lagen = setOf(Lage.BREAKBALL)))) {
                    l.filtere(f)
                    l.measure(View.MeasureSpec.makeMeasureSpec((256 * dp).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((700 * dp).toInt(), View.MeasureSpec.EXACTLY))
                    l.layout(0, 0, l.measuredWidth, l.measuredHeight)
                    foto(name, bild(l.width, l.height) { l.draw(it) })
                }
                check(l.passend == w.finde(Punktfilter(lagen = setOf(Lage.BREAKBALL))) && l.passend.size > 3) { "Breakbälle in der Liste: ${l.passend}" }
                foto("tafel_match_tiebreak", bild(700, 160) { c ->
                    c.drawColor(Color.rgb(90, 110, 90))
                    Anzeigetafel().zeichne(c, 20f, 20f, 60f, listOf(Tafelzeile("Anna", listOf(6, 3, 10), 0, "0", true), Tafelzeile("Ben", listOf(4, 6, 12), 0, "0", false)))
                })
            }

            var wahl: Exportfenster.Wahl? = null
            val anzeige = Anzeige(e, w.punktbild())
            // Mit kurzem Ende passen in 90 s alle sechs Szenen, und jede lässt sich ausprobieren
            ctx.getSharedPreferences("export", Context.MODE_PRIVATE).edit().putFloat("weiter", 2f).commit()
            runOnMainSync { d = Exportfenster.zeige(a, e, w, anzeige, -1) { wahl = it } }
            val (alles, druecke) = fenster(d, "Exportfenster")
            fun steht(text: String) = warte(text) { alles.filterIsInstance<TextView>().firstOrNull { it.isShown && it.text.startsWith(text) } }
            // Kurzvideo: Vorschlag, eine Szene heraus, eine tauschen, kürzer
            fun tippeAuf(name: String) = tippe(mitte(a, warte(name) { alles.firstOrNull { it.contentDescription?.toString() == name && it.isShown && it.width > 0 } }.also(::rolleZu), name))
            val kurz = Kurzvideo(w.zeilen, e.ball, e.dauer, w.linkshaender, e.fps, weiter = 2.0)
            val sicht = alles.filterIsInstance<Vorschau>().single()
            fun gezeigt(plan: Kurzplan) = warte("Vorschau mit ${plan.szenen.map { it.anlass to it.zeile + 1 }}") { if (sicht.folge?.teile == Schnittfolge.aus(plan.teile, e.fps, e.zeitenUs.size)?.teile) true else null }
            val vorschlag = kurz.plane(90.0, titel = TITEL, zeitlupe = true)
            check(vorschlag.szenen.map { it.anlass } == listOf(Anlass.LAENGSTER, Anlass.BREAK, Anlass.AUFSCHLAG, Anlass.ZWEITER, Anlass.VORHAND, Anlass.RUECKHAND) && vorschlag.dauer in 40.0..90.0) { "Vorschlag: ${vorschlag.szenen.map { it.anlass }}, ${vorschlag.dauer} s" }
            druecke("Kurzvideo", 0)
            steht("6 Szenen"); gezeigt(vorschlag)
            warte("härtester Aufschlag") { alles.filterIsInstance<TextView>().firstOrNull { it.isShown && "194 km/h" in it.text } }
            Thread.sleep(300)
            foto("export_kurz")
            alles.filterIsInstance<Button>().single { it.text.toString() == "Kurzvideo" }.let { check(it.lineCount == 1) { "„Kurzvideo“ bricht mitten im Wort um" } }
            tippeAuf("Zweitlängster Ballwechsel herausnehmen")
            // Was der Nutzer ändert, ändert nur das: Alle anderen Szenen bleiben, die Zeit oben zeigt die neue Länge
            var jetzt = vorschlag.auswahl
            fun aendere(was: Anlass, tu: (Szenenwahl) -> Szenenwahl) { jetzt = jetzt.map { if (it.szene.anlass == was) tu(it) else it } }
            /** Je Szene ist es ein Bild mehr als im Plan, je Zeitlupe höchstens drei; angezeigt sind ganze Sekunden. */
            fun dauert(plan: Kurzplan) = warte("Speichern (${Exportfenster.uhr(plan.dauer)})") {
                alles.filterIsInstance<Button>().firstOrNull { it.isShown && it.text.startsWith("Speichern (") && it.text.toString().trim(')').substringAfter("(").split(":").let { t -> 60 * t[0].toInt() + t[1].toInt() } - plan.dauer in -0.6..(plan.szenen.size + 3 * plan.zeitlupen.size) / e.fps + 0.6 }
            }
            fun zeit(titel: Boolean = true) = kurz.stelleZusammen(jetzt, if (titel) TITEL else 0.0).also { dauert(it) }
            aendere(Anlass.ZWEITER) { it.copy(dabei = false) }
            steht("5 Szenen"); gezeigt(zeit())
            tippeAuf("Härtester Aufschlag: nächste nehmen")
            warte("nächster Aufschlag") { alles.filterIsInstance<TextView>().firstOrNull { it.isShown && "193 km/h" in it.text } }
            steht("Harter Aufschlag") // Der härteste ist es dann nicht mehr
            aendere(Anlass.AUFSCHLAG) { w -> kurz.naechste(jetzt, Anlass.AUFSCHLAG)!!.let { w.copy(szene = it, langsam = it.lohnt) } }
            tippeAuf("Zweitlängster Ballwechsel dazunehmen")
            aendere(Anlass.ZWEITER) { it.copy(dabei = true) }
            steht("6 Szenen")
            val laenger = zeit()
            check(laenger.dauer > 90.5) { "Hier sollte das Video zu lang werden: ${laenger.dauer} s" }
            warte("Hinweis zur Länge") { alles.filterIsInstance<TextView>().firstOrNull { it.isShown && "Länger als 1:30 min" in it.text } }
            tippeAuf("Ganzes Kurzvideo abspielen")
            gezeigt(laenger)
            // Eine andere Länge ist ein neuer Vorschlag um das herum, was der Nutzer selbst entschieden hat
            fun vorschlagen(laenge: Double) = kurz.plane(laenge, jetzt.filter { it.szene.anlass == Anlass.AUFSCHLAG || it.szene.anlass == Anlass.ZWEITER }, titel = TITEL, zeitlupe = true).also { jetzt = it.auswahl }
            druecke("1:00 min", 0)
            gezeigt(vorschlagen(60.0)); zeit()
            Thread.sleep(300)
            foto("export_kurz_eine_minute")
            druecke("1:30 min", 0)
            gezeigt(vorschlagen(90.0)); zeit()
            for ((titel, lupe) in listOf(false to true, false to false, true to false, true to true)) {
                druecke(if (titel == lupe) "Danach Zeitlupe" else "Titel vor jeder Szene", 0)
                if (titel == lupe) jetzt = kurz.mitZeitlupe(jetzt, lupe)
                val plan = zeit(titel)
                check(plan.zeitlupen.isNotEmpty() == lupe) { "${plan.zeitlupen.size} Zeitlupen, gewählt: $lupe" }
                gezeigt(plan)
            }
            for ((name, spuren) in listOf("Immer" to (true to true), "Aus" to (false to false), "In der Zeitlupe" to (false to true))) {
                druecke(name, 0)
                // Das Fenster arbeitet mit einer Kopie von anzeige, damit der Player seine Einstellungen behält
                warte("Ballspur: $name") { if (sicht.anzeige.let { it.spur to it.lupenspur } == spuren) true else null }
            }
            Thread.sleep(300)
            foto("export_kurz_spur")

            // Match-Highlights: Satz für Satz, dazwischen und am Ende die Statistik
            druecke("Match-Highlights", 0)
            val match = kurz.planeMatch(zeiten = Tafelzeiten.VORGABE, zeitlupe = true)
            melde("  Match-Highlights: ${match.szenen.size} Szenen in ${match.teile.size} Teilen, %.0f s, Tafeln ${match.tafeln.map { it.satz to it.nach }}".format(match.dauer))
            check(match.tafeln.map { it.satz } == listOf(0, 1, null) && match.szenen.any { it.anlass == Anlass.BREAK } && match.szenen.count { it.anlass == Anlass.SATZGEWINN } == 2) { "Match-Highlights: ${match.szenen.map { it.anlass to it.zeile + 1 }}" }
            gezeigt(match)
            steht("${match.szenen.size} Szenen aus 2 Sätzen")
            dauert(match)
            /** Die Liste entsteht erst jetzt, deshalb jedes Mal neu suchen. */
            fun inListe(name: String) = tippe(mitte(a, warte(name) { alle(d.window!!.decorView).firstOrNull { (it.contentDescription?.toString() == name || (it as? Button)?.text?.toString() == name) && it.isShown && it.width > 0 } }.also(::rolleZu), name))
            Thread.sleep(300)
            foto("export_match")
            inListe("Statistik 1. Satz")
            warte("Statistik in der Vorschau") { sicht.tafel }
            Thread.sleep(300)
            foto("export_match_tafel")
            val weg = match.szenen.first()
            inListe("Punkt ${weg.zeile + 1} herausnehmen")
            gezeigt(kurz.planeMatch(mapOf(weg.zeile to false), Tafelzeiten.VORGABE, zeitlupe = true))
            check(sicht.tafel == null) { "Die Statistik liegt noch über dem Bild" }
            inListe("Punkt ${weg.zeile + 1} dazunehmen")
            gezeigt(match)
            inListe("Szene Punkt ${weg.zeile + 1}")
            warte("nur diese Szene") { if (sicht.folge?.teile == Schnittfolge.aus(listOf(weg.teil), e.fps, e.zeitenUs.size)?.teile) true else null }
            inListe("Alle Match-Highlights abspielen")
            gezeigt(match)
            druecke("Statistik nach jedem Satz", 0)
            dauert(kurz.planeMatch(zeiten = Tafelzeiten(TITEL), zeitlupe = true))
            druecke("Statistik nach jedem Satz", 0)
            // Der Titel verrät nicht, wie es ausgeht, die Liste schon; der Spielstand springt nie vor dem letzten Schlag um
            for (k in Titelkarte.zu(ctx, w, match, satzweise = true).flatten().filterIsInstance<Titelkarte>()) check(k.text.none { "Break" in it.split(' ') || "gewinn" in it || "wehrt" in it }) { "Der Titel verrät etwas: ${k.text}" }
            warte("Ausgang in der Liste") { alle(d.window!!.decorView).filterIsInstance<TextView>().firstOrNull { it.text.startsWith("Break · ") } }
            for (z in match.szenen.map { it.zeile }) {
                val davor = w.tafel()[2 * z].zeilen.map { it.punkte to it.spiele }
                val letzter = e.ball.last { !it.aufsprung && it.t < (w.zeilen.getOrNull(z + 1)?.punkt?.t ?: Double.MAX_VALUE) }.t
                check(sicht.anzeige.liste.tafel.last { it.ab <= letzter + 0.1 }.zeilen.map { it.punkte to it.spiele } == davor) { "Punkt ${z + 1}: Der neue Stand steht schon vor dem letzten Schlag da" }
            }
            druecke("1:30 min", 0)
            gezeigt(zeit()) // noch wie vorher zusammengestellt

            druecke("Punkt für Punkt", 0)
            druecke("Filter", 0)
            steht("95 von 95 Punkten")
            druecke("Breakball", 0)
            val breaks = w.finde(Punktfilter(lagen = setOf(Lage.BREAKBALL)))
            steht("${breaks.size} von 95 Punkten")
            foto("export_filter")
            druecke("Satzball", 0)
            steht("${w.finde(Punktfilter(lagen = setOf(Lage.BREAKBALL, Lage.SATZBALL))).size} von 95 Punkten")
            druecke("Breakball", 0); druecke("Satzball", 0); druecke("Satz 2", 0)
            steht("45 von 95 Punkten")
            // Der Rest des Fensters liegt weiter unten
            val rolle = alles.filterIsInstance<android.widget.ScrollView>().single()
            runOnMainSync { rolle.scrollTo(0, rolle.getChildAt(0).height) }
            Thread.sleep(300)
            foto("export_filter_unten")
            druecke("Mit Winner", 0)
            val mitWinner = w.finde(Punktfilter(satz = 1, abschluesse = setOf(Abschluss.WINNER)))
            check(mitWinner.isNotEmpty()) { "Kein Winner in Satz 2" }
            steht("${mitWinner.size} von 95 Punkten")
            druecke("Mit Winner", 0)
            fun tempo(text: String) = warte(text) { alles.filterIsInstance<TextView>().firstOrNull { it.isShown && it.text.endsWith(" Tempo: $text km/h.") } }
            druecke("Tempo Aufschlag", 0)
            steht("5 von 95 Punkten"); tempo("194, 193, 192, 191, 190")
            Thread.sleep(300) // sonst zeigt das Bild noch den Stand vor dem Tippen
            foto("export_tempo")
            druecke("Nur 1", 0)
            steht("1 von 95 Punkten"); tempo("194")
            druecke("Schlag für Schlag", 0) // dort gelten nur die eigenen Knöpfe dafür
            steht("45 von 95 Punkten")
            druecke("Aufschlag", 0); druecke("10 schnellste", 0)
            tempo("194, 193, 192, 191, 190 …")
            Thread.sleep(300) // sonst zeigt das Bild noch den Stand vor dem Tippen
            foto("export_tempo_schlaege")
            druecke("Punkt für Punkt", 0)
            steht("1 von 95 Punkten")
            druecke("Egal", 1)
            steht("45 von 95 Punkten")
            druecke("5 längste", 0)
            steht("5 von 95 Punkten")
            druecke("Speichern (", 0)
            warte("Wahl") { wahl }
            val lange = w.finde(Punktfilter(satz = 1, laengste = 5))
            check(wahl!!.zusatz == "Satz 2 5 längste" && wahl!!.teile!!.size >= 5 && lange.size == 5 && lange.all { w.zeilen[it].schlaege!! >= 10 }) { "${wahl!!.zusatz}: ${wahl!!.teile}, ${lange.map { w.zeilen[it].schlaege }}" }
        } finally {
            ctx.getSharedPreferences("export", Context.MODE_PRIVATE).edit().remove("weiter").commit()
            runOnMainSync { a.finish() }
            for (o in listOf("auswertungen", "wertungen")) File(ctx.filesDir, "$o/${Ergebnis.kennung(uri)}.json").delete()
        }
    }

    /** Zwei Schläge desselben Spielers auswählen und ansehen: Es dürfen nur diese Bilder kommen, alle und in der richtigen Reihenfolge. */
    private fun vorschau() {
        val v = ergebnis ?: error("keine Auswertung")
        fun schlag(t: Double, s: Seite, aufschlag: Boolean = false) = Marke(false, t, 0.0, if (s == Seite.VORN) -12.0 else 12.0, 1.0, "87 km/h", "", "", 0.0, s, aufschlag, 87.0)
        // Der Ball ist im Testvideo ab 0,1 s zu sehen; vorn wird bei 0,15 und 0,8 s geschlagen
        val marken = listOf(schlag(0.15, Seite.VORN, true), schlag(0.5, Seite.HINTEN), schlag(0.8, Seite.VORN), schlag(1.12, Seite.HINTEN))
        // Dasselbe Video unter anderem Namen, damit nicht gilt, was die anderen Prüfungen am ersten Punkt geändert haben
        val e = Ergebnis(video.buildUpon().fragment("vorschau").build(), "Vorschau", v.breite, v.hoehe, v.fps, v.zeitenUs, v.u, v.v, v.kamera, v.linse, marken, "Test\n\n",
            punkte = listOf(Punktvorschlag(listOf(0.15), Seite.VORN, Haelfte.EINSTAND, Punktende(0.97, 1.12, "Test", 4))))
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        try {
            warte("Fenster") { if (a.hasWindowFocus() && a.spieler != null) true else null }
            var wahl: Exportfenster.Wahl? = null
            lateinit var d: android.app.Dialog
            val w = Wertung(ctx, e)
            runOnMainSync { d = Exportfenster.zeige(a, e, w, Anzeige(e, w.punktbild()), 0) { wahl = it } }
            warte("Exportfenster") { if (d.isShowing && d.window!!.decorView.hasWindowFocus()) true else null }
            val alles = alle(d.window!!.decorView).toList()
            fun druecke(text: String, welcher: Int = 0) =
                tippe(mitte(a, warte("Knopf $text") { alles.filter { it is Button && it.isShown && it.width > 0 && (it.text.startsWith(text) || name(it) == text) }.getOrNull(welcher) }.also(::rolleZu), text))
            val sicht = alles.filterIsInstance<Vorschau>().single()
            val tv = alles.filterIsInstance<TextureView>().single()
            fun ruhe(i: Int) {
                warte("Bild $i in der Vorschau (jetzt ${sicht.bild})") { if (sicht.bild == i && sicht.spieler?.run { !spielt && gezeigt == i } == true) true else null }
                Thread.sleep(200)
                lateinit var b: Bitmap
                runOnMainSync { b = tv.getBitmap(W, H)!! }
                val p = szene.ballBei(i / FPS.toDouble())
                val g = gelb(b) ?: error("Bild $i: kein Ball in der Vorschau")
                check(hypot2(g[0] - p[0], g[1] - p[1]) < 8) { "Bild $i: Ball bei ${g.toList()} statt ${p.toList()}" } // kleines Bild, hochgerechnet
            }
            druecke("Schlag für Schlag"); druecke("Nur Punkt 1"); druecke("0", 0); druecke("0", 1)
            druecke(w.spieler(w.zeilen[0].werVorn))
            val soll = listOf(9..30, 48..67).map { Schnittfolge.bilder(it.first / 60.0..it.last / 60.0, e.fps, e.zeitenUs.size) }
            warte("zwei Ausschnitte") { if (sicht.folge?.teile == soll) true else null }
            ruhe(soll[0].first)
            foto("vorschau")

            /** Spielt ab und gibt zurück, welche Bilder dabei zu sehen waren. */
            fun spieleAb(): List<Int> {
                val gesehen = ArrayList<Int>()
                val s = sicht.spieler!!
                val vorher = s.gezeigt
                val ort = mitte(a, alles.filterIsInstance<Button>().single { name(it) == "Abspielen" }, "Abspielen")
                // Bis tippe() zurückkehrt, kann der erste Ausschnitt schon vorbei sein: deshalb ab dem Antippen mitlesen
                val fertig = AtomicBoolean(false)
                val los = AtomicBoolean(false)
                val mitlesen = Thread { while (!fertig.get()) { s.gezeigt.let { if (gesehen.lastOrNull() != it) gesehen += it; if (it != vorher) los.set(true) }; Thread.sleep(2) } }.apply { start() }
                try {
                    tippe(ort)
                    warte("Wiedergabe") { if (los.get()) true else null }
                    warte("Ende der Wiedergabe") { if (!s.spielt) true else null }
                } finally { fertig.set(true); mitlesen.join() }
                gesehen += s.gezeigt
                return gesehen.dropWhile { it == soll[1].last }.distinct() // dort stand es vom vorigen Mal
            }
            for (runde in 1..2) { // beim zweiten Mal vom Ende aus wieder von vorn
                val g = spieleAb()
                melde("  Vorschau $runde: Bilder $g")
                check(g.all { i -> soll.any { i in it } }) { "Bilder außerhalb der Auswahl: ${g.filter { i -> soll.none { i in it } }}" }
                check(g == g.sorted() && g.last() == soll[1].last && soll.all { t -> g.count { it in t } >= 2 }) { "Reihenfolge oder Ende falsch: $g" }
                ruhe(soll[1].last)
            }
            druecke("Voriger Ausschnitt"); ruhe(soll[0].first)
            druecke("Nächster Ausschnitt"); ruhe(soll[1].first)

            val klein = tv.width
            druecke("Groß")
            warte("große Vorschau") { if (tv.width > 1.5 * klein) true else null }
            ruhe(soll[1].first)
            foto("vorschau_gross")
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            warte("wieder klein") { if (tv.width == klein && d.isShowing) true else null }
            druecke("Voriger Ausschnitt"); ruhe(soll[0].first)
            druecke("Speichern (")
            val teile = warte("Wahl") { wahl }.teile!!
            check(teile.map { Schnittfolge.bilder(it, e.fps, e.zeitenUs.size) } == soll) { "Gespeichert würde $teile" }
            check(sicht.spieler == null) { "Die Vorschau hält den Decoder noch" }
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    /** Alle Tonstücke: Zeit und Inhalt. */
    private fun toene(uri: Uri): List<Pair<Long, Int>> {
        val x = MediaExtractor().apply { setDataSource(ctx, uri, null) }
        try {
            x.selectTrack((0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") } ?: error("Kein Ton in $uri"))
            val p = ByteBuffer.allocate(1 shl 16)
            return buildList {
                while (x.sampleTime >= 0) {
                    p.clear()
                    val n = x.readSampleData(p, 0)
                    add(x.sampleTime to p.array().copyOf(n).contentHashCode())
                    x.advance()
                }
            }
        } finally { x.release() }
    }

    /**
     * Das gespeicherte Video muss genau diese Bilder des Testvideos zeigen, lückenlos und mit dem Ton von derselben Stelle.
     * ball: auch den Ball suchen; das geht nur ohne eingeblendete Spur.
     */
    private fun pruefeVideo(uri: Uri, teile: List<IntRange>, ball: Boolean): Bitmap {
        val e = ergebnis!!
        val quelle = teile.flatten()
        val takt = 1e6 / e.fps
        // Zeit im Original minus Zeit im neuen Video, je Teil
        var laenge = 0L
        val versatz = teile.map { t -> (e.zeitenUs[t.first] - laenge).also { laenge += e.zeitenUs[t.last] - e.zeitenUs[t.first] + takt.toLong() } }
        val tonVersatz = if (quelle.size == e.zeitenUs.size) listOf(0L) else versatz // das ganze Video behält seine Zeiten
        val alt = toene(video)
        val neu = toene(uri)
        check(neu.zipWithNext().all { (x, y) -> y.first > x.first }) { "Tonzeiten steigen nicht" }
        check(neu.last().first > laenge - 100_000 - (if (teile.last().last > e.zeitenUs.size - 10) 400_000 else 0)) { "Ton endet nach ${neu.last().first} µs, Bild nach $laenge µs" }
        var falsch = 0
        for ((t, inhalt) in neu) if (tonVersatz.none { v -> alt.any { it.second == inhalt && kotlin.math.abs(it.first - v - t) < 1000 } }) falsch++
        check(falsch == 0) { "$falsch von ${neu.size} Tonstücken stehen an der falschen Stelle" }
        val gezeichnet = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        var gesehen = 0
        Dekoder(ctx, uri, null).use { d ->
            val z = d.zeiten()
            check(z.size == quelle.size) { "${z.size} Bilder statt ${quelle.size}" }
            var j = 0
            for ((nr, teil) in teile.withIndex()) for (i in teil) {
                check(kotlin.math.abs((z[j] - z[0]) - (e.zeitenUs[i] - versatz[nr])) < 100) { "Bild $j hat eine falsche Zeit" }
                j++
            }
            val b = YuvBild(W, H)
            val abstand = if (quelle.size > 60) 20 else 6
            for ((k, i) in quelle.withIndex()) {
                val o = d.naechstes()
                check(o >= 0) { "Bild $k fehlt" }
                if (k % abstand != 0) { d.zeige(o, false); continue }
                d.kopiere(o, b)
                val bild = bitmap(b)
                val p = szene.ballBei(i / FPS.toDouble())
                val um = Rect((p[0] - 25).toInt(), (p[1] - 25).toInt(), (p[0] + 25).toInt(), (p[1] + 25).toInt())
                // Die Karte oben links zeichnet selbst Gelbes
                if (ball && um.intersect(0, 0, W, H) && !(um.left < 0.25 * W && um.top < 0.45 * H)) {
                    val g = gelb(Bitmap.createBitmap(bild, um.left, um.top, um.width(), um.height()))
                    if (g != null) { gesehen++; check(hypot2(g[0] + um.left - p[0], g[1] + um.top - p[1]) < 4) { "Bild $i: Ball bei ${g[0] + um.left}, ${g[1] + um.top} statt ${p.toList()}" } }
                    else check(e.u[i].isNaN()) { "Bild $i: kein Ball zu sehen" }
                }
                // Die Karte muss da liegen, wo sie auch im Player liegt: oben links dunkel
                val hell = { x1: Int, y1: Int -> bild.getPixel(x1, y1).let { (Color.red(it) + Color.green(it) + Color.blue(it)) / 3 } }
                val vorher = szene.leer.rgb(24, 110).let { (Color.red(it) + Color.green(it) + Color.blue(it)) / 3 }
                check(hell(24, 110) < 0.6 * vorher + 20) { "Bild $i: keine Karte zu sehen (${hell(24, 110)} statt vorher $vorher)" }
                // und unten links die Anzeigetafel mit ihrem blauen Feld
                val blau = (H * 86 / 100 until H).any { y -> (0 until W / 3).any { x -> bild.getPixel(x, y).let { Color.blue(it) > 150 && Color.red(it) < 60 } } }
                check(blau) { "Bild $i: keine Anzeigetafel zu sehen" }
                if (k == quelle.size / abstand / 2 * abstand) android.graphics.Canvas(gezeichnet).drawBitmap(bild, 0f, 0f, null)
            }
            check(d.naechstes() < 0) { "Mehr Bilder als erwartet" }
        }
        if (ball) check(gesehen > 2) { "Ball nur in $gesehen Bildern verglichen" }
        return gezeichnet
    }

    private fun export() {
        val e = ergebnis ?: error("keine Auswertung")
        val t = System.nanoTime()
        val uri = Export(ctx, e, Anzeige(e, Wertung(ctx, e).punktbild(), spur = false), AtomicBoolean(false)) { }.schreibe()
        melde("  %d Bilder in %.1f s gespeichert".format(e.zeitenUs.size, (System.nanoTime() - t) / 1e9))
        foto("export", pruefeVideo(uri, listOf(e.zeitenUs.indices), ball = true))
        ctx.contentResolver.delete(uri, null, null)
        // Abbrechen darf keine halbe Datei hinterlassen
        val r = runCatching { Export(ctx, e, Anzeige(e), AtomicBoolean(true)) { }.schreibe() }
        check(r.isFailure) { "Abbruch wurde ignoriert" }
    }

    private fun schnitt() {
        val e = ergebnis ?: error("keine Auswertung")
        // Zwei Teile, deren erste Bilder keine Schlüsselbilder sind
        val teile = listOf(10..34, 50..(e.zeitenUs.size - 5))
        val zeiten = teile.map { it.first / e.fps..it.last / e.fps }
        val uri = Export(ctx, e, Anzeige(e, Wertung(ctx, e).punktbild(), spur = false), AtomicBoolean(false), zeiten, "Schnitt") { }.schreibe()
        try { pruefeVideo(uri, teile, ball = true) } finally { ctx.contentResolver.delete(uri, null, null) }

        // Über die Oberfläche: der Punkt als Clip, mit dem, was unter „Anzeige“ gewählt ist (player() hat einiges umgeschaltet)
        ctx.getSharedPreferences("platz", Context.MODE_PRIVATE).edit().putBoolean("zeige_karte", true).putBoolean("zeige_spur", true).putBoolean("zeige_linien", false).commit()
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        var clip: Uri? = null
        try {
            val l = warte("Punkteliste") { if (a.hasWindowFocus() && a.spieler != null) suche<Punkteliste>(a) { it.isShown } else null }
            // Nur das Highlight, Schlag für Schlag, nichts davor und danach: vom Aufschlag bis zum Aufsprung
            tippe(a, "Export")
            val d = warte("Exportfenster") { a.exportwahl?.takeIf { it.isShowing && it.window!!.decorView.hasWindowFocus() } }
            val knoepfe = alle(d.window!!.decorView).filterIsInstance<Button>().toList()
            fun druecke(text: String, welcher: Int = 0) = tippe(mitte(a, warte("Knopf $text") { knoepfe.filter { it.isShown && it.width > 0 && it.text.startsWith(text) }.getOrNull(welcher) }.also(::rolleZu), text))
            foto("export_auswahl")
            druecke("Schlag für Schlag"); druecke("Highlights 1"); druecke("0", 0); druecke("0", 1); druecke("Ballspur")
            Thread.sleep(300)
            foto("export_schlag")
            druecke("Speichern (")
            fun gespeichert(name: String): Uri {
                warte("$name gespeichert", 60_000) { uiAutomation.rootInActiveWindow?.findAccessibilityNodeInfosByText("Das Video liegt in der Galerie")?.firstOrNull() }
                val uri = ctx.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media._ID),
                    "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?", arrayOf("%_$name%"), null)!!.use {
                    check(it.count == 1 && it.moveToFirst()) { "${it.count} Videos „$name“ in der Galerie" }
                    ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, it.getLong(0))
                }
                klicke("OK")
                return uri
            }
            clip = gespeichert("Highlights Schläge")
            val schlag = Schnitt.schlaege(l.wertung.zeilen, e.ball, e.dauer, Schnittregel(0.0, 0.0), null, listOf(0)).single()
            check(schlag.start < e.marken.first { !it.aufsprung }.t + 0.01 && kotlin.math.abs(schlag.endInclusive - e.marken.first { it.aufsprung }.t) < 0.01) { "Schlag von ${schlag.start} bis ${schlag.endInclusive}" }
            fun bilder(t: ClosedFloatingPointRange<Double>) = (t.start * e.fps).roundToInt()..minOf(e.zeitenUs.size - 1, (t.endInclusive * e.fps).roundToInt())
            foto("schlag", pruefeVideo(clip!!, listOf(bilder(schlag)), ball = true))
            ctx.contentResolver.delete(clip!!, null, null)
            clip = null
            tippe(mitte(a, warte("Zeile 1") { suche<View>(a) { it.contentDescription == "Punkt 1" && it.width > 0 } }, "Zeile 1"))
            tippe(a, "Clip")
            clip = gespeichert("Punkt 1")
            // Der Clip nimmt die Sekunden davor und danach, die beim Export zuletzt galten
            foto("clip", pruefeVideo(clip!!, listOf(bilder(Schnitt.punkt(l.wertung.zeilen, 0, e.ball, e.dauer, Schnittregel(0.0, 0.0)))), ball = false))
        } finally {
            clip?.let { ctx.contentResolver.delete(it, null, null) }
            runOnMainSync { a.finish() }
        }
    }

    /** Das Testvideo n-mal hintereinander, mit Ton: Für Titel ist eine gute Sekunde zu kurz. */
    private fun hintereinander(n: Int): java.io.File {
        val e = ergebnis!!
        val aus = java.io.File(ctx.cacheDir, "hintereinander.mp4")
        val m = android.media.MediaMuxer(aus.path, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val x = MediaExtractor().apply { setDataSource(ctx, video, null) }
        try {
            val spuren = (0 until x.trackCount).filter { k -> x.getTrackFormat(k).getString(MediaFormat.KEY_MIME)!!.let { it.startsWith("video/") || it.startsWith("audio/") } }
            val ziel = spuren.associateWith { m.addTrack(x.getTrackFormat(it)) }
            spuren.forEach(x::selectTrack)
            m.start()
            val anfang = e.zeitenUs[0]; val laenge = e.zeitenUs.last() - anfang + (1e6 / e.fps).toLong()
            val p = ByteBuffer.allocateDirect(1 shl 22); val info = android.media.MediaCodec.BufferInfo()
            for (k in 0 until n) {
                x.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                while (x.sampleTime >= 0) {
                    p.clear()
                    val zahl = x.readSampleData(p, 0)
                    if (x.sampleTime in anfang until anfang + laenge) {
                        info.set(0, zahl, x.sampleTime - anfang + k * laenge, if (x.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        m.writeSampleData(ziel.getValue(x.sampleTrackIndex), p, info)
                    }
                    x.advance()
                }
            }
            m.stop()
        } finally { x.release(); m.release() }
        return aus
    }

    /**
     * Zwei Szenen mit je einem Titel davor, nach der zweiten ein Schlag in Zeitlupe und ganz am Ende eine Statistik: Bilder, Zeiten und Ton müssen lückenlos passen, der Titel muss
     * wirklich alles verdecken, und die Ballspur darf erst in der Zeitlupe zu sehen sein.
     */
    private fun titel() {
        val e = ergebnis ?: error("keine Auswertung")
        val karten = listOf(Titelkarte(ctx, "Anna – Ben", "Längster Ballwechsel", listOf("23 Schläge", "")), Titelkarte(ctx, "", "Härtester Aufschlag", listOf("194 km/h · Anna", "")))
        val tafel = Statistikkarte(ctx, "1. Satz", listOf("Anna", "Ben"), listOf(listOf(6, 4)), listOf(
            Statistikzeile("Asse", listOf(Statistikwert("3", "", 3.0, false), Statistikwert("1", "", 1.0, false))),
            Statistikzeile("Punkte gewonnen", listOf(Statistikwert("56 %", "28/50", 0.56, true), Statistikwert("44 %", "22/50", 0.44, true))),
        ), listOf(0, 1), 1.5) // länger nicht: Dahinter muss das Testvideo noch Ton haben, sonst bleibt es unter der Tafel still
        fun gemalt(k: Wischkarte, t: Double) = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.MAGENTA); k.zeichne(android.graphics.Canvas(it), W.toFloat(), H.toFloat(), t) }
        fun frei(t: Double): Double {
            val b = IntArray(W * H).also { gemalt(karten[0], t).getPixels(it, 0, W, 0, 0, W, H) }
            return b.count { it == Color.MAGENTA } / b.size.toDouble()
        }
        val ganz = TITEL
        val anteile = listOf(-Wischkarte.ZU, -Wischkarte.ZU / 2, 0.0, ganz / 2, ganz - 1e-3, ganz, ganz + Wischkarte.AUF / 2, ganz + Wischkarte.AUF).map(::frei)
        check(anteile[0] == 1.0 && anteile[1] in 0.1..0.9 && anteile.subList(2, 6).all { it == 0.0 } && anteile[6] in 0.1..0.9 && anteile[7] == 1.0) { "Frei bleiben: $anteile" }
        foto("titel_mehrere", gemalt(Titelkarte(ctx, "Anna – Ben", "Zweitlängster Ballwechsel", listOf("18 Schläge", "+ Härtester Aufschlag, 194 km/h · Anna  + Knapper Ball  + Schnellste Vorhand, 132 km/h · Ben")), ganz - 0.1))

        val datei = hintereinander(6)
        var uri: Uri? = null
        try {
            val quelle = Uri.fromFile(datei)
            val zeiten = Dekoder(ctx, quelle, null).use { it.zeiten() }
            val je = e.zeitenUs.size
            check(zeiten.size == 6 * je) { "${zeiten.size} Bilder statt 6 mal $je" }
            val u = DoubleArray(zeiten.size) { e.u[it % je] }; val v = DoubleArray(zeiten.size) { e.v[it % je] }
            val lang = Ergebnis(quelle, "Titel.mp4", e.breite, e.hoehe, e.fps, zeiten, u, v, e.kamera, e.linse, emptyList(), "")
            val anzeige = Anzeige(lang).apply { karte = false; spur = false; linien = false; inOut = false; stand = false }
            val teile = listOf(30..89, 200..259) // Vor dem ersten ist für den Ton zu wenig Platz: Dort bleibt es still
            val schlag = 3 * je + 12
            check(schlag + 25 < 259) { "Der Schlag bei Bild $schlag liegt nicht in der zweiten Szene" }
            val lupe = Zeitlupe((schlag - 5) / e.fps, schlag / e.fps, (schlag + 25) / e.fps)
            uri = Export(ctx, lang, anzeige, AtomicBoolean(false), teile.map { it.first / e.fps..it.last / e.fps }, "Titel", listOf(Einlage(lupe, schlag, 259)), karten.map { listOf(it) } + listOf(listOf(tafel))) { }.schreibe()
            val n = (ganz * e.fps).roundToInt()
            val langsam = (lupe.dauer(e.fps) * e.fps).roundToInt()
            val amEnde = (tafel.steht * e.fps).roundToInt()
            val takt = 1e6 / e.fps
            val beginn = listOf(0, n + 60) // Hier fängt der Titel an
            val ton = toene(uri); val alt = toene(quelle)
            val abstaende = ton.zipWithNext { x, y -> y.first - x.first }
            check(abstaende.min() > 0 && abstaende.max() < 60_000) { "Lücke im Ton: ${abstaende.min()} bis ${abstaende.max()} µs" }
            val still = ton.filter { it.first < n * takt - 5000 }
            check(still.size > 40 && still.map { it.second }.distinct().size == 1) { "${still.size} Tonstücke, ${still.map { it.second }.distinct().size} verschiedene unter dem ersten Titel" }
            for ((zeit, inhalt) in ton) {
                val soll = if (zeit < n * takt + 5000) continue else if (zeit < beginn[1] * takt - 5000) zeit - n * takt + zeiten[30] else if (zeit < beginn[1] * takt + 5000) continue else zeit - (beginn[1] + n) * takt + zeiten[200] // auch unter der Zeitlupe und der Statistik: Der Ton läuft normal weiter
                check(alt.any { it.second == inhalt && kotlin.math.abs(it.first - soll) < 1500 }) { "Ton bei $zeit µs stammt nicht von ${soll.toLong()} µs" }
            }
            Dekoder(ctx, uri, null).use { d ->
                val z = d.zeiten()
                val anzahl = 2 * (n + 60) + langsam + amEnde
                check(z.size == anzahl && z.indices.all { kotlin.math.abs(z[it] - z[0] - it * takt) < 1500 }) { "${z.size} Bilder statt $anzahl, letztes bei ${z.last()} µs" }
                val b = YuvBild(W, H); val leer = YuvBild(W, H)
                /** An wie vielen Orten des Balls kurz vor bild ist die gelbe Spur zu sehen? Weiter hinten wird sie blass. */
                fun spur(x: Bitmap, bild: Int): Double = (maxOf(schlag, bild - (0.15 * e.fps).roundToInt())..bild - 3).filter { !u[it].isNaN() }.map { i ->
                    val p = x.getPixel(u[i].roundToInt().coerceIn(0, W - 1), v[i].roundToInt().coerceIn(0, H - 1))
                    if (Color.red(p) > 170 && Color.green(p) > 140 && Color.blue(p) < 130) 1.0 else 0.0
                }.also { check(it.size > 4) { "Nur ${it.size} Ballorte in der Zeitlupe" } }.average()
                for (j in z.indices) {
                    val o = d.naechstes()
                    check(o >= 0) { "Bild $j fehlt" }
                    val k = if (j < beginn[1]) 0 else 1
                    val s = j - beginn[k] // seit Beginn dieses Titels
                    val name = when { s == n / 2 -> "ganz"; s == n + 8 -> "auf"; s == n + 30 -> "szene"; k == 0 && s == n + 52 -> "zu"; k == 1 && s == n + 60 + langsam - 15 -> "zeitlupe"; j == z.size - 5 -> "statistik"; else -> null }
                    if (name == null) { d.zeige(o, false); continue }
                    d.kopiere(o, b)
                    val bild = bitmap(b)
                    if (name != "szene") foto("titel_${name}_${k + 1}", bild)
                    if (name == "ganz") abweichung(bild, gemalt(karten[k], s / e.fps)).let { melde("  Titel ${k + 1} weicht im Mittel um %.1f vom Gemalten ab".format(it)); check(it < 8) { "Titel ${k + 1} weicht um $it ab" } }
                    if (name == "statistik") abweichung(bild, gemalt(tafel, tafel.steht - 5 / e.fps)).let { melde("  Die Statistik am Ende weicht im Mittel um %.1f vom Gemalten ab".format(it)); check(it < 8) { "Die Statistik weicht um $it ab" } }
                    if (name == "zeitlupe") {
                        val zuletzt = ((lupe.von + (s - n - 60) / e.fps * Zeitlupe.tempo(e.fps)) * e.fps).roundToInt()
                        val blau = bild.getPixel(W - 6, (0.04 * H).roundToInt())
                        melde("  Zeitlupe bei Bild $zuletzt: Spur an %.0f %% der Ballorte, Schild ${Integer.toHexString(blau)}".format(100 * spur(bild, zuletzt)))
                        check(spur(bild, zuletzt) > 0.8) { "In der Zeitlupe fehlt die Ballspur" }
                        check(Color.blue(blau) > 150 && Color.red(blau) < 70) { "Das Schild „Zeitlupe“ fehlt: ${Integer.toHexString(blau)}" }
                    }
                    if (name == "szene") {
                        szene.zeichne(leer, ((teile[k].first + 30) % e.zeitenUs.size) / FPS.toDouble())
                        abweichung(bild, bitmap(leer)).let { melde("  Szene ${k + 1} weicht im Mittel um %.1f vom Original ab".format(it)); check(it < 10) { "Szene ${k + 1} weicht um $it ab: Hängt der Titel noch darüber?" } }
                    }
                }
            }
        } finally {
            datei.delete()
            uri?.let { ctx.contentResolver.delete(it, null, null) }
        }
    }

    /** Sucht in allen Fenstern und auch in Teilen, die Android sonst als unwichtig verschweigt: So kommt man an die Benachrichtigungsleiste. */
    private fun inAllenFenstern(passt: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val dienst = uiAutomation.serviceInfo
        val alles = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        if (dienst.flags and alles != alles) {
            dienst.flags = dienst.flags or alles
            uiAutomation.serviceInfo = dienst
        }
        fun durch(n: AccessibilityNodeInfo): AccessibilityNodeInfo? =
            if (passt(n)) n else (0 until n.childCount).firstNotNullOfOrNull { n.getChild(it)?.let(::durch) }
        return uiAutomation.windows.firstNotNullOfOrNull { f -> f.root?.let(::durch) }
    }

    /** Auswerten, zum Startbildschirm wechseln, auf die Benachrichtigung warten und sie antippen. */
    /** Mit offener App wird es dunkel. Der erste Tipper macht nur hell, auch wenn er „Abbrechen“ trifft; ist alles fertig, darf der Bildschirm ausgehen. */
    private fun dunkel() {
        fun wach(a: Activity) = a.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        val sonst = Dunkel.nachMs
        Dunkel.nachMs = 1500
        try {
            val fertig = AtomicBoolean(false)
            lateinit var auftrag: Auftrag
            runOnMainSync {
                auftrag = Arbeitsdienst.starte(ctx, video, Auftrag.Art.AUSWERTEN, "Gerätetest.mp4") { a ->
                    var i = 0
                    while (!fertig.get() && !a.abbruch.get()) { a.melde("Bild ${++i} von 999 (Ersatznetz)\n10 Bilder je Sekunde, noch etwa 9 min", 10); Thread.sleep(100) }
                    check(!a.abbruch.get()) { "abgebrochen" }
                    ergebnis!!
                }!!
            }
            val a = oeffne(VideoActivity::class.java, video) as VideoActivity
            val abbrechen = mitte(a, "Abbrechen")
            fun warteDunkel() = warte("dunkel") { a.dunkel?.takeIf { it.an && a.window.attributes.screenBrightness == 0f && it.decke.width > 0 } }
            warteDunkel()
            check(wach(a)) { "Der Bildschirm ginge aus, dann ist die App im Hintergrund" }
            check(suche<TextView>(a) { it.isShown && it.text.toString() == "10 Bilder je Sekunde, noch etwa 9 min\nTippen macht wieder hell" } != null) { "Kein Stand im Dunkeln" }
            Thread.sleep(500)
            foto("dunkel")
            tippe(abbrechen)
            warte("wieder hell") { if (a.dunkel?.an == false && a.window.attributes.screenBrightness < 0) true else null }
            Thread.sleep(300)
            check(!auftrag.abbruch.get() && !a.isFinishing) { "Der erste Tipper hat abgebrochen" }
            warteDunkel()
            fertig.set(true)
            warte("Player") { a.spieler }
            check(a.dunkel == null && a.window.attributes.screenBrightness < 0) { "Der Player bleibt dunkel" }
            check(!wach(a)) { "Niemand sieht zu, und der Bildschirm bliebe trotzdem an" }
            tippe(floatArrayOf(a.window.decorView.width / 2f, a.window.decorView.height / 3f))
            warte("nach dem Tippen bleibt er an") { if (wach(a)) true else null }
            check(auftrag.hintergrundMs == 0L) { "${auftrag.hintergrundMs} ms im Hintergrund" }
            runOnMainSync { a.finish() }
        } finally {
            Dunkel.nachMs = sonst
        }
    }

    private fun hintergrund() {
        val nein = AtomicBoolean(false)
        val bg = Dekoder(ctx, video, null).use { VideoActivity.leererPlatz(it, nein) { } }
        val k = Kalibrierung.ausLinien(bg.grau(), grob())
        val langsam = Ballnetz { Thread.sleep(1000); Szene.GELB_NETZ.rechne(it) } // damit vorn und im Hintergrund je mehr als 5 s zusammenkommen
        lateinit var auftrag: Auftrag
        runOnMainSync {
            auftrag = Arbeitsdienst.starte(ctx, video, Auftrag.Art.AUSWERTEN, "Gerätetest.mp4") { a ->
                VideoActivity.werteVideoAus(ctx, video, "Gerätetest.mp4", bg, k, langsam, "Ersatznetz", true, false, false, false, a.abbruch, { a.hintergrundMs }, fortschritt = a::melde)
            }!!
            check(Arbeitsdienst.starte(ctx, video, Auftrag.Art.SPEICHERN, "zweiter") { error("darf nicht laufen") } == null) { "Zwei Aufträge zugleich" }
        }
        val a = oeffne(VideoActivity::class.java, video) as VideoActivity
        warte("Fortschritt") { suche<TextView>(a) { it.text.startsWith("Bild ") && it.isShown } }
        foto("auswerten")
        Thread.sleep(10_000) // erst ab 5 s vorn und im Hintergrund vergleicht der Bericht das Tempo, und er zählt in Blöcken zu 10 Bildern, hier gut 4 s
        val melder = ctx.getSystemService(NotificationManager::class.java)
        uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        warte("App verdeckt") { if (!auftrag.sichtbar) true else null }
        warte("Benachrichtigung mit Fortschritt") { melder.activeNotifications.firstOrNull { it.notification.extras.getInt(Notification.EXTRA_PROGRESS) > 0 } }
        warte("fertig", 90_000) { if (auftrag.ergebnis != null) true else null }
        val e = auftrag.ergebnis!!.getOrThrow() as Ergebnis
        check("s im Hintergrund" in e.bericht && e.marken.size == ergebnis!!.marken.size) { e.bericht }
        check(Regex("\nHandy: Kerne \\d[-,\\d]*.*; Wärme: .*\nAkku \\d+ → \\d+ %, höchstens ").containsMatchIn(e.bericht)) { e.bericht }
        val tempo = e.bericht.lines().first { "s im Hintergrund" in it }
        melde("  $tempo")
        check(Regex("davon \\d+ s im Hintergrund: dort \\d+ Bilder je Sekunde, mit offener App \\d+").matches(tempo)) { e.bericht }
        warte("Meldung am Ende") { melder.activeNotifications.singleOrNull()?.takeIf { it.notification.extras.getString(Notification.EXTRA_TITLE) == "Auswertung fertig" } }
        check(Arbeitsdienst.laufend == null) { "Dienst läuft noch" }
        uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
        Thread.sleep(3000) // bis sie fertig eingeblendet ist
        foto("meldung")
        var n = inAllenFenstern { "Auswertung fertig" in "${it.text} ${it.contentDescription}" }
        while (n != null && !n.isClickable) n = n.parent
        if (n != null) {
            check(n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Antippen wirkt nicht" }
        } else {
            // Android gibt den Inhalt der Leiste nicht her: dieselbe Aktion auslösen, die das Antippen auslöst
            val texte = ArrayList<String>()
            inAllenFenstern { k -> listOfNotNull(k.text, k.contentDescription).forEach { texte += it.toString() }; false }
            melde("  Meldung nicht lesbar, löse ihre Aktion direkt aus. Zu lesen war: " + texte.joinToString(" | ").take(600))
            uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            val darf = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            melder.activeNotifications.single().notification.contentIntent.send(ctx, 0, null, null, null, null, darf.toBundle())
        }
        warte("Player nach dem Antippen") { if (a.hasWindowFocus() && a.spieler != null && melder.activeNotifications.isEmpty()) true else null }
        nichtsDarueber(a, "Über die Benachrichtigung zurück")
        runOnMainSync { a.finish() }
    }

    /** Unterwegs „Abbrechen“ antippen, über den Startbildschirm wieder hinein, fortsetzen: Es muss Zeichen für Zeichen dasselbe herauskommen. */
    private fun fortsetzen() {
        val nein = AtomicBoolean(false)
        val bg = Dekoder(ctx, video, null).use { VideoActivity.leererPlatz(it, nein) { } }
        val k = Kalibrierung.ausLinien(bg.grau(), grob())
        val uri = video.buildUpon().appendQueryParameter("neu", "2").build() // dafür gibt es noch keine Auswertung
        val stand = Unterbrochen.stand(ctx, uri)
        val langsam = Ballnetz { Thread.sleep(300); Szene.GELB_NETZ.rechne(it) }
        check(Unterbrochen.zu(ctx, uri) == null && Unterbrochen.alle(ctx).isEmpty()) { "Von anderen Prüfungen ist etwas übrig" }
        lateinit var auftrag: Auftrag
        runOnMainSync {
            auftrag = Arbeitsdienst.starte(ctx, uri, Auftrag.Art.AUSWERTEN, "Gerätetest.mp4") { a ->
                VideoActivity.werteVideoAus(ctx, uri, "Gerätetest.mp4", bg, k, langsam, "Ersatznetz", true, false, false, false, a.abbruch, { a.hintergrundMs },
                    stand, Unterbrochen.zusatz(uri, "Gerätetest.mp4", Spielerpaar("Anna", "Ben", linksB = true)), a::melde)
            }!!
        }
        val a = oeffne(VideoActivity::class.java, uri) as VideoActivity
        warte("Bild 40") { suche<TextView>(a) { it.text.startsWith("Bild 4") && it.isShown } }
        tippe(a, "Abbrechen")
        warte("abgebrochen", 60_000) { if (Arbeitsdienst.laufend == null) true else null }
        val e = Unterbrochen.zu(ctx, uri) ?: error("Kein Zwischenstand nach dem Abbrechen: ${auftrag.ergebnis}")
        melde("  Abgebrochen bei ${e.prozent} %, Bild ${stand.bis()}")
        check(e.prozent in 30..90 && e.name == "Gerätetest.mp4" && e.namen == Spielerpaar("Anna", "Ben", linksB = true)) { "Gemerkt: ${e.prozent} %, ${e.name}, ${e.namen}" }

        val start = oeffne(MainActivity::class.java, null)
        val waechter = addMonitor(VideoActivity::class.java.name, null, false)
        try {
            warte("Fenster") { if (start.hasWindowFocus()) true else null }
            Thread.sleep(500)
            foto("start_fortsetzen")
            tippe(start, "Auswertung fortsetzen (${e.prozent} %)")
            val v = waechter.waitForActivityWithTimeout(20_000) ?: error("Das Video geht nicht auf")
            warte("Frage") { suche<TextView>(v) { it.isShown && it.text.startsWith("Die Auswertung wurde bei ${e.prozent} % unterbrochen.") && v.hasWindowFocus() } }
            Thread.sleep(300)
            foto("fortsetzen")
            mitte(v, "Von vorn beginnen")
            tippe(v, "Fortsetzen")
            warte("Hinweis auf das fehlende Modell") { if (!v.hasWindowFocus()) true else null } // weiter kommt die Oberfläche im Emulator nicht
            runOnMainSync { v.finish() }
        } finally {
            removeMonitor(waechter)
            runOnMainSync { start.finish() }
        }

        var erstes = ""
        val r = VideoActivity.setzeFort(ctx, uri, e.name, Szene.GELB_NETZ, "Ersatznetz", nein, stand = stand) { s, _ -> if (erstes.isEmpty()) erstes = s.lines()[0] }
        melde("  Weiter mit „$erstes“. " + r.bericht.lines().first { "fortgesetzt" in it })
        check(r.messdaten!!.text() == gemessen) { "Fortgesetzt kommt etwas anderes heraus" }
        check(r.zeitenUs.contentEquals(ergebnis!!.zeitenUs) && r.marken.size == ergebnis!!.marken.size) { "${r.zeitenUs.size} Bilder, ${r.marken.size} Ereignisse" }
        check(erstes.substringAfter("Bild ").substringBefore(' ').toInt() > 15) { "Es ging von vorn los: $erstes" }
        // Der letzte Stand liegt hinter dem letzten Bild: So geht es weiter, wenn erst beim Rechnen am Schluss etwas dazwischenkommt
        check(stand.bis() == ergebnis!!.zeitenUs.size) { "Am Schluss nicht gesichert: ${stand.bis()}" }
        val schluss = VideoActivity.setzeFort(ctx, uri, e.name, Szene.GELB_NETZ, "Ersatznetz", nein, stand = stand) { _, _ -> }
        check(schluss.messdaten!!.text() == gemessen && schluss.zeitenUs.contentEquals(ergebnis!!.zeitenUs)) { "Vom Schluss aus fortgesetzt kommt etwas anderes heraus" }
        // Ein anderes Video an derselben Stelle: lieber gar nicht als falsch
        stand.beginne(stand.auftrag()!!.run { Zwischenstand.Auftrag(fps, hintergrund, kal, ausblenden, durchlaeufe, doppel, bilder + 1, zusatz) })
        val falsch = runCatching { VideoActivity.setzeFort(ctx, uri, e.name, Szene.GELB_NETZ, "Ersatznetz", nein, stand = stand) { _, _ -> } }.exceptionOrNull()
        check("geändert" in "${falsch?.message}") { "Geändertes Video: $falsch" }
        stand.loesche()
    }

    /** Schwerpunkt der gelben Pixel. */
    private fun gelb(b: Bitmap): DoubleArray? {
        val p = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        var n = 0; var x = 0L; var y = 0L
        for (i in p.indices) if (Color.red(p[i]) - Color.blue(p[i]) > 50) { n++; x += i % b.width; y += i / b.width }
        return if (n == 0) null else doubleArrayOf(x.toDouble() / n, y.toDouble() / n)
    }

    private fun einpassen() {
        ctx.getSharedPreferences("platz", Context.MODE_PRIVATE).edit().apply {
            for ((n, p) in grob()) { putFloat("$n.x", (p[0] / W).toFloat()); putFloat("$n.y", (p[1] / H).toFloat()) }
        }.commit()
        // Dasselbe Video unter anderer Adresse: dafür gibt es noch keine Auswertung
        val a = oeffne(VideoActivity::class.java, video.buildUpon().appendQueryParameter("neu", "1").build())
        try {
            warte("Linien gefunden", 60_000) { suche<Button>(a) { it.text.startsWith("Auswerten") && it.isEnabled } }
            Thread.sleep(300)
            foto("einpassen")
            // Kreis ziehen: Er muss dem Finger genau folgen, und danach findet die App die Linien wieder
            val sicht = suche<KalibrierAnsicht>(a)!!
            val e = Einpassung(sicht.width, sicht.height, W, H)
            val ecke = sicht.punkte.getValue("near_left_singles")
            val von = floatArrayOf(e.x(ecke[0]), e.y(ecke[1]))
            val nach = floatArrayOf(von[0] + 12 * e.m, von[1] - 8 * e.m)
            ziehe(sicht, von to nach)
            check(kotlin.math.abs(e.x(ecke[0]) - nach[0]) < 2 && kotlin.math.abs(e.y(ecke[1]) - nach[1]) < 2) {
                "Kreis bei ${e.x(ecke[0])}, ${e.y(ecke[1])} statt beim Finger (${nach.toList()})"
            }
            check(sicht.kalibrierung == null) { "Alte Linien gelten noch" }
            foto("gezogen")
            tippe(a, "Linien anpassen")
            warte("Linien wieder gefunden", 60_000) { sicht.kalibrierung }
            // Kreis weit daneben: gesperrt, der Ausweg erscheint und weist unsinnige Punkte trotzdem ab
            val x0 = e.x(ecke[0]); val y0 = e.y(ecke[1])
            ziehe(sicht, floatArrayOf(x0, y0) to floatArrayOf(x0 + 90 * e.m, y0 - 60 * e.m))
            tippe(a, "Linien anpassen")
            warte("Ausweg angeboten", 60_000) { suche<Button>(a) { it.text == "Meine Punkte verwenden" && it.visibility == View.VISIBLE && it.width > 0 } }
            check(sicht.kalibrierung == null) { "Falsche Linien gelten" }
            Thread.sleep(300)
            foto("eigene_punkte")
            for (k in listOf("Linien anpassen", "Meine Punkte verwenden", "Auswerten")) mitte(a, k)
            tippe(a, "Meine Punkte verwenden")
            warte("Hinweis auf falsche Punkte") { suche<TextView>(a) { it.text.startsWith(VideoActivity.KEIN_PLATZ) } }
            check(sicht.kalibrierung == null) { "Unsinnige Punkte gelten" }
            ziehe(sicht, floatArrayOf(e.x(ecke[0]), e.y(ecke[1])) to floatArrayOf(x0, y0))
            tippe(a, "Linien anpassen")
            warte("Linien erneut gefunden", 60_000) { sicht.kalibrierung }
            // Ohne Ballmodell muss die App anbieten, es gleich zu laden
            tippe(a, "Auswerten")
            warte("Hinweis auf das fehlende Modell") { if (!a.hasWindowFocus()) true else null }
            foto("modell")
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    private fun start0() {
        // Eine zweite Auswertung, die gleich wieder aus der Liste verschwindet
        val anderes = Uri.parse("file:///gibt/es/nicht.mp4")
        ergebnis!!.let { e -> Ergebnis(anderes, "Weg damit", e.breite, e.hoehe, e.fps, e.zeitenUs, e.u, e.v, e.kamera, e.linse, emptyList(), "").speichere(ctx) }
        val a = oeffne(MainActivity::class.java, null)
        try {
            warte("Fenster") { if (a.hasWindowFocus()) true else null }
            fun eimer() = suche<View>(a) { it.isShown && it.width > 0 && it.contentDescription == "Weg damit aus der Liste entfernen" }
            tippe(mitte(a, warte("Knopf zum Entfernen") { eimer() }, "Weg damit entfernen"))
            Thread.sleep(500)
            foto("start_entfernen")
            klicke("Entfernen")
            warte("eine Zeile weniger") { if (eimer() == null && suche<View>(a) { it.contentDescription == "Gerätetest" } != null) true else null }
            check(Ergebnis.lade(ctx, anderes) == null && Ergebnis.lade(ctx, ergebnis!!.uri) != null) { "Entfernt wurde das Falsche" }
            // Die Zeile sagt, wer gespielt hat und wie es steht, mit einem Bild aus dem Video
            val zeile = warte("Zeile zum Testvideo") { suche<View>(a) { it.isShown && it.width > 0 && it.contentDescription == "Gerätetest" } }
            val w = Wertung(ctx, ergebnis!!)
            val soll = Videoeintrag.beschreibe(w)
            check(alle(zeile).filterIsInstance<TextView>().any { it.text.toString() == soll } && "1 Punkt" in soll && "15:0" !in soll) { "In der Zeile steht nicht „$soll“" }
            check(alle(zeile).filterIsInstance<android.widget.ImageView>().any { it.drawable is android.graphics.drawable.BitmapDrawable }) { "Kein Vorschaubild" }
            Thread.sleep(500)
            foto("start")
            mitte(a, "Video auswerten")
            tippe(a, "Aufnehmen")
            Thread.sleep(300)
            foto("aufnehmen")
            for (k in listOf("Aufnahme starten", "automatisch", "−1 EV", "−2 EV")) mitte(a, k)
            check(suche<android.widget.Spinner>(a)!!.let { it.isShown && it.width > 0 }) { "Die Wahl der Kamera fehlt" }
            tippe(a, "−1 EV")
            gilt(a, "−1 EV"); gilt(a, "automatisch", ja = false)
            tippe(a, "Technik")
            Thread.sleep(300)
            foto("technik")
            for (k in listOf("Ballmodell laden (ZIP)", "KI-Test starten", "Fähigkeiten auslesen", "Alle nacheinander", "Bericht teilen")) mitte(a, k)
            for (m in FpsTest.Mode.entries) mitte(a, finde(a, m.title).also(::rolleZu), m.title)
            tippe(a, "Videos")
            rolleZu(zeile)
            val waechter = addMonitor(VideoActivity::class.java.name, null, false)
            try {
                tippe(mitte(a, zeile, "Zeile zum Testvideo"))
                val v = waechter.waitForActivityWithTimeout(20_000) as VideoActivity? ?: error("Das Video geht nicht auf")
                warte("Player") { v.spieler }
                runOnMainSync { v.finish() }
            } finally { removeMonitor(waechter) }
        } finally {
            runOnMainSync { a.finish() }
        }
    }

    /** Bildschirmfoto verkleinert auf dem Gerät ablegen; `geraetetest.sh` holt alle am Ende ab. */
    private fun foto(name: String, b: Bitmap? = uiAutomation.takeScreenshot()) {
        if (b == null) return
        val aus = ByteArrayOutputStream()
        Bitmap.createScaledBitmap(b, 960, 960 * b.height / b.width, true).compress(Bitmap.CompressFormat.JPEG, 70, aus)
        File(targetContext.getExternalFilesDir(null)!!, "fotos").apply { mkdirs() }.resolve("foto_$name.jpg").writeBytes(aus.toByteArray())
    }

    private companion object {
        const val W = 1280
        val TITEL = Tafelzeiten.VORGABE.titel // s; so steht er, wenn niemand etwas anderes einstellt
        const val VORSPANN = 5.0 // s; ebenso
        const val H = 720
        const val FPS = 60
        val IM_FLUG = setOf(240, 250) // Bilder der gespeicherten Animation; bei 261 springt der Ball auf
        val PUNKTE = listOf("near_left_singles", "near_right_singles", "near_service_left", "near_service_right", "near_service_T")
    }
}
