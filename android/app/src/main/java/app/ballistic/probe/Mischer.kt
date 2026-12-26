package app.ballistic.probe

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PorterDuff
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Setzt mit OpenGL Videobild und Gezeichnetes zu einem Bild für ziel zusammen, b × h Bildpunkte. Alle Aufrufe aus demselben Thread.
 * drosseln: warten, bis ziel das vorige Bild genommen hat. Ist es der Bildschirm, hinge sonst alles, sobald dort niemand mehr abholt.
 */
internal class Mischer(ziel: Surface, val b: Int, val h: Int, drosseln: Boolean = true) : Closeable {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val kontext: android.opengl.EGLContext
    private val fenster: android.opengl.EGLSurface
    private val video: Int
    private val ebene: Int
    private val videoProgramm: Int
    private val ebenenProgramm: Int
    private val textur: SurfaceTexture

    /** Hierher schickt der Decoder seine Bilder. */
    val videoFlaeche: Surface

    private val gekommen = Semaphore(0)
    private val melder = HandlerThread("mischer-bilder").apply { start() }
    private val zeichnung = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
    private val leinwand = Canvas(zeichnung)
    private val lage = FloatArray(16)
    private val ecken = puffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))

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
        if (!drosseln) EGL14.eglSwapInterval(display, 0)

        videoProgramm = programm(ECKEN, "#extension GL_OES_EGL_image_external : require\n" + BILD.replace("ART", "samplerExternalOES"))
        ebenenProgramm = programm(ECKEN, BILD.replace("ART", "sampler2D"))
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
        GLES20.glViewport(0, 0, b, h)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA) // Bitmaps haben die Deckkraft schon eingerechnet
    }

    /** Das eben an [videoFlaeche] geschickte Bild abholen, Einblendung darüber, ab ins Ziel. */
    fun bild(zeitUs: Long, zeichne: (Canvas) -> Unit) {
        hole()
        video()
        ebene(zeichne)
        zeige(zeitUs)
    }

    fun hole() {
        check(gekommen.tryAcquire(5, TimeUnit.SECONDS)) { "Ein Bild ist nicht angekommen" }
        textur.updateTexImage()
        textur.getTransformMatrix(lage)
    }

    /** Das zuletzt abgeholte Videobild über die ganze Fläche. */
    fun video() {
        GLES20.glDisable(GLES20.GL_BLEND)
        flaeche(videoProgramm, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, video, lage)
    }

    /** Mit dem Canvas Gezeichnetes darüber. */
    fun ebene(zeichne: (Canvas) -> Unit) {
        leinwand.drawColor(0, PorterDuff.Mode.CLEAR)
        zeichne(leinwand)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ebene)
        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, zeichnung)
        GLES20.glEnable(GLES20.GL_BLEND)
        flaeche(ebenenProgramm, GLES20.GL_TEXTURE_2D, ebene, KOPFUEBER)
    }

    fun zeige(zeitUs: Long) {
        EGLExt.eglPresentationTimeANDROID(display, fenster, zeitUs * 1000)
        check(EGL14.eglSwapBuffers(display, fenster)) { "Grafikfehler ${EGL14.eglGetError()}" }
    }

    /** Bild, wie es bis jetzt zusammengesetzt ist: je Bildpunkt R, G, B, A, unterste Zeile zuerst. */
    fun lies(): ByteBuffer = ByteBuffer.allocateDirect(4 * b * h).order(ByteOrder.nativeOrder()).also {
        GLES20.glReadPixels(0, 0, b, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, it)
    }

    /** Die ganze Fläche mit einem Programm aus [ECKEN] füllen; lage: vom Ziel (0 bis 1, von unten) zum Ort in der Textur. */
    fun flaeche(programm: Int, art: Int, textur: Int, lage: FloatArray) {
        GLES20.glUseProgram(programm)
        GLES20.glBindTexture(art, textur)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(programm, "lage"), 1, false, lage, 0)
        val ecke = GLES20.glGetAttribLocation(programm, "ecke")
        GLES20.glEnableVertexAttribArray(ecke)
        GLES20.glVertexAttribPointer(ecke, 2, GLES20.GL_FLOAT, false, 0, ecken)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(ecke)
    }

    fun programm(ecken: String, punkte: String): Int {
        fun teil(typ: Int, text: String) = GLES20.glCreateShader(typ).also {
            GLES20.glShaderSource(it, text)
            GLES20.glCompileShader(it)
            val ok = IntArray(1).also { r -> GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, r, 0) }
            check(ok[0] == GLES20.GL_TRUE) { "Grafikfehler: ${GLES20.glGetShaderInfoLog(it)}" }
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, teil(GLES20.GL_VERTEX_SHADER, ecken))
        GLES20.glAttachShader(p, teil(GLES20.GL_FRAGMENT_SHADER, punkte))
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

    companion object {
        /** Bei Bitmaps ist die erste Zeile oben, bei OpenGL unten. */
        val KOPFUEBER = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 1f)
        const val ECKEN = "attribute vec2 ecke; uniform mat4 lage; varying highp vec2 ort;" +
            "void main() { gl_Position = vec4(ecke * 2.0 - 1.0, 0.0, 1.0); ort = (lage * vec4(ecke, 0.0, 1.0)).xy; }"
        private const val BILD = "precision mediump float; varying highp vec2 ort; uniform ART bild; void main() { gl_FragColor = texture2D(bild, ort); }"

        fun puffer(z: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(4 * z.size).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(z).rewind() }
    }
}
