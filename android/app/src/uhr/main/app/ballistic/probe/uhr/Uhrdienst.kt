package app.ballistic.probe.uhr

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Hält die Verbindung zur Uhr, solange die App läuft, auch wenn das Fenster zu ist oder eine Aufnahme läuft. Beginnt erst, wenn der Nutzer
 * das Fenster „Garmin-Uhr“ öffnet, danach bei jedem Start der App von selbst, bis er auf „Trennen“ tippt. Schreibt mit, was wann geschah: Wie schnell und wie zuverlässig die Verbindung auf dem Platz ist, weiß
 * noch niemand. Alles nur auf dem Hauptfaden benutzen; was Garmins Paket meldet, kommt von selbst dorthin.
 */
internal class Uhrdienst(context: Context, private val funk: Funk, private val jetzt: () -> Long = System::currentTimeMillis) {
    private val ordner = File(context.filesDir, "uhr")
    private val haupt = Handler(Looper.getMainLooper())
    val post = Uhrpost(ordner)
    val fern = Fernbedienung(context.applicationContext, ::melde)

    var an = false; private set
    var garmin = false; private set
    /** Name und ob sie gerade verbunden ist */
    val uhren = LinkedHashMap<String, Boolean>()
    /** Was gerade klemmt, für den Nutzer */
    var fehler: String? = null; private set
    /** Seit dem Start der App */
    var nachrichten = 0; private set
    val protokoll = ArrayDeque<String>()
    /** Werden nach jeder Änderung gerufen. */
    val geaendert = LinkedHashSet<() -> Unit>()
    /** Will der Nutzer die Verbindung? Hat er noch nichts gesagt: ja, wenn schon einmal etwas von der Uhr kam. */
    var gewollt: Boolean
        get() = runCatching { File(ordner, "gewollt").readText() == "ja" }.getOrElse { post.alle.isNotEmpty() }
        internal set(w) { runCatching { ordner.mkdirs(); File(ordner, "gewollt").writeText(if (w) "ja" else "nein") } }

    fun verbinde() {
        if (an) trenne()
        an = true
        fehler = null
        gewollt = true
        melde("Verbinden")
        funk.verbinde(Ohr())
    }

    /** Die Seite „Aufnehmen“ gibt es: Ab jetzt darf die Uhr sie bedienen. */
    fun bediene(a: android.app.Activity, k: Kamerazugriff) = fern.nimm(a, k) { if (!garmin && gewollt) verbinde() }

    /** Der Nutzer will die Uhr nicht mehr, auch beim nächsten Start nicht. */
    fun schalteAb() {
        trenne()
        gewollt = false
    }

    fun trenne() {
        if (!an) return
        ohr = null
        funk.trenne()
        an = false; garmin = false; uhren.clear()
        melde("Getrennt")
    }

    private var ohr: Ohr? = null

    /** Je Verbindung ein neues: Was von einer alten noch nachkommt, zählt nicht mehr. */
    private inner class Ohr : Funk.Hoerer {
        init { ohr = this }

        private fun tu(was: () -> Unit) {
            val f = { if (ohr === this) was() }
            if (Looper.myLooper() == Looper.getMainLooper()) f() else haupt.post(f)
        }

        override fun garmin(da: Boolean) = tu { garmin = da; if (da) fehler = null else uhren.clear(); melde(if (da) "Garmin Connect ist bereit" else "Garmin Connect ist nicht da") }
        override fun uhr(name: String, verbunden: Boolean) = tu { if (uhren.put(name, verbunden) != verbunden) melde("$name ${if (verbunden) "verbunden" else "nicht verbunden"}") }
        override fun meldung(s: String, fehler: Boolean) = tu { if (fehler) this@Uhrdienst.fehler = s; melde(s) }

        override fun nachricht(inhalt: Any?, antworte: (Map<String, Any>) -> Unit) = tu {
            nachrichten++
            val a = try { post.empfange(inhalt, jetzt()) } catch (e: java.io.IOException) { // Speicher voll: nicht bestätigen, die Uhr behält alles
                fehler = "Eingaben lassen sich nicht speichern"
                melde("$fehler: ${e.message}")
                return@tu
            }
            if (a == null) return@tu melde("Unbekannte Nachricht: ${inhalt.toString().take(80)}")
            antworte(a.an + fern.antworte(inhalt as Map<*, *>, jetzt()))
            fehler = null
            melde(when (a.neu.size) {
                0 -> if ((inhalt["e"] as? List<*>).isNullOrEmpty()) return@tu else "Nichts Neues, noch einmal bestätigt bis ${a.an["ok"]}" // während der Aufnahme fragt die Uhr oft nach
                1 -> "Eingabe ${a.neu[0].nr}, ${dauer(a.neu[0])}"
                else -> "Eingaben ${a.neu.first().nr} bis ${a.neu.last().nr}, die neueste ${dauer(a.neu.last())}"
            })
        }
    }

