package app.ballistic.probe

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import app.ballistic.kern.Einschub
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Schnittfolge
import app.ballistic.kern.Zeitlupe
import app.ballistic.kern.rundeGanz

/** Videos im Ordner Movies/Ballistic der Galerie, Bilder in Pictures/Ballistic. Ein Video sieht bis [fertig] nur diese App. */
object Galerie {
    fun bild(ctx: Context, name: String, bild: Bitmap): Uri {
        val cr = ctx.contentResolver
        val ziel = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Ballistic")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }) ?: error("Bild konnte nicht angelegt werden")
        try {
            cr.openOutputStream(ziel)!!.buffered().use { check(bild.compress(Bitmap.CompressFormat.PNG, 100, it)) { "Bild konnte nicht geschrieben werden" } }
            cr.update(ziel, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (t: Throwable) {
            cr.delete(ziel, null, null)
            throw t
        }
        return ziel
    }

    fun neu(ctx: Context, name: String): Uri = ctx.contentResolver.insert(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Ballistic")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        },
    ) ?: error("Video-Datei konnte nicht angelegt werden")

    fun fertig(ctx: Context, uri: Uri) {
        ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
    }
}

/** Animation zu einem Aufsprung im gespeicherten Video oder ein Schlag in Zeitlupe. bild: Bild des Aufsprungs oder Schlags; nach: Sie läuft frühestens nach diesem Bild. */
class Einlage private constructor(val film: KnapperBall?, val lupe: Zeitlupe?, val bild: Int, val nach: Int) {
    constructor(film: KnapperBall, bild: Int, nach: Int) : this(film, null, bild, nach)
    constructor(lupe: Zeitlupe, bild: Int, nach: Int) : this(null, lupe, bild, nach)

    companion object { const val KEINE = 0; const val ALLE = 1; const val MARKIERTE = 2 }
}

/**
 * Speichert das ausgewertete Video mit allem, was [Anzeige] einblendet, als neue MP4-Datei. Der Ton wird unverändert
 * übernommen. Decoder und Encoder arbeiten im Videochip; dazwischen legt der Grafikchip die Einblendung über das Bild.
 *
 * teile: nur diese Bereiche des Videos [s], aufsteigend und ohne Überlappung; null: das ganze. zusatz: Ende des Dateinamens.
 * einlagen: Animationen und Zeitlupen, soweit ihr Aufsprung oder Schlag darin vorkommt. titel: je Bereich die Karten davor und dazu, als
 * letzter Eintrag, die nach dem letzten Bereich; oder gar keine.
 */
class Export(
    private val ctx: Context, private val erg: Ergebnis, private val anzeige: Anzeige,
    private val abbruch: AtomicBoolean, teile: List<ClosedFloatingPointRange<Double>>? = null, private val zusatz: String = "ballistic",
    einlagen: List<Einlage> = emptyList(), titel: List<List<Wischkarte>> = emptyList(), private val fortschritt: (Int) -> Unit,
) {
    /**
     * Bilder und Ton von..bis und wie viel früher sie im neuen Video stehen. gemalt: stattdessen so viele Bilder im [filmtakt], und zwar einlage oder,
     * wenn sie fehlt, eine Karte. stumm: Der Ton ist Stille, seine Zeit zählt ab 0.
     */
    private class Teil(val bilder: IntRange, val vonUs: Long, val bisUs: Long, val abzugUs: Long, val gemalt: Boolean = false, val einlage: Einlage? = null, val stumm: Boolean = false)

    private val filmtakt = minOf(erg.fps, 60.0) // Bilder je Sekunde von allem Gemalten
    private val karten = ArrayList<Pair<Long, Wischkarte>>() // ab wann [µs] sie im neuen Video alles verdecken

    private val teile: List<Teil> = if (teile == null && einlagen.isEmpty()) listOf(Teil(erg.zeitenUs.indices, Long.MIN_VALUE, Long.MAX_VALUE, 0)) else {
        require(titel.isEmpty() || teile != null && titel.size == teile.size + 1) { "${titel.size} mal Karten für ${teile?.size} Bereiche" }
        var laenge = 0L
        val stellen = einlagen.map { Einschub.Stelle(it.bild, it.nach) }
        val taktUs = (1e6 / erg.fps).toLong()
        var tonBisUs: Long? = null // so weit war das Original zuletzt zu hören

        /** Etwas Gemaltes mit dem Ton des Originals ab vonUs; gibt es ihn dort nicht, ist es still. */
        fun gemalt(dauer: Double, vonUs: Long?, einlage: Einlage? = null): Teil {
            val n = rundeGanz(dauer * filmtakt)
            val d = (n * 1e6 / filmtakt).toLong()
            val da = vonUs != null && vonUs >= 0 && vonUs + d <= erg.zeitenUs.last()
            val von = if (da) vonUs!! else 0L
            if (da) tonBisUs = von + d
            return Teil(0 until n, von, von + d, von - laenge, true, einlage, stumm = !da).also { laenge += d }
        }
        val bereiche = teile?.map { Schnittfolge.bilder(it, erg.fps, erg.zeitenUs.size) } ?: listOf(erg.zeitenUs.indices)
        /** Karten nach dem Bereich k - 1. Unter einem Titel hört man schon, was gleich kommt, unter allem davor noch, wie es am Platz weitergeht. */
        fun karten(k: Int) = titel.getOrNull(k).orEmpty().map { karte ->
            karten += laenge to karte
            gemalt(karte.steht, if (karte is Titelkarte && k < bereiche.size) erg.zeitenUs[bereiche[k].first] - (rundeGanz(karte.steht * filmtakt) * 1e6 / filmtakt).toLong() else tonBisUs)
        }
        bereiche.flatMapIndexed { k, bereich ->
            val davor = karten(k)
            val abschnitte = Einschub.plane(listOf(bereich), stellen)
            davor + abschnitte.mapIndexed { i, t ->
                if (listOfNotNull(t, abschnitte.getOrNull(i - 1)).any { it.bilder == null && einlagen[it.ball].lupe != null }) karten += laenge to Titelkarte.wischer(ctx) // zur Zeitlupe und zurück
                val bilder = t.bilder ?: return@mapIndexed einlagen[t.ball].let { x ->
                    if (x.lupe == null) gemalt(KnapperBall.DAUER, null, x)
                    else gemalt(x.lupe.dauer(erg.fps), erg.zeitenUs[x.nach.coerceIn(bereich)] + taktUs, x) // Es klingt weiter wie am Platz
                }
                val von = erg.zeitenUs[bilder.first]; val bis = erg.zeitenUs[bilder.last] + taktUs
                tonBisUs = bis
                Teil(bilder, von, bis, von - laenge).also { laenge += bis - von }
            }
        } + karten(bereiche.size)
    }

    /** Was von den Titeln und Tafeln zu dieser Zeit des neuen Videos zu sehen ist. */
    private fun titel(c: Canvas, zeitUs: Long) = karten.forEach { (ab, karte) -> karte.zeichne(c, erg.breite.toFloat(), erg.hoehe.toFloat(), (zeitUs - ab) / 1e6) }

    fun schreibe(): Uri {
        val uri = Galerie.neu(ctx, erg.name.substringBeforeLast('.') + "_$zusatz.mp4")
        try {
            ctx.contentResolver.openFileDescriptor(uri, "rw").use { fd ->
                val muxer = MediaMuxer(requireNotNull(fd) { "Datei nicht beschreibbar" }.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    Ton(ctx, erg.uri, teile).use { schreibe(muxer, it) }
                    muxer.stop()
                } finally {
                    runCatching { muxer.release() }
                }
            }
            Galerie.fertig(ctx, uri)
            return uri
        } catch (t: Throwable) {
            ctx.contentResolver.delete(uri, null, null) // die eigene, unvollständige Datei
            throw t
        }
    }

    private fun schreibe(muxer: MediaMuxer, ton: Ton) {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val info = MediaCodec.BufferInfo()
        var spur = -1

        /** Fertig gepackte Bilder in die Datei schreiben, dazu den Ton bis zur selben Zeit. */
        fun leere(ende: Boolean) {
            var geduld = 0
            while (true) {
                val o = codec.dequeueOutputBuffer(info, if (ende) 10_000 else 0)
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!ende) return
                    check(++geduld < 500) { "Der Video-Encoder antwortet nicht" }
                } else if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    spur = muxer.addTrack(codec.outputFormat)
                    ton.anmelden(muxer)
                    muxer.start()
                } else if (o >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(spur, codec.getOutputBuffer(o)!!, info)
                        ton.schreibe(muxer, info.presentationTimeUs)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }

        try {
            codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, erg.breite, erg.hoehe).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (0.1 * erg.breite * erg.hoehe * erg.fps).toInt().coerceIn(12_000_000, 40_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, Math.round(erg.fps).toInt())
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val eingang = codec.createInputSurface()
            try {
                codec.start()
                Mischer(eingang, erg.breite, erg.hoehe).use { mischer ->
                    Dekoder(ctx, erg.uri, mischer.videoFlaeche).use { d ->
                        val gesamt = teile.sumOf { it.bilder.count() }
                        var fertig = 0
                        fun weiter() { leere(false); if (++fertig % 15 == 0) fortschritt(100 * fertig / gesamt) }
                        val filme by lazy { Ballfilm(erg, mischer, d) }
                        val lupen by lazy { Zeitlupenfilm(ctx, erg, mischer, d, anzeige) }
                        for (teil in teile) {
                            if (teil.gemalt) {
                                val film = teil.einlage?.film; val lupe = teil.einlage?.lupe
                                film?.let(filme::beginne)
                                lupe?.let(lupen::beginne)
                                for (n in teil.bilder) {
                                    check(!abbruch.get()) { "abgebrochen" }
                                    val zeit = teil.vonUs - teil.abzugUs + (n * 1e6 / filmtakt).toLong()
                                    if (film != null) filme.male(n / filmtakt) { titel(it, zeit) } else if (lupe != null) lupen.male(n / filmtakt) { titel(it, zeit) } else mischer.ebene { titel(it, zeit) }
                                    mischer.zeige(zeit)
                                    weiter()
                                }
                                continue
                            }
                            if (teil.bilder.first > 0) d.springe(teil.vonUs)
                            var n = teil.bilder.first
                            while (n <= teil.bilder.last) {
                                check(!abbruch.get()) { "abgebrochen" }
                                val o = d.naechstes()
                                if (o < 0) break
                                val zeit = d.zeitUs - teil.abzugUs
                                if (d.zeitUs < teil.vonUs) { d.zeige(o, false); continue } // seit dem Schlüsselbild davor
                                d.zeige(o, true)
                                mischer.bild(zeit) { anzeige.zeichne(it, erg.breite, erg.hoehe, n); titel(it, zeit) }
                                weiter()
                                n++
                            }
                        }
                    }
                    codec.signalEndOfInputStream()
                    leere(true)
                }
            } finally {
                eingang.release()
            }
            codec.stop()
        } finally {
            codec.release()
        }
        check(spur >= 0) { "Es ist kein Bild entstanden" }
    }

