package app.ballistic.kern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MessreiheTest {
    @get:Rule val ordner = TemporaryFolder()
    private var zeit = 1_000_000L
    private val gelaufen = ArrayList<String>()
    private fun merk() = File(ordner.root, "lauf.txt")
    private fun reihe(kennung: String = "App 1") = Messreihe(merk(), kennung, 1000) { zeit }
    private fun m(titel: String, muss: Boolean = false, ms: Long = 100, tu: () -> String = { "$titel gemessen" }) = Messreihe.Messung(titel, muss) { gelaufen += titel; zeit += ms; tu() }
    private fun Messreihe.los(vararg m: Messreihe.Messung) = laufe(m.toList(), { _, _ -> }, {})

    @Test
    fun `Was nicht laedt bekommt eine Zeile mit dem Grund und es geht weiter`() {
        val z = reihe().los(m("a"), m("b") { error("Chip mag\nnicht") }, m("c") { throw UnsatisfiedLinkError() }, m("d"))
        assertEquals(listOf("a: a gemessen", "b: geht nicht: Chip mag nicht", "c: geht nicht: java.lang.UnsatisfiedLinkError", "d: d gemessen"), z)
        assertFalse("nach dem Ende bleibt nichts liegen", merk().exists())
    }

    /** Ein Absturz im Treiber lässt sich nicht fangen: Die Datei ist dann so, wie sie während der Messung war. */
    private fun stuerzeAbBei(titel: String): ByteArray {
        var stand = ByteArray(0)
        reihe().los(m("a"), m(titel) { stand = merk().readBytes(); "" }, m("c"))
        gelaufen.clear(); merk().writeBytes(stand)
        return stand
    }

    @Test
    fun `Nach einem Absturz geht es dahinter weiter`() {
        stuerzeAbBei("b")
        val r = reihe()
        assertEquals(listOf("a", "b"), r.schon.keys.toList())
        assertEquals(listOf("a: a gemessen", "b: ${Messreihe.ABGESTUERZT}", "c: c gemessen"), r.los(m("a"), m("b"), m("c")))
        assertEquals(listOf("c"), gelaufen)
        assertTrue(reihe().schon.isEmpty())
    }

    @Test
    fun `Alte Zeilen einer anderen App oder von gestern gelten nicht`() {
        val stand = stuerzeAbBei("b")
        assertTrue(reihe("App 2").schon.isEmpty())
        zeit += Messreihe.GILT_MS + 1000
        assertTrue(reihe().schon.isEmpty())
        reihe().los(m("a"), m("b"), m("c"))
        assertEquals(listOf("a", "b", "c"), gelaufen)
        merk().writeText(String(stand).take(9)) // mitten im Schreiben abgebrochen
        assertTrue(reihe().schon.isEmpty())
    }

    @Test
    fun `Dauert es zu lange bleibt nur was sein muss`() {
        val z = reihe().los(m("a", ms = 1100), m("b"), m("c", muss = true))
        assertEquals(listOf("a", "c"), gelaufen)
        assertTrue(z[1].startsWith("b: ausgelassen"))
    }
}
