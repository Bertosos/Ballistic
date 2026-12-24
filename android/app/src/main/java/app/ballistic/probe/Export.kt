package app.ballistic.probe

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.view.Surface
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import app.ballistic.kern.Schnittfolge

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

/**
 * Speichert das ausgewertete Video mit allem, was [Anzeige] einblendet, als neue MP4-Datei. Der Ton wird unverändert
 * übernommen. Decoder und Encoder arbeiten im Videochip; dazwischen legt der Grafikchip die Einblendung über das Bild.
 *
 * teile: nur diese Bereiche des Videos [s], aufsteigend und ohne Überlappung; null: das ganze. zusatz: Ende des Dateinamens.
 */
class Export(
    private val ctx: Context, private val erg: Ergebnis, private val anzeige: Anzeige,
    private val abbruch: AtomicBoolean, teile: List<ClosedFloatingPointRange<Double>>? = null, private val zusatz: String = "ballistic",
    private val fortschritt: (Int) -> Unit,
) {
    /** Bilder von..bis und wie viel früher sie im neuen Video stehen. */
    private class Teil(val bilder: IntRange, val vonUs: Long, val bisUs: Long, val abzugUs: Long)

    private val teile: List<Teil> = if (teile == null) listOf(Teil(erg.zeitenUs.indices, Long.MIN_VALUE, Long.MAX_VALUE, 0)) else {
        var laenge = 0L
        teile.map { t ->
            val bilder = Schnittfolge.bilder(t, erg.fps, erg.zeitenUs.size)
            val von = erg.zeitenUs[bilder.first]; val bis = erg.zeitenUs[bilder.last] + (1e6 / erg.fps).toLong()
            Teil(bilder, von, bis, von - laenge).also { laenge += bis - von }
        }
    }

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
                        for (teil in teile) {
                            if (teil.bilder.first > 0) d.springe(teil.vonUs)
                            var n = teil.bilder.first
                            while (n <= teil.bilder.last) {
                                check(!abbruch.get()) { "abgebrochen" }
                                val o = d.naechstes()
                                if (o < 0) break
                                val zeit = d.zeitUs
                                if (zeit < teil.vonUs) { d.zeige(o, false); continue } // seit dem Schlüsselbild davor
                                d.zeige(o, true)
                                mischer.bild(zeit - teil.abzugUs) { anzeige.zeichne(it, erg.breite, erg.hoehe, n) }
                                leere(false)
                                n++
                                if (++fertig % 15 == 0) fortschritt(100 * fertig / gesamt)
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

        init {
            quelle.setDataSource(ctx, uri, null)
            val i = (0 until quelle.trackCount).firstOrNull { quelle.getTrackFormat(it).getString(MediaFormat.KEY_MIME) in ARTEN }
            if (i != null) {
                quelle.selectTrack(i)
                format = quelle.getTrackFormat(i).also { puffer = ByteBuffer.allocateDirect(maxOf(256 * 1024, it.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0))) }
                springe() // sonst liefe der Ton ab dem Anfang durch, bei einem Clip aus der Mitte eines Matches mehrere Sekunden lang
            }
        }

        private fun springe() = quelle.seekTo(maxOf(0L, teile[nr].vonUs), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        fun anmelden(m: MediaMuxer) { format?.let { spur = m.addTrack(it) } }

        /** bisUs: Zeit im neuen Video. */
        fun schreibe(m: MediaMuxer, bisUs: Long) {
            while (spur >= 0 && nr < teile.size) {
                val teil = teile[nr]
                val zeit = quelle.sampleTime
                if (zeit < 0 || zeit >= teil.bisUs) {
                    if (++nr < teile.size) springe()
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

        private companion object { val ARTEN = setOf(MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB) }
    }

    /** Legt mit OpenGL eine gezeichnete Ebene über jedes Videobild. Alle Aufrufe aus demselben Thread. */
    private class Mischer(ziel: Surface, private val b: Int, private val h: Int) : Closeable {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val kontext: android.opengl.EGLContext
        private val fenster: android.opengl.EGLSurface
        private val video: Int
        private val ebene: Int
        private val videoProgramm: Int
        private val ebenenProgramm: Int
        private val textur: SurfaceTexture
        val videoFlaeche: Surface

        private val gekommen = Semaphore(0)
        private val melder = HandlerThread("export-bilder").apply { start() }
        private val zeichnung = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
        private val leinwand = Canvas(zeichnung)
        private val lage = FloatArray(16)
        private val ecken = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)).rewind()
        }

        init {
            check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) { "Der Grafikchip ist nicht erreichbar" }
            val wahl = arrayOfNulls<EGLConfig>(1)
            val art = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
            )
            val anzahl = IntArray(1)
            check(EGL14.eglChooseConfig(display, art, 0, wahl, 0, 1, anzahl, 0) && anzahl[0] > 0) { "Der Grafikchip kann kein Video schreiben" }
            kontext = EGL14.eglCreateContext(display, wahl[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            fenster = EGL14.eglCreateWindowSurface(display, wahl[0], ziel, intArrayOf(EGL14.EGL_NONE), 0)
            check(EGL14.eglMakeCurrent(display, fenster, fenster, kontext)) { "Grafikfehler ${EGL14.eglGetError()}" }

            videoProgramm = programm("#extension GL_OES_EGL_image_external : require\n", "samplerExternalOES")
            ebenenProgramm = programm("", "sampler2D")
            val t = IntArray(2).also { GLES20.glGenTextures(2, it, 0) }
            video = t[0]
            ebene = t[1]
            for ((art2, nr) in listOf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES to video, GLES20.GL_TEXTURE_2D to ebene)) {
                GLES20.glBindTexture(art2, nr)
                GLES20.glTexParameteri(art2, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(art2, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(art2, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(art2, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, zeichnung, 0)
            textur = SurfaceTexture(video)
            textur.setOnFrameAvailableListener({ gekommen.release() }, Handler(melder.looper))
            videoFlaeche = Surface(textur)
        }

        /** Das eben an [videoFlaeche] geschickte Bild abholen, Einblendung darüber, ab in den Encoder. */
        fun bild(zeitUs: Long, zeichne: (Canvas) -> Unit) {
            check(gekommen.tryAcquire(5, TimeUnit.SECONDS)) { "Ein Bild ist nicht angekommen" }
            textur.updateTexImage()
            textur.getTransformMatrix(lage)
            GLES20.glViewport(0, 0, b, h)
            GLES20.glDisable(GLES20.GL_BLEND)
            male(videoProgramm, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, video, lage)

            leinwand.drawColor(0, PorterDuff.Mode.CLEAR)
            zeichne(leinwand)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ebene)
            GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, zeichnung)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA) // Bitmaps haben die Deckkraft schon eingerechnet
            male(ebenenProgramm, GLES20.GL_TEXTURE_2D, ebene, KOPFUEBER)

            EGLExt.eglPresentationTimeANDROID(display, fenster, zeitUs * 1000)
            check(EGL14.eglSwapBuffers(display, fenster)) { "Grafikfehler ${EGL14.eglGetError()}" }
        }

        private fun male(programm: Int, art: Int, textur: Int, lage: FloatArray) {
            GLES20.glUseProgram(programm)
            GLES20.glBindTexture(art, textur)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(programm, "lage"), 1, false, lage, 0)
            val ecke = GLES20.glGetAttribLocation(programm, "ecke")
            GLES20.glEnableVertexAttribArray(ecke)
            GLES20.glVertexAttribPointer(ecke, 2, GLES20.GL_FLOAT, false, 0, ecken)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        private fun programm(kopf: String, art: String): Int {
            fun teil(typ: Int, text: String) = GLES20.glCreateShader(typ).also {
                GLES20.glShaderSource(it, text)
                GLES20.glCompileShader(it)
            }
            val p = GLES20.glCreateProgram()
            GLES20.glAttachShader(p, teil(GLES20.GL_VERTEX_SHADER,
                "attribute vec2 ecke; uniform mat4 lage; varying highp vec2 ort;" +
                    "void main() { gl_Position = vec4(ecke * 2.0 - 1.0, 0.0, 1.0); ort = (lage * vec4(ecke, 0.0, 1.0)).xy; }"))
            GLES20.glAttachShader(p, teil(GLES20.GL_FRAGMENT_SHADER,
                kopf + "precision mediump float; varying highp vec2 ort; uniform $art bild; void main() { gl_FragColor = texture2D(bild, ort); }"))
            GLES20.glLinkProgram(p)
            val ok = IntArray(1).also { GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, it, 0) }
            check(ok[0] == GLES20.GL_TRUE) { "Grafikfehler: ${GLES20.glGetProgramInfoLog(p)}" }
            return p
        }

        override fun close() {
            videoFlaeche.release()
            textur.release()
            melder.quitSafely()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, fenster)
            EGL14.eglDestroyContext(display, kontext)
            EGL14.eglReleaseThread()
            zeichnung.recycle()
        }

        private companion object {
            /** Bei Bitmaps ist die erste Zeile oben, bei OpenGL unten. */
            val KOPFUEBER = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        }
    }
}