    /** Tonspur des Originals; ohne Ton oder bei einem Format, das nicht in MP4 passt, passiert nichts. */
    private class Ton(ctx: Context, uri: Uri, private val teile: List<Teil>) : Closeable {
        private val quelle = MediaExtractor()
        private val info = MediaCodec.BufferInfo()
        private var format: MediaFormat? = null
        private var puffer = ByteBuffer.allocateDirect(0)
        private var spur = -1
        private var nr = 0
        private var stille: ByteArray? = null // ein Stück davon, wo ein Teil stumm ist; null: bei diesem Format bleibt dort eine Lücke
        private var stilleUs = 0L // so weit ist sie im laufenden Teil schon geschrieben
        private var stueckUs = 0L

        init {
            quelle.setDataSource(ctx, uri, null)
            val i = (0 until quelle.trackCount).firstOrNull { quelle.getTrackFormat(it).getString(MediaFormat.KEY_MIME) in ARTEN }
            if (i != null) {
                quelle.selectTrack(i)
                format = quelle.getTrackFormat(i).also { puffer = ByteBuffer.allocateDirect(maxOf(256 * 1024, it.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0))) }
                stille = stille(format!!)
                stueckUs = 1024 * 1_000_000L / format!!.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                springe() // sonst liefe der Ton ab dem Anfang durch, bei einem Clip aus der Mitte eines Matches mehrere Sekunden lang
            }
        }

