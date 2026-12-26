import app.ballistic.kern.Netzdatei
import java.io.File

/** Modelldatei für andere Bildgrößen umschreiben wie am Handy: <datei.onnx> <ziel> 512x192 192x144 ... */
object Umschreiben {
    @JvmStatic fun main(a: Array<String>) {
        val q = File(a[0]).readBytes()
        for (g in a.drop(2)) { val (b, h) = g.split("x").map { it.toInt() }; File("${a[1]}_$g.onnx").writeBytes(Netzdatei.mitGroesse(q, b, h)) }
    }
}
