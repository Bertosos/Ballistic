package app.ballistic.probe

import android.graphics.Color
import android.opengl.GLES20
import app.ballistic.kern.Einstellung
import app.ballistic.kern.Kamera
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Linse
import app.ballistic.kern.Platz
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Farben des Platzes [0 bis 255], aus dem Video gelesen. */
internal class Platzfarben(val innen: FloatArray, val aussen: FloatArray) {
    /** Ziegelrot bis Ocker. Ein roter Hartplatz sieht genauso aus und bekommt dann auch die Körnung von Sand. */
    val sand = innen[0] > 1.2f * innen[1] && innen[1] > innen[2]

    companion object {
        /** Aus mehreren Bildern die mittleren: Ein einzelnes mit falschen Farben ändert dann nichts. */
        fun mitte(proben: List<Platzfarben>): Platzfarben {
            fun median(was: (Platzfarben) -> FloatArray) = FloatArray(3) { c -> proben.map { was(it)[c] }.sorted()[proben.size / 2] }
            return Platzfarben(median { it.innen }, median { it.aussen })
        }

        /** bild: siehe [Mischer.lies]. Median vieler Stellen, damit Spieler, Linien und Abdrücke nichts ausmachen. */
        fun aus(bild: ByteBuffer, b: Int, h: Int, k: Kamera, l: Linse): Platzfarben {
            fun median(vararg felder: DoubleArray): FloatArray? {
                val werte = ArrayList<Int>()
                for ((x0, x1, y0, y1) in felder) for (i in 0 until 20) for (j in 0 until 20) {
                    val x = x0 + (x1 - x0) * (i + 0.5) / 20; val y = y0 + (y1 - y0) * (j + 0.5) / 20
                    if (k.tiefe(x, y, 0.0) < 0.5) continue
                    val q = k.projiziere(x, y)
                    if (abs(q[0] / k.breite - 0.5) > 1 || abs(q[1] / k.hoehe - 0.5) > 1) continue
                    val (u, v) = l.verzerre(q[0], q[1])
                    val s = ((u + 0.5) * b / k.breite).toInt(); val z = ((v + 0.5) * h / k.hoehe).toInt()
                    if (s in 0 until b && z in 0 until h) werte += 4 * ((h - 1 - z) * b + s)
                }
                return if (werte.size < 40) null else FloatArray(3) { c -> werte.map { bild.get(it + c).toInt() and 255 }.sorted()[werte.size / 2].toFloat() }
            }
            val innen = median(doubleArrayOf(-3.8, 3.8, -11.0, -1.0)) ?: floatArrayOf(90f, 120f, 160f)
            return Platzfarben(innen, median(doubleArrayOf(5.8, 7.0, -11.0, -2.0), doubleArrayOf(-7.0, -5.8, -11.0, -2.0), doubleArrayOf(-4.0, 4.0, -13.3, -12.3)) ?: innen)
        }
    }
}

/**
 * Zeichnet den Platz mit Schatten, Abdruck, Netz und Ballspur aus jeder Richtung. Für jeden Bildpunkt rechnet der Grafikchip, wo sein
 * Sehstrahl den Boden trifft: So bleiben Linien und Abdruck auch ganz nah scharf. Gegenstück zu tools/prototyp/knapper_ball.py.
 */
internal class Platzzeichner(private val m: Mischer) {
    private val boden = m.programm(Mischer.ECKEN, BODEN)
    private val streifen = m.programm(STREIFEN, "precision mediump float; varying vec4 f; void main() { gl_FragColor = f; }")
    private val rauschen = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
    private fun ort(name: String) = GLES20.glGetUniformLocation(boden, name)

