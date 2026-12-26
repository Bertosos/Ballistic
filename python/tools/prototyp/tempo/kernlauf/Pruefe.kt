import app.ballistic.kern.*
import java.io.File
import java.util.concurrent.*

/** Je Messdaten-Datei die fertige Auswertung des Kerns als einfache Textzeilen: <datei>.erg */
fun main(args: Array<String>) {
    val pool = Executors.newFixedThreadPool((System.getenv("FAEDEN") ?: "3").toInt())
    args.map { f -> pool.submit { runCatching { eine(f) }.onFailure { println("$f: $it"); it.printStackTrace() } } }.forEach { it.get() }
    pool.shutdown()
}
fun eine(f: String) {
    val m = File(f).bufferedReader().use { r -> Messdaten.lies(r.lineSequence()) }
    val r = m.werteAus()
    File("$f.erg").printWriter().use { o ->
        File("$f.spur").printWriter().use { q -> for (i in 0 until r.spur.groesse) q.println(if (r.spur.da(i)) "${r.spur.u[i]} ${r.spur.v[i]}" else "-") }
        o.println("info;${m.fps};${m.netz.size};${r.spur.u.count { !it.isNaN() }}")
        for (p in r.punkte) for (a in p.aufschlaege) o.println("aufschlag;${a.t};${a.seite};${a.haelfte};${a.kosten}")
        for (p in r.vorschlaege) o.println("punkt;${p.t};${p.seite};${p.haelfte};${p.aufschlaege.size};${p.ende.vorn};${p.ende.t};${p.ende.grund};${p.ende.schlaege}")
        for (e in r.ereignisse) {
            val h = e.haltung
            val links = Schlagart.aus(e.rechts, h, true); val rechts = Schlagart.aus(e.rechts, h, false)
            o.println("ereignis;${e.t};${if (e.aufsprung) "aufsprung" else if (e.aufschlag) "aufschlag" else "schlag"};${e.seite};${e.rechts};$rechts;$links;${e.volley};${e.tempoGilt};${e.kmh};${e.ort.joinToString(",")};${e.urteil};${e.geschaetzt}")
        }
    }
}