        /** Stummes Stück AAC-LC; andere Arten von AAC packen anders. */
        private fun stille(f: MediaFormat): ByteArray? {
            if (f.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC) return null
            val art = f.getByteBuffer("csd-0")?.let { if (it.remaining() > 0) (it.get(it.position()).toInt() and 255) shr 3 else 0 }
            return if (art != 2) null else when (f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)) { 1 -> STUMM_MONO; 2 -> STUMM_STEREO; else -> null }
        }

        private fun springe() = quelle.seekTo(maxOf(0L, teile[nr].vonUs), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        fun anmelden(m: MediaMuxer) { format?.let { spur = m.addTrack(it) } }

        /** bisUs: Zeit im neuen Video. */
        fun schreibe(m: MediaMuxer, bisUs: Long) {
            while (spur >= 0 && nr < teile.size) {
                val teil = teile[nr]
                val s = stille
                val zeit = if (!teil.stumm) quelle.sampleTime else if (s == null) -1 else stilleUs
                if (zeit < 0 || zeit >= teil.bisUs) {
                    stilleUs = 0
                    if (++nr < teile.size && !teile[nr].stumm) springe()
                    continue
                }
                if (teil.stumm) {
                    if (zeit - teil.abzugUs > bisUs) return
                    puffer.clear()
                    puffer.put(s!!).flip()
                    info.set(0, s.size, zeit - teil.abzugUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    m.writeSampleData(spur, puffer, info)
                    stilleUs += stueckUs
                    continue
                }
                if (zeit < teil.vonUs) { quelle.advance(); continue }
                if (zeit - teil.abzugUs > bisUs) return
                val n = quelle.readSampleData(puffer, 0)
                if (n < 0) return
                info.set(0, n, zeit - teil.abzugUs, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                m.writeSampleData(spur, puffer, info)
                quelle.advance()
            }
        }

        override fun close() = quelle.release()

        private companion object {
            val ARTEN = setOf(MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB)
            private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
            val STUMM_MONO = bytes(0x00, 0xc8, 0x00, 0x80, 0x23, 0x80)
            val STUMM_STEREO = bytes(0x21, 0x00, 0x49, 0x90, 0x02, 0x19, 0x00, 0x23, 0x80)
        }
    }
}
