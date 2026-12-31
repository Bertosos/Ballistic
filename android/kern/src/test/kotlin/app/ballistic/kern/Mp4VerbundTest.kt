package app.ballistic.kern

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Drei Teile einer durchgehenden Aufnahme (30 Bilder/s mit Ton), geschnitten nach 45 und 60 von 75 Bildern; stumm_1: der mittlere ohne Ton. */
class Mp4VerbundTest {
    private class Datei(f: File) : Lesbar {
        private val r = RandomAccessFile(f, "r")
        override val laenge = r.length()
        override fun lies(ab: Long, ziel: ByteArray, von: Int, n: Int): Int { r.seek(ab); return r.read(ziel, von, minOf(n, 1000)) } // absichtlich in kleinen Stücken
    }

    private fun teil(name: String) = Datei(File("src/test/resources/teile/$name.mp4"))
    private fun Lesbar.hole(ab: Long, n: Int): ByteArray { val z = ByteArray(n); var da = 0; while (da < n) da += lies(ab + da, z, da, n - da).also { check(it > 0) }; return z }
    private fun Mp4Datei.Spur.orte(): List<Long> { var i = 0; return stellen.flatMapIndexed { s, o -> var p = o; List(jeStueck[s]) { p.also { p += groessen[i++] } } } }
    private fun Mp4Datei.Spur.zeiten(): List<Double> { var t = leer - vorlauf; return dauern.indices.map { i -> ((t + (versetzt?.get(i) ?: 0)).toDouble() / takt).also { t += dauern[i] } } }

    @Test fun `alle Bilder und Toene in der richtigen Reihenfolge`() {
        val teile = listOf("teil_0", "teil_1", "teil_2").map(::teil)
        val v = Mp4Verbund(teile)
        val ganz = Mp4Datei.lies(v, "Verbund")
        assertEquals(75, v.bilder)
        for (art in listOf("vide", "soun")) {
            val s = ganz.spur(art)!!
            val soll = teile.flatMap { d -> Mp4Datei.lies(d, "Teil").spur(art)!!.let { t -> t.orte().mapIndexed { i, o -> d.hole(o, t.groessen[i]) } } }
            val ist = s.orte().mapIndexed { i, o -> v.hole(o, s.groessen[i]) }
            assertEquals(soll.size, ist.size)
            for (i in soll.indices) assertArrayEquals("$art $i", soll[i], ist[i])
        }
        val b = ganz.spur("vide")!!
        assertTrue("Auch an den Nahtstellen genau ein Bild Abstand", b.zeiten().zipWithNext().all { (x, y) -> y - x in 0.0330..0.0337 })
        assertEquals("Schlüsselbilder", listOf(1, 16, 31, 46, 61), b.schluessel!!.toList())
        assertArrayEquals(doubleArrayOf(0.0, 1.564, 2.064, 2.564), v.zeiten, 0.002)
    }

    @Test fun `Ton bleibt in jedem Teil beim Bild`() {
        val teile = listOf("teil_0", "teil_1", "teil_2").map(::teil)
        val v = Mp4Verbund(teile)
        val ton = Mp4Datei.lies(v, "Verbund").spur("soun")!!.zeiten()
        var i = 0
        for ((k, d) in teile.withIndex()) for (t in Mp4Datei.lies(d, "Teil").spur("soun")!!.zeiten()) assertEquals("Teil $k, Paket $i", v.zeiten[k] + t, ton[i++], 0.002)
        assertEquals(ton.size, i)
    }

    @Test fun `ein Teil ohne Ton`() {
        val teile = listOf("teil_0", "stumm_1", "teil_2").map(::teil)
        val v = Mp4Verbund(teile)
        val ton = Mp4Datei.lies(v, "Verbund").spur("soun")!!.zeiten()
        assertEquals("Danach stimmt er wieder", v.zeiten[2] + Mp4Datei.lies(teile[2], "Teil").spur("soun")!!.zeiten()[0], ton.first { it > 1.6 }, 0.002)
        assertEquals(75, v.bilder)
        assertEquals(v.bilder, Mp4Verbund(teile.drop(1)).bilder + 45)
    }

    @Test fun `ueberall lesbar, auch ueber die Naht`() {
        val v = Mp4Verbund(listOf("teil_0", "teil_1").map(::teil))
        val alles = v.hole(0, v.laenge.toInt())
        for (ab in 0 until v.laenge - 5000 step 997) assertArrayEquals(alles.copyOfRange(ab.toInt(), ab.toInt() + 5000), v.hole(ab, 5000))
        assertEquals(-1, v.lies(v.laenge, ByteArray(10), 0, 10))
    }

    @Test fun `einer allein bleibt gleich`() {
        val v = Mp4Datei.lies(Mp4Verbund(listOf(teil("teil_2"))), "Verbund").spur("soun")!!; val t = Mp4Datei.lies(teil("teil_2"), "Teil").spur("soun")!!
        assertEquals(t.zeiten(), v.zeiten()); assertArrayEquals(t.groessen, v.groessen)
    }

    @Test fun `sagt, was nicht passt`() {
        val kaputt = object : Lesbar { override val laenge = 100L; override fun lies(ab: Long, ziel: ByteArray, von: Int, n: Int) = n }
        assertTrue(assertThrows(Passtnicht::class.java) { Mp4Verbund(listOf(teil("teil_0"), kaputt), listOf("A", "B")) }.message!!.startsWith("B "))
    }
}