    init {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, rauschen)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, KACHEL, KACHEL, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rauschen())
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
    }

    /** Wo ein Punkt des Platzes im Bild liegt [Bildpunkte], und wie weit er weg ist [m]; null: hinter der Kamera. */
    fun stelle(p: DoubleArray, e: Einstellung, l: Linse): FloatArray? {
        val k = e.kamera
        val weit = k.tiefe(p[0], p[1], p[2])
        if (weit < 0.1) return null
        val q = k.projiziere(p[0], p[1], p[2])
        // Weit außerhalb des Bildes gilt die Formel für die Verzeichnung nicht mehr
        val (u, v) = if (abs(q[0]) < 2 * k.breite && abs(q[1]) < 2 * k.breite) linse(e, l).verzerre(q[0], q[1]) else q
        return floatArrayOf(((u + 0.5) * m.b / k.breite).toFloat(), ((v + 0.5) * m.h / k.hoehe).toFloat(), weit.toFloat())
    }

    private fun linse(e: Einstellung, l: Linse) = Linse(l.k1 * e.linse, l.k2 * e.linse, e.kamera.breite, e.kamera.hoehe)

    /** Der gezeichnete Platz samt Netz, mit der Deckkraft aus e über dem, was schon da ist. */
    fun platz(e: Einstellung, l: Linse, film: KnapperBall, farben: Platzfarben) {
        val k = e.kamera
        GLES20.glUseProgram(boden)
        GLES20.glUniform2f(ort("bild"), k.breite.toFloat(), k.hoehe.toFloat())
        GLES20.glUniform2f(ort("punkt"), k.breite.toFloat() / m.b, k.hoehe.toFloat() / m.h)
        GLES20.glUniform3f(ort("linse"), k.f.toFloat(), (l.k1 * e.linse).toFloat(), (l.k2 * e.linse).toFloat())
        GLES20.glUniformMatrix3fv(ort("dreh"), 1, false, FloatArray(9) { k.r[it].toFloat() }, 0)
        GLES20.glUniform2f(ort("ziel"), film.x.toFloat(), film.y.toFloat())
        GLES20.glUniform3f(ort("auge"), (k.zentrum[0] - film.x).toFloat(), (k.zentrum[1] - film.y).toFloat(), k.zentrum[2].toFloat())
        farbe("innen", farben.innen); farbe("aussen", farben.aussen); farbe("himmel", floatArrayOf(34f, 42f, 54f))
        farbe("koernung", (if (farben.sand) floatArrayOf(5f, 6f, 6f) else floatArrayOf(1.5f, 2f, 4.5f)).map { it * TIEFE }.toFloatArray())
        val b = e.ball
        if (b == null) GLES20.glUniform4f(ort("ball"), 0f, 0f, 0f, 0f)
        else GLES20.glUniform4f(ort("ball"), (b[0] - film.x).toFloat(), (b[1] - film.y).toFloat(), b[2].toFloat(), e.dicht.toFloat())
        GLES20.glUniform4f(ort("abdruck"), cos(film.richtung).toFloat(), sin(film.richtung).toFloat(), film.mass[0].toFloat(), film.mass[1].toFloat())
        GLES20.glUniform4f(ort("staerke"), e.abdruck.toFloat(), e.ring.toFloat(), film.unsicherM.toFloat(), e.deckkraft.toFloat())
        GLES20.glEnable(GLES20.GL_BLEND)
        m.flaeche(boden, GLES20.GL_TEXTURE_2D, rauschen, Mischer.KOPFUEBER)

        val oben = netz(e, l) { Platz.netzhoehe(it) } ?: return
        val unten = netz(e, l) { 0.0 } ?: return
        val dicht = 0.38f * e.deckkraft.toFloat()
        val n = oben.size
        male(listOf(oben, unten, unten.map { floatArrayOf(it[0], it[1] + 1) }), listOf(dicht, dicht, 0f).map { a -> FloatArray(n) { a } }, Color.rgb(30, 30, 30))
        val mitte = oben[n / 2]
        linie(oben, max(2f, (0.06 * k.f * m.b / k.breite / mitte[2]).toFloat()), FloatArray(n) { e.deckkraft.toFloat() }, Color.rgb(235, 235, 235))
    }

    private fun farbe(name: String, f: FloatArray) = GLES20.glUniform3f(ort(name), f[0] / 255, f[1] / 255, f[2] / 255)

    /** null: Das Netz ist nicht ganz vor der Kamera. */
    private fun netz(e: Einstellung, l: Linse, hoehe: (Double) -> Double): List<FloatArray>? =
        List(25) { i -> (-NETZ + 2 * NETZ * i / 24).let { x -> stelle(doubleArrayOf(x, 0.0, hoehe(x)), e, l) } }.map { p -> p?.takeIf { it[2] > 0.3f } ?: return null }

    /** Ballspur aus dem gerechneten Flug: am Ball am kräftigsten. */
    fun spur(e: Einstellung, l: Linse, film: KnapperBall) {
        if (e.spur <= 0 || e.spurBis - e.spurVon < 0.01) return
        val p = ArrayList<FloatArray>(); val a = ArrayList<Float>(); val breit = ArrayList<Float>()
        for (i in 0..SPUR) {
            val q = stelle(film.ort(e.spurVon + (e.spurBis - e.spurVon) * i / SPUR), e, l)?.takeIf { abs(it[0]) < 4000 && abs(it[1]) < 4000 } ?: continue
            p += q
            a += (e.spur * Math.pow(i / SPUR.toDouble(), 1.3)).toFloat()
            breit += (1.1 * Platz.BALLRADIUS * e.kamera.f * m.b / e.kamera.breite / q[2]).toFloat().coerceIn(1f, 60f * m.h / 720)
        }
        if (p.size > 1) linie(p, breit.toFloatArray(), a.toFloatArray(), Color.rgb(205, 235, 60))
    }

    private fun linie(p: List<FloatArray>, breite: Float, deckt: FloatArray, farbe: Int) = linie(p, FloatArray(p.size) { breite }, deckt, farbe)

    /** Linienzug, an beiden Rändern auf einem Bildpunkt weich. */
    private fun linie(p: List<FloatArray>, breite: FloatArray, deckt: FloatArray, farbe: Int) {
        val quer = p.indices.map { i ->
            val a = p[max(0, i - 1)]; val b = p[minOf(p.size - 1, i + 1)]
            val n = max(1e-3f, hypot(b[0] - a[0], b[1] - a[1]))
            floatArrayOf((a[1] - b[1]) / n, (b[0] - a[0]) / n)
        }
        fun rand(d: Float) = p.indices.map { i -> val w = (breite[i] / 2 + abs(d) - 1.5f) * if (d < 0) -1 else 1; floatArrayOf(p[i][0] + quer[i][0] * w, p[i][1] + quer[i][1] * w) }
        val nichts = FloatArray(p.size)
        male(listOf(rand(-2f), rand(-1f), rand(1f), rand(2f)), listOf(nichts, deckt, deckt, nichts), farbe)
    }

    /** Flächen zwischen je zwei Reihen von Punkten [Bildpunkte], die Deckkraft läuft dazwischen über. */
    private fun male(reihen: List<List<FloatArray>>, deckt: List<FloatArray>, farbe: Int) {
        val n = reihen[0].size
        val r = Color.red(farbe) / 255f; val g = Color.green(farbe) / 255f; val b = Color.blue(farbe) / 255f
        GLES20.glUseProgram(streifen)
        GLES20.glEnable(GLES20.GL_BLEND)
        val ecke = GLES20.glGetAttribLocation(streifen, "ecke"); val toene = GLES20.glGetAttribLocation(streifen, "farbe")
        for (q in 0 until reihen.size - 1) {
            val z = FloatArray(12 * n)
            for (i in 0 until n) for (s in 0..1) {
                val p = reihen[q + s][i]; val a = deckt[q + s][i]
                floatArrayOf(2 * p[0] / m.b - 1, 1 - 2 * p[1] / m.h, a * r, a * g, a * b, a).copyInto(z, 12 * i + 6 * s)
            }
            val puffer = Mischer.puffer(z)
            GLES20.glVertexAttribPointer(ecke, 2, GLES20.GL_FLOAT, false, 24, puffer)
            GLES20.glEnableVertexAttribArray(ecke)
            GLES20.glVertexAttribPointer(toene, 4, GLES20.GL_FLOAT, false, 24, puffer.duplicate().position(2))
            GLES20.glEnableVertexAttribArray(toene)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 2 * n)
        }
        GLES20.glDisableVertexAttribArray(ecke)
        GLES20.glDisableVertexAttribArray(toene)
    }

    internal companion object {
        private const val KACHEL = 512
        private const val TIEFE = 8f // Streuung des Rauschens: ein Achtel des Wertebereichs
        private const val NETZ = 6.4 // m; halbe Breite
        private const val SPUR = 60

        /** Drei weiche Muster, die sich nahtlos aneinanderreihen lassen, in R, G und B. */
        private fun rauschen(): ByteBuffer {
            val n = KACHEL
            val aus = ByteBuffer.allocateDirect(4 * n * n).order(ByteOrder.nativeOrder())
            val kern = FloatArray(11) { exp(-0.5 * (it - 5) * (it - 5) / (1.6 * 1.6)).toFloat() }
            for (c in 0..2) {
                val zufall = Random(c + 1L)
                var a = FloatArray(n * n) { zufall.nextGaussian().toFloat() }
                for (schritt in intArrayOf(1, n)) {
                    val q = a
                    a = FloatArray(n * n) { i ->
                        val x = i % n; val y = i / n
                        var s = 0f
                        for (k in 0..10) s += kern[k] * if (schritt == 1) q[y * n + (x + k - 5 + n) % n] else q[(y + k - 5 + n) % n * n + x]
                        s
                    }
                }
                val streuung = Math.sqrt(a.sumOf { (it * it).toDouble() } / a.size).toFloat()
                for (i in a.indices) aus.put(4 * i + c, (127.5f + 255 / TIEFE * a[i] / streuung).roundToInt().coerceIn(0, 255).toByte())
            }
            return aus
        }

        private const val STREIFEN = "attribute vec2 ecke; attribute vec4 farbe; varying vec4 f; void main() { gl_Position = vec4(ecke, 0.0, 1.0); f = farbe; }"

        /** ort: 0 bis 1, von oben. Alle Längen in Metern, gerechnet ab dem Aufsprung: So reicht die Genauigkeit auch für Millimeter. */
        internal const val BODEN = """
precision highp float;
varying highp vec2 ort;
uniform sampler2D rauschen;
uniform vec2 bild, punkt, ziel;
uniform vec3 linse, auge, innen, aussen, himmel, koernung;
uniform mat3 dreh;
uniform vec4 ball, abdruck, staerke;

vec3 boden(vec2 uv) {
    vec2 q = uv - bild * 0.5;
    float r = dot(q, q) / dot(bild, bild) * 4.0;
    vec3 d = dreh * vec3(q * (1.0 + linse.y * r + linse.z * r * r) / linse.x, 1.0);
    float weit = d.z < -0.0001 ? min(-auge.z / d.z, 400.0) : 400.0;
    return vec3(auge.xy + weit * d.xy, weit);
}
float deckt(float abstand, float fuss) { return clamp(0.5 - abstand / max(fuss, 0.0001), 0.0, 1.0); }
float linie(vec2 p, vec4 r, vec2 fuss) { return deckt(max(r.x - p.x, p.x - r.y), fuss.x) * deckt(max(r.z - p.y, p.y - r.w), fuss.y); }

void main() {
    vec2 uv = ort * bild - 0.5;
    vec3 b = boden(uv);
    vec2 rel = b.xy;
    vec2 fuss = abs(boden(uv + vec2(punkt.x, 0.0)).xy - rel) + abs(boden(uv + vec2(0.0, punkt.y)).xy - rel);
    float fein = sqrt(fuss.x * fuss.y);
    vec2 welt = rel + ziel;
    vec2 p = abs(welt);
    float korn = dot(vec3(texture2D(rauschen, welt / 6.0).r, texture2D(rauschen, welt / 0.9).g, texture2D(rauschen, welt / 0.16).b) - 0.5, koernung);
    vec3 f = mix(aussen, innen, deckt(max(p.x - 5.485, p.y - 11.885), max(fuss.x, fuss.y))) + korn;

    float l = linie(p, vec4(4.065, 4.115, -1.0, 11.885), fuss);
    l = max(l, linie(p, vec4(5.435, 5.485, -1.0, 11.885), fuss));
    l = max(l, linie(p, vec4(-1.0, 5.485, 11.785, 11.885), fuss));
    l = max(l, linie(p, vec4(-1.0, 4.115, 6.35, 6.4), fuss));
    l = max(l, linie(welt, vec4(-0.025, 0.025, -6.4, 6.4), fuss));
    l = max(l, linie(vec2(welt.x, p.y), vec4(-0.025, 0.025, 11.685, 11.885), fuss));
    f = mix(f, vec3(0.95, 0.94, 0.93) + 0.5 * korn, 0.94 * l);

    vec2 s = rel - ball.xy;
    float r = 0.0335 * (1.0 + 1.5 * ball.z);
    f *= 1.0 - 0.55 * ball.w / (1.0 + 1.2 * ball.z) * exp(-1.1 * dot(s, s) / (r * r));

    vec2 a = vec2(dot(rel, abdruck.xy), dot(rel, vec2(-abdruck.y, abdruck.x)));
    float rand = (length(a / abdruck.zw) * 2.0 - 1.0) * abdruck.w * 0.5;
    f *= 1.0 - 0.72 * staerke.x * clamp(0.5 - rand / max(1.5 * fein, 0.0022), 0.0, 1.0);

    float ring = clamp(1.1 - abs(length(rel) - staerke.z - abdruck.w * 0.5) / max(1.3 * fein, 0.0009), 0.0, 1.0);
    if (ring > 0.0 && sin(atan(rel.y, rel.x) * 18.0) > -0.2) f = mix(f, vec3(1.0), 0.8 * ring * staerke.y);

    f = mix(clamp(f, 0.0, 1.0), himmel, clamp((b.z - 55.0) / 60.0, 0.0, 1.0));
    gl_FragColor = vec4(f, 1.0) * staerke.w;
}
"""
    }
}