    /** So viele Sekunden war die Eingabe unterwegs. Die Uhr nennt nur ganze, genauer geht es nicht. */
    private fun unterwegs(e: Eingabe) = Math.round((e.angekommen - 1000 * e.zeit - (post.heft?.versatz ?: 0)) / 1000.0)

    fun dauer(e: Eingabe) = when (val s = unterwegs(e)) {
        in Long.MIN_VALUE..1 -> "sofort"
        in 2..119 -> "nach $s s"
        else -> "nach ${s / 60} min"
    }

    /** Hatte die Uhr länger keine Verbindung, schickt sie erst alles Alte der Reihe nach, auch frühere Matches. */
    fun nachgeholt(e: Eingabe) = unterwegs(e) >= 60

    private fun melde(s: String) {
        val z = "${zeit("dd.MM. HH:mm:ss", jetzt())}  $s"
        protokoll += z
        while (protokoll.size > 200) protokoll.removeFirst()
        // Nur zum Nachlesen: Klappt das nicht, geht nichts verloren, was zählt
        runCatching {
            ordner.mkdirs()
            val f = File(ordner, "protokoll.txt")
            if (f.length() > 500_000) f.delete()
            f.appendText(z + "\n")
        }
        for (g in geaendert.toList()) g()
    }

    /** Was die Uhr gerade zeigt; null, wenn seit zwei Stunden nichts kam. */
    fun spielstand(): String? {
        val m = Uhrpost.match(post.heft?.eingaben ?: return null)
        return m.lastOrNull()?.takeIf { jetzt() - it.angekommen < 2 * 3600_000L }?.let { Uhrpost.staende(m).last()?.kurz }
    }

    /** Alles zum Teilen: Stand, Eingaben und die Verbindung über alle Tage. */
    fun bericht() = buildString {
        val h = post.heft
        appendLine("Ballistic, Garmin-Uhr")
        appendLine("Garmin Connect: ${if (garmin) "bereit" else "nicht da"}, Uhr: ${uhren.entries.joinToString { "${it.key} ${if (it.value) "verbunden" else "nicht verbunden"}" }.ifEmpty { "keine" }}")
        fehler?.let { appendLine("Problem: $it") }
        if (h != null) {
            appendLine("Eingaben: ${h.eingaben.size}, davon fehlen ${h.fehlen}. Uhrzeit: ${h.versatz?.let { "Handy ${String.format(Locale.GERMANY, "%.1f", it / 1000.0)} s voraus, Übertragung eingerechnet" } ?: "noch nicht verglichen"}")
            val e = Uhrpost.match(h.eingaben)
            appendLine("\nLetztes Match")
            for ((x, m) in e.zip(Uhrpost.staende(e))) appendLine("${x.nr}  ${zeit("HH:mm:ss", 1000 * x.zeit)}  ${Art.von(x.art)?.text ?: "Art ${x.art}"}  ${m?.kurz ?: "–"}  (${dauer(x)})")
        }
        appendLine("\nVerbindung")
        append(runCatching { File(ordner, "protokoll.txt").readText() }.getOrDefault(""))
    }

    companion object {
        private var einer: Uhrdienst? = null
        fun von(ctx: Context) = einer ?: Uhrdienst(ctx.applicationContext, Garminfunk(ctx)).also { einer = it }

        fun zeit(form: String, ms: Long): String = SimpleDateFormat(form, Locale.GERMANY).format(Date(ms))
    }
}
